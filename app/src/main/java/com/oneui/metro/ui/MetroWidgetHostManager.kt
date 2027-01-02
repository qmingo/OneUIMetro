package com.oneui.metro.ui

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Pair
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.oneui.metro.model.TileSize
import java.lang.reflect.Proxy
import java.util.Locale
import kotlin.math.abs

/**
 * 独立于三星原版桌面的 AppWidgetHost 管理器：
 * 1. 使用专属 hostId (0x4D54524F)，与 One UI Home 原生桌面小组件完全隔离；
 * 2. 走 100% 标准 Android 官方 AppWidgetHost / AppWidgetManager 接口，不注入任何第三方 App；
 * 3. 前台 startListening()、后台/熄屏 stopListening()，删贴时 deleteAppWidgetId() 防泄漏。
 */
class MetroWidgetHostManager(private val context: Context) {

    companion object {
        const val METRO_WIDGET_HOST_ID = 0x4D54524F // "MTRO"
        const val REQ_CONFIGURE_WIDGET = 0x4D54     // 19796
    }

    data class WidgetOption(
        val info: AppWidgetProviderInfo,
        val appLabel: String,
        val widgetLabel: String,
        val recommendedSize: TileSize
    )

    sealed class BindResult {
        data class BoundImmediate(val widgetId: Int, val label: String, val size: TileSize) : BindResult()
        data class WaitingConfigure(val widgetId: Int, val label: String, val size: TileSize) : BindResult()
        data class Failed(val reason: String) : BindResult()
    }

    private val appWidgetManager: AppWidgetManager? = runCatching {
        AppWidgetManager.getInstance(context)
    }.getOrNull()

    private class MetroAppWidgetHostView(context: Context) : AppWidgetHostView(context) {
        var onContentUpdated: (() -> Unit)? = null

        override fun updateAppWidget(remoteViews: RemoteViews?) {
            super.updateAppWidget(remoteViews)
            post { onContentUpdated?.invoke() }
        }
    }

    private val appWidgetHost: AppWidgetHost? = runCatching {
        object : AppWidgetHost(context, METRO_WIDGET_HOST_ID) {
            override fun onCreateView(
                context: Context,
                appWidgetId: Int,
                appWidget: AppWidgetProviderInfo?
            ): AppWidgetHostView {
                return MetroAppWidgetHostView(context)
            }
        }
    }.getOrNull()

    // 复用 AppWidgetHostView 实例，避免调尺寸/刷新布局时销毁重建导致闪屏与重新加载
    private val hostViewCache = mutableMapOf<Int, MetroAppWidgetHostView>()

    private var listening = false
    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingLabel: String = ""
    private var pendingSize: TileSize = TileSize.WIDE

    fun setListening(active: Boolean) {
        val host = appWidgetHost ?: return
        if (active == listening) return
        listening = active
        runCatching {
            if (active) host.startListening() else host.stopListening()
        }
    }

    fun isWidgetBound(widgetId: Int): Boolean {
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return false
        return runCatching { appWidgetManager?.getAppWidgetInfo(widgetId) != null }.getOrDefault(false)
    }

