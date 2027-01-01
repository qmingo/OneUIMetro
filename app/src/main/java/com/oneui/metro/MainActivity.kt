package com.oneui.metro

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.oneui.metro.model.BgPreset
import com.oneui.metro.model.ClassicThemePack
import com.oneui.metro.model.LiveNotice
import com.oneui.metro.model.MediaState
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.OuterScreenStyle
import com.oneui.metro.model.PeopleAvatarItem
import com.oneui.metro.model.ThemeStyle
import com.oneui.metro.model.WeatherData
import com.oneui.metro.service.PeopleCollector
import com.oneui.metro.service.PhotosCollector
import com.oneui.metro.service.UpdateChecker
import com.oneui.metro.service.WeatherFetcher
import com.oneui.metro.ui.MetroHomeOverlay
import com.oneui.metro.ui.MetroParallaxBackdrop
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var config: MetroConfig
    private lateinit var rootContainer: LinearLayout
    private lateinit var previewOverlay: MetroHomeOverlay
    private lateinit var panelScroll: ScrollView
    private lateinit var dividerView: View

    private val outerStyleButtons = mutableMapOf<OuterScreenStyle, TextView>()
    private val appearanceButtons = mutableMapOf<com.oneui.metro.model.ColorAppearance, TextView>()
    private var wp8GutterSwitchRow: View? = null
    private val bgPresetCards = mutableMapOf<BgPreset, FrameLayout>()
    private val accentSwatchViews = mutableListOf<View>()
    private var uniformColorToggle: MetroToggleSwitch? = null
    private var checkUpdateBtn: TextView? = null
    private var latestReleaseCache: UpdateChecker.ReleaseInfo? = null
    @Volatile
    private var restartAckReceived = false
    private var permSummaryLabel: TextView? = null
    private val permStatusBadges = linkedMapOf<String, TextView>()
    private val autoSaveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var hasPendingAutoSave = false
    private val autoSaveRunnable = Runnable {
        hasPendingAutoSave = false
        config.saveTo(MetroConfig.getModulePrefs(this))
        MetroConfig.broadcastReload(this, config)
    }

    private fun commitConfigChange(newConfig: MetroConfig, immediate: Boolean = false) {
        config = newConfig
        previewOverlay.updateConfig(config)
        autoSaveHandler.removeCallbacks(autoSaveRunnable)
        if (immediate) {
            hasPendingAutoSave = false
            config.saveTo(MetroConfig.getModulePrefs(this))
            MetroConfig.broadcastReload(this, config)
        } else {
            hasPendingAutoSave = true
            autoSaveHandler.postDelayed(autoSaveRunnable, 120L)
        }
    }
    private var backCallback: Any? = null
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private val previewLiveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MetroConfig.ACTION_LIVE_NOTIFICATION -> {
                    val pkg = intent.getStringExtra(MetroConfig.EXTRA_PKG) ?: return
                    val removed = intent.getBooleanExtra(MetroConfig.EXTRA_REMOVED, false)
                    val count = intent.getIntExtra(MetroConfig.EXTRA_COUNT, 0)
                    val title = intent.getStringExtra(MetroConfig.EXTRA_TITLE).orEmpty()
                    val text = intent.getStringExtra(MetroConfig.EXTRA_TEXT).orEmpty()
                    previewOverlay.onLiveNoticeUpdate(LiveNotice(pkg, title, text, count), removed)
                }
                MetroConfig.ACTION_MEDIA_UPDATE -> {
                    val state = MediaState(
                        title = intent.getStringExtra(MetroConfig.EXTRA_TITLE).orEmpty(),
                        artist = intent.getStringExtra(MetroConfig.EXTRA_ARTIST).orEmpty(),
                        isPlaying = intent.getBooleanExtra(MetroConfig.EXTRA_PLAYING, false),
                        packageName = intent.getStringExtra(MetroConfig.EXTRA_PKG).orEmpty(),
                        albumArtBytes = intent.getByteArrayExtra(MetroConfig.EXTRA_ALBUM_ART)
                    )
                    previewOverlay.updateMediaState(state)
                }
                MetroConfig.ACTION_RESTART_LAUNCHER_ACK -> {
                    restartAckReceived = true
                }
                MetroConfig.ACTION_WEATHER_UPDATE -> {
                    WeatherData.fromBundle(intent.extras)?.let { previewOverlay.updateWeather(it) }
                }
                MetroConfig.ACTION_PEOPLE_UPDATE -> {
                    @Suppress("DEPRECATION")
                    val bundles = intent.getParcelableArrayListExtra<Bundle>(MetroConfig.EXTRA_PEOPLE_LIST)
                    val items = bundles?.mapNotNull { PeopleAvatarItem.fromBundle(it) }.orEmpty()
                    if (items.isNotEmpty()) previewOverlay.updatePeople(items)
                }
                MetroConfig.ACTION_PHOTOS_UPDATE -> {
                    @Suppress("DEPRECATION")
                    val bundles = intent.getParcelableArrayListExtra<Bundle>(MetroConfig.EXTRA_PHOTOS_LIST)
                    val photos = bundles?.mapNotNull { it.getByteArray("img") }.orEmpty()
                    if (photos.isNotEmpty()) previewOverlay.updatePhotos(photos)
                }
                MetroConfig.ACTION_WALLPAPER_UPDATE -> {
                    val bytes = intent.getByteArrayExtra(MetroConfig.EXTRA_WALLPAPER_BYTES)
                    previewOverlay.updateCustomWallpaper(bytes)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = MetroConfig.getModulePrefs(this)
        config = MetroConfig.loadFrom(prefs)

        val d = resources.displayMetrics.density
        rootContainer = LinearLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A101C"))
        }

        rootContainer.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        previewOverlay = MetroHomeOverlay(
            context = this,
            config = config,
            isPreviewMode = true,
            onOverlayModalChanged = { shouldIntercept ->
                updatePreviewBackCallback(shouldIntercept)
            }
        )
        dividerView = View(this).apply {
            setBackgroundColor(Color.parseColor("#24FFFFFF"))
        }

        val panel = buildControlPanel(d)
        panelScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#0E1525"))
            addView(panel, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        rootContainer.addView(previewOverlay)
        rootContainer.addView(dividerView)
        rootContainer.addView(panelScroll)
        applyResponsiveLayout()
        setContentView(rootContainer)

        val filter = IntentFilter().apply {
            addAction(MetroConfig.ACTION_LIVE_NOTIFICATION)
            addAction(MetroConfig.ACTION_MEDIA_UPDATE)
            addAction(MetroConfig.ACTION_WEATHER_UPDATE)
            addAction(MetroConfig.ACTION_RESTART_LAUNCHER_ACK)
            addAction(MetroConfig.ACTION_PEOPLE_UPDATE)
            addAction(MetroConfig.ACTION_PHOTOS_UPDATE)
            addAction(MetroConfig.ACTION_WALLPAPER_UPDATE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(previewLiveReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(previewLiveReceiver, filter)
        }
        MetroConfig.requestLiveSync(this)
        triggerInitialWeatherAndPeopleSync()
        if (UpdateChecker.shouldRunSilentCheck(this)) {
            checkForUpdates(manual = false)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionCheckUI()
    }

    override fun onPause() {
        if (hasPendingAutoSave) {
            autoSaveHandler.removeCallbacks(autoSaveRunnable)
            hasPendingAutoSave = false
            config.saveTo(MetroConfig.getModulePrefs(this))
            MetroConfig.broadcastReload(this, config)
        }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    private fun applyResponsiveLayout() {
        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val isWide = widthDp >= 540f

        if (isWide) {
            // 折叠屏展开态 / 平板横屏：左实时预览 + 右控制面板 双栏工作台布局
            rootContainer.orientation = LinearLayout.HORIZONTAL
            previewOverlay.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.08f)
            dividerView.layoutParams = LinearLayout.LayoutParams(1, ViewGroup.LayoutParams.MATCH_PARENT)
            panelScroll.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        } else {
            // 折叠外屏 / 竖屏手机：上预览 + 下控制面板
            rootContainer.orientation = LinearLayout.VERTICAL
            previewOverlay.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.92f)
            dividerView.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            panelScroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.08f)
        }
        rootContainer.requestLayout()
    }

    private fun buildControlPanel(d: Float): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * d).toInt()
            setPadding(pad, (14 * d).toInt(), pad, (24 * d).toInt())
        }

        // 顶部标题
        val headerTitle = TextView(this).apply {
            text = "OneUI Metro 个性化"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding(0, 0, 0, (10 * d).toInt())
        }
        panel.addView(headerTitle)

        // 主保存热更新按钮置顶便于快速生效
        val applyBtn = Button(this).apply {
            text = "返回桌面查看（修改已自动实时生效）"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = 4 * d
                setColor(Color.parseColor("#0078D7"))
            }
            setOnClickListener {
                commitConfigChange(config, immediate = true)
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            }
        }
        panel.addView(
            applyBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * d).toInt()).apply {
                bottomMargin = (6 * d).toInt()
            }
        )
        panel.addView(
            TextView(this).apply {
                text = "提示：切到原生 One UI 桌面后，轻点或左滑屏幕右侧微光竖条（或点上方蓝色按钮）即可随时返回 Metro 桌面。"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (14 * d).toInt()
            }
        )

        // 分区 1：桌面行为开关（全部采用高对比 Win8 矩形开关，修改即刻自动同步）
        panel.addView(makeSectionTitle("桌面行为"))
        panel.addView(makeMetroSwitchRow("接管三星 One UI Home 桌面", config.enabled) { checked ->
            commitConfigChange(config.copy(enabled = checked), immediate = true)
        })
        panel.addView(makeMetroSwitchRow("自动提取应用图标主色", config.autoIconColor) { checked ->
            commitConfigChange(config.copy(autoIconColor = checked), immediate = true)
        })
        if (isFoldableOrTabletDevice()) {
            panel.addView(makeMetroSwitchRow("展开大屏启用 Win8 横向分组", config.horizontalOnWide) { checked ->
                commitConfigChange(config.copy(horizontalOnWide = checked), immediate = true)
            })
        }
        panel.addView(makeMetroSwitchRow("动态磁贴翻转与 Peek 动效", config.liveFlipEnabled) { checked ->
            commitConfigChange(config.copy(liveFlipEnabled = checked), immediate = true)
        })
        panel.addView(makeMetroSwitchRow("回桌面磁贴瀑布流入场动画", config.entranceAnimEnabled) { checked ->
            commitConfigChange(config.copy(entranceAnimEnabled = checked), immediate = true)
        })
        panel.addView(makeMetroSwitchRow("Metro 纯白极简剪影图标（自动去底框）", config.monochromeIcons) { checked ->
            commitConfigChange(config.copy(monochromeIcons = checked), immediate = true)
        })
        panel.addView(makeMetroSwitchRow("天气自动获取当前位置", config.autoLocateWeather) { checked ->
            commitConfigChange(config.copy(autoLocateWeather = checked), immediate = true)
            triggerInitialWeatherAndPeopleSync()
        })
        // 手动指定天气城市（关闭自动定位时生效，开启自动定位时亦作为可靠兜底）
        val weatherCityRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            isClickable = true
            isFocusable = true
        }
        val weatherCityTitle = TextView(this).apply {
            text = "天气默认城市（手动指定 / 定位兜底）"
            setTextColor(Color.parseColor("#E6EDF7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        }
        val weatherCityValue = TextView(this).apply {
            text = "${config.weatherCity} ›"
            setTextColor(Color.parseColor("#60A5FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        weatherCityRow.addView(weatherCityTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        weatherCityRow.addView(weatherCityValue)
        weatherCityRow.setOnClickListener {
            showWeatherCityDialog { newCity ->
                weatherCityValue.text = "$newCity ›"
            }
        }
        panel.addView(weatherCityRow)
        panel.addView(makeMetroSwitchRow("隐藏桌面底部导航小白条（沉浸模式）", config.hideNavBar) { checked ->
            commitConfigChange(config.copy(hideNavBar = checked), immediate = true)
            if (checked) {
                Toast.makeText(this, "已隐藏底部小白条（若仍误触三星钱包，请在三星钱包→设置→快速访问中关闭主屏幕）", Toast.LENGTH_LONG).show()
            }
        })
        panel.addView(makeMetroSwitchRow("双击桌面空白处息屏锁屏", config.doubleTapToSleep) { checked ->
            commitConfigChange(config.copy(doubleTapToSleep = checked), immediate = true)
        })
        if (hasHingeSensor()) {
            panel.addView(makeMetroSwitchRow("折叠屏 90° 悬停防烧屏摆件模式", config.flexDeskClockEnabled) { checked ->
                commitConfigChange(config.copy(flexDeskClockEnabled = checked), immediate = true)
            })
            panel.addView(makeMetroSwitchRow("悬停摆件显示相册轮播（25秒静赏省电）", config.flexDeskShowAlbum) { checked ->
                commitConfigChange(config.copy(flexDeskShowAlbum = checked), immediate = true)
            })
            val batteryProtectRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (6 * d).toInt(), 0, (10 * d).toInt())
                isClickable = true
                isFocusable = true
                val t = TextView(this@MainActivity).apply {
                    text = "🔋 悬停长插电护电池（前往三星电池保护设置）"
                    setTextColor(Color.parseColor("#93C5FD"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                }
                val arrow = TextView(this@MainActivity).apply {
                    text = "设置 ›"
                    setTextColor(Color.parseColor("#60A5FA"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.DEFAULT_BOLD
                }
                addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(arrow)
                setOnClickListener { openSamsungBatteryProtectSettings() }
            }
            panel.addView(batteryProtectRow)
        }

        // 经典怀旧一键主题套装（Lumia / Zune / Surface / WP7）
        panel.addView(makeSectionTitle("Lumia / Zune 经典一键主题套装"))
        val themePackScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val themePackStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        ClassicThemePack.entries.forEach { pack ->
            val packCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(pack.previewColor)
                setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                isClickable = true
                isFocusable = true
                val titleTv = TextView(this@MainActivity).apply {
                    text = pack.title
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                }
                val subTv = TextView(this@MainActivity).apply {
                    text = pack.subtitle
                    setTextColor(Color.argb(220, 255, 255, 255))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    maxLines = 1
                    setPadding(0, (2 * d).toInt(), 0, 0)
                }
                addView(titleTv)
                addView(subTv)
                setOnClickListener {
                    commitConfigChange(
                        config.copy(
                            bgPreset = pack.bgPreset,
                            uniformSystemTileColor = pack.uniformSystemTileColor,
                            accentColorIndex = pack.accentColorIndex,
                            tileAlphaPercent = pack.tileAlphaPercent,
                            monochromeIcons = pack.monochromeIcons
                        ),
                        immediate = true
                    )
                    Toast.makeText(
                        this@MainActivity,
                        if (pack == ClassicThemePack.DEFAULT_COLORFUL) "已恢复默认多彩 Metro 风格" else "已一键应用「${pack.title}」主题套装",
                        Toast.LENGTH_SHORT
                    ).show()
                    recreate()
                }
            }
            themePackStrip.addView(
                packCard,
                LinearLayout.LayoutParams((152 * d).toInt(), (58 * d).toInt()).apply {
                    rightMargin = (8 * d).toInt()
                }
            )
        }
        themePackScroll.addView(themePackStrip)
        panel.addView(themePackScroll)

        // 分区 2：Win8.1 官方抽象背景选择 + 自定义背景图
        panel.addView(makeSectionTitle("Win8 官方抽象背景"))
        val bgScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val bgStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        val cardW = (84 * d).toInt()
        val cardH = (56 * d).toInt()
        BgPreset.entries.forEachIndexed { idx, preset ->
            val card = FrameLayout(this).apply {
                val preview = MetroParallaxBackdrop(this@MainActivity).apply {
                    setPreset(preset, solidBase = true)
                }
                addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

                val lbl = TextView(this@MainActivity).apply {
                    text = preset.label
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setBackgroundColor(Color.parseColor("#88000000"))
                    setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
                }
                addView(lbl, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

                setOnClickListener {
                    MetroConfig.broadcastWallpaper(this@MainActivity, null)
                    previewOverlay.updateCustomWallpaper(null)
                    commitConfigChange(config.copy(bgPreset = preset), immediate = true)
                    refreshBgPresetCards()
                }
            }
            bgPresetCards[preset] = card
            val lp = LinearLayout.LayoutParams(cardW, cardH).apply {
                if (idx > 0) marginStart = (8 * d).toInt()
            }
            bgStrip.addView(card, lp)
        }
        bgScroll.addView(bgStrip)
        panel.addView(bgScroll)
        refreshBgPresetCards()

        val bgRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pickBgBtn = makeSecondaryButton("从相册自定义背景") {
            runCatching {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, 2001)
            }
        }
        val clearBgBtn = makeSecondaryButton("清除自定义图") {
            MetroConfig.broadcastWallpaper(this, null)
            previewOverlay.updateCustomWallpaper(null)
            Toast.makeText(this, "已切回 Win8 内置抽象背景", Toast.LENGTH_SHORT).show()
        }
        bgRow.addView(pickBgBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f))
        bgRow.addView(clearBgBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f).apply { marginStart = (8 * d).toInt() })
        panel.addView(bgRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (6 * d).toInt()
        })

        // 顶栏自定义用户名与正方形头像
        panel.addView(makeSectionTitle("开始屏幕右上角用户信息（仅 Win8 分组模式生效）"))
        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameInput = EditText(this).apply {
            hint = "留空默认显示品牌名 (${Build.BRAND.replaceFirstChar { it.uppercase() }})"
            setText(config.userName)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 4 * d
                setColor(Color.parseColor("#1E293B"))
                setStroke(1, Color.parseColor("#33FFFFFF"))
            }
        }
        val saveNameBtn = makeSecondaryButton("应用昵称") {
            val newName = nameInput.text.toString().trim()
            config = config.copy(userName = newName)
            config.saveTo(MetroConfig.getModulePrefs(this))
            MetroConfig.broadcastReload(this, config)
            previewOverlay.updateConfig(config)
            Toast.makeText(this, if (newName.isEmpty()) "已恢复默认设备名" else "已更新显示名称：$newName", Toast.LENGTH_SHORT).show()
        }
        nameRow.addView(nameInput, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1.5f))
        nameRow.addView(saveNameBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 0.7f).apply { marginStart = (8 * d).toInt() })
        panel.addView(nameRow)

        val avatarRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pickAvatarBtn = makeSecondaryButton("从相册自选头像") {
            runCatching {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, 2002)
            }
        }
        val clearAvatarBtn = makeSecondaryButton("恢复默认首字头像") {
            MetroConfig.broadcastUserAvatar(this, null)
            previewOverlay.updateUserAvatar(null)
            Toast.makeText(this, "已恢复默认首字母头像", Toast.LENGTH_SHORT).show()
        }
        avatarRow.addView(pickAvatarBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f))
        avatarRow.addView(clearAvatarBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f).apply { marginStart = (8 * d).toInt() })
        panel.addView(avatarRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (6 * d).toInt()
        })

        // 分区 3：风格、WP7 / Win8.1 官方强调色、圆角与透明度
        val accentTitleTv = makeSectionTitle("主题强调色（WP7 / WP8 / Win8 官方色板）")
        panel.addView(accentTitleTv)
        val (uRow, uToggle) = makeMetroSwitchRowWithControl("系统纯色磁贴使用统一颜色", config.uniformSystemTileColor) { checked ->
            commitConfigChange(config.copy(uniformSystemTileColor = checked), immediate = true)
        }
        uniformColorToggle = uToggle
        panel.addView(uRow)

        val accentScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val accentStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        accentSwatchViews.clear()
        val swatchSize = (32 * d).toInt()
        MetroConfig.WIN81_ACCENT_COLORS.forEachIndexed { idx, _ ->
            val v = View(this).apply {
                setOnClickListener {
                    val colorName = MetroConfig.ACCENT_COLOR_NAMES.getOrElse(idx) { "" }
                    accentTitleTv.text = "主题强调色：$colorName"
                    commitConfigChange(config.copy(accentColorIndex = idx), immediate = true)
                    refreshAccentSwatches()
                }
            }
            accentSwatchViews.add(v)
            val lp = LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                if (idx > 0) marginStart = (8 * d).toInt()
            }
            accentStrip.addView(v, lp)
        }
        accentScroll.addView(accentStrip)
        panel.addView(accentScroll)
        refreshAccentSwatches()

        val styleTitle = if (isFoldableOrTabletDevice()) {
            "竖屏桌面风格（折叠屏外屏；大屏保持 Win8 横向）"
        } else {
            "桌面风格"
        }
        panel.addView(makeSectionTitle(styleTitle))
        val outerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        OuterScreenStyle.entries.forEachIndexed { idx, style ->
            val chip = TextView(this).apply {
                text = style.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, (9 * d).toInt(), 0, (9 * d).toInt())
                setOnClickListener {
                    commitConfigChange(config.copy(outerStyle = style), immediate = true)
                    refreshOuterStyleChips()
                }
            }
            outerStyleButtons[style] = chip
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = (8 * d).toInt()
            }
            outerRow.addView(chip, lp)
        }
        panel.addView(outerRow)
        val (gutterRow, _) = makeMetroSwitchRowWithControl("WP8 缝隙遮罩（仅磁贴内透底；关闭则全屏铺满背景）", config.wp8BlackGutterMask) { checked ->
            commitConfigChange(config.copy(wp8BlackGutterMask = checked), immediate = true)
        }
        wp8GutterSwitchRow = gutterRow
        panel.addView(gutterRow)
        panel.addView(makeMetroSwitchRow("分时段自动切换氛围壁纸（早晨曦 / 午晴空 / 晚夜空）", config.autoTimeWallpaper) { checked ->
            commitConfigChange(config.copy(autoTimeWallpaper = checked), immediate = true)
        })
        refreshOuterStyleChips()

        panel.addView(makeSectionTitle("明暗外观（支持跟随系统自动切换）"))
        val appearanceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        com.oneui.metro.model.ColorAppearance.entries.forEachIndexed { idx, mode ->
            val chip = TextView(this).apply {
                text = mode.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, (9 * d).toInt(), 0, (9 * d).toInt())
                setOnClickListener {
                    commitConfigChange(config.copy(appearance = mode), immediate = true)
                    refreshAppearanceChips()
                }
            }
            appearanceButtons[mode] = chip
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = (8 * d).toInt()
            }
            appearanceRow.addView(chip, lp)
        }
        panel.addView(appearanceRow)
        refreshAppearanceChips()

        val (aRow, _, _) = makeSliderRow("磁贴不透明度（WP8 调低透壁纸）", config.tileAlphaPercent, MetroConfig.MIN_ALPHA_PERCENT, 100, "%") { v ->
            commitConfigChange(config.copy(tileAlphaPercent = v), immediate = false)
        }
        panel.addView(aRow)

        // 分区 4：动态磁贴权限体检（适配新机首次安装）
        panel.addView(makeSectionTitle("动态磁贴权限体检（点击未授权项可一键开启）"))
        permStatusBadges.clear()
        val permCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (12 * d).toInt()
            setPadding(pad, (10 * d).toInt(), pad, (10 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8 * d
                setColor(Color.parseColor("#141E33"))
                setStroke(1, Color.parseColor("#24FFFFFF"))
            }
        }
        val summaryHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        permSummaryLabel = TextView(this).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val grantAllBtn = TextView(this).apply {
            text = "一键授权全部"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 6 * d
                setColor(Color.parseColor("#0284C7"))
            }
            setOnClickListener { requestAllMissingRuntimePermissions() }
        }
        summaryHeader.addView(permSummaryLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        summaryHeader.addView(grantAllBtn)
        permCard.addView(summaryHeader)

        fun addPermRow(key: String, title: String, desc: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
                setOnClickListener { onClick() }
            }
            val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val titleTv = TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            }
            val descTv = TextView(this).apply {
                text = desc
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            }
            leftCol.addView(titleTv)
            leftCol.addView(descTv)
            val badge = TextView(this).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            }
            permStatusBadges[key] = badge
            row.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(badge)
            permCard.addView(row)
        }

        addPermRow("notif", "通知与音乐监听", "微信消息摘要、未读角标、音乐封面控制") {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        addPermRow("location", "定位权限", "自动识别所在城市与实时天气预报") {
            if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                triggerInitialWeatherAndPeopleSync()
                Toast.makeText(this, "已授权定位，正在更新当前城市天气...", Toast.LENGTH_SHORT).show()
            } else {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1002)
            }
        }
        addPermRow("calendar", "日历权限", "日历磁贴显示今日日程与提醒") {
            if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
                MetroConfig.requestLiveSync(this)
                Toast.makeText(this, "已授权日历，正在同步日程...", Toast.LENGTH_SHORT).show()
            } else {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1003)
            }
        }
        addPermRow("photos", "相册权限", "相册动态磁贴实拍照片轮播") {
            val photoPerm = photoRuntimePermission()
            if (checkSelfPermission(photoPerm) == PackageManager.PERMISSION_GRANTED) {
                MetroConfig.requestLiveSync(this)
                Toast.makeText(this, "已授权相册，正在同步照片...", Toast.LENGTH_SHORT).show()
            } else {
                requestPermissions(arrayOf(photoPerm), 1004)
            }
        }
        panel.addView(permCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (4 * d).toInt()
        })
        refreshPermissionCheckUI()

        val toolRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val resetPinsBtn = makeSecondaryButton("重置磁贴布局") {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("确认重置磁贴布局？")
                .setMessage("将恢复默认磁贴排列，当前自定义磁贴顺序和分组会被重置（可先在 Charm Bar 中备份布局）。")
                .setPositiveButton("确定重置") { _, _ ->
                    previewOverlay.resetPinsToDefault()
                    MetroConfig.broadcastResetPins(this)
                    Toast.makeText(this, "已重置默认磁贴布局并同步桌面", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }
        val resetCbBtn = makeSecondaryButton("恢复桌面加载") {
            MetroConfig.broadcastResetCircuitBreaker(this)
            Toast.makeText(this, "已清除异常保护记录，正在尝试重新加载 Metro 桌面", Toast.LENGTH_SHORT).show()
        }
        toolRow.addView(resetPinsBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f))
        toolRow.addView(resetCbBtn, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f).apply { marginStart = (8 * d).toInt() })
        panel.addView(toolRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (8 * d).toInt()
        })

        val curVer = UpdateChecker.getCurrentVersionName(this)
        val actionRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val restartBtn = makeSecondaryButton("🔄 重启主屏幕") {
            restartOneUiLauncher()
        }
        val updBtn = makeSecondaryButton("检查更新 (v$curVer)") {
            val cached = latestReleaseCache
            if (cached != null && UpdateChecker.isNewerVersion(cached.versionName, curVer)) {
                showUpdateAvailableDialog(cached, curVer)
            } else {
                checkForUpdates(manual = true)
            }
        }
        checkUpdateBtn = updBtn
        actionRow2.addView(restartBtn, LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f))
        actionRow2.addView(updBtn, LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f).apply { marginStart = (8 * d).toInt() })
        panel.addView(actionRow2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (8 * d).toInt()
        })

        return panel
    }

    /** 三级渐进式重启 One UI 主屏幕：免 Root 广播自重启 -> Root 强停兜底 -> 跳转应用信息页手动强停 */
    private fun restartOneUiLauncher() {
        restartAckReceived = false
        MetroConfig.broadcastRestartLauncher(this)
        Toast.makeText(this, "正在重启 One UI 主屏幕...", Toast.LENGTH_SHORT).show()
        autoSaveHandler.postDelayed({
            if (restartAckReceived || isFinishing || isDestroyed) return@postDelayed
            bgExecutor.execute {
                val rootOk = runCatching {
                    val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "am force-stop ${MetroConfig.TARGET_LAUNCHER}"))
                    proc.waitFor() == 0
                }.getOrDefault(false)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (rootOk) {
                        Toast.makeText(this, "已通过 Root 重启 One UI 主屏幕", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "请点击「强行停止」重启 One UI 主屏幕使更新生效", Toast.LENGTH_LONG).show()
                        runCatching {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = android.net.Uri.parse("package:${MetroConfig.TARGET_LAUNCHER}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }
                    }
                }
            }
        }, 380L)
    }

    private fun checkForUpdates(manual: Boolean) {
        val curVer = UpdateChecker.getCurrentVersionName(this)
        if (manual) {
            Toast.makeText(this, "正在检查新版本...", Toast.LENGTH_SHORT).show()
            checkUpdateBtn?.text = "⏳ 正在检查更新..."
        }
        bgExecutor.execute {
            val info = UpdateChecker.fetchLatestRelease()
            UpdateChecker.markCheckedNow(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (info == null) {
                    checkUpdateBtn?.text = "🔄 检查更新（当前 v$curVer）"
                    if (manual) {
                        Toast.makeText(this, "暂时无法连接 GitHub，请稍后重试或检查网络", Toast.LENGTH_LONG).show()
                    }
                    return@runOnUiThread
                }
                latestReleaseCache = info
                if (UpdateChecker.isNewerVersion(info.versionName, curVer)) {
                    checkUpdateBtn?.apply {
                        text = "✨ 发现新版本 ${info.tagName} · 点击更新"
                        setTextColor(Color.parseColor("#38BDF8"))
                    }
                    if (manual) {
                        showUpdateAvailableDialog(info, curVer)
                    }
                } else {
                    checkUpdateBtn?.text = "✓ 已是最新版本（v$curVer）"
                    if (manual) {
                        Toast.makeText(this, "当前 v$curVer 已是最新版本", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun showUpdateAvailableDialog(info: UpdateChecker.ReleaseInfo, curVer: String) {
        val notes = info.releaseNotes.ifBlank { "前往发布页查看更新详情并下载安装包。" }
            .take(1200)
        runCatching {
            AlertDialog.Builder(this)
                .setTitle("发现新版本 ${info.tagName}（当前 v$curVer）")
                .setMessage(notes)
                .setPositiveButton("直接下载安装包") { _, _ ->
                    val url = info.apkDownloadUrl ?: info.htmlUrl
                    openBrowserUrl(url)
                }
                .setNeutralButton("前往 GitHub 发布页") { _, _ ->
                    openBrowserUrl(info.htmlUrl)
                }
                .setNegativeButton("稍后再说", null)
                .show()
        }
    }

    private fun openBrowserUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure {
            Toast.makeText(this, "无法打开链接：$url", Toast.LENGTH_SHORT).show()
        }
    }

    private fun makeSectionTitle(title: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, (12 * d).toInt(), 0, (4 * d).toInt())
        }
    }

    private fun makeMetroSwitchRow(title: String, initial: Boolean, onChanged: (Boolean) -> Unit): LinearLayout {
        return makeMetroSwitchRowWithControl(title, initial, onChanged).first
    }

    private fun makeMetroSwitchRowWithControl(
        title: String,
        initial: Boolean,
        onChanged: (Boolean) -> Unit
    ): Pair<LinearLayout, MetroToggleSwitch> {
        val d = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
        }
        val label = TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        val toggle = MetroToggleSwitch(this, initial, onChanged)
        row.setOnClickListener { toggle.toggle() }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle)
        return row to toggle
    }

    private fun refreshAccentSwatches() {
        val d = resources.displayMetrics.density
        val selStroke = (2.5f * d).toInt().coerceAtLeast(2)
        accentSwatchViews.forEachIndexed { idx, v ->
            val selected = idx == config.accentColorIndex
            val color = MetroConfig.WIN81_ACCENT_COLORS[idx]
            v.background = GradientDrawable().apply {
                setColor(color)
                setStroke(
                    if (selected) selStroke else 1,
                    if (selected) Color.WHITE else Color.parseColor("#44FFFFFF")
                )
            }
        }
    }

    private fun refreshBgPresetCards() {
        val d = resources.displayMetrics.density
        val strokePx = (2.5f * d).toInt().coerceAtLeast(2)
        bgPresetCards.forEach { (preset, card) ->
            val selected = preset == config.bgPreset
            card.foreground = if (selected) {
                GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(strokePx, Color.WHITE)
                }
            } else {
                GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(1, Color.parseColor("#33FFFFFF"))
                }
            }
        }
    }

    private fun refreshOuterStyleChips() {
        val d = resources.displayMetrics.density
        outerStyleButtons.forEach { (style, tv) ->
            val selected = (style == config.outerStyle)
            tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#94A3B8"))
            tv.background = GradientDrawable().apply {
                cornerRadius = 4 * d
                setColor(if (selected) Color.parseColor("#0078D7") else Color.parseColor("#1E293B"))
            }
        }
        wp8GutterSwitchRow?.visibility = if (config.outerStyle == OuterScreenStyle.WP8) View.VISIBLE else View.GONE
    }

    private fun refreshAppearanceChips() {
        val d = resources.displayMetrics.density
        appearanceButtons.forEach { (mode, tv) ->
            val selected = (mode == config.appearance)
            tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#94A3B8"))
            tv.background = GradientDrawable().apply {
                cornerRadius = 4 * d
                setColor(if (selected) Color.parseColor("#0078D7") else Color.parseColor("#1E293B"))
            }
        }
    }

    private fun makeSecondaryButton(label: String, onClick: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = GradientDrawable().apply {
                cornerRadius = 4 * d
                setColor(Color.parseColor("#1E293B"))
                setStroke(1, Color.parseColor("#33FFFFFF"))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeSliderRow(
        title: String,
        initial: Int,
        minVal: Int,
        maxVal: Int,
        unit: String,
        onChange: (Int) -> Unit
    ): Triple<LinearLayout, TextView, SeekBar> {
        val d = resources.displayMetrics.density
        val clampedInitial = initial.coerceIn(minVal, maxVal)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
        }
        val label = TextView(this).apply {
            text = "$title: $clampedInitial$unit"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            width = (126 * d).toInt()
        }
        val seek = SeekBar(this).apply {
            min = minVal
            max = maxVal
            progress = clampedInitial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    label.text = "$title: $progress$unit"
                    if (fromUser) onChange(progress)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        row.addView(label)
        row.addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return Triple(row, label, seek)
    }

    private fun showWeatherCityDialog(onUpdated: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(config.weatherCity)
            setSelection(text.length)
            hint = "输入城市名（如：上海、深圳、成都）"
            isSingleLine = true
        }
        val box = FrameLayout(this).apply {
            val pad = (18 * resources.displayMetrics.density).toInt()
            setPadding(pad, (10 * resources.displayMetrics.density).toInt(), pad, 0)
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle("设置天气城市")
            .setMessage("关闭“自动获取当前位置”时将直接使用该城市；开启自动定位时，定位失败将回退到该城市。")
            .setView(box)
            .setPositiveButton("确定") { _, _ ->
                val cityQuery = input.text.toString().trim()
                if (cityQuery.isEmpty()) return@setPositiveButton
                Toast.makeText(this, "正在解析「$cityQuery」...", Toast.LENGTH_SHORT).show()
                bgExecutor.execute {
                    val geo = WeatherFetcher.geocodeCity(cityQuery)
                    runOnUiThread {
                        if (geo == null) {
                            Toast.makeText(this, "未找到「$cityQuery」，请检查网络或尝试完整城市名", Toast.LENGTH_SHORT).show()
                            return@runOnUiThread
                        }
                        commitConfigChange(
                            config.copy(
                                weatherCity = geo.name,
                                weatherLat = geo.lat,
                                weatherLon = geo.lon
                            ),
                            immediate = true
                        )
                        onUpdated(geo.name)
                        Toast.makeText(this, "已设置天气城市为「${geo.name}」", Toast.LENGTH_SHORT).show()
                        triggerInitialWeatherAndPeopleSync()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun triggerInitialWeatherAndPeopleSync() {
        bgExecutor.execute {
            val resolved = if (config.autoLocateWeather) WeatherFetcher.resolveCurrentLocation(this) else null
            val targetCity = resolved?.name ?: config.weatherCity
            val targetLat = resolved?.lat ?: config.weatherLat
            val targetLon = resolved?.lon ?: config.weatherLon
            val weather = WeatherFetcher.fetchWeather(targetCity, targetLat, targetLon)
            if (weather != null) MetroConfig.broadcastWeather(this, weather)
            val people = PeopleCollector.collectAll(this)
            if (people.isNotEmpty()) MetroConfig.broadcastPeople(this, people)
            val photos = PhotosCollector.collectRecentPhotos(this, maxCount = 8)
            if (photos.isNotEmpty()) MetroConfig.broadcastPhotos(this, photos)
        }
    }

    private fun syncPeopleNow() {
        bgExecutor.execute {
            val people = PeopleCollector.collectAll(this)
            runOnUiThread {
                if (people.isNotEmpty()) {
                    MetroConfig.broadcastPeople(this, people)
                    Toast.makeText(this, "已同步 ${people.size} 位联系人到人脉磁贴", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "未读取到联系人，可等待社交通知自动收集头像", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onDestroy() {
        updatePreviewBackCallback(false)
        runCatching { unregisterReceiver(previewLiveReceiver) }
        super.onDestroy()
    }

    private fun updatePreviewBackCallback(register: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (register) {
            if (backCallback != null) return
            val cb = OnBackInvokedCallback {
                previewOverlay.handleBackPress()
            }
            runCatching {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                    cb
                )
                backCallback = cb
            }
        } else {
            val cb = backCallback as? OnBackInvokedCallback ?: return
            backCallback = null
            runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb) }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (previewOverlay.handleBackPress()) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun openSamsungBatteryProtectSettings() {
        val candidates = listOf(
            Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.setting.ProtectBatteryActivity"),
            Intent().setClassName("com.samsung.android.sm_cn", "com.samsung.android.sm.battery.ui.setting.ProtectBatteryActivity"),
            Intent("com.samsung.android.sm.ACTION_BATTERY"),
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            val ok = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) {
                Toast.makeText(this, "建议开启「电池保护 → 最大（80%）」长插电更护电池", Toast.LENGTH_LONG).show()
                return
            }
        }
    }

    private fun hasHingeSensor(): Boolean = runCatching {
        val sm = getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager ?: return@runCatching false
        sm.getSensorList(android.hardware.Sensor.TYPE_HINGE_ANGLE).isNotEmpty() ||
            sm.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE, true) != null ||
            sm.getDefaultSensor(65686) != null
    }.getOrDefault(false)

    private fun isFoldableOrTabletDevice(): Boolean {
        val hasHinge = runCatching {
            packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
        }.getOrDefault(false)
        val isLargeScreen = resources.configuration.smallestScreenWidthDp >= 600
        val model = Build.MODEL.orEmpty().uppercase()
        val isSamsungFoldModel = model.contains("FOLD") || model.startsWith("SM-F9") || model.startsWith("SM-W9")
        return hasHinge || isLargeScreen || isSamsungFoldModel
    }

    private fun photoRuntimePermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        return flat.contains(packageName)
    }

    private fun requestAllMissingRuntimePermissions() {
        val wanted = mutableListOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CALENDAR,
            photoRuntimePermission()
        )
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            MetroConfig.requestLiveSync(this)
            triggerInitialWeatherAndPeopleSync()
            if (!isNotificationListenerEnabled()) {
                Toast.makeText(this, "运行时权限已齐全，请在通知访问中勾选 OneUI Metro", Toast.LENGTH_SHORT).show()
                runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            } else {
                Toast.makeText(this, "全部权限已就绪，已触发实时同步", Toast.LENGTH_SHORT).show()
            }
            return
        }
        requestPermissions(missing.toTypedArray(), 1005)
    }

    private fun refreshPermissionCheckUI() {
        if (permStatusBadges.isEmpty()) return
        val d = resources.displayMetrics.density
        val states = mapOf(
            "notif" to isNotificationListenerEnabled(),
            "location" to (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED),
            "calendar" to (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED),
            "photos" to (checkSelfPermission(photoRuntimePermission()) == PackageManager.PERMISSION_GRANTED)
        )
        val grantedCount = states.values.count { it }
        permSummaryLabel?.text = if (grantedCount == states.size) {
            "全部 ${states.size} 项动态磁贴权限已就绪"
        } else {
            "已授权 $grantedCount / ${states.size} 项（点击未授权项开启）"
        }
        states.forEach { (key, granted) ->
            permStatusBadges[key]?.apply {
                text = if (granted) "✓ 已授权" else "去开启"
                setTextColor(if (granted) Color.parseColor("#4ADE80") else Color.parseColor("#FBBF24"))
                background = GradientDrawable().apply {
                    cornerRadius = 5 * d
                    setColor(if (granted) Color.parseColor("#1A22C55E") else Color.parseColor("#24F59E0B"))
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissionCheckUI()
        if (requestCode == 1001 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            syncPeopleNow()
        } else if (requestCode == 1002 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            triggerInitialWeatherAndPeopleSync()
            Toast.makeText(this, "已获得定位权限，正在自动更新当前城市天气...", Toast.LENGTH_SHORT).show()
        } else if (requestCode in setOf(1003, 1004, 1005)) {
            MetroConfig.requestLiveSync(this)
            triggerInitialWeatherAndPeopleSync()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2001 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Toast.makeText(this, "正在应用自定义背景...", Toast.LENGTH_SHORT).show()
            bgExecutor.execute {
                val bytes = decodeWallpaperBytes(uri, maxSide = 1280)
                runOnUiThread {
                    if (bytes != null) {
                        MetroConfig.broadcastWallpaper(this, bytes)
                        previewOverlay.updateCustomWallpaper(bytes)
                        Toast.makeText(this, "自定义背景已同步到桌面", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "图片读取失败，请重试", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } else if (requestCode == 2002 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            bgExecutor.execute {
                val bytes = decodeWallpaperBytes(uri, maxSide = 192)
                runOnUiThread {
                    if (bytes != null) {
                        MetroConfig.broadcastUserAvatar(this, bytes)
                        previewOverlay.updateUserAvatar(bytes)
                        Toast.makeText(this, "自定义头像已同步到桌面", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "头像读取失败，请重试", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun decodeWallpaperBytes(uri: Uri, maxSide: Int = 1280): ByteArray? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decOpts) }
            ?: return@runCatching null
        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
        val outBmp = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        } else {
            bmp
        }
        val baos = ByteArrayOutputStream()
        outBmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        if (outBmp !== bmp) outBmp.recycle()
        bmp.recycle()
        baos.toByteArray()
    }.getOrNull()

    /**
     * 高对比度 Win8 Metro 风格矩形开关（开/关一目了然）
     */
    private class MetroToggleSwitch(
        context: Context,
        initial: Boolean,
        private val onChanged: (Boolean) -> Unit
    ) : LinearLayout(context) {

        private val d = resources.displayMetrics.density
        private var checked = initial
        private val stateText = TextView(context)
        private val track = FrameLayout(context)
        private val thumb = View(context)
        private val trackW = (46 * d).toInt()
        private val trackH = (22 * d).toInt()
        private val thumbW = (14 * d).toInt()
        private val thumbH = (16 * d).toInt()
        private val padPx = (3 * d).toInt()

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { toggle() }

            stateText.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, 0, (8 * d).toInt(), 0)
            }
            track.addView(thumb, FrameLayout.LayoutParams(thumbW, thumbH, Gravity.CENTER_VERTICAL))

            addView(stateText)
            addView(track, LayoutParams(trackW, trackH))
            renderState(animate = false)
        }

        fun toggle() {
            checked = !checked
            renderState(animate = true)
            onChanged(checked)
        }

        fun setCheckedSilently(newChecked: Boolean) {
            if (checked == newChecked) return
            checked = newChecked
            renderState(animate = true)
        }

        private fun renderState(animate: Boolean) {
            stateText.text = if (checked) "开" else "关"
            stateText.setTextColor(if (checked) Color.parseColor("#38BDF8") else Color.parseColor("#64748B"))

            track.background = GradientDrawable().apply {
                setColor(if (checked) Color.parseColor("#0078D7") else Color.parseColor("#1E293B"))
                setStroke(
                    (1.5f * d).toInt().coerceAtLeast(2),
                    if (checked) Color.parseColor("#38BDF8") else Color.parseColor("#64748B")
                )
            }
            thumb.setBackgroundColor(if (checked) Color.WHITE else Color.parseColor("#94A3B8"))

            val targetX = if (checked) (trackW - thumbW - padPx).toFloat() else padPx.toFloat()
            if (animate) {
                thumb.animate().translationX(targetX).setDuration(140L).start()
            } else {
                thumb.translationX = targetX
            }
        }
    }
}
