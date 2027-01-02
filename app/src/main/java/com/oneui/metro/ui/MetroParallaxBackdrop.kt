package com.oneui.metro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.oneui.metro.model.BgPreset
import com.oneui.metro.model.MetroConfig
import java.util.concurrent.ConcurrentHashMap

class MetroParallaxBackdrop(context: Context) : View(context) {

    private var parallaxOffsetPx: Float = 0f
    private var parallaxOffsetY: Float = 0f
    private var preset: BgPreset = BgPreset.DEEP_TEAL
    private var drawSolidBase: Boolean = true
    private var lastW: Int = 0
    private var lastH: Int = 0

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val path = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

    fun setPreset(newPreset: BgPreset, solidBase: Boolean) {
        if (preset == newPreset && drawSolidBase == solidBase) return
        preset = newPreset
        drawSolidBase = solidBase
        rebuildBaseShader(width, height)
        invalidate()
    }

    fun setScrollProgress(scrollX: Int) {
        val target = -scrollX * 0.16f
        if (target != parallaxOffsetPx) {
            parallaxOffsetPx = target
            invalidate()
        }
    }

    fun setVerticalScrollProgress(scrollY: Int) {
        val target = -(scrollY * 0.14f).coerceIn(0f, (height * 0.10f).coerceAtLeast(90f))
        if (target != parallaxOffsetY) {
            parallaxOffsetY = target
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildBaseShader(w, h)
    }

    private fun rebuildBaseShader(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        lastW = w
        lastH = h
        val c = preset.previewColors
        val alpha = when {
            !drawSolidBase -> 0
            preset.isLight -> 255
            else -> 255
        }
        val startCol = Color.argb(alpha, Color.red(c[0]), Color.green(c[0]), Color.blue(c[0]))
        val endCol = Color.argb(alpha, Color.red(c[1]), Color.green(c[1]), Color.blue(c[1]))
        basePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            startCol, endCol, Shader.TileMode.CLAMP
        )
    }

    private fun drawableNameForPreset(p: BgPreset): String? = when (p) {
        BgPreset.DEEP_TEAL -> "bg_win8_goat_2027"
        BgPreset.CRIMSON_PRISM -> "bg_win8_pop_floral"
        BgPreset.AMBER_SHARDS -> "bg_win8_cosmic"
        else -> null
    }