    fun resolveWidgetLabel(widgetId: Int): String? {
        val info = runCatching { appWidgetManager?.getAppWidgetInfo(widgetId) }.getOrNull() ?: return null
        return runCatching { info.loadLabel(context.packageManager) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun listAvailableWidgets(): List<WidgetOption> {
        val mgr = appWidgetManager ?: return emptyList()
        val pm = context.packageManager
        val providers = runCatching { mgr.installedProviders }.getOrNull().orEmpty()
        val result = mutableListOf<WidgetOption>()
        for (info in providers) {
            val pkg = info.provider?.packageName ?: continue
            val appLabel = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            val widgetLabel = runCatching { info.loadLabel(pm) }.getOrNull()?.takeIf { it.isNotBlank() } ?: appLabel
            val recSize = recommendTileSize(info)
            result.add(WidgetOption(info, appLabel, widgetLabel, recSize))
        }
        return result.sortedWith(
            compareBy<WidgetOption> { it.appLabel.lowercase(Locale.getDefault()) }
                .thenBy { it.widgetLabel.lowercase(Locale.getDefault()) }
        )
    }

    private fun recommendTileSize(info: AppWidgetProviderInfo): TileSize {
        val d = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val wDp = info.minWidth / d
        val hDp = info.minHeight / d
        return when {
            wDp >= 200f && hDp >= 180f -> TileSize.LARGE
            wDp >= 180f -> TileSize.WIDE
            else -> TileSize.MEDIUM
        }
    }

    fun bindWidget(activity: Activity?, option: WidgetOption): BindResult {
        val host = appWidgetHost ?: return BindResult.Failed("当前环境不支持小组件宿主")
        val mgr = appWidgetManager ?: return BindResult.Failed("无法获取 AppWidgetManager")
        val widgetId = runCatching { host.allocateAppWidgetId() }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return BindResult.Failed("分配小组件 ID 失败")
        }

        val bound = runCatching {
            mgr.bindAppWidgetIdIfAllowed(widgetId, option.info.profile, option.info.provider, null)
        }.getOrDefault(false)

        if (!bound) {
            runCatching { host.deleteAppWidgetId(widgetId) }
            return BindResult.Failed("系统拒绝绑定该小组件")
        }

        val label = if (option.widgetLabel == option.appLabel) option.widgetLabel else "${option.appLabel} · ${option.widgetLabel}"
        val needConfigure = option.info.configure != null &&
            (option.info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) == 0

        if (needConfigure && activity != null) {
            pendingWidgetId = widgetId
            pendingLabel = label
            pendingSize = option.recommendedSize
            val started = runCatching {
                val cfgIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                    component = option.info.configure
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                }
                activity.startActivityForResult(cfgIntent, REQ_CONFIGURE_WIDGET)
                true
            }.getOrDefault(false)
            if (started) {
                return BindResult.WaitingConfigure(widgetId, label, option.recommendedSize)
            }
            // 配置页启动失败时回退直接上屏，避免静默丢失
            pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        }

        return BindResult.BoundImmediate(widgetId, label, option.recommendedSize)
    }

    fun handleConfigureResult(resultCode: Int, data: Intent?): BindResult.BoundImmediate? {
        val expectedId = pendingWidgetId
        if (expectedId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val label = pendingLabel
        val size = pendingSize
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingLabel = ""

        val returnedId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, expectedId) ?: expectedId
        if (resultCode != Activity.RESULT_OK) {
            deleteWidget(expectedId)
            return null
        }
        val finalId = if (returnedId != AppWidgetManager.INVALID_APPWIDGET_ID) returnedId else expectedId
        return BindResult.BoundImmediate(finalId, label, size)
    }

    fun deleteWidget(widgetId: Int) {
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        hostViewCache.remove(widgetId)?.let { hv ->
            hv.onContentUpdated = null
            (hv.parent as? ViewGroup)?.removeView(hv)
        }
        runCatching { appWidgetHost?.deleteAppWidgetId(widgetId) }
    }

