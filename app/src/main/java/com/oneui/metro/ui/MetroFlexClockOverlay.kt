package com.oneui.metro.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ViewOutlineProvider
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.oneui.metro.model.AlbumEffect
import com.oneui.metro.model.CountdownTileData
import com.oneui.metro.model.HabitTileData
import com.oneui.metro.model.LiveActivityState
import com.oneui.metro.model.MediaState
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.WeatherData
import com.oneui.metro.service.WeatherFetcher
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 折叠屏 90° 悬停（Flex Mode）防烧屏桌面摆件/台历浮层：
 * - 上半屏（立起三栏观赏区）：
 *   - 左侧：自定义相册 / 系统相册柔光轮播相框
 *   - 中间：超大 WP 纤细时钟 + 日历日期/星期 + 实时天气（视觉 C 位）
 *   - 右侧：倒数日 / 纪念日卡片 + 实时进度动态卡（外卖/打车/导航/航班有活跃事件时自动高亮出现）
 * - 下半屏（平放触控区）：音乐大控制盘 + 电量充电状态 + 防烧屏提示 + 退出按钮
 * - 内置 3 重 OLED 防烧屏机制：纯黑底 + 每分钟 ±8dp 循环像素位移 + 夜间自动柔光降暗
 */
class MetroFlexClockOverlay(
    context: Context,
    private val onMediaCommand: (String) -> Unit,
    private val onHabitClicked: ((String) -> Unit)? = null,
    private val onFlexVisibilityChanged: ((Boolean) -> Unit)? = null
) : FrameLayout(context), SensorEventListener {

    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val decodeExecutor = Executors.newSingleThreadExecutor()
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val hingeCandidates: List<Sensor> = runCatching {
        val list = linkedSetOf<Sensor>()
        sensorManager?.getSensorList(Sensor.TYPE_HINGE_ANGLE)?.let { list.addAll(it) }
        sensorManager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE, true)?.let { list.add(it) }
        sensorManager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE, false)?.let { list.add(it) }
        sensorManager?.getDefaultSensor(65686)?.let { list.add(it) } // 三星 Folding Angle Non-wakeup 双保险兜底
        sensorManager?.getSensorList(65686)?.let { list.addAll(it) }
        list.toList()
    }.getOrDefault(emptyList())
    private var activeHingeSensor: Sensor? = null

    private var featureEnabled = false
    private var showAlbumEnabled = true
    private var desktopActive = false
    private var isChargingNow = false
    private var listenerRegistered = false
    private var isShowingFlex = false
    private var manuallyDismissedInCurrentFold = false
    private var pendingEnterScheduled = false

    private var customPhotoFiles: List<File> = emptyList()
    private var fallbackPhotoBytes: List<ByteArray> = emptyList()
    private var photoCursor = 0
    private var currentPhotoBmp: Bitmap? = null
    private var currentLiveActivity: LiveActivityState? = null

    // 7 点防烧屏像素漂移轨迹（单位 dp）
    private val pixelShiftOffsets = arrayOf(
        0f to 0f,
        6f to 4f,
        8f to -5f,
        -6f to 6f,
        -8f to -4f,
        4f to -7f,
        -5f to 3f
    )
    private var shiftStep = 0

    private val contentRoot = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    // 上半屏（三栏构图：左相册 | 中时钟日历天气 | 右倒数日+实时进度，隐藏状态栏并延伸至顶部）
    private val topHalf = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((16 * density).toInt(), (6 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
    }

    // 左栏：自定义相册（复用 6 大特效引擎）+ 柔和圆角画框（无硬线、无黑框忌讳，自然融入纯黑 OLED）
    private val photoCard = FrameLayout(context).apply {
        setBackgroundColor(Color.parseColor("#0DFFFFFF"))
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 16f * density)
            }
        }
        visibility = View.GONE
    }
    private val customAlbumView = MetroCustomAlbumTileView(
        context = context,
        title = "",
        effect = AlbumEffect.RANDOM,
        hideTitle = true,
        switchIntervalMs = 25_000L,
        allowKenBurnsDrift = false
    ).apply {
        alpha = 0.84f
        visibility = View.GONE
    }
    private val photoIv = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = 0.84f
        visibility = View.GONE
    }

    // 中栏：时钟 + 日历 + 天气（C 位居中）
    private val centerClockCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
    }
    private val clockTv = TextView(context).apply {
        text = "12:00"
        setTextColor(Color.parseColor("#E6FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        includeFontPadding = false
    }
    private val dateTv = TextView(context).apply {
        setTextColor(Color.parseColor("#CCFFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setPadding(0, (4 * density).toInt(), 0, (6 * density).toInt())
    }
    private val weatherTv = TextView(context).apply {
        setTextColor(Color.parseColor("#99FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    // 右栏：倒数日卡片 + 实时进度动态卡（有事件才显示）
    private val rightInfoCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }

    private val countdownCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#14FFFFFF"))
            cornerRadius = 14f * density
        }
        setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
        visibility = View.GONE
    }
    private val cdPrefixTv = TextView(context).apply {
        setTextColor(Color.parseColor("#B3FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val cdDaysTv = TextView(context).apply {
        setTextColor(Color.parseColor("#E6FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        includeFontPadding = false
    }
    private val cdDateTv = TextView(context).apply {
        setTextColor(Color.parseColor("#78FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        maxLines = 1
    }

    // 右栏下方：实时进度动态卡（外卖 / 打车 / 导航 / 高铁 / 航班，仅活跃时显示）
    private val liveActivityCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#2E0F766E")) // 柔和深青绿，不刺眼防烧屏
            cornerRadius = 14f * density
        }
        setPadding((11 * density).toInt(), (9 * density).toInt(), (11 * density).toInt(), (9 * density).toInt())
        visibility = View.GONE
    }
    private val laCatTv = TextView(context).apply {
        setTextColor(Color.parseColor("#99F6E4"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
    }
    private val laTitleTv = TextView(context).apply {
        setTextColor(Color.parseColor("#E6FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, (2 * density).toInt(), 0, 0)
    }
    private val laDetailTv = TextView(context).apply {
        setTextColor(Color.parseColor("#B3E2F6F4"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, (2 * density).toInt(), 0, 0)
    }

    // 下半屏（平放触控台）：音乐大控制盘 + 电量状态 + 退出按钮
    private val bottomHalf = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding((28 * density).toInt(), (14 * density).toInt(), (28 * density).toInt(), (20 * density).toInt())
    }

    private val mediaBox = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#18FFFFFF"))
        setPadding((16 * density).toInt(), (14 * density).toInt(), (16 * density).toInt(), (14 * density).toInt())
        visibility = View.GONE
    }
    private val mediaArtIv = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundColor(Color.parseColor("#26FFFFFF"))
    }
    private val mediaTitleTv = TextView(context).apply {
        setTextColor(Color.parseColor("#E6FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val mediaArtistTv = TextView(context).apply {
        setTextColor(Color.parseColor("#99FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val playPauseBtn = TextView(context).apply {
        text = "▶"
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        gravity = Gravity.CENTER
        setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
    }

    private val footerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    // 下半屏快捷习惯打卡条（如喝水 3/8、运动、吃药，点击直接 +1）
    private val habitStrip = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val batteryTv = TextView(context).apply {
        setTextColor(Color.parseColor("#88FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setPadding(0, (6 * density).toInt(), 0, 0)
    }
    private val burnInHintTv = TextView(context).apply {
        text = "OLED 防烧屏像素位移已开启"
        setTextColor(Color.parseColor("#55FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
    }
    private val exitBtn = TextView(context).apply {
        text = "退出悬停"
        setTextColor(Color.parseColor("#BBFFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setBackgroundColor(Color.parseColor("#1CFFFFFF"))
        setPadding((16 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), (8 * density).toInt())
        setOnClickListener {
            manuallyDismissedInCurrentFold = true
            hideFlexMode()
        }
    }

    private val enterRunnable = Runnable {
        pendingEnterScheduled = false
        if (featureEnabled && desktopActive && !manuallyDismissedInCurrentFold) {
            showFlexMode()
        }
    }

    private val minuteTickRunnable = object : Runnable {
        override fun run() {
            if (!isShowingFlex) return
            refreshClockAndBurnInShift()
            val now = System.currentTimeMillis()
            val delayMs = (60_000L - (now % 60_000L) + 150L).coerceIn(1_000L, 60_150L)
            handler.postDelayed(this, delayMs)
        }
    }

    private val photoCycleRunnable = object : Runnable {
        override fun run() {
            if (!isShowingFlex || !showAlbumEnabled) return
            showNextPhoto()
            handler.postDelayed(this, 25_000L)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        visibility = View.GONE
        alpha = 0f
        isClickable = true

        // 1. 左栏：自定义相册 6 大特效视图 + 系统相册兜底视图
        photoCard.addView(customAlbumView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        photoCard.addView(photoIv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // 2. 中栏：时钟 + 日历 + 天气 + 电量/充电状态
        centerClockCol.addView(clockTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        centerClockCol.addView(dateTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        centerClockCol.addView(weatherTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        centerClockCol.addView(batteryTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        // 3. 右栏：倒数日 + 实时进度
        countdownCard.addView(cdPrefixTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        countdownCard.addView(cdDaysTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = (2 * density).toInt()
            bottomMargin = (2 * density).toInt()
        })
        countdownCard.addView(cdDateTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        liveActivityCard.addView(laCatTv)
        liveActivityCard.addView(laTitleTv)
        liveActivityCard.addView(laDetailTv)

        rightInfoCol.addView(countdownCard, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        rightInfoCol.addView(liveActivityCard, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = (8 * density).toInt()
        })

        // 三栏装配到上半屏（加宽左侧相册画框，比例 1.45 : 1.05 : 0.95）
        topHalf.addView(photoCard, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.45f))
        topHalf.addView(centerClockCol, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.05f).apply {
            leftMargin = (8 * density).toInt()
            rightMargin = (8 * density).toInt()
        })
        topHalf.addView(rightInfoCol, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f))

        // 下半屏：音乐大控制盘 + 底部状态行
        val artSize = (54 * density).toInt()
        mediaBox.addView(mediaArtIv, LinearLayout.LayoutParams(artSize, artSize))
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * density).toInt(), 0, (10 * density).toInt(), 0)
            addView(mediaTitleTv)
            addView(mediaArtistTv)
        }
        mediaBox.addView(textCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val prevBtn = TextView(context).apply {
            text = "⏮"
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            setOnClickListener { onMediaCommand("prev") }
        }
        val nextBtn = TextView(context).apply {
            text = "⏭"
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            setOnClickListener { onMediaCommand("next") }
        }
        playPauseBtn.setOnClickListener { onMediaCommand("play_pause") }
        mediaBox.addView(prevBtn)
        mediaBox.addView(playPauseBtn)
        mediaBox.addView(nextBtn)

        footerRow.addView(burnInHintTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        footerRow.addView(exitBtn)

        bottomHalf.addView(mediaBox, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bottomHalf.addView(habitStrip, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = (12 * density).toInt()
        })
        bottomHalf.addView(footerRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = (14 * density).toInt()
        })

        val hingeDivider = View(context).apply {
            setBackgroundColor(Color.parseColor("#12FFFFFF"))
        }

        contentRoot.addView(topHalf, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        contentRoot.addView(hingeDivider, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (1 * density).toInt().coerceAtLeast(1)))
        contentRoot.addView(bottomHalf, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(contentRoot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setFeatureEnabled(enabled: Boolean) {
        featureEnabled = enabled
        if (!enabled) {
            hideFlexMode()
            unregisterHinge()
        } else if (desktopActive) {
            registerHinge()
        }
    }

    fun setShowAlbumEnabled(enabled: Boolean) {
        if (showAlbumEnabled == enabled) return
        showAlbumEnabled = enabled
        if (isShowingFlex) {
            refreshTopShowcase()
        }
    }

    fun setDesktopActive(active: Boolean) {
        desktopActive = active
        if (!active) {
            handler.removeCallbacks(enterRunnable)
            pendingEnterScheduled = false
            handler.removeCallbacks(minuteTickRunnable)
            handler.removeCallbacks(photoCycleRunnable)
            keepScreenOn = false
            customAlbumView.setActive(false)
            if (isShowingFlex) setStatusBarHidden(false)
            unregisterHinge()
        } else if (featureEnabled) {
            registerHinge()
            if (isShowingFlex) {
                keepScreenOn = isChargingNow
                setStatusBarHidden(true)
                onFlexVisibilityChanged?.invoke(true)
                if (showAlbumEnabled && customPhotoFiles.isNotEmpty()) customAlbumView.setActive(true)
                handler.removeCallbacks(minuteTickRunnable)
                handler.post(minuteTickRunnable)
                schedulePhotosIfAvailable()
            }
        }
    }

    fun updateWeather(weather: WeatherData?) {
        if (weather == null) {
            weatherTv.text = ""
            return
        }
        val glyph = WeatherFetcher.wmoToGlyph(weather.wmoCode, weather.isDay)
        val desc = WeatherFetcher.wmoToDescription(weather.wmoCode)
        weatherTv.text = "${weather.city}  $glyph ${weather.tempC}°  $desc\n${weather.todayLow}° / ${weather.todayHigh}°"
    }

    fun updateMedia(media: MediaState?) {
        if (media == null || media.title.isBlank()) {
            mediaBox.visibility = View.GONE
            return
        }
        mediaBox.visibility = View.VISIBLE
        mediaTitleTv.text = media.title
        mediaArtistTv.text = media.artist.ifBlank { "正在播放" }
        playPauseBtn.text = if (media.isPlaying) "⏸" else "▶"
        val bytes = media.albumArtBytes
        if (bytes != null && bytes.isNotEmpty()) {
            runCatching {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) mediaArtIv.setImageBitmap(bmp)
            }
        }
    }

    fun updateLiveActivity(state: LiveActivityState?) {
        currentLiveActivity = state
        if (isShowingFlex) {
            refreshTopShowcase()
        }
    }

    fun updateSystemPhotos(photos: List<ByteArray>) {
        fallbackPhotoBytes = photos
        if (isShowingFlex && customPhotoFiles.isEmpty()) {
            refreshTopShowcase()
        }
    }

    fun updateBattery(level: Int, charging: Boolean) {
        isChargingNow = charging
        val state = if (charging) "⚡ 充电中" else "电池电量"
        batteryTv.text = "$state $level%"
        if (isShowingFlex && desktopActive) {
            keepScreenOn = charging
            burnInHintTv.text = if (charging) {
                "OLED 防烧屏像素位移已开启 · 充电常亮"
            } else {
                "OLED 防烧屏已开启 · 未充电将按系统自动息屏"
            }
        }
    }

    private fun refreshTopShowcase() {
        // 1. 左栏：加载自定义相册照片文件与特效（若用户关闭悬停相册开关则直接隐藏省电）
        val files = mutableListOf<File>()
        var chosenEffect = AlbumEffect.RANDOM
        if (showAlbumEnabled) {
            val albums = MetroConfig.loadCustomAlbums(context)
            albums.values.forEach { album ->
                val dir = MetroConfig.getCustomAlbumDir(context, album.id)
                val valid = album.imageFiles.map { fn -> File(dir, fn) }
                    .filter { f -> f.exists() && f.length() > 0L }
                if (valid.isNotEmpty()) {
                    if (files.isEmpty()) chosenEffect = AlbumEffect.fromId(album.effectId)
                    files.addAll(valid)
                }
            }
        }
        customPhotoFiles = files
        val hasPhotos = showAlbumEnabled && (customPhotoFiles.isNotEmpty() || fallbackPhotoBytes.isNotEmpty())
        photoCard.visibility = if (hasPhotos) View.VISIBLE else View.GONE
        if (showAlbumEnabled && customPhotoFiles.isNotEmpty()) {
            photoIv.visibility = View.GONE
            customAlbumView.visibility = View.VISIBLE
            customAlbumView.setPhotos(customPhotoFiles, chosenEffect)
            customAlbumView.setActive(isShowingFlex && desktopActive)
        } else if (showAlbumEnabled && fallbackPhotoBytes.isNotEmpty()) {
            customAlbumView.setActive(false)
            customAlbumView.visibility = View.GONE
            photoIv.visibility = View.VISIBLE
        } else {
            customAlbumView.setActive(false)
            customAlbumView.visibility = View.GONE
            photoIv.visibility = View.GONE
        }

        // 2. 右栏上：倒数日 / 纪念日
        val countdowns = MetroConfig.loadCountdowns(context).values.toList()
        val pickedCd = pickNearestCountdown(countdowns)
        val hasCountdown = pickedCd != null
        if (pickedCd != null) {
            val (cd, days, isPast) = pickedCd
            countdownCard.visibility = View.VISIBLE
            cdPrefixTv.text = if (isPast) "${cd.title} 已过" else "距离 ${cd.title}"
            cdDaysTv.text = "${days}天"
            cdDateTv.text = cd.targetDateYmd
        } else {
            countdownCard.visibility = View.GONE
        }

        // 3. 右栏下：实时进度动态卡（有活跃事件才显示）
        val la = currentLiveActivity
        val hasLiveActivity = la != null
        if (la != null) {
            liveActivityCard.visibility = View.VISIBLE
            laCatTv.text = "● ${la.category}进行中"
            laTitleTv.text = la.title
            laDetailTv.text = la.detail
            (liveActivityCard.layoutParams as? LinearLayout.LayoutParams)?.topMargin =
                if (hasCountdown) (8 * density).toInt() else 0
        } else {
            liveActivityCard.visibility = View.GONE
        }

        val hasRight = hasCountdown || hasLiveActivity
        rightInfoCol.visibility = if (hasRight) View.VISIBLE else View.GONE

        // 根据左右栏显示情况自适应中栏时钟字号
        val sideCount = (if (hasPhotos) 1 else 0) + (if (hasRight) 1 else 0)
        clockTv.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            when (sideCount) {
                2 -> 56f
                1 -> 68f
                else -> 88f
            }
        )

        schedulePhotosIfAvailable()
        refreshHabitStrip()
    }

    fun refreshHabitStrip() {
        val habits = MetroConfig.loadHabitTiles(context).values.toList()
        habitStrip.removeAllViews()
        if (habits.isEmpty()) {
            habitStrip.visibility = View.GONE
            return
        }
        habitStrip.visibility = View.VISIBLE
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        habits.take(4).forEachIndexed { idx, raw ->
            val count = if (raw.lastDate == today) raw.todayCount else 0
            val done = count >= raw.dailyTarget
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(if (done) Color.parseColor("#3316A34A") else Color.parseColor("#1AFFFFFF"))
                setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
                isClickable = true
                isFocusable = true
                val titleTv = TextView(context).apply {
                    text = if (done) "✓ ${raw.title}" else raw.title
                    setTextColor(if (done) Color.parseColor("#86EFAC") else Color.parseColor("#CCFFFFFF"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val progTv = TextView(context).apply {
                    text = "$count / ${raw.dailyTarget} ${raw.unit}"
                    setTextColor(Color.parseColor("#E6FFFFFF"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    maxLines = 1
                    setPadding(0, (2 * density).toInt(), 0, 0)
                }
                addView(titleTv)
                addView(progTv)
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onHabitClicked?.invoke(raw.id)
                    handler.postDelayed({ refreshHabitStrip() }, 60L)
                }
            }
            habitStrip.addView(
                chip,
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = (8 * density).toInt()
                }
            )
        }
    }

    private fun pickNearestCountdown(list: List<CountdownTileData>): Triple<CountdownTileData, Long, Boolean>? {
        if (list.isEmpty()) return null
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val parsed = list.mapNotNull { cd ->
            val t = runCatching { fmt.parse(cd.targetDateYmd)?.time }.getOrNull() ?: return@mapNotNull null
            val diff = (t - today) / 86_400_000L
            if (diff >= 0L) Triple(cd, diff, false) else Triple(cd, -diff, true)
        }
        if (parsed.isEmpty()) return null
        return parsed.filter { !it.third }.minByOrNull { it.second }
            ?: parsed.minByOrNull { it.second }
    }

    private fun schedulePhotosIfAvailable() {
        handler.removeCallbacks(photoCycleRunnable)
        // 自定义相册由 MetroCustomAlbumTileView 自主按 25 秒低功耗节拍轮播，这里仅驱动系统相册兜底
        if (!showAlbumEnabled || customPhotoFiles.isNotEmpty()) return
        val total = fallbackPhotoBytes.size
        if (total == 0) return
        showNextPhoto()
        if (total >= 2) {
            handler.postDelayed(photoCycleRunnable, 25_000L)
        }
    }

    private fun showNextPhoto() {
        if (customPhotoFiles.isNotEmpty()) {
            val file = customPhotoFiles[photoCursor % customPhotoFiles.size]
            photoCursor++
            decodeExecutor.execute {
                val bmp = runCatching {
                    val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                }.getOrNull()
                if (bmp != null) {
                    handler.post {
                        if (!isShowingFlex) {
                            bmp.recycle()
                            return@post
                        }
                        applyPhotoWithFade(bmp)
                    }
                }
            }
        } else if (fallbackPhotoBytes.isNotEmpty()) {
            val bytes = fallbackPhotoBytes[photoCursor % fallbackPhotoBytes.size]
            photoCursor++
            decodeExecutor.execute {
                val bmp = runCatching {
                    val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }.getOrNull()
                if (bmp != null) {
                    handler.post {
                        if (!isShowingFlex) {
                            bmp.recycle()
                            return@post
                        }
                        applyPhotoWithFade(bmp)
                    }
                }
            }
        }
    }

    private fun applyPhotoWithFade(newBmp: Bitmap) {
        val old = currentPhotoBmp
        currentPhotoBmp = newBmp
        photoIv.alpha = 0.25f
        photoIv.setImageBitmap(newBmp)
        photoIv.animate().alpha(0.84f).setDuration(420L).start()
        if (old != null && old !== newBmp && !old.isRecycled) old.recycle()
    }

    private fun registerHinge() {
        if (listenerRegistered || hingeCandidates.isEmpty()) return
        for (sensor in hingeCandidates) {
            val ok = runCatching {
                sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL) == true
            }.getOrDefault(false)
            if (ok) {
                activeHingeSensor = sensor
                listenerRegistered = true
                return
            }
        }
    }

    private fun unregisterHinge() {
        if (!listenerRegistered) return
        runCatching { sensorManager?.unregisterListener(this) }
        activeHingeSensor = null
        listenerRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!featureEnabled || !desktopActive) return
        val type = event?.sensor?.type ?: return
        if (type != Sensor.TYPE_HINGE_ANGLE && type != 65686) return
        val angle = event.values.firstOrNull() ?: return
        when {
            angle in 70f..125f -> {
                if (!isShowingFlex && !manuallyDismissedInCurrentFold && !pendingEnterScheduled) {
                    pendingEnterScheduled = true
                    handler.postDelayed(enterRunnable, 550L)
                }
            }
            angle > 145f || angle < 35f -> {
                manuallyDismissedInCurrentFold = false
                if (pendingEnterScheduled) {
                    handler.removeCallbacks(enterRunnable)
                    pendingEnterScheduled = false
                }
                if (isShowingFlex) hideFlexMode()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun findHostActivity(): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    private fun setStatusBarHidden(hidden: Boolean) {
        runCatching {
            val ctrl = findHostActivity()?.window?.insetsController ?: windowInsetsController
            if (hidden) {
                ctrl?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctrl?.hide(WindowInsets.Type.statusBars())
            } else {
                ctrl?.show(WindowInsets.Type.statusBars())
            }
        }
    }

    fun showFlexMode() {
        if (isShowingFlex) return
        isShowingFlex = true
        visibility = View.VISIBLE
        // 仅充电时常亮，不插电按系统时间自动息屏锁屏，兼顾桌搭与续航
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
        isChargingNow = bm?.isCharging ?: isChargingNow
        keepScreenOn = isChargingNow
        burnInHintTv.text = if (isChargingNow) {
            "OLED 防烧屏像素位移已开启 · 充电常亮"
        } else {
            "OLED 防烧屏已开启 · 未充电将按系统自动息屏"
        }
        setStatusBarHidden(true)
        onFlexVisibilityChanged?.invoke(true)
        refreshClockAndBurnInShift()
        refreshTopShowcase()
        animate().cancel()
        animate().alpha(1f).setDuration(260L).start()
        handler.removeCallbacks(minuteTickRunnable)
        handler.postDelayed(minuteTickRunnable, 60_000L)
    }

    fun hideFlexMode() {
        if (!isShowingFlex && visibility != View.VISIBLE) return
        isShowingFlex = false
        keepScreenOn = false
        customAlbumView.setActive(false)
        setStatusBarHidden(false)
        onFlexVisibilityChanged?.invoke(false)
        handler.removeCallbacks(minuteTickRunnable)
        handler.removeCallbacks(photoCycleRunnable)
        animate().cancel()
        animate().alpha(0f).setDuration(180L).withEndAction {
            if (!isShowingFlex) {
                visibility = View.GONE
                photoIv.setImageDrawable(null)
                currentPhotoBmp?.takeIf { !it.isRecycled }?.recycle()
                currentPhotoBmp = null
            }
        }.start()
    }

    fun isFlexVisible(): Boolean = isShowingFlex

    fun hasHardwareHinge(): Boolean = hingeCandidates.isNotEmpty()

    private fun refreshClockAndBurnInShift() {
        val now = Date()
        clockTv.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        dateTv.text = SimpleDateFormat("M月d日  EEEE", Locale.CHINA).format(now)

        // 夜间（22:00-07:00）自动柔光降暗，护眼同时保护 OLED 像素寿命
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val isNight = hour >= 22 || hour < 7
        clockTv.setTextColor(if (isNight) Color.parseColor("#A6FFFFFF") else Color.parseColor("#E6FFFFFF"))
        dateTv.setTextColor(if (isNight) Color.parseColor("#78FFFFFF") else Color.parseColor("#CCFFFFFF"))
        weatherTv.setTextColor(if (isNight) Color.parseColor("#66FFFFFF") else Color.parseColor("#99FFFFFF"))

        // OLED 防烧屏循环像素位移（每分钟平滑微移 ±8dp）
        val (dxDp, dyDp) = pixelShiftOffsets[shiftStep % pixelShiftOffsets.size]
        shiftStep++
        contentRoot.animate()
            .translationX(dxDp * density)
            .translationY(dyDp * density)
            .setDuration(450L)
            .start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration?) {
        super.onConfigurationChanged(newConfig)
        reassertFlexStatusBarIfNeeded()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) {
            reassertFlexStatusBarIfNeeded()
        }
    }

    private fun reassertFlexStatusBarIfNeeded() {
        if (!isShowingFlex || !desktopActive) return
        setStatusBarHidden(true)
        handler.postDelayed({
            if (isShowingFlex && desktopActive) {
                setStatusBarHidden(true)
            }
        }, 220L)
    }

    override fun onDetachedFromWindow() {
        setDesktopActive(false)
        currentPhotoBmp?.takeIf { !it.isRecycled }?.recycle()
        currentPhotoBmp = null
        super.onDetachedFromWindow()
    }
}
