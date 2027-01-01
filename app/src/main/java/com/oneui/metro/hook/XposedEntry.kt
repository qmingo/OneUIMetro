package com.oneui.metro.hook

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.oneui.metro.model.CalendarEventItem
import com.oneui.metro.model.LiveNotice
import com.oneui.metro.model.MediaState
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.NewsItem
import com.oneui.metro.model.PeopleAvatarItem
import com.oneui.metro.model.WeatherData
import com.oneui.metro.ui.MetroHomeOverlay
import com.oneui.metro.ui.MetroWidgetHostManager
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.WeakHashMap

class XposedEntry : IXposedHookLoadPackage {

    private class HostSession(
        val decorRoot: ViewGroup,
        val hostRoot: ViewGroup,
        val overlay: MetroHomeOverlay,
        val restoreChip: View,
        val onRestoreChipShown: () -> Unit,
        val configReceiver: BroadcastReceiver,
        val packageReceiver: BroadcastReceiver,
        var currentConfig: MetroConfig
    ) {
        var userFallbackActive: Boolean = false
        var wasPaused: Boolean = false
        var backCallback: Any? = null
        val hiddenNativeViews = mutableSetOf<View>()
    }

    private val sessions = WeakHashMap<Activity, HostSession>()
    private val cbResetReceivers = WeakHashMap<Activity, BroadcastReceiver>()

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != MetroConfig.TARGET_LAUNCHER) return

        XposedBridge.log("[OneUIMetro] Loaded in ${lpparam.packageName}")

        OneUiTransitionHook.install(lpparam.classLoader) { findActiveOverlay() }
        hookPinItemRequestAccept()

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onCreate",
            Bundle::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (handlePinShortcutAddItemActivity(activity)) return
                    if (!isLauncherActivity(activity)) return
                    if (CircuitBreaker.isTripped(activity)) {
                        XposedBridge.log("[OneUIMetro] CircuitBreaker tripped, skipping injection.")
                        registerFallbackResetReceiver(activity)
                        return
                    }
                    activity.window?.decorView?.post {
                        runCatching { attachMetroOverlay(activity) }
                            .onFailure { err ->
                                CircuitBreaker.recordCrash(activity)
                                XposedBridge.log("[OneUIMetro] attach failed: ${err.stackTraceToString()}")
                            }
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    sessions[activity]?.let { s ->
                        val showMetro = s.currentConfig.enabled && !s.userFallbackActive
                        applyVisibilityState(s, showMetro)
                        if (showMetro && s.wasPaused) {
                            s.wasPaused = false
                            if (!s.overlay.consumeRecentNativeCloseMatch()) {
                                s.overlay.playEntranceAnimation()
                            }
                        }
                        s.decorRoot.postDelayed({
                            if (sessions[activity] === s) {
                                applyVisibilityState(s, s.currentConfig.enabled && !s.userFallbackActive)
                            }
                        }, 180L)
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onPause",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    sessions[activity]?.let { s ->
                        s.wasPaused = true
                        s.overlay.setActive(false)
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "dispatchKeyEvent",
            KeyEvent::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val event = param.args.firstOrNull() as? KeyEvent ?: return
                    if (event.keyCode != KeyEvent.KEYCODE_BACK) return
                    val session = sessions[activity] ?: return
                    if (session.overlay.visibility != View.VISIBLE) return
                    if (!session.overlay.shouldInterceptBack()) return
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        param.result = true
                    } else if (event.action == KeyEvent.ACTION_UP) {
                        if (session.overlay.handleBackPress()) {
                            param.result = true
                        }
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onBackPressed",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val session = sessions[activity] ?: return
                    if (session.overlay.visibility == View.VISIBLE && session.overlay.handleBackPress()) {
                        param.result = null
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onNewIntent",
            Intent::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val intent = param.args.firstOrNull() as? Intent ?: return
                    val session = sessions[activity] ?: return
                    if (session.overlay.visibility != View.VISIBLE) return
                    if (intent.hasCategory(Intent.CATEGORY_HOME) || intent.action == Intent.ACTION_MAIN) {
                        session.overlay.resetToHomeStart()
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onConfigurationChanged",
            Configuration::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    sessions[activity]?.let { s ->
                        s.overlay.requestLayout()
                        if (s.currentConfig.enabled && !s.userFallbackActive) {
                            s.decorRoot.post { applyVisibilityState(s, true) }
                            s.decorRoot.postDelayed({
                                applyVisibilityState(s, s.currentConfig.enabled && !s.userFallbackActive)
                            }, 300L)
                        }
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onActivityResult",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Intent::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val requestCode = (param.args.getOrNull(0) as? Int) ?: return
                    val resultCode = (param.args.getOrNull(1) as? Int) ?: return
                    val data = param.args.getOrNull(2) as? Intent
                    when (requestCode) {
                        MetroWidgetHostManager.REQ_CONFIGURE_WIDGET -> {
                            sessions[activity]?.overlay?.onWidgetConfigureResult(resultCode, data)
                        }
                        MetroHomeOverlay.REQ_PICK_CONTACT -> {
                            sessions[activity]?.overlay?.onSystemContactPicked(resultCode, data)
                        }
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onDestroy",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    cbResetReceivers.remove(activity)?.let { r ->
                        runCatching { activity.unregisterReceiver(r) }
                    }
                    val session = sessions.remove(activity) ?: return
                    unregisterBackCallback(activity, session)
                    session.overlay.setActive(false)
                    runCatching { activity.unregisterReceiver(session.configReceiver) }
                    runCatching { activity.unregisterReceiver(session.packageReceiver) }
                }
            }
        )
    }

    private fun findActiveOverlay(): MetroHomeOverlay? {
        for (s in sessions.values) {
            if (s.currentConfig.enabled && !s.userFallbackActive &&
                s.overlay.visibility == View.VISIBLE && s.overlay.isAttachedToWindow
            ) {
                return s.overlay
            }
        }
        return null
    }

    private fun isLauncherActivity(activity: Activity): Boolean {
        val name = activity.javaClass.name.lowercase()
        return name.contains("launcher") && !name.contains("settings") && !name.contains("picker") && !name.contains("recents")
    }

    private fun readConfig(hostContext: Context? = null): MetroConfig {
        val fromXPrefs = runCatching {
            val xPrefs = XSharedPreferences(MetroConfig.MODULE_PACKAGE, MetroConfig.PREFS_NAME)
            xPrefs.makeWorldReadable()
            xPrefs.reload()
            if (xPrefs.file.canRead() && xPrefs.all.isNotEmpty()) {
                MetroConfig.loadFrom(xPrefs)
            } else {
                null
            }
        }.getOrNull()
        if (fromXPrefs != null) {
            if (hostContext != null) MetroConfig.saveHostConfigMirror(hostContext, fromXPrefs)
            return fromXPrefs
        }
        val mirror = hostContext?.let { MetroConfig.loadHostConfigMirror(it) }
        return mirror ?: MetroConfig()
    }

    private fun registerFallbackResetReceiver(activity: Activity) {
        if (cbResetReceivers.containsKey(activity)) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == MetroConfig.ACTION_RESET_CB) {
                    CircuitBreaker.reset(activity)
                    XposedBridge.log("[OneUIMetro] CircuitBreaker reset via broadcast, retrying attach.")
                    activity.window?.decorView?.post {
                        runCatching { attachMetroOverlay(activity) }
                            .onFailure { err ->
                                CircuitBreaker.recordCrash(activity)
                                XposedBridge.log("[OneUIMetro] retry attach failed: ${err.stackTraceToString()}")
                            }
                    }
                }
            }
        }
        cbResetReceivers[activity] = receiver
        registerReceiverCompat(activity, receiver, IntentFilter(MetroConfig.ACTION_RESET_CB), exported = true)
    }

    private fun attachMetroOverlay(activity: Activity) {
        if (sessions.containsKey(activity)) return

        val config = readConfig(activity)
        val decor = activity.window.decorView as? ViewGroup ?: return
        val hostRoot = findViewBySimpleName(decor, "DragLayer") ?: decor

        var insertIndex = hostRoot.childCount
        for (i in 0 until hostRoot.childCount) {
            val child = hostRoot.getChildAt(i)
            val clsName = child.javaClass.simpleName.lowercase()
            if (clsName.contains("recents") || clsName.contains("overview")) {
                insertIndex = minOf(insertIndex, i)
            }
        }

        lateinit var sessionRef: HostSession
        val overlay = MetroHomeOverlay(
            context = activity,
            config = config,
            isPreviewMode = false,
            onToggleNativeFallback = {
                sessionRef.userFallbackActive = !sessionRef.userFallbackActive
                applyVisibilityState(sessionRef, sessionRef.currentConfig.enabled && !sessionRef.userFallbackActive)
            },
            onOverlayModalChanged = { hasModal ->
                if (hasModal) {
                    registerBackCallback(activity, sessionRef)
                } else {
                    unregisterBackCallback(activity, sessionRef)
                }
            }
        )

        val d = activity.resources.displayMetrics.density
        // 三星 Edge 风格侧边手柄：刚切回原生桌面时先展开 3.2 秒「◀ 返回 Metro」引导胶囊，随后自动收起为 4dp 微光竖条
        var collapseHintRunnable: Runnable? = null
        lateinit var hintPill: TextView
        val restoreChip = FrameLayout(activity).apply {
            visibility = View.GONE
            isClickable = true
            minimumWidth = (22 * d).toInt()
            val pill = View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 3f * d
                    setColor(Color.parseColor("#88FFFFFF"))
                    setStroke(1, Color.parseColor("#44000000"))
                }
            }
            addView(
                pill,
                FrameLayout.LayoutParams((4 * d).toInt().coerceAtLeast(4), (66 * d).toInt(), Gravity.CENTER_VERTICAL or Gravity.END).apply {
                    marginEnd = (2 * d).toInt()
                }
            )
            hintPill = TextView(activity).apply {
                text = "◀ 返回 Metro"
                setTextColor(Color.WHITE)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                gravity = Gravity.CENTER
                setPadding((12 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadii = floatArrayOf(18f * d, 18f * d, 4f * d, 4f * d, 4f * d, 4f * d, 18f * d, 18f * d)
                    setColor(Color.parseColor("#E60F172A"))
                    setStroke((1 * d).toInt().coerceAtLeast(1), Color.parseColor("#6638BDF8"))
                }
                visibility = View.GONE
            }
            addView(
                hintPill,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL or Gravity.END
                ).apply {
                    marginEnd = (8 * d).toInt()
                }
            )
            val triggerRestore = {
                collapseHintRunnable?.let { removeCallbacks(it) }
                hintPill.animate().cancel()
                hintPill.visibility = View.GONE
                sessionRef.userFallbackActive = false
                applyVisibilityState(sessionRef, sessionRef.currentConfig.enabled)
                overlay.playEntranceAnimation()
            }
            var edgeDownX = 0f
            var edgeTriggered = false
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        edgeDownX = ev.rawX
                        edgeTriggered = false
                        pill.animate().alpha(1f).scaleX(1.35f).setDuration(100L).start()
                        true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (!edgeTriggered && edgeDownX - ev.rawX > 14 * d) {
                            edgeTriggered = true
                            pill.scaleX = 1f
                            triggerRestore()
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        pill.animate().alpha(0.85f).scaleX(1f).setDuration(120L).start()
                        if (!edgeTriggered) {
                            triggerRestore()
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        pill.animate().alpha(0.85f).scaleX(1f).setDuration(120L).start()
                        true
                    }
                    else -> false
                }
            }
        }
        val showRestoreHintBriefly: () -> Unit = {
            collapseHintRunnable?.let { restoreChip.removeCallbacks(it) }
            hintPill.animate().cancel()
            hintPill.visibility = View.VISIBLE
            hintPill.alpha = 0f
            hintPill.translationX = 24f * d
            hintPill.animate().alpha(1f).translationX(0f).setDuration(220L).start()
            val r = Runnable {
                hintPill.animate()
                    .alpha(0f)
                    .translationX(20f * d)
                    .setDuration(260L)
                    .withEndAction { hintPill.visibility = View.GONE }
                    .start()
            }
            collapseHintRunnable = r
            restoreChip.postDelayed(r, 3200L)
        }

        val configReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    MetroConfig.ACTION_RELOAD_CONFIG -> {
                        val updated = MetroConfig.fromBundle(intent.extras) ?: readConfig(activity)
                        MetroConfig.saveHostConfigMirror(activity, updated)
                        sessionRef.currentConfig = updated
                        sessionRef.userFallbackActive = false
                        overlay.updateConfig(updated)
                        applyVisibilityState(sessionRef, updated.enabled)
                    }
                    MetroConfig.ACTION_RESET_CB -> CircuitBreaker.reset(activity)
                    MetroConfig.ACTION_RESET_PINS -> overlay.resetPinsToDefault()
                    MetroConfig.ACTION_RESTART_LAUNCHER -> {
                        runCatching {
                            activity.sendBroadcast(
                                Intent(MetroConfig.ACTION_RESTART_LAUNCHER_ACK).setPackage(MetroConfig.MODULE_PACKAGE)
                            )
                        }
                        decor.postDelayed({
                            android.os.Process.killProcess(android.os.Process.myPid())
                        }, 150L)
                    }
                    MetroConfig.ACTION_LIVE_NOTIFICATION -> {
                        val pkg = intent.getStringExtra(MetroConfig.EXTRA_PKG) ?: return
                        val removed = intent.getBooleanExtra(MetroConfig.EXTRA_REMOVED, false)
                        val count = intent.getIntExtra(MetroConfig.EXTRA_COUNT, 0)
                        val title = intent.getStringExtra(MetroConfig.EXTRA_TITLE).orEmpty()
                        val text = intent.getStringExtra(MetroConfig.EXTRA_TEXT).orEmpty()
                        overlay.onLiveNoticeUpdate(LiveNotice(pkg, title, text, count), removed)
                    }
                    MetroConfig.ACTION_MEDIA_UPDATE -> {
                        val state = MediaState(
                            title = intent.getStringExtra(MetroConfig.EXTRA_TITLE).orEmpty(),
                            artist = intent.getStringExtra(MetroConfig.EXTRA_ARTIST).orEmpty(),
                            isPlaying = intent.getBooleanExtra(MetroConfig.EXTRA_PLAYING, false),
                            packageName = intent.getStringExtra(MetroConfig.EXTRA_PKG).orEmpty(),
                            albumArtBytes = intent.getByteArrayExtra(MetroConfig.EXTRA_ALBUM_ART)
                        )
                        overlay.updateMediaState(state)
                    }
                    MetroConfig.ACTION_WEATHER_UPDATE -> {
                        WeatherData.fromBundle(intent.extras)?.let { overlay.updateWeather(it) }
                    }
                    MetroConfig.ACTION_PEOPLE_UPDATE -> {
                        @Suppress("DEPRECATION")
                        val bundles = intent.getParcelableArrayListExtra<Bundle>(MetroConfig.EXTRA_PEOPLE_LIST)
                        val items = bundles?.mapNotNull { PeopleAvatarItem.fromBundle(it) }.orEmpty()
                        if (items.isNotEmpty()) {
                            overlay.updatePeople(items)
                        }
                    }
                    MetroConfig.ACTION_PHOTOS_UPDATE -> {
                        @Suppress("DEPRECATION")
                        val bundles = intent.getParcelableArrayListExtra<Bundle>(MetroConfig.EXTRA_PHOTOS_LIST)
                        val photos = bundles?.mapNotNull { it.getByteArray("img") }.orEmpty()
                        if (photos.isNotEmpty()) {
                            overlay.updatePhotos(photos)
                        }
                    }
                    MetroConfig.ACTION_WALLPAPER_UPDATE -> {
                        val bytes = intent.getByteArrayExtra(MetroConfig.EXTRA_WALLPAPER_BYTES)
                        MetroConfig.saveLocalWallpaper(activity, bytes)
                        overlay.updateCustomWallpaper(bytes)
                    }
                    MetroConfig.ACTION_NEWS_UPDATE -> {
                        @Suppress("DEPRECATION")
                        val bundles = intent.getParcelableArrayListExtra<Bundle>(MetroConfig.EXTRA_NEWS_LIST)
                        val feedId = intent.getStringExtra(MetroConfig.EXTRA_NEWS_FEED_ID)
                        val items = bundles?.mapNotNull { NewsItem.fromBundle(it) }.orEmpty()
                        if (items.isNotEmpty()) {
                            overlay.updateNews(items, feedId)
                        }
                    }
                    MetroConfig.ACTION_CALENDAR_UPDATE -> {
                        @Suppress("DEPRECATION")
                        val bundles = intent.getParcelableArrayListExtra<Bundle>(MetroConfig.EXTRA_CALENDAR_LIST)
                        val events = bundles?.mapNotNull { CalendarEventItem.fromBundle(it) }.orEmpty()
                        overlay.updateCalendarEvents(events)
                    }
                    MetroConfig.ACTION_USER_AVATAR_UPDATE -> {
                        val bytes = intent.getByteArrayExtra(MetroConfig.EXTRA_USER_AVATAR_BYTES)
                        MetroConfig.saveLocalUserAvatar(activity, bytes)
                        overlay.updateUserAvatar(bytes)
                    }
                    MetroConfig.ACTION_LAYOUT_BACKUP_SAVED -> {
                        val ok = intent.getBooleanExtra(MetroConfig.EXTRA_BACKUP_OK, false)
                        val fileName = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_FILENAME).orEmpty()
                        val path = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_PATH).orEmpty()
                        overlay.onLayoutBackupSaved(ok, fileName, path)
                    }
                    MetroConfig.ACTION_LAYOUT_BACKUPS_LIST -> {
                        val files = intent.getStringArrayListExtra(MetroConfig.EXTRA_BACKUP_FILES).orEmpty()
                        val dirPath = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_PATH).orEmpty()
                        overlay.onLayoutBackupsListReceived(files, dirPath)
                    }
                    MetroConfig.ACTION_LAYOUT_BACKUP_LOADED -> {
                        val ok = intent.getBooleanExtra(MetroConfig.EXTRA_BACKUP_OK, false)
                        val fileName = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_FILENAME).orEmpty()
                        val json = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_JSON).orEmpty()
                        overlay.onLayoutBackupLoaded(ok, fileName, json)
                    }
                    MetroConfig.ACTION_ALL_CONTACTS_RESULT -> {
                        val tsv = intent.getStringExtra(MetroConfig.EXTRA_CONTACTS_TSV).orEmpty()
                        overlay.onAllContactsDirectoryReceived(tsv)
                    }
                    MetroConfig.ACTION_CUSTOM_ALBUM_PHOTO -> {
                        val id = intent.getStringExtra(MetroConfig.EXTRA_ALBUM_ID).orEmpty()
                        val idx = intent.getIntExtra(MetroConfig.EXTRA_ALBUM_PHOTO_INDEX, -1)
                        val bytes = intent.getByteArrayExtra(MetroConfig.EXTRA_ALBUM_PHOTO_BYTES)
                        if (id.isNotEmpty() && idx >= 0 && bytes != null && bytes.isNotEmpty()) {
                            overlay.onCustomAlbumPhotoReceived(id, idx, bytes)
                        }
                    }
                    MetroConfig.ACTION_CUSTOM_ALBUM_COMMIT -> {
                        val id = intent.getStringExtra(MetroConfig.EXTRA_ALBUM_ID).orEmpty()
                        val title = intent.getStringExtra(MetroConfig.EXTRA_ALBUM_TITLE)?.ifBlank { "精选相册" } ?: "精选相册"
                        val effectId = intent.getIntExtra(MetroConfig.EXTRA_ALBUM_EFFECT, com.oneui.metro.model.AlbumEffect.RANDOM.id)
                        val total = intent.getIntExtra(MetroConfig.EXTRA_ALBUM_PHOTO_TOTAL, 0)
                        val isNew = intent.getBooleanExtra(MetroConfig.EXTRA_ALBUM_IS_NEW, true)
                        if (id.isNotEmpty() && total > 0) {
                            overlay.onCustomAlbumCommitted(id, title, effectId, total, isNew)
                        }
                    }
                    MetroConfig.ACTION_LIVE_ACTIVITY_UPDATE -> {
                        val active = intent.getBooleanExtra(MetroConfig.EXTRA_LA_ACTIVE, false)
                        val state = if (active) {
                            com.oneui.metro.model.LiveActivityState(
                                packageName = intent.getStringExtra(MetroConfig.EXTRA_LA_PKG).orEmpty(),
                                category = intent.getStringExtra(MetroConfig.EXTRA_LA_CAT).orEmpty(),
                                title = intent.getStringExtra(MetroConfig.EXTRA_LA_TITLE).orEmpty(),
                                detail = intent.getStringExtra(MetroConfig.EXTRA_LA_DETAIL).orEmpty()
                            )
                        } else null
                        overlay.onLiveActivityUpdated(state)
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        // 熄屏瞬间立刻停掉所有动态磁贴翻转与轮播调度器，守护待机零耗电
                        overlay.setActive(false)
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        if (sessionRef.currentConfig.enabled && !sessionRef.userFallbackActive && !sessionRef.wasPaused) {
                            overlay.setActive(true)
                        }
                    }
                }
            }
        }

        val packageReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                if (action == Intent.ACTION_PACKAGE_ADDED ||
                    action == Intent.ACTION_PACKAGE_REMOVED ||
                    action == Intent.ACTION_PACKAGE_REPLACED ||
                    action == Intent.ACTION_PACKAGE_CHANGED
                ) {
                    overlay.reloadInstalledApps()
                }
            }
        }

        sessionRef = HostSession(decor, hostRoot, overlay, restoreChip, showRestoreHintBriefly, configReceiver, packageReceiver, config)
        sessions[activity] = sessionRef

        val overlayLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val safeIdx = insertIndex.coerceIn(0, hostRoot.childCount)
        hostRoot.addView(overlay, safeIdx, overlayLp)

        val chipLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            (108 * d).toInt(),
            Gravity.CENTER_VERTICAL or Gravity.END
        )
        hostRoot.addView(restoreChip, (safeIdx + 1).coerceIn(0, hostRoot.childCount), chipLp)

        decor.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                if (child === overlay || child === restoreChip) return
                decor.post {
                    if (sessions[activity] === sessionRef &&
                        sessionRef.currentConfig.enabled &&
                        !sessionRef.userFallbackActive
                    ) {
                        applyVisibilityState(sessionRef, true)
                    }
                }
            }

            override fun onChildViewRemoved(parent: View?, child: View?) {}
        })

        val configFilter = IntentFilter().apply {
            addAction(MetroConfig.ACTION_RELOAD_CONFIG)
            addAction(MetroConfig.ACTION_RESET_CB)
            addAction(MetroConfig.ACTION_RESET_PINS)
            addAction(MetroConfig.ACTION_RESTART_LAUNCHER)
            addAction(MetroConfig.ACTION_LIVE_NOTIFICATION)
            addAction(MetroConfig.ACTION_MEDIA_UPDATE)
            addAction(MetroConfig.ACTION_WEATHER_UPDATE)
            addAction(MetroConfig.ACTION_PEOPLE_UPDATE)
            addAction(MetroConfig.ACTION_PHOTOS_UPDATE)
            addAction(MetroConfig.ACTION_WALLPAPER_UPDATE)
            addAction(MetroConfig.ACTION_NEWS_UPDATE)
            addAction(MetroConfig.ACTION_CALENDAR_UPDATE)
            addAction(MetroConfig.ACTION_USER_AVATAR_UPDATE)
            addAction(MetroConfig.ACTION_LAYOUT_BACKUP_SAVED)
            addAction(MetroConfig.ACTION_LAYOUT_BACKUPS_LIST)
            addAction(MetroConfig.ACTION_LAYOUT_BACKUP_LOADED)
            addAction(MetroConfig.ACTION_ALL_CONTACTS_RESULT)
            addAction(MetroConfig.ACTION_CUSTOM_ALBUM_PHOTO)
            addAction(MetroConfig.ACTION_CUSTOM_ALBUM_COMMIT)
            addAction(MetroConfig.ACTION_LIVE_ACTIVITY_UPDATE)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiverCompat(activity, configReceiver, configFilter, exported = true)

        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        registerReceiverCompat(activity, packageReceiver, pkgFilter, exported = true)

        applyVisibilityState(sessionRef, config.enabled)
        MetroConfig.requestLiveSync(activity)
        decor.postDelayed({
            if (sessions[activity] === sessionRef) {
                applyVisibilityState(sessionRef, sessionRef.currentConfig.enabled && !sessionRef.userFallbackActive)
            }
        }, 350L)
    }

    private fun registerBackCallback(activity: Activity, session: HostSession) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (session.backCallback != null) return
        val cb = OnBackInvokedCallback {
            session.overlay.handleBackPress()
        }
        runCatching {
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                cb
            )
            session.backCallback = cb
        }
    }

    private fun unregisterBackCallback(activity: Activity, session: HostSession) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val cb = session.backCallback as? OnBackInvokedCallback ?: return
        session.backCallback = null
        runCatching {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
        }
    }

    private fun registerReceiverCompat(
        activity: Activity,
        receiver: BroadcastReceiver,
        filter: IntentFilter,
        exported: Boolean
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flag = if (exported) Context.RECEIVER_EXPORTED else Context.RECEIVER_NOT_EXPORTED
            activity.registerReceiver(receiver, filter, flag)
        } else {
            @Suppress("DEPRECATION")
            activity.registerReceiver(receiver, filter)
        }
    }

    private fun applyVisibilityState(session: HostSession, showMetro: Boolean) {
        session.overlay.visibility = if (showMetro) View.VISIBLE else View.GONE
        session.overlay.setActive(showMetro)

        val wasChipVisible = session.restoreChip.visibility == View.VISIBLE
        val showRestoreChip = session.currentConfig.enabled && session.userFallbackActive
        session.restoreChip.visibility = if (showRestoreChip) View.VISIBLE else View.GONE
        if (showRestoreChip && !wasChipVisible) {
            session.onRestoreChipShown.invoke()
        }

        if (showMetro) {
            if (session.hostRoot === session.decorRoot) {
                session.overlay.bringToFront()
            }
            collectNativeHomeViews(session.decorRoot, session.overlay, session.restoreChip, session.hiddenNativeViews)
            session.hiddenNativeViews.forEach { v ->
                if (v.visibility != View.INVISIBLE) {
                    v.visibility = View.INVISIBLE
                }
            }
        } else {
            if (showRestoreChip && session.hostRoot === session.decorRoot) {
                session.restoreChip.bringToFront()
            }
            session.hiddenNativeViews.forEach { v ->
                if (v.visibility != View.VISIBLE) {
                    v.visibility = View.VISIBLE
                }
            }
        }
        applyNavBarImmersive(session, showMetro && session.currentConfig.hideNavBar)
    }

    private fun handlePinShortcutAddItemActivity(activity: Activity): Boolean {
        val clsName = activity.javaClass.name
        if (!clsName.endsWith(".AddItemActivity")) return false
        val intent = activity.intent ?: return false
        if (intent.action != android.content.pm.LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT) return false
        val overlay = findActiveOverlay() ?: return false
        if (overlay.visibility != View.VISIBLE) return false
        return runCatching {
            @Suppress("DEPRECATION")
            val req = intent.getParcelableExtra<android.content.pm.LauncherApps.PinItemRequest>(
                android.content.pm.LauncherApps.EXTRA_PIN_ITEM_REQUEST
            ) ?: return false
            if (req.requestType != android.content.pm.LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) return false
            val info = req.shortcutInfo ?: return false
            val accepted = req.accept()
            if (accepted) {
                overlay.post { overlay.onShortcutPinnedByHost(info) }
                activity.finish()
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    private fun hookPinItemRequestAccept() {
        runCatching {
            val pinReqClass = android.content.pm.LauncherApps.PinItemRequest::class.java
            val onAccepted: (XC_MethodHook.MethodHookParam) -> Unit = { param ->
                val accepted = (param.result as? Boolean) == true
                if (accepted) {
                    val req = param.thisObject as? android.content.pm.LauncherApps.PinItemRequest
                    if (req != null && req.requestType == android.content.pm.LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
                        val info = req.shortcutInfo
                        if (info != null) {
                            findActiveOverlay()?.let { overlay ->
                                overlay.post { overlay.onShortcutPinnedByHost(info) }
                            }
                        }
                    }
                }
            }
            XposedHelpers.findAndHookMethod(pinReqClass, "accept", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) = onAccepted(param)
            })
            XposedHelpers.findAndHookMethod(pinReqClass, "accept", Bundle::class.java, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) = onAccepted(param)
            })
        }
    }

    private fun applyNavBarImmersive(session: HostSession, hideNav: Boolean) {
        runCatching {
            val controller = session.decorRoot.windowInsetsController ?: return
            if (hideNav) {
                controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(android.view.WindowInsets.Type.navigationBars())
            } else {
                controller.show(android.view.WindowInsets.Type.navigationBars())
            }
        }
    }

    private fun collectNativeHomeViews(
        root: ViewGroup,
        overlay: View,
        restoreChip: View,
        out: MutableSet<View>
    ) {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child === overlay || child === restoreChip) continue
            val fullName = child.javaClass.name.lowercase()
            val simpleName = child.javaClass.simpleName.lowercase()
            val isNativeHomeContent =
                simpleName == "homeview" ||
                    fullName.contains("homescreen.presentation.homeview") ||
                    simpleName.contains("workspace") ||
                    simpleName.contains("hotseat") ||
                    simpleName.contains("pageindicator") ||
                    (simpleName.contains("indicator") && !simpleName.contains("scroll"))
            if (isNativeHomeContent) {
                out.add(child)
                continue
            }
            if (child is ViewGroup) {
                collectNativeHomeViews(child, overlay, restoreChip, out)
            }
        }
    }

    private fun findViewBySimpleName(root: ViewGroup, keyword: String): ViewGroup? {
        if (root.javaClass.simpleName.contains(keyword, ignoreCase = true)) return root
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is ViewGroup) {
                val found = findViewBySimpleName(child, keyword)
                if (found != null) return found
            }
        }
        return null
    }
}