    private fun loadPresetBitmap(p: BgPreset): Bitmap? {
        val name = drawableNameForPreset(p) ?: return null
        cachedArtBitmaps[name]?.takeIf { !it.isRecycled }?.let { return it }
        val bmp = runCatching {
            val res = context.resources
            var resId = res.getIdentifier(name, "drawable", context.packageName)
            var targetRes = res
            if (resId == 0) {
                val modCtx = context.createPackageContext(MetroConfig.MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
                resId = modCtx.resources.getIdentifier(name, "drawable", MetroConfig.MODULE_PACKAGE)
                targetRes = modCtx.resources
            }
            if (resId != 0) {
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                BitmapFactory.decodeResource(targetRes, resId, opts)
            } else null
        }.getOrNull()
        if (bmp != null) {
            cachedArtBitmaps[name] = bmp
        }
        return bmp
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (lastW != width || lastH != height) rebuildBaseShader(width, height)

        if (drawSolidBase) {
            canvas.drawRect(0f, 0f, w, h, basePaint)
        }

        // 1. 优先绘制高精度内置艺术插画壁纸（瑞羊祥云 / 幻紫花涡 / 星际奇境）
        val artBmp = if (drawSolidBase) loadPresetBitmap(preset) else null
        if (artBmp != null && !artBmp.isRecycled) {
            drawArtWallpaperWithParallax(canvas, artBmp, w, h)
            return
        }

        // 2. 经典原版 Win8 矢量纹样（经典蓝环 / 深紫烟波 / 钴蓝羽翼 / 晴空浅灰）
        canvas.save()
        canvas.translate(parallaxOffsetPx, parallaxOffsetY)
        when (preset) {
            BgPreset.AURORA_RIBBON -> drawWin8BlueRings(canvas, w, h)
            BgPreset.VIOLET_CIRCLES -> drawWin8SilkWaves(canvas, w, h)
            BgPreset.BOTANICAL_DARK -> drawWin8CobaltSwirl(canvas, w, h)
            BgPreset.FROST_AZURE -> drawFrostAzureRibbons(canvas, w, h)
            else -> drawWin8SilkWaves(canvas, w, h)
        }
        canvas.restore()
    }

    private fun drawArtWallpaperWithParallax(canvas: Canvas, bmp: Bitmap, w: Float, h: Float) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        // 保持上下完整露出顶部/底部装饰纹样，水平留出适当余量做视差滑动
        val scale = maxOf(w / bw, h / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val maxShiftX = ((drawW - w) * 0.5f).coerceAtLeast(0f)
        val shiftX = parallaxOffsetPx.coerceIn(-maxShiftX, maxShiftX)
        val left = (w - drawW) * 0.5f + shiftX
        val top = (h - drawH) * 0.5f
        srcRect.set(0, 0, bmp.width, bmp.height)
        dstRect.set(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
    }

    /** 参照原版 Win8 图 4：微软经典蓝 + 顶部/底部精密同心机械圆环与刻度弧 */
    private fun drawWin8BlueRings(canvas: Canvas, w: Float, h: Float) {
        val unit = minOf(w, h)
        // 顶部偏右主机械圆环组
        val cx1 = w * 0.62f
        val cy1 = h * 0.08f
        shapePaint.color = Color.argb(36, 56, 189, 248)
        canvas.drawCircle(cx1, cy1, unit * 0.34f, shapePaint)
        shapePaint.color = Color.argb(44, 14, 116, 210)
        canvas.drawCircle(cx1, cy1, unit * 0.22f, shapePaint)

        strokePaint.pathEffect = null
        strokePaint.color = Color.argb(66, 125, 211, 252)
        strokePaint.strokeWidth = unit * 0.022f
        canvas.drawArc(
            RectF(cx1 - unit * 0.28f, cy1 - unit * 0.28f, cx1 + unit * 0.28f, cy1 + unit * 0.28f),
            12f, 155f, false, strokePaint
        )
        strokePaint.color = Color.argb(52, 186, 230, 253)
        strokePaint.strokeWidth = unit * 0.006f
        canvas.drawCircle(cx1, cy1, unit * 0.16f, strokePaint)
        canvas.drawCircle(cx1, cy1, unit * 0.11f, strokePaint)
        strokePaint.pathEffect = DashPathEffect(floatArrayOf(unit * 0.015f, unit * 0.015f), 0f)
        strokePaint.strokeWidth = unit * 0.012f
        canvas.drawCircle(cx1, cy1, unit * 0.20f, strokePaint)

        // 底部弧形同心圆组
        val cx2 = w * 0.28f
        val cy2 = h * 0.98f
        strokePaint.pathEffect = null
        strokePaint.color = Color.argb(56, 96, 165, 250)
        strokePaint.strokeWidth = unit * 0.018f
        canvas.drawCircle(cx2, cy2, unit * 0.26f, strokePaint)
        strokePaint.color = Color.argb(42, 191, 219, 254)
        strokePaint.strokeWidth = unit * 0.006f
        canvas.drawCircle(cx2, cy2, unit * 0.19f, strokePaint)
        canvas.drawCircle(w * 0.84f, h * 0.95f, unit * 0.22f, strokePaint)
    }

    /** 参照原版 Win8 图 2：深皇家紫 + 底部/右下角丝绸般流动的层叠柔光紫线波 */
    private fun drawWin8SilkWaves(canvas: Canvas, w: Float, h: Float) {
        val unit = minOf(w, h)
        // 柔和半透明底层丝绸面
        shapePaint.color = Color.argb(32, 139, 92, 246)
        path.reset()
        path.moveTo(-w * 0.1f, h * 0.96f)
        path.cubicTo(w * 0.28f, h * 0.78f, w * 0.56f, h * 0.62f, w * 0.82f, h * 0.74f)
        path.cubicTo(w * 0.98f, h * 0.82f, w * 1.15f, h * 0.68f, w * 1.30f, h * 0.82f)
        path.lineTo(w * 1.30f, h * 1.15f)
        path.lineTo(-w * 0.1f, h * 1.15f)
        path.close()
        canvas.drawPath(path, shapePaint)

        // 4 条层叠交织的半透明电光紫细丝带
        strokePaint.pathEffect = null
        val alphas = intArrayOf(92, 68, 48, 34)
        val widths = floatArrayOf(0.008f, 0.005f, 0.004f, 0.003f)
        for (i in 0..3) {
            val shiftY = i * h * 0.032f
            strokePaint.color = Color.argb(alphas[i], 192, 132, 252)
            strokePaint.strokeWidth = (unit * widths[i]).coerceAtLeast(1.5f)
            path.reset()
            path.moveTo(-w * 0.08f, h * 0.94f + shiftY)
            path.cubicTo(
                w * 0.25f, h * 0.76f + shiftY,
                w * 0.52f, h * 0.88f - shiftY * 0.5f,
                w * 0.72f, h * 0.68f + shiftY
            )
            path.cubicTo(
                w * 0.90f, h * 0.54f + shiftY,
                w * 1.06f, h * 0.78f,
                w * 1.28f, h * 0.66f + shiftY
            )
            canvas.drawPath(path, strokePaint)
        }
    }

    /** 参照原版 Win8.1 图 5：经典钴蓝 + 丝滑大弧深蓝羽翼旋带 */
    private fun drawWin8CobaltSwirl(canvas: Canvas, w: Float, h: Float) {
        shapePaint.color = Color.argb(95, 0, 38, 96)
        path.reset()
        path.moveTo(w * 0.42f, -h * 0.08f)
        path.cubicTo(w * 0.62f, h * 0.18f, w * 0.54f, h * 0.58f, w * 0.36f, h * 1.08f)
        path.lineTo(w * 0.66f, h * 1.08f)
        path.cubicTo(w * 0.74f, h * 0.55f, w * 0.86f, h * 0.18f, w * 0.76f, -h * 0.08f)
        path.close()
        canvas.drawPath(path, shapePaint)

        shapePaint.color = Color.argb(56, 30, 144, 255)
        path.reset()
        path.moveTo(w * 0.58f, -h * 0.06f)
        path.cubicTo(w * 0.76f, h * 0.24f, w * 0.68f, h * 0.66f, w * 0.52f, h * 1.06f)
        path.lineTo(w * 0.84f, h * 1.06f)
        path.cubicTo(w * 0.96f, h * 0.58f, w * 1.02f, h * 0.20f, w * 0.92f, -h * 0.06f)
        path.close()
        canvas.drawPath(path, shapePaint)
    }

    private fun drawFrostAzureRibbons(canvas: Canvas, w: Float, h: Float) {
        shapePaint.color = Color.argb(46, 56, 189, 248)
        drawSlantBand(canvas, w * 0.04f, w * 0.36f, h)
        shapePaint.color = Color.argb(120, 255, 255, 255)
        drawSlantBand(canvas, w * 0.44f, w * 0.74f, h)
        shapePaint.color = Color.argb(40, 14, 165, 233)
        drawSlantBand(canvas, w * 0.92f, w * 1.32f, h)

        strokePaint.pathEffect = null
        strokePaint.strokeWidth = 2f
        strokePaint.color = Color.argb(95, 255, 255, 255)
        canvas.drawLine(w * 0.34f, 0f, w * 0.02f, h, strokePaint)
        canvas.drawLine(w * 0.84f, 0f, w * 0.52f, h, strokePaint)
    }

    private fun drawSlantBand(canvas: Canvas, xStart: Float, xEnd: Float, h: Float) {
        val slant = h * 0.32f
        path.reset()
        path.moveTo(xStart, 0f)
        path.lineTo(xEnd, 0f)
        path.lineTo(xEnd - slant, h)
        path.lineTo(xStart - slant, h)
        path.close()
        canvas.drawPath(path, shapePaint)
    }

    companion object {
        private val cachedArtBitmaps = ConcurrentHashMap<String, Bitmap>()
    }
}
