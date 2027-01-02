package com.oneui.metro.service

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.NewsItem
import com.oneui.metro.model.WeatherData
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class MetroNotificationService : NotificationListenerService() {

    companion object {
        private val SOCIAL_AVATAR_WHITELIST = setOf(
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.tencent.wework",
            "com.alibaba.android.rimet",
            "com.ss.android.lark",
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging",
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "com.whatsapp",
            "jp.naver.line.android",
            "com.discord",
            "com.facebook.orca",
            "org.thoughtcrime.securesms"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var cachedWeather: WeatherData? = null
    private var lastWeatherFetchMs: Long = 0L
    private var cachedNews: List<NewsItem> = emptyList()
    private var lastNewsFetchMs: Long = 0L
    private val customNewsCache = mutableMapOf<String, Pair<Long, List<NewsItem>>>()
    private val lastNoticeSigByPkg = mutableMapOf<String, String>()
    private var lastPeopleAvatarSyncMs: Long = 0L
    private var lastMediaStateSig: String = ""
    private var lastAlbumArtSig: String = ""
    private var lastAlbumArtBytes: ByteArray? = null
    private var lastLiveActivitySig: String = ""

    private val liveActivityPackageCategory = mapOf(
        "com.sankuai.meituan" to "外卖",
        "com.sankuai.meituan.takeoutnew" to "外卖",
        "me.ele" to "外卖",
        "com.jingdong.app.mall" to "外卖",
        "com.sdu.didi.psnger" to "打车",
        "com.didi.es.psnger" to "打车",
        "cn.caocaokeji.user" to "打车",
        "com.t3go.passenger" to "打车",
        "com.autonavi.minimap" to "导航",
        "com.baidu.BaiduMap" to "导航",
        "com.sf.activity" to "快递",
        "com.cainiao.wireless" to "快递",
        "com.MobileTicket" to "高铁",
        "com.umetrip.android.msky.app" to "航班",
        "ctrip.android.view" to "出行"
    )

    private val liveActivityKeywords = listOf(
        "骑手", "配送中", "送达", "已接单", "正在前往", "距您", "距离",
        "已到达", "上车点", "司机", "车牌", "导航中", "正在导航", "前方", "剩余",
        "登机口", "检票口", "派送中", "取件码", "预计送达", "预计到达", "预计上车"
    )

    private fun isDeviceInteractive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        return pm?.isInteractive ?: true
    }

    private var liveActivityScanScheduled = false
    private var lastLiveActivityScanMs = 0L
    private val liveActivityScanRunnable = Runnable {
        liveActivityScanScheduled = false
        lastLiveActivityScanMs = System.currentTimeMillis()
        scanAndBroadcastLiveActivity(force = false)
    }

    private fun scheduleLiveActivityScan() {
        if (!isDeviceInteractive()) return
        val now = System.currentTimeMillis()
        val elapsed = now - lastLiveActivityScanMs
        if (elapsed >= 1_800L && !liveActivityScanScheduled) {
            lastLiveActivityScanMs = now
            scanAndBroadcastLiveActivity(force = false)
            return
        }
        if (!liveActivityScanScheduled) {
            liveActivityScanScheduled = true
            handler.postDelayed(liveActivityScanRunnable, (1_800L - elapsed).coerceIn(300L, 1_800L))
        }
    }

    private val weatherPeriodicRunnable = object : Runnable {
        override fun run() {
            // 熄屏待机期间跳过定位与网络拉取，避免后台无效唤醒耗电；亮屏回桌面时会按需自动刷新
            if (isDeviceInteractive()) {
                syncWeatherAsync(force = false)
                syncNewsAsync(force = false)
                syncCalendarAsync()
            }
            handler.postDelayed(this, 45 * 60_000L)
        }
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushMediaState()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushMediaState()
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        bindActiveController(controllers)
    }

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MetroConfig.ACTION_REQUEST_LIVE_SYNC -> {
                    syncAllActiveNotifications(force = true)
                    scanAndBroadcastLiveActivity(force = true)
                    refreshMediaSessions(force = true)
                    syncWeatherAsync(force = false)
                    syncNewsAsync(force = false)
                    syncCalendarAsync()
                    syncPeopleAsync()
                    syncPhotosAsync()
                }
                MetroConfig.ACTION_REQUEST_CUSTOM_NEWS -> {
                    val feedId = intent.getStringExtra(MetroConfig.EXTRA_NEWS_FEED_ID)?.takeIf { it.isNotBlank() } ?: return
                    val name = intent.getStringExtra(MetroConfig.EXTRA_NEWS_FEED_NAME)?.takeIf { it.isNotBlank() } ?: "资讯"
                    val url = intent.getStringExtra(MetroConfig.EXTRA_NEWS_FEED_URL)?.takeIf { it.isNotBlank() } ?: return
                    val color = intent.getIntExtra(MetroConfig.EXTRA_NEWS_FEED_COLOR, android.graphics.Color.parseColor("#A4262C"))
                    val force = intent.getBooleanExtra(MetroConfig.EXTRA_NEWS_FORCE, false)
                    syncCustomNewsAsync(feedId, name, url, color, force)
                }
                MetroConfig.ACTION_MEDIA_CONTROL -> {
                    val cmd = intent.getStringExtra(MetroConfig.EXTRA_MEDIA_CMD) ?: return
                    val ctrl = activeController ?: run {
                        refreshMediaSessions()
                        activeController
                    }
                    if (ctrl == null) {
                        // 后台音乐进程被清理无活跃 MediaSession 时，通过系统级媒体按键尝试唤醒默认播放器
                        val keyCode = when (cmd) {
                            MetroConfig.MEDIA_CMD_NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
                            MetroConfig.MEDIA_CMD_PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                            else -> KeyEvent.KEYCODE_MEDIA_PLAY
                        }
                        runCatching {
                            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                            am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                        }
                        return
                    }
                    val tc = ctrl.transportControls
                    when (cmd) {
                        MetroConfig.MEDIA_CMD_PLAY_PAUSE -> {
                            val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
                            if (playing) tc.pause() else tc.play()
                        }
                        MetroConfig.MEDIA_CMD_NEXT -> tc.skipToNext()
                        MetroConfig.MEDIA_CMD_PREV -> tc.skipToPrevious()
                    }
                }
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val filter = IntentFilter().apply {
            addAction(MetroConfig.ACTION_REQUEST_LIVE_SYNC)
            addAction(MetroConfig.ACTION_REQUEST_CUSTOM_NEWS)
            addAction(MetroConfig.ACTION_MEDIA_CONTROL)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(commandReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(commandReceiver, filter)
        }

        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        runCatching {
            val comp = ComponentName(this, MetroNotificationService::class.java)
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionsListener, comp)
        }
        syncAllActiveNotifications()
        refreshMediaSessions()
        syncPeopleAsync()
        syncPhotosAsync()
        syncNewsAsync(force = false)
        syncCalendarAsync()
        handler.removeCallbacks(weatherPeriodicRunnable)
        handler.post(weatherPeriodicRunnable)
    }

    override fun onListenerDisconnected() {
        handler.removeCallbacks(weatherPeriodicRunnable)
        handler.removeCallbacks(liveActivityScanRunnable)
        liveActivityScanScheduled = false
        runCatching { unregisterReceiver(commandReceiver) }
        runCatching { mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        runCatching { activeController?.unregisterCallback(mediaCallback) }
        activeController = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == "android" || pkg == "com.android.systemui") return
        pushPackageNotificationState(pkg)
        if (liveActivityPackageCategory.containsKey(pkg) || pkg == "com.samsung.android.app.sreminder") {
            scheduleLiveActivityScan()
        }

        // 仅采集社交/聊天白名单应用的发送者头像给 People 磁贴（节流防高频 I/O，熄屏不触发广播）
        if (SOCIAL_AVATAR_WHITELIST.contains(pkg)) {
            val extras = sbn.notification.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val largeIcon = sbn.notification.getLargeIcon()
            val now = System.currentTimeMillis()
            if (title.isNotEmpty() && largeIcon != null && now - lastPeopleAvatarSyncMs > 60_000L) {
                lastPeopleAvatarSyncMs = now
                bgExecutor.execute {
                    PeopleCollector.recordNotificationAvatar(this, title, largeIcon)
                    if (isDeviceInteractive()) {
                        val items = PeopleCollector.collectAll(this)
                        if (items.isNotEmpty()) {
                            MetroConfig.broadcastPeople(this, items)
                        }
                    }
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == "android" || pkg == "com.android.systemui") return
        pushPackageNotificationState(pkg)
        if (liveActivityPackageCategory.containsKey(pkg) || pkg == "com.samsung.android.app.sreminder") {
            scheduleLiveActivityScan()
        }
    }

    private fun scanAndBroadcastLiveActivity(force: Boolean) {
        if (!force && !isDeviceInteractive()) return
        val activeList = runCatching { activeNotifications }.getOrNull().orEmpty()
        var best: com.oneui.metro.model.LiveActivityState? = null
        var bestScore = -1L
        val activeMapPkg = activeList.firstOrNull {
            it.packageName == "com.baidu.BaiduMap" || it.packageName == "com.autonavi.minimap"
        }?.packageName

        for (sbn in activeList) {
            val pkg = sbn.packageName ?: continue
            val notif = sbn.notification ?: continue
            val extras = notif.extras
            val isSamsungNowBar = pkg == "com.samsung.android.app.sreminder" && (
                notif.channelId == "CHANNEL_ID_NOW_BAR" ||
                    !extras?.getCharSequence("android.ongoingActivityNoti.primaryInfo").isNullOrBlank() ||
                    !extras?.getCharSequence("android.ongoingActivityNoti.nowbarPrimaryInfo").isNullOrBlank()
                )

            if (isSamsungNowBar) {
                val pInfo = extras?.getCharSequence("android.ongoingActivityNoti.nowbarPrimaryInfo")?.toString()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: extras?.getCharSequence("android.ongoingActivityNoti.primaryInfo")?.toString()?.trim()
                        ?.takeIf { it.isNotBlank() }
                    ?: extras?.getCharSequence("android.ongoingActivityNoti.chipExpandedText")?.toString()?.trim()
                        ?.takeIf { it.isNotBlank() }
                    ?: extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val sInfo = extras?.getCharSequence("android.ongoingActivityNoti.secondaryInfo")?.toString()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: extras?.getCharSequence("android.ongoingActivityNoti.nowbarSecondaryInfo")?.toString()?.trim()
                        ?.takeIf { it.isNotBlank() }
                    ?: extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val mergedNow = "$pInfo $sInfo".trim()
                if (mergedNow.isNotBlank()) {
                    val cat = when {
                        mergedNow.contains("行驶") || mergedNow.contains("导航") || mergedNow.contains("转") ||
                            mergedNow.contains("出口") || mergedNow.contains("前方") || mergedNow.contains("到达") -> "导航"
                        mergedNow.contains("骑手") || mergedNow.contains("送达") || mergedNow.contains("配送") ||
                            mergedNow.contains("外卖") -> "外卖"
                        mergedNow.contains("司机") || mergedNow.contains("上车") || mergedNow.contains("车牌") ||
                            mergedNow.contains("打车") -> "打车"
                        mergedNow.contains("航班") || mergedNow.contains("登机") || mergedNow.contains("列车") ||
                            mergedNow.contains("检票") -> "出行"
                        mergedNow.contains("快递") || mergedNow.contains("派送") || mergedNow.contains("取件") -> "快递"
                        else -> "实时窗"
                    }
                    val targetPkg = if (cat == "导航" && activeMapPkg != null) activeMapPkg else pkg
                    // 三星实时窗（Now Bar）官方聚合了最详尽的实况信息，赋予最高权重
                    val score = 500_000_000_000L + (mergedNow.length.coerceAtMost(120) * 1000L) + (sbn.postTime / 1000L)
                    if (score > bestScore) {
                        bestScore = score
                        best = com.oneui.metro.model.LiveActivityState(
                            packageName = targetPkg,
                            category = cat,
                            title = pInfo.ifBlank { cat },
                            detail = sInfo.ifBlank { pInfo },
                            updatedAt = sbn.postTime
                        )
                    }
                }
                continue
            }

            val cat = liveActivityPackageCategory[pkg] ?: continue
            val (title, detail) = extractRichNotificationText(notif, cat)
            val merged = "$title $detail".trim()
            if (merged.isBlank()) continue
            val isOngoing = (notif.flags and (
                Notification.FLAG_ONGOING_EVENT or
                    Notification.FLAG_FOREGROUND_SERVICE or
                    Notification.FLAG_NO_CLEAR
                )) != 0
            val isNavCategory = notif.category == Notification.CATEGORY_NAVIGATION
            val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
            if (isGroupSummary) continue
            // 地图导航类 App 仅认常驻进行中通知，避免天气预警/营销推送误占“导航进行中”
            if (cat == "导航" && !isOngoing && !isNavCategory) continue
            val hitKeyword = liveActivityKeywords.any { merged.contains(it) }
            if (!isOngoing && !hitKeyword) continue

            // 优先级：常驻进行中通知 > 普通关键词通知；同类再按信息丰富度打分
            val ongoingBonus = if (isOngoing || isNavCategory) 100_000_000_000L else 0L
            val isGeneric = isGenericLivePlaceholder(title) && isGenericLivePlaceholder(detail)
            val richnessBonus = if (isGeneric) 0L else 10_000_000_000L + (merged.length.coerceAtMost(120) * 1000L)
            val score = ongoingBonus + richnessBonus + (sbn.postTime / 1000L)
            if (score > bestScore) {
                bestScore = score
                best = com.oneui.metro.model.LiveActivityState(
                    packageName = pkg,
                    category = cat,
                    title = title.ifBlank { cat },
                    detail = detail.ifBlank { title },
                    updatedAt = sbn.postTime
                )
            }
        }
        val sig = best?.let { "${it.packageName}|${it.title}|${it.detail}" } ?: "NONE"
        if (!force && sig == lastLiveActivitySig) return
        lastLiveActivitySig = sig
        MetroConfig.broadcastLiveActivity(this, best)
    }

    private fun isGenericLivePlaceholder(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty()) return true
        return t == "导航中" || t == "正在导航" || t == "高德地图" || t == "百度地图" ||
            t == "腾讯地图" || t == "后台运行中" || t == "正在后台运行" ||
            t == "点击返回" || t == "点击返回导航" || t == "退出" || t == "退出导航" ||
            t == "结束导航" || t == "停止导航" || t == "静音" || t == "播报"
    }

    /**
     * 深度提取通知真实文案（兼容高德/百度/美团/滴滴自定义 RemoteViews 通知与标准/实况 Extras）：
     * 1. 读取标准 EXTRA_TITLE / EXTRA_BIG_TEXT / EXTRA_TEXT / EXTRA_SUB_TEXT / EXTRA_TEXT_LINES / tickerText；
     * 2. 反射提取 bigContentView / contentView 自定义 RemoteViews 中的全部 setText 文本（无需加载对方布局资源，跨进程零崩溃）；
     * 3. 过滤“高德地图/导航中/退出导航”等壳文案，优先把真实转向、距离、路名与剩余时间放入 title 与 detail。
     */
    private fun extractRichNotificationText(notif: Notification, fallbackCat: String): Pair<String, String> {
        val extras = notif.extras
        val rawTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawBig = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val rawText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val rawSub = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val rawInfo = extras?.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()?.trim().orEmpty()
        val rawCritical = extras?.getCharSequence("android.shortCriticalText")?.toString()?.trim().orEmpty()
        val rawTicker = notif.tickerText?.toString()?.trim().orEmpty()
        val rawLines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        // 提取自定义 RemoteViews 里的真实文本（高德/百度导航的转向、距离、路名、剩余时间通常都在这里）
        val rvTexts = linkedSetOf<String>()
        @Suppress("DEPRECATION")
        notif.bigContentView?.let { collectTextsFromRemoteViews(it, rvTexts, depth = 0) }
        @Suppress("DEPRECATION")
        notif.contentView?.let { collectTextsFromRemoteViews(it, rvTexts, depth = 0) }

        val usefulRv = rvTexts
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() && !isGenericLivePlaceholder(it) }
            .distinct()

        if (usefulRv.isNotEmpty()) {
            val primary = usefulRv.first()
            val rest = usefulRv.drop(1).take(3).joinToString(" · ")
            val detail = rest.ifBlank {
                listOf(rawBig, rawText, rawSub, rawCritical)
                    .firstOrNull { it.isNotBlank() && it != primary && !isGenericLivePlaceholder(it) }
                    .orEmpty()
            }
            return primary to detail.ifBlank { primary }
        }

        // 无自定义 RemoteViews 时，聚合标准与实况 Extras 字段
        val candidates = linkedSetOf<String>()
        if (rawTitle.isNotBlank()) candidates.add(rawTitle)
        if (rawCritical.isNotBlank()) candidates.add(rawCritical)
        if (rawBig.isNotBlank()) candidates.add(rawBig)
        if (rawText.isNotBlank()) candidates.add(rawText)
        candidates.addAll(rawLines)
        if (rawSub.isNotBlank()) candidates.add(rawSub)
        if (rawInfo.isNotBlank()) candidates.add(rawInfo)
        if (rawTicker.isNotBlank()) candidates.add(rawTicker)

        val useful = candidates.filter { !isGenericLivePlaceholder(it) }
        return when {
            useful.size >= 2 -> useful[0] to useful.drop(1).take(2).joinToString(" · ")
            useful.size == 1 -> useful[0] to (candidates.firstOrNull { it != useful[0] } ?: useful[0])
            else -> rawTitle.ifBlank { fallbackCat } to rawBig.ifBlank { rawText }.ifBlank { rawTitle }
        }
    }

    /** 通过反射无侵入读取 RemoteViews 内部所有 setText 动作的文本值（兼容嵌套与多尺寸 RemoteViews） */
    private fun collectTextsFromRemoteViews(rv: Any, out: MutableSet<String>, depth: Int) {
        if (depth > 4 || out.size >= 12) return
        runCatching {
            val clazz = rv.javaClass
            // 1. 递归检查多尺寸/横竖屏子 RemoteViews（Android 12+）
            for (fieldName in arrayOf("mLandscape", "mPortrait")) {
                val sub = findFieldValue(clazz, rv, fieldName)
                if (sub != null && sub !== rv) {
                    collectTextsFromRemoteViews(sub, out, depth + 1)
                }
            }
            val sized = findFieldValue(clazz, rv, "mSizedRemoteViews") as? Collection<*>
            sized?.forEach { sub ->
                if (sub != null && sub !== rv) {
                    collectTextsFromRemoteViews(sub, out, depth + 1)
                }
            }

            // 2. 遍历 mActions 中的 setText 反射动作与嵌套子视图动作
            val actions = findFieldValue(clazz, rv, "mActions") as? Collection<*> ?: return@runCatching
            for (action in actions) {
                if (action == null || out.size >= 12) continue
                val aCls = action.javaClass
                val nested = findFieldValue(aCls, action, "mNestedViews")
                if (nested != null && nested !== rv) {
                    collectTextsFromRemoteViews(nested, out, depth + 1)
                    continue
                }
                val methodName = findFieldValue(aCls, action, "methodName") as? String
                if (methodName == "setText") {
                    val value = findFieldValue(aCls, action, "value") as? CharSequence
                    val str = value?.toString()?.trim().orEmpty()
                    if (str.isNotEmpty() && str.length <= 80) {
                        out.add(str)
                    }
                }
            }
        }
    }

    private fun findFieldValue(startClass: Class<*>, target: Any, fieldName: String): Any? {
        var cur: Class<*>? = startClass
        while (cur != null && cur != Any::class.java) {
            try {
                val f = cur.getDeclaredField(fieldName)
                f.isAccessible = true
                return f.get(target)
            } catch (_: NoSuchFieldException) {
                cur = cur.superclass
            } catch (_: Throwable) {
                return null
            }
        }
        return null
    }

    private fun syncWeatherAsync(force: Boolean) {
        val now = System.currentTimeMillis()
        val cached = cachedWeather
        if (!force && cached != null && now - lastWeatherFetchMs < 15 * 60_000L) {
            MetroConfig.broadcastWeather(this, cached)
            return
        }
        bgExecutor.execute {
            val cfg = MetroConfig.loadFrom(MetroConfig.getModulePrefs(this))
            val resolved = if (cfg.autoLocateWeather) WeatherFetcher.resolveCurrentLocation(this) else null
            val targetCity = resolved?.name ?: cfg.weatherCity
            val targetLat = resolved?.lat ?: cfg.weatherLat
            val targetLon = resolved?.lon ?: cfg.weatherLon
            val weather = WeatherFetcher.fetchWeather(targetCity, targetLat, targetLon)
            if (weather != null) {
                cachedWeather = weather
                lastWeatherFetchMs = System.currentTimeMillis()
                MetroConfig.broadcastWeather(this, weather)
            } else if (cached != null) {
                MetroConfig.broadcastWeather(this, cached)
            }
        }
    }

    private fun syncPeopleAsync() {
        bgExecutor.execute {
            val items = PeopleCollector.collectAll(this)
            if (items.isNotEmpty()) {
                MetroConfig.broadcastPeople(this, items)
            }
        }
    }

    private fun syncPhotosAsync() {
        bgExecutor.execute {
            val photos = PhotosCollector.collectRecentPhotos(this, maxCount = 8)
            if (photos.isNotEmpty()) {
                MetroConfig.broadcastPhotos(this, photos)
            }
        }
    }

    private fun syncNewsAsync(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && cachedNews.isNotEmpty() && now - lastNewsFetchMs < 40 * 60_000L) {
            MetroConfig.broadcastNews(this, cachedNews)
            return
        }
        bgExecutor.execute {
            val list = NewsFetcher.fetchNews(maxItems = 5)
            if (list.isNotEmpty()) {
                cachedNews = list
                lastNewsFetchMs = System.currentTimeMillis()
                MetroConfig.broadcastNews(this, list)
            }
        }
    }

    private fun syncCustomNewsAsync(
        feedId: String,
        name: String,
        url: String,
        color: Int,
        force: Boolean
    ) {
        val now = System.currentTimeMillis()
        val cached = synchronized(customNewsCache) { customNewsCache[feedId] }
        if (!force && cached != null && cached.second.isNotEmpty() && now - cached.first < 20 * 60_000L) {
            MetroConfig.broadcastNews(this, cached.second, feedId)
            return
        }
        bgExecutor.execute {
            val list = NewsFetcher.fetchFromCustomFeed(name = name, url = url, accent = color, maxItems = 4)
            if (list.isNotEmpty()) {
                synchronized(customNewsCache) {
                    if (customNewsCache.size > 16) customNewsCache.clear()
                    customNewsCache[feedId] = System.currentTimeMillis() to list
                }
                MetroConfig.broadcastNews(this, list, feedId)
            }
        }
    }

    private fun syncCalendarAsync() {
        bgExecutor.execute {
            val events = CalendarCollector.collectUpcomingEvents(this, maxCount = 5)
            MetroConfig.broadcastCalendar(this, events)
        }
    }

    private fun syncAllActiveNotifications(force: Boolean = false) {
        val list = runCatching { activeNotifications?.toList() }.getOrNull().orEmpty()
        val grouped = list
            .filter { it.packageName != "android" && it.packageName != "com.android.systemui" }
            .groupBy { it.packageName }
        grouped.forEach { (pkg, items) ->
            broadcastNoticeFor(pkg, items, force = force)
        }
    }

    private fun pushPackageNotificationState(pkg: String) {
        val list = runCatching {
            activeNotifications?.filter { it.packageName == pkg }
        }.getOrNull().orEmpty()
        broadcastNoticeFor(pkg, list, force = false)
    }

    private fun broadcastNoticeFor(pkg: String, items: List<StatusBarNotification>, force: Boolean = false) {
        val meaningful = items.filter { sbn ->
            val flags = sbn.notification.flags
            (flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                (flags and Notification.FLAG_ONGOING_EVENT) == 0
        }
        if (meaningful.isEmpty()) {
            val emptySig = "EMPTY"
            if (!force && lastNoticeSigByPkg[pkg] == emptySig) return
            lastNoticeSigByPkg[pkg] = emptySig
            sendToTargets(Intent(MetroConfig.ACTION_LIVE_NOTIFICATION).apply {
                putExtra(MetroConfig.EXTRA_PKG, pkg)
                putExtra(MetroConfig.EXTRA_REMOVED, true)
                putExtra(MetroConfig.EXTRA_COUNT, 0)
            })
            return
        }
        val latest = meaningful.maxByOrNull { it.postTime } ?: meaningful.first()
        val extras = latest.notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        val baseCount = meaningful.size.coerceAtLeast(1)
        val count = if (baseCount == 1 && (pkg == "com.sec.android.app.samsungapps" || pkg == "com.android.vending")) {
            extractStoreUpdateCount(latest.notification.number, title, text) ?: baseCount
        } else {
            baseCount
        }
        val sig = "$count|$title|$text"
        if (!force && lastNoticeSigByPkg[pkg] == sig) return
        lastNoticeSigByPkg[pkg] = sig

        sendToTargets(Intent(MetroConfig.ACTION_LIVE_NOTIFICATION).apply {
            putExtra(MetroConfig.EXTRA_PKG, pkg)
            putExtra(MetroConfig.EXTRA_TITLE, title)
            putExtra(MetroConfig.EXTRA_TEXT, text)
            putExtra(MetroConfig.EXTRA_COUNT, count)
            putExtra(MetroConfig.EXTRA_REMOVED, false)
        })
    }

    private fun extractStoreUpdateCount(notifNumber: Int, title: String, text: String): Int? {
        if (notifNumber in 2..999) return notifNumber
        val combined = "$title $text"
        val regexes = listOf(
            Regex("""(\d{1,3})\s*(?:个|项|款)?\s*(?:应用|软件|项目|更新|可更新|app|apps|update|updates)""", RegexOption.IGNORE_CASE),
            Regex("""(?:有|共|发现)\s*(\d{1,3})\s*(?:个|项|款)""")
        )
        for (re in regexes) {
            val n = re.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (n != null && n in 2..999) return n
        }
        return null
    }

    private fun refreshMediaSessions(force: Boolean = false) {
        runCatching {
            val comp = ComponentName(this, MetroNotificationService::class.java)
            val controllers = mediaSessionManager?.getActiveSessions(comp)
            bindActiveController(controllers, force = force)
        }
    }

    private fun bindActiveController(controllers: List<MediaController>?, force: Boolean = false) {
        runCatching { activeController?.unregisterCallback(mediaCallback) }
        val chosen = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull()
        activeController = chosen
        chosen?.registerCallback(mediaCallback)
        pushMediaState(force = force)
    }

    private fun pushMediaState(force: Boolean = false) {
        val ctrl = activeController
        val meta = ctrl?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val playing = ctrl?.playbackState?.state == PlaybackState.STATE_PLAYING
        val pkg = ctrl?.packageName.orEmpty()

        // 过滤播放器每秒上报的进度条心跳，仅歌名/歌手/播放态变化时才压缩封面并跨进程广播
        val stateSig = "$pkg|$title|$artist|$playing"
        if (!force && stateSig == lastMediaStateSig) return
        lastMediaStateSig = stateSig

        val artSig = "$pkg|$title|$artist"
        val artBytes = if (artSig == lastAlbumArtSig && lastAlbumArtBytes != null) {
            lastAlbumArtBytes
        } else {
            val artBmp = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            val compressed = artBmp?.let { compressAlbumArt(it) }
            lastAlbumArtSig = artSig
            lastAlbumArtBytes = compressed
            compressed
        }

        sendToTargets(Intent(MetroConfig.ACTION_MEDIA_UPDATE).apply {
            putExtra(MetroConfig.EXTRA_TITLE, title)
            putExtra(MetroConfig.EXTRA_ARTIST, artist)
            putExtra(MetroConfig.EXTRA_PLAYING, playing)
            putExtra(MetroConfig.EXTRA_PKG, pkg)
            if (artBytes != null) putExtra(MetroConfig.EXTRA_ALBUM_ART, artBytes)
        })
    }

    private fun compressAlbumArt(src: Bitmap): ByteArray? = runCatching {
        val scaled = Bitmap.createScaledBitmap(src, 160, 160, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
        if (scaled !== src) scaled.recycle()
        out.toByteArray()
    }.getOrNull()

    private fun sendToTargets(base: Intent) {
        sendBroadcast(Intent(base).setPackage(MetroConfig.TARGET_LAUNCHER))
        sendBroadcast(Intent(base).setPackage(MetroConfig.MODULE_PACKAGE))
    }
}