    fun createWidgetContainerView(
        widgetId: Int,
        isEditMode: () -> Boolean,
        onEditTap: () -> Unit,
        onLongPressEdit: () -> Unit,
        onStartDrag: () -> Unit
    ): FrameLayout {
        val info = runCatching { appWidgetManager?.getAppWidgetInfo(widgetId) }.getOrNull()
        val host = appWidgetHost
        if (info == null || host == null) {
            return FrameLayout(context).apply {
                addView(
                    TextView(context).apply {
                        text = "小组件已失效\n长按可移除"
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#CBD5E1"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    },
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                )
                setOnLongClickListener {
                    onLongPressEdit()
                    true
                }
            }
        }

        val cached = hostViewCache[widgetId]
        val hostView: MetroAppWidgetHostView = if (cached != null) {
            (cached.parent as? ViewGroup)?.removeView(cached)
            cached
        } else {
            val created = runCatching {
                (host.createView(context, widgetId, info) as? MetroAppWidgetHostView)?.apply {
                    setAppWidget(widgetId, info)
                    setPadding(0, 0, 0, 0)
                    installBalSafeInteractionHandler(this)
                }
            }.getOrNull() ?: return FrameLayout(context)
            hostViewCache[widgetId] = created
            created
        }

        return MetroWidgetTileContainer(
            context = context,
            hostView = hostView,
            isEditMode = isEditMode,
            onEditTap = onEditTap,
            onLongPressEdit = onLongPressEdit,
            onStartDrag = onStartDrag
        )
    }

    /**
     * 为 AppWidgetHostView 注入放行 Android 14+ 后台 Activity 启动限制 (BAL) 的 InteractionHandler，
     * 解决微信「我的小程序」等小组件点击 PendingIntent 被系统静默拦截的问题。
     */
    private fun installBalSafeInteractionHandler(hostView: AppWidgetHostView) {
        runCatching {
            val handlerInterface = Class.forName("android.widget.RemoteViews\$InteractionHandler")
            val startPiMethod = RemoteViews::class.java.getDeclaredMethod(
                "startPendingIntent",
                View::class.java,
                PendingIntent::class.java,
                Pair::class.java
            ).apply { isAccessible = true }

            val proxy = Proxy.newProxyInstance(
                handlerInterface.classLoader,
                arrayOf(handlerInterface)
            ) { _, method, args ->
                if (method.name == "onInteraction" && args != null && args.size >= 3) {
                    val view = args[0] as? View
                    val pendingIntent = args[1] as? PendingIntent
                    val response = args[2]
                    if (view != null && pendingIntent != null && response != null) {
                        val launched = runCatching {
                            val getLaunchOpts = response.javaClass.getMethod("getLaunchOptions", View::class.java)
                            @Suppress("UNCHECKED_CAST")
                            val pair = getLaunchOpts.invoke(response, view) as? Pair<Intent, ActivityOptions>
                            val fillIn = pair?.first ?: Intent()
                            val opts = pair?.second ?: ActivityOptions.makeBasic()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                opts.setPendingIntentBackgroundActivityStartMode(
                                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                                )
                            }
                            (startPiMethod.invoke(null, view, pendingIntent, Pair(fillIn, opts)) as? Boolean) ?: true
                        }.getOrDefault(false)
                        if (launched) return@newProxyInstance true
                        // 兜底直接发送 PendingIntent
                        return@newProxyInstance runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                val opts = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                                )
                                pendingIntent.send(context, 0, null, null, null, null, opts.toBundle())
                            } else {
                                pendingIntent.send()
                            }
                            true
                        }.getOrDefault(false)
                    }
                }
                false
            }
            val setHandlerMethod = AppWidgetHostView::class.java.getMethod("setInteractionHandler", handlerInterface)
            setHandlerMethod.invoke(hostView, proxy)
        }
    }

    /**
     * 外层触摸协调容器：
     * - 正常态短按/滑动完整透传给第三方小组件；
     * - 正常态长按自动接管进入 Metro 编辑态（松手时不会误触取消选中）；
     * - 编辑态支持短按切换选中、拖动触发排序/跨分组；
     * - 尺寸变化时自动通过 updateAppWidgetSize 通知小组件自适应。
     */
    private class MetroWidgetTileContainer(
        context: Context,
        private val hostView: MetroAppWidgetHostView,
        private val isEditMode: () -> Boolean,
        private val onEditTap: () -> Unit,
        private val onLongPressEdit: () -> Unit,
        private val onStartDrag: () -> Unit
    ) : FrameLayout(context) {

        private val density = resources.displayMetrics.density.coerceAtLeast(1f)
        private val handler = Handler(Looper.getMainLooper())
        private var downX = 0f
        private var downY = 0f
        private var longPressFired = false
        private var ignoreCurrentGestureUp = false
        private var dragStartedInEdit = false
        private var cornerPatchColors: IntArray? = null
        private val patchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val longPressTask = Runnable {
            longPressFired = true
            ignoreCurrentGestureUp = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onLongPressEdit()
        }

        private val refreshVisualTask = Runnable {
            flattenWidgetOuterCorners(hostView)
            detectAndPatchRoundedBitmapCorners(hostView)
            fitWidgetContentIfOverflow(hostView)
        }

        init {
            setWillNotDraw(false)
            clipChildren = true
            clipToPadding = true
            addView(
                hostView,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER)
            )
            // 监听 RemoteViews 异步下载刷新（如京东秒杀下载完图片）+ 布局变化，永不回弹圆角
            hostView.onContentUpdated = { scheduleVisualNormalize() }
            hostView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                scheduleVisualNormalize()
            }
            scheduleVisualNormalize()
        }

        private fun scheduleVisualNormalize() {
            handler.removeCallbacks(refreshVisualTask)
            handler.post(refreshVisualTask)
            // 二次延迟校准：覆盖部分小组件异步加载本地/网络图晚于首次 layout 的场景
            handler.postDelayed(refreshVisualTask, 350L)
        }

        /** 若小组件内部内容实际高度略微超出磁贴高度（如微信小程序底行字被切），轻微等比缩入防裁切 */
        private fun fitWidgetContentIfOverflow(root: AppWidgetHostView) {
            val rw = root.width
            val rh = root.height
            if (rw <= 0 || rh <= 0 || root.childCount == 0) return
            val child = root.getChildAt(0) ?: return
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (cw > rw + 4 || ch > rh + 4) {
                val scale = minOf(rw.toFloat() / cw.coerceAtLeast(1), rh.toFloat() / ch.coerceAtLeast(1))
                    .coerceIn(0.76f, 1f)
                if (abs(child.scaleX - scale) > 0.01f) {
                    child.pivotX = cw * 0.5f
                    child.pivotY = ch * 0.5f
                    child.scaleX = scale
                    child.scaleY = scale
                }
            } else if (child.scaleX != 1f || child.scaleY != 1f) {
                child.scaleX = 1f
                child.scaleY = 1f
            }
        }

        override fun onDraw(canvas: Canvas) {
            val colors = cornerPatchColors
            if (colors != null && width > 0 && height > 0) {
                val w = width.toFloat()
                val h = height.toFloat()
                val topColor = blendColors(colors[0], colors[1])
                val botColor = blendColors(colors[2], colors[3])
                patchPaint.shader = LinearGradient(0f, 0f, 0f, h, topColor, botColor, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, patchPaint)
                patchPaint.shader = null
            }
            super.onDraw(canvas)
        }

        private fun blendColors(c1: Int, c2: Int): Int {
            val r = (Color.red(c1) + Color.red(c2)) / 2
            val g = (Color.green(c1) + Color.green(c2)) / 2
            val b = (Color.blue(c1) + Color.blue(c2)) / 2
            return Color.rgb(r, g, b)
        }

        /**
         * 通杀所有使用 PNG/WebP/NinePatch/固定宽比例导致四角或上下留黑的小组件（如京东秒杀等）：
         * 扫描 32×32 缩略图的真实非透明包围盒，若四角透明或上下留黑，自动按内容边缘真实色无痕填满 0dp 直角底色。
         */
        private fun detectAndPatchRoundedBitmapCorners(root: AppWidgetHostView) {
            val rw = root.width
            val rh = root.height
            if (rw <= 0 || rh <= 0) return
            val sampleSize = 32
            val bmp = runCatching { Bitmap.createBitmap(sampleSize, sampleSize, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return
            try {
                val c = Canvas(bmp)
                c.scale(sampleSize.toFloat() / rw, sampleSize.toFloat() / rh)
                root.draw(c)

                var minX = sampleSize
                var maxX = -1
                var minY = sampleSize
                var maxY = -1
                for (y in 0 until sampleSize) {
                    for (x in 0 until sampleSize) {
                        if (Color.alpha(bmp.getPixel(x, y)) > 160) {
                            if (x < minX) minX = x
                            if (x > maxX) maxX = x
                            if (y < minY) minY = y
                            if (y > maxY) maxY = y
                        }
                    }
                }
                if (maxX <= minX + 4 || maxY <= minY + 4) {
                    if (cornerPatchColors != null) {
                        cornerPatchColors = null
                        invalidate()
                    }
                    return
                }

                // 检查整张磁贴四角是否透明（覆盖圆角或上下留黑两种情况）
                val outerCornersTransparent = listOf(
                    bmp.getPixel(0, 0),
                    bmp.getPixel(sampleSize - 1, 0),
                    bmp.getPixel(0, sampleSize - 1),
                    bmp.getPixel(sampleSize - 1, sampleSize - 1)
                ).count { Color.alpha(it) < 80 }

                if (outerCornersTransparent >= 2) {
                    val midX = (minX + maxX) / 2
                    fun pickOpaqueAt(x: Int, y: Int, fallbackY: Int): Int {
                        val p = bmp.getPixel(x.coerceIn(minX, maxX), y.coerceIn(minY, maxY))
                        if (Color.alpha(p) > 200) return Color.rgb(Color.red(p), Color.green(p), Color.blue(p))
                        val f = bmp.getPixel(midX, fallbackY.coerceIn(minY, maxY))
                        return Color.rgb(Color.red(f), Color.green(f), Color.blue(f))
                    }
                    val topY = (minY + 1).coerceAtMost(maxY)
                    val botY = (maxY - 1).coerceAtLeast(minY)
                    val tl = pickOpaqueAt(minX + 3, topY, topY)
                    val tr = pickOpaqueAt(maxX - 3, topY, topY)
                    val bl = pickOpaqueAt(minX + 3, botY, botY)
                    val br = pickOpaqueAt(maxX - 3, botY, botY)
                    val next = intArrayOf(tl, tr, bl, br)
                    if (!next.contentEquals(cornerPatchColors)) {
                        cornerPatchColors = next
                        invalidate()
                    }
                } else if (cornerPatchColors != null) {
                    cornerPatchColors = null
                    invalidate()
                }
            } catch (_: Throwable) {
                // ignore
            } finally {
                bmp.recycle()
            }
        }

        private fun flattenWidgetOuterCorners(root: AppWidgetHostView) {
            runCatching {
                root.setPadding(0, 0, 0, 0)
                root.clipToOutline = false
                root.outlineProvider = null
                val rw = root.width
                val rh = root.height
                if (rw <= 0 || rh <= 0) return
                flattenContainerRecursive(root, rw, rh, depth = 0)
            }
        }

        private fun flattenContainerRecursive(view: View, rootW: Int, rootH: Int, depth: Int) {
            if (depth > 3) return
            val isOuterBgContainer = depth == 0 || (view.width >= rootW * 0.72f && view.height >= rootH * 0.72f)
            if (isOuterBgContainer) {
                if (depth > 0) {
                    view.clipToOutline = false
                    view.outlineProvider = null
                }
                view.background?.let { bg ->
                    val unwrapped = unwrapAndFlattenDrawable(bg)
                    if (unwrapped !== bg) {
                        view.background = unwrapped
                    }
                }
            }
            if (view is ViewGroup && depth < 3) {
                for (i in 0 until view.childCount) {
                    flattenContainerRecursive(view.getChildAt(i), rootW, rootH, depth + 1)
                }
            }
        }

        private fun unwrapAndFlattenDrawable(d: Drawable): Drawable {
            val mutated = d.mutate()
            when (mutated) {
                is GradientDrawable -> {
                    mutated.cornerRadius = 0f
                    return mutated
                }
                is StateListDrawable -> {
                    mutated.current?.let { cur -> unwrapAndFlattenDrawable(cur) }
                    return mutated
                }
                is InsetDrawable -> {
                    val inner = mutated.drawable
                    if (inner != null) {
                        return unwrapAndFlattenDrawable(inner)
                    }
                }
                is RippleDrawable -> {
                    for (i in 0 until mutated.numberOfLayers) {
                        val layer = mutated.getDrawable(i) ?: continue
                        val flat = unwrapAndFlattenDrawable(layer)
                        if (flat !== layer) {
                            mutated.setDrawable(i, flat)
                        }
                    }
                    return mutated
                }
                is LayerDrawable -> {
                    for (i in 0 until mutated.numberOfLayers) {
                        val layer = mutated.getDrawable(i) ?: continue
                        val flat = unwrapAndFlattenDrawable(layer)
                        if (flat !== layer) {
                            mutated.setDrawable(i, flat)
                        }
                    }
                    return mutated
                }
            }
            return mutated
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                val wDp = w / density
                val hDp = h / density
                runCatching {
                    hostView.updateAppWidgetSize(Bundle.EMPTY, listOf(SizeF(wDp, hDp)))
                }
            }
        }

        private fun canScrollChildInDirection(view: View, direction: Int): Boolean {
            if (view.canScrollVertically(direction)) return true
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    if (canScrollChildInDirection(view.getChildAt(i), direction)) return true
                }
            }
            return false
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (isEditMode()) {
                handler.removeCallbacks(longPressTask)
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    downX = ev.x
                    downY = ev.y
                    dragStartedInEdit = false
                    ignoreCurrentGestureUp = false
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    longPressFired = false
                    ignoreCurrentGestureUp = false
                    handler.removeCallbacks(longPressTask)
                    handler.postDelayed(longPressTask, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val rawDx = ev.x - downX
                    val rawDy = ev.y - downY
                    val dx = abs(rawDx)
                    val dy = abs(rawDy)
                    if (dx > 10 * density || dy > 10 * density) {
                        handler.removeCallbacks(longPressTask)
                    }
                    if (dx > 14 * density && dx > dy * 1.3f) {
                        parent?.requestDisallowInterceptTouchEvent(false)
                    } else if (dy > 10 * density && dy >= dx) {
                        val dir = if (rawDy > 0f) -1 else 1
                        parent?.requestDisallowInterceptTouchEvent(canScrollChildInDirection(hostView, dir))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (longPressFired) return true
                }
            }
            return longPressFired
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    dragStartedInEdit = false
                    if (isEditMode()) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isEditMode() && !ignoreCurrentGestureUp && !dragStartedInEdit) {
                        if (abs(event.x - downX) > 8 * density || abs(event.y - downY) > 8 * density) {
                            dragStartedInEdit = true
                            onStartDrag()
                            return true
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressTask)
                    val shouldIgnore = ignoreCurrentGestureUp || longPressFired || dragStartedInEdit
                    ignoreCurrentGestureUp = false
                    longPressFired = false
                    dragStartedInEdit = false
                    if (!shouldIgnore && isEditMode()) {
                        onEditTap()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    ignoreCurrentGestureUp = false
                    longPressFired = false
                    dragStartedInEdit = false
                    return true
                }
            }
            return true
        }
    }
}
