package com.oneui.metro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

class MetroWeatherIconView(context: Context) : View(context) {

    private var wmoCode: Int = 2
    private var isDay: Boolean = true

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val softFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B8FFFFFF")
        style = Paint.Style.FILL
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val boltPath = Path()
    private val rect = RectF()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setWeather(code: Int, day: Boolean) {
        wmoCode = code
        isDay = day
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h)
        if (s <= 0f) return

        strokePaint.strokeWidth = (s * 0.068f).coerceIn(2f, 6.5f)
        val cx = w * 0.5f
        val cy = h * 0.5f

        when (wmoCode) {
            0, 1 -> {
                if (isDay) drawSolidSun(canvas, cx, cy, s * 0.21f, s * 0.37f)
                else drawSolidMoon(canvas, cx, cy, s * 0.30f)
            }
            2 -> {
                if (isDay) {
                    drawSolidSun(canvas, cx + s * 0.16f, cy - s * 0.15f, s * 0.13f, s * 0.24f)
                } else {
                    drawSolidMoon(canvas, cx + s * 0.16f, cy - s * 0.15f, s * 0.18f)
                }
                drawSolidCloud(canvas, cx - s * 0.04f, cy + s * 0.11f, s * 0.72f, fillPaint)
            }
            3 -> {
                drawSolidCloud(canvas, cx + s * 0.09f, cy - s * 0.06f, s * 0.56f, softFillPaint)
                drawSolidCloud(canvas, cx - s * 0.04f, cy + s * 0.09f, s * 0.72f, fillPaint)
            }
            45, 48 -> {
                drawSolidCloud(canvas, cx, cy - s * 0.08f, s * 0.66f, fillPaint)
                val y1 = cy + s * 0.22f
                val y2 = cy + s * 0.33f
                canvas.drawLine(cx - s * 0.26f, y1, cx + s * 0.26f, y1, strokePaint)
                canvas.drawLine(cx - s * 0.18f, y2, cx + s * 0.20f, y2, strokePaint)
            }
            51, 53, 55, 61, 63, 65, 66, 67, 80, 81, 82 -> {
                drawSolidCloud(canvas, cx, cy - s * 0.11f, s * 0.70f, fillPaint)
                val topY = cy + s * 0.18f
                val botY = cy + s * 0.35f
                val dx = -s * 0.06f
                canvas.drawLine(cx - s * 0.16f, topY, cx - s * 0.16f + dx, botY, strokePaint)
                canvas.drawLine(cx, topY, cx + dx, botY, strokePaint)
                canvas.drawLine(cx + s * 0.16f, topY, cx + s * 0.16f + dx, botY, strokePaint)
            }
            71, 73, 75, 77, 85, 86 -> {
                drawSolidCloud(canvas, cx, cy - s * 0.11f, s * 0.70f, fillPaint)
                val sy = cy + s * 0.26f
                val r = s * 0.055f
                canvas.drawCircle(cx - s * 0.18f, sy, r, fillPaint)
                canvas.drawCircle(cx, sy + s * 0.05f, r, fillPaint)
                canvas.drawCircle(cx + s * 0.18f, sy, r, fillPaint)
            }
            95, 96, 99 -> {
                drawSolidCloud(canvas, cx, cy - s * 0.13f, s * 0.70f, fillPaint)
                boltPath.reset()
                boltPath.moveTo(cx + s * 0.03f, cy + s * 0.08f)
                boltPath.lineTo(cx - s * 0.09f, cy + s * 0.25f)
                boltPath.lineTo(cx + s * 0.01f, cy + s * 0.25f)
                boltPath.lineTo(cx - s * 0.06f, cy + s * 0.40f)
                boltPath.lineTo(cx + s * 0.12f, cy + s * 0.20f)
                boltPath.lineTo(cx + s * 0.02f, cy + s * 0.20f)
                boltPath.close()
                canvas.drawPath(boltPath, fillPaint)
            }
            else -> {
                drawSolidCloud(canvas, cx, cy + s * 0.02f, s * 0.72f, fillPaint)
            }
        }
    }

    private fun drawSolidSun(canvas: Canvas, cx: Float, cy: Float, r: Float, rayOuter: Float) {
        canvas.drawCircle(cx, cy, r, fillPaint)
        val rayStart = r * 1.38f
        for (i in 0 until 8) {
            val rad = Math.toRadians((i * 45).toDouble())
            val sx = cx + (cos(rad) * rayStart).toFloat()
            val sy = cy + (sin(rad) * rayStart).toFloat()
            val ex = cx + (cos(rad) * rayOuter).toFloat()
            val ey = cy + (sin(rad) * rayOuter).toFloat()
            canvas.drawLine(sx, sy, ex, ey, strokePaint)
        }
    }

    private fun drawSolidMoon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r, fillPaint)
        canvas.drawCircle(cx + r * 0.42f, cy - r * 0.22f, r * 0.86f, clearPaint)
    }

    private fun drawSolidCloud(canvas: Canvas, cx: Float, cy: Float, w: Float, paint: Paint) {
        val h = w * 0.56f
        val left = cx - w * 0.5f
        val right = cx + w * 0.5f
        val bottom = cy + h * 0.38f

        // 纯正 Win8 实心扁平云朵：底座圆角条 + 三个交叠纯白实心圆
        val baseH = h * 0.44f
        rect.set(left, bottom - baseH, right, bottom)
        canvas.drawRoundRect(rect, baseH * 0.5f, baseH * 0.5f, paint)
        canvas.drawCircle(left + w * 0.30f, bottom - baseH * 0.78f, w * 0.21f, paint)
        canvas.drawCircle(cx + w * 0.04f, bottom - h * 0.62f, w * 0.27f, paint)
        canvas.drawCircle(right - w * 0.22f, bottom - baseH * 0.62f, w * 0.19f, paint)
    }
}
