package com.oneui.metro.ui

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.ResolveInfo
import android.os.Process
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.icu.text.Transliterator
import android.icu.util.ChineseCalendar
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Base64
import android.util.LruCache
import android.util.TypedValue
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.oneui.metro.model.AlbumEffect
import com.oneui.metro.model.AppPairTileData
import com.oneui.metro.model.HabitTileData
import com.oneui.metro.model.PetKind
import com.oneui.metro.model.PetTileData
import com.oneui.metro.model.BgPreset
import com.oneui.metro.model.CalendarEventItem
import com.oneui.metro.model.ContactTileData
import com.oneui.metro.model.CountdownTileData
import com.oneui.metro.model.CustomAlbumData
import com.oneui.metro.model.CustomNewsFeedData
import com.oneui.metro.model.LiveActivityState
import com.oneui.metro.model.NoteCheckItem
import com.oneui.metro.model.NoteTileData
import com.oneui.metro.model.FolderData
import com.oneui.metro.model.LiveNotice
import com.oneui.metro.model.MediaState
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.NewsItem
import com.oneui.metro.model.OuterScreenStyle
import com.oneui.metro.model.PeopleAvatarItem
import com.oneui.metro.model.PinnedTile
import com.oneui.metro.model.ThemeStyle
import com.oneui.metro.model.TileSize
import com.oneui.metro.model.WeatherData
import com.oneui.metro.service.NewsFetcher
import com.oneui.metro.service.UpdateChecker
import com.oneui.metro.service.WeatherFetcher
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class MetroHomeOverlay(
    context: Context,
    private var config: MetroConfig,
    private val isPreviewMode: Boolean = false,
    private val onToggleNativeFallback: (() -> Unit)? = null,
    private val onOverlayModalChanged: ((Boolean) -> Unit)? = null
) : FrameLayout(context) {

    private data class AppEntry(
        val packageName: String,
        val label: String,
        val sectionKey: String,
        val resolveInfo: ResolveInfo,
        val installTime: Long = 0L,
        val pinyinKey: String = "",
        val initialsKey: String = ""
    )

    private sealed class DrawerRow {
        data class Header(val letter: String) : DrawerRow()
        data class AppRow(val entries: List<AppEntry>, val columns: Int) : DrawerRow()
    }

    private data class SystemTileSpec(
        val id: String,
        val title: String,
        val glyph: SystemGlyph,
        val defaultColor: Int,
        val defaultSize: TileSize,
        val optionalQuickAction: Boolean = false
    )

    private val systemTileSpecs: Map<String, SystemTileSpec> = listOf(
        SystemTileSpec("${PinnedTile.SYS_PREFIX}phone", "电话", SystemGlyph.PHONE, Color.parseColor("#008A17"), TileSize.MEDIUM),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}sms", "短信", SystemGlyph.SMS, Color.parseColor("#00A3A3"), TileSize.MEDIUM),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}camera", "相机", SystemGlyph.CAMERA, Color.parseColor("#B81B6C"), TileSize.MEDIUM),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}browser", "浏览器", SystemGlyph.BROWSER, Color.parseColor("#0099EC"), TileSize.MEDIUM),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}store", "应用商店", SystemGlyph.STORE, Color.parseColor("#00A600"), TileSize.MEDIUM),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}calculator", "计算器", SystemGlyph.CALCULATOR, Color.parseColor("#2B579A"), TileSize.SMALL),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}files", "文件", SystemGlyph.FILES, Color.parseColor("#D97706"), TileSize.SMALL),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}alarm", "闹钟", SystemGlyph.ALARM, Color.parseColor("#6D28D9"), TileSize.SMALL),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}settings", "设置", SystemGlyph.SETTINGS, Color.parseColor("#475569"), TileSize.SMALL),
        // 按需固定的纯 Metro 快捷功能磁贴（微信/支付宝 扫一扫·付款码·乘车码）
        SystemTileSpec("${PinnedTile.SYS_PREFIX}wx_scan", "微信扫一扫", SystemGlyph.SCAN, Color.parseColor("#07C160"), TileSize.MEDIUM, optionalQuickAction = true),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}wx_pay", "微信付款码", SystemGlyph.PAY_CODE, Color.parseColor("#07C160"), TileSize.MEDIUM, optionalQuickAction = true),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}ali_scan", "支付宝扫一扫", SystemGlyph.SCAN, Color.parseColor("#1677FF"), TileSize.MEDIUM, optionalQuickAction = true),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}ali_pay", "支付宝付款码", SystemGlyph.PAY_CODE, Color.parseColor("#1677FF"), TileSize.MEDIUM, optionalQuickAction = true),
        SystemTileSpec("${PinnedTile.SYS_PREFIX}ali_transit", "支付宝乘车码", SystemGlyph.TRANSIT_CODE, Color.parseColor("#0284C7"), TileSize.MEDIUM, optionalQuickAction = true)
    ).associateBy { it.id }

    private data class LiveCardSpec(
        val id: String,
        val title: String,
        val defaultGroup: String,
        val defaultSize: TileSize,
        val defaultColor: Int
    )

    private val liveCardSpecs: Map<String, LiveCardSpec> = listOf(
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}calendar", "日历", PinnedTile.GROUP_DAILY, TileSize.WIDE, Color.parseColor("#0072C6")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}people", "人脉", PinnedTile.GROUP_DAILY, TileSize.MEDIUM, Color.parseColor("#1BA1E2")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}weather", "天气", PinnedTile.GROUP_DAILY, TileSize.WIDE, Color.parseColor("#1E88E5")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}music", "音乐", PinnedTile.GROUP_TOOLS, TileSize.WIDE, Color.parseColor("#E65100")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}photos", "相册", PinnedTile.GROUP_DAILY, TileSize.MEDIUM, Color.parseColor("#7A3B8F")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}news", "资讯", PinnedTile.GROUP_TOOLS, TileSize.WIDE, Color.parseColor("#A4262C")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}desktop", "OneUI桌面", PinnedTile.DEFAULT_GROUP, TileSize.MEDIUM, Color.parseColor("#008299")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}battery", "电量", PinnedTile.DEFAULT_GROUP, TileSize.MEDIUM, Color.parseColor("#8C0095")),
        LiveCardSpec("${PinnedTile.LIVE_PREFIX}live_activity", "实时进度", PinnedTile.GROUP_DAILY, TileSize.WIDE, Color.parseColor("#0F766E"))
    ).associateBy { it.id }

    private val priorityThirdPartyPackages = listOf(
        "com.tencent.mm",
        "com.eg.android.AlipayGphone",
        "com.tencent.mobileqq",
        "tv.danmaku.bili",
        "com.ss.android.ugc.aweme",
        "com.xingin.xhs",
        "com.taobao.taobao",
        "com.jingdong.app.mall",
        "com.autonavi.minimap",
        "com.sankuai.meituan",
        "com.netease.cloudmusic",
        "com.tencent.qqmusic",
        "com.google.android.youtube",
        "com.android.chrome",
        "com.google.android.gm",
        "com.github.android",
        "com.qiyi.video"
    )

    private val nativePkgToBuiltinTileId = mapOf(
        "com.samsung.android.dialer" to "${PinnedTile.SYS_PREFIX}phone",
        "com.google.android.apps.messaging" to "${PinnedTile.SYS_PREFIX}sms",
        "com.samsung.android.messaging" to "${PinnedTile.SYS_PREFIX}sms",
        "com.sec.android.app.camera" to "${PinnedTile.SYS_PREFIX}camera",
        "com.sec.android.app.sbrowser" to "${PinnedTile.SYS_PREFIX}browser",
        "com.sec.android.app.samsungapps" to "${PinnedTile.SYS_PREFIX}store",
        "com.sec.android.app.popupcalculator" to "${PinnedTile.SYS_PREFIX}calculator",
        "com.google.android.calculator" to "${PinnedTile.SYS_PREFIX}calculator",
        "com.sec.android.app.myfiles" to "${PinnedTile.SYS_PREFIX}files",
        "com.google.android.documentsui" to "${PinnedTile.SYS_PREFIX}files",
        "com.android.settings" to "${PinnedTile.SYS_PREFIX}settings",
        "com.sec.android.app.clockpackage" to "${PinnedTile.SYS_PREFIX}alarm",
        "com.google.android.deskclock" to "${PinnedTile.SYS_PREFIX}alarm",
        "com.samsung.android.calendar" to "${PinnedTile.LIVE_PREFIX}calendar",
        "com.google.android.calendar" to "${PinnedTile.LIVE_PREFIX}calendar",
        "com.sec.android.gallery3d" to "${PinnedTile.LIVE_PREFIX}photos",
        "com.google.android.apps.photos" to "${PinnedTile.LIVE_PREFIX}photos",
        "com.samsung.android.app.contacts" to "${PinnedTile.LIVE_PREFIX}people",
        "com.google.android.contacts" to "${PinnedTile.LIVE_PREFIX}people",
        "com.sec.android.daemonapp" to "${PinnedTile.LIVE_PREFIX}weather",
        "com.samsung.android.weather" to "${PinnedTile.LIVE_PREFIX}weather"
    )

    private val coveredNativePackages = nativePkgToBuiltinTileId.keys

    private var lastLaunchedTileView: WeakReference<View>? = null
    private var lastLaunchedPkg: String? = null
    private var lastLaunchedTimeMs: Long = 0L
    @Volatile
    private var lastNativeCloseMatchTimeMs: Long = 0L

    private fun startActivityFromTile(intent: Intent, sourceView: View?) {
        val opts = if (sourceView != null && sourceView.isAttachedToWindow && sourceView.width > 0 && sourceView.height > 0) {
            runCatching {
                ActivityOptions.makeClipRevealAnimation(sourceView, 0, 0, sourceView.width, sourceView.height).toBundle()
            }.getOrNull()
        } else null
        if (opts != null) {
            context.startActivity(intent, opts)
        } else {
            context.startActivity(intent)
        }
    }

    private fun recordLaunchSource(pkg: String?, sourceView: View?) {
        if (sourceView != null) {
            lastLaunchedTileView = WeakReference(sourceView)
            lastLaunchedPkg = pkg
            lastLaunchedTimeMs = SystemClock.uptimeMillis()
        }
    }

    private fun launchSystemTile(id: String, sourceView: View? = tileByPackage[id]) {
        when (id) {
            "${PinnedTile.SYS_PREFIX}phone" -> {
                if (!launchPackageIfInstalled("com.samsung.android.dialer", sourceView)) {
                    runCatching {
                        recordLaunchSource("com.samsung.android.dialer", sourceView)
                        startActivityFromTile(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), sourceView)
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}sms" -> {
                val ok = launchPackageIfInstalled("com.google.android.apps.messaging", sourceView) ||
                    launchPackageIfInstalled("com.samsung.android.messaging", sourceView)
                if (!ok) {
                    runCatching {
                        recordLaunchSource("com.samsung.android.messaging", sourceView)
                        startActivityFromTile(Intent(Intent.ACTION_VIEW, Uri.parse("sms:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), sourceView)
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}camera" -> {
                if (!launchPackageIfInstalled("com.sec.android.app.camera", sourceView)) {
                    runCatching {
                        recordLaunchSource("com.sec.android.app.camera", sourceView)
                        startActivityFromTile(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), sourceView)
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}browser" -> {
                val ok = launchPackageIfInstalled("com.sec.android.app.sbrowser", sourceView) ||
                    launchPackageIfInstalled("com.android.chrome", sourceView) ||
                    launchPackageIfInstalled("com.microsoft.emmx", sourceView)
                if (!ok) {
                    runCatching {
                        recordLaunchSource(null, sourceView)
                        startActivityFromTile(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.bing.com")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), sourceView)
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}store" -> {
                val ok = launchPackageIfInstalled("com.sec.android.app.samsungapps", sourceView) ||
                    launchPackageIfInstalled("com.android.vending", sourceView)
                if (!ok) Toast.makeText(context, "未找到应用商店", Toast.LENGTH_SHORT).show()
            }
            "${PinnedTile.SYS_PREFIX}calculator" -> {
                val ok = launchPackageIfInstalled("com.sec.android.app.popupcalculator", sourceView) ||
                    launchPackageIfInstalled("com.google.android.calculator", sourceView)
                if (!ok) {
                    runCatching {
                        val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivityFromTile(intent, sourceView)
                    }.onFailure { Toast.makeText(context, "未找到计算器应用", Toast.LENGTH_SHORT).show() }
                }
            }
            "${PinnedTile.SYS_PREFIX}files" -> {
                val ok = launchPackageIfInstalled("com.sec.android.app.myfiles", sourceView) ||
                    launchPackageIfInstalled("com.google.android.documentsui", sourceView) ||
                    launchPackageIfInstalled("com.android.documentsui", sourceView)
                if (!ok) {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            type = "resource/folder"
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivityFromTile(intent, sourceView)
                    }.onFailure { Toast.makeText(context, "未找到文件管理器", Toast.LENGTH_SHORT).show() }
                }
            }
            "${PinnedTile.SYS_PREFIX}alarm" -> {
                val ok = launchPackageIfInstalled("com.sec.android.app.clockpackage", sourceView) ||
                    launchPackageIfInstalled("com.google.android.deskclock", sourceView)
                if (!ok) {
                    runCatching {
                        val intent = Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivityFromTile(intent, sourceView)
                    }.onFailure { Toast.makeText(context, "未找到时钟/闹钟应用", Toast.LENGTH_SHORT).show() }
                }
            }
            "${PinnedTile.SYS_PREFIX}settings" -> {
                runCatching {
                    recordLaunchSource("com.android.settings", sourceView)
                    startActivityFromTile(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), sourceView)
                }
            }
            "${PinnedTile.SYS_PREFIX}wx_scan" -> {
                recordLaunchSource("com.tencent.mm", sourceView)
                if (!launchAppShortcutByKeywords("com.tencent.mm", listOf("扫一扫", "scan"), sourceView)) {
                    val launched = runCatching {
                        val intent = Intent().apply {
                            setClassName("com.tencent.mm", "com.tencent.mm.ui.LauncherUI")
                            putExtra("LauncherUI.From.Scaner.Shortcut", true)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        startActivityFromTile(intent, sourceView)
                        true
                    }.getOrDefault(false)
                    if (!launched) launchPackageIfInstalled("com.tencent.mm", sourceView)
                }
            }
            "${PinnedTile.SYS_PREFIX}wx_pay" -> {
                recordLaunchSource("com.tencent.mm", sourceView)
                if (!launchAppShortcutByKeywords("com.tencent.mm", listOf("收付款", "付款码", "付钱", "pay"), sourceView)) {
                    if (!launchPackageIfInstalled("com.tencent.mm", sourceView)) {
                        Toast.makeText(context, "未安装微信", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}ali_scan" -> {
                recordLaunchSource("com.eg.android.AlipayGphone", sourceView)
                if (!launchUriScheme("alipays://platformapi/startapp?saId=10000007", sourceView)) {
                    if (!launchAppShortcutByKeywords("com.eg.android.AlipayGphone", listOf("扫一扫", "scan"), sourceView)) {
                        launchPackageIfInstalled("com.eg.android.AlipayGphone", sourceView)
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}ali_pay" -> {
                recordLaunchSource("com.eg.android.AlipayGphone", sourceView)
                if (!launchUriScheme("alipays://platformapi/startapp?saId=20000056", sourceView)) {
                    if (!launchAppShortcutByKeywords("com.eg.android.AlipayGphone", listOf("付款", "付钱", "pay"), sourceView)) {
                        launchPackageIfInstalled("com.eg.android.AlipayGphone", sourceView)
                    }
                }
            }
            "${PinnedTile.SYS_PREFIX}ali_transit" -> {
                recordLaunchSource("com.eg.android.AlipayGphone", sourceView)
                if (!launchUriScheme("alipays://platformapi/startapp?saId=200011235", sourceView)) {
                    if (!launchAppShortcutByKeywords("com.eg.android.AlipayGphone", listOf("乘车", "出行", "transit"), sourceView)) {
                        launchPackageIfInstalled("com.eg.android.AlipayGphone", sourceView)
                    }
                }
            }
        }
    }

    private fun launchUriScheme(uriStr: String, sourceView: View?): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivityFromTile(intent, sourceView)
            true
        }.getOrDefault(false)
    }

    /**
     * 通过 Android 官方 LauncherApps 系统快捷方式接口启动指定应用的快捷功能（宿主 One UI Home 原生自带权限，零风险）。
     */
    private fun launchAppShortcutByKeywords(pkg: String, keywords: List<String>, sourceView: View?): Boolean {
        return runCatching {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return false
            if (!launcherApps.hasShortcutHostPermission()) return false
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(pkg)
                setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
            }
            val shortcuts = launcherApps.getShortcuts(query, Process.myUserHandle()).orEmpty()
            val matched = shortcuts.firstOrNull { info ->
                val text = "${info.shortLabel?.toString().orEmpty()} ${info.longLabel?.toString().orEmpty()} ${info.id}".lowercase(Locale.getDefault())
                keywords.any { kw -> text.contains(kw.lowercase(Locale.getDefault())) }
            } ?: return false
            val bounds = sourceView?.let { v ->
                val r = Rect()
                if (v.getGlobalVisibleRect(r)) r else null
            }
            val opts = if (sourceView != null && sourceView.width > 0 && sourceView.height > 0) {
                runCatching {
                    ActivityOptions.makeClipRevealAnimation(sourceView, 0, 0, sourceView.width, sourceView.height).toBundle()
                }.getOrNull()
            } else null
            launcherApps.startShortcut(matched, bounds, opts)
            true
        }.getOrDefault(false)
    }

    private val sysNoticeAliases: Map<String, String> = mapOf(
        "com.samsung.android.dialer" to "${PinnedTile.SYS_PREFIX}phone",
        "com.android.server.telecom" to "${PinnedTile.SYS_PREFIX}phone",
        "com.samsung.android.incallui" to "${PinnedTile.SYS_PREFIX}phone",
        "com.android.dialer" to "${PinnedTile.SYS_PREFIX}phone",
        "com.google.android.dialer" to "${PinnedTile.SYS_PREFIX}phone",
        "com.google.android.apps.messaging" to "${PinnedTile.SYS_PREFIX}sms",
        "com.samsung.android.messaging" to "${PinnedTile.SYS_PREFIX}sms",
        "com.android.mms" to "${PinnedTile.SYS_PREFIX}sms",
        "com.sec.android.app.samsungapps" to "${PinnedTile.SYS_PREFIX}store",
        "com.android.vending" to "${PinnedTile.SYS_PREFIX}store",
        "com.sec.android.app.clockpackage" to "${PinnedTile.SYS_PREFIX}alarm"
    )

    private val density = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())

    private val rootCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private val contentHost = FrameLayout(context)
    private val customWallpaperView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
    }
    private val wallpaperScrimView = View(context).apply {
        setBackgroundColor(Color.argb(115, 0, 12, 24))
        visibility = View.GONE
    }
    private val parallaxBackdrop = MetroParallaxBackdrop(context)
    private val drawerContainer = LinearLayout(context)
    private val drawerListView = ListView(context)
    private val jumpListOverlay = FrameLayout(context)
    private lateinit var searchInput: EditText
    private lateinit var drawerAdapter: AppDrawerAdapter
    private lateinit var appBar: MetroAppBar
    private lateinit var charmBar: MetroCharmBar

    private val liveTiles = mutableListOf<MetroTileView>()
    private val allRenderedTiles = mutableListOf<MetroTileView>()
    private val tileByPackage = mutableMapOf<String, MetroTileView>()

    private var clockTextView: TextView? = null
    private var dateSubView: TextView? = null
    private var calDayTextView: TextView? = null
    private var calWeekTextView: TextView? = null
    private var calEventLineView: TextView? = null
    private var calTile: MetroTileView? = null
    private var batteryTextView: TextView? = null
    private var batteryTile: MetroTileView? = null
    private var alarmTile: MetroTileView? = null
    private var alarmTileSize: TileSize = TileSize.SMALL
    private var alarmStatusView: TextView? = null
    private var alarmDotView: View? = null
    private var alarmGlyphView: View? = null
    private var mediaTitleView: TextView? = null
    private var mediaArtistView: TextView? = null
    private var mediaPlayBtn: TextView? = null
    private var mediaAlbumArtView: ImageView? = null
    private var mediaScrimView: View? = null
    private var mediaIdleGlyphView: View? = null
    private var weatherTile: MetroTileView? = null
    private var weatherTempView: TextView? = null
    private var weatherIconView: MetroWeatherIconView? = null
    private var weatherCityView: TextView? = null
    private var weatherDescView: TextView? = null
    private var weatherForecastRow: LinearLayout? = null
    private var peopleMosaicView: MetroPeopleMosaicView? = null
    private var photosTileView: MetroPhotosTileView? = null
    private var newsTileView: MetroNewsTileView? = null
    private var desktopPreviewView: ImageView? = null
    private var desktopBackdropPreview: MetroParallaxBackdrop? = null
    private var userNameView: TextView? = null
    private var startTitleView: TextView? = null
    private val topChromeGlyphs = mutableListOf<TextView>()
    private var bottomAllAppsCircle: TextView? = null
    private var bottomAllAppsHint: TextView? = null
    private var bottomCharmRedDot: View? = null
    private var bottomUpdateBadge: TextView? = null
    private var wpBottomUpdateBadge: TextView? = null
    private var availableUpdateRelease: UpdateChecker.ReleaseInfo? = null
    @Volatile private var desktopUpdateChecking: Boolean = false
    private var bottomCharmGlyph: TextView? = null
    private val groupHeaderViews = mutableListOf<TextView>()
    private var userAvatarLetterView: TextView? = null
    private var userAvatarImageView: ImageView? = null
    private var cachedUserAvatarBitmap: Bitmap? = null
    private var customWallpaperIsLight: Boolean = false
    private var topHeaderBar: LinearLayout? = null
    private var bottomFooterBar: LinearLayout? = null
    private var drawerTopBar: LinearLayout? = null
    private var drawerSearchBox: LinearLayout? = null
    private var wp7DrawerHeader: LinearLayout? = null
    private var wp8DrawerTopBar: LinearLayout? = null
    private var drawerTouchDownX = 0f
    private var drawerTouchDownY = 0f
    private var wpSwipeToDrawerActive = false
    private var wpSwipeBackToHomeActive = false
    private var wpSwipeStartX = 0f
    private var downOnBlankArea = false
    private var lastBlankTapTimeMs = 0L
    private var lastBlankTapX = 0f
    private var lastBlankTapY = 0f
    private var lastTopInsetPx: Int = 0
    private var lastBottomInsetPx: Int = 0

    private var installedApps: List<AppEntry> = emptyList()
    private var appMap: Map<String, AppEntry> = emptyMap()
    private var pinnedTiles: MutableList<PinnedTile> = mutableListOf()
    private var pinsInitialized: Boolean = false
    private var foldersMap: MutableMap<String, FolderData> = MetroConfig.loadFolders(context)
    private var contactTilesMap: MutableMap<String, ContactTileData> = MetroConfig.loadContactTiles(context)
    private var customNewsFeedsMap: MutableMap<String, CustomNewsFeedData> = MetroConfig.loadCustomNewsFeeds(context)
    private val customNewsItemsMap = mutableMapOf<String, List<NewsItem>>()
    private val customNewsViewsMap = mutableMapOf<String, MetroNewsTileView>()
    private var customAlbumsMap: MutableMap<String, CustomAlbumData> = MetroConfig.loadCustomAlbums(context)
    private val customAlbumViewsMap = mutableMapOf<String, MetroCustomAlbumTileView>()
    private val pendingAlbumPhotoFiles = mutableMapOf<String, MutableMap<Int, String>>()
    private var countdownsMap: MutableMap<String, CountdownTileData> = MetroConfig.loadCountdowns(context)
    private var noteTilesMap: MutableMap<String, NoteTileData> = MetroConfig.loadNoteTiles(context)
    private var appPairsMap: MutableMap<String, AppPairTileData> = MetroConfig.loadAppPairs(context)
    private var petTilesMap: MutableMap<String, PetTileData> = MetroConfig.loadPetTiles(context)
    private val petTileViewsMap = mutableMapOf<String, MetroPetTileView>()
    private var habitTilesMap: MutableMap<String, HabitTileData> = MetroConfig.loadHabitTiles(context)
    private val habitTileViewsMap = mutableMapOf<String, MetroHabitTileView>()
    private var hiddenPackages: MutableSet<String> = MetroConfig.loadHiddenPackages(context)
    private var flexClockOverlay: MetroFlexClockOverlay? = null
    private var currentLiveActivity: LiveActivityState? = null
    private var liveActivityCatView: TextView? = null
    private var liveActivityTitleView: TextView? = null
    private var liveActivityDetailView: TextView? = null
    private var lastAutoBgHourBucket: Int = -1
    private val widgetHostManager: MetroWidgetHostManager? = if (!isPreviewMode) MetroWidgetHostManager(context) else null
    private var widgetLabelsMap: MutableMap<Int, String> = MetroConfig.loadWidgetLabels(context)
    private val pinnedShortcutInfoMap = linkedMapOf<String, android.content.pm.ShortcutInfo>()
    private var launcherAppsCallbackRegistered = false
    private val launcherAppsCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String?, user: android.os.UserHandle?) {}
        override fun onPackageAdded(packageName: String?, user: android.os.UserHandle?) {}
        override fun onPackageChanged(packageName: String?, user: android.os.UserHandle?) {}
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: android.os.UserHandle?, replacing: Boolean) {}
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: android.os.UserHandle?, replacing: Boolean) {}
        override fun onShortcutsChanged(
            packageName: String,
            shortcuts: MutableList<android.content.pm.ShortcutInfo>,
            user: android.os.UserHandle
        ) {
            handler.post { syncPinnedShortcutsFromSystem(autoAddNew = true) }
        }
    }
    private var groupOrder: MutableList<String> = MetroConfig.loadGroupOrder(context)
    private val folderViewById = mutableMapOf<String, MetroFolderTileView>()
    private val groupAnchorViews = linkedMapOf<String, View>()
    private val liveNotices = mutableMapOf<String, LiveNotice>()
    private var currentMediaState = MediaState()
    private var currentWeather: WeatherData? = null
    private var currentPeople: List<PeopleAvatarItem> = emptyList()
    private var currentPhotos: List<ByteArray> = emptyList()
    private var currentNews: List<NewsItem> = emptyList()
    private var currentCalendarEvents: List<CalendarEventItem> = emptyList()
    private var currentWallpaperBytes: ByteArray? = MetroConfig.loadLocalWallpaper(context)
    private var cachedWallpaperBitmap: Bitmap? = null
    private var cachedSystemDesktopWallpaper: Bitmap? = null
    private var cachedSystemDesktopWallpaperKey: String = ""
    @Volatile private var systemWallpaperLoading: Boolean = false
    private var wallpaperChangedReceiverRegistered: Boolean = false
    private val wallpaperChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            cachedSystemDesktopWallpaperKey = ""
            handler.post { requestSystemDesktopWallpaperAsync(force = true) }
        }
    }
    private var cachedAlbumArtBitmap: Bitmap? = null
    private var cachedAlbumArtHash: Int = 0

    private val folderOverlay = FrameLayout(context)
    private val semanticZoomOverlay = FrameLayout(context)
    private val peopleHubOverlay = LinearLayout(context)
    private val wp7ContextMenuOverlay = FrameLayout(context)

    private data class DirectoryContact(
        val name: String,
        val phone: String,
        val color: Int,
        val pinyin: String = "",
        val initials: String = ""
    )
    private var fullContactsDirectory: List<DirectoryContact> = emptyList()
    private val peopleHubFiltered = mutableListOf<DirectoryContact>()
    private var peopleHubSearchBox: EditText? = null
    private var peopleHubCountView: TextView? = null
    private var peopleHubAdapter: BaseAdapter? = null
    private var openFolderId: String? = null
    private var drawerSortByRecent = false
    private var drawerFilterPinnedOnly = false
    private var drawerSortBtn: TextView? = null
    private var pinchTriggered = false
    private var blankLongPressTriggered = false
    private val blankLongPressRunnable = Runnable {
        if (!hasAnyModalOpen() && !isPreviewMode && isAttachedToWindow && visibility == View.VISIBLE) {
            blankLongPressTriggered = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            openCharmBar()
        }
    }
    private val pinchDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchTriggered = false
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!pinchTriggered && !isPreviewMode && !hasAnyModalOpen() && !isActiveAnyWpOuterMode() && detector.scaleFactor < 0.86f) {
                    pinchTriggered = true
                    openSemanticZoom()
                    return true
                }
                return false
            }
        }
    )

    private var selectedEditPkg: String? = null
    private var lastHorizontalMode: Boolean? = null
    private var lastMeasuredWidthPx: Int = 0
    private var lastMeasuredHostHeightPx: Int = 0
    private var activeHScroll: HorizontalScrollView? = null
    private var activeVScroll: ScrollView? = null
    private var savedScrollX: Int = 0
    private var savedScrollY: Int = 0
    private val loadGeneration = AtomicInteger(0)

    private var isActive = false
    private var flipIndex = 0
    private var searchQuery = ""

    // 手势追踪（右边缘滑出 Charm Bar / 窄屏左滑进全部应用）
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var edgeCharmGesture = false

    private val clockRunnable = object : Runnable {
        override fun run() {
            updateClockAndStats()
            if (isActive) {
                // 精准对齐下一整分钟触发，较原先 15 秒轮询减少 75% 唤醒次数且分钟跳变更准时
                val now = System.currentTimeMillis()
                val delayMs = (60_000L - (now % 60_000L) + 120L).coerceIn(1_000L, 60_120L)
                handler.postDelayed(this, delayMs)
            }
        }
    }

    private val flipRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !config.liveFlipEnabled) return
            if (liveTiles.isNotEmpty() && selectedEditPkg == null) {
                val candidates = liveTiles.filter { it.canFlip() }
                if (candidates.isNotEmpty()) {
                    val target = candidates[flipIndex % candidates.size]
                    flipIndex++
                    target.triggerLiveFlip()
                }
            }
            if (isActive && config.liveFlipEnabled) handler.postDelayed(this, 5_000L)
        }
    }

    private val peopleFlipRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !config.liveFlipEnabled) return
            if (selectedEditPkg == null) {
                peopleMosaicView?.flipRandomCells()
            }
            if (isActive && config.liveFlipEnabled) handler.postDelayed(this, 3_600L)
        }
    }

    private val photosAdvanceRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !config.liveFlipEnabled) return
            if (selectedEditPkg == null) {
                photosTileView?.advancePhoto()
            }
            if (isActive && config.liveFlipEnabled) handler.postDelayed(this, 5_800L)
        }
    }

    init {
        isClickable = true
        if (!isPreviewMode) {
            currentWeather = MetroConfig.loadCachedWeather(context)
            currentNews = MetroConfig.loadCachedNews(context, null)
            currentPeople = MetroConfig.loadCachedPeople(context)
            customNewsFeedsMap.keys.forEach { fid ->
                val cached = MetroConfig.loadCachedNews(context, fid)
                if (cached.isNotEmpty()) customNewsItemsMap[fid] = cached
            }
        }
        applyBackdrop()
        buildLayout()
        reloadInstalledApps()
        setupInsets()
    }

    private var lastAppliedLightAppearance: Boolean = false

    private fun isLightAppearance(): Boolean = config.isLightTheme(context)

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration?) {
        super.onConfigurationChanged(newConfig)
        if (config.appearance == com.oneui.metro.model.ColorAppearance.SYSTEM) {
            val nowLight = isLightAppearance()
            if (nowLight != lastAppliedLightAppearance) {
                lastAppliedLightAppearance = nowLight
                applyBackdrop()
                populateTiles()
                drawerAdapter.notifyDataSetChanged()
            }
        }
    }

    private fun resolveEffectiveBgPreset(): BgPreset {
        if (!config.autoTimeWallpaper) return config.bgPreset
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 6..11 -> BgPreset.AURORA_RIBBON   // 晨曦极光
            in 12..17 -> BgPreset.AMBER_SHARDS   // 午后琥珀
            in 18..21 -> BgPreset.VIOLET_CIRCLES // 傍晚星环
            else -> BgPreset.DEEP_TEAL           // 深夜深海
        }
    }

    private fun isLightChromeBackdrop(): Boolean {
        val hasCustomImg = customWallpaperView.visibility == View.VISIBLE
        if (hasCustomImg) return customWallpaperIsLight
        if (isActiveWp7OuterMode()) return isLightAppearance()
        return resolveEffectiveBgPreset().isLight
    }

    /** 极速采样自定义背景图的顶/底栏区域感知亮度（0..255），自动判定浅色图还是深色图 */
    private fun detectBitmapIsLight(bmp: Bitmap): Boolean = runCatching {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        val cols = 12
        var sumLuma = 0.0
        var count = 0
        // 重点采样顶部 22%（状态栏+开始标题+分组名）与底部 14%（全部应用+操作栏）
        val sampleRows = intArrayOf(
            (h * 0.04f).toInt(),
            (h * 0.11f).toInt(),
            (h * 0.18f).toInt(),
            (h * 0.90f).toInt(),
            (h * 0.96f).toInt()
        )
        for (ry in sampleRows) {
            val y = ry.coerceIn(0, h - 1)
            for (i in 0 until cols) {
                val x = ((i + 0.5f) / cols * w).toInt().coerceIn(0, w - 1)
                val c = bmp.getPixel(x, y)
                val luma = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                sumLuma += luma
                count++
            }
        }
        count > 0 && (sumLuma / count) >= 158.0
    }.getOrDefault(false)

    private fun applyChromeForegroundColors() {
        val darkFg = isLightChromeBackdrop()
        val titleColor = if (darkFg) Color.parseColor("#0F172A") else Color.WHITE
        val userColor = if (darkFg) Color.parseColor("#1E293B") else Color.parseColor("#E6F2FF")
        val glyphColor = if (darkFg) Color.parseColor("#D90F172A") else Color.parseColor("#CCFFFFFF")
        val groupColor = if (darkFg) Color.parseColor("#334155") else Color.parseColor("#CBD5E1")
        val hintColor = if (darkFg) Color.parseColor("#B30F172A") else Color.parseColor("#88FFFFFF")

        startTitleView?.setTextColor(titleColor)
        userNameView?.setTextColor(userColor)
        topChromeGlyphs.forEach { it.setTextColor(glyphColor) }
        bottomCharmGlyph?.setTextColor(glyphColor)
        bottomAllAppsHint?.setTextColor(hintColor)
        applyUpdateBadgeStyle(bottomUpdateBadge, darkFg)
        applyUpdateBadgeStyle(wpBottomUpdateBadge, darkFg)
        bottomAllAppsCircle?.let { btn ->
            btn.setTextColor(if (darkFg) Color.parseColor("#0F172A") else Color.parseColor("#EEFFFFFF"))
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (darkFg) Color.parseColor("#120F172A") else Color.parseColor("#10FFFFFF"))
                setStroke(
                    (1.0f * density).toInt().coerceAtLeast(1),
                    if (darkFg) Color.parseColor("#800F172A") else Color.parseColor("#A8FFFFFF")
                )
            }
        }
        groupHeaderViews.forEach { it.setTextColor(groupColor) }

        // 同步系统状态栏深浅图标颜色，防止浅色背景下白色时间/电量看不清
        if (!isPreviewMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val ctrl = windowInsetsController ?: rootView?.windowInsetsController
                val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                ctrl?.setSystemBarsAppearance(if (darkFg) mask else 0, mask)
            }
        }
    }

    private fun applyBackdrop() {
        lastAppliedLightAppearance = isLightAppearance()
        val effectivePreset = resolveEffectiveBgPreset()
        val hasCustomImg = customWallpaperView.visibility == View.VISIBLE
        if (hasCustomImg) {
            parallaxBackdrop.setPreset(effectivePreset, solidBase = false)
            setBackgroundColor(if (customWallpaperIsLight) Color.WHITE else Color.BLACK)
            val isWp8 = isActiveWp8OuterMode()
            wallpaperScrimView.setBackgroundColor(
                when {
                    customWallpaperIsLight -> Color.argb(36, 255, 255, 255)
                    isWp8 -> Color.argb(46, 0, 0, 0)
                    else -> Color.argb(56, 0, 10, 20)
                }
            )
            applyChromeForegroundColors()
            updateDesktopPreviewTile()
            return
        }
        if (isActiveWp7OuterMode()) {
            setBackgroundColor(if (isLightAppearance()) Color.WHITE else Color.BLACK)
            parallaxBackdrop.setPreset(effectivePreset, solidBase = false)
            applyChromeForegroundColors()
            updateDesktopPreviewTile()
            return
        }
        // Win8 预置背景（深海光束/极光绸带等）所见即所得，始终按预置原色绘制
        if (isPreviewMode) {
            setBackgroundColor(Color.TRANSPARENT)
            parallaxBackdrop.setPreset(effectivePreset, solidBase = true)
        } else {
            when (config.theme) {
                ThemeStyle.CLASSIC_METRO -> {
                    setBackgroundColor(Color.TRANSPARENT)
                    parallaxBackdrop.setPreset(effectivePreset, solidBase = true)
                }
                ThemeStyle.FLUENT_ACRYLIC -> {
                    setBackgroundColor(Color.argb(46, 6, 12, 22))
                    parallaxBackdrop.setPreset(effectivePreset, solidBase = true)
                }
                ThemeStyle.ONEUI_FUSION -> {
                    setBackgroundColor(Color.argb(95, 10, 14, 20))
                    parallaxBackdrop.setPreset(effectivePreset, solidBase = true)
                }
            }
        }
        applyChromeForegroundColors()
        updateDesktopPreviewTile()
    }

    private fun setupInsets() {
        applySystemBarPadding(null)
        setOnApplyWindowInsetsListener { _, insets ->
            applySystemBarPadding(insets)
            insets
        }
    }

    private fun applySystemBarPadding(insets: WindowInsets?) {
        val sidePad = (20 * density).toInt()
        if (isPreviewMode) {
            rootCol.setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
            return
        }
        val bars = (insets ?: rootWindowInsets)?.getInsets(WindowInsets.Type.systemBars())
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val fallbackTop = if (resId > 0) resources.getDimensionPixelSize(resId) else (32 * density).toInt()
        val topInset = (bars?.top ?: 0).takeIf { it > 0 } ?: fallbackTop
        val bottomInset = bars?.bottom ?: (24 * density).toInt()
        lastTopInsetPx = topInset
        lastBottomInsetPx = bottomInset
        if (::charmBar.isInitialized) {
            charmBar.setBottomInset(bottomInset)
        }
        // Padding 仅加在前景内容容器 rootCol 与抽屉容器 drawerContainer 上，确保背景与视差纹理 100% 边缘到边缘全屏铺满
        applyRootColPaddingForMode(shouldUseHorizontalLayout())
        drawerContainer.setPadding(sidePad, topInset + (12 * density).toInt(), sidePad, bottomInset + (8 * density).toInt())
    }

    private fun applyRootColPaddingForMode(useHorizontal: Boolean) {
        if (isPreviewMode) return
        val topInset = lastTopInsetPx.takeIf { it > 0 } ?: (32 * density).toInt()
        val bottomInset = lastBottomInsetPx.takeIf { it > 0 } ?: (24 * density).toInt()
        if (useHorizontal || config.outerStyle == OuterScreenStyle.CURRENT) {
            val sidePad = (20 * density).toInt()
            rootCol.setPadding(sidePad, topInset + (14 * density).toInt(), sidePad, bottomInset + (6 * density).toInt())
        } else if (config.outerStyle == OuterScreenStyle.WP7) {
            rootCol.setPadding((18 * density).toInt(), topInset + (16 * density).toInt(), (4 * density).toInt(), bottomInset + (6 * density).toInt())
        } else {
            // WP8.1 满屏三列：rootCol 零内边距，由内部纯黑顶条 + MetroGridLayout 黑缝遮罩实现原版「黑缝内部透底」
            rootCol.setPadding(0, 0, 0, 0)
        }
    }

    private fun buildLayout() {
        addView(customWallpaperView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wallpaperScrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(parallaxBackdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        updateCustomWallpaper(MetroConfig.loadLocalWallpaper(context))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * density).toInt())
        }

        val titleTv = TextView(context).apply {
            text = "开始"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPreviewMode) 26f else 38f)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            letterSpacing = -0.025f
            setOnClickListener { clearEditSelection() }
        }
        startTitleView = titleTv
        header.addView(titleTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        if (!isPreviewMode) {
            val userBadge = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, (14 * density).toInt(), 0)
                setOnClickListener { openModuleSettings() }
            }
            val modelLabel = TextView(context).apply {
                setTextColor(Color.parseColor("#E6F2FF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setPadding(0, 0, (10 * density).toInt(), 0)
            }
            userNameView = modelLabel

            val avatarSize = (28 * density).toInt()
            val avatarFrame = FrameLayout(context)
            val avatarBox = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setBackgroundColor(config.accentColor())
            }
            userAvatarLetterView = avatarBox
            val avatarImg = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            userAvatarImageView = avatarImg
            avatarFrame.addView(avatarBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            avatarFrame.addView(avatarImg, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

            userBadge.addView(modelLabel)
            userBadge.addView(avatarFrame, LinearLayout.LayoutParams(avatarSize, avatarSize))
            header.addView(userBadge)
            refreshUserBadge()
            updateUserAvatar(MetroConfig.loadLocalUserAvatar(context))
        }

        // Win8.1 官方极简顶栏：右侧保留语义缩放、添加特色磁贴、搜索与切原生符号，保持极致呼吸感
        topChromeGlyphs.clear()
        if (!isPreviewMode) {
            val gZoom = makeBareTopGlyph("⊟") { openSemanticZoom() }.also { topChromeGlyphs.add(it) }
            header.addView(gZoom)
            header.addView(makeGap(2))
            val gAdd = makeBareTopGlyph("+") { showAddSpecialTileMenu() }.also { topChromeGlyphs.add(it) }
            header.addView(gAdd)
            header.addView(makeGap(2))
        }
        val gSearch = makeBareTopGlyph("⌕") { openAppDrawer(focusSearch = true) }.also { topChromeGlyphs.add(it) }
        header.addView(gSearch)

        if (!isPreviewMode && onToggleNativeFallback != null) {
            header.addView(makeGap(6))
            val gNative = makeBareTopGlyph("⊞") {
                clearEditSelection()
                onToggleNativeFallback.invoke()
            }.also { topChromeGlyphs.add(it) }
            header.addView(gNative)
        }

        rootCol.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        topHeaderBar = header
        rootCol.addView(contentHost, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        contentHost.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val newH = bottom - top
            if (newH > (200 * density).toInt() && abs(newH - lastMeasuredHostHeightPx) > (4 * density).toInt()) {
                lastMeasuredHostHeightPx = newH
                if (shouldUseHorizontalLayout() && installedApps.isNotEmpty()) {
                    contentHost.post { populateTiles() }
                }
            }
        }

        // 拖拽靠近屏幕左右边缘时自动平滑滚屏，并在拖拽过程中淡化底部栏避免遮挡
        contentHost.setOnDragListener { v, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> {
                    if (appBar.visibility == View.VISIBLE) appBar.alpha = 0.2f
                    event.localState is String
                }
                DragEvent.ACTION_DRAG_LOCATION -> {
                    val edgeZone = 54 * density
                    val step = (20 * density).toInt()
                    val hs = activeHScroll
                    if (hs != null && v.width > 0) {
                        if (event.x < edgeZone) {
                            hs.smoothScrollBy(-step, 0)
                        } else if (event.x > v.width - edgeZone) {
                            hs.smoothScrollBy(step, 0)
                        }
                    }
                    true
                }
                DragEvent.ACTION_DRAG_ENDED -> {
                    if (appBar.visibility == View.VISIBLE) appBar.alpha = 1f
                    true
                }
                else -> true
            }
        }

        // Win8.1 标志性底部栏：左下角极简向下圆圈箭头「↓」进入 Apps 全部应用
        if (!isPreviewMode) {
            val footer = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (10 * density).toInt(), 0, (2 * density).toInt())
            }
            bottomFooterBar = footer
            val allAppsBtn = makeMetroCircleButton("↓") { openAppDrawer(focusSearch = false) }
            bottomAllAppsCircle = allAppsBtn
            val allAppsHint = TextView(context).apply {
                text = "全部应用"
                setTextColor(Color.parseColor("#88FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setPadding((8 * density).toInt(), 0, 0, 0)
                setOnClickListener { openAppDrawer(focusSearch = false) }
            }
            bottomAllAppsHint = allAppsHint
            footer.addView(allAppsBtn)
            footer.addView(allAppsHint, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val updBadge = TextView(context).apply {
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
                visibility = View.GONE
                setOnClickListener { showDesktopUpdateDialog() }
            }
            bottomUpdateBadge = updBadge
            footer.addView(updBadge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (10 * density).toInt()
            })
            val charmBtn = makeBareTopGlyph("≡") { openCharmBar() }
            bottomCharmGlyph = charmBtn
            val charmWrap = FrameLayout(context)
            charmWrap.addView(charmBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            val dotPx = (7.5f * density).toInt()
            val charmDot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#EF4444"))
                    setStroke((1f * density).toInt().coerceAtLeast(1), Color.WHITE)
                }
                visibility = View.GONE
            }
            bottomCharmRedDot = charmDot
            charmWrap.addView(charmDot, LayoutParams(dotPx, dotPx, Gravity.TOP or Gravity.END).apply {
                topMargin = (2 * density).toInt()
                marginEnd = (1 * density).toInt()
            })
            footer.addView(charmWrap, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            rootCol.addView(footer, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        applyChromeForegroundColors()

        addView(rootCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        appBar = MetroAppBar(
            context = context,
            onCycleSize = { cycleSelectedTileSize() },
            onMovePrev = { moveSelectedTile(-1) },
            onMoveNext = { moveSelectedTile(1) },
            onCycleGroup = { showGroupPickerForSelectedTile() },
            onPickColor = { picked -> editSelectedTile { it.copy(customColor = picked) } },
            onRename = { showRenameSelectedTileDialog() },
            onToggleOpaque = { editSelectedTile { it.copy(forceOpaque = !it.forceOpaque) } },
            onAppInfo = { openSelectedTileAppInfo() },
            onUninstall = { uninstallSelectedTileApp() },
            onFolderAction = { handleFolderActionForSelectedTile() },
            onUnpin = { unpinSelectedTile() },
            onClose = { clearEditSelection() }
        )
        addView(appBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        buildAppDrawer()
        buildJumpListOverlay()
        folderOverlay.apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(Color.parseColor("#CC050A14"))
            setOnClickListener { closeFolderOverlay() }
        }
        addView(folderOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        semanticZoomOverlay.apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(Color.parseColor("#E6060B14"))
            setOnClickListener { closeSemanticZoom() }
        }
        addView(semanticZoomOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        buildPeopleHubOverlay()
        addView(peopleHubOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        wp7ContextMenuOverlay.apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(Color.parseColor("#A6000000"))
            setOnClickListener { closeWp7ContextMenu() }
        }
        addView(wp7ContextMenuOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        charmBar = MetroCharmBar(
            context = context,
            isPreviewMode = isPreviewMode,
            onSearch = { openAppDrawer(focusSearch = true) },
            onAddSpecialTile = { showAddSpecialTileMenu() },
            onOpenSettings = { openModuleSettings() },
            onOpenNotificationAccess = { openNotificationAccessSettings() },
            onBackupRestore = { showBackupRestoreDialog() },
            onResetLayout = { confirmResetLayout() },
            onSwitchNative = onToggleNativeFallback,
            onCheckUpdate = { checkDesktopUpdateManual() },
            onDismissed = {
                bottomFooterBar?.let { footer ->
                    if (footer.visibility == View.VISIBLE) {
                        footer.animate().cancel()
                        footer.animate().alpha(1f).setDuration(160L).start()
                    }
                }
                notifyModalState()
            }
        )
        addView(charmBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        if (!isPreviewMode) {
            val flex = MetroFlexClockOverlay(
                context = context,
                onMediaCommand = { cmd -> handleMediaControlClick(cmd) },
                onHabitClicked = { hid ->
                    val tileView = tileByPackage["${PinnedTile.HABIT_PREFIX}$hid"]
                    if (tileView != null) {
                        incrementHabitTile(hid, tileView)
                    } else {
                        val cur = habitTilesMap[hid]
                        if (cur != null) {
                            val norm = normalizeHabitForToday(cur)
                            val nc = norm.todayCount + 1
                            val justDone = norm.todayCount < norm.dailyTarget && nc >= norm.dailyTarget
                            habitTilesMap[hid] = norm.copy(
                                todayCount = nc,
                                streak = if (justDone) norm.streak + 1 else norm.streak
                            )
                            MetroConfig.saveHabitTiles(context, habitTilesMap)
                        }
                    }
                },
                onFlexVisibilityChanged = { visible ->
                    suspendDesktopForFlex(visible)
                }
            )
            flex.setFeatureEnabled(config.flexDeskClockEnabled)
            flex.setShowAlbumEnabled(config.flexDeskShowAlbum)
            flexClockOverlay = flex
            addView(flex, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    private fun makeGap(dp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams((dp * density).toInt(), 1)
    }

    private fun makeBareTopGlyph(glyph: String, onClick: () -> Unit): TextView {
        val size = (32 * density).toInt()
        return TextView(context).apply {
            text = glyph
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener { onClick() }
        }
    }

    private fun makeMetroCircleButton(glyph: String, onClick: () -> Unit): TextView {
        val size = (if (isPreviewMode) 28 else 32) * density
        return TextView(context).apply {
            text = glyph
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#EEFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPreviewMode) 13.5f else 14.5f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#10FFFFFF"))
                setStroke((1.0f * density).toInt().coerceAtLeast(1), Color.parseColor("#A8FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(size.toInt(), size.toInt())
            setOnClickListener { onClick() }
        }
    }

    private fun buildAppDrawer() {
        drawerContainer.apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            isClickable = true
            // 仅加一层轻盈暗幕，底层 Start 磁贴隐藏后透出纯净 Win8.1 抽象背景，绝无重影
            setBackgroundColor(Color.parseColor("#58040812"))
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        val title = TextView(context).apply {
            text = "应用"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPreviewMode) 26f else 38f)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            letterSpacing = -0.025f
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val sortChip = TextView(context).apply {
            text = "按名称 ▾"
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding((10 * density).toInt(), (5 * density).toInt(), (10 * density).toInt(), (5 * density).toInt())
            setOnClickListener {
                drawerSortByRecent = !drawerSortByRecent
                text = if (drawerSortByRecent) "按最近 ▾" else "按名称 ▾"
                refreshDrawerListOrder()
            }
        }
        drawerSortBtn = sortChip
        topBar.addView(sortChip)
        topBar.addView(makeGap(6))
        topBar.addView(makeBareTopGlyph("#") { openJumpList() })
        topBar.addView(makeGap(4))
        topBar.addView(makeMetroCircleButton("←") { closeAppDrawer() })
        drawerTopBar = topBar
        drawerContainer.addView(topBar)

        // WP8 专属满屏极简顶栏：仅左上角粗白圆圈返回「←」+ 放大镜「⌕」，下方列表直接满屏铺开（无左侧黑槽）
        val wp8Header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, (4 * density).toInt(), 0, (10 * density).toInt())
        }
        val wp8BtnSize = (36 * density).toInt()
        val wp8BackArrow = Wp7RightArrowView(context).apply {
            rotation = 180f
            setOnClickListener { closeAppDrawer() }
        }
        val wp8SearchCircle = Wp7SearchCircleView(context).apply {
            setOnClickListener { toggleWpDrawerSearchBox() }
        }
        wp8Header.addView(wp8BackArrow, LinearLayout.LayoutParams(wp8BtnSize, wp8BtnSize))
        wp8Header.addView(makeGap(14))
        wp8Header.addView(wp8SearchCircle, LinearLayout.LayoutParams(wp8BtnSize, wp8BtnSize))
        wp8DrawerTopBar = wp8Header
        drawerContainer.addView(wp8Header)

        // WP7 专属极简头改为左侧竖排边槽（与主屏右侧黑槽 1:1 镜像对称），此处仅保留搜索框与横向体容器
        searchInput = EditText(context).apply {
            hint = "搜索应用（支持拼音首字母，长按应用固定到开始屏幕）"
            setHintTextColor(Color.parseColor("#88CBD5E1"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            isSingleLine = true
            val hPad = (4 * density).toInt()
            val vPad = (8 * density).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            background = ColorDrawable(Color.TRANSPARENT)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim().orEmpty()
                    drawerAdapter.applyFilter(searchQuery)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        val searchBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(searchInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(
                View(context).apply { setBackgroundColor(Color.parseColor("#38FFFFFF")) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1)
            )
        }
        val searchLp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (10 * density).toInt()
        }
        drawerSearchBox = searchBox
        drawerContainer.addView(searchBox, searchLp)

        // 主体横向容器：WP7 模式下左侧显示 52dp 纯黑边槽（顶部竖排 ← 与 ⌕），右侧顶格显示应用列表
        val drawerBodyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val wp7LeftRail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(0, (16 * density).toInt(), (8 * density).toInt(), 0)
        }
        val circleBtnSize = (36 * density).toInt()
        val wp7BackArrow = Wp7RightArrowView(context).apply {
            rotation = 180f
            setOnClickListener { closeAppDrawer() }
        }
        val wp7SearchCircle = Wp7SearchCircleView(context).apply {
            setOnClickListener { toggleWpDrawerSearchBox() }
        }
        wp7LeftRail.addView(wp7BackArrow, LinearLayout.LayoutParams(circleBtnSize, circleBtnSize))
        wp7LeftRail.addView(View(context), LinearLayout.LayoutParams(1, (14 * density).toInt()))
        wp7LeftRail.addView(wp7SearchCircle, LinearLayout.LayoutParams(circleBtnSize, circleBtnSize))
        wp7DrawerHeader = wp7LeftRail

        drawerAdapter = AppDrawerAdapter()
        drawerListView.apply {
            adapter = drawerAdapter
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            cacheColorHint = Color.TRANSPARENT
            selector = ColorDrawable(Color.TRANSPARENT)
        }
        drawerBodyRow.addView(wp7LeftRail, LinearLayout.LayoutParams((54 * density).toInt(), LayoutParams.MATCH_PARENT))
        drawerBodyRow.addView(drawerListView, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        drawerContainer.addView(drawerBodyRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(drawerContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun buildJumpListOverlay() {
        jumpListOverlay.apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(Color.parseColor("#F505080F"))
            setOnClickListener { closeJumpList() }
        }
        addView(jumpListOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun toggleWpDrawerSearchBox() {
        val sb = drawerSearchBox ?: return
        if (sb.visibility == View.VISIBLE) {
            hideSoftKeyboard()
            if (searchInput.text.isNotEmpty()) searchInput.setText("")
            sb.visibility = View.GONE
        } else {
            sb.visibility = View.VISIBLE
            focusDrawerSearchInput()
        }
    }

    private fun openJumpList() {
        val isWp = isActiveAnyWpOuterMode()
        val light = isLightAppearance()
        jumpListOverlay.setBackgroundColor(
            when {
                isWp && light -> Color.WHITE
                isWp -> Color.BLACK
                light -> Color.parseColor("#F5F8FAFC")
                else -> Color.parseColor("#F505080F")
            }
        )
        jumpListOverlay.removeAllViews()
        val available = drawerAdapter.availableSections()
        val letters = listOf("#") + ('A'..'Z').map { it.toString() }
        val accent = config.accentColor()

        val grid = GridLayout(context).apply {
            columnCount = 4
            val p = (18 * density).toInt()
            setPadding(p, p, p, p)
        }
        val tileSize = (64 * density).toInt()
        val margin = (6 * density).toInt()

        letters.forEach { letter ->
            val hasItems = available.contains(letter)
            val tv = TextView(context).apply {
                text = if (isWp && letter != "#") letter.lowercase(Locale.US) else letter
                gravity = if (isWp) Gravity.BOTTOM or Gravity.START else Gravity.CENTER
                if (isWp) setPadding((10 * density).toInt(), 0, 0, (6 * density).toInt())
                setTextColor(
                    when {
                        hasItems -> Color.WHITE
                        light -> Color.parseColor("#CBD5E1")
                        else -> Color.parseColor(if (isWp) "#333333" else "#475569")
                    }
                )
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isWp) 26f else 22f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setBackgroundColor(
                    when {
                        hasItems -> accent
                        light -> Color.parseColor("#F1F5F9")
                        else -> Color.parseColor(if (isWp) "#141414" else "#1AFFFFFF")
                    }
                )
                isEnabled = hasItems
                setOnClickListener {
                    closeJumpList()
                    if (drawerFilterPinnedOnly) {
                        drawerFilterPinnedOnly = false
                        drawerAdapter.applyFilter(searchQuery)
                    }
                    val pos = drawerAdapter.findHeaderPosition(letter)
                    if (pos >= 0) {
                        drawerListView.setSelection(pos)
                    }
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = tileSize
                height = tileSize
                setMargins(margin, margin, margin, margin)
            }
            grid.addView(tv, lp)
        }

        // 第 28 格：补齐完美 4×7 矩形 —— 「★」一键筛选已固定到开始屏幕的应用（与前 27 格完全同基线对齐）
        val starTile = TextView(context).apply {
            text = "★"
            gravity = if (isWp) Gravity.BOTTOM or Gravity.START else Gravity.CENTER
            if (isWp) setPadding((10 * density).toInt(), 0, 0, (6 * density).toInt())
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isWp) 24f else 22f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            background = GradientDrawable().apply {
                setColor(accent)
                if (drawerFilterPinnedOnly) {
                    setStroke((2.2f * density).toInt().coerceAtLeast(2), if (light) Color.parseColor("#0F172A") else Color.WHITE)
                }
            }
            setOnClickListener {
                closeJumpList()
                drawerFilterPinnedOnly = !drawerFilterPinnedOnly
                drawerAdapter.applyFilter(searchQuery)
                drawerListView.setSelection(0)
                Toast.makeText(
                    context,
                    if (drawerFilterPinnedOnly) "已筛选：固定在开始屏幕的应用" else "已显示全部应用",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        grid.addView(
            starTile,
            GridLayout.LayoutParams().apply {
                width = tileSize
                height = tileSize
                setMargins(margin, margin, margin, margin)
            }
        )

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        jumpListOverlay.addView(scroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        jumpListOverlay.visibility = View.VISIBLE
        jumpListOverlay.alpha = 0f
        jumpListOverlay.scaleX = 0.92f
        jumpListOverlay.scaleY = 0.92f
        jumpListOverlay.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
        notifyModalState()
    }

    private fun closeJumpList(): Boolean {
        if (jumpListOverlay.visibility != View.VISIBLE) return false
        jumpListOverlay.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(140L).withEndAction {
            jumpListOverlay.visibility = View.GONE
            notifyModalState()
        }.start()
        return true
    }

    private fun openCharmBar() {
        clearEditSelection()
        charmBar.setBottomInset(lastBottomInsetPx)
        charmBar.applyTheme(isLightAppearance())
        bottomFooterBar?.let { footer ->
            if (footer.visibility == View.VISIBLE) {
                footer.animate().cancel()
                footer.animate().alpha(0f).setDuration(140L).start()
            }
        }
        charmBar.show()
        notifyModalState()
    }

    private fun prepareAppDrawerAppearance(focusSearch: Boolean) {
        val isWp7 = isActiveWp7OuterMode()
        val isWp8 = isActiveWp8OuterMode()
        val isWp = isWp7 || isWp8
        val light = isLightAppearance()

        // 切换 WP7/WP8 极简 App List 外观（支持深/浅双色）vs Win8 通透 Apps 外观
        drawerContainer.setBackgroundColor(
            when {
                isWp && light -> Color.WHITE
                isWp -> Color.BLACK
                light -> Color.parseColor("#EBF4F8FC")
                else -> Color.parseColor("#58040812")
            }
        )
        searchInput.setTextColor(if (light) Color.parseColor("#111827") else Color.WHITE)
        searchInput.setHintTextColor(if (light) Color.parseColor("#64748B") else Color.parseColor("#88FFFFFF"))
        val drawerFg = if (light) Color.BLACK else Color.WHITE
        val drawerSubFg = if (light) Color.parseColor("#4B5563") else Color.parseColor("#CCFFFFFF")
        listOfNotNull(wp8DrawerTopBar, wp7DrawerHeader, drawerTopBar).forEach { bar ->
            for (i in 0 until bar.childCount) {
                when (val child = bar.getChildAt(i)) {
                    is Wp7RightArrowView -> child.strokeColor = drawerFg
                    is Wp7SearchCircleView -> child.strokeColor = drawerFg
                    is TextView -> {
                        child.setTextColor(if (child === drawerSortBtn) drawerSubFg else drawerFg)
                        if (child.background is GradientDrawable) {
                            child.background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(Color.TRANSPARENT)
                                setStroke((1.3f * density).toInt().coerceAtLeast(1), drawerFg)
                            }
                        }
                    }
                }
            }
        }
        drawerSearchBox?.background = GradientDrawable().apply {
            setColor(if (light) Color.parseColor("#12000000") else Color.parseColor("#1CFFFFFF"))
            setStroke((1 * density).toInt().coerceAtLeast(1), if (light) Color.parseColor("#33000000") else Color.parseColor("#33FFFFFF"))
        }
        if (!isPreviewMode) {
            val topInset = lastTopInsetPx.takeIf { it > 0 } ?: (32 * density).toInt()
            val bottomInset = lastBottomInsetPx.takeIf { it > 0 } ?: (24 * density).toInt()
            when {
                isWp7 -> drawerContainer.setPadding((6 * density).toInt(), topInset + (10 * density).toInt(), (16 * density).toInt(), bottomInset + (8 * density).toInt())
                isWp8 -> drawerContainer.setPadding((16 * density).toInt(), topInset + (10 * density).toInt(), (16 * density).toInt(), bottomInset + (8 * density).toInt())
                else -> {
                    val sidePad = (20 * density).toInt()
                    drawerContainer.setPadding(sidePad, topInset + (12 * density).toInt(), sidePad, bottomInset + (8 * density).toInt())
                }
            }
        }
        drawerTopBar?.visibility = if (isWp) View.GONE else View.VISIBLE
        wp7DrawerHeader?.visibility = if (isWp7) View.VISIBLE else View.GONE
        wp8DrawerTopBar?.visibility = if (isWp8) View.VISIBLE else View.GONE
        drawerSearchBox?.visibility = if (isWp && !focusSearch) View.GONE else View.VISIBLE
        if (isWp && drawerSortByRecent) {
            drawerSortByRecent = false
            drawerSortBtn?.text = "按名称 ▾"
            refreshDrawerListOrder()
        } else {
            drawerAdapter.notifyDataSetChanged()
        }
    }

    private fun openAppDrawer(focusSearch: Boolean) {
        clearEditSelection()
        charmBar.hide()
        val isWp = isActiveAnyWpOuterMode()
        prepareAppDrawerAppearance(focusSearch)

        drawerContainer.animate().cancel()
        rootCol.animate().cancel()
        drawerContainer.visibility = View.VISIBLE
        drawerContainer.alpha = 0f

        if (isWp) {
            // WP7 / WP8 标志性横向左滑进入：开始屏幕向左淡出，App List 从右侧横向滑入
            rootCol.animate().alpha(0f).translationX(-64 * density).setDuration(180L).withEndAction {
                if (drawerContainer.visibility == View.VISIBLE) {
                    rootCol.visibility = View.INVISIBLE
                    rootCol.translationX = 0f
                }
            }.start()
            drawerContainer.translationY = 0f
            drawerContainer.translationX = 120 * density
            drawerContainer.animate().alpha(1f).translationX(0f).setDuration(220L).setInterpolator(DecelerateInterpolator(1.6f)).withEndAction {
                if (focusSearch) focusDrawerSearchInput()
            }.start()
        } else {
            rootCol.animate().alpha(0f).setDuration(140L).withEndAction {
                if (drawerContainer.visibility == View.VISIBLE) {
                    rootCol.visibility = View.INVISIBLE
                }
            }.start()
            drawerContainer.translationX = 0f
            drawerContainer.translationY = 48 * density
            drawerContainer.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction {
                if (focusSearch) focusDrawerSearchInput()
            }.start()
        }
        notifyModalState()
    }

    private fun focusDrawerSearchInput() {
        searchInput.requestFocus()
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun closeAppDrawer(): Boolean {
        if (drawerContainer.visibility != View.VISIBLE) return false
        hideSoftKeyboard()
        if (drawerFilterPinnedOnly) {
            drawerFilterPinnedOnly = false
            drawerAdapter.applyFilter("")
        }
        if (searchInput.text.isNotEmpty()) {
            searchInput.setText("")
        }
        val isWp = isActiveAnyWpOuterMode()
        rootCol.visibility = View.VISIBLE
        rootCol.alpha = 0f
        if (isWp) {
            rootCol.translationX = -60 * density
            rootCol.animate().alpha(1f).translationX(0f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.5f)).start()
            drawerContainer.animate().alpha(0f).translationX(120 * density).setDuration(180L).withEndAction {
                drawerContainer.visibility = View.GONE
                drawerContainer.translationX = 0f
                notifyModalState()
            }.start()
        } else {
            rootCol.animate().alpha(1f).setDuration(180L).start()
            drawerContainer.animate().alpha(0f).translationY(36 * density).setDuration(150L).withEndAction {
                drawerContainer.visibility = View.GONE
                drawerContainer.translationY = 0f
                notifyModalState()
            }.start()
        }
        return true
    }

    fun handleBackPress(): Boolean {
        if (flexClockOverlay?.isFlexVisible() == true) {
            flexClockOverlay?.hideFlexMode()
            return true
        }
        if (closeWp7ContextMenu()) return true
        if (closePeopleHub()) return true
        if (closeSemanticZoom()) return true
        if (closeFolderOverlay()) return true
        if (closeJumpList()) return true
        if (charmBar.hide()) {
            notifyModalState()
            return true
        }
        if (clearEditSelection()) return true
        if (closeAppDrawer()) return true
        // 若当前在首页且已横向/竖向滚动离开起点，返回手势平滑滚回第一组
        val hs = activeHScroll
        if (hs != null && hs.scrollX > (24 * density).toInt()) {
            hs.smoothScrollTo(0, 0)
            savedScrollX = 0
            notifyModalState()
            return true
        }
        val vs = activeVScroll
        if (vs != null && vs.scrollY > (24 * density).toInt()) {
            vs.smoothScrollTo(0, 0)
            savedScrollY = 0
            notifyModalState()
            return true
        }
        return false
    }

    /** 按 Home 键回到桌面时调用：一键关闭所有浮层并平滑回到第 1 组 */
    fun resetToHomeStart() {
        closeWp7ContextMenu()
        closePeopleHub()
        closeSemanticZoom()
        closeFolderOverlay()
        closeJumpList()
        charmBar.hide()
        clearEditSelection()
        closeAppDrawer()
        activeHScroll?.smoothScrollTo(0, 0)
        activeVScroll?.smoothScrollTo(0, 0)
        savedScrollX = 0
        savedScrollY = 0
        notifyModalState()
    }

    fun shouldInterceptBack(): Boolean {
        val scrolledH = (activeHScroll?.scrollX ?: 0) > (24 * density).toInt()
        val scrolledV = (activeVScroll?.scrollY ?: 0) > (24 * density).toInt()
        return hasAnyModalOpen() || scrolledH || scrolledV
    }

    private fun hasAnyModalOpen(): Boolean {
        return wp7ContextMenuOverlay.visibility == View.VISIBLE ||
            peopleHubOverlay.visibility == View.VISIBLE ||
            semanticZoomOverlay.visibility == View.VISIBLE ||
            folderOverlay.visibility == View.VISIBLE ||
            jumpListOverlay.visibility == View.VISIBLE ||
            charmBar.isShowing() ||
            selectedEditPkg != null ||
            drawerContainer.visibility == View.VISIBLE
    }

    private fun notifyModalState() {
        onOverlayModalChanged?.invoke(shouldInterceptBack())
    }

    private fun hideSoftKeyboard() {
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(windowToken, 0)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 编辑态下：点击任意卡片与底部 AppBar 之外的空白区域，自动完成退出编辑
        if (selectedEditPkg != null && ev.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!isPointInsideView(ev.rawX, ev.rawY, appBar)) {
                val hitAnyEditableTile = tileByPackage.values.any { tile ->
                    tile.visibility == View.VISIBLE && isPointInsideView(ev.rawX, ev.rawY, tile)
                }
                if (!hitAnyEditableTile) {
                    clearEditSelection()
                }
            }
        }
        // WP7 / WP8 竖屏下：在全部应用中实时跟手向右滑回开始屏幕
        if (drawerContainer.visibility == View.VISIBLE && jumpListOverlay.visibility != View.VISIBLE && !shouldUseHorizontalLayout() && !wpSwipeToDrawerActive) {
            val w = width.coerceAtLeast(1).toFloat()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    drawerTouchDownX = ev.x
                    drawerTouchDownY = ev.y
                    wpSwipeBackToHomeActive = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - drawerTouchDownX
                    val dy = ev.y - drawerTouchDownY
                    if (!wpSwipeBackToHomeActive && dx > 18 * density && dx > abs(dy) * 1.35f) {
                        wpSwipeBackToHomeActive = true
                        wpSwipeStartX = ev.x
                        drawerContainer.animate().cancel()
                        rootCol.animate().cancel()
                        rootCol.visibility = View.VISIBLE
                        val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancelEv)
                        cancelEv.recycle()
                    }
                    if (wpSwipeBackToHomeActive) {
                        val drag = (ev.x - wpSwipeStartX).coerceIn(0f, w)
                        val progress = (drag / w).coerceIn(0f, 1f)
                        drawerContainer.translationX = drag
                        drawerContainer.alpha = (1f - progress * 0.45f).coerceIn(0.25f, 1f)
                        rootCol.translationX = -(1f - progress) * w * 0.35f
                        rootCol.alpha = (0.25f + progress * 0.75f).coerceIn(0f, 1f)
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (wpSwipeBackToHomeActive) {
                        wpSwipeBackToHomeActive = false
                        val drag = (ev.x - wpSwipeStartX).coerceAtLeast(0f)
                        if (drag > w * 0.20f) {
                            hideSoftKeyboard()
                            if (drawerFilterPinnedOnly) {
                                drawerFilterPinnedOnly = false
                                drawerAdapter.applyFilter("")
                            }
                            if (searchInput.text.isNotEmpty()) searchInput.setText("")
                            rootCol.animate().translationX(0f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.5f)).start()
                            drawerContainer.animate().translationX(w).alpha(0f).setDuration(180L).setInterpolator(DecelerateInterpolator(1.4f)).withEndAction {
                                drawerContainer.visibility = View.GONE
                                drawerContainer.translationX = 0f
                                drawerContainer.alpha = 1f
                                notifyModalState()
                            }.start()
                        } else {
                            drawerContainer.animate().translationX(0f).alpha(1f).setDuration(170L).setInterpolator(DecelerateInterpolator(1.5f)).start()
                            rootCol.animate().translationX(-w * 0.35f).alpha(0f).setDuration(170L).withEndAction {
                                if (drawerContainer.visibility == View.VISIBLE) {
                                    rootCol.visibility = View.INVISIBLE
                                    rootCol.translationX = 0f
                                }
                            }.start()
                        }
                        return true
                    }
                }
            }
        }
        if (!hasAnyModalOpen() || wpSwipeToDrawerActive) {
            if (ev.pointerCount >= 2 && !isActiveAnyWpOuterMode() && !wpSwipeToDrawerActive) {
                pinchDetector.onTouchEvent(ev)
            }
            val canWpSwipeToDrawer = !shouldUseHorizontalLayout() && selectedEditPkg == null && width > 0
            val w = width.coerceAtLeast(1).toFloat()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(blankLongPressRunnable)
                    blankLongPressTriggered = false
                    wpSwipeToDrawerActive = false
                    touchDownX = ev.x
                    touchDownY = ev.y
                    edgeCharmGesture = !isActiveAnyWpOuterMode() && width > 0 && ev.x >= width - (26 * density)
                    downOnBlankArea = !isPreviewMode && selectedEditPkg == null && !isPointOnAnyTileOrInteractiveBar(ev.rawX, ev.rawY)
                    if (downOnBlankArea) {
                        handler.postDelayed(blankLongPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    handler.removeCallbacks(blankLongPressRunnable)
                }
                MotionEvent.ACTION_MOVE -> {
                    val moveSlop = 12 * density
                    val dx = ev.x - touchDownX
                    val dy = ev.y - touchDownY
                    if (ev.pointerCount > 1 || abs(dx) > moveSlop || abs(dy) > moveSlop) {
                        handler.removeCallbacks(blankLongPressRunnable)
                    }
                    if (canWpSwipeToDrawer && !edgeCharmGesture && ev.pointerCount == 1) {
                        if (!wpSwipeToDrawerActive && dx < -18 * density && abs(dx) > abs(dy) * 1.35f) {
                            wpSwipeToDrawerActive = true
                            wpSwipeStartX = ev.x
                            prepareAppDrawerAppearance(focusSearch = false)
                            drawerContainer.animate().cancel()
                            rootCol.animate().cancel()
                            drawerContainer.visibility = View.VISIBLE
                            drawerContainer.translationY = 0f
                            drawerContainer.translationX = w
                            drawerContainer.alpha = 1f
                            val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancelEv)
                            cancelEv.recycle()
                        }
                        if (wpSwipeToDrawerActive) {
                            val drag = (wpSwipeStartX - ev.x).coerceIn(0f, w)
                            val progress = (drag / w).coerceIn(0f, 1f)
                            drawerContainer.translationX = w - drag
                            drawerContainer.alpha = (0.55f + progress * 0.45f).coerceIn(0f, 1f)
                            rootCol.translationX = -drag * 0.35f
                            rootCol.alpha = (1f - progress * 0.75f).coerceIn(0.15f, 1f)
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(blankLongPressRunnable)
                    if (wpSwipeToDrawerActive) {
                        wpSwipeToDrawerActive = false
                        rootCol.animate().translationX(0f).alpha(1f).setDuration(160L).start()
                        drawerContainer.animate().translationX(w).alpha(0f).setDuration(160L).withEndAction {
                            drawerContainer.visibility = View.GONE
                            drawerContainer.translationX = 0f
                            drawerContainer.alpha = 1f
                        }.start()
                        return true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(blankLongPressRunnable)
                    if (wpSwipeToDrawerActive) {
                        wpSwipeToDrawerActive = false
                        val drag = (wpSwipeStartX - ev.x).coerceAtLeast(0f)
                        if (drag > w * 0.20f) {
                            rootCol.animate().translationX(-w * 0.35f).alpha(0f).setDuration(180L).withEndAction {
                                if (drawerContainer.visibility == View.VISIBLE) {
                                    rootCol.visibility = View.INVISIBLE
                                    rootCol.translationX = 0f
                                }
                            }.start()
                            drawerContainer.animate().translationX(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.6f)).withEndAction {
                                notifyModalState()
                            }.start()
                        } else {
                            rootCol.animate().translationX(0f).alpha(1f).setDuration(180L).setInterpolator(DecelerateInterpolator(1.5f)).start()
                            drawerContainer.animate().translationX(w).alpha(0f).setDuration(180L).withEndAction {
                                drawerContainer.visibility = View.GONE
                                drawerContainer.translationX = 0f
                                drawerContainer.alpha = 1f
                            }.start()
                        }
                        return true
                    }
                    if (blankLongPressTriggered) {
                        blankLongPressTriggered = false
                        return true
                    }
                    val dx = ev.x - touchDownX
                    val dy = ev.y - touchDownY
                    if (edgeCharmGesture && dx < -48 * density && abs(dx) > abs(dy) * 1.4f) {
                        openCharmBar()
                        return true
                    }
                    // 双击桌面空白处息屏锁屏（复刻三星 One UI 原生双击锁屏）
                    if (downOnBlankArea && config.doubleTapToSleep && abs(dx) < 16 * density && abs(dy) < 16 * density) {
                        val nowMs = SystemClock.uptimeMillis()
                        val nearLast = abs(ev.x - lastBlankTapX) < 42 * density && abs(ev.y - lastBlankTapY) < 42 * density
                        if (nowMs - lastBlankTapTimeMs in 40L..340L && nearLast) {
                            lastBlankTapTimeMs = 0L
                            downOnBlankArea = false
                            lockScreenViaPowerManager()
                            return true
                        } else {
                            lastBlankTapTimeMs = nowMs
                            lastBlankTapX = ev.x
                            lastBlankTapY = ev.y
                        }
                    }
                    downOnBlankArea = false
                }
            }
        } else {
            handler.removeCallbacks(blankLongPressRunnable)
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun lockScreenViaPowerManager() {
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return
            val now = SystemClock.uptimeMillis()
            // 优先调用三星原生 semGoToSleep 或标准隐藏 API goToSleep(uptimeMillis)
            val invoked = runCatching {
                pm.javaClass.getMethod("semGoToSleep", Long::class.javaPrimitiveType).invoke(pm, now)
                true
            }.getOrDefault(false) || runCatching {
                pm.javaClass.getMethod(
                    "goToSleep",
                    Long::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                ).invoke(pm, now, 2, 0)
                true
            }.getOrDefault(false) || runCatching {
                pm.javaClass.getMethod("goToSleep", Long::class.javaPrimitiveType).invoke(pm, now)
                true
            }.getOrDefault(false)
            if (!invoked) {
                Toast.makeText(context, "当前设备不支持桌面直接息屏", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun isPointOnAnyTileOrInteractiveBar(rawX: Float, rawY: Float): Boolean {
        topHeaderBar?.let { if (isPointInsideView(rawX, rawY, it)) return true }
        bottomFooterBar?.let { if (isPointInsideView(rawX, rawY, it)) return true }
        for (anchor in groupAnchorViews.values) {
            // 内屏横向分组模式中 groupAnchorViews 存的是整列容器 colView，仅其第 0 个子视图为分组标题栏，不能把整列空白误判为交互区
            val targetHeader = if (anchor is ViewGroup && anchor.childCount > 0) anchor.getChildAt(0) else anchor
            if (isPointInsideView(rawX, rawY, targetHeader)) return true
        }
        for (tile in allRenderedTiles) {
            if (isPointInsideView(rawX, rawY, tile)) return true
        }
        return false
    }

    private fun isPointInsideView(rawX: Float, rawY: Float, view: View): Boolean {
        if (view.visibility != View.VISIBLE || !view.isAttachedToWindow) return false
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return rawX >= loc[0] && rawX <= loc[0] + view.width &&
            rawY >= loc[1] && rawY <= loc[1] + view.height
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && w != lastMeasuredWidthPx) {
            lastMeasuredWidthPx = w
            val wantHoriz = shouldUseHorizontalLayout()
            if (installedApps.isNotEmpty()) {
                val wasActive = isActive
                // 折叠/展开切换瞬间立刻停掉翻转调度器，待新形态渲染完成后再恢复
                if (lastHorizontalMode != wantHoriz) {
                    setActive(false)
                }
                post {
                    if (lastHorizontalMode != wantHoriz) populateTiles()
                    drawerAdapter.applyFilter(searchQuery)
                    if (wasActive && isAttachedToWindow && visibility == View.VISIBLE) {
                        setActive(true)
                    }
                }
            }
        }
    }

    private fun computeDrawerColumns(): Int {
        if (isPreviewMode) return 1
        val w = if (width > 0) width else resources.displayMetrics.widthPixels
        val widthDp = w / density
        return when {
            widthDp >= 700f -> 3
            widthDp >= 520f -> 2
            else -> 1
        }
    }

    private fun shouldUseHorizontalLayout(): Boolean {
        val w = if (width > 0) width else resources.displayMetrics.widthPixels
        val widthDp = w / density
        return !isPreviewMode && config.horizontalOnWide && widthDp >= 540f
    }

    fun reloadInstalledApps() {
        val gen = loadGeneration.incrementAndGet()
        val appContext = context.applicationContext ?: context
        ioExecutor.execute {
            val pm = appContext.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val entries = runCatching {
                pm.queryIntentActivities(intent, 0)
                    .filter { it.activityInfo.packageName != MetroConfig.TARGET_LAUNCHER }
                    .distinctBy { it.activityInfo.packageName }
                    .map { info ->
                        val label = info.loadLabel(pm).toString()
                        val pkgName = info.activityInfo.packageName
                        val instTime = runCatching { pm.getPackageInfo(pkgName, 0).firstInstallTime }.getOrDefault(0L)
                        val (secKey, fullPy, initPy) = extractPinyinInfo(label)
                        AppEntry(
                            packageName = pkgName,
                            label = label,
                            sectionKey = secKey,
                            resolveInfo = info,
                            installTime = instTime,
                            pinyinKey = fullPy,
                            initialsKey = initPy
                        )
                    }
                    .sortedWith(compareBy<AppEntry> { if (it.sectionKey == "#") "0" else it.sectionKey }
                        .thenBy { it.pinyinKey }
                        .thenBy { it.label.lowercase(Locale.getDefault()) })
            }.getOrDefault(emptyList())

            val savedPins = MetroConfig.loadPinnedTiles(context)

            handler.post {
                if (gen != loadGeneration.get()) return@post
                installedApps = entries
                appMap = entries.associateBy { it.packageName }
                pinnedTiles = if (savedPins != null) {
                    // 平滑迁移旧版存档：将已合并的 live:clock 原地升级为 live:calendar 并去除重复日历磁贴
                    val legacyClockId = "${PinnedTile.LIVE_PREFIX}clock"
                    val calId = "${PinnedTile.LIVE_PREFIX}calendar"
                    val migratedRaw = if (savedPins.any { it.packageName == legacyClockId }) {
                        val list = mutableListOf<PinnedTile>()
                        var calEmitted = false
                        savedPins.forEach { tile ->
                            when (tile.packageName) {
                                legacyClockId -> {
                                    if (!calEmitted) {
                                        list.add(tile.copy(packageName = calId))
                                        calEmitted = true
                                    }
                                }
                                calId -> {
                                    if (!calEmitted) {
                                        list.add(tile)
                                        calEmitted = true
                                    }
                                }
                                else -> list.add(tile)
                            }
                        }
                        MetroConfig.savePinnedTiles(context, list)
                        list
                    } else {
                        savedPins
                    }
                    val valid = migratedRaw.filter {
                        liveCardSpecs.containsKey(it.packageName) ||
                            systemTileSpecs.containsKey(it.packageName) ||
                            it.packageName.startsWith(PinnedTile.FOLDER_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.CONTACT_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.NEWS_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.ALBUM_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.COUNTDOWN_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.NOTE_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.PAIR_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.PET_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.HABIT_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.WIDGET_PREFIX) ||
                            it.packageName.startsWith(PinnedTile.SHORTCUT_PREFIX) ||
                            appMap.containsKey(it.packageName)
                    }.toMutableList()
                    val prepend = mutableListOf<PinnedTile>()
                    // 兼容老版本存档：若尚未包含内置动态磁贴，自动补齐
                    if (valid.none { it.packageName.startsWith(PinnedTile.LIVE_PREFIX) }) {
                        liveCardSpecs.values.forEach { spec ->
                            prepend.add(PinnedTile(spec.id, spec.defaultSize, spec.defaultGroup, null))
                        }
                    }
                    if (valid.none { it.packageName.startsWith(PinnedTile.SYS_PREFIX) }) {
                        systemTileSpecs.values.filter { !it.optionalQuickAction }.forEach { spec ->
                            prepend.add(PinnedTile(spec.id, spec.defaultSize, PinnedTile.GROUP_TOOLS, null))
                        }
                    }
                    (prepend + valid).toMutableList()
                } else {
                    buildDefaultPins(entries).toMutableList()
                }
                pinsInitialized = true
                syncPinnedShortcutsFromSystem(autoAddNew = true)
                populateTiles()
                refreshDrawerListOrder()
            }
        }
    }

    private val hanToLatin: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Han-Latin; Latin-ASCII") }.getOrNull()
    }

    /**
     * 使用 Android 原生 ICU 拼音转换器提取中文/英文应用的：
     * (sectionKey: A-Z或#, pinyinKey: 全拼用于排序与搜索, initialsKey: 拼音首字母简拼用于搜索)
     */
    private fun extractPinyinInfo(label: String): Triple<String, String, String> {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return Triple("#", "", "")
        val rawLatin = runCatching {
            hanToLatin?.transliterate(trimmed)
        }.getOrNull() ?: trimmed

        // 按空格/标点拆词，提取全拼与每个音节的首字母
        val tokens = rawLatin.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }

        val fullPy = tokens.joinToString("")
        val initials = tokens.mapNotNull { it.firstOrNull() }.joinToString("")
        val firstAlpha = fullPy.firstOrNull()?.uppercaseChar()
        val section = if (firstAlpha != null && firstAlpha in 'A'..'Z') firstAlpha.toString() else "#"
        return Triple(section, fullPy.ifEmpty { trimmed.lowercase(Locale.getDefault()) }, initials)
    }

    fun resetPinsToDefault() {
        clearEditSelection()
        MetroConfig.clearPinnedTiles(context)
        pinnedTiles = buildDefaultPins(installedApps).toMutableList()
        populateTiles()
        drawerAdapter.notifyDataSetChanged()
    }

    private fun buildDefaultPins(entries: List<AppEntry>): List<PinnedTile> {
        // 第 1 组「日常」（日历宽卡 + 电话/短信 + 人脉/相册 + 实时天气宽卡 + 实时进度动态磁贴）
        val dailyPins = listOf(
            PinnedTile("${PinnedTile.LIVE_PREFIX}calendar", TileSize.WIDE, PinnedTile.GROUP_DAILY, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}phone", TileSize.MEDIUM, PinnedTile.GROUP_DAILY, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}sms", TileSize.MEDIUM, PinnedTile.GROUP_DAILY, null),
            PinnedTile("${PinnedTile.LIVE_PREFIX}people", TileSize.MEDIUM, PinnedTile.GROUP_DAILY, null),
            PinnedTile("${PinnedTile.LIVE_PREFIX}photos", TileSize.MEDIUM, PinnedTile.GROUP_DAILY, null),
            PinnedTile("${PinnedTile.LIVE_PREFIX}weather", TileSize.WIDE, PinnedTile.GROUP_DAILY, null),
            PinnedTile("${PinnedTile.LIVE_PREFIX}live_activity", TileSize.WIDE, PinnedTile.GROUP_DAILY, null)
        )

        // 第 2 组「探索与工具」（严格 4×8 满格：浏览器/相机 + 音乐专辑宽卡 + 资讯头条宽卡 + 商店与 4 枚 1×1 工具方阵）
        val toolsPins = listOf(
            PinnedTile("${PinnedTile.SYS_PREFIX}browser", TileSize.MEDIUM, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}camera", TileSize.MEDIUM, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.LIVE_PREFIX}music", TileSize.WIDE, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.LIVE_PREFIX}news", TileSize.WIDE, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}store", TileSize.MEDIUM, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}calculator", TileSize.SMALL, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}files", TileSize.SMALL, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}alarm", TileSize.SMALL, PinnedTile.GROUP_TOOLS, null),
            PinnedTile("${PinnedTile.SYS_PREFIX}settings", TileSize.SMALL, PinnedTile.GROUP_TOOLS, null)
        )

        // 第 3 组「常用应用」（严格 4×8 满格：智能按本机已装微信/支付宝配快捷扫码付款方阵 + 桌面/电量 + 高频 App）
        val installedPkgs = entries.map { it.packageName }.toSet()
        val hasWeChat = "com.tencent.mm" in installedPkgs
        val hasAlipay = "com.eg.android.AlipayGphone" in installedPkgs
        val hasSelfApp = MetroConfig.MODULE_PACKAGE in installedPkgs
        val candidates = entries.filter {
            !coveredNativePackages.contains(it.packageName) && it.packageName != MetroConfig.MODULE_PACKAGE
        }
        val ranked = candidates.sortedWith(
            compareBy<AppEntry> { entry ->
                val idx = priorityThirdPartyPackages.indexOf(entry.packageName)
                if (idx >= 0) idx else 1000
            }.thenBy { it.label.lowercase(Locale.getDefault()) }
        )

        val appPins = mutableListOf<PinnedTile>()
        // Row 1-2：顶部两张高频核心 App（优先微信/支付宝，各 2×2）
        val topTwoApps = ranked.take(2)
        topTwoApps.forEach { app ->
            appPins.add(PinnedTile(app.packageName, TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
        }
        // Row 3-4：若同时安装微信和支付宝，排 4 枚 1×1 品牌色扫码/付款方阵 + 2×2 桌面预览；否则排桌面 + 电量
        if (hasWeChat && hasAlipay) {
            appPins.add(PinnedTile("${PinnedTile.SYS_PREFIX}wx_scan", TileSize.SMALL, PinnedTile.DEFAULT_GROUP, null))
            appPins.add(PinnedTile("${PinnedTile.SYS_PREFIX}wx_pay", TileSize.SMALL, PinnedTile.DEFAULT_GROUP, null))
            appPins.add(PinnedTile("${PinnedTile.SYS_PREFIX}ali_scan", TileSize.SMALL, PinnedTile.DEFAULT_GROUP, null))
            appPins.add(PinnedTile("${PinnedTile.SYS_PREFIX}ali_pay", TileSize.SMALL, PinnedTile.DEFAULT_GROUP, null))
            appPins.add(PinnedTile("${PinnedTile.LIVE_PREFIX}desktop", TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
        } else {
            appPins.add(PinnedTile("${PinnedTile.LIVE_PREFIX}desktop", TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
            appPins.add(PinnedTile("${PinnedTile.LIVE_PREFIX}battery", TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
        }
        // Row 5-6：电量（或第 3 高频 App）+ OneUI Metro 模块入口（2×2，背面带新手操作提示）
        val remainApps = ranked.drop(topTwoApps.size)
        var cursor = 0
        if (hasWeChat && hasAlipay) {
            appPins.add(PinnedTile("${PinnedTile.LIVE_PREFIX}battery", TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
            if (hasSelfApp) {
                appPins.add(PinnedTile(MetroConfig.MODULE_PACKAGE, TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, Color.parseColor("#0078D7")))
            } else {
                remainApps.getOrNull(cursor++)?.let {
                    appPins.add(PinnedTile(it.packageName, TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
                }
            }
        } else {
            if (hasSelfApp) {
                appPins.add(PinnedTile(MetroConfig.MODULE_PACKAGE, TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, Color.parseColor("#0078D7")))
                remainApps.getOrNull(cursor++)?.let {
                    appPins.add(PinnedTile(it.packageName, TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
                }
            } else {
                repeat(2) {
                    remainApps.getOrNull(cursor++)?.let {
                        appPins.add(PinnedTile(it.packageName, TileSize.MEDIUM, PinnedTile.DEFAULT_GROUP, null))
                    }
                }
            }
        }
        // Row 7-8：8 枚 1×1 高频应用小磁贴严丝合缝凑齐底排 4×2 满格
        remainApps.drop(cursor).take(8).forEach { app ->
            appPins.add(PinnedTile(app.packageName, TileSize.SMALL, PinnedTile.DEFAULT_GROUP, null))
        }

        return dailyPins + toolsPins + appPins
    }

    private fun persistCustomPins() {
        MetroConfig.savePinnedTiles(context, pinnedTiles)
    }

    private fun loadIconAndColorAsync(entry: AppEntry, fallbackColor: Int, onReady: (Drawable?, Int) -> Unit) {
        val cachedProcessed = MetroIconProcessor.getCached(entry.packageName)
        val cachedColor = MetroColorExtractor.getCached(entry.packageName)
        if (cachedProcessed != null && cachedColor != null) {
            onReady(if (config.monochromeIcons) cachedProcessed.monochrome else cachedProcessed.frameless, cachedColor)
            return
        }
        val appContext = context.applicationContext ?: context
        ioExecutor.execute {
            val rawDrawable = iconCache.get(entry.packageName) ?: runCatching {
                entry.resolveInfo.loadIcon(appContext.packageManager)
            }.getOrNull()
            if (rawDrawable != null) {
                iconCache.put(entry.packageName, rawDrawable)
            }
            val color = MetroColorExtractor.extract(entry.packageName, rawDrawable, fallbackColor)
            val processed = MetroIconProcessor.process(entry.packageName, rawDrawable, resources)
            handler.post {
                val chosen = if (processed != null) {
                    if (config.monochromeIcons) processed.monochrome else processed.frameless
                } else {
                    rawDrawable
                }
                onReady(chosen, color)
            }
        }
    }

    private fun populateTiles() {
        // 保留当前滚动位置，防止调整磁贴大小/排序后跳回第一个分组
        activeHScroll?.let { savedScrollX = it.scrollX }
        activeVScroll?.let { savedScrollY = it.scrollY }

        contentHost.removeAllViews()
        liveTiles.clear()
        allRenderedTiles.clear()
        tileByPackage.clear()
        groupHeaderViews.clear()
        folderViewById.clear()
        groupAnchorViews.clear()
        clockTextView = null
        dateSubView = null
        calDayTextView = null
        calWeekTextView = null
        calEventLineView = null
        calTile = null
        batteryTextView = null
        batteryTile = null
        alarmTile = null
        alarmTileSize = TileSize.SMALL
        alarmStatusView = null
        alarmDotView = null
        alarmGlyphView = null
        weatherTile = null
        weatherTempView = null
        weatherIconView = null
        weatherCityView = null
        weatherDescView = null
        weatherForecastRow = null
        peopleMosaicView = null
        mediaTitleView = null
        mediaArtistView = null
        mediaPlayBtn = null
        mediaAlbumArtView = null
        mediaScrimView = null
        mediaIdleGlyphView = null
        photosTileView = null
        newsTileView = null
        customNewsViewsMap.values.forEach { it.setActive(false) }
        customNewsViewsMap.clear()
        customAlbumViewsMap.values.forEach { it.setActive(false) }
        customAlbumViewsMap.clear()
        petTileViewsMap.values.forEach { it.setActive(false) }
        petTileViewsMap.clear()
        habitTileViewsMap.clear()
        liveActivityCatView = null
        liveActivityTitleView = null
        liveActivityDetailView = null
        desktopPreviewView = null
        desktopBackdropPreview = null

        val useHorizontal = shouldUseHorizontalLayout()
        lastHorizontalMode = useHorizontal
        applyOuterStyleChrome(useHorizontal)

        val palette = config.palette()
        var colorCursor = 0
        fun nextColor(): Int = palette[colorCursor++ % palette.size]

        // 所有分组一视同仁，按用户自定义 groupOrder + 出现顺序聚合
        val rawGrouped = linkedMapOf<String, MutableList<PinnedTile>>()
        pinnedTiles.forEach { pin ->
            val valid = liveCardSpecs.containsKey(pin.packageName) ||
                systemTileSpecs.containsKey(pin.packageName) ||
                pin.packageName.startsWith(PinnedTile.FOLDER_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.CONTACT_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.NEWS_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.ALBUM_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.COUNTDOWN_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.NOTE_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.PAIR_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.PET_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.HABIT_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.WIDGET_PREFIX) ||
                pin.packageName.startsWith(PinnedTile.SHORTCUT_PREFIX) ||
                appMap.containsKey(pin.packageName)
            if (valid) {
                rawGrouped.getOrPut(pin.group) { mutableListOf() }.add(pin)
            }
        }
        val orderedKeys = linkedSetOf<String>()
        groupOrder.forEach { if (rawGrouped.containsKey(it)) orderedKeys.add(it) }
        rawGrouped.keys.forEach { orderedKeys.add(it) }
        val groupedPins = linkedMapOf<String, MutableList<PinnedTile>>()
        orderedKeys.forEach { k -> rawGrouped[k]?.let { groupedPins[k] = it } }

        if (useHorizontal) {
            val hScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                setOnScrollChangeListener { _, scrollX, _, _, _ ->
                    savedScrollX = scrollX
                    parallaxBackdrop.setScrollProgress(scrollX)
                    notifyModalState()
                }
            }
            activeHScroll = hScroll
            activeVScroll = null

            val rowTopPad = (4 * density).toInt()
            val rowBottomPad = (8 * density).toInt()
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, rowTopPad, (28 * density).toInt(), rowBottomPad)
            }
            val screenW = if (width > 0) width else resources.displayMetrics.widthPixels
            val screenH = if (height > 0) height else resources.displayMetrics.heightPixels
            val availW = (screenW - (40 * density)).coerceAtLeast(360 * density)
            val measuredHostH = contentHost.height.toFloat()
            if (measuredHostH > 200f) {
                lastMeasuredHostHeightPx = measuredHostH.toInt()
            }
            val chromeReserveH = if (measuredHostH > 200f && screenH > measuredHostH) {
                (screenH - measuredHostH).coerceIn(120 * density, 260 * density)
            } else {
                180 * density
            }
            val availH = if (measuredHostH > 200f) {
                measuredHostH
            } else {
                (screenH - chromeReserveH).coerceAtLeast(360 * density)
            }
            val shortSideH = minOf(screenW, screenH).toFloat()
            val unifiedAvailH = minOf(availH, (shortSideH - chromeReserveH).coerceAtLeast(320 * density))
            val byWidth = (availW / 8.85f).toInt()
            val gapPx = (6 * density).toInt()
            val groupHeaderH = (32 * density).toInt()
            // 统一以屏幕短边（横屏可用高度）为基准反算 8 行边长，确保内屏横屏与竖屏卡片高度 100% 像素级完全一致
            val usableGridH = (unifiedAvailH - groupHeaderH - rowTopPad - rowBottomPad).toInt().coerceAtLeast((280 * density).toInt())
            val cellFor8Rows = (usableGridH - 7 * gapPx) / 8
            val cellSizePx = minOf(byWidth, cellFor8Rows)
                .coerceIn((42 * density).toInt(), (72 * density).toInt())
            val dynamicMaxRows = 8

            // 竖持卡片收敛后，让顶栏「开始」与底栏「全部应用」同步向卡片靠拢，保持与横屏完全一致的紧凑间距
            val actualBlockH = groupHeaderH + dynamicMaxRows * cellSizePx + (dynamicMaxRows - 1) * gapPx + rowTopPad + rowBottomPad
            val extraHalfV = ((availH - actualBlockH) / 2f).toInt().coerceAtLeast(0)
            topHeaderBar?.translationY = extraHalfV.toFloat()
            bottomFooterBar?.translationY = -extraHalfV.toFloat()

            var isFirstGroup = true
            groupedPins.forEach { (groupName, pins) ->
                val colView = makeGroupColumn(groupName, groupName, 4, cellSizePx, maxRows = dynamicMaxRows, acceptsDrop = true) { grid ->
                    pins.forEachIndexed { idx, pin ->
                        addEditableTileToGrid(grid, pin, nextColor(), idx)
                    }
                }
                groupAnchorViews[groupName] = colView
                val lp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    if (!isFirstGroup) marginStart = (26 * density).toInt()
                }
                isFirstGroup = false
                row.addView(colView, lp)
            }

            hScroll.addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            contentHost.addView(hScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val targetX = savedScrollX
            hScroll.post {
                hScroll.scrollTo(targetX, 0)
                parallaxBackdrop.setScrollProgress(hScroll.scrollX)
                resetVerticalParallax()
            }
        } else {
            topHeaderBar?.translationY = 0f
            bottomFooterBar?.translationY = 0f
            val vScroll = ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                setOnScrollChangeListener { _, _, scrollY, _, _ ->
                    savedScrollY = scrollY
                    updateVerticalParallax(scrollY)
                    notifyModalState()
                }
            }
            activeVScroll = vScroll
            activeHScroll = null

            when (config.outerStyle) {
                OuterScreenStyle.WP7 -> {
                    // 1:1 复刻 Windows Phone 7 / Lumia 800：
                    // 纯黑底 + 左侧 2 列大磁贴（10dp 宽黑缝，仅 2×2 正方与 4×2 宽磁贴）+ 右侧 54dp 纯黑留白槽（仅顶部一枚粗白圆形向右箭头）
                    val flatPins = groupedPins.values.flatten()
                    val wp7Row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, (4 * density).toInt(), 0, (56 * density).toInt())
                    }
                    val leftCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    val grid = MetroGridLayout(context).apply {
                        forcedColumns = 4
                        gapPx = (10 * density).toInt()
                    }
                    val wp7Accent = config.accentColor()
                    flatPins.forEachIndexed { idx, rawPin ->
                        // WP7 仅包含 2×2 正方大磁贴与 4×2 宽磁贴两种标准尺寸
                        val wp7Size = when (rawPin.size) {
                            TileSize.SMALL -> TileSize.MEDIUM
                            TileSize.LARGE -> TileSize.WIDE
                            else -> rawPin.size
                        }
                        val wp7Pin = rawPin.copy(size = wp7Size)
                        val fallback = if (config.uniformSystemTileColor) wp7Accent else nextColor()
                        addEditableTileToGrid(grid, wp7Pin, fallback, idx)
                    }
                    attachGroupDropTarget(grid, PinnedTile.DEFAULT_GROUP)
                    leftCol.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    leftCol.addView(makeWpBottomAppsBar())

                    // 右侧标志性 WP7 纯黑留白槽：顶部仅保留一枚粗白几何圆圈向右箭头，下方完全留空
                    val rightGutter = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        setPadding((4 * density).toInt(), (2 * density).toInt(), 0, 0)
                    }
                    val arrowSize = (36 * density).toInt()
                    val wp7Arrow = Wp7RightArrowView(context).apply {
                        strokeColor = if (isLightAppearance()) Color.parseColor("#111827") else Color.WHITE
                        setOnClickListener { openAppDrawer(focusSearch = false) }
                    }
                    rightGutter.addView(wp7Arrow, LinearLayout.LayoutParams(arrowSize, arrowSize))

                    wp7Row.addView(leftCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    wp7Row.addView(rightGutter, LinearLayout.LayoutParams((54 * density).toInt(), LayoutParams.MATCH_PARENT))
                    vScroll.addView(wp7Row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }

                OuterScreenStyle.WP8 -> {
                    // 1:1 复刻 Windows Phone 8.1（Lumia 930 / 1520）满屏三列 + 黑缝内部透底视差壁纸：
                    // 6 单元高密度网格（7.5dp 纯黑缝隙，壁纸仅在磁贴内部透出并随上下滑动产生视差流动）
                    val flatPins = groupedPins.values.flatten()
                    val topInset = if (isPreviewMode) (6 * density).toInt() else (lastTopInsetPx.takeIf { it > 0 } ?: (32 * density).toInt())
                    val bottomInset = if (isPreviewMode) (8 * density).toInt() else (lastBottomInsetPx.takeIf { it > 0 } ?: (24 * density).toInt())
                    val edgePad = (10 * density).toInt()

                    val useBlackGutter = config.wp8BlackGutterMask
                    val gutterColor = if (isLightAppearance()) Color.WHITE else Color.BLACK
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                    }
                    // 顶部状态栏占位条：WP8 缝隙遮罩模式下涂黑/白防外漏，全屏背景模式下透明
                    val topBlackMask = View(context).apply {
                        setBackgroundColor(if (useBlackGutter) gutterColor else Color.TRANSPARENT)
                    }
                    col.addView(topBlackMask, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, topInset + (12 * density).toInt()))

                    val grid = MetroGridLayout(context).apply {
                        forcedColumns = 6
                        gapPx = (7.5f * density).toInt()
                        wp8GutterMaskColor = gutterColor
                        wp8BlackGutterMask = useBlackGutter
                        setPadding(edgePad, (2 * density).toInt(), edgePad, (4 * density).toInt())
                    }
                    flatPins.forEachIndexed { idx, rawPin ->
                        val wp8Pin = if (rawPin.size == TileSize.LARGE) rawPin.copy(size = TileSize.WIDE) else rawPin
                        addEditableTileToGrid(grid, wp8Pin, nextColor(), idx)
                    }
                    attachGroupDropTarget(grid, PinnedTile.DEFAULT_GROUP)
                    col.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

                    val bottomBarWrap = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundColor(if (useBlackGutter) gutterColor else Color.TRANSPARENT)
                        setPadding(edgePad, 0, edgePad, bottomInset + (52 * density).toInt())
                    }
                    bottomBarWrap.addView(makeWpBottomAppsBar())
                    col.addView(bottomBarWrap, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    vScroll.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }

                OuterScreenStyle.CURRENT -> {
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, 0, 0, (72 * density).toInt())
                    }

                    var isFirstGroup = true
                    groupedPins.forEach { (groupName, pins) ->
                        val grpHeader = makeGroupHeader(groupName, groupName).apply {
                            if (!isFirstGroup) setPadding(0, (16 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                        }
                        groupAnchorViews[groupName] = grpHeader
                        isFirstGroup = false
                        attachGroupDropTarget(grpHeader, groupName)
                        col.addView(grpHeader)

                        val appGrid = MetroGridLayout(context)
                        pins.forEachIndexed { idx, pin ->
                            addEditableTileToGrid(appGrid, pin, nextColor(), idx)
                        }
                        attachGroupDropTarget(appGrid, groupName)
                        col.addView(appGrid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    }

                    vScroll.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
            }

            contentHost.addView(vScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val targetY = savedScrollY
            updateVerticalParallax(targetY)
            if (targetY > 0) {
                vScroll.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (vScroll.viewTreeObserver.isAlive) {
                            vScroll.viewTreeObserver.removeOnPreDrawListener(this)
                        }
                        vScroll.scrollTo(0, targetY)
                        return true
                    }
                })
            }
        }

        updateClockAndStats()
        updateWeatherViews()
        updateMediaViews()
        if (currentPeople.isNotEmpty()) {
            peopleMosaicView?.updatePeople(currentPeople)
        }
        if (currentPhotos.isNotEmpty()) {
            photosTileView?.updatePhotoBytes(currentPhotos)
        }
        if (currentNews.isNotEmpty()) {
            newsTileView?.updateNews(currentNews)
        }
        updateDesktopPreviewTile()
        refreshEditSelectionVisuals()
    }

    private fun makeGroupColumn(
        groupKey: String,
        defaultTitle: String,
        columns: Int,
        cellSizePx: Int,
        maxRows: Int = 6,
        acceptsDrop: Boolean = false,
        populate: (MetroGridLayout) -> Unit
    ): LinearLayout {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        col.addView(makeGroupHeader(groupKey, defaultTitle))
        val grid = MetroGridLayout(context).apply {
            forcedColumns = columns
            fixedCellSizePx = cellSizePx
            maxRowsLimit = maxRows
        }
        populate(grid)
        col.addView(grid, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        if (acceptsDrop) {
            attachGroupDropTarget(col, groupKey)
        }
        return col
    }

    private fun attachGroupDropTarget(targetView: View, targetGroup: String) {
        targetView.setOnDragListener { v, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> event.localState is String
                DragEvent.ACTION_DRAG_ENTERED -> {
                    v.setBackgroundColor(Color.parseColor("#1FFFFFFF"))
                    true
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    v.setBackgroundColor(Color.TRANSPARENT)
                    true
                }
                DragEvent.ACTION_DROP -> {
                    v.setBackgroundColor(Color.TRANSPARENT)
                    val draggedPkg = event.localState as? String ?: return@setOnDragListener false
                    moveTileToGroup(draggedPkg, targetGroup, beforeTargetPkg = null)
                    true
                }
                else -> true
            }
        }
    }

    private fun isPlainAppPackage(pkg: String): Boolean {
        return !pkg.startsWith(PinnedTile.LIVE_PREFIX) &&
            !pkg.startsWith(PinnedTile.SYS_PREFIX) &&
            !pkg.startsWith(PinnedTile.FOLDER_PREFIX) &&
            !pkg.startsWith(PinnedTile.CONTACT_PREFIX)
    }

    private fun attachTileDropTarget(tileView: MetroTileView, targetPkg: String, targetGroup: String) {
        tileView.setOnDragListener { v, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> event.localState is String
                DragEvent.ACTION_DRAG_ENTERED -> {
                    val dragged = event.localState as? String
                    if (dragged != null && dragged != targetPkg) {
                        v.alpha = 0.78f
                        tileView.setDragDropHighlight(true, config.accentColor())
                    }
                    true
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    v.alpha = 1f
                    tileView.setDragDropHighlight(false, config.accentColor())
                    true
                }
                DragEvent.ACTION_DROP -> {
                    v.alpha = 1f
                    tileView.setDragDropHighlight(false, config.accentColor())
                    val draggedPkg = event.localState as? String ?: return@setOnDragListener false
                    if (draggedPkg != targetPkg) {
                        // 1. 普通应用直接拖到已有文件夹磁贴上 -> 一步收纳进文件夹
                        if (isPlainAppPackage(draggedPkg) && targetPkg.startsWith(PinnedTile.FOLDER_PREFIX)) {
                            val fid = targetPkg.removePrefix(PinnedTile.FOLDER_PREFIX)
                            val folder = foldersMap[fid]
                            if (folder != null) {
                                foldersMap[fid] = folder.copy(packages = (folder.packages + draggedPkg).distinct())
                                MetroConfig.saveFolders(context, foldersMap)
                                pinnedTiles.removeAll { it.packageName == draggedPkg }
                                clearEditSelection()
                                persistCustomPins()
                                populateTiles()
                                Toast.makeText(context, "已收纳到「${folder.title}」", Toast.LENGTH_SHORT).show()
                                return@setOnDragListener true
                            }
                        }
                        // 2. 普通应用拖到另一普通应用中心区 -> 快捷选择“合并建文件夹”或“调整排序”
                        val inCenter = v.width > 0 && v.height > 0 &&
                            event.x in (v.width * 0.25f)..(v.width * 0.75f) &&
                            event.y in (v.height * 0.25f)..(v.height * 0.75f)
                        if (inCenter && isPlainAppPackage(draggedPkg) && isPlainAppPackage(targetPkg)) {
                            val dName = appMap[draggedPkg]?.label ?: draggedPkg
                            val tName = appMap[targetPkg]?.label ?: targetPkg
                            runCatching {
                                AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                    .setTitle("$dName  →  $tName")
                                    .setItems(arrayOf("📁 合并新建文件夹", "⇄ 移动到此位置")) { _, which ->
                                        if (which == 0) {
                                            mergeAppsIntoNewFolder(draggedPkg, targetPkg, targetGroup)
                                        } else {
                                            moveTileToGroup(draggedPkg, targetGroup, beforeTargetPkg = targetPkg)
                                        }
                                    }
                                    .show()
                            }
                            return@setOnDragListener true
                        }
                        moveTileToGroup(draggedPkg, targetGroup, beforeTargetPkg = targetPkg)
                    }
                    true
                }
                else -> true
            }
        }
    }

    private fun mergeAppsIntoNewFolder(pkgA: String, pkgB: String, group: String) {
        val fid = "f_${System.currentTimeMillis()}"
        val folderTitle = "应用文件夹"
        foldersMap[fid] = FolderData(fid, folderTitle, listOf(pkgB, pkgA).distinct())
        MetroConfig.saveFolders(context, foldersMap)
        val insertIdx = pinnedTiles.indexOfFirst { it.packageName == pkgB }.coerceAtLeast(0)
        pinnedTiles.removeAll { it.packageName == pkgA || it.packageName == pkgB }
        pinnedTiles.add(insertIdx.coerceIn(0, pinnedTiles.size), PinnedTile("${PinnedTile.FOLDER_PREFIX}$fid", TileSize.MEDIUM, group, null))
        clearEditSelection()
        persistCustomPins()
        populateTiles()
        openFolderOverlay(fid)
    }

    private fun moveTileToGroup(draggedPkg: String, targetGroup: String, beforeTargetPkg: String?) {
        val srcIdx = pinnedTiles.indexOfFirst { it.packageName == draggedPkg }
        if (srcIdx < 0) return
        val moved = pinnedTiles.removeAt(srcIdx).copy(group = targetGroup)
        val insertIdx = if (beforeTargetPkg != null) {
            pinnedTiles.indexOfFirst { it.packageName == beforeTargetPkg }
        } else {
            -1
        }
        if (insertIdx >= 0) {
            pinnedTiles.add(insertIdx, moved)
        } else {
            val lastInGroup = pinnedTiles.indexOfLast { it.group == targetGroup }
            if (lastInGroup >= 0) pinnedTiles.add(lastInGroup + 1, moved) else pinnedTiles.add(moved)
        }
        persistCustomPins()
        populateTiles()
        val label = resolveTileLabel(draggedPkg)
        if (label != null && selectedEditPkg == draggedPkg) {
            showAppBarForSelectedPin(label, moved)
        }
    }

    private fun makeGroupHeader(groupKey: String, defaultTitle: String): TextView {
        val displayTitle = MetroConfig.loadGroupTitle(context, groupKey, defaultTitle)
        return TextView(context).apply {
            text = displayTitle
            setTextColor(if (isLightChromeBackdrop()) Color.parseColor("#334155") else Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding(0, (4 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
            setOnClickListener {
                showGroupHeaderMenu(groupKey, displayTitle)
            }
        }.also { groupHeaderViews.add(it) }
    }

    private fun showGroupHeaderMenu(groupKey: String, currentTitle: String) {
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("分组：$currentTitle")
                .setItems(arrayOf("✎ 重命名分组", "＋ 新建自定义分组", "← 向前移动整组", "→ 向后移动整组", "⊟ 打开全局缩略图")) { _, which ->
                    when (which) {
                        0 -> showRenameGroupDialog(groupKey, currentTitle)
                        1 -> promptStandaloneNewGroup()
                        2 -> shiftGroupOrder(groupKey, -1)
                        3 -> shiftGroupOrder(groupKey, +1)
                        4 -> openSemanticZoom()
                    }
                }
                .show()
        }
    }

    private fun promptStandaloneNewGroup() {
        val input = EditText(context).apply {
            hint = "输入新分组名称..."
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("新建自定义分组")
                .setView(input)
                .setPositiveButton("创建") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        if (!groupOrder.contains(name)) {
                            groupOrder.add(name)
                            MetroConfig.saveGroupOrder(context, groupOrder)
                        }
                        MetroConfig.saveGroupTitle(context, name, name)
                        Toast.makeText(context, "已创建分组「$name」，长按任意磁贴→分组即可移入", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun showRenameGroupDialog(groupKey: String, currentTitle: String) {
        val input = EditText(context).apply {
            setText(currentTitle)
            setSelection(currentTitle.length)
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("修改分组名称")
                .setView(input)
                .setPositiveButton("确定") { _, _ ->
                    val newName = input.text.toString().trim()
                    if (newName.isNotEmpty()) {
                        MetroConfig.saveGroupTitle(context, groupKey, newName)
                        populateTiles()
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun isActiveWp7OuterMode(): Boolean {
        return !shouldUseHorizontalLayout() && config.outerStyle == OuterScreenStyle.WP7
    }

    private fun isActiveWp8OuterMode(): Boolean {
        return !shouldUseHorizontalLayout() && config.outerStyle == OuterScreenStyle.WP8
    }

    private fun isActiveAnyWpOuterMode(): Boolean {
        return isActiveWp7OuterMode() || isActiveWp8OuterMode()
    }

    private fun addTileCornerTitle(parent: FrameLayout, label: String) {
        val wp7 = isActiveWp7OuterMode()
        val tv = TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (wp7) 14f else 11f)
            typeface = if (wp7) Typeface.DEFAULT else Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding((12 * density).toInt(), 0, 0, ((if (wp7) 8 else 6) * density).toInt())
        }
        parent.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
    }

    private fun buildLiveCardTile(spec: LiveCardSpec, pin: PinnedTile): MetroTileView {
        val isSmall = pin.size == TileSize.SMALL
        val tileColor = when {
            pin.customColor != null -> pin.customColor
            config.uniformSystemTileColor -> config.accentColor()
            else -> spec.defaultColor
        }

        val tile = when (spec.id) {
            "${PinnedTile.LIVE_PREFIX}calendar" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val wrap = FrameLayout(context)
                if (pin.size == TileSize.LARGE) {
                    // 4×4 大磁贴专属排版：顶部大号日期与年月星期 + 下方精致当月微型月历矩阵（今日实心高亮）
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (24 * density).toInt())
                    }
                    val topRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    calDayTextView = TextView(context).apply {
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f)
                        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                        includeFontPadding = false
                    }
                    calWeekTextView = TextView(context).apply {
                        setTextColor(Color.parseColor("#DCEEFF"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        setPadding((12 * density).toInt(), 0, 0, 0)
                    }
                    topRow.addView(calDayTextView)
                    topRow.addView(calWeekTextView)
                    col.addView(topRow)

                    val divider = View(context).apply { setBackgroundColor(Color.parseColor("#33FFFFFF")) }
                    col.addView(divider, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
                        topMargin = (6 * density).toInt()
                        bottomMargin = (6 * density).toInt()
                    })

                    col.addView(buildMiniMonthCalendarView(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
                    calEventLineView = TextView(context).apply {
                        setTextColor(Color.parseColor("#FEF08A"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, (6 * density).toInt(), 0, 0)
                        visibility = View.GONE
                    }
                    col.addView(calEventLineView)
                    wrap.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    addTileCornerTitle(wrap, "日历")
                } else if (pin.size == TileSize.WIDE) {
                    // 4×2 宽磁贴专属排版：左侧大号实时时间 + 日期星期农历，右侧/下方直出今日最近日程（纯日历定位，无多余引导）
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding((16 * density).toInt(), (6 * density).toInt(), (16 * density).toInt(), (18 * density).toInt())
                    }
                    calDayTextView = TextView(context).apply {
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 50f)
                        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                        includeFontPadding = false
                        letterSpacing = -0.03f
                    }
                    val rightCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding((14 * density).toInt(), 0, 0, 0)
                    }
                    clockTextView = TextView(context).apply {
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                        includeFontPadding = false
                        letterSpacing = -0.02f
                    }
                    calWeekTextView = TextView(context).apply {
                        setTextColor(Color.parseColor("#DCEEFF"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        includeFontPadding = false
                        setLineSpacing(0f, 0.96f)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, (1 * density).toInt(), 0, 0)
                    }
                    calEventLineView = TextView(context).apply {
                        setTextColor(Color.parseColor("#FEF08A"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        includeFontPadding = false
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, (2 * density).toInt(), 0, 0)
                        visibility = View.GONE
                    }
                    rightCol.addView(clockTextView)
                    rightCol.addView(calWeekTextView)
                    rightCol.addView(calEventLineView)
                    row.addView(calDayTextView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                    row.addView(rightCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    wrap.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    addTileCornerTitle(wrap, "日历")
                } else {
                    val box = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (if (isSmall) 4 else 20) * density.toInt())
                    }
                    calDayTextView = TextView(context).apply {
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 26f else 46f)
                        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                        includeFontPadding = false
                    }
                    calWeekTextView = TextView(context).apply {
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#DCEEFF"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        visibility = if (isSmall) View.GONE else View.VISIBLE
                    }
                    calEventLineView = TextView(context).apply {
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#FEF08A"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding((4 * density).toInt(), (3 * density).toInt(), (4 * density).toInt(), 0)
                        visibility = View.GONE
                    }
                    box.addView(calDayTextView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    box.addView(calWeekTextView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    if (!isSmall) {
                        box.addView(calEventLineView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    }
                    wrap.addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    if (!isSmall) addTileCornerTitle(wrap, "日历")
                }
                setCustomFrontView(wrap)
                if (!isSmall && pin.size != TileSize.LARGE) {
                    setLiveAnimMode(MetroTileView.LiveAnimMode.FLIP_3D)
                    liveTiles.add(this)
                }
                applyStyle(config, tileColor)
            }

            "${PinnedTile.LIVE_PREFIX}battery" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val wrap = FrameLayout(context)
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding((4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (if (isSmall) 4 else 20) * density.toInt())
                }
                batteryTextView = TextView(context).apply {
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 18f else 38f)
                    typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                }
                box.addView(batteryTextView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                wrap.addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                if (!isSmall) addTileCornerTitle(wrap, "电量")
                setCustomFrontView(wrap)
                if (!isSmall) {
                    setLiveAnimMode(MetroTileView.LiveAnimMode.FLIP_3D)
                    liveTiles.add(this)
                }
                applyStyle(config, tileColor)
                batteryTile = this
            }

            "${PinnedTile.LIVE_PREFIX}weather" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val wrap = FrameLayout(context)
                if (pin.size == TileSize.LARGE) {
                    // 4×4 大磁贴专属排版：上半部大号实况温度 + 图标 + 城市高低温，下半部同屏直出 3 日预报
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt(), (24 * density).toInt())
                    }
                    val topRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val iconSize = (54 * density).toInt()
                    weatherIconView = MetroWeatherIconView(context)
                    weatherTempView = TextView(context).apply {
                        text = "--°"
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 54f)
                        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                        setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
                    }
                    val infoCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    weatherCityView = TextView(context).apply {
                        text = config.weatherCity
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    weatherDescView = TextView(context).apply {
                        text = "点击刷新实时天气"
                        setTextColor(Color.parseColor("#DCEEFF"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        maxLines = 2
                        setPadding(0, (3 * density).toInt(), 0, 0)
                    }
                    infoCol.addView(weatherCityView)
                    infoCol.addView(weatherDescView)
                    topRow.addView(weatherIconView, LinearLayout.LayoutParams(iconSize, iconSize))
                    topRow.addView(weatherTempView)
                    topRow.addView(infoCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    col.addView(topRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.15f))

                    val divider = View(context).apply { setBackgroundColor(Color.parseColor("#33FFFFFF")) }
                    col.addView(divider, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
                        topMargin = (6 * density).toInt()
                        bottomMargin = (8 * density).toInt()
                    })

                    val inlineForecast = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    weatherForecastRow = inlineForecast
                    col.addView(inlineForecast, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
                    wrap.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    addTileCornerTitle(wrap, "天气")
                    setCustomFrontView(wrap)
                } else {
                    val frontRow = LinearLayout(context).apply {
                        orientation = if (pin.size == TileSize.MEDIUM || isSmall) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        val p = (if (isSmall) 4 else 12) * density
                        setPadding(p.toInt(), (4 * density).toInt(), p.toInt(), (if (isSmall) 4 else 20) * density.toInt())
                    }
                    val iconSize = (if (isSmall) 22 else if (pin.size == TileSize.MEDIUM) 34 else 42) * density
                    weatherIconView = MetroWeatherIconView(context)
                    weatherTempView = TextView(context).apply {
                        text = "--°"
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 16f else if (pin.size == TileSize.MEDIUM) 30f else 48f)
                        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                        if (pin.size == TileSize.WIDE) {
                            setPadding((10 * density).toInt(), 0, (12 * density).toInt(), 0)
                        }
                    }
                    val rightCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                        visibility = if (isSmall || pin.size == TileSize.MEDIUM) View.GONE else View.VISIBLE
                    }
                    weatherCityView = TextView(context).apply {
                        text = config.weatherCity
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    weatherDescView = TextView(context).apply {
                        text = "点击刷新实时天气"
                        setTextColor(Color.parseColor("#DCEEFF"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, (2 * density).toInt(), 0, 0)
                    }
                    rightCol.addView(weatherCityView)
                    rightCol.addView(weatherDescView)

                    frontRow.addView(weatherIconView, LinearLayout.LayoutParams(iconSize.toInt(), iconSize.toInt()))
                    frontRow.addView(weatherTempView)
                    frontRow.addView(rightCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    wrap.addView(frontRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    if (!isSmall) addTileCornerTitle(wrap, "天气")
                    setCustomFrontView(wrap)

                    if (pin.size == TileSize.WIDE) {
                        val backBox = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER
                            setPadding((10 * density).toInt(), (10 * density).toInt(), (10 * density).toInt(), (10 * density).toInt())
                        }
                        weatherForecastRow = backBox
                        setCustomBackView(backBox)
                        setLiveAnimMode(MetroTileView.LiveAnimMode.PEEK_SLIDE)
                        liveTiles.add(this)
                    }
                }
                applyStyle(config, tileColor)
                weatherTile = this
            }

            "${PinnedTile.LIVE_PREFIX}people" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val cols = when (pin.size) {
                    TileSize.WIDE -> 6
                    TileSize.LARGE -> 4
                    else -> 3
                }
                val rows = when (pin.size) {
                    TileSize.LARGE -> 4
                    else -> 3
                }
                val mosaic = MetroPeopleMosaicView(context, cols = cols, rows = rows)
                peopleMosaicView = mosaic
                setCustomFrontView(mosaic)
                applyStyle(config, tileColor)
            }

            "${PinnedTile.LIVE_PREFIX}music" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val container = FrameLayout(context)
                val artIv = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    visibility = View.GONE
                }
                mediaAlbumArtView = artIv
                container.addView(artIv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

                val scrim = View(context).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(0x22000000, 0x7A000000, 0xE6000000.toInt())
                    )
                    visibility = View.GONE
                }
                mediaScrimView = scrim
                container.addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

                // 官方 Xbox Music 待机态：中央纯白大号双连音符剪影（放歌时自动隐藏）
                val idleIconDp = when (pin.size) {
                    TileSize.SMALL -> 28
                    TileSize.LARGE -> 76
                    else -> 54
                }
                val idleIconPx = (idleIconDp * density).toInt()
                val idleGlyph = MetroSystemGlyphView(context, SystemGlyph.MUSIC)
                mediaIdleGlyphView = idleGlyph
                container.addView(
                    idleGlyph,
                    LayoutParams(idleIconPx, idleIconPx, Gravity.CENTER).apply {
                        if (!isSmall) bottomMargin = (10 * density).toInt()
                    }
                )

                val isLarge = pin.size == TileSize.LARGE
                val bottomRow = LinearLayout(context).apply {
                    orientation = if (isLarge) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM
                    setPadding((if (isSmall) 6 else 12) * density.toInt(), 0, (if (isSmall) 6 else 10) * density.toInt(), (8 * density).toInt())
                }
                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                }
                mediaTitleView = TextView(context).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 11f else if (isLarge) 18f else 14f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    setShadowLayer(4f, 0f, 1.5f, 0xAA000000.toInt())
                    maxLines = if (isLarge) 2 else 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                mediaArtistView = TextView(context).apply {
                    setTextColor(Color.parseColor("#E6F2FF"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLarge) 13f else 11.5f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    setShadowLayer(4f, 0f, 1.5f, 0xAA000000.toInt())
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    visibility = View.GONE
                }
                textCol.addView(mediaTitleView)
                textCol.addView(mediaArtistView)

                val prevBtn = makeBareMediaGlyph("⏮") { handleMediaControlClick(MetroConfig.MEDIA_CMD_PREV) }
                val playBtn = makeBareMediaGlyph("▶") { handleMediaControlClick(MetroConfig.MEDIA_CMD_PLAY_PAUSE) }
                val nextBtn = makeBareMediaGlyph("⏭") { handleMediaControlClick(MetroConfig.MEDIA_CMD_NEXT) }
                mediaPlayBtn = playBtn

                if (isLarge) {
                    bottomRow.addView(textCol, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    val ctrlRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, (10 * density).toInt(), 0, 0)
                    }
                    ctrlRow.addView(prevBtn)
                    ctrlRow.addView(makeGap(12))
                    ctrlRow.addView(playBtn)
                    ctrlRow.addView(makeGap(12))
                    ctrlRow.addView(nextBtn)
                    bottomRow.addView(ctrlRow)
                } else {
                    bottomRow.addView(textCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    if (!isSmall) {
                        if (pin.size == TileSize.WIDE) {
                            bottomRow.addView(prevBtn)
                        }
                        bottomRow.addView(playBtn)
                        bottomRow.addView(nextBtn)
                    }
                }
                container.addView(bottomRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
                setCustomFrontView(container)
                applyStyle(config, tileColor)
            }

            "${PinnedTile.LIVE_PREFIX}news" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val nv = MetroNewsTileView(context, pin.size)
                nv.setActive(isActive)
                newsTileView = nv
                if (currentNews.isNotEmpty()) nv.updateNews(currentNews)
                setCustomFrontView(nv)
                applyStyle(config, tileColor)
            }

            "${PinnedTile.LIVE_PREFIX}desktop" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val wrap = FrameLayout(context)
                val bgPreview = MetroParallaxBackdrop(context).apply {
                    setPreset(config.bgPreset, solidBase = true)
                }
                desktopBackdropPreview = bgPreview
                wrap.addView(bgPreview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

                val wpPreview = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    visibility = View.GONE
                }
                desktopPreviewView = wpPreview
                wrap.addView(wpPreview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

                val scrim = View(context).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.TRANSPARENT, Color.parseColor("#AA000000"))
                    )
                }
                wrap.addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                if (!isSmall) addTileCornerTitle(wrap, spec.title)
                setCustomFrontView(wrap)
                applyStyle(config, tileColor)
            }

            "${PinnedTile.LIVE_PREFIX}live_activity" -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val wrap = FrameLayout(context)
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (if (isSmall) 8 else 24) * density.toInt())
                }
                val catTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#99F6E4"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 11f else 11.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                }
                val titleTv = TextView(context).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 11f else 16f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, (2 * density).toInt(), 0, 0)
                }
                val detailTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#E2F6F4"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, (3 * density).toInt(), 0, 0)
                    visibility = if (isSmall) View.GONE else View.VISIBLE
                }
                liveActivityCatView = catTv
                liveActivityTitleView = titleTv
                liveActivityDetailView = detailTv
                col.addView(catTv)
                col.addView(titleTv)
                col.addView(detailTv)
                wrap.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                if (!isSmall) addTileCornerTitle(wrap, "实时进度")
                setCustomFrontView(wrap)
                applyStyle(config, tileColor)
                refreshLiveActivityTileUi()
            }

            else -> MetroTileView(context, spec.title, isLiveCard = true).apply {
                val pv = MetroPhotosTileView(context)
                photosTileView = pv
                setCustomFrontView(pv)
                applyStyle(config, tileColor)
            }
        }

        if (spec.id == "${PinnedTile.LIVE_PREFIX}calendar") calTile = tile
        return tile
    }

    private fun launchLiveCard(id: String) {
        when (id) {
            "${PinnedTile.LIVE_PREFIX}calendar" -> {
                val ok = launchPackageIfInstalled("com.samsung.android.calendar", tileByPackage[id]) ||
                    launchPackageIfInstalled("com.google.android.calendar", tileByPackage[id])
                if (!ok) {
                    runCatching {
                        val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivityFromTile(intent, tileByPackage[id])
                    }.onFailure { Toast.makeText(context, "未找到日历应用", Toast.LENGTH_SHORT).show() }
                }
            }
            "${PinnedTile.LIVE_PREFIX}weather" -> {
                val opened = launchPackageIfInstalled("com.sec.android.daemonapp") ||
                    launchPackageIfInstalled("com.samsung.android.weather")
                if (!opened) {
                    MetroConfig.requestLiveSync(context)
                    val cityLabel = currentWeather?.city?.takeIf { it.isNotBlank() } ?: config.weatherCity
                    Toast.makeText(context, "正在刷新 $cityLabel 实时天气...", Toast.LENGTH_SHORT).show()
                }
            }
            "${PinnedTile.LIVE_PREFIX}people" -> openPeopleHub()
            "${PinnedTile.LIVE_PREFIX}music" -> {
                val targetPkg = currentMediaState.packageName.ifBlank { MetroConfig.loadLastMusicPackage(context) }
                val opened = (targetPkg.isNotBlank() && launchPackageIfInstalled(targetPkg)) ||
                    listOf(
                        "com.netease.cloudmusic",
                        "com.tencent.qqmusic",
                        "com.sec.android.app.music",
                        "com.kugou.android",
                        "com.spotify.music",
                        "com.google.android.apps.youtube.music"
                    ).any { launchPackageIfInstalled(it) }
                if (!opened) {
                    Toast.makeText(context, "未检测到已安装的音乐应用", Toast.LENGTH_SHORT).show()
                }
            }
            "${PinnedTile.LIVE_PREFIX}photos" -> {
                val opened = launchPackageIfInstalled("com.sec.android.gallery3d") ||
                    launchPackageIfInstalled("com.google.android.apps.photos")
                if (!opened) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                            type = "image/*"
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
            }
            "${PinnedTile.LIVE_PREFIX}news" -> {
                val url = newsTileView?.currentLink().orEmpty().ifBlank { "https://www.ithome.com/" }
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            "${PinnedTile.LIVE_PREFIX}desktop" -> {
                if (onToggleNativeFallback != null) {
                    clearEditSelection()
                    onToggleNativeFallback.invoke()
                } else {
                    openModuleSettings()
                }
            }
            "${PinnedTile.LIVE_PREFIX}live_activity" -> {
                val activePkg = currentLiveActivity?.packageName
                if (!activePkg.isNullOrBlank()) {
                    launchPackageIfInstalled(activePkg)
                } else {
                    Toast.makeText(context, "暂无进行中的外卖/打车/导航/出行进度，有活跃通知时将自动显示", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun makeBareMediaGlyph(glyph: String, onClick: () -> Unit): TextView {
        val size = (30 * density).toInt()
        return TextView(context).apply {
            text = glyph
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#DDFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener { onClick() }
        }
    }

    private fun addEditableTileToGrid(grid: MetroGridLayout, pin: PinnedTile, fallbackColor: Int, indexInGroup: Int) {
        val liveSpec = liveCardSpecs[pin.packageName]
        val isWp7 = isActiveWp7OuterMode()
        val isWp8 = isActiveWp8OuterMode()
        val isAnyWp = isWp7 || isWp8
        if (liveSpec != null) {
            val tile = buildLiveCardTile(liveSpec, pin).apply {
                setForceOpaque(pin.forceOpaque)
                if (isWp7) {
                    setWp7Mode(true)
                    val wp7Col = when {
                        pin.customColor != null -> pin.customColor
                        liveSpec.id == "${PinnedTile.LIVE_PREFIX}photos" || liveSpec.id == "${PinnedTile.LIVE_PREFIX}weather" -> liveSpec.defaultColor
                        else -> config.accentColor()
                    }
                    applyStyle(config, wp7Col)
                } else if (isWp8) {
                    setWp8FlatMode(true)
                    val wp8Col = when {
                        pin.customColor != null -> pin.customColor
                        config.uniformSystemTileColor -> config.accentColor()
                        else -> liveSpec.defaultColor
                    }
                    applyStyle(config, wp8Col)
                }
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == liveSpec.id) clearEditSelection() else selectTileForEdit(liveSpec.id)
                    } else {
                        launchLiveCard(liveSpec.id)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(liveSpec.id)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", liveSpec.id),
                        DragShadowBuilder(this),
                        liveSpec.id,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, liveSpec.id, pin.group)
            tileByPackage[liveSpec.id] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 磁贴文件夹（folder:<id>）
        if (pin.packageName.startsWith(PinnedTile.FOLDER_PREFIX)) {
            val folderId = pin.packageName.removePrefix(PinnedTile.FOLDER_PREFIX)
            val folder = foldersMap[folderId] ?: FolderData(folderId, "文件夹", emptyList())
            val palette = config.palette()
            val slotPkgs = folder.packages.take(9)
            val slotItems = slotPkgs.mapIndexed { idx, pkg ->
                val cached = MetroIconProcessor.getCached(pkg)
                val icon = if (cached != null) {
                    if (config.monochromeIcons) cached.monochrome else cached.frameless
                } else {
                    iconCache.get(pkg)
                }
                val slotColor = if (config.autoIconColor) {
                    MetroColorExtractor.getCached(pkg) ?: palette[idx % palette.size]
                } else {
                    palette[idx % palette.size]
                }
                MetroFolderTileView.FolderSlotItem(pkg, icon, slotColor)
            }
            val totalUnread = folder.packages.sumOf { liveNotices[it]?.count ?: 0 }
            val folderColor = pin.customColor ?: if (config.uniformSystemTileColor) {
                config.accentColor()
            } else {
                Color.parseColor("#1A2639")
            }
            val folderView = MetroFolderTileView(
                context = context,
                folderTitle = folder.title,
                tileSize = pin.size,
                items = slotItems,
                totalUnread = totalUnread,
                totalAppCount = folder.packages.size,
                onSlotClick = { childPkg ->
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        launchPackage(childPkg)
                    }
                },
                onExpandClick = {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        openFolderOverlay(folderId)
                    }
                }
            )
            folderViewById[folderId] = folderView
            // 异步补齐尚未缓存去底/剪影图标与主色的子应用
            slotPkgs.forEachIndexed { idx, pkg ->
                val entry = appMap[pkg] ?: return@forEachIndexed
                if (MetroIconProcessor.getCached(pkg) == null || (config.autoIconColor && MetroColorExtractor.getCached(pkg) == null)) {
                    val fbColor = palette[idx % palette.size]
                    loadIconAndColorAsync(entry, fbColor) { loadedIcon, extractedColor ->
                        folderView.updateSlot(pkg, loadedIcon, if (config.autoIconColor) extractedColor else null)
                    }
                }
            }
            val tile = MetroTileView(context, folder.title, isLiveCard = false).apply {
                setForceOpaque(pin.forceOpaque)
                setCustomFrontView(folderView)
                applyStyle(config, folderColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        openFolderOverlay(folderId)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", pin.packageName),
                        DragShadowBuilder(this),
                        pin.packageName,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 第三方系统小组件磁贴（widget:<appWidgetId>）
        if (pin.packageName.startsWith(PinnedTile.WIDGET_PREFIX)) {
            val wid = pin.packageName.removePrefix(PinnedTile.WIDGET_PREFIX).toIntOrNull() ?: return
            val mgr = widgetHostManager ?: return
            val label = widgetLabelsMap[wid] ?: mgr.resolveWidgetLabel(wid) ?: "小组件"
            val tile = MetroTileView(context, label, isLiveCard = true).apply {
                isClickable = false
                val startDragAction = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", pin.packageName),
                        DragShadowBuilder(this),
                        pin.packageName,
                        0
                    )
                    Unit
                }
                val container = mgr.createWidgetContainerView(
                    widgetId = wid,
                    isEditMode = { selectedEditPkg != null },
                    onEditTap = {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    },
                    onLongPressEdit = {
                        selectTileForEdit(pin.packageName)
                        notifyLongPressEnteredEdit()
                    },
                    onStartDrag = startDragAction
                )
                setCustomFrontView(container)
                if (pin.customColor != null) {
                    applyStyle(config, pin.customColor)
                } else {
                    // 未手动指定底色时保持完全透明无外框，避免“灰框套圆角卡片”的割裂感
                    applyStyle(config, Color.TRANSPARENT)
                    background = null
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = startDragAction
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 自定义相册动态磁贴（album:<id>，支持多张独立选图与特效轮播）
        if (pin.packageName.startsWith(PinnedTile.ALBUM_PREFIX)) {
            val aid = pin.packageName.removePrefix(PinnedTile.ALBUM_PREFIX)
            val album = customAlbumsMap[aid] ?: return
            val tileTitle = pin.customLabel?.takeIf { it.isNotBlank() } ?: album.title
            val hideTitle = pin.customLabel == "" || pin.size == TileSize.SMALL
            val albumView = MetroCustomAlbumTileView(
                context = context,
                title = tileTitle,
                hideTitle = hideTitle,
                effect = AlbumEffect.fromId(album.effectId)
            )
            val dir = MetroConfig.getCustomAlbumDir(context, aid)
            val files = album.imageFiles.map { java.io.File(dir, it) }
            albumView.setPhotos(files, AlbumEffect.fromId(album.effectId))
            albumView.setActive(isActive)
            customAlbumViewsMap[aid] = albumView

            val tile = MetroTileView(context, tileTitle, isLiveCard = true).apply {
                setCustomFrontView(albumView)
                setWp7Mode(isActiveWp7OuterMode())
                setWp8FlatMode(isActiveWp8OuterMode())
                setForceOpaque(true)
                applyStyle(config, pin.customColor ?: Color.parseColor("#7A3B8F"))
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        showCustomAlbumClickMenu(album)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", pin.packageName),
                        DragShadowBuilder(this),
                        pin.packageName,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 倒数日 / 纪念日磁贴（countdown:<id>）
        if (pin.packageName.startsWith(PinnedTile.COUNTDOWN_PREFIX)) {
            val cid = pin.packageName.removePrefix(PinnedTile.COUNTDOWN_PREFIX)
            val data = countdownsMap[cid] ?: return
            val tileTitle = pin.customLabel?.takeIf { it.isNotBlank() } ?: data.title
            val tileColor = pin.customColor ?: data.color
            val isSmall = pin.size == TileSize.SMALL
            val (daysNum, isPast) = computeCountdownDays(data.targetDateYmd)
            val prefixTag = if (isPast) "已经" else "还有"

            val tile = MetroTileView(context, tileTitle, isLiveCard = true).apply {
                val wrap = FrameLayout(context)
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (if (isSmall) 6 else 22) * density.toInt())
                }
                val numRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                }
                numRow.addView(TextView(context).apply {
                    text = daysNum.toString()
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 24f else if (pin.size == TileSize.LARGE) 64f else 44f)
                    typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                    includeFontPadding = false
                })
                numRow.addView(TextView(context).apply {
                    text = " 天"
                    setTextColor(Color.parseColor("#E2FFFFFF"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 10f else 14f)
                    setPadding(0, 0, 0, (4 * density).toInt())
                })
                col.addView(numRow)
                if (!isSmall) {
                    col.addView(TextView(context).apply {
                        text = "$prefixTag · ${data.targetDateYmd}"
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#E6FFFFFF"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, (3 * density).toInt(), 0, 0)
                    })
                }
                wrap.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                if (!isSmall && pin.customLabel != "") addTileCornerTitle(wrap, tileTitle)
                setCustomFrontView(wrap)
                setBackLiveContent(tileTitle, "${if (isPast) "起始日期" else "目标日期"}：${data.targetDateYmd}\n$prefixTag $daysNum 天")
                if (!isSmall) {
                    setLiveAnimMode(MetroTileView.LiveAnimMode.FLIP_3D)
                    liveTiles.add(this)
                }
                setWp7Mode(isActiveWp7OuterMode())
                setWp8FlatMode(isActiveWp8OuterMode())
                setForceOpaque(pin.forceOpaque)
                applyStyle(config, tileColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        showCreateOrEditCountdownDialog(data)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(ClipData.newPlainText("tile", pin.packageName), DragShadowBuilder(this), pin.packageName, 0)
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 桌面极简便签 / 待办清单磁贴（note:<id>）
        if (pin.packageName.startsWith(PinnedTile.NOTE_PREFIX)) {
            val nid = pin.packageName.removePrefix(PinnedTile.NOTE_PREFIX)
            val data = noteTilesMap[nid] ?: return
            val tileTitle = pin.customLabel?.takeIf { it.isNotBlank() } ?: data.title
            val tileColor = pin.customColor ?: data.color
            val isSmall = pin.size == TileSize.SMALL
            val undoneCount = data.items.count { !it.done }

            val tile = MetroTileView(context, tileTitle, isLiveCard = false).apply {
                val wrap = FrameLayout(context)
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.TOP
                    setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (if (isSmall) 6 else 24) * density.toInt())
                }
                if (isSmall) {
                    col.gravity = Gravity.CENTER
                    col.addView(TextView(context).apply {
                        text = if (undoneCount > 0) "$undoneCount" else "✓"
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    })
                } else {
                    val maxLinesShow = when (pin.size) {
                        TileSize.LARGE -> 7
                        TileSize.WIDE -> 4
                        else -> 3
                    }
                    val sorted = data.items.sortedBy { it.done }.take(maxLinesShow)
                    if (sorted.isEmpty()) {
                        col.addView(TextView(context).apply {
                            text = "点击记录待办或便签..."
                            setTextColor(Color.parseColor("#CCFFFFFF"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        })
                    } else {
                        sorted.forEach { item ->
                            col.addView(TextView(context).apply {
                                text = (if (item.done) "☑ " else "☐ ") + item.text
                                setTextColor(if (item.done) Color.parseColor("#88FFFFFF") else Color.WHITE)
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                                if (item.done) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                setPadding(0, (2 * density).toInt(), 0, (2 * density).toInt())
                            })
                        }
                    }
                }
                wrap.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                if (!isSmall && pin.customLabel != "") addTileCornerTitle(wrap, tileTitle)
                if (!isSmall && undoneCount > 0) {
                    wrap.addView(TextView(context).apply {
                        text = undoneCount.toString()
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        setPadding(0, 0, (10 * density).toInt(), (6 * density).toInt())
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
                }
                setCustomFrontView(wrap)
                setWp7Mode(isActiveWp7OuterMode())
                setWp8FlatMode(isActiveWp8OuterMode())
                setForceOpaque(pin.forceOpaque)
                applyStyle(config, tileColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        showNoteTileInteractiveDialog(data)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(ClipData.newPlainText("tile", pin.packageName), DragShadowBuilder(this), pin.packageName, 0)
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 电子宠物动态磁贴（pet:<id>，纯白矢量剪影 + 联动充电/低电量/天气/音乐/点击摸头）
        if (pin.packageName.startsWith(PinnedTile.PET_PREFIX)) {
            val petId = pin.packageName.removePrefix(PinnedTile.PET_PREFIX)
            val data = petTilesMap[petId] ?: return
            val tileTitle = pin.customLabel?.takeIf { it.isNotBlank() } ?: data.name
            val tileColor = pin.customColor ?: data.color
            val petView = MetroPetTileView(context, PetKind.fromId(data.kindId), tileTitle)
            petTileViewsMap[petId] = petView
            syncPetEnvironments()
            petView.setActive(isActive)

            val tile = MetroTileView(context, tileTitle, isLiveCard = true).apply {
                setCustomFrontView(petView)
                setWp7Mode(isActiveWp7OuterMode())
                setWp8FlatMode(isActiveWp8OuterMode())
                setForceOpaque(pin.forceOpaque)
                applyStyle(config, tileColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        petView.triggerPetTap()
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(ClipData.newPlainText("tile", pin.packageName), DragShadowBuilder(this), pin.packageName, 0)
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 一键习惯打卡动态磁贴（habit:<id>，单击 +1 涨水位 + 跨日连击天数）
        if (pin.packageName.startsWith(PinnedTile.HABIT_PREFIX)) {
            val hid = pin.packageName.removePrefix(PinnedTile.HABIT_PREFIX)
            val rawData = habitTilesMap[hid] ?: return
            val data = normalizeHabitForToday(rawData)
            if (data != rawData) {
                habitTilesMap[hid] = data
                MetroConfig.saveHabitTiles(context, habitTilesMap)
            }
            val tileTitle = pin.customLabel?.takeIf { it.isNotBlank() } ?: data.title
            val tileColor = pin.customColor ?: data.color
            val habitView = MetroHabitTileView(context, data.copy(title = tileTitle), isSmall = pin.size == TileSize.SMALL)
            habitTileViewsMap[hid] = habitView

            val tile = MetroTileView(context, tileTitle, isLiveCard = true).apply {
                setCustomFrontView(habitView)
                setBackLiveContent(tileTitle, "连续打卡 ${data.streak} 天\n今日目标：${data.dailyTarget} ${data.unit}")
                setWp7Mode(isActiveWp7OuterMode())
                setWp8FlatMode(isActiveWp8OuterMode())
                setForceOpaque(pin.forceOpaque)
                applyStyle(config, tileColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        incrementHabitTile(hid, this)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(ClipData.newPlainText("tile", pin.packageName), DragShadowBuilder(this), pin.packageName, 0)
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            liveTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 折叠屏一键分屏组合磁贴（pair:<id>，左右拼色双图标）
        if (pin.packageName.startsWith(PinnedTile.PAIR_PREFIX)) {
            val pid = pin.packageName.removePrefix(PinnedTile.PAIR_PREFIX)
            val data = appPairsMap[pid] ?: return
            val tileTitle = pin.customLabel?.takeIf { it.isNotBlank() } ?: data.title
            val isSmall = pin.size == TileSize.SMALL

            val tile = MetroTileView(context, tileTitle, isLiveCard = false).apply {
                val wrap = FrameLayout(context)
                val splitRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                val iconSz = (if (isSmall) 24 else if (pin.size == TileSize.LARGE) 64 else 40) * density

                fun makeHalf(pkg: String, bgColor: Int): FrameLayout {
                    val box = FrameLayout(context).apply { setBackgroundColor(bgColor) }
                    val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    box.addView(iv, LayoutParams(iconSz.toInt(), iconSz.toInt(), Gravity.CENTER).apply {
                        if (!isSmall) bottomMargin = (8 * density).toInt()
                    })
                    ioExecutor.execute {
                        val raw = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
                        val proc = MetroIconProcessor.process(pkg, raw, context.resources)
                        val icon = if (proc != null) (if (config.monochromeIcons) proc.monochrome else proc.frameless) else raw
                        if (icon != null) handler.post { iv.setImageDrawable(icon) }
                    }
                    return box
                }

                splitRow.addView(makeHalf(data.leftPkg, data.leftColor), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
                splitRow.addView(View(context).apply { setBackgroundColor(Color.argb(95, 255, 255, 255)) }, LinearLayout.LayoutParams((1.5f * density).toInt().coerceAtLeast(1), LayoutParams.MATCH_PARENT))
                splitRow.addView(makeHalf(data.rightPkg, data.rightColor), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
                wrap.addView(splitRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

                if (!isSmall && pin.customLabel != "") addTileCornerTitle(wrap, tileTitle)
                setCustomFrontView(wrap)
                setWp7Mode(isActiveWp7OuterMode())
                setWp8FlatMode(isActiveWp8OuterMode())
                setForceOpaque(true)
                applyStyle(config, data.leftColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        launchAppPairSplitScreen(data)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(ClipData.newPlainText("tile", pin.packageName), DragShadowBuilder(this), pin.packageName, 0)
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 自定义多源资讯磁贴（news:<id>）
        if (pin.packageName.startsWith(PinnedTile.NEWS_PREFIX)) {
            val fid = pin.packageName.removePrefix(PinnedTile.NEWS_PREFIX)
            val feed = customNewsFeedsMap[fid] ?: return
            val tileColor = pin.customColor ?: feed.color
            val tile = MetroTileView(context, feed.name, isLiveCard = true).apply {
                val nv = MetroNewsTileView(context, pin.size)
                nv.setActive(isActive)
                customNewsViewsMap[fid] = nv
                val cachedList = customNewsItemsMap[fid]
                if (!cachedList.isNullOrEmpty()) {
                    nv.updateNews(cachedList)
                } else {
                    nv.updateNews(
                        listOf(
                            NewsItem(
                                title = "正在拉取「${feed.name}」头条...",
                                source = feed.name,
                                summary = feed.url,
                                link = feed.url,
                                accentColor = tileColor
                            )
                        )
                    )
                    MetroConfig.requestCustomNewsSync(context, feed, force = false)
                }
                setCustomFrontView(nv)
                applyStyle(config, tileColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        val link = nv.currentLink().ifBlank { feed.url }
                        runCatching {
                            recordLaunchSource(null, this)
                            startActivityFromTile(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), this)
                        }
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", pin.packageName),
                        DragShadowBuilder(this),
                        pin.packageName,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 单联系人直拨磁贴（contact:<id>）
        if (pin.packageName.startsWith(PinnedTile.CONTACT_PREFIX)) {
            val cid = pin.packageName.removePrefix(PinnedTile.CONTACT_PREFIX)
            val contact = contactTilesMap[cid] ?: return
            val tileColor = pin.customColor ?: contact.color
            val tile = MetroTileView(context, contact.name, isLiveCard = false).apply {
                setCustomFrontView(buildContactTileFrontView(contact, pin.size))
                applyStyle(config, tileColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        showContactActionDialog(contact)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", pin.packageName),
                        DragShadowBuilder(this),
                        pin.packageName,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        val sysSpec = systemTileSpecs[pin.packageName]
        if (sysSpec != null) {
            val tile = MetroTileView(context, sysSpec.title, isLiveCard = false).apply {
                setWp7Mode(isWp7)
                setWp8FlatMode(isWp8)
                val wrap = FrameLayout(context)
                val iconDp = when (pin.size) {
                    TileSize.SMALL -> 28
                    TileSize.MEDIUM -> if (isWp7) 78 else if (isWp8) 54 else 50
                    TileSize.WIDE -> if (isWp7) 76 else if (isWp8) 56 else 52
                    TileSize.LARGE -> 72
                }
                val iconPx = (iconDp * density).toInt()
                val gv = MetroSystemGlyphView(context, sysSpec.glyph, wp7Style = isAnyWp)
                val gvLp = LayoutParams(iconPx, iconPx, Gravity.CENTER).apply {
                    if (pin.size != TileSize.SMALL) bottomMargin = ((if (isWp7) 12 else 10) * density).toInt()
                }
                wrap.addView(gv, gvLp)
                val displaySysTitle = pin.customLabel ?: sysSpec.title
                if (pin.size != TileSize.SMALL && displaySysTitle.isNotEmpty()) {
                    addTileCornerTitle(wrap, displaySysTitle)
                }
                if (sysSpec.id == "${PinnedTile.SYS_PREFIX}alarm") {
                    alarmTile = this
                    alarmTileSize = pin.size
                    alarmGlyphView = gv
                    if (pin.size == TileSize.SMALL) {
                        val dot = View(context).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(Color.parseColor("#FEF08A"))
                            }
                            visibility = View.GONE
                        }
                        val dotPx = (5 * density).toInt().coerceAtLeast(5)
                        wrap.addView(dot, LayoutParams(dotPx, dotPx, Gravity.TOP or Gravity.END).apply {
                            topMargin = (6 * density).toInt()
                            marginEnd = (6 * density).toInt()
                        })
                        alarmDotView = dot

                        val miniTime = TextView(context).apply {
                            setTextColor(Color.parseColor("#E6FFFFFF"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            gravity = Gravity.CENTER
                            includeFontPadding = false
                            visibility = View.GONE
                        }
                        wrap.addView(miniTime, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                            bottomMargin = (4 * density).toInt()
                        })
                        alarmStatusView = miniTime
                    } else {
                        val statusTv = TextView(context).apply {
                            setTextColor(Color.parseColor("#FEF08A"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isWp7) 13f else 11.5f)
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            visibility = View.GONE
                        }
                        wrap.addView(statusTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                            marginEnd = (12 * density).toInt()
                            bottomMargin = ((if (isWp7) 8 else 6) * density).toInt()
                        })
                        alarmStatusView = statusTv
                        setLiveAnimMode(MetroTileView.LiveAnimMode.PEEK_SLIDE)
                        liveTiles.add(this)
                    }
                }
                setCustomFrontView(wrap)
                val sysColor = when {
                    pin.customColor != null -> pin.customColor
                    sysSpec.optionalQuickAction -> sysSpec.defaultColor
                    config.uniformSystemTileColor -> config.accentColor()
                    else -> sysSpec.defaultColor
                }
                setForceOpaque(pin.forceOpaque)
                applyStyle(config, sysColor)
                // 系统磁贴（电话/短信/商店/闹钟）自动同步未接来电与未读消息角标及动态摘要
                findNoticeForSystemTile(sysSpec.id)?.let { notice ->
                    applyLiveNotice(notice)
                    if (pin.size != TileSize.SMALL) liveTiles.add(this)
                }
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == sysSpec.id) clearEditSelection() else selectTileForEdit(sysSpec.id)
                    } else {
                        launchSystemTile(sysSpec.id, this)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(sysSpec.id)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", sysSpec.id),
                        DragShadowBuilder(this),
                        sysSpec.id,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, sysSpec.id, pin.group)
            tileByPackage[sysSpec.id] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        // 系统固定快捷方式（微信小程序添加到桌面、浏览器网页添加到主屏幕等）
        if (pin.packageName.startsWith(PinnedTile.SHORTCUT_PREFIX)) {
            val scInfo = pinnedShortcutInfoMap[pin.packageName]
            val defaultLabel = scInfo?.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: scInfo?.longLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: "快捷方式"
            val displayLabel = pin.customLabel ?: defaultLabel
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            val rawDrawable = if (scInfo != null && launcherApps != null) {
                runCatching { launcherApps.getShortcutIconDrawable(scInfo, resources.displayMetrics.densityDpi) }.getOrNull()
            } else null
            val processedDrawable = rawDrawable?.let { d ->
                MetroIconProcessor.process(pin.packageName, d, resources)?.let {
                    if (config.monochromeIcons) it.monochrome else it.frameless
                }
            }
            val scColor = when {
                pin.customColor != null -> pin.customColor
                rawDrawable != null && config.autoIconColor -> MetroColorExtractor.extract(pin.packageName, rawDrawable, fallbackColor)
                else -> fallbackColor
            }
            val tile = MetroTileView(context, displayLabel).apply {
                setWp7Mode(isWp7)
                setWp8FlatMode(isWp8)
                setForceOpaque(pin.forceOpaque)
                setAppContent(
                    icon = processedDrawable ?: rawDrawable,
                    size = pin.size,
                    subtitle = null
                )
                applyStyle(config, scColor)
                setOnClickListener {
                    if (selectedEditPkg != null) {
                        if (selectedEditPkg == pin.packageName) clearEditSelection() else selectTileForEdit(pin.packageName)
                    } else {
                        launchPinnedShortcut(pin.packageName, this)
                    }
                }
                setOnLongClickListener {
                    selectTileForEdit(pin.packageName)
                    notifyLongPressEnteredEdit()
                    true
                }
                onCornerResizeClick = { cycleSelectedTileSize() }
                onCornerUnpinClick = { unpinSelectedTile() }
                onDragStartRequest = {
                    startDragAndDrop(
                        ClipData.newPlainText("tile", pin.packageName),
                        DragShadowBuilder(this),
                        pin.packageName,
                        0
                    )
                }
            }
            attachTileDropTarget(tile, pin.packageName, pin.group)
            tileByPackage[pin.packageName] = tile
            allRenderedTiles.add(tile)
            grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
            return
        }

        val entry = appMap[pin.packageName] ?: return
        val cachedProcessed = MetroIconProcessor.getCached(entry.packageName)
        val cachedIcon = cachedProcessed?.let { if (config.monochromeIcons) it.monochrome else it.frameless }
        val initialColor = when {
            pin.customColor != null -> pin.customColor
            config.autoIconColor -> MetroColorExtractor.getCached(entry.packageName) ?: fallbackColor
            else -> fallbackColor
        }

        val displayAppTitle = pin.customLabel ?: entry.label
        val tile = MetroTileView(context, displayAppTitle).apply {
            setWp7Mode(isWp7)
            setWp8FlatMode(isWp8)
            setForceOpaque(pin.forceOpaque)
            setAppContent(
                icon = cachedIcon,
                size = pin.size,
                subtitle = null
            )
            setLiveAnimMode(
                if (indexInGroup % 2 == 0) MetroTileView.LiveAnimMode.PEEK_SLIDE else MetroTileView.LiveAnimMode.FLIP_3D
            )
            applyStyle(config, initialColor)

            // 仅当收到真实通知时才翻转；OneUI Metro 自身应用磁贴背面显示操作提示
            val appNotice = liveNotices[entry.packageName]
            if (appNotice != null) {
                applyLiveNotice(appNotice)
            } else if (entry.packageName == MetroConfig.MODULE_PACKAGE && pin.size != TileSize.SMALL) {
                setBackLiveContent("使用提示", "长按桌面空白处呼出 Charm Bar\n长按任意磁贴可调尺寸或拖拽")
            }

            if (cachedIcon == null || (pin.customColor == null && config.autoIconColor && MetroColorExtractor.getCached(entry.packageName) == null)) {
                tag = entry.packageName
                loadIconAndColorAsync(entry, fallbackColor) { icon, extractedColor ->
                    if (tag == entry.packageName) {
                        updateAppIcon(icon)
                        if (pin.customColor == null && config.autoIconColor) {
                            applyStyle(config, extractedColor)
                        }
                    }
                }
            }

            setOnClickListener {
                if (selectedEditPkg != null) {
                    if (selectedEditPkg == entry.packageName) {
                        clearEditSelection()
                    } else {
                        selectTileForEdit(entry.packageName)
                    }
                } else {
                    launchPackage(entry.packageName, this)
                }
            }
            setOnLongClickListener {
                selectTileForEdit(entry.packageName)
                notifyLongPressEnteredEdit()
                true
            }
            onCornerResizeClick = { cycleSelectedTileSize() }
            onCornerUnpinClick = { unpinSelectedTile() }
            onDragStartRequest = {
                startDragAndDrop(
                    ClipData.newPlainText("tile", entry.packageName),
                    DragShadowBuilder(this),
                    entry.packageName,
                    0
                )
            }
        }

        attachTileDropTarget(tile, entry.packageName, pin.group)
        tileByPackage[entry.packageName] = tile
        if (pin.size != TileSize.SMALL) {
            liveTiles.add(tile)
        }
        allRenderedTiles.add(tile)
        grid.addView(tile, MetroGridLayout.MetroLayoutParams(pin.size.colSpan, pin.size.rowSpan))
    }

    private fun resolveTileLabel(pkg: String): String? {
        liveCardSpecs[pkg]?.let { return it.title }
        systemTileSpecs[pkg]?.let { return it.title }
        if (pkg.startsWith(PinnedTile.FOLDER_PREFIX)) {
            val fid = pkg.removePrefix(PinnedTile.FOLDER_PREFIX)
            return foldersMap[fid]?.title ?: "文件夹"
        }
        if (pkg.startsWith(PinnedTile.CONTACT_PREFIX)) {
            val cid = pkg.removePrefix(PinnedTile.CONTACT_PREFIX)
            return contactTilesMap[cid]?.name ?: "联系人"
        }
        if (pkg.startsWith(PinnedTile.NEWS_PREFIX)) {
            val fid = pkg.removePrefix(PinnedTile.NEWS_PREFIX)
            return customNewsFeedsMap[fid]?.name ?: "资讯"
        }
        if (pkg.startsWith(PinnedTile.ALBUM_PREFIX)) {
            val aid = pkg.removePrefix(PinnedTile.ALBUM_PREFIX)
            return customAlbumsMap[aid]?.title ?: "精选相册"
        }
        if (pkg.startsWith(PinnedTile.COUNTDOWN_PREFIX)) {
            val cid = pkg.removePrefix(PinnedTile.COUNTDOWN_PREFIX)
            return countdownsMap[cid]?.title ?: "倒数日"
        }
        if (pkg.startsWith(PinnedTile.NOTE_PREFIX)) {
            val nid = pkg.removePrefix(PinnedTile.NOTE_PREFIX)
            return noteTilesMap[nid]?.title ?: "桌面便签"
        }
        if (pkg.startsWith(PinnedTile.PAIR_PREFIX)) {
            val pid = pkg.removePrefix(PinnedTile.PAIR_PREFIX)
            return appPairsMap[pid]?.title ?: "分屏组合"
        }
        if (pkg.startsWith(PinnedTile.PET_PREFIX)) {
            val pid = pkg.removePrefix(PinnedTile.PET_PREFIX)
            return petTilesMap[pid]?.name ?: "电子宠物"
        }
        if (pkg.startsWith(PinnedTile.HABIT_PREFIX)) {
            val hid = pkg.removePrefix(PinnedTile.HABIT_PREFIX)
            return habitTilesMap[hid]?.title ?: "习惯打卡"
        }
        if (pkg.startsWith(PinnedTile.WIDGET_PREFIX)) {
            val wid = pkg.removePrefix(PinnedTile.WIDGET_PREFIX).toIntOrNull()
            return wid?.let { widgetLabelsMap[it] ?: widgetHostManager?.resolveWidgetLabel(it) } ?: "小组件"
        }
        if (pkg.startsWith(PinnedTile.SHORTCUT_PREFIX)) {
            val info = pinnedShortcutInfoMap[pkg]
            return info?.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: info?.longLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: "快捷方式"
        }
        return appMap[pkg]?.label
    }

    private fun selectTileForEdit(pkg: String) {
        val pin = pinnedTiles.firstOrNull { it.packageName == pkg } ?: return
        val label = resolveTileLabel(pkg) ?: return
        selectedEditPkg = pkg
        refreshEditSelectionVisuals()
        showAppBarForSelectedPin(label, pin)
        notifyModalState()
    }

    private fun clearEditSelection(): Boolean {
        if (selectedEditPkg == null) return false
        selectedEditPkg = null
        refreshEditSelectionVisuals()
        appBar.hide()
        notifyModalState()
        return true
    }

    private fun refreshEditSelectionVisuals() {
        val accent = config.accentColor()
        tileByPackage.forEach { (pkg, tile) ->
            val size = pinnedTiles.firstOrNull { it.packageName == pkg }?.size ?: TileSize.MEDIUM
            tile.setSelectedForEdit(pkg == selectedEditPkg, accent, size)
        }
    }

    private fun cycleSelectedTileSize() {
        val wp7 = isActiveWp7OuterMode()
        editSelectedTile { pin ->
            val nextSize = when {
                wp7 -> {
                    // WP7 模式仅呈现 2×2(中) 与 4×2(宽) 两种尺寸，点一次立刻切换不空转
                    if (pin.size == TileSize.WIDE || pin.size == TileSize.LARGE) TileSize.MEDIUM else TileSize.WIDE
                }
                pin.packageName.startsWith(PinnedTile.WIDGET_PREFIX) -> {
                    // 第三方小组件不支持 1×1 小格，直接在中/宽/大间循环
                    when (pin.size) {
                        TileSize.MEDIUM -> TileSize.WIDE
                        TileSize.WIDE -> TileSize.LARGE
                        else -> TileSize.MEDIUM
                    }
                }
                else -> pin.size.next()
            }
            pin.copy(size = nextSize)
        }
    }

    private fun editSelectedTile(transform: (PinnedTile) -> PinnedTile) {
        val pkg = selectedEditPkg ?: return
        val idx = pinnedTiles.indexOfFirst { it.packageName == pkg }
        if (idx < 0) return
        val updated = transform(pinnedTiles[idx])
        pinnedTiles[idx] = updated
        persistCustomPins()
        populateTiles()
        val label = resolveTileLabel(pkg)
        if (label != null) showAppBarForSelectedPin(label, updated)
    }

    private fun showAppBarForSelectedPin(label: String, pin: PinnedTile) {
        val tile = tileByPackage[pin.packageName]
        val shortcuts = loadAppShortcutsForTile(pin.packageName, tile)
        val topInset = if (isPreviewMode) 0 else lastTopInsetPx
        val bottomInset = if (isPreviewMode) 0 else lastBottomInsetPx
        val screenH = (height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels).toFloat()
        // 精确按底部 AppBar 实际占用高度判断碰撞：仅当磁贴底部真的会被底部 Bar 遮挡时才切到顶部
        val estimatedBarH = (if (shortcuts.isNotEmpty()) 168f else 124f) * density + bottomInset + (14f * density)
        val dockTop = if (tile != null && tile.isAttachedToWindow) {
            val loc = IntArray(2)
            tile.getLocationOnScreen(loc)
            val tileBottom = loc[1] + tile.height
            tileBottom > (screenH - estimatedBarH)
        } else {
            false
        }
        appBar.showFor(
            label = label,
            pin = pin,
            canOpenAppInfo = resolveAppInfoPackage(pin.packageName) != null,
            canUninstall = canUninstallPackage(pin.packageName),
            shortcuts = shortcuts,
            dockAtTop = dockTop,
            topInsetPx = topInset,
            bottomInsetPx = bottomInset,
            lightTheme = isLightAppearance()
        )
    }

    private fun resolveShortcutTargetPackage(tilePkg: String): String? {
        resolveAppInfoPackage(tilePkg)?.let { return it }
        return when (tilePkg) {
            "${PinnedTile.SYS_PREFIX}phone" -> listOf("com.samsung.android.dialer", "com.google.android.dialer").firstOrNull { appMap.containsKey(it) }
            "${PinnedTile.SYS_PREFIX}sms" -> listOf("com.samsung.android.messaging", "com.google.android.apps.messaging").firstOrNull { appMap.containsKey(it) }
            "${PinnedTile.SYS_PREFIX}camera" -> listOf("com.sec.android.app.camera", "com.google.android.GoogleCamera").firstOrNull { appMap.containsKey(it) }
            "${PinnedTile.SYS_PREFIX}browser" -> listOf("com.sec.android.app.sbrowser", "com.android.chrome").firstOrNull { appMap.containsKey(it) }
            "${PinnedTile.SYS_PREFIX}settings" -> "com.android.settings"
            "${PinnedTile.SYS_PREFIX}alarm" -> listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock").firstOrNull { appMap.containsKey(it) }
            "${PinnedTile.SYS_PREFIX}store" -> listOf("com.sec.android.app.samsungapps", "com.android.vending").firstOrNull { appMap.containsKey(it) }
            "${PinnedTile.LIVE_PREFIX}calendar" -> listOf("com.samsung.android.calendar", "com.google.android.calendar").firstOrNull { appMap.containsKey(it) }
            else -> null
        }
    }

    private fun loadAppShortcutsForTile(tilePkg: String, sourceTile: View?): List<MetroAppBar.ShortcutAction> {
        if (isPreviewMode) return emptyList()
        val targetPkg = resolveShortcutTargetPackage(tilePkg) ?: return emptyList()
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return emptyList()
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        return runCatching {
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(targetPkg)
                setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                )
            }
            val list = launcherApps.getShortcuts(query, Process.myUserHandle()).orEmpty()
                .filter { it.isEnabled }
                .sortedBy { it.rank }
                .distinctBy { it.shortLabel?.toString().orEmpty().ifBlank { it.id } }
                .take(6)
            val dpi = resources.displayMetrics.densityDpi
            list.map { info ->
                val text = info.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                    ?: info.longLabel?.toString()?.takeIf { it.isNotBlank() }
                    ?: info.id
                val icon = runCatching { launcherApps.getShortcutIconDrawable(info, dpi) }.getOrNull()
                MetroAppBar.ShortcutAction(label = text, icon = icon) {
                    clearEditSelection()
                    runCatching {
                        val bounds = sourceTile?.let { v ->
                            val loc = IntArray(2)
                            v.getLocationOnScreen(loc)
                            Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
                        }
                        val opts = sourceTile?.let { v ->
                            ActivityOptions.makeClipRevealAnimation(v, 0, 0, v.width, v.height).toBundle()
                        }
                        launcherApps.startShortcut(info, bounds, opts)
                    }.onFailure {
                        Toast.makeText(context, "无法启动快捷方式：$text", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun resolveAppInfoPackage(tilePkg: String): String? {
        return when {
            tilePkg.startsWith(PinnedTile.LIVE_PREFIX) -> null
            tilePkg.startsWith(PinnedTile.FOLDER_PREFIX) -> null
            tilePkg.startsWith(PinnedTile.CONTACT_PREFIX) -> null
            tilePkg.startsWith(PinnedTile.NEWS_PREFIX) -> null
            tilePkg.startsWith(PinnedTile.WIDGET_PREFIX) -> null
            tilePkg.startsWith(PinnedTile.SHORTCUT_PREFIX) -> null
            tilePkg.startsWith("${PinnedTile.SYS_PREFIX}wx_") -> "com.tencent.mm"
            tilePkg.startsWith("${PinnedTile.SYS_PREFIX}ali_") -> "com.eg.android.AlipayGphone"
            tilePkg.startsWith(PinnedTile.SYS_PREFIX) -> null
            else -> tilePkg
        }
    }

    private fun canUninstallPackage(tilePkg: String): Boolean {
        val targetPkg = resolveAppInfoPackage(tilePkg) ?: return false
        return runCatching {
            val ai = context.packageManager.getApplicationInfo(targetPkg, 0)
            (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 ||
                (ai.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }.getOrDefault(false)
    }

    private fun uninstallSelectedTileApp() {
        val pkg = selectedEditPkg ?: return
        val targetPkg = resolveAppInfoPackage(pkg) ?: return
        clearEditSelection()
        runCatching {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.fromParts("package", targetPkg, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "无法调用系统卸载", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSelectedTileAppInfo() {
        val pkg = selectedEditPkg ?: return
        val targetPkg = resolveAppInfoPackage(pkg) ?: return
        clearEditSelection()
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", targetPkg, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "无法打开应用信息", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showRenameSelectedTileDialog() {
        val pkg = selectedEditPkg ?: return
        val pin = pinnedTiles.firstOrNull { it.packageName == pkg } ?: return
        val defaultName = resolveTileLabel(pkg) ?: pkg
        val input = EditText(context).apply {
            setText(pin.customLabel ?: defaultName)
            hint = "留空后点“隐藏标题”可只显示图标"
            setSingleLine(true)
            setSelection(text.length)
        }
        val pad = (18 * density).toInt()
        val wrap = FrameLayout(context).apply {
            setPadding(pad, (10 * density).toInt(), pad, (4 * density).toInt())
            addView(input, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("自定义磁贴名称")
                .setView(wrap)
                .setPositiveButton("确定") { _, _ ->
                    val trimmed = input.text.toString().trim()
                    editSelectedTile { it.copy(customLabel = if (trimmed.isEmpty()) "" else trimmed) }
                }
                .setNeutralButton("隐藏标题") { _, _ ->
                    editSelectedTile { it.copy(customLabel = "") }
                }
                .setNegativeButton("恢复默认") { _, _ ->
                    editSelectedTile { it.copy(customLabel = null) }
                }
                .show()
        }
    }

    private fun moveSelectedTile(delta: Int) {
        val pkg = selectedEditPkg ?: return
        val idx = pinnedTiles.indexOfFirst { it.packageName == pkg }
        val target = idx + delta
        if (idx < 0 || target !in pinnedTiles.indices) return
        val item = pinnedTiles.removeAt(idx)
        pinnedTiles.add(target, item)
        persistCustomPins()
        populateTiles()
    }

    private fun unpinSelectedTile() {
        val pkg = selectedEditPkg ?: return
        pinnedTiles.removeAll { it.packageName == pkg }
        if (pkg.startsWith(PinnedTile.NEWS_PREFIX)) {
            val fid = pkg.removePrefix(PinnedTile.NEWS_PREFIX)
            customNewsFeedsMap.remove(fid)
            customNewsItemsMap.remove(fid)
            customNewsViewsMap.remove(fid)?.setActive(false)
            MetroConfig.saveCustomNewsFeeds(context, customNewsFeedsMap)
        } else if (pkg.startsWith(PinnedTile.ALBUM_PREFIX)) {
            val aid = pkg.removePrefix(PinnedTile.ALBUM_PREFIX)
            customAlbumsMap.remove(aid)
            customAlbumViewsMap.remove(aid)?.setActive(false)
            MetroConfig.saveCustomAlbums(context, customAlbumsMap)
            MetroConfig.deleteCustomAlbumFiles(context, aid)
        } else if (pkg.startsWith(PinnedTile.COUNTDOWN_PREFIX)) {
            val cid = pkg.removePrefix(PinnedTile.COUNTDOWN_PREFIX)
            countdownsMap.remove(cid)
            MetroConfig.saveCountdowns(context, countdownsMap)
        } else if (pkg.startsWith(PinnedTile.NOTE_PREFIX)) {
            val nid = pkg.removePrefix(PinnedTile.NOTE_PREFIX)
            noteTilesMap.remove(nid)
            MetroConfig.saveNoteTiles(context, noteTilesMap)
        } else if (pkg.startsWith(PinnedTile.PAIR_PREFIX)) {
            val pid = pkg.removePrefix(PinnedTile.PAIR_PREFIX)
            appPairsMap.remove(pid)
            MetroConfig.saveAppPairs(context, appPairsMap)
        } else if (pkg.startsWith(PinnedTile.PET_PREFIX)) {
            val pid = pkg.removePrefix(PinnedTile.PET_PREFIX)
            petTilesMap.remove(pid)
            petTileViewsMap.remove(pid)?.setActive(false)
            MetroConfig.savePetTiles(context, petTilesMap)
        } else if (pkg.startsWith(PinnedTile.HABIT_PREFIX)) {
            val hid = pkg.removePrefix(PinnedTile.HABIT_PREFIX)
            habitTilesMap.remove(hid)
            habitTileViewsMap.remove(hid)
            MetroConfig.saveHabitTiles(context, habitTilesMap)
        } else if (pkg.startsWith(PinnedTile.WIDGET_PREFIX)) {
            val wid = pkg.removePrefix(PinnedTile.WIDGET_PREFIX).toIntOrNull()
            if (wid != null) {
                widgetHostManager?.deleteWidget(wid)
                widgetLabelsMap.remove(wid)
                MetroConfig.saveWidgetLabels(context, widgetLabelsMap)
            }
        }
        selectedEditPkg = null
        appBar.hide()
        persistCustomPins()
        populateTiles()
        drawerAdapter.notifyDataSetChanged()
        notifyModalState()
    }

    private fun isAppPinnedOnStart(pkg: String): Boolean {
        val builtinId = nativePkgToBuiltinTileId[pkg]
        return pinnedTiles.any { it.packageName == pkg || (builtinId != null && it.packageName == builtinId) }
    }

    private fun showWp7AppContextMenu(entry: AppEntry) {
        val isPinned = isAppPinnedOnStart(entry.packageName)
        wp7ContextMenuOverlay.removeAllViews()

        // 1:1 复刻 Windows Phone 7 原版反色上下文菜单：贯穿全宽、0dp 直角纯白实心条 + 22sp 细体纯黑大字
        val menuStrip = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setBackgroundColor(Color.WHITE)
            setPadding((24 * density).toInt(), (10 * density).toInt(), (24 * density).toInt(), (10 * density).toInt())
        }

        val actions = listOf(
            (if (isPinned) "取消固定" else "固定到开始屏幕") to {
                closeWp7ContextMenu()
                togglePinFromDrawer(entry)
            },
            "应用信息" to {
                closeWp7ContextMenu()
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${entry.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            "卸载" to {
                closeWp7ContextMenu()
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_DELETE, Uri.parse("package:${entry.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        )

        actions.forEach { (label, action) ->
            val itemTv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setPadding(0, (12 * density).toInt(), 0, (12 * density).toInt())
                setOnClickListener { action() }
            }
            menuStrip.addView(itemTv, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        wp7ContextMenuOverlay.addView(
            menuStrip,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
        )
        wp7ContextMenuOverlay.visibility = View.VISIBLE
        wp7ContextMenuOverlay.alpha = 0f
        menuStrip.scaleY = 0.84f
        menuStrip.pivotY = 0f
        wp7ContextMenuOverlay.animate().alpha(1f).setDuration(140L).start()
        menuStrip.animate().scaleY(1f).setDuration(180L).setInterpolator(DecelerateInterpolator(1.6f)).start()
        notifyModalState()
    }

    private fun closeWp7ContextMenu(): Boolean {
        if (wp7ContextMenuOverlay.visibility != View.VISIBLE) return false
        wp7ContextMenuOverlay.visibility = View.GONE
        wp7ContextMenuOverlay.removeAllViews()
        notifyModalState()
        return true
    }

    private fun togglePinFromDrawer(entry: AppEntry) {
        val builtinId = nativePkgToBuiltinTileId[entry.packageName]
        val canonicalId = builtinId ?: entry.packageName
        val existingIdx = pinnedTiles.indexOfFirst {
            it.packageName == entry.packageName || (builtinId != null && it.packageName == builtinId)
        }
        if (existingIdx >= 0) {
            pinnedTiles.removeAll {
                it.packageName == entry.packageName || (builtinId != null && it.packageName == builtinId)
            }
            Toast.makeText(context, "已取消固定「${entry.label}」", Toast.LENGTH_SHORT).show()
        } else {
            val liveSpec = liveCardSpecs[canonicalId]
            val sysSpec = systemTileSpecs[canonicalId]
            val pin = when {
                liveSpec != null -> PinnedTile(liveSpec.id, liveSpec.defaultSize, liveSpec.defaultGroup, null)
                sysSpec != null -> PinnedTile(sysSpec.id, sysSpec.defaultSize, PinnedTile.GROUP_TOOLS, null)
                else -> PinnedTile(entry.packageName, TileSize.MEDIUM)
            }
            pinnedTiles.add(pin)
            Toast.makeText(context, "已固定「${entry.label}」到开始屏幕", Toast.LENGTH_SHORT).show()
        }
        persistCustomPins()
        populateTiles()
        drawerAdapter.notifyDataSetChanged()
    }

    private fun findNoticeForSystemTile(sysId: String): LiveNotice? {
        val matching = liveNotices.values.filter { sysNoticeAliases[it.packageName] == sysId && it.count > 0 }
        if (matching.isEmpty()) return null
        val total = matching.sumOf { it.count }
        val latest = matching.maxByOrNull { it.timestamp } ?: matching.first()
        return latest.copy(count = total)
    }

    fun onLiveNoticeUpdate(notice: LiveNotice, removed: Boolean) {
        if (removed || notice.count <= 0) {
            liveNotices.remove(notice.packageName)
            tileByPackage[notice.packageName]?.applyLiveNotice(null)
        } else {
            liveNotices[notice.packageName] = notice
            val tile = tileByPackage[notice.packageName]
            tile?.applyLiveNotice(notice)
            if (isActive && config.liveFlipEnabled && tile != null && tile.canFlip()) {
                tile.triggerLiveFlip()
            }
        }
        // 同步路由到 Win8 系统核心磁贴（电话未接来电 / 短信未读消息等）
        val mappedSysId = sysNoticeAliases[notice.packageName]
        if (mappedSysId != null) {
            val sysTile = tileByPackage[mappedSysId]
            if (sysTile != null) {
                val aggregated = findNoticeForSystemTile(mappedSysId)
                sysTile.applyLiveNotice(aggregated)
                if (aggregated != null && !liveTiles.contains(sysTile)) {
                    liveTiles.add(sysTile)
                }
                if (aggregated != null && isActive && config.liveFlipEnabled && sysTile.canFlip()) {
                    sysTile.triggerLiveFlip()
                }
            }
        }
        // 同步刷新包含该应用的磁贴文件夹汇总未读角标
        foldersMap.forEach { (fid, folder) ->
            if (folder.packages.contains(notice.packageName)) {
                val total = folder.packages.sumOf { liveNotices[it]?.count ?: 0 }
                folderViewById[fid]?.updateUnreadCount(total)
            }
        }
    }

    fun updateMediaState(state: MediaState) {
        currentMediaState = state
        if (state.packageName.isNotBlank()) {
            MetroConfig.saveLastMusicPackage(context, state.packageName)
        }
        updateMediaViews()
        flexClockOverlay?.updateMedia(state)
        syncPetEnvironments()
    }

    fun updateCalendarEvents(events: List<CalendarEventItem>) {
        currentCalendarEvents = events
        updateClockAndStats()
    }

    fun updateWeather(data: WeatherData) {
        currentWeather = data
        if (!isPreviewMode) {
            ioExecutor.execute { MetroConfig.saveCachedWeather(context, data) }
        }
        updateWeatherViews()
        flexClockOverlay?.updateWeather(data)
        syncPetEnvironments()
    }

    fun updatePeople(items: List<PeopleAvatarItem>) {
        currentPeople = items
        if (!isPreviewMode && items.isNotEmpty()) {
            ioExecutor.execute { MetroConfig.saveCachedPeople(context, items) }
        }
        peopleMosaicView?.updatePeople(items)
    }

    fun updatePhotos(photos: List<ByteArray>) {
        currentPhotos = photos
        photosTileView?.updatePhotoBytes(photos)
        flexClockOverlay?.updateSystemPhotos(photos)
    }

    fun updateNews(items: List<NewsItem>, feedId: String? = null) {
        if (!feedId.isNullOrBlank()) {
            customNewsItemsMap[feedId] = items
            if (!isPreviewMode && items.isNotEmpty()) {
                ioExecutor.execute { MetroConfig.saveCachedNews(context, items, feedId) }
            }
            customNewsViewsMap[feedId]?.updateNews(items)
            return
        }
        currentNews = items
        if (!isPreviewMode && items.isNotEmpty()) {
            ioExecutor.execute { MetroConfig.saveCachedNews(context, items, null) }
        }
        newsTileView?.updateNews(items)
    }

    private fun updateVerticalParallax(scrollY: Int) {
        if (isActiveWp7OuterMode()) {
            resetVerticalParallax()
            return
        }
        parallaxBackdrop.setVerticalScrollProgress(scrollY)
        if (customWallpaperView.visibility == View.VISIBLE) {
            val h = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            val maxShift = (h * 0.085f).coerceAtLeast(54f * density)
            val shiftY = -(scrollY * 0.22f).coerceIn(0f, maxShift)
            customWallpaperView.scaleX = 1.18f
            customWallpaperView.scaleY = 1.18f
            customWallpaperView.translationY = shiftY
        }
    }

    private fun resetVerticalParallax() {
        parallaxBackdrop.setVerticalScrollProgress(0)
        customWallpaperView.scaleX = 1f
        customWallpaperView.scaleY = 1f
        customWallpaperView.translationY = 0f
    }

    private fun applyOuterStyleChrome(useHorizontal: Boolean) {
        applyRootColPaddingForMode(useHorizontal)
        val isWpOuter = !useHorizontal && config.outerStyle != OuterScreenStyle.CURRENT
        topHeaderBar?.visibility = if (isWpOuter) View.GONE else View.VISIBLE
        bottomFooterBar?.visibility = if (isWpOuter) View.GONE else View.VISIBLE
        if (!useHorizontal && config.outerStyle == OuterScreenStyle.WP7) {
            // WP7 经典纯黑 / 浅色纯白底色，隐藏抽象光束背景
            parallaxBackdrop.visibility = View.GONE
            customWallpaperView.visibility = View.GONE
            wallpaperScrimView.visibility = View.GONE
            setBackgroundColor(if (isLightAppearance()) Color.WHITE else Color.BLACK)
        } else {
            parallaxBackdrop.visibility = View.VISIBLE
            val isWp8 = !useHorizontal && config.outerStyle == OuterScreenStyle.WP8
            wallpaperScrimView.setBackgroundColor(
                if (isWp8) Color.argb(56, 0, 0, 0) else Color.argb(115, 0, 12, 24)
            )
            if (currentWallpaperBytes != null && currentWallpaperBytes!!.isNotEmpty() && cachedWallpaperBitmap != null) {
                customWallpaperView.visibility = View.VISIBLE
                wallpaperScrimView.visibility = View.VISIBLE
            }
            applyBackdrop()
        }
    }

    private fun makeWpBottomAppsBar(): LinearLayout {
        val useDarkFg = isLightAppearance() && (isActiveWp7OuterMode() || (isActiveWp8OuterMode() && config.wp8BlackGutterMask))
        val fgColor = if (useDarkFg) Color.parseColor("#111827") else Color.parseColor("#CCFFFFFF")
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((2 * density).toInt(), (20 * density).toInt(), (2 * density).toInt(), (8 * density).toInt())
        }
        val gSearch = makeBareTopGlyph("⌕") { openAppDrawer(focusSearch = true) }.apply { setTextColor(fgColor) }
        val gAdd = makeBareTopGlyph("+") { showAddSpecialTileMenu() }.apply { setTextColor(fgColor) }
        val gCharm = makeBareTopGlyph("≡") { openCharmBar() }.apply { setTextColor(fgColor) }
        val gSet = makeBareTopGlyph("⚙") { openModuleSettings() }.apply { setTextColor(fgColor) }
        bar.addView(gSearch)
        bar.addView(makeGap(4))
        bar.addView(gAdd)
        bar.addView(makeGap(4))
        bar.addView(gCharm)
        bar.addView(makeGap(4))
        bar.addView(gSet)
        val wpUpd = TextView(context).apply {
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding((8 * density).toInt(), (3 * density).toInt(), (8 * density).toInt(), (3 * density).toInt())
            visibility = View.GONE
            setOnClickListener { showDesktopUpdateDialog() }
        }
        wpBottomUpdateBadge = wpUpd
        applyUpdateBadgeStyle(wpUpd, useDarkFg)
        availableUpdateRelease?.let { info ->
            wpUpd.text = "↑ ${info.tagName}"
            wpUpd.visibility = View.VISIBLE
        }
        bar.addView(wpUpd, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = (6 * density).toInt()
        })
        bar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        val allAppsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { openAppDrawer(focusSearch = false) }
        }
        val label = TextView(context).apply {
            text = "所有应用"
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding(0, 0, (8 * density).toInt(), 0)
        }
        allAppsRow.addView(label)
        val arrowSize = (30 * density).toInt()
        val arrowView = Wp7RightArrowView(context).apply {
            strokeColor = if (useDarkFg) Color.parseColor("#111827") else Color.WHITE
        }
        allAppsRow.addView(arrowView, LinearLayout.LayoutParams(arrowSize, arrowSize))
        bar.addView(allAppsRow)
        return bar
    }

    /** 1:1 复刻 Windows Phone 7 官方粗线条圆圈向右箭头（支持深/浅双色） */
    private class Wp7RightArrowView(context: Context) : View(context) {
        var strokeColor: Int = Color.WHITE
            set(value) {
                field = value
                ringPaint.color = value
                arrowPaint.color = value
                invalidate()
            }
        private val ringPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = android.graphics.Paint.Style.STROKE
        }
        private val arrowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.SQUARE
            strokeJoin = android.graphics.Paint.Join.MITER
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val s = minOf(width, height).toFloat()
            if (s <= 0f) return
            val cx = width / 2f
            val cy = height / 2f
            val strokeW = (s * 0.085f).coerceAtLeast(2.4f * resources.displayMetrics.density)
            ringPaint.strokeWidth = strokeW
            arrowPaint.strokeWidth = strokeW

            // 外圈纯白粗圆环
            canvas.drawCircle(cx, cy, s * 0.44f, ringPaint)

            // 内部粗壮几何向右箭头 →
            val leftX = cx - s * 0.19f
            val tipX = cx + s * 0.19f
            val headDx = s * 0.14f
            val headDy = s * 0.15f
            canvas.drawLine(leftX, cy, tipX - strokeW * 0.35f, cy, arrowPaint)
            canvas.drawLine(tipX - headDx, cy - headDy, tipX, cy, arrowPaint)
            canvas.drawLine(tipX - headDx, cy + headDy, tipX, cy, arrowPaint)
        }
    }

    /** 与 Wp7RightArrowView 完全同线宽的纯手绘矢量粗白圆圈放大镜（100% 像素级粗细一致） */
    private class Wp7SearchCircleView(context: Context) : View(context) {
        var strokeColor: Int = Color.WHITE
            set(value) {
                field = value
                paint.color = value
                invalidate()
            }
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val s = minOf(width, height).toFloat()
            if (s <= 0f) return
            val cx = width / 2f
            val cy = height / 2f
            val strokeW = (s * 0.085f).coerceAtLeast(2.4f * resources.displayMetrics.density)
            paint.strokeWidth = strokeW

            // 外圈纯白粗圆环（与返回箭头完全一致）
            canvas.drawCircle(cx, cy, s * 0.44f, paint)

            // 内部放大镜镜圈 + 45° 手柄（完全同线宽）
            val lensCx = cx - s * 0.045f
            val lensCy = cy - s * 0.045f
            val lensR = s * 0.145f
            canvas.drawCircle(lensCx, lensCy, lensR, paint)

            val diag = lensR * 0.72f
            val handleLen = s * 0.135f
            canvas.drawLine(
                lensCx + diag,
                lensCy + diag,
                lensCx + diag + handleLen,
                lensCy + diag + handleLen,
                paint
            )
        }
    }

    private fun handleMediaControlClick(cmd: String) {
        if (currentMediaState.title.isBlank()) {
            // 后台音乐进程已关闭：先发送系统媒体按键，同时拉起上次播放的音乐应用
            MetroConfig.sendMediaControl(context, cmd)
            launchLiveCard("${PinnedTile.LIVE_PREFIX}music")
        } else {
            MetroConfig.sendMediaControl(context, cmd)
        }
    }

    private fun refreshUserBadge() {
        val display = config.userName.trim().ifEmpty { Build.BRAND.replaceFirstChar { it.uppercase() } }
        userNameView?.text = display
        userAvatarLetterView?.text = display.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
        userAvatarLetterView?.setBackgroundColor(config.accentColor())
    }

    fun updateUserAvatar(bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) {
            cachedUserAvatarBitmap?.takeIf { !it.isRecycled }?.recycle()
            cachedUserAvatarBitmap = null
            userAvatarImageView?.setImageDrawable(null)
            userAvatarImageView?.visibility = View.GONE
            userAvatarLetterView?.visibility = View.VISIBLE
            return
        }
        val bmp = MetroBitmapPool.decodeSampled(bytes, 128, 128, opaque = true)
        if (bmp != null) {
            cachedUserAvatarBitmap?.takeIf { !it.isRecycled && it !== bmp }?.recycle()
            cachedUserAvatarBitmap = bmp
            userAvatarImageView?.setImageBitmap(bmp)
            userAvatarImageView?.visibility = View.VISIBLE
            userAvatarLetterView?.visibility = View.GONE
        }
    }

    fun updateCustomWallpaper(bytes: ByteArray?) {
        currentWallpaperBytes = bytes
        if (bytes == null || bytes.isEmpty()) {
            cachedWallpaperBitmap?.takeIf { !it.isRecycled }?.recycle()
            cachedWallpaperBitmap = null
            customWallpaperIsLight = false
            customWallpaperView.setImageDrawable(null)
            customWallpaperView.visibility = View.GONE
            wallpaperScrimView.visibility = View.GONE
            applyBackdrop()
            updateDesktopPreviewTile()
            return
        }
        val maxSide = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels).coerceIn(720, 1280)
        val bmp = MetroBitmapPool.decodeSampled(bytes, maxSide, maxSide, opaque = true)
        if (bmp != null) {
            cachedWallpaperBitmap?.takeIf { !it.isRecycled && it !== bmp }?.recycle()
            cachedWallpaperBitmap = bmp
            customWallpaperIsLight = detectBitmapIsLight(bmp)
            customWallpaperView.setImageBitmap(bmp)
            customWallpaperView.visibility = View.VISIBLE
            wallpaperScrimView.visibility = View.VISIBLE
            applyBackdrop()
            updateDesktopPreviewTile()
        }
    }

    private fun updateDesktopPreviewTile() {
        val wpView = desktopPreviewView
        val bgView = desktopBackdropPreview
        bgView?.setPreset(resolveEffectiveBgPreset(), solidBase = true)
        if (wpView != null) {
            // 1. 优先显示真实 One UI 系统桌面壁纸（支持折叠屏内外屏与动态壁纸缩略图）
            val sysBmp = cachedSystemDesktopWallpaper?.takeIf { !it.isRecycled }
            val desiredKey = currentDesktopWallpaperScreenKey()
            if (sysBmp != null && cachedSystemDesktopWallpaperKey == desiredKey) {
                wpView.setImageBitmap(sysBmp)
                wpView.visibility = View.VISIBLE
                return
            }
            if (!isPreviewMode) {
                requestSystemDesktopWallpaperAsync(force = false)
            }
            if (sysBmp != null) {
                wpView.setImageBitmap(sysBmp)
                wpView.visibility = View.VISIBLE
                return
            }
            // 2. 未获取到系统壁纸时，回退显示 Metro 自定义背景图或预置壁纸
            val bmp = cachedWallpaperBitmap?.takeIf { !it.isRecycled }
            if (bmp != null) {
                wpView.setImageBitmap(bmp)
                wpView.visibility = View.VISIBLE
                return
            }
            wpView.setImageDrawable(null)
            wpView.visibility = View.GONE
        }
    }

    private fun currentDesktopWallpaperScreenKey(): String {
        val dm = resources.displayMetrics
        val minPx = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
        val maxPx = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
        val aspect = maxPx.toFloat() / minPx.toFloat()
        val isSub = resources.configuration.smallestScreenWidthDp < 540 && aspect >= 2.0f
        return if (isSub) "sub" else "phone"
    }

    private fun requestSystemDesktopWallpaperAsync(force: Boolean) {
        val desiredKey = currentDesktopWallpaperScreenKey()
        if (!force && cachedSystemDesktopWallpaperKey == desiredKey &&
            cachedSystemDesktopWallpaper?.isRecycled == false
        ) return
        if (systemWallpaperLoading) return
        systemWallpaperLoading = true
        val appCtx = context.applicationContext ?: context
        Thread {
            val loaded = runCatching { loadSystemDesktopWallpaperThumb(appCtx, desiredKey == "sub") }.getOrNull()
            handler.post {
                systemWallpaperLoading = false
                if (loaded != null && !loaded.isRecycled) {
                    val old = cachedSystemDesktopWallpaper
                    cachedSystemDesktopWallpaper = loaded
                    cachedSystemDesktopWallpaperKey = desiredKey
                    if (old != null && old !== loaded && !old.isRecycled) {
                        old.recycle()
                    }
                    desktopPreviewView?.let { v ->
                        v.setImageBitmap(loaded)
                        v.visibility = View.VISIBLE
                    }
                } else {
                    // 避免失败时无限重复触发，记录当前屏 key；壁纸变化广播后会重置
                    cachedSystemDesktopWallpaperKey = desiredKey
                }
            }
        }.start()
    }

    private fun loadSystemDesktopWallpaperThumb(ctx: Context, isSubScreen: Boolean): Bitmap? {
        val wm = WallpaperManager.getInstance(ctx)
        val flagSystem = WallpaperManager.FLAG_SYSTEM
        // 三星 One UI 折叠屏 flag：FLAG_DISPLAY_PHONE = 4，FLAG_DISPLAY_SUB = 16
        val preferredWhich = if (isSubScreen) (flagSystem or 16) else (flagSystem or 4)
        val candidateWhichs = intArrayOf(preferredWhich, flagSystem)

        // 1. 优先尝试三星 WallpaperManager.semGetDrawable(which)（兼容静态与三星分层/动态壁纸）
        for (which in candidateWhichs) {
            val drawable = runCatching {
                val m = wm.javaClass.getMethod("semGetDrawable", Int::class.javaPrimitiveType)
                m.invoke(wm, which) as? Drawable
            }.getOrNull()
            val bmp = drawableToThumbBitmap(drawable, 512)
            if (bmp != null) return bmp
        }

        // 2. 尝试 getWallpaperFile(which) 采样解码（极低内存占用）
        for (which in candidateWhichs) {
            val bmp = runCatching {
                wm.getWallpaperFile(which)?.use { pfd ->
                    val fd = pfd.fileDescriptor
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(fd, null, bounds)
                    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                        var sample = 1
                        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > 640) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                        BitmapFactory.decodeFileDescriptor(fd, null, opts)
                    } else null
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }

        // 3. 尝试标准 WallpaperManager.peekFastDrawable / peekDrawable / drawable
        val stdDrawable = runCatching { wm.peekFastDrawable() }.getOrNull()
            ?: runCatching { wm.peekDrawable() }.getOrNull()
            ?: runCatching { wm.drawable }.getOrNull()
        drawableToThumbBitmap(stdDrawable, 512)?.let { return it }

        // 4. 动态壁纸兜底缩略图
        val liveThumb = runCatching { wm.wallpaperInfo?.loadThumbnail(ctx.packageManager) }.getOrNull()
        return drawableToThumbBitmap(liveThumb, 512)
    }

    private fun drawableToThumbBitmap(drawable: Drawable?, maxSide: Int): Bitmap? {
        if (drawable == null) return null
        if (drawable is BitmapDrawable) {
            val src = drawable.bitmap ?: return null
            if (src.isRecycled || src.width <= 0 || src.height <= 0) return null
            val scale = (maxSide.toFloat() / maxOf(src.width, src.height).toFloat()).coerceAtMost(1f)
            val tw = (src.width * scale).toInt().coerceAtLeast(1)
            val th = (src.height * scale).toInt().coerceAtLeast(1)
            return runCatching { Bitmap.createScaledBitmap(src, tw, th, true) }.getOrNull()
        }
        val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxSide
        val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxSide
        val scale = (maxSide.toFloat() / maxOf(iw, ih).toFloat()).coerceAtMost(1f)
        val tw = (iw * scale).toInt().coerceAtLeast(1)
        val th = (ih * scale).toInt().coerceAtLeast(1)
        return runCatching {
            val out = Bitmap.createBitmap(tw, th, Bitmap.Config.RGB_565)
            val canvas = Canvas(out)
            drawable.setBounds(0, 0, tw, th)
            drawable.draw(canvas)
            out
        }.getOrNull()
    }

    private fun buildMiniMonthCalendarView(): LinearLayout {
        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.DAY_OF_MONTH)
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val firstDayCal = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        val startOffset = firstDayCal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val weekLabels = arrayOf("日", "一", "二", "三", "四", "五", "六")
        val headerRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        weekLabels.forEach { w ->
            val tv = TextView(context).apply {
                text = w
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#B3FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
            }
            headerRow.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(headerRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        var dayNum = 1
        for (week in 0 until 6) {
            if (dayNum > maxDay) break
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (dow in 0 until 7) {
                val cellIndex = week * 7 + dow
                val tv = TextView(context).apply {
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    if (cellIndex >= startOffset && dayNum <= maxDay) {
                        text = dayNum.toString()
                        if (dayNum == today) {
                            setTextColor(Color.parseColor("#0B192C"))
                            typeface = Typeface.DEFAULT_BOLD
                            setBackgroundColor(Color.WHITE)
                        } else {
                            setTextColor(Color.WHITE)
                            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        }
                        dayNum++
                    } else {
                        text = ""
                    }
                }
                row.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            root.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return root
    }

    private fun buildContactTileFrontView(contact: ContactTileData, size: TileSize): FrameLayout {
        val wrap = FrameLayout(context)
        val bmp = contact.avatarBase64?.let { b64 ->
            runCatching {
                val raw = Base64.decode(b64, Base64.DEFAULT)
                MetroBitmapPool.decodeSampled(raw, 180, 180, opaque = true)
            }.getOrNull()
        }
        if (bmp != null) {
            val iv = ImageView(context).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            wrap.addView(iv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val scrim = View(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor("#BB000000"))
                )
            }
            wrap.addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            val initial = TextView(context).apply {
                text = contact.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "☺"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(
                    TypedValue.COMPLEX_UNIT_SP,
                    when (size) {
                        TileSize.SMALL -> 22f
                        TileSize.LARGE -> 56f
                        else -> 36f
                    }
                )
                typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            }
            wrap.addView(initial, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        if (size != TileSize.SMALL) {
            addTileCornerTitle(wrap, contact.name)
            val phoneGlyph = TextView(context).apply {
                text = "☎"
                setTextColor(Color.parseColor("#CCFFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, 0, (10 * density).toInt(), (7 * density).toInt())
            }
            wrap.addView(phoneGlyph, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        }
        return wrap
    }

    private fun showContactActionDialog(contact: ContactTileData) {
        val phone = contact.phone.trim()
        val options = if (phone.isNotBlank()) {
            arrayOf("拨打电话 ($phone)", "发送短信")
        } else {
            arrayOf("打开通讯录查看")
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(contact.name)
                .setItems(options) { _, which ->
                    when {
                        phone.isNotBlank() && which == 0 -> {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        phone.isNotBlank() && which == 1 -> {
                            context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        else -> {
                            context.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
                .show()
        }
    }

    private fun showAddSpecialTileMenu() {
        clearEditSelection()
        val items = mutableListOf(
            "🌟  内置动态磁贴（实时进度·日历·天气·人脉·音乐等）",
            "🖼  新建「自定义相册」磁贴（多选照片 + 6大动效）",
            "⏳  新建「倒数日 / 纪念日」磁贴（可多次添加）",
            "📝  新建「桌面便签 / 待办」磁贴（可多次添加）",
            "💧  新建「习惯打卡」互动磁贴（喝水/运动/吃药/连击）",
            "🐾  新建「电子宠物」动态磁贴（小猫/柴犬/幽灵/太空人）",
            "◫  新建「分屏双开组合」磁贴（折叠屏一键分屏）",
            "📁  新建「磁贴文件夹」 (Live Folder)",
            "⚡  快捷功能磁贴（微信/支付宝 扫一扫·付款码·乘车码）",
            "👤  固定「常用联系人」直拨磁贴",
            "📰  管理「资讯」动态磁贴（预设 / 自定义 RSS）"
        )
        val actions = mutableListOf<() -> Unit>(
            { promptBuiltinLiveTiles() },
            { showCreateOrEditCustomAlbumDialog(existing = null) },
            { showCreateOrEditCountdownDialog(existing = null) },
            { showCreateNoteTileDialog() },
            { showCreateHabitTileDialog() },
            { showCreatePetTileDialog() },
            { showCreateAppPairDialog() },
            { promptCreateFolder(initialPkg = null) },
            { promptQuickActionTiles() },
            { promptPinContactTile() },
            { promptAddCustomNewsTile() }
        )
        if (!isPreviewMode && widgetHostManager != null) {
            items.add("🧩  添加「第三方小组件」 (AppWidget)")
            actions.add { promptPickAppWidget() }
        }
        if (!isPreviewMode) {
            items.add("📌  管理「桌面快捷方式」（微信小程序 / 网页）")
            actions.add { promptManagePinnedShortcuts() }
        }
        items.add("🔒  私密隐身应用空间（隐藏 App / 打开私密空间）")
        actions.add { showHiddenAppsVaultDialog() }
        if (!isPreviewMode && flexClockOverlay?.hasHardwareHinge() == true) {
            items.add("🕰  预览「90° 悬停防烧屏摆件」模式")
            actions.add { flexClockOverlay?.showFlexMode() }
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("添加特色磁贴")
                .setItems(items.toTypedArray()) { _, which ->
                    actions.getOrNull(which)?.invoke()
                }
                .show()
        }
    }

    private fun showCreatePetTileDialog() {
        val kinds = PetKind.entries
        val labels = kinds.map { it.label }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择 Metro 极简电子宠物")
                .setItems(labels) { _, idx ->
                    val kind = kinds[idx]
                    val id = System.currentTimeMillis().toString()
                    val color = when (kind) {
                        PetKind.CAT -> Color.parseColor("#0072C6")
                        PetKind.DOG -> Color.parseColor("#D97706")
                        PetKind.GHOST -> Color.parseColor("#7C3AED")
                        PetKind.ASTRO -> Color.parseColor("#0F766E")
                    }
                    petTilesMap[id] = PetTileData(id, kind.label, kind.id, color)
                    MetroConfig.savePetTiles(context, petTilesMap)
                    pinnedTiles.add(PinnedTile("${PinnedTile.PET_PREFIX}$id", TileSize.MEDIUM, resolveAppendGroup(), color))
                    persistCustomPins()
                    populateTiles()
                    scrollToEndAfterAdd()
                    Toast.makeText(context, "已领养「${kind.label}」，点它摸头会冒爱心哦", Toast.LENGTH_SHORT).show()
                }
                .show()
        }
    }

    private fun showCreateHabitTileDialog() {
        val presets = arrayOf(
            "💧 每日喝水（目标 8 杯）",
            "🏃 每日运动（目标 1 次）",
            "💊 按时服药/维生素（目标 1 次）",
            "📖 每日阅读/背单词（目标 1 次）",
            "✏️ 自定义习惯..."
        )
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("新建习惯打卡磁贴")
                .setItems(presets) { _, which ->
                    when (which) {
                        0 -> createAndPinHabit("喝水", "杯", 8, Color.parseColor("#0284C7"))
                        1 -> createAndPinHabit("运动打卡", "次", 1, Color.parseColor("#16A34A"))
                        2 -> createAndPinHabit("按时服药", "次", 1, Color.parseColor("#DC2626"))
                        3 -> createAndPinHabit("每日学习", "次", 1, Color.parseColor("#7C3AED"))
                        else -> showCustomHabitInputDialog()
                    }
                }
                .show()
        }
    }

    private fun showCustomHabitInputDialog() {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (18 * density).toInt()
            setPadding(pad, (10 * density).toInt(), pad, 0)
        }
        val titleEt = EditText(context).apply {
            hint = "习惯名称（如：冥想、早睡）"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val targetEt = EditText(context).apply {
            hint = "每日目标次数（如：1 或 8）"
            setText("1")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        box.addView(titleEt)
        box.addView(targetEt)
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("自定义习惯打卡")
                .setView(box)
                .setPositiveButton("创建") { _, _ ->
                    val title = titleEt.text.toString().trim().ifBlank { "每日打卡" }
                    val target = targetEt.text.toString().trim().toIntOrNull()?.coerceIn(1, 99) ?: 1
                    createAndPinHabit(title, "次", target, Color.parseColor("#008A17"))
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun createAndPinHabit(title: String, unit: String, target: Int, color: Int) {
        val id = System.currentTimeMillis().toString()
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        habitTilesMap[id] = HabitTileData(id, title, unit, target, 0, today, 0, color)
        MetroConfig.saveHabitTiles(context, habitTilesMap)
        pinnedTiles.add(PinnedTile("${PinnedTile.HABIT_PREFIX}$id", TileSize.MEDIUM, resolveAppendGroup(), color))
        persistCustomPins()
        populateTiles()
        scrollToEndAfterAdd()
        Toast.makeText(context, "已创建「$title」打卡磁贴，点击磁贴即可 +1", Toast.LENGTH_SHORT).show()
    }

    private fun normalizeHabitForToday(h: HabitTileData): HabitTileData {
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        if (h.lastDate == today) return h
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterday = SimpleDateFormat("yyyyMMdd", Locale.US).format(cal.time)
        val keepStreak = h.lastDate == yesterday && h.todayCount >= h.dailyTarget
        return h.copy(
            todayCount = 0,
            lastDate = today,
            streak = if (keepStreak) h.streak else 0
        )
    }

    private fun incrementHabitTile(hid: String, tileView: MetroTileView) {
        val cur = habitTilesMap[hid] ?: return
        val normalized = normalizeHabitForToday(cur)
        val newCount = normalized.todayCount + 1
        val justCompleted = normalized.todayCount < normalized.dailyTarget && newCount >= normalized.dailyTarget
        val newStreak = if (justCompleted) normalized.streak + 1 else normalized.streak
        val updated = normalized.copy(todayCount = newCount, streak = newStreak)
        habitTilesMap[hid] = updated
        MetroConfig.saveHabitTiles(context, habitTilesMap)
        habitTileViewsMap[hid]?.bindData(updated, animate = true)
        tileView.setBackLiveContent(updated.title, "连续打卡 ${updated.streak} 天\n今日已完成：${updated.todayCount}/${updated.dailyTarget} ${updated.unit}")
        if (justCompleted) {
            Toast.makeText(context, "🎉 「${updated.title}」今日目标已达成！已连续 ${updated.streak} 天", Toast.LENGTH_SHORT).show()
            tileView.triggerLiveFlip()
        }
    }

    private fun showHiddenAppsVaultDialog() {
        val hiddenEntries = installedApps.filter { hiddenPackages.contains(it.packageName) }
        val labels = mutableListOf<String>()
        hiddenEntries.forEach { labels.add("🔒  ${it.label}（点击直接打开）") }
        labels.add("⚙️  添加 / 取消隐藏应用...")
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("私密隐身空间（共 ${hiddenEntries.size} 个应用）")
                .setItems(labels.toTypedArray()) { _, which ->
                    if (which < hiddenEntries.size) {
                        launchPackage(hiddenEntries[which].packageName)
                    } else {
                        showManageHiddenAppsDialog()
                    }
                }
                .setNegativeButton("关闭", null)
                .show()
        }
    }

    private fun showManageHiddenAppsDialog() {
        val candidates = installedApps.filter { it.packageName != MetroConfig.MODULE_PACKAGE }
        if (candidates.isEmpty()) return
        val names = candidates.map { it.label }.toTypedArray()
        val checked = BooleanArray(candidates.size) { hiddenPackages.contains(candidates[it].packageName) }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择要隐身的应用（在应用抽屉搜 /// 可随时呼出）")
                .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton("保存") { _, _ ->
                    hiddenPackages.clear()
                    candidates.forEachIndexed { idx, entry ->
                        if (checked[idx]) hiddenPackages.add(entry.packageName)
                    }
                    MetroConfig.saveHiddenPackages(context, hiddenPackages)
                    // 从桌面自动移除刚被隐身的普通磁贴
                    if (hiddenPackages.isNotEmpty()) {
                        val removed = pinnedTiles.removeAll { hiddenPackages.contains(it.packageName) }
                        if (removed) persistCustomPins()
                    }
                    drawerAdapter.applyFilter(searchQuery)
                    populateTiles()
                    Toast.makeText(context, "已隐藏 ${hiddenPackages.size} 个应用（在搜索框输入 /// 可呼出私密空间）", Toast.LENGTH_LONG).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun syncPetEnvironments() {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        val charging = bm?.isCharging ?: false
        val wmo = currentWeather?.wmoCode ?: 0
        val raining = wmo in 51..99
        val playing = currentMediaState.isPlaying
        petTileViewsMap.values.forEach { it.updateEnvironment(charging, level, raining, playing) }
        flexClockOverlay?.updateBattery(level, charging)
    }

    private fun computeCountdownDays(targetYmd: String): Pair<Long, Boolean> {
        return runCatching {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val target = fmt.parse(targetYmd) ?: return 0L to false
            val todayCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val tCal = Calendar.getInstance().apply {
                time = target
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val diffDays = (tCal.timeInMillis - todayCal.timeInMillis) / 86_400_000L
            if (diffDays >= 0) diffDays to false else (-diffDays) to true
        }.getOrDefault(0L to false)
    }

    private fun showCreateOrEditCountdownDialog(existing: CountdownTileData?) {
        val defaultDate = existing?.targetDateYmd ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() + 30L * 86_400_000L))
        val titleInput = EditText(context).apply {
            setText(existing?.title ?: "")
            hint = "标题（如：春节、相恋纪念日、还款日）"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val dateInput = EditText(context).apply {
            setText(defaultDate)
            hint = "日期格式：yyyy-MM-dd（过去日期自动计为已过天数）"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val p = (16 * density).toInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (8 * density).toInt(), p, (4 * density).toInt())
            addView(titleInput)
            addView(dateInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * density).toInt()
            })
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(if (existing == null) "新建倒数日 / 纪念日磁贴" else "编辑倒数日")
                .setView(box)
                .setPositiveButton("保存") { _, _ ->
                    val title = titleInput.text.toString().trim().ifBlank { "纪念日" }
                    val dateStr = dateInput.text.toString().trim()
                    if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(dateStr)) {
                        Toast.makeText(context, "日期格式需为 yyyy-MM-dd，例如 2027-02-06", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val id = existing?.id ?: System.currentTimeMillis().toString()
                    val color = existing?.color ?: Color.parseColor("#D80073")
                    countdownsMap[id] = CountdownTileData(id, title, dateStr, color)
                    MetroConfig.saveCountdowns(context, countdownsMap)
                    val pinId = "${PinnedTile.COUNTDOWN_PREFIX}$id"
                    if (existing == null && pinnedTiles.none { it.packageName == pinId }) {
                        pinnedTiles.add(PinnedTile(pinId, TileSize.MEDIUM, resolveAppendGroup(), color))
                        persistCustomPins()
                    }
                    populateTiles()
                    scrollToEndAfterAdd()
                    Toast.makeText(context, "已保存「$title」", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun showCreateNoteTileDialog() {
        val titleInput = EditText(context).apply {
            setText("今日待办")
            hint = "便签标题"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val itemsInput = EditText(context).apply {
            hint = "输入待办事项（每行一条）"
            minLines = 3
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val p = (16 * density).toInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (8 * density).toInt(), p, (4 * density).toInt())
            addView(titleInput)
            addView(itemsInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * density).toInt()
            })
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("新建桌面便签 / 待办磁贴")
                .setView(box)
                .setPositiveButton("创建") { _, _ ->
                    val title = titleInput.text.toString().trim().ifBlank { "桌面便签" }
                    val lines = itemsInput.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
                        .map { NoteCheckItem(it, false) }
                    val id = System.currentTimeMillis().toString()
                    val color = Color.parseColor("#D97706")
                    noteTilesMap[id] = NoteTileData(id, title, lines, color)
                    MetroConfig.saveNoteTiles(context, noteTilesMap)
                    pinnedTiles.add(PinnedTile("${PinnedTile.NOTE_PREFIX}$id", TileSize.WIDE, resolveAppendGroup(), color))
                    persistCustomPins()
                    populateTiles()
                    scrollToEndAfterAdd()
                    Toast.makeText(context, "已创建便签「$title」", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun showNoteTileInteractiveDialog(data: NoteTileData) {
        val latest = noteTilesMap[data.id] ?: data
        val labels = mutableListOf<String>()
        latest.items.forEach { item ->
            labels.add((if (item.done) "☑  " else "☐  ") + item.text)
        }
        labels.add("＋  添加新待办...")
        if (latest.items.any { it.done }) labels.add("🧹  清理已完成项")
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(latest.title)
                .setItems(labels.toTypedArray()) { _, idx ->
                    when {
                        idx < latest.items.size -> {
                            val updatedList = latest.items.toMutableList()
                            val cur = updatedList[idx]
                            updatedList[idx] = cur.copy(done = !cur.done)
                            noteTilesMap[latest.id] = latest.copy(items = updatedList)
                            MetroConfig.saveNoteTiles(context, noteTilesMap)
                            populateTiles()
                        }
                        idx == latest.items.size -> {
                            val input = EditText(context).apply {
                                hint = "输入新待办内容..."
                                isSingleLine = true
                                setTextColor(Color.WHITE)
                                setHintTextColor(Color.parseColor("#94A3B8"))
                                val pad = (16 * density).toInt()
                                setPadding(pad, pad, pad, pad)
                            }
                            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("添加待办")
                                .setView(input)
                                .setPositiveButton("添加") { _, _ ->
                                    val t = input.text.toString().trim()
                                    if (t.isNotEmpty()) {
                                        val updatedList = latest.items + NoteCheckItem(t, false)
                                        noteTilesMap[latest.id] = latest.copy(items = updatedList)
                                        MetroConfig.saveNoteTiles(context, noteTilesMap)
                                        populateTiles()
                                    }
                                }
                                .setNegativeButton("取消", null)
                                .show()
                        }
                        else -> {
                            val remaining = latest.items.filter { !it.done }
                            noteTilesMap[latest.id] = latest.copy(items = remaining)
                            MetroConfig.saveNoteTiles(context, noteTilesMap)
                            populateTiles()
                        }
                    }
                }
                .setNegativeButton("关闭", null)
                .show()
        }
    }

    private fun showCreateAppPairDialog() {
        val apps = installedApps.sortedBy { it.label.lowercase(Locale.getDefault()) }
        if (apps.size < 2) {
            Toast.makeText(context, "可用应用不足 2 个", Toast.LENGTH_SHORT).show()
            return
        }
        val names = apps.map { it.label }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("第 1 步：选择左侧分屏应用")
                .setItems(names) { _, leftIdx ->
                    val leftApp = apps.getOrNull(leftIdx) ?: return@setItems
                    AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("第 2 步：选择右侧分屏应用（搭配 ${leftApp.label}）")
                        .setItems(names) { _, rightIdx ->
                            val rightApp = apps.getOrNull(rightIdx) ?: return@setItems
                            if (rightApp.packageName == leftApp.packageName) {
                                Toast.makeText(context, "请选择两个不同的应用", Toast.LENGTH_SHORT).show()
                                return@setItems
                            }
                            val id = System.currentTimeMillis().toString()
                            val title = "${leftApp.label} × ${rightApp.label}"
                            val lc = MetroColorExtractor.getCached(leftApp.packageName) ?: Color.parseColor("#0072C6")
                            val rc = MetroColorExtractor.getCached(rightApp.packageName) ?: Color.parseColor("#008A17")
                            appPairsMap[id] = AppPairTileData(id, title, leftApp.packageName, rightApp.packageName, lc, rc)
                            MetroConfig.saveAppPairs(context, appPairsMap)
                            pinnedTiles.add(PinnedTile("${PinnedTile.PAIR_PREFIX}$id", TileSize.WIDE, resolveAppendGroup(), lc))
                            persistCustomPins()
                            populateTiles()
                            scrollToEndAfterAdd()
                            Toast.makeText(context, "已创建分屏组合「$title」", Toast.LENGTH_SHORT).show()
                        }
                        .show()
                }
                .show()
        }
    }

    private fun launchAppPairSplitScreen(pair: AppPairTileData) {
        if (isPreviewMode) return
        val leftIntent = context.packageManager.getLaunchIntentForPackage(pair.leftPkg)
        val rightIntent = context.packageManager.getLaunchIntentForPackage(pair.rightPkg)
        if (leftIntent == null || rightIntent == null) {
            Toast.makeText(context, "分屏组合中的某个应用已卸载", Toast.LENGTH_SHORT).show()
            return
        }
        leftIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        rightIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        runCatching {
            context.startActivity(leftIntent)
            handler.postDelayed({
                runCatching { context.startActivity(rightIntent) }
            }, 220L)
        }.onFailure {
            Toast.makeText(context, "启动分屏组合失败", Toast.LENGTH_SHORT).show()
        }
    }

    fun onLiveActivityUpdated(state: LiveActivityState?) {
        currentLiveActivity = state
        refreshLiveActivityTileUi()
        flexClockOverlay?.updateLiveActivity(state)
    }

    private fun refreshLiveActivityTileUi() {
        val state = currentLiveActivity
        if (state != null) {
            liveActivityCatView?.text = "● ${state.category}进行中"
            liveActivityTitleView?.text = state.title
            liveActivityDetailView?.text = state.detail
        } else {
            liveActivityCatView?.text = "实时进度"
            liveActivityTitleView?.text = "暂无活跃行程"
            liveActivityDetailView?.text = "外卖 · 打车 · 导航 · 航班通知将自动高亮显示"
        }
    }

    private fun showCreateOrEditCustomAlbumDialog(existing: CustomAlbumData?) {
        if (isPreviewMode) {
            Toast.makeText(context, "请在手机桌面添加自定义相册磁贴", Toast.LENGTH_SHORT).show()
            return
        }
        val defaultTitle = existing?.title ?: "精选相册 ${customAlbumsMap.size + 1}"
        val input = EditText(context).apply {
            setText(defaultTitle)
            setSelection(defaultTitle.length)
            hint = "输入相册磁贴名称..."
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val effects = AlbumEffect.entries.toTypedArray()
        val effectLabels = effects.map { it.label }.toTypedArray()
        var selectedEffectIdx = effects.indexOfFirst { it.id == (existing?.effectId ?: AlbumEffect.RANDOM.id) }.coerceAtLeast(0)

        val p = (16 * density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (8 * density).toInt(), p, (4 * density).toInt())
        }
        container.addView(input)
        val effectBtn = TextView(context).apply {
            text = "✨ 切换特效：${effectLabels[selectedEffectIdx]}  ▾"
            setTextColor(Color.parseColor("#93C5FD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding((4 * density).toInt(), (14 * density).toInt(), (4 * density).toInt(), (6 * density).toInt())
            setOnClickListener {
                AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("选择照片切换特效")
                    .setSingleChoiceItems(effectLabels, selectedEffectIdx) { d, idx ->
                        selectedEffectIdx = idx
                        text = "✨ 切换特效：${effectLabels[idx]}  ▾"
                        d.dismiss()
                    }
                    .show()
            }
        }
        container.addView(effectBtn)

        val builder = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (existing == null) "新建自定义相册磁贴" else "编辑相册磁贴")
            .setView(container)
            .setPositiveButton("去选择照片") { _, _ ->
                val title = input.text.toString().trim().ifBlank { defaultTitle }
                val aid = existing?.id ?: System.currentTimeMillis().toString()
                val effectId = effects[selectedEffectIdx].id
                launchAlbumPhotoPicker(aid, title, effectId, isNew = existing == null)
            }
            .setNegativeButton("取消", null)

        if (existing != null) {
            builder.setNeutralButton("仅保存名称与特效") { _, _ ->
                val title = input.text.toString().trim().ifBlank { existing.title }
                val updated = existing.copy(title = title, effectId = effects[selectedEffectIdx].id)
                customAlbumsMap[existing.id] = updated
                MetroConfig.saveCustomAlbums(context, customAlbumsMap)
                populateTiles()
                Toast.makeText(context, "已更新「$title」特效为：${effects[selectedEffectIdx].label}", Toast.LENGTH_SHORT).show()
            }
        }
        runCatching { builder.show() }
    }

    private fun launchAlbumPhotoPicker(albumId: String, title: String, effectId: Int, isNew: Boolean) {
        pendingAlbumPhotoFiles.remove(albumId)
        MetroConfig.clearCustomAlbumPhotos(context, albumId)
        val intent = Intent().apply {
            setClassName(MetroConfig.MODULE_PACKAGE, "${MetroConfig.MODULE_PACKAGE}.AlbumPickerActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MetroConfig.EXTRA_ALBUM_ID, albumId)
            putExtra(MetroConfig.EXTRA_ALBUM_TITLE, title)
            putExtra(MetroConfig.EXTRA_ALBUM_EFFECT, effectId)
            putExtra(MetroConfig.EXTRA_ALBUM_IS_NEW, isNew)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "无法打开相册选图器，请确认模块已更新", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showCustomAlbumClickMenu(album: CustomAlbumData) {
        if (album.imageFiles.isEmpty()) {
            launchAlbumPhotoPicker(album.id, album.title, album.effectId, isNew = false)
            return
        }
        val curEffect = AlbumEffect.fromId(album.effectId).label
        val items = arrayOf(
            "✨  切换播放特效（当前：$curEffect）",
            "🖼  重新选择照片（当前 ${album.imageFiles.size} 张）",
            "✎  修改名称与特效",
            "📷  打开系统相册"
        )
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(album.title)
                .setItems(items) { _, which ->
                    when (which) {
                        0 -> {
                            val effects = AlbumEffect.entries.toTypedArray()
                            val labels = effects.map { it.label }.toTypedArray()
                            val curIdx = effects.indexOfFirst { it.id == album.effectId }.coerceAtLeast(0)
                            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("选择照片切换特效")
                                .setSingleChoiceItems(labels, curIdx) { d, idx ->
                                    val updated = album.copy(effectId = effects[idx].id)
                                    customAlbumsMap[album.id] = updated
                                    MetroConfig.saveCustomAlbums(context, customAlbumsMap)
                                    populateTiles()
                                    Toast.makeText(context, "已切换为：${effects[idx].label}", Toast.LENGTH_SHORT).show()
                                    d.dismiss()
                                }
                                .show()
                        }
                        1 -> launchAlbumPhotoPicker(album.id, album.title, album.effectId, isNew = false)
                        2 -> showCreateOrEditCustomAlbumDialog(album)
                        3 -> {
                            launchPackageIfInstalled("com.sec.android.gallery3d") ||
                                launchPackageIfInstalled("com.google.android.apps.photos")
                        }
                    }
                }
                .show()
        }
    }

    fun onCustomAlbumPhotoReceived(albumId: String, index: Int, bytes: ByteArray) {
        ioExecutor.execute {
            val fileName = MetroConfig.saveCustomAlbumPhoto(context, albumId, index, bytes)
            if (fileName != null) {
                synchronized(pendingAlbumPhotoFiles) {
                    pendingAlbumPhotoFiles.getOrPut(albumId) { mutableMapOf() }[index] = fileName
                }
            }
        }
    }

    fun onCustomAlbumCommitted(albumId: String, title: String, effectId: Int, total: Int, isNew: Boolean) {
        // 稍作延迟确保 ioExecutor 落盘完毕
        ioExecutor.execute {
            val files = synchronized(pendingAlbumPhotoFiles) {
                val map = pendingAlbumPhotoFiles.remove(albumId)
                if (map != null && map.isNotEmpty()) {
                    map.entries.sortedBy { it.key }.map { it.value }
                } else {
                    (0 until total).map { "img_$it.jpg" }
                }
            }
            val data = CustomAlbumData(albumId, title, effectId, files)
            handler.post {
                customAlbumsMap[albumId] = data
                MetroConfig.saveCustomAlbums(context, customAlbumsMap)
                val pinId = "${PinnedTile.ALBUM_PREFIX}$albumId"
                if (isNew && pinnedTiles.none { it.packageName == pinId }) {
                    pinnedTiles.add(PinnedTile(pinId, TileSize.MEDIUM, resolveAppendGroup(), null))
                    persistCustomPins()
                }
                populateTiles()
                scrollToEndAfterAdd()
                Toast.makeText(context, "相册磁贴「$title」已就绪（${files.size} 张照片）", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun onShortcutPinnedByHost(info: android.content.pm.ShortcutInfo) {
        if (isPreviewMode || !pinsInitialized) return
        val key = buildShortcutTileKey(info)
        pinnedShortcutInfoMap[key] = info
        val knownKeys = MetroConfig.loadKnownShortcutKeys(context)
        knownKeys.add(key)
        MetroConfig.saveKnownShortcutKeys(context, knownKeys)
        if (pinnedTiles.none { it.packageName == key }) {
            val targetGroup = groupOrder.lastOrNull() ?: PinnedTile.DEFAULT_GROUP
            pinnedTiles.add(PinnedTile(key, TileSize.MEDIUM, targetGroup))
            persistCustomPins()
            populateTiles()
            val name = info.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: info.longLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: "快捷方式"
            Toast.makeText(context, "已添加到 Metro 桌面：$name", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildShortcutTileKey(info: android.content.pm.ShortcutInfo): String {
        return "${PinnedTile.SHORTCUT_PREFIX}${info.`package`}::${Uri.encode(info.id)}"
    }

    private fun syncPinnedShortcutsFromSystem(autoAddNew: Boolean) {
        if (isPreviewMode) return
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return
        if (!launcherApps.hasShortcutHostPermission()) return
        val shortcuts = runCatching {
            val query = LauncherApps.ShortcutQuery().apply {
                setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            }
            launcherApps.getShortcuts(query, Process.myUserHandle()).orEmpty()
        }.getOrNull() ?: return

        pinnedShortcutInfoMap.clear()
        shortcuts.forEach { info ->
            pinnedShortcutInfoMap[buildShortcutTileKey(info)] = info
        }
        if (!autoAddNew || !pinsInitialized) return

        val knownKeys = MetroConfig.loadKnownShortcutKeys(context)
        val newlyAdded = mutableListOf<String>()
        val targetGroup = groupOrder.lastOrNull() ?: PinnedTile.DEFAULT_GROUP
        shortcuts.forEach { info ->
            val key = buildShortcutTileKey(info)
            if (!knownKeys.contains(key)) {
                knownKeys.add(key)
                if (pinnedTiles.none { it.packageName == key }) {
                    pinnedTiles.add(PinnedTile(key, TileSize.MEDIUM, targetGroup))
                    newlyAdded.add(info.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: "快捷方式")
                }
            }
        }
        if (newlyAdded.isNotEmpty()) {
            MetroConfig.saveKnownShortcutKeys(context, knownKeys)
            persistCustomPins()
            populateTiles()
            val tip = if (newlyAdded.size == 1) "已添加桌面快捷方式：${newlyAdded.first()}" else "已同步 ${newlyAdded.size} 个桌面快捷方式"
            Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
        } else {
            // 若当前已固定快捷方式存在且尚未渲染（冷启动首次加载完 ShortcutInfo），补刷一次
            if (pinnedTiles.any { it.packageName.startsWith(PinnedTile.SHORTCUT_PREFIX) && !tileByPackage.containsKey(it.packageName) }) {
                populateTiles()
            }
        }
    }

    private fun launchPinnedShortcut(tileKey: String, sourceView: View?) {
        val info = pinnedShortcutInfoMap[tileKey]
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        if (info == null || launcherApps == null) {
            Toast.makeText(context, "该快捷方式已失效，长按可取消固定", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val bounds = sourceView?.let { v ->
                val loc = IntArray(2)
                v.getLocationOnScreen(loc)
                android.graphics.Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
            }
            val opts = sourceView?.let { v ->
                android.app.ActivityOptions.makeClipRevealAnimation(v, 0, 0, v.width, v.height).toBundle()
            }
            launcherApps.startShortcut(info, bounds, opts)
        }.onFailure {
            Toast.makeText(context, "无法启动快捷方式", Toast.LENGTH_SHORT).show()
        }
    }

    private fun promptManagePinnedShortcuts() {
        syncPinnedShortcutsFromSystem(autoAddNew = false)
        val entries = pinnedShortcutInfoMap.entries.toList()
        if (entries.isEmpty()) {
            Toast.makeText(context, "暂未检测到微信小程序或网页桌面快捷方式；请在微信/浏览器中点“添加到桌面”后返回即可自动同步", Toast.LENGTH_LONG).show()
            return
        }
        val labels = entries.map { (key, info) ->
            val name = info.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: info.longLabel?.toString()?.takeIf { it.isNotBlank() }
                ?: "快捷方式"
            val pinned = pinnedTiles.any { it.packageName == key }
            if (pinned) "✓  $name  (点击取消固定)" else "＋  $name  (固定到桌面)"
        }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("桌面快捷方式（微信小程序 / 网页）")
                .setItems(labels) { _, idx ->
                    val (key, info) = entries.getOrNull(idx) ?: return@setItems
                    val name = info.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: "快捷方式"
                    toggleSpecialLiveTile(key, TileSize.MEDIUM, name)
                }
                .show()
        }
    }

    private fun promptBuiltinLiveTiles() {
        val newsId = "${PinnedTile.LIVE_PREFIX}news"
        val specs = liveCardSpecs.values.filter { it.id != newsId }
        val labels = specs.map { spec ->
            val pinned = pinnedTiles.any { it.packageName == spec.id }
            if (pinned) "✓  ${spec.title}  (点击取消固定)" else "＋  ${spec.title}  (固定到桌面)"
        }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("内置动态磁贴（随时可找回）")
                .setItems(labels) { _, idx ->
                    val spec = specs.getOrNull(idx) ?: return@setItems
                    toggleSpecialLiveTile(spec.id, spec.defaultSize, spec.title)
                }
                .show()
        }
    }

    private fun promptQuickActionTiles() {
        val quickSpecs = systemTileSpecs.values.filter { it.optionalQuickAction }
        val labels = quickSpecs.map { spec ->
            val pinned = pinnedTiles.any { it.packageName == spec.id }
            if (pinned) "✓  ${spec.title}  (点击取消固定)" else "⚡  ${spec.title}  (固定到桌面)"
        }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("快捷功能磁贴（纯 Metro 风格）")
                .setItems(labels) { _, idx ->
                    val spec = quickSpecs.getOrNull(idx) ?: return@setItems
                    toggleSpecialLiveTile(spec.id, spec.defaultSize, spec.title)
                }
                .show()
        }
    }

    private fun promptPickAppWidget() {
        val mgr = widgetHostManager ?: return
        val allOptions = mgr.listAvailableWidgets()
        if (allOptions.isEmpty()) {
            Toast.makeText(context, "未发现可用的第三方小组件", Toast.LENGTH_SHORT).show()
            return
        }
        val filtered = allOptions.toMutableList()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (14 * density).toInt()
            setPadding(p, (8 * density).toInt(), p, (6 * density).toInt())
        }
        val searchBox = EditText(context).apply {
            hint = "搜索应用或小组件名称（如：微信、支付宝、天气）"
            isSingleLine = true
        }
        val listView = ListView(context).apply {
            dividerHeight = 1
        }
        lateinit var dialogRef: AlertDialog
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): Any = filtered[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tv = (convertView as? TextView) ?: TextView(context).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding((8 * density).toInt(), (11 * density).toInt(), (8 * density).toInt(), (11 * density).toInt())
                }
                val opt = filtered[position]
                val title = if (opt.widgetLabel == opt.appLabel) opt.appLabel else "${opt.appLabel} · ${opt.widgetLabel}"
                tv.text = "$title  [${opt.recommendedSize.label}]"
                return tv
            }
        }
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, pos, _ ->
            val chosen = filtered.getOrNull(pos) ?: return@setOnItemClickListener
            runCatching { dialogRef.dismiss() }
            val activity = context as? Activity
            when (val res = mgr.bindWidget(activity, chosen)) {
                is MetroWidgetHostManager.BindResult.BoundImmediate -> {
                    attachBoundWidgetTile(res.widgetId, res.label, res.size)
                }
                is MetroWidgetHostManager.BindResult.WaitingConfigure -> {
                    Toast.makeText(context, "请完成「${res.label}」配置后返回桌面", Toast.LENGTH_SHORT).show()
                }
                is MetroWidgetHostManager.BindResult.Failed -> {
                    Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                }
            }
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty()
                filtered.clear()
                if (q.isEmpty()) {
                    filtered.addAll(allOptions)
                } else {
                    filtered.addAll(allOptions.filter {
                        it.appLabel.lowercase(Locale.getDefault()).contains(q) ||
                            it.widgetLabel.lowercase(Locale.getDefault()).contains(q)
                    })
                }
                adapter.notifyDataSetChanged()
            }
        })
        root.addView(searchBox, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        root.addView(listView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (340 * density).toInt()).apply {
            topMargin = (8 * density).toInt()
        })
        runCatching {
            dialogRef = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择第三方小组件 (${allOptions.size})")
                .setView(root)
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun attachBoundWidgetTile(widgetId: Int, label: String, size: TileSize) {
        widgetLabelsMap[widgetId] = label
        MetroConfig.saveWidgetLabels(context, widgetLabelsMap)
        pinnedTiles.add(PinnedTile("${PinnedTile.WIDGET_PREFIX}$widgetId", size, resolveAppendGroup(), null))
        persistCustomPins()
        populateTiles()
        scrollToEndAfterAdd()
        widgetHostManager?.setListening(isActive)
        Toast.makeText(context, "已添加小组件「$label」（长按可调尺寸或移除）", Toast.LENGTH_SHORT).show()
    }

    fun onWidgetConfigureResult(resultCode: Int, data: Intent?) {
        val res = widgetHostManager?.handleConfigureResult(resultCode, data) ?: return
        attachBoundWidgetTile(res.widgetId, res.label, res.size)
    }

    private fun toggleSpecialLiveTile(id: String, defaultSize: TileSize, label: String) {
        if (pinnedTiles.any { it.packageName == id }) {
            pinnedTiles.removeAll { it.packageName == id }
            persistCustomPins()
            populateTiles()
            Toast.makeText(context, "已取消固定「$label」磁贴", Toast.LENGTH_SHORT).show()
            return
        }
        pinnedTiles.add(PinnedTile(id, defaultSize, resolveAppendGroup(), null))
        persistCustomPins()
        populateTiles()
        scrollToEndAfterAdd()
        Toast.makeText(context, "已固定「$label」磁贴", Toast.LENGTH_SHORT).show()
    }

    private fun findPinnedNewsTileIdByUrl(url: String, isDefaultItHome: Boolean): String? {
        val norm = url.trim().trimEnd('/').lowercase(Locale.US)
        for ((fid, feed) in customNewsFeedsMap) {
            val pinId = "${PinnedTile.NEWS_PREFIX}$fid"
            if (pinnedTiles.any { it.packageName == pinId } &&
                feed.url.trim().trimEnd('/').lowercase(Locale.US) == norm
            ) {
                return pinId
            }
        }
        if (isDefaultItHome) {
            val defaultNewsId = "${PinnedTile.LIVE_PREFIX}news"
            if (pinnedTiles.any { it.packageName == defaultNewsId }) {
                return defaultNewsId
            }
        }
        return null
    }

    private fun unpinNewsTileById(pinId: String, label: String) {
        pinnedTiles.removeAll { it.packageName == pinId }
        if (pinId.startsWith(PinnedTile.NEWS_PREFIX)) {
            val fid = pinId.removePrefix(PinnedTile.NEWS_PREFIX)
            customNewsFeedsMap.remove(fid)
            customNewsItemsMap.remove(fid)
            customNewsViewsMap.remove(fid)?.setActive(false)
            MetroConfig.saveCustomNewsFeeds(context, customNewsFeedsMap)
        }
        persistCustomPins()
        populateTiles()
        Toast.makeText(context, "已取消固定「$label」资讯磁贴", Toast.LENGTH_SHORT).show()
    }

    private fun promptAddCustomNewsTile() {
        val presets = NewsFetcher.PRESETS
        val presetNormUrls = presets.map { it.url.trim().trimEnd('/').lowercase(Locale.US) }.toSet()
        // 额外列出用户手动添加且当前在桌面上的自定义 RSS 源，方便一键取消固定
        val extraManualFeeds = customNewsFeedsMap.values.filter { feed ->
            val pinId = "${PinnedTile.NEWS_PREFIX}${feed.id}"
            pinnedTiles.any { it.packageName == pinId } &&
                feed.url.trim().trimEnd('/').lowercase(Locale.US) !in presetNormUrls
        }

        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        presets.forEachIndexed { index, preset ->
            val existingPinId = findPinnedNewsTileIdByUrl(preset.url, isDefaultItHome = index == 0)
            if (existingPinId != null) {
                labels.add("✓  ${preset.name}  (点击取消固定)")
                actions.add { unpinNewsTileById(existingPinId, preset.name) }
            } else {
                labels.add("📰  ${preset.name}  (添加)")
                actions.add { addCustomNewsTile(preset.name, preset.url, preset.accent) }
            }
        }

        extraManualFeeds.forEach { feed ->
            val pinId = "${PinnedTile.NEWS_PREFIX}${feed.id}"
            labels.add("✓  ${feed.name}  (自定义 · 点击取消固定)")
            actions.add { unpinNewsTileById(pinId, feed.name) }
        }

        labels.add("✎ 手动输入自定义 RSS 源...")
        actions.add { promptManualNewsFeedDialog() }

        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("管理资讯源（支持多张）")
                .setItems(labels.toTypedArray()) { _, idx ->
                    actions.getOrNull(idx)?.invoke()
                }
                .show()
        }
    }

    private fun promptManualNewsFeedDialog() {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (18 * density).toInt()
            setPadding(p, (10 * density).toInt(), p, (6 * density).toInt())
        }
        val nameInput = EditText(context).apply {
            hint = "资讯卡片名称（如：少数派、知乎日报）"
            isSingleLine = true
        }
        val urlInput = EditText(context).apply {
            hint = "RSS / Atom 订阅地址（https://...）"
            isSingleLine = true
        }
        box.addView(nameInput)
        box.addView(urlInput)
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("添加自定义 RSS 资讯磁贴")
                .setView(box)
                .setPositiveButton("固定到桌面") { _, _ ->
                    val name = nameInput.text?.toString()?.trim().orEmpty()
                    val url = urlInput.text?.toString()?.trim().orEmpty()
                    if (name.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                        Toast.makeText(context, "请填写名称和有效的 http(s) RSS 地址", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    if (findPinnedNewsTileIdByUrl(url, isDefaultItHome = false) != null) {
                        Toast.makeText(context, "该 RSS 资讯源已固定在开始屏幕上", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val palette = config.palette()
                    val color = palette[customNewsFeedsMap.size % palette.size]
                    addCustomNewsTile(name, url, color)
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun addCustomNewsTile(name: String, url: String, color: Int) {
        val fid = "n${System.currentTimeMillis()}"
        val feed = CustomNewsFeedData(fid, name, url, color)
        customNewsFeedsMap[fid] = feed
        MetroConfig.saveCustomNewsFeeds(context, customNewsFeedsMap)
        pinnedTiles.add(PinnedTile("${PinnedTile.NEWS_PREFIX}$fid", TileSize.WIDE, resolveAppendGroup(), color))
        persistCustomPins()
        populateTiles()
        scrollToEndAfterAdd()
        MetroConfig.requestCustomNewsSync(context, feed, force = true)
        Toast.makeText(context, "已添加「$name」资讯磁贴，正在拉取头条...", Toast.LENGTH_SHORT).show()
    }

    private fun pinSpecialLiveTile(id: String, defaultSize: TileSize, label: String) {
        if (pinnedTiles.any { it.packageName == id }) {
            Toast.makeText(context, "「$label」磁贴已在开始屏幕上", Toast.LENGTH_SHORT).show()
            return
        }
        pinnedTiles.add(PinnedTile(id, defaultSize, resolveAppendGroup(), null))
        persistCustomPins()
        populateTiles()
        scrollToEndAfterAdd()
        Toast.makeText(context, "已固定「$label」磁贴", Toast.LENGTH_SHORT).show()
    }

    private fun promptPinContactTile() {
        pickContactFromSystem()
    }

    /** 统一将新增卡片追加到当前最后一个有磁贴的分组末尾（竖屏即整个桌面最下方，横屏即最右侧） */
    private fun resolveAppendGroup(): String {
        val lastOrdered = groupOrder.lastOrNull { g -> pinnedTiles.any { it.group == g } }
        return lastOrdered ?: pinnedTiles.lastOrNull()?.group ?: PinnedTile.DEFAULT_GROUP
    }

    /** 新增卡片后自动平滑滚动至最底部（竖屏）或最右侧（横屏） */
    private fun scrollToEndAfterAdd() {
        postDelayed({
            activeVScroll?.let { vs ->
                val child = vs.getChildAt(0)
                if (child != null) {
                    vs.smoothScrollTo(0, (child.height - vs.height).coerceAtLeast(0))
                }
            }
            activeHScroll?.let { hs ->
                val child = hs.getChildAt(0)
                if (child != null) {
                    hs.smoothScrollTo((child.width - hs.width).coerceAtLeast(0), 0)
                }
            }
        }, 120L)
    }

    private fun pickContactFromSystem() {
        val activity = context as? Activity
        if (activity == null || isPreviewMode) {
            promptManualContactTile()
            return
        }
        val started = runCatching {
            val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
            activity.startActivityForResult(intent, REQ_PICK_CONTACT)
            true
        }.getOrDefault(false)
        if (!started) {
            promptManualContactTile()
        }
    }

    /**
     * 免通讯录权限回调：仅读取用户在系统原生联系人选择器中亲手点选的那 1 条临时授权记录。
     */
    fun onSystemContactPicked(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val photoIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)
                val name = if (nameIdx >= 0) c.getString(nameIdx)?.trim().orEmpty() else ""
                val phone = if (numIdx >= 0) c.getString(numIdx)?.trim().orEmpty() else ""
                val photoUriStr = if (photoIdx >= 0) c.getString(photoIdx) else null
                if (name.isBlank()) return@use

                if (findPinnedContactTileId(name, phone) != null) {
                    Toast.makeText(context, "「$name」已固定在开始屏幕上", Toast.LENGTH_SHORT).show()
                    return@use
                }

                val b64 = photoUriStr?.takeIf { it.isNotBlank() }?.let { uStr ->
                    runCatching {
                        context.contentResolver.openInputStream(Uri.parse(uStr))?.use { stream ->
                            val raw = stream.readBytes()
                            val bmp = MetroBitmapPool.decodeSampled(raw, 128, 128) ?: return@use null
                            val bos = java.io.ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 82, bos)
                            bmp.recycle()
                            Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        }
                    }.getOrNull()
                }
                val color = MetroConfig.METRO_SWATCHES[Math.abs(name.hashCode()) % MetroConfig.METRO_SWATCHES.size]
                val cid = "c${System.currentTimeMillis()}"
                contactTilesMap[cid] = ContactTileData(cid, name, phone, color, b64)
                MetroConfig.saveContactTiles(context, contactTilesMap)
                pinnedTiles.add(PinnedTile("${PinnedTile.CONTACT_PREFIX}$cid", TileSize.MEDIUM, resolveAppendGroup(), null))
                persistCustomPins()
                populateTiles()
                scrollToEndAfterAdd()
                if (peopleHubOverlay.visibility == View.VISIBLE) {
                    refreshPeopleHubZeroPermList()
                }
                Toast.makeText(context, "已将「$name」固定到开始屏幕", Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            Toast.makeText(context, "读取所选联系人失败，可尝试手动添加", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildPeopleHubOverlay() {
        peopleHubOverlay.apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(Color.parseColor("#F5050810"))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * density).toInt())
        }
        val titleTv = TextView(context).apply {
            text = "人脉"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        val sysContactsBtn = TextView(context).apply {
            text = "系统联系人"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22FFFFFF"))
                cornerRadius = 2 * density
            }
            setOnClickListener {
                closePeopleHub()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        val manualBtn = TextView(context).apply {
            text = "＋挑人固定"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0284C7"))
                cornerRadius = 2 * density
            }
            setOnClickListener { pickContactFromSystem() }
        }
        val closeBtn = makeBareTopGlyph("✕") { closePeopleHub() }

        header.addView(titleTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(sysContactsBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * density).toInt()
        })
        header.addView(manualBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (4 * density).toInt()
        })
        header.addView(closeBtn)
        peopleHubOverlay.addView(header)

        val searchInput = EditText(context).apply {
            hint = "搜索联系人姓名、拼音或手机号（长按可固定到桌面）"
            setHintTextColor(Color.parseColor("#88CBD5E1"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            setPadding((12 * density).toInt(), (9 * density).toInt(), (12 * density).toInt(), (9 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22FFFFFF"))
                setStroke(1, Color.parseColor("#44FFFFFF"))
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    filterPeopleHub(s?.toString().orEmpty())
                }
            })
        }
        peopleHubSearchBox = searchInput
        peopleHubOverlay.addView(searchInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * density).toInt()
        })

        val countTv = TextView(context).apply {
            text = "正在读取通讯录..."
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        peopleHubCountView = countTv
        peopleHubOverlay.addView(countTv)

        val listView = ListView(context).apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
        }
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = peopleHubFiltered.size
            override fun getItem(position: Int): Any = peopleHubFiltered[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val item = peopleHubFiltered[position]
                val row = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (7 * density).toInt(), 0, (7 * density).toInt())
                    val avatarBox = FrameLayout(context)
                    val avSize = (44 * density).toInt()
                    val img = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                    val letter = TextView(context).apply {
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    }
                    avatarBox.addView(img, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    avatarBox.addView(letter, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

                    val textCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((14 * density).toInt(), 0, (10 * density).toInt(), 0)
                    }
                    val nameTv = TextView(context).apply {
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    val phoneTv = TextView(context).apply {
                        setTextColor(Color.parseColor("#94A3B8"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    textCol.addView(nameTv)
                    textCol.addView(phoneTv)

                    val pinBadge = TextView(context).apply {
                        text = "已固定"
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        setPadding((8 * density).toInt(), (3 * density).toInt(), (8 * density).toInt(), (3 * density).toInt())
                    }

                    addView(avatarBox, LinearLayout.LayoutParams(avSize, avSize))
                    addView(textCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    addView(pinBadge)
                    tag = arrayOf<Any>(avatarBox, img, letter, nameTv, phoneTv, pinBadge)
                }

                @Suppress("UNCHECKED_CAST")
                val holders = row.tag as Array<Any>
                val avatarBox = holders[0] as FrameLayout
                val img = holders[1] as ImageView
                val letter = holders[2] as TextView
                val nameTv = holders[3] as TextView
                val phoneTv = holders[4] as TextView
                val pinBadge = holders[5] as TextView

                avatarBox.setBackgroundColor(item.color)
                val photoBytes = currentPeople.firstOrNull { it.name == item.name && it.avatarBytes != null }?.avatarBytes
                if (photoBytes != null) {
                    val bmp = MetroBitmapPool.decodeSampled(photoBytes, (44 * density).toInt(), (44 * density).toInt())
                    if (bmp != null) {
                        img.setImageBitmap(bmp)
                        img.visibility = View.VISIBLE
                        letter.visibility = View.GONE
                    } else {
                        img.visibility = View.GONE
                        letter.text = item.name.take(1)
                        letter.visibility = View.VISIBLE
                    }
                } else {
                    img.visibility = View.GONE
                    letter.text = item.name.take(1)
                    letter.visibility = View.VISIBLE
                }

                nameTv.text = item.name
                phoneTv.text = item.phone.ifBlank { "无号码" }
                val pinnedId = findPinnedContactTileId(item.name, item.phone)
                if (pinnedId != null) {
                    pinBadge.setBackgroundColor(config.accentColor())
                    pinBadge.visibility = View.VISIBLE
                } else {
                    pinBadge.visibility = View.GONE
                }

                row.setOnClickListener { showPeopleHubContactMenu(item) }
                row.setOnLongClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    showPeopleHubContactMenu(item)
                    true
                }
                return row
            }
        }
        peopleHubAdapter = adapter
        listView.adapter = adapter
        peopleHubOverlay.addView(listView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun openPeopleHub() {
        clearEditSelection()
        charmBar.hide()
        val isWp = isActiveAnyWpOuterMode()
        peopleHubOverlay.setBackgroundColor(if (isWp) Color.BLACK else Color.parseColor("#F5050810"))
        if (!isPreviewMode) {
            val topInset = lastTopInsetPx.takeIf { it > 0 } ?: (32 * density).toInt()
            val bottomInset = lastBottomInsetPx.takeIf { it > 0 } ?: (24 * density).toInt()
            val sidePad = (18 * density).toInt()
            peopleHubOverlay.setPadding(sidePad, topInset + (12 * density).toInt(), sidePad, bottomInset + (8 * density).toInt())
        }
        peopleHubSearchBox?.setText("")
        refreshPeopleHubZeroPermList()
        peopleHubOverlay.visibility = View.VISIBLE
        peopleHubOverlay.alpha = 0f
        peopleHubOverlay.animate().alpha(1f).setDuration(160L).start()
        notifyModalState()
    }

    private fun refreshPeopleHubZeroPermList() {
        // 零通讯录权限模式：仅汇总已固定联系人 + 社交通知收集的近期互动好友
        val combined = mutableListOf<DirectoryContact>()
        val seen = HashSet<String>()
        contactTilesMap.values.forEach { c ->
            val key = "${c.name}|${c.phone}"
            if (seen.add(key)) {
                val (_, py, init) = extractPinyinInfo(c.name)
                combined.add(DirectoryContact(c.name, c.phone, c.color, py, init))
            }
        }
        currentPeople.forEach { p ->
            val key = "${p.name}|${p.phone}"
            if (p.name.isNotBlank() && seen.add(key)) {
                val (_, py, init) = extractPinyinInfo(p.name)
                combined.add(DirectoryContact(p.name, p.phone, p.color, py, init))
            }
        }
        fullContactsDirectory = combined
        filterPeopleHub(peopleHubSearchBox?.text?.toString().orEmpty())
        if (combined.isEmpty()) {
            peopleHubCountView?.text = "点击右上角「＋挑人固定」从系统通讯录免权限挑选联系人"
        }
    }

    private fun closePeopleHub(): Boolean {
        if (peopleHubOverlay.visibility != View.VISIBLE) return false
        hideSoftKeyboard()
        peopleHubOverlay.animate().alpha(0f).setDuration(140L).withEndAction {
            peopleHubOverlay.visibility = View.GONE
            notifyModalState()
        }.start()
        return true
    }

    fun onAllContactsDirectoryReceived(tsv: String) {
        if (tsv.isBlank()) {
            if (fullContactsDirectory.isEmpty()) {
                peopleHubCountView?.text = "未读取到通讯录（请在 OneUI Metro 设置页授予通讯录权限，或点右上角 ＋手动）"
            }
            return
        }
        val parsed = mutableListOf<DirectoryContact>()
        tsv.split('\n').forEach { line ->
            val parts = line.split('\t')
            val name = parts.getOrNull(0)?.trim().orEmpty()
            if (name.isBlank()) return@forEach
            val phone = parts.getOrNull(1)?.trim().orEmpty()
            val color = parts.getOrNull(2)?.toIntOrNull() ?: Color.parseColor("#0072C6")
            val (_, py, init) = extractPinyinInfo(name)
            parsed.add(DirectoryContact(name, phone, color, py, init))
        }
        if (parsed.isNotEmpty()) {
            fullContactsDirectory = parsed
            filterPeopleHub(peopleHubSearchBox?.text?.toString().orEmpty())
        }
    }

    private fun filterPeopleHub(query: String) {
        val q = query.trim().lowercase(Locale.getDefault())
        peopleHubFiltered.clear()
        if (q.isEmpty()) {
            peopleHubFiltered.addAll(fullContactsDirectory)
        } else {
            peopleHubFiltered.addAll(fullContactsDirectory.filter { c ->
                c.name.lowercase(Locale.getDefault()).contains(q) ||
                    c.phone.contains(q) ||
                    c.pinyin.contains(q) ||
                    c.initials.contains(q)
            })
        }
        peopleHubCountView?.text = "共 ${peopleHubFiltered.size} 位联系人 · 长按或点击可固定到开始屏幕"
        peopleHubAdapter?.notifyDataSetChanged()
    }

    private fun findPinnedContactTileId(name: String, phone: String): String? {
        for ((cid, data) in contactTilesMap) {
            val pinId = "${PinnedTile.CONTACT_PREFIX}$cid"
            if (pinnedTiles.any { it.packageName == pinId } &&
                data.name == name && (phone.isBlank() || data.phone == phone)
            ) {
                return pinId
            }
        }
        return null
    }

    private fun showPeopleHubContactMenu(item: DirectoryContact) {
        val existingPinId = findPinnedContactTileId(item.name, item.phone)
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (existingPinId != null) {
            actions.add("✕  从开始屏幕取消固定" to {
                pinnedTiles.removeAll { it.packageName == existingPinId }
                val cid = existingPinId.removePrefix(PinnedTile.CONTACT_PREFIX)
                contactTilesMap.remove(cid)
                MetroConfig.saveContactTiles(context, contactTilesMap)
                persistCustomPins()
                populateTiles()
                peopleHubAdapter?.notifyDataSetChanged()
                Toast.makeText(context, "已取消固定「${item.name}」", Toast.LENGTH_SHORT).show()
            })
        } else {
            actions.add("📌  固定到开始屏幕" to {
                val cid = "c${System.currentTimeMillis()}"
                val photoBytes = currentPeople.firstOrNull { it.name == item.name && it.avatarBytes != null }?.avatarBytes
                val b64 = photoBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                contactTilesMap[cid] = ContactTileData(cid, item.name, item.phone, item.color, b64)
                MetroConfig.saveContactTiles(context, contactTilesMap)
                pinnedTiles.add(PinnedTile("${PinnedTile.CONTACT_PREFIX}$cid", TileSize.MEDIUM, resolveAppendGroup(), null))
                persistCustomPins()
                populateTiles()
                scrollToEndAfterAdd()
                peopleHubAdapter?.notifyDataSetChanged()
                Toast.makeText(context, "已将「${item.name}」固定到开始屏幕", Toast.LENGTH_SHORT).show()
            })
        }
        if (item.phone.isNotBlank()) {
            actions.add("📞  拨打电话 (${item.phone})" to {
                closePeopleHub()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${item.phone}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
            actions.add("💬  发送短信" to {
                closePeopleHub()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${item.phone}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        }

        val labels = actions.map { it.first }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(item.name)
                .setItems(labels) { _, which -> actions.getOrNull(which)?.second?.invoke() }
                .show()
        }
    }

    private fun unusedLegacyPromptPinContactTile() {
        val candidates = currentPeople.filter { it.name.isNotBlank() }
        if (candidates.isEmpty()) {
            // 允许手动输入联系人与号码
            promptManualContactTile()
            return
        }
        val labels = candidates.map { p ->
            if (p.phone.isNotBlank()) "${p.name}  (${p.phone})" else p.name
        }.toTypedArray() + "✎ 手动输入联系人..."
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择要固定的联系人")
                .setItems(labels) { _, idx ->
                    if (idx >= candidates.size) {
                        promptManualContactTile()
                    } else {
                        val p = candidates[idx]
                        val cid = "c_${System.currentTimeMillis()}"
                        val b64 = p.avatarBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                        contactTilesMap[cid] = ContactTileData(cid, p.name, p.phone, p.color, b64)
                        MetroConfig.saveContactTiles(context, contactTilesMap)
                        pinnedTiles.add(PinnedTile("${PinnedTile.CONTACT_PREFIX}$cid", TileSize.MEDIUM, PinnedTile.GROUP_DAILY, null))
                        persistCustomPins()
                        populateTiles()
                        Toast.makeText(context, "已固定联系人「${p.name}」", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }
    }

    private fun promptManualContactTile() {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }
        val nameInput = EditText(context).apply {
            hint = "联系人姓名"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            isSingleLine = true
        }
        val phoneInput = EditText(context).apply {
            hint = "电话号码"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            isSingleLine = true
        }
        box.addView(nameInput)
        box.addView(phoneInput)
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("固定直拨联系人")
                .setView(box)
                .setPositiveButton("固定") { _, _ ->
                    val name = nameInput.text.toString().trim()
                    val phone = phoneInput.text.toString().trim()
                    if (name.isNotEmpty()) {
                        val cid = "c_${System.currentTimeMillis()}"
                        val color = MetroConfig.METRO_SWATCHES[Math.abs(name.hashCode()) % MetroConfig.METRO_SWATCHES.size]
                        contactTilesMap[cid] = ContactTileData(cid, name, phone, color, null)
                        MetroConfig.saveContactTiles(context, contactTilesMap)
                        pinnedTiles.add(PinnedTile("${PinnedTile.CONTACT_PREFIX}$cid", TileSize.MEDIUM, PinnedTile.GROUP_DAILY, null))
                        persistCustomPins()
                        populateTiles()
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun handleFolderActionForSelectedTile() {
        val pkg = selectedEditPkg ?: return
        if (pkg.startsWith(PinnedTile.FOLDER_PREFIX)) {
            val fid = pkg.removePrefix(PinnedTile.FOLDER_PREFIX)
            clearEditSelection()
            openFolderOverlay(fid)
            return
        }
        if (pkg.startsWith(PinnedTile.LIVE_PREFIX) || pkg.startsWith(PinnedTile.SYS_PREFIX) || pkg.startsWith(PinnedTile.CONTACT_PREFIX) || pkg.startsWith(PinnedTile.NEWS_PREFIX) || pkg.startsWith(PinnedTile.ALBUM_PREFIX) || pkg.startsWith(PinnedTile.COUNTDOWN_PREFIX) || pkg.startsWith(PinnedTile.NOTE_PREFIX) || pkg.startsWith(PinnedTile.PAIR_PREFIX) || pkg.startsWith(PinnedTile.WIDGET_PREFIX)) {
            Toast.makeText(context, "文件夹支持收纳应用磁贴，请选择应用或点顶栏 + 新建文件夹", Toast.LENGTH_SHORT).show()
            return
        }
        val existing = foldersMap.values.toList()
        val choices = existing.map { "移入文件夹「${it.title}」(${it.packages.size})" }.toTypedArray() + "＋ 新建文件夹并放入"
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("收纳到磁贴文件夹")
                .setItems(choices) { _, idx ->
                    if (idx >= existing.size) {
                        promptCreateFolder(initialPkg = pkg)
                    } else {
                        val target = existing[idx]
                        val updatedPkgs = (target.packages + pkg).distinct()
                        foldersMap[target.id] = target.copy(packages = updatedPkgs)
                        MetroConfig.saveFolders(context, foldersMap)
                        pinnedTiles.removeAll { it.packageName == pkg }
                        clearEditSelection()
                        persistCustomPins()
                        populateTiles()
                        Toast.makeText(context, "已移入「${target.title}」", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }
    }

    private fun promptCreateFolder(initialPkg: String?) {
        val input = EditText(context).apply {
            hint = "例如：社交、办公、影音..."
            setText("常用文件夹")
            setSelection(text.length)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            isSingleLine = true
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("新建磁贴文件夹")
                .setView(input)
                .setPositiveButton("创建") { _, _ ->
                    val title = input.text.toString().trim().ifEmpty { "文件夹" }
                    val fid = "f_${System.currentTimeMillis()}"
                    val initList = if (initialPkg != null) listOf(initialPkg) else emptyList()
                    foldersMap[fid] = FolderData(fid, title, initList)
                    MetroConfig.saveFolders(context, foldersMap)
                    val targetGroup = if (initialPkg != null) {
                        pinnedTiles.firstOrNull { it.packageName == initialPkg }?.group ?: PinnedTile.DEFAULT_GROUP
                    } else {
                        PinnedTile.DEFAULT_GROUP
                    }
                    if (initialPkg != null) {
                        pinnedTiles.removeAll { it.packageName == initialPkg }
                    }
                    pinnedTiles.add(PinnedTile("${PinnedTile.FOLDER_PREFIX}$fid", TileSize.MEDIUM, targetGroup, null))
                    clearEditSelection()
                    persistCustomPins()
                    populateTiles()
                    openFolderOverlay(fid)
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun openFolderOverlay(folderId: String) {
        val folder = foldersMap[folderId] ?: return
        openFolderId = folderId
        folderOverlay.removeAllViews()
        folderOverlay.setBackgroundColor(Color.parseColor("#D8060B14"))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#F5121B2B"), Color.parseColor("#F50B111C"))
            ).apply {
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.parseColor("#33FFFFFF"))
            }
        }

        // 顶部 Win8.1 强调色装饰亮条
        val accentBar = View(context).apply {
            setBackgroundColor(config.accentColor())
        }
        card.addView(accentBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (3 * density).toInt().coerceAtLeast(3)))

        val bodyPad = (18 * density).toInt()
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(bodyPad, (14 * density).toInt(), bodyPad, (16 * density).toInt())
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (14 * density).toInt())
        }
        val titleBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { promptRenameFolder(folderId) }
        }
        val titleTv = TextView(context).apply {
            text = folder.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val editGlyph = TextView(context).apply {
            text = "✎"
            setTextColor(Color.parseColor("#88FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding((8 * density).toInt(), (2 * density).toInt(), 0, 0)
        }
        titleBox.addView(titleTv)
        titleBox.addView(editGlyph)
        header.addView(titleBox, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(makeMetroCircleButton("+") { promptAddAppToFolder(folderId) })
        header.addView(makeGap(10))
        header.addView(makeMetroCircleButton("✕") { closeFolderOverlay() })
        body.addView(header)

        val maxW = (resources.displayMetrics.widthPixels * 0.86f).toInt().coerceAtMost((448 * density).toInt())
        val cols = if (maxW >= (340 * density)) 4 else 3
        val gapPx = (8 * density).toInt()
        val cellPx = ((maxW - bodyPad * 2 - gapPx * (cols - 1)) / cols.toFloat()).toInt().coerceIn((68 * density).toInt(), (98 * density).toInt())

        if (folder.packages.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = "文件夹为空 · 点击右上角 + 添加应用"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setPadding(0, (32 * density).toInt(), 0, (32 * density).toInt())
            }
            body.addView(emptyTv)
        } else {
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
            val grid = GridLayout(context).apply {
                columnCount = cols
                useDefaultMargins = false
            }
            val palette = config.palette()
            folder.packages.forEachIndexed { idx, pkg ->
                val entry = appMap[pkg] ?: return@forEachIndexed
                val tile = MetroTileView(context, entry.label).apply {
                    val cached = MetroIconProcessor.getCached(pkg)
                    val icon = if (cached != null) {
                        if (config.monochromeIcons) cached.monochrome else cached.frameless
                    } else {
                        iconCache.get(pkg)
                    }
                    setAppContent(icon, TileSize.MEDIUM)
                    val col = MetroColorExtractor.getCached(pkg) ?: palette[idx % palette.size]
                    applyStyle(config, col)
                    liveNotices[pkg]?.let { applyLiveNotice(it) }
                    if (icon == null) {
                        loadIconAndColorAsync(entry, col) { loadedIcon, extracted ->
                            updateAppIcon(loadedIcon)
                            if (config.autoIconColor) applyStyle(config, extracted)
                        }
                    }
                    // 错峰淡入微动效
                    alpha = 0f
                    scaleX = 0.90f
                    scaleY = 0.90f
                    animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setStartDelay((idx * 22L).coerceAtMost(180L))
                        .setDuration(190L)
                        .setInterpolator(DecelerateInterpolator(1.5f))
                        .start()

                    setOnClickListener {
                        closeFolderOverlay()
                        launchPackage(pkg)
                    }
                    setOnLongClickListener {
                        val cur = foldersMap[folderId] ?: return@setOnLongClickListener true
                        foldersMap[folderId] = cur.copy(packages = cur.packages.filter { it != pkg })
                        MetroConfig.saveFolders(context, foldersMap)
                        populateTiles()
                        openFolderOverlay(folderId)
                        Toast.makeText(context, "已从「${cur.title}」移出「${entry.label}」", Toast.LENGTH_SHORT).show()
                        true
                    }
                }
                val colIdx = idx % cols
                val lp = GridLayout.LayoutParams().apply {
                    width = cellPx
                    height = cellPx
                    setMargins(0, 0, if (colIdx < cols - 1) gapPx else 0, gapPx)
                }
                grid.addView(tile, lp)
            }
            scroll.addView(grid)
            body.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            val footerHint = TextView(context).apply {
                text = "长按磁贴可移出文件夹"
                gravity = Gravity.END
                setTextColor(Color.parseColor("#66FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setPadding(0, (6 * density).toInt(), 0, 0)
            }
            body.addView(footerHint)
        }

        card.addView(body)
        val cardLp = LayoutParams(maxW, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        folderOverlay.addView(card, cardLp)

        folderOverlay.visibility = View.VISIBLE
        folderOverlay.alpha = 0f
        card.scaleX = 0.93f
        card.scaleY = 0.93f
        folderOverlay.animate().alpha(1f).setDuration(160L).start()
        card.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
        notifyModalState()
    }

    private fun closeFolderOverlay(): Boolean {
        if (folderOverlay.visibility != View.VISIBLE) return false
        openFolderId = null
        folderOverlay.visibility = View.GONE
        folderOverlay.removeAllViews()
        notifyModalState()
        return true
    }

    private fun promptRenameFolder(folderId: String) {
        val folder = foldersMap[folderId] ?: return
        val input = EditText(context).apply {
            setText(folder.title)
            setSelection(folder.title.length)
            setTextColor(Color.WHITE)
            isSingleLine = true
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("重命名文件夹")
                .setView(input)
                .setPositiveButton("确定") { _, _ ->
                    val newName = input.text.toString().trim()
                    if (newName.isNotEmpty()) {
                        foldersMap[folderId] = folder.copy(title = newName)
                        MetroConfig.saveFolders(context, foldersMap)
                        populateTiles()
                        openFolderOverlay(folderId)
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun promptAddAppToFolder(folderId: String) {
        val folder = foldersMap[folderId] ?: return
        val available = installedApps.filter { !folder.packages.contains(it.packageName) }
        if (available.isEmpty()) return
        val names = available.map { it.label }.toTypedArray()
        val checked = BooleanArray(available.size)
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("添加应用到「${folder.title}」")
                .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton("添加") { _, _ ->
                    val added = available.filterIndexed { i, _ -> checked[i] }.map { it.packageName }
                    if (added.isNotEmpty()) {
                        foldersMap[folderId] = folder.copy(packages = (folder.packages + added).distinct())
                        MetroConfig.saveFolders(context, foldersMap)
                        populateTiles()
                        openFolderOverlay(folderId)
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun refreshDrawerListOrder() {
        val sorted = if (drawerSortByRecent) {
            installedApps.sortedByDescending { it.installTime }
        } else {
            installedApps
        }
        drawerAdapter.setItems(sorted)
        drawerAdapter.applyFilter(searchQuery)
    }

    private fun showGroupPickerForSelectedTile() {
        val pkg = selectedEditPkg ?: return
        val existingGroups = linkedSetOf<String>().apply {
            addAll(groupOrder)
            addAll(PinnedTile.PRESET_GROUPS)
            pinnedTiles.forEach { add(it.group) }
        }.toList()
        val labels = existingGroups.map { grp ->
            MetroConfig.loadGroupTitle(context, grp, grp)
        }.toTypedArray() + "＋ 新建自定义分组..."
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("移动到分组")
                .setItems(labels) { _, which ->
                    if (which >= existingGroups.size) {
                        promptNewCustomGroupForSelectedTile(pkg)
                    } else {
                        val targetGrp = existingGroups[which]
                        editSelectedTile { it.copy(group = targetGrp) }
                    }
                }
                .show()
        }
    }

    private fun promptNewCustomGroupForSelectedTile(pkg: String) {
        val input = EditText(context).apply {
            hint = "输入新分组名称..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            isSingleLine = true
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
        }
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("新建分组")
                .setView(input)
                .setPositiveButton("创建并移入") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        if (!groupOrder.contains(name)) {
                            groupOrder.add(name)
                            MetroConfig.saveGroupOrder(context, groupOrder)
                        }
                        if (selectedEditPkg == pkg) {
                            editSelectedTile { it.copy(group = name) }
                        }
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun shiftGroupOrder(groupKey: String, delta: Int) {
        val currentKeys = groupAnchorViews.keys.toMutableList()
        val idx = currentKeys.indexOf(groupKey)
        val target = idx + delta
        if (idx < 0 || target !in currentKeys.indices) return
        val moved = currentKeys.removeAt(idx)
        currentKeys.add(target, moved)
        groupOrder = currentKeys
        MetroConfig.saveGroupOrder(context, groupOrder)
        populateTiles()
    }

    private fun openSemanticZoom() {
        if (isActiveAnyWpOuterMode()) return
        clearEditSelection()
        semanticZoomOverlay.removeAllViews()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            val p = (20 * density).toInt()
            setPadding(p, (44 * density).toInt(), p, (28 * density).toInt())
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (18 * density).toInt())
        }
        val headerTv = TextView(context).apply {
            text = "分组总览"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        }
        topRow.addView(headerTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        topRow.addView(makeMetroCircleButton("✕") { closeSemanticZoom() })
        root.addView(topRow)

        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val currentGroups = groupAnchorViews.keys.toList()
        val palette = config.palette()
        val cardW = (168 * density).toInt()
        val cardH = (210 * density).toInt()

        currentGroups.forEachIndexed { gIdx, groupKey ->
            val displayTitle = MetroConfig.loadGroupTitle(context, groupKey, groupKey)
            val tilesInGroup = pinnedTiles.filter { it.group == groupKey }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#E6141F33"))
                    setStroke((1.2f * density).toInt().coerceAtLeast(1), Color.parseColor("#44FFFFFF"))
                }
                val p = (12 * density).toInt()
                setPadding(p, p, p, p)
                setOnClickListener {
                    closeSemanticZoom()
                    scrollToGroup(groupKey)
                }
            }

            // 缩略色块矩阵（模拟 Win8.1 语义缩放预览）
            val miniGrid = GridLayout(context).apply {
                columnCount = 4
                rowCount = 4
            }
            val miniCellPx = ((cardW - 24 * density - 12 * density) / 4f).toInt().coerceAtLeast((20 * density).toInt())
            val miniGap = (3 * density).toInt()
            tilesInGroup.take(12).forEachIndexed { tIdx, pin ->
                val v = View(context).apply {
                    val col = pin.customColor ?: palette[(gIdx + tIdx) % palette.size]
                    setBackgroundColor(col)
                }
                val lp = GridLayout.LayoutParams().apply {
                    width = miniCellPx
                    height = miniCellPx
                    setMargins(0, 0, miniGap, miniGap)
                }
                miniGrid.addView(v, lp)
            }
            card.addView(miniGrid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

            val nameTv = TextView(context).apply {
                text = displayTitle
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, (8 * density).toInt(), 0, (2 * density).toInt())
            }
            val countTv = TextView(context).apply {
                text = "${tilesInGroup.size} 个磁贴"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            card.addView(nameTv)
            card.addView(countTv)

            val moveRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, (6 * density).toInt(), 0, 0)
            }
            val makeShiftChip: (String, Int) -> TextView = { label, delta ->
                TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#24FFFFFF"))
                        setStroke(1, Color.parseColor("#44FFFFFF"))
                    }
                    setOnClickListener {
                        shiftGroupOrder(groupKey, delta)
                        openSemanticZoom()
                    }
                }
            }
            val chipSz = (28 * density).toInt()
            if (gIdx > 0) {
                moveRow.addView(makeShiftChip("←", -1), LinearLayout.LayoutParams(chipSz, chipSz))
            }
            if (gIdx < currentGroups.lastIndex) {
                moveRow.addView(
                    makeShiftChip("→", +1),
                    LinearLayout.LayoutParams(chipSz, chipSz).apply { marginStart = (6 * density).toInt() }
                )
            }
            card.addView(moveRow)

            val lp = LinearLayout.LayoutParams(cardW, cardH).apply {
                if (gIdx > 0) marginStart = (14 * density).toInt()
            }
            strip.addView(card, lp)
        }

        scroll.addView(strip)
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val tipTv = TextView(context).apply {
            text = "点击任意分组直达 · 点击 ← / → 调整分组顺序 · 双指捏合可随时呼出"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, (16 * density).toInt(), 0, 0)
        }
        root.addView(tipTv)

        semanticZoomOverlay.addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        semanticZoomOverlay.visibility = View.VISIBLE
        semanticZoomOverlay.alpha = 0f
        root.scaleX = 1.06f
        root.scaleY = 1.06f
        semanticZoomOverlay.animate().alpha(1f).setDuration(180L).start()
        root.animate().scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.5f)).start()
        notifyModalState()
    }

    private fun closeSemanticZoom(): Boolean {
        if (semanticZoomOverlay.visibility != View.VISIBLE) return false
        semanticZoomOverlay.visibility = View.GONE
        semanticZoomOverlay.removeAllViews()
        notifyModalState()
        return true
    }

    private fun scrollToGroup(groupKey: String) {
        val anchor = groupAnchorViews[groupKey] ?: return
        activeHScroll?.let { hs ->
            hs.smoothScrollTo(anchor.left.coerceAtLeast(0), 0)
            savedScrollX = anchor.left.coerceAtLeast(0)
            return
        }
        activeVScroll?.let { vs ->
            vs.smoothScrollTo(0, anchor.top.coerceAtLeast(0))
            savedScrollY = anchor.top.coerceAtLeast(0)
        }
    }

    private fun confirmResetLayout() {
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("确认恢复默认磁贴布局？")
                .setMessage("当前自定义的磁贴排序与分组将被重置为默认布局（建议先在 Charm Bar 使用「备份布局」保存）。")
                .setPositiveButton("确认重置") { _, _ ->
                    resetPinsToDefault()
                    Toast.makeText(context, "已恢复默认磁贴布局", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun showBackupRestoreDialog() {
        val items = arrayOf(
            "💾  备份布局到 OneUI Metro 目录（按时间命名）",
            "📂  从历史备份文件恢复布局",
            "📋  从剪贴板恢复布局 JSON（兼容分享导入）"
        )
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("备份与恢复磁贴布局")
                .setItems(items) { _, which ->
                    when (which) {
                        0 -> {
                            val json = MetroConfig.exportLayoutJson(context)
                            if (isPreviewMode) {
                                // 预览模式在模块自身进程，直接落盘到 backups 目录
                                val dir = context.getExternalFilesDir("backups") ?: java.io.File(context.filesDir, "backups")
                                if (!dir.exists()) dir.mkdirs()
                                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                val file = java.io.File(dir, "metro_layout_$ts.json")
                                val ok = runCatching { file.writeText(json, Charsets.UTF_8); true }.getOrDefault(false)
                                onLayoutBackupSaved(ok, file.name, file.absolutePath)
                            } else {
                                context.sendBroadcast(
                                    Intent(MetroConfig.ACTION_SAVE_LAYOUT_BACKUP)
                                        .setPackage(MetroConfig.MODULE_PACKAGE)
                                        .putExtra(MetroConfig.EXTRA_BACKUP_JSON, json)
                                )
                            }
                        }
                        1 -> {
                            if (isPreviewMode) {
                                val dir = context.getExternalFilesDir("backups") ?: java.io.File(context.filesDir, "backups")
                                val names = dir.listFiles { f -> f.isFile && f.name.endsWith(".json", ignoreCase = true) }
                                    ?.sortedByDescending { it.lastModified() }
                                    ?.take(20)
                                    ?.map { it.name }
                                    .orEmpty()
                                onLayoutBackupsListReceived(names, dir.absolutePath)
                            } else {
                                context.sendBroadcast(
                                    Intent(MetroConfig.ACTION_LIST_LAYOUT_BACKUPS)
                                        .setPackage(MetroConfig.MODULE_PACKAGE)
                                )
                            }
                        }
                        2 -> {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clipText.isBlank()) {
                                Toast.makeText(context, "剪贴板为空，请先复制备份 JSON", Toast.LENGTH_SHORT).show()
                            } else {
                                applyImportedLayoutJson(clipText, "剪贴板")
                            }
                        }
                    }
                }
                .show()
        }
    }

    fun onLayoutBackupSaved(ok: Boolean, fileName: String, fullPath: String) {
        if (ok) {
            Toast.makeText(context, "已备份至 Android/data/com.oneui.metro/files/backups/$fileName", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(context, "备份失败，请稍后重试（$fullPath）", Toast.LENGTH_SHORT).show()
        }
    }

    fun onLayoutBackupsListReceived(files: List<String>, dirPath: String) {
        if (files.isEmpty()) {
            Toast.makeText(context, "暂无历史备份文件（目录：$dirPath）", Toast.LENGTH_LONG).show()
            return
        }
        val labels = files.map { "📄  $it" }.toTypedArray()
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择要恢复的备份文件")
                .setItems(labels) { _, idx ->
                    val chosen = files.getOrNull(idx) ?: return@setItems
                    if (isPreviewMode) {
                        val file = java.io.File(dirPath, chosen)
                        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                        onLayoutBackupLoaded(content.isNotBlank(), chosen, content)
                    } else {
                        context.sendBroadcast(
                            Intent(MetroConfig.ACTION_LOAD_LAYOUT_BACKUP)
                                .setPackage(MetroConfig.MODULE_PACKAGE)
                                .putExtra(MetroConfig.EXTRA_BACKUP_FILENAME, chosen)
                        )
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    fun onLayoutBackupLoaded(ok: Boolean, fileName: String, json: String) {
        if (!ok || json.isBlank()) {
            Toast.makeText(context, "读取备份文件失败：$fileName", Toast.LENGTH_SHORT).show()
            return
        }
        applyImportedLayoutJson(json, fileName)
    }

    private fun applyImportedLayoutJson(jsonStr: String, sourceLabel: String) {
        if (MetroConfig.importLayoutJson(context, jsonStr)) {
            foldersMap = MetroConfig.loadFolders(context)
            contactTilesMap = MetroConfig.loadContactTiles(context)
            customNewsFeedsMap = MetroConfig.loadCustomNewsFeeds(context)
            groupOrder = MetroConfig.loadGroupOrder(context)
            reloadInstalledApps()
            Toast.makeText(context, "已从「$sourceLabel」恢复磁贴与文件夹布局！", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "恢复失败：「$sourceLabel」不是有效的 OneUI Metro 备份", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateWeatherViews() {
        val data = currentWeather
        if (data == null) {
            weatherCityView?.text = config.weatherCity
            weatherTempView?.text = "--°"
            weatherIconView?.setWeather(2, true)
            weatherDescView?.text = "点击刷新实时天气"
            return
        }
        weatherCityView?.text = data.city
        weatherTempView?.text = "${data.tempC}°"
        weatherIconView?.setWeather(data.wmoCode, data.isDay)
        val desc = WeatherFetcher.wmoToDescription(data.wmoCode)
        weatherDescView?.text = "$desc · ${data.todayHigh}°/${data.todayLow}°"
        val weatherPin = pinnedTiles.firstOrNull { it.packageName == "${PinnedTile.LIVE_PREFIX}weather" }
        val resolvedWeatherColor = when {
            weatherPin?.customColor != null -> weatherPin.customColor
            config.uniformSystemTileColor -> config.accentColor()
            else -> WeatherFetcher.wmoToMetroColor(data.wmoCode, data.isDay)
        }
        weatherTile?.applyStyle(config, resolvedWeatherColor)

        val fcRow = weatherForecastRow ?: return
        fcRow.removeAllViews()
        if (data.forecasts.isEmpty()) {
            val tv = TextView(context).apply {
                text = "${data.city} · $desc\n最高 ${data.todayHigh}°  最低 ${data.todayLow}°"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }
            fcRow.addView(tv, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }
        val miniIconSize = (26 * density).toInt()
        data.forecasts.take(3).forEach { day ->
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val dayTv = TextView(context).apply {
                text = day.dayLabel
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#D8E6FA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            val miniIcon = MetroWeatherIconView(context).apply {
                setWeather(day.wmoCode, true)
            }
            val tempTv = TextView(context).apply {
                text = "${day.maxTemp}° / ${day.minTemp}°"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            col.addView(dayTv)
            col.addView(
                miniIcon,
                LinearLayout.LayoutParams(miniIconSize, miniIconSize).apply {
                    topMargin = (4 * density).toInt()
                    bottomMargin = (4 * density).toInt()
                }
            )
            col.addView(tempTv)
            fcRow.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun updateMediaViews() {
        if (currentMediaState.title.isBlank()) {
            // 官方 Xbox Music 待机态：中央纯白大音符 + 左下角极简「音乐」+ 右下角保留快捷控制按钮
            mediaIdleGlyphView?.visibility = View.VISIBLE
            mediaTitleView?.text = "音乐"
            mediaArtistView?.visibility = View.GONE
            mediaPlayBtn?.text = "▶"
            mediaAlbumArtView?.visibility = View.GONE
            mediaScrimView?.visibility = View.GONE
        } else {
            mediaIdleGlyphView?.visibility = View.GONE
            mediaTitleView?.text = currentMediaState.title
            mediaArtistView?.apply {
                text = currentMediaState.artist.ifBlank { "正在播放" }
                visibility = View.VISIBLE
            }
            mediaPlayBtn?.text = if (currentMediaState.isPlaying) "❚❚" else "▶"
            val artBytes = currentMediaState.albumArtBytes
            val artHash = artBytes?.contentHashCode() ?: 0
            val bmp = if (artBytes == null || artBytes.isEmpty()) {
                cachedAlbumArtBitmap?.takeIf { !it.isRecycled }?.recycle()
                cachedAlbumArtBitmap = null
                cachedAlbumArtHash = 0
                null
            } else if (artHash == cachedAlbumArtHash && cachedAlbumArtBitmap?.isRecycled == false) {
                cachedAlbumArtBitmap
            } else {
                val decoded = MetroBitmapPool.decodeSampled(artBytes, 360, 360, opaque = true)
                if (decoded != null) {
                    cachedAlbumArtBitmap?.takeIf { !it.isRecycled && it !== decoded }?.recycle()
                    cachedAlbumArtBitmap = decoded
                    cachedAlbumArtHash = artHash
                }
                decoded
            }
            if (bmp != null) {
                mediaAlbumArtView?.setImageBitmap(bmp)
                mediaAlbumArtView?.visibility = View.VISIBLE
                mediaScrimView?.visibility = View.VISIBLE
            } else {
                mediaAlbumArtView?.setImageDrawable(null)
                mediaAlbumArtView?.visibility = View.GONE
                mediaScrimView?.visibility = View.GONE
            }
        }
    }

    private fun formatChineseLunarDate(now: Date): String = runCatching {
        val cc = ChineseCalendar(now)
        val monthIdx = cc.get(ChineseCalendar.MONTH)
        val isLeap = cc.get(ChineseCalendar.IS_LEAP_MONTH) != 0
        val day = cc.get(ChineseCalendar.DAY_OF_MONTH)
        val monthNames = arrayOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")
        val dayNames = arrayOf(
            "", "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
        )
        val mStr = (if (isLeap) "闰" else "") + monthNames.getOrElse(monthIdx) { "" } + "月"
        val dStr = dayNames.getOrElse(day) { "" }
        "$mStr$dStr"
    }.getOrDefault("")

    private var lastRenderedDayKey: String = ""

    /** 计算当日的中国传统农历节日、公历法定节日或 24 节气（覆盖 2000~2099 年） */
    private fun resolveChineseFestivalOrSolarTerm(date: Date): String = runCatching {
        val cal = Calendar.getInstance().apply { time = date }
        val year = cal.get(Calendar.YEAR)
        val gMonth = cal.get(Calendar.MONTH) + 1
        val gDay = cal.get(Calendar.DAY_OF_MONTH)

        // 1. 传统农历节日（优先）
        val cc = ChineseCalendar(date)
        val lMonth = cc.get(ChineseCalendar.MONTH) + 1
        val lDay = cc.get(ChineseCalendar.DAY_OF_MONTH)
        val isLeap = cc.get(ChineseCalendar.IS_LEAP_MONTH) != 0
        if (!isLeap) {
            val tomorrowCc = ChineseCalendar(Date(date.time + 86_400_000L))
            if (tomorrowCc.get(ChineseCalendar.MONTH) == 0 && tomorrowCc.get(ChineseCalendar.DAY_OF_MONTH) == 1) {
                return@runCatching "除夕"
            }
            when (lMonth * 100 + lDay) {
                101 -> return@runCatching "春节"
                115 -> return@runCatching "元宵节"
                505 -> return@runCatching "端午节"
                707 -> return@runCatching "七夕"
                715 -> return@runCatching "中元节"
                815 -> return@runCatching "中秋节"
                909 -> return@runCatching "重阳节"
                1208 -> return@runCatching "腊八节"
                1223 -> return@runCatching "小年"
            }
        }

        // 2. 公历主要节日
        when (gMonth * 100 + gDay) {
            101 -> return@runCatching "元旦"
            501 -> return@runCatching "劳动节"
            1001 -> return@runCatching "国庆节"
        }

        // 3. 24 节气（21 世纪经典天文近似表：C 常量 + 0.2422 * Y - leap）
        if (year in 2000..2099) {
            val y = year % 100
            val termNames = arrayOf(
                "小寒", "大寒", "立春", "雨水", "惊蛰", "春分",
                "清明", "谷雨", "立夏", "小满", "芒种", "夏至",
                "小暑", "大暑", "立秋", "处暑", "白露", "秋分",
                "寒露", "霜降", "立冬", "小雪", "大雪", "冬至"
            )
            val cTable = doubleArrayOf(
                5.4055, 20.12, 3.87, 18.73, 5.63, 20.646,
                4.81, 20.1, 5.52, 21.04, 5.678, 21.37,
                7.108, 22.83, 7.5, 23.13, 7.646, 23.042,
                8.318, 23.438, 7.438, 22.36, 7.18, 21.94
            )
            val idx1 = (gMonth - 1) * 2
            val idx2 = idx1 + 1
            val leapOffset = if (gMonth <= 2) (y - 1) / 4 else y / 4
            val d1 = (y * 0.2422 + cTable[idx1]).toInt() - leapOffset
            val d2 = (y * 0.2422 + cTable[idx2]).toInt() - leapOffset
            if (gDay == d1) return@runCatching termNames[idx1]
            if (gDay == d2) return@runCatching termNames[idx2]
        }
        ""
    }.getOrDefault("")

    private fun updateClockAndStats() {
        val now = Date()
        val locale = Locale.getDefault()
        // 跨午夜 00:00 自动刷新整屏日期与 4×4 微型月历今日高亮
        val todayKey = SimpleDateFormat("yyyyMMdd", Locale.US).format(now)
        if (lastRenderedDayKey.isNotEmpty() && lastRenderedDayKey != todayKey) {
            lastRenderedDayKey = todayKey
            post { populateTiles() }
            return
        }
        lastRenderedDayKey = todayKey

        // 分时段自动切换氛围壁纸（早晨曦 / 午琥珀 / 晚星环 / 深夜海）
        if (config.autoTimeWallpaper) {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val bucket = when (hour) {
                in 6..11 -> 0
                in 12..17 -> 1
                in 18..21 -> 2
                else -> 3
            }
            if (lastAutoBgHourBucket != bucket) {
                lastAutoBgHourBucket = bucket
                applyBackdrop()
            }
        }

        val lunarStr = formatChineseLunarDate(now)
        val festivalStr = resolveChineseFestivalOrSolarTerm(now)
        val lunarWithFest = buildString {
            if (lunarStr.isNotEmpty()) append("农历").append(lunarStr)
            if (festivalStr.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append(festivalStr)
            }
        }
        val lunarSuffix = if (lunarWithFest.isNotEmpty()) " · $lunarWithFest" else ""
        clockTextView?.text = SimpleDateFormat("HH:mm", locale).format(now)
        dateSubView?.text = "${SimpleDateFormat("M月d日 EEEE", locale).format(now)}$lunarSuffix"

        calDayTextView?.text = SimpleDateFormat("d", locale).format(now)
        val lunarTag = lunarWithFest
        val calFrontSub = if (lunarTag.isNotEmpty()) {
            "${SimpleDateFormat("M月 · EEEE", locale).format(now)}\n$lunarTag"
        } else {
            SimpleDateFormat("M月 · EEEE", locale).format(now)
        }
        calWeekTextView?.text = calFrontSub
        val nextEvent = currentCalendarEvents.firstOrNull()
        if (nextEvent != null) {
            val todayCal = Calendar.getInstance()
            val evCal = Calendar.getInstance().apply { timeInMillis = nextEvent.startMillis }
            val isToday = todayCal.get(Calendar.YEAR) == evCal.get(Calendar.YEAR) &&
                todayCal.get(Calendar.DAY_OF_YEAR) == evCal.get(Calendar.DAY_OF_YEAR)
            val timeStr = when {
                nextEvent.allDay && isToday -> "今日全天"
                nextEvent.allDay -> SimpleDateFormat("M/d 全天", locale).format(Date(nextEvent.startMillis))
                isToday -> SimpleDateFormat("HH:mm", locale).format(Date(nextEvent.startMillis))
                else -> SimpleDateFormat("M/d HH:mm", locale).format(Date(nextEvent.startMillis))
            }
            val lunarBackSuffix = if (lunarTag.isNotEmpty()) "  ·  $lunarTag" else ""
            val locSuffix = if (nextEvent.location.isNotBlank()) "\n地点：${nextEvent.location}" else ""
            calTile?.setBackLiveContent(nextEvent.title, "$timeStr$lunarBackSuffix$locSuffix")
            calEventLineView?.apply {
                text = "▸ $timeStr ${nextEvent.title}"
                visibility = View.VISIBLE
            }
        } else {
            calTile?.setBackLiveContent(
                SimpleDateFormat("yyyy年M月", locale).format(now),
                "今天 · ${SimpleDateFormat("M月d日 EEEE", locale).format(now)}" + if (lunarTag.isNotEmpty()) "\n$lunarTag" else ""
            )
            calEventLineView?.visibility = View.GONE
        }

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        batteryTextView?.text = if (level >= 0) "$level%" else "--%"
        syncPetEnvironments()

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val availGb = String.format(Locale.US, "%.1f GB", memInfo.availMem / (1024f * 1024f * 1024f))
        val totalGb = String.format(Locale.US, "%.1f GB", memInfo.totalMem / (1024f * 1024f * 1024f))
        batteryTile?.setBackLiveContent("实时内存", "可用 $availGb\n总计 $totalGb")

        updateNextAlarmTile(now, locale)
    }

    private fun updateNextAlarmTile(now: Date, locale: Locale) {
        val tile = alarmTile ?: return
        val nextClock = runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.nextAlarmClock
        }.getOrNull()

        val alarmCreatorPkg = runCatching { nextClock?.showIntent?.creatorPackage.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        val isNonAlarmScheduler = alarmCreatorPkg.contains("routines") ||
            alarmCreatorPkg.contains("calendar") ||
            alarmCreatorPkg.contains("reminder") ||
            alarmCreatorPkg.contains("digitalwellbeing")
        val triggerMillis = if (isNonAlarmScheduler) 0L else (nextClock?.triggerTime ?: 0L)
        val hasAlarm = triggerMillis > now.time

        if (!hasAlarm) {
            alarmDotView?.visibility = View.GONE
            alarmStatusView?.visibility = View.GONE
            if (alarmTileSize == TileSize.SMALL) {
                (alarmGlyphView?.layoutParams as? LayoutParams)?.let { lp ->
                    if (lp.bottomMargin != 0) {
                        lp.bottomMargin = 0
                        alarmGlyphView?.layoutParams = lp
                    }
                }
            }
            if (findNoticeForSystemTile("${PinnedTile.SYS_PREFIX}alarm") == null) {
                tile.clearBackLiveContent()
            }
            return
        }

        val triggerDate = Date(triggerMillis)
        val hhmm = SimpleDateFormat("HH:mm", locale).format(triggerDate)
        val nowCal = Calendar.getInstance().apply { time = now }
        val alarmCal = Calendar.getInstance().apply { time = triggerDate }
        val dayDiff = run {
            val c1 = (nowCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val c2 = (alarmCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            ((c2.timeInMillis - c1.timeInMillis) / (24L * 3600L * 1000L)).toInt()
        }
        val dayLabel = when (dayDiff) {
            0 -> "今天"
            1 -> "明天"
            in 2..6 -> SimpleDateFormat("E", locale).format(triggerDate)
            else -> SimpleDateFormat("M/d", locale).format(triggerDate)
        }

        if (alarmTileSize == TileSize.SMALL) {
            alarmDotView?.visibility = View.VISIBLE
            alarmStatusView?.apply {
                text = hhmm
                visibility = View.VISIBLE
            }
            (alarmGlyphView?.layoutParams as? LayoutParams)?.let { lp ->
                val targetMargin = (9 * density).toInt()
                if (lp.bottomMargin != targetMargin) {
                    lp.bottomMargin = targetMargin
                    alarmGlyphView?.layoutParams = lp
                }
            }
        } else {
            alarmStatusView?.apply {
                text = "$dayLabel $hhmm"
                visibility = View.VISIBLE
            }
            if (findNoticeForSystemTile("${PinnedTile.SYS_PREFIX}alarm") == null) {
                val remainMin = ((triggerMillis - now.time) / 60_000L).coerceAtLeast(0L)
                val days = remainMin / (24 * 60)
                val hours = (remainMin % (24 * 60)) / 60
                val mins = remainMin % 60
                val countdown = when {
                    days > 0 -> "${days}天${hours}小时后响铃"
                    hours > 0 && mins > 0 -> "${hours}小时${mins}分钟后响铃"
                    hours > 0 -> "${hours}小时后响铃"
                    mins > 0 -> "${mins}分钟后响铃"
                    else -> "即将响铃"
                }
                tile.setBackLiveContent("下一次闹钟", "$dayLabel $hhmm\n$countdown")
            }
        }
    }

    fun playEntranceAnimation() {
        if (!config.entranceAnimEnabled || isPreviewMode || allRenderedTiles.isEmpty()) return
        val offset = 46 * density
        allRenderedTiles.take(20).forEachIndexed { idx, tile ->
            tile.animate().cancel()
            tile.alpha = 0f
            tile.translationX = offset
            tile.animate()
                .alpha(1f)
                .translationX(0f)
                .setStartDelay((idx * 18L).coerceAtMost(280L))
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
        }
    }

    private fun launchPackage(pkg: String, sourceView: View? = tileByPackage[pkg]) {
        launchPackageIfInstalled(pkg, sourceView)
    }

    private fun launchPackageIfInstalled(pkg: String, sourceView: View? = tileByPackage[pkg]): Boolean {
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent != null) {
                recordLaunchSource(pkg, sourceView)
                startActivityFromTile(intent, sourceView)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    /**
     * 供 OneUiTransitionHook 在应用退出（手势上滑/Home/侧滑返回）时查询对应的可见 Metro 磁贴。
     * 返回非空 View 时，One UI 原生 120Hz 物理弹簧引擎会把应用窗口精准缩回该磁贴的精确矩形坐标。
     */
    fun findClosingTileView(packageName: String?): View? {
        if (visibility != View.VISIBLE || !isAttachedToWindow || isPreviewMode) return null
        if (hasAnyModalOpen()) return null
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return null

        val candidate: View? = resolveClosingCandidate(pkg)
        if (candidate == null || !isTileVisibleOnScreen(candidate)) return null

        candidate.setTag(METRO_CLOSING_TARGET_TAG_KEY, true)
        lastNativeCloseMatchTimeMs = SystemClock.uptimeMillis()
        return candidate
    }

    private fun resolveClosingCandidate(pkg: String): View? {
        // 1. 直接包名命中桌面磁贴
        tileByPackage[pkg]?.let { return it }

        // 2. 内置系统 / 动态磁贴反向映射（电话/短信/相机/浏览器/相册/日历/天气/人脉/时钟/设置等）
        nativePkgToBuiltinTileId[pkg]?.let { builtinId ->
            tileByPackage[builtinId]?.let { return it }
        }
        sysNoticeAliases[pkg]?.let { sysId ->
            tileByPackage[sysId]?.let { return it }
        }

        // 3. 音乐动态磁贴：匹配当前播放或最近播放的音乐包名
        val activeMusicPkg = currentMediaState.packageName.ifBlank { MetroConfig.loadLastMusicPackage(context) }
        if (pkg == activeMusicPkg || pkg in setOf(
                "com.sec.android.app.music",
                "com.netease.cloudmusic",
                "com.tencent.qqmusic",
                "com.kugou.android",
                "com.kuwo.player",
                "com.spotify.music",
                "com.apple.android.music",
                "com.google.android.apps.youtube.music"
            )
        ) {
            tileByPackage["${PinnedTile.LIVE_PREFIX}music"]?.let { return it }
        }

        // 4. 浏览器兜底映射到系统浏览器磁贴
        if (pkg in setOf("com.android.chrome", "com.microsoft.emmx", "org.mozilla.firefox", "com.sec.android.app.sbrowser")) {
            tileByPackage["${PinnedTile.SYS_PREFIX}browser"]?.let { return it }
        }

        // 5. 磁贴文件夹：如果该应用（或其对应的内置 ID）位于某个桌面文件夹中，精准缩回该文件夹磁贴
        val builtinAlias = nativePkgToBuiltinTileId[pkg] ?: sysNoticeAliases[pkg]
        for ((folderId, folderData) in foldersMap) {
            if (pkg in folderData.packages || (builtinAlias != null && builtinAlias in folderData.packages)) {
                tileByPackage["${PinnedTile.FOLDER_PREFIX}$folderId"]?.let { return it }
            }
        }

        // 6. 最近一次从桌面磁贴启动的源视图兜底（覆盖动态跳转的资讯/联系/自定义意图）
        if (SystemClock.uptimeMillis() - lastLaunchedTimeMs < 30 * 60 * 1000L) {
            val recentView = lastLaunchedTileView?.get()
            if (recentView != null && (lastLaunchedPkg == null || lastLaunchedPkg == pkg)) {
                return recentView
            }
        }

        return null
    }

    private fun isTileVisibleOnScreen(view: View): Boolean {
        if (!view.isAttachedToWindow || view.visibility != View.VISIBLE) return false
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return false
        val visibleRect = Rect()
        if (!view.getGlobalVisibleRect(visibleRect)) return false
        val visibleArea = visibleRect.width().toLong() * visibleRect.height().toLong()
        val totalArea = w.toLong() * h.toLong()
        // 至少 35% 处于屏幕可见区域内才缩回，防止窗口飞向已滚出视野的屏幕外区域
        return totalArea > 0L && visibleArea * 100L >= totalArea * 35L
    }

    /** 若刚刚触发了原生缩回磁贴归位动画，消费标记并返回 true，让 onResume 跳过整屏飞入动画避免错位 */
    fun consumeRecentNativeCloseMatch(): Boolean {
        val recent = SystemClock.uptimeMillis() - lastNativeCloseMatchTimeMs < 1500L
        if (recent) {
            lastNativeCloseMatchTimeMs = 0L
        }
        return recent
    }

    /** 窗口缩回落定瞬间的极轻微物理承接微弹 */
    fun playTileLandingBounce(tileView: View) {
        if (!tileView.isAttachedToWindow) return
        tileView.postDelayed({
            if (!tileView.isAttachedToWindow) return@postDelayed
            tileView.animate().cancel()
            tileView.animate()
                .scaleX(0.965f)
                .scaleY(0.965f)
                .setDuration(70L)
                .withEndAction {
                    if (!tileView.isAttachedToWindow) return@withEndAction
                    tileView.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(140L)
                        .setInterpolator(DecelerateInterpolator(2f))
                        .start()
                }
                .start()
        }, 210L)
    }

    private fun openModuleSettings() {
        launchPackage(MetroConfig.MODULE_PACKAGE)
    }

    private fun openNotificationAccessSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun updateConfig(newConfig: MetroConfig) {
        val needRebuild = config.horizontalOnWide != newConfig.horizontalOnWide ||
            config.autoIconColor != newConfig.autoIconColor ||
            config.monochromeIcons != newConfig.monochromeIcons ||
            config.uniformSystemTileColor != newConfig.uniformSystemTileColor ||
            config.accentColorIndex != newConfig.accentColorIndex ||
            config.outerStyle != newConfig.outerStyle ||
            config.wp8BlackGutterMask != newConfig.wp8BlackGutterMask ||
            config.appearance != newConfig.appearance
        val flipTurnedOff = config.liveFlipEnabled && !newConfig.liveFlipEnabled
        val flipTurnedOn = !config.liveFlipEnabled && newConfig.liveFlipEnabled
        config = newConfig
        flexClockOverlay?.setFeatureEnabled(config.flexDeskClockEnabled)
        flexClockOverlay?.setShowAlbumEnabled(config.flexDeskShowAlbum)
        if (flipTurnedOff) {
            handler.removeCallbacks(flipRunnable)
            handler.removeCallbacks(peopleFlipRunnable)
            handler.removeCallbacks(photosAdvanceRunnable)
        } else if (flipTurnedOn && isActive) {
            handler.removeCallbacks(flipRunnable)
            handler.removeCallbacks(peopleFlipRunnable)
            handler.removeCallbacks(photosAdvanceRunnable)
            handler.postDelayed(flipRunnable, 3_200L)
            handler.postDelayed(peopleFlipRunnable, 1_800L)
            handler.postDelayed(photosAdvanceRunnable, 4_500L)
        }
        refreshUserBadge()
        applyBackdrop()
        if (needRebuild) {
            populateTiles()
        } else {
            val palette = config.palette()
            var cursor = 0
            allRenderedTiles.forEach { tile ->
                val pkg = tileByPackage.entries.firstOrNull { it.value === tile }?.key
                val pin = pkg?.let { p -> pinnedTiles.firstOrNull { it.packageName == p } }
                val sysSpec = pkg?.let { systemTileSpecs[it] }
                val liveSpec = pkg?.let { liveCardSpecs[it] }
                val fallback = palette[cursor++ % palette.size]
                val color = when {
                    pin?.customColor != null -> pin.customColor
                    tile === weatherTile -> if (config.uniformSystemTileColor) {
                        config.accentColor()
                    } else {
                        currentWeather?.let { WeatherFetcher.wmoToMetroColor(it.wmoCode, it.isDay) }
                            ?: (liveSpec?.defaultColor ?: fallback)
                    }
                    sysSpec != null -> when {
                        sysSpec.optionalQuickAction -> sysSpec.defaultColor
                        config.uniformSystemTileColor -> config.accentColor()
                        else -> sysSpec.defaultColor
                    }
                    liveSpec != null -> if (config.uniformSystemTileColor) config.accentColor() else liveSpec.defaultColor
                    pkg != null && config.autoIconColor -> MetroColorExtractor.getCached(pkg) ?: fallback
                    else -> fallback
                }
                tile.setForceOpaque(pin?.forceOpaque == true)
                tile.applyStyle(config, color)
                if (flipTurnedOff) tile.resetToFront()
            }
        }
        drawerAdapter.notifyDataSetChanged()
        requestLayout()
    }

    /** 进入 90° 悬停模式时彻底冻结底层桌面全部动画、定时器与小组件监听，避免被遮挡的底层继续 120Hz 空转耗电 */
    private fun suspendDesktopForFlex(suspend: Boolean) {
        if (suspend) {
            handler.removeCallbacks(flipRunnable)
            handler.removeCallbacks(peopleFlipRunnable)
            handler.removeCallbacks(photosAdvanceRunnable)
            newsTileView?.setActive(false)
            customNewsViewsMap.values.forEach { it.setActive(false) }
            customAlbumViewsMap.values.forEach { it.setActive(false) }
            petTileViewsMap.values.forEach { it.setActive(false) }
            widgetHostManager?.setListening(false)
            photosTileView?.pauseAnimations()
            allRenderedTiles.forEach { it.cancelAllAnimations() }
            rootCol.visibility = View.INVISIBLE
        } else {
            rootCol.visibility = View.VISIBLE
            if (isActive) {
                newsTileView?.setActive(true)
                customNewsViewsMap.values.forEach { it.setActive(true) }
                customAlbumViewsMap.values.forEach { it.setActive(true) }
                petTileViewsMap.values.forEach { it.setActive(true) }
                widgetHostManager?.setListening(true)
                if (config.liveFlipEnabled) {
                    handler.removeCallbacks(flipRunnable)
                    handler.removeCallbacks(peopleFlipRunnable)
                    handler.removeCallbacks(photosAdvanceRunnable)
                    handler.postDelayed(flipRunnable, 3_200L)
                    handler.postDelayed(peopleFlipRunnable, 1_800L)
                    handler.postDelayed(photosAdvanceRunnable, 4_500L)
                }
            }
        }
    }

    fun setActive(active: Boolean) {
        if (isActive == active) return
        isActive = active
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(flipRunnable)
        handler.removeCallbacks(peopleFlipRunnable)
        handler.removeCallbacks(photosAdvanceRunnable)
        handler.removeCallbacks(blankLongPressRunnable)
        newsTileView?.setActive(active)
        customNewsViewsMap.values.forEach { it.setActive(active) }
        customAlbumViewsMap.values.forEach { it.setActive(active) }
        petTileViewsMap.values.forEach { it.setActive(active) }
        flexClockOverlay?.setDesktopActive(active)
        widgetHostManager?.setListening(active)
        if (!active) {
            photosTileView?.pauseAnimations()
            allRenderedTiles.forEach { it.cancelAllAnimations() }
        } else {
            syncPinnedShortcutsFromSystem(autoAddNew = true)
            handler.post(clockRunnable)
            if (flexClockOverlay?.isFlexVisible() == true) {
                suspendDesktopForFlex(true)
            } else if (config.liveFlipEnabled) {
                handler.postDelayed(flipRunnable, 3_200L)
                handler.postDelayed(peopleFlipRunnable, 1_800L)
                handler.postDelayed(photosAdvanceRunnable, 4_500L)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
        applySystemBarPadding(rootWindowInsets)
        if (!isPreviewMode && !launcherAppsCallbackRegistered) {
            runCatching {
                val la = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                la?.registerCallback(launcherAppsCallback, handler)
                launcherAppsCallbackRegistered = true
            }
        }
        if (!isPreviewMode && !wallpaperChangedReceiverRegistered) {
            runCatching {
                @Suppress("DEPRECATION")
                val filter = IntentFilter(Intent.ACTION_WALLPAPER_CHANGED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(wallpaperChangedReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    context.registerReceiver(wallpaperChangedReceiver, filter)
                }
                wallpaperChangedReceiverRegistered = true
            }
        }
        setActive(true)
        if (!isPreviewMode) {
            requestSystemDesktopWallpaperAsync(force = false)
            checkDesktopUpdateSilently()
        }
    }

    private fun applyUpdateBadgeStyle(tv: TextView?, darkFg: Boolean) {
        tv ?: return
        tv.setTextColor(if (darkFg) Color.parseColor("#0369A1") else Color.parseColor("#E0F2FE"))
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * density
            setColor(if (darkFg) Color.parseColor("#180284C7") else Color.parseColor("#280EA5E9"))
            setStroke(
                (1f * density).toInt().coerceAtLeast(1),
                if (darkFg) Color.parseColor("#550284C7") else Color.parseColor("#6638BDF8")
            )
        }
    }

    private fun updateBottomUpdateBadges() {
        val info = availableUpdateRelease
        val hasUpdate = info != null
        bottomCharmRedDot?.visibility = if (hasUpdate) View.VISIBLE else View.GONE
        if (::charmBar.isInitialized) {
            charmBar.setHasUpdate(hasUpdate, info?.tagName)
        }
        if (info == null) {
            bottomUpdateBadge?.visibility = View.GONE
            wpBottomUpdateBadge?.visibility = View.GONE
            return
        }
        bottomUpdateBadge?.let {
            it.text = "↑ 发现新版本 ${info.tagName}"
            it.visibility = View.VISIBLE
        }
        wpBottomUpdateBadge?.let {
            it.text = "↑ ${info.tagName}"
            it.visibility = View.VISIBLE
        }
    }

    private fun checkDesktopUpdateManual() {
        val appCtx = context.applicationContext ?: context
        val curVer = UpdateChecker.getCurrentVersionName(appCtx, MetroConfig.MODULE_PACKAGE)
        Toast.makeText(context, "正在检查新版本...", Toast.LENGTH_SHORT).show()
        Thread {
            val info = runCatching { UpdateChecker.fetchLatestRelease() }.getOrNull()
            runCatching { UpdateChecker.markDesktopCheckedNow(appCtx) }
            if (info != null) {
                runCatching { UpdateChecker.saveCachedRelease(appCtx, info) }
            }
            handler.post {
                if (info == null) {
                    Toast.makeText(context, "暂时无法连接 GitHub，请稍后重试", Toast.LENGTH_SHORT).show()
                    return@post
                }
                if (UpdateChecker.isNewerVersion(info.versionName, curVer)) {
                    availableUpdateRelease = info
                    updateBottomUpdateBadges()
                    showDesktopUpdateDialog()
                } else {
                    availableUpdateRelease = null
                    updateBottomUpdateBadges()
                    Toast.makeText(context, "当前 v$curVer 已是最新版本", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun checkDesktopUpdateSilently() {
        val appCtx = context.applicationContext ?: context
        val curVer = UpdateChecker.getCurrentVersionName(appCtx, MetroConfig.MODULE_PACKAGE)
        // 1. 先检查本地缓存，若已有未忽略的新版本立刻亮起底部文字标签
        UpdateChecker.loadCachedRelease(appCtx)?.let { cached ->
            if (UpdateChecker.isNewerVersion(cached.versionName, curVer) &&
                !UpdateChecker.isVersionIgnored(appCtx, cached.versionName)
            ) {
                availableUpdateRelease = cached
                updateBottomUpdateBadges()
            } else {
                availableUpdateRelease = null
                updateBottomUpdateBadges()
            }
        }
        // 2. 严格遵循 6 小时冷却，零后台常驻耗电
        if (!UpdateChecker.shouldRunDesktopCheck(appCtx) || desktopUpdateChecking) return
        desktopUpdateChecking = true
        Thread {
            val info = runCatching { UpdateChecker.fetchLatestRelease() }.getOrNull()
            runCatching { UpdateChecker.markDesktopCheckedNow(appCtx) }
            if (info != null) {
                runCatching { UpdateChecker.saveCachedRelease(appCtx, info) }
            }
            handler.post {
                desktopUpdateChecking = false
                if (info != null &&
                    UpdateChecker.isNewerVersion(info.versionName, curVer) &&
                    !UpdateChecker.isVersionIgnored(appCtx, info.versionName)
                ) {
                    availableUpdateRelease = info
                } else if (info != null) {
                    availableUpdateRelease = null
                }
                updateBottomUpdateBadges()
            }
        }.start()
    }

    private fun showDesktopUpdateDialog() {
        val info = availableUpdateRelease ?: return
        val appCtx = context.applicationContext ?: context
        val curVer = UpdateChecker.getCurrentVersionName(appCtx, MetroConfig.MODULE_PACKAGE)
        val notes = info.releaseNotes.ifBlank { "前往发布页查看更新详情并下载安装包。" }.take(1200)
        runCatching {
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("发现新版本 ${info.tagName}（当前 v$curVer）")
                .setMessage(notes)
                .setPositiveButton("直接下载安装包") { _, _ ->
                    val url = info.apkDownloadUrl ?: info.htmlUrl
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
                .setNeutralButton("忽略此版本") { _, _ ->
                    UpdateChecker.ignoreVersion(appCtx, info.versionName)
                    availableUpdateRelease = null
                    updateBottomUpdateBadges()
                }
                .setNegativeButton("稍后再说", null)
                .show()
        }
    }

    override fun onDetachedFromWindow() {
        if (launcherAppsCallbackRegistered) {
            runCatching {
                val la = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                la?.unregisterCallback(launcherAppsCallback)
            }
            launcherAppsCallbackRegistered = false
        }
        if (wallpaperChangedReceiverRegistered) {
            runCatching { context.unregisterReceiver(wallpaperChangedReceiver) }
            wallpaperChangedReceiverRegistered = false
        }
        setActive(false)
        super.onDetachedFromWindow()
    }

    private inner class AppDrawerAdapter : BaseAdapter() {
        private var allItems: List<AppEntry> = emptyList()
        private var rows: List<DrawerRow> = emptyList()

        fun setItems(items: List<AppEntry>) {
            allItems = items
            rebuildRows(items.filter { !hiddenPackages.contains(it.packageName) })
        }

        fun applyFilter(query: String) {
            if (query.trim() == "///") {
                searchQuery = ""
                handler.post {
                    closeAppDrawer()
                    showHiddenAppsVaultDialog()
                }
                return
            }
            val visibleAll = allItems.filter { !hiddenPackages.contains(it.packageName) }
            val base = if (drawerFilterPinnedOnly) {
                visibleAll.filter { isAppPinnedOnStart(it.packageName) }
            } else {
                visibleAll
            }
            val filtered = if (query.isBlank()) {
                base
            } else {
                val q = query.lowercase(Locale.getDefault())
                base.filter {
                    it.label.lowercase(Locale.getDefault()).contains(q) ||
                        it.pinyinKey.contains(q) ||
                        it.initialsKey.contains(q) ||
                        it.packageName.lowercase(Locale.getDefault()).contains(q)
                }
            }
            rebuildRows(filtered)
        }

        private fun rebuildRows(items: List<AppEntry>) {
            val cols = computeDrawerColumns()
            val out = mutableListOf<DrawerRow>()
            if (drawerSortByRecent) {
                items.chunked(cols).forEach { chunk ->
                    out.add(DrawerRow.AppRow(chunk, cols))
                }
            } else {
                var idx = 0
                while (idx < items.size) {
                    val sec = items[idx].sectionKey
                    out.add(DrawerRow.Header(sec))
                    val secItems = mutableListOf<AppEntry>()
                    while (idx < items.size && items[idx].sectionKey == sec) {
                        secItems.add(items[idx])
                        idx++
                    }
                    secItems.chunked(cols).forEach { chunk ->
                        out.add(DrawerRow.AppRow(chunk, cols))
                    }
                }
            }
            rows = out
            notifyDataSetChanged()
        }

        fun availableSections(): Set<String> = rows.mapNotNull { (it as? DrawerRow.Header)?.letter }.toSet()

        fun findHeaderPosition(letter: String): Int =
            rows.indexOfFirst { it is DrawerRow.Header && it.letter == letter }

        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): DrawerRow = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is DrawerRow.Header -> 0
            is DrawerRow.AppRow -> 1
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            return when (val item = rows[position]) {
                is DrawerRow.Header -> bindHeaderView(item, convertView)
                is DrawerRow.AppRow -> bindAppRowView(item, position, convertView)
            }
        }

        private fun bindHeaderView(header: DrawerRow.Header, convertView: View?): View {
            val isWp = isActiveAnyWpOuterMode()
            if (isWp) {
                // 1:1 复刻 Windows Phone 7.5 / 8.1：44dp 主题色 2dp 线框正方形 + 左下角主题色细体小写字母
                val wrap = FrameLayout(context).apply {
                    setPadding(0, (14 * density).toInt(), 0, (10 * density).toInt())
                }
                val sqSize = (44 * density).toInt()
                val accent = config.accentColor()
                val box = TextView(context).apply {
                    text = if (header.letter != "#") header.letter.lowercase(Locale.US) else "#"
                    gravity = Gravity.BOTTOM or Gravity.START
                    setPadding((7 * density).toInt(), 0, 0, (4 * density).toInt())
                    setTextColor(accent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        setColor(Color.TRANSPARENT)
                        setStroke((2 * density).toInt().coerceAtLeast(2), accent)
                    }
                }
                wrap.addView(box, LayoutParams(sqSize, sqSize, Gravity.START))
                wrap.setOnClickListener { openJumpList() }
                return wrap
            }

            val row: LinearLayout
            val tv: TextView
            val reusable = convertView as? LinearLayout
            if (reusable != null && reusable.tag is TextView) {
                row = reusable
                tv = reusable.tag as TextView
            } else {
                row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (16 * density).toInt(), 0, (6 * density).toInt())
                }
                tv = TextView(context).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                    typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                    setPadding(0, 0, (10 * density).toInt(), 0)
                }
                val hairline = View(context).apply {
                    setBackgroundColor(Color.parseColor("#24FFFFFF"))
                }
                row.addView(tv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                row.addView(hairline, LinearLayout.LayoutParams(0, 1, 1f))
                row.tag = tv
            }
            tv.text = header.letter
            tv.setTextColor(config.accentColor())
            row.setOnClickListener { openJumpList() }
            return row
        }

        private fun bindAppRowView(appRow: DrawerRow.AppRow, rowPos: Int, convertView: View?): View {
            val cols = appRow.columns
            val isMultiCol = cols > 1
            val gapPx = (14 * density).toInt()
            val vGapPx = (if (isMultiCol) 6 else 4) * density

            val rowContainer: LinearLayout
            val holders: MutableList<ViewHolder>
            val cachedTag = convertView?.tag as? RowViewHolder
            if (convertView != null && cachedTag != null && cachedTag.columns == cols) {
                rowContainer = convertView as LinearLayout
                holders = cachedTag.holders
            } else {
                rowContainer = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (vGapPx / 2f).toInt(), 0, (vGapPx / 2f).toInt())
                }
                holders = mutableListOf()
                for (c in 0 until cols) {
                    val cellHolder = createAppCellHolder(isMultiCol)
                    holders.add(cellHolder)
                    val lp = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c < cols - 1) marginEnd = gapPx
                    }
                    rowContainer.addView(cellHolder.root, lp)
                }
                rowContainer.tag = RowViewHolder(cols, holders)
            }

            val palette = config.palette()
            for (c in 0 until cols) {
                val holder = holders[c]
                val entry = appRow.entries.getOrNull(c)
                if (entry == null) {
                    holder.root.visibility = View.INVISIBLE
                    holder.boundPackage = ""
                    continue
                }
                holder.root.visibility = View.VISIBLE
                val isWp = isActiveAnyWpOuterMode()
                val fallbackColor = palette[(rowPos * cols + c) % palette.size]
                val boxColor = when {
                    isWp -> config.accentColor()
                    config.autoIconColor -> MetroColorExtractor.getCached(entry.packageName) ?: fallbackColor
                    else -> fallbackColor
                }
                holder.boundPackage = entry.packageName
                holder.labelTv.text = entry.label
                holder.labelTv.setTextColor(if (isLightAppearance()) Color.parseColor("#111827") else Color.WHITE)
                holder.labelTv.setTextSize(
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        isWp -> 20f
                        isMultiCol -> 14f
                        else -> 15f
                    }
                )
                val targetIconSz = ((if (isWp) 44 else 36) * density).toInt()
                val iconLp = holder.iconBox.layoutParams
                if (iconLp != null && (iconLp.width != targetIconSz || iconLp.height != targetIconSz)) {
                    iconLp.width = targetIconSz
                    iconLp.height = targetIconSz
                    holder.iconBox.layoutParams = iconLp
                }
                holder.iconBox.background = GradientDrawable().apply {
                    cornerRadius = if (isWp) 0f else config.cornerRadiusDp * density
                    setColor(boxColor)
                }

                val processed = MetroIconProcessor.getCached(entry.packageName)
                val cachedIcon = when {
                    processed != null -> if (config.monochromeIcons) processed.monochrome else processed.frameless
                    else -> iconCache.get(entry.packageName)
                }
                holder.iconIv.setImageDrawable(cachedIcon)
                if (cachedIcon == null) {
                    loadIconAndColorAsync(entry, fallbackColor) { icon, extracted ->
                        if (holder.boundPackage == entry.packageName) {
                            holder.iconIv.setImageDrawable(icon)
                            if (!isWp && config.autoIconColor) {
                                holder.iconBox.background = GradientDrawable().apply {
                                    cornerRadius = config.cornerRadiusDp * density
                                    setColor(extracted)
                                }
                            }
                        }
                    }
                }

                // 纯正 Win8.1 / WP 无框极简：不摆满屏方框按钮，已固定应用（含内置系统/动态磁贴）仅显示克制的主题色小勾
                val isPinned = isAppPinnedOnStart(entry.packageName)
                if (isPinned && !isWp) {
                    holder.pinBtn.visibility = View.VISIBLE
                    holder.pinBtn.text = "✓"
                    holder.pinBtn.setTextColor(config.accentColor())
                } else {
                    holder.pinBtn.visibility = View.GONE
                }
                holder.pinBtn.setOnClickListener { togglePinFromDrawer(entry) }

                holder.root.setOnClickListener {
                    closeAppDrawer()
                    launchPackage(entry.packageName)
                }
                holder.root.setOnLongClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    if (isWp) {
                        showWp7AppContextMenu(entry)
                    } else {
                        togglePinFromDrawer(entry)
                    }
                    true
                }
            }
            return rowContainer
        }

        private fun createAppCellHolder(isMultiCol: Boolean): ViewHolder {
            val iconSize = (36 * density).toInt()
            val vPad = (if (isMultiCol) 7 else 6) * density
            val cellView = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, vPad.toInt(), (4 * density).toInt(), vPad.toInt())
            }
            val iconBox = FrameLayout(context)
            val iconIv = ImageView(context).apply {
                val p = (5 * density).toInt()
                setPadding(p, p, p, p)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            iconBox.addView(iconIv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

            val labelTv = TextView(context).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isMultiCol) 14f else 15f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding((12 * density).toInt(), 0, (6 * density).toInt(), 0)
            }

            val pinBtn = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding((6 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
            }

            cellView.addView(iconBox, LinearLayout.LayoutParams(iconSize, iconSize))
            cellView.addView(labelTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            cellView.addView(pinBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            return ViewHolder(cellView, iconBox, iconIv, labelTv, pinBtn)
        }
    }

    private class RowViewHolder(
        val columns: Int,
        val holders: MutableList<ViewHolder>
    )

    private class ViewHolder(
        val root: LinearLayout,
        val iconBox: FrameLayout,
        val iconIv: ImageView,
        val labelTv: TextView,
        val pinBtn: TextView,
        var boundPackage: String = ""
    )

    companion object {
        /** 标记该 View 为 OneUIMetro 桌面磁贴归位目标，供 OneUiTransitionHook 识别 */
        const val METRO_CLOSING_TARGET_TAG_KEY = 0x514D5401
        /** 系统免权限联系人单选回调请求码 */
        const val REQ_PICK_CONTACT = 0x4D55
        private val ioExecutor = Executors.newFixedThreadPool(2)
        // 限制宿主进程原始图标缓存上限为 96，守护 One UI Home 内存
        private val iconCache = LruCache<String, Drawable>(96)
    }
}
