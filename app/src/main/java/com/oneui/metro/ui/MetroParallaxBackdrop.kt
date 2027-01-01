package com.oneui.metro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import com.oneui.metro.model.BgPreset

class MetroParallaxBackdrop(context: Context) : View(context) {

    private var parallaxOffsetPx: Float = 0f
    private var parallaxOffsetY: Float = 0f
    private var preset: BgPreset = BgPreset.DEEP_TEAL
    private var drawSolidBase: Boolean = true
    private var lastW: Int = 0
    private var lastH: Int = 0

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val path = Path()

    fun setPreset(newPreset: BgPreset, solidBase: Boolean) {
        if (preset == newPreset && drawSolidBase == solidBase) return
        preset = newPreset
        drawSolidBase = solidBase
        rebuildBaseShader(width, height)
        invalidate()
    }

    fun setScrollProgress(scrollX: Int) {
        val target = -scrollX * 0.25f
        if (target != parallaxOffsetPx) {
            parallaxOffsetPx = target
            invalidate()
        }
    }

    fun setVerticalScrollProgress(scrollY: Int) {
        val target = -(scrollY * 0.22f).coerceIn(0f, (height * 0.14f).coerceAtLeast(120f))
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
            else -> 232
        }
        val startCol = Color.argb(alpha, Color.red(c[0]), Color.green(c[0]), Color.blue(c[0]))
        val endCol = Color.argb(alpha, Color.red(c[1]), Color.green(c[1]), Color.blue(c[1]))
        basePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            startCol, endCol, Shader.TileMode.CLAMP
        )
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

        canvas.save()
        canvas.translate(parallaxOffsetPx, parallaxOffsetY)

        when (preset) {
            BgPreset.DEEP_TEAL -> drawDeepTealRibbons(canvas, w, h)
            BgPreset.AURORA_RIBBON -> drawAuroraWaves(canvas, w, h)
            BgPreset.CRIMSON_PRISM -> drawCrimsonPrisms(canvas, w, h)
            BgPreset.VIOLET_CIRCLES -> drawVioletRings(canvas, w, h)
            BgPreset.AMBER_SHARDS -> drawAmberShards(canvas, w, h)
            BgPreset.BOTANICAL_DARK -> drawBotanicalCurves(canvas, w, h)
            BgPreset.FROST_AZURE -> drawFrostAzureRibbons(canvas, w, h)
        }

        canvas.restore()
    }

    private fun drawDeepTealRibbons(canvas: Canvas, w: Float, h: Float) {
        shapePaint.color = Color.argb(52, 90, 215, 255)
        drawSlantBand(canvas, w * 0.06f, w * 0.40f, h)
        shapePaint.color = Color.argb(34, 255, 255, 255)
        drawSlantBand(canvas, w * 0.48f, w * 0.78f, h)
        shapePaint.color = Color.argb(46, 0, 195, 235)
        drawSlantBand(canvas, w * 0.96f, w * 1.38f, h)

        strokePaint.color = Color.argb(48, 255, 255, 255)
        canvas.drawLine(w * 0.34f, 0f, w * 0.02f, h, strokePaint)
        canvas.drawLine(w * 0.86f, 0f, w * 0.54f, h, strokePaint)
    }

    private fun drawAuroraWaves(canvas: Canvas, w: Float, h: Float) {
        // Win8.1 标志性极光折浪绸带
        shapePaint.color = Color.argb(66, 0, 225, 200)
        path.reset()
        path.moveTo(-w * 0.1f, h * 0.25f)
        path.cubicTo(w * 0.35f, h * 0.05f, w * 0.65f, h * 0.55f, w * 1.35f, h * 0.22f)
        path.lineTo(w * 1.35f, h * 0.58f)
        path.cubicTo(w * 0.70f, h * 0.85f, w * 0.30f, h * 0.35f, -w * 0.1f, h * 0.62f)
        path.close()
        canvas.drawPath(path, shapePaint)

        shapePaint.color = Color.argb(52, 80, 255, 225)
        path.reset()
        path.moveTo(-w * 0.1f, h * 0.52f)
        path.cubicTo(w * 0.42f, h * 0.30f, w * 0.78f, h * 0.78f, w * 1.40f, h * 0.44f)
        path.lineTo(w * 1.40f, h * 0.76f)
        path.cubicTo(w * 0.72f, h * 0.98f, w * 0.36f, h * 0.56f, -w * 0.1f, h * 0.84f)
        path.close()
        canvas.drawPath(path, shapePaint)
    }

    private fun drawCrimsonPrisms(canvas: Canvas, w: Float, h: Float) {
        // Surface 经典酒红几何棱镜三角切面
        drawTriangle(canvas, 0f, 0f, w * 0.58f, 0f, w * 0.22f, h * 0.56f, Color.argb(36, 255, 110, 150))
        drawTriangle(canvas, w * 0.58f, 0f, w * 1.25f, 0f, w * 0.76f, h * 0.48f, Color.argb(28, 255, 180, 200))
        drawTriangle(canvas, w * 0.22f, h * 0.56f, w * 0.76f, h * 0.48f, w * 0.45f, h, Color.argb(40, 220, 40, 100))
        drawTriangle(canvas, w * 0.76f, h * 0.48f, w * 1.40f, h * 0.20f, w * 1.20f, h, Color.argb(30, 180, 30, 90))
        drawTriangle(canvas, -w * 0.10f, h * 0.40f, w * 0.22f, h * 0.56f, w * 0.08f, h, Color.argb(24, 255, 255, 255))
    }

    private fun drawVioletRings(canvas: Canvas, w: Float, h: Float) {
        // Win8.1 经典深紫同心圆环与星环光影
        shapePaint.color = Color.argb(30, 170, 120, 255)
        canvas.drawCircle(w * 0.22f, h * 0.26f, w * 0.42f, shapePaint)
        shapePaint.color = Color.argb(24, 210, 150, 255)
        canvas.drawCircle(w * 0.84f, h * 0.68f, w * 0.52f, shapePaint)
        shapePaint.color = Color.argb(20, 120, 180, 255)
        canvas.drawCircle(w * 1.15f, h * 0.28f, w * 0.36f, shapePaint)

        strokePaint.color = Color.argb(42, 255, 255, 255)
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(w * 0.22f, h * 0.26f, w * 0.28f, strokePaint)
        canvas.drawCircle(w * 0.84f, h * 0.68f, w * 0.34f, strokePaint)
    }

    private fun drawAmberShards(canvas: Canvas, w: Float, h: Float) {
        // Win8.1 琥珀暖橙锐利折射条块
        shapePaint.color = Color.argb(38, 255, 165, 50)
        drawSlantBand(canvas, w * 0.10f, w * 0.32f, h)
        shapePaint.color = Color.argb(28, 255, 210, 100)
        drawSlantBand(canvas, w * 0.36f, w * 0.46f, h)
        shapePaint.color = Color.argb(32, 255, 110, 40)
        drawSlantBand(canvas, w * 0.62f, w * 0.96f, h)
        shapePaint.color = Color.argb(24, 255, 220, 140)
        drawSlantBand(canvas, w * 1.04f, w * 1.28f, h)
    }

    private fun drawBotanicalCurves(canvas: Canvas, w: Float, h: Float) {
        // Win8.1 墨绿大弧度浮影波纹
        shapePaint.color = Color.argb(34, 40, 220, 150)
        canvas.drawCircle(w * 0.12f, h * 0.88f, w * 0.56f, shapePaint)
        shapePaint.color = Color.argb(26, 100, 255, 190)
        canvas.drawCircle(w * 0.72f, h * 0.14f, w * 0.48f, shapePaint)
        shapePaint.color = Color.argb(28, 0, 180, 130)
        canvas.drawCircle(w * 1.18f, h * 0.76f, w * 0.54f, shapePaint)
    }

    private fun drawFrostAzureRibbons(canvas: Canvas, w: Float, h: Float) {
        // 清爽浅色 Win8 冰蓝几何光束 + 柔白折光斜带
        shapePaint.color = Color.argb(46, 56, 189, 248)
        drawSlantBand(canvas, w * 0.04f, w * 0.36f, h)
        shapePaint.color = Color.argb(120, 255, 255, 255)
        drawSlantBand(canvas, w * 0.44f, w * 0.74f, h)
        shapePaint.color = Color.argb(40, 14, 165, 233)
        drawSlantBand(canvas, w * 0.92f, w * 1.32f, h)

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

    private fun drawTriangle(
        canvas: Canvas,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        color: Int
    ) {
        shapePaint.color = color
        path.reset()
        path.moveTo(x1, y1)
        path.lineTo(x2, y2)
        path.lineTo(x3, y3)
        path.close()
        canvas.drawPath(path, shapePaint)
    }
}
