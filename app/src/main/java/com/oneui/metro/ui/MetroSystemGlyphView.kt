package com.oneui.metro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

enum class SystemGlyph {
    PHONE, SMS, CAMERA, STORE, BROWSER, CALCULATOR, FILES, ALARM, SETTINGS, MUSIC,
    SCAN, PAY_CODE, TRANSIT_CODE
}

class MetroSystemGlyphView(
    context: Context,
    private val glyph: SystemGlyph,
    private val wp7Style: Boolean = false
) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val clearFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val clearStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val path = Path()
    private val rect = RectF()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h)
        if (s <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.5f

        when (glyph) {
            SystemGlyph.PHONE -> drawSolidPhone(canvas, cx, cy, s)
            SystemGlyph.SMS -> if (wp7Style) drawWp7SmileySms(canvas, cx, cy, s) else drawSolidSms(canvas, cx, cy, s)
            SystemGlyph.CAMERA -> drawSolidCamera(canvas, cx, cy, s)
            SystemGlyph.STORE -> drawSolidStore(canvas, cx, cy, s)
            SystemGlyph.BROWSER -> drawWp7IeLogo(canvas, cx, cy, s)
            SystemGlyph.CALCULATOR -> drawSolidCalculator(canvas, cx, cy, s)
            SystemGlyph.FILES -> drawSolidFiles(canvas, cx, cy, s)
            SystemGlyph.ALARM -> drawSolidAlarm(canvas, cx, cy, s)
            SystemGlyph.SETTINGS -> drawSolidSettings(canvas, cx, cy, s)
            SystemGlyph.MUSIC -> drawSolidMusic(canvas, cx, cy, s)
            SystemGlyph.SCAN -> drawSolidScan(canvas, cx, cy, s)
            SystemGlyph.PAY_CODE -> drawSolidPayCode(canvas, cx, cy, s)
            SystemGlyph.TRANSIT_CODE -> drawSolidTransitCode(canvas, cx, cy, s)
        }
    }

    private fun drawSolidPhone(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 严格复刻 Windows Phone 原版几何听筒：
        // 1. 纤细修长腰身（比上一版收窄约 22%）
        // 2. 内凹口为干净利落的 Metro 直线切面（无软塌弧度）
        // 3. 左侧外脊平滑收敛单弧，两端耳麦/话筒为利落直边圆角方头
        val r = s * 0.41f
        canvas.save()
        canvas.rotate(-22f, cx, cy)
        path.reset()
        // 上端耳麦：左上平滑圆角过渡 -> 顶直边 -> 右上圆角 -> 右耳垫直边
        path.moveTo(cx - r * 0.18f, cy - r * 0.78f)
        path.quadTo(cx - r * 0.10f, cy - r * 0.92f, cx + r * 0.08f, cy - r * 0.92f)
        path.lineTo(cx + r * 0.16f, cy - r * 0.92f)
        path.quadTo(cx + r * 0.25f, cy - r * 0.92f, cx + r * 0.25f, cy - r * 0.82f)
        path.lineTo(cx + r * 0.25f, cy - r * 0.48f)
        // 内凹口：利落直线切入 -> 笔直修长内腰 -> 利落直线切出（零弧度）
        path.lineTo(cx + r * 0.02f, cy - r * 0.40f)
        path.lineTo(cx - r * 0.02f, cy - r * 0.34f)
        path.lineTo(cx - r * 0.02f, cy + r * 0.34f)
        path.lineTo(cx + r * 0.02f, cy + r * 0.40f)
        path.lineTo(cx + r * 0.25f, cy + r * 0.48f)
        // 下端话筒：右垫直边 -> 右下圆角 -> 底直边 -> 左下平滑圆角过渡
        path.lineTo(cx + r * 0.25f, cy + r * 0.82f)
        path.quadTo(cx + r * 0.25f, cy + r * 0.92f, cx + r * 0.16f, cy + r * 0.92f)
        path.lineTo(cx + r * 0.08f, cy + r * 0.92f)
        path.quadTo(cx - r * 0.10f, cy + r * 0.92f, cx - r * 0.18f, cy + r * 0.78f)
        // 左侧平滑收敛的修长外脊弧线（与上下圆肩无缝相切）
        path.cubicTo(cx - r * 0.44f, cy + r * 0.42f, cx - r * 0.44f, cy - r * 0.42f, cx - r * 0.18f, cy - r * 0.78f)
        path.close()
        canvas.drawPath(path, fillPaint)
        canvas.restore()
    }

    private fun drawSolidSms(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 端庄大气的 Win8 实心锐角气泡 + 三枚等距镂空圆点
        val bw = s * 0.74f
        val bh = s * 0.50f
        val left = cx - bw * 0.5f
        val top = cy - bh * 0.56f
        val right = cx + bw * 0.5f
        val bottom = top + bh

        path.reset()
        path.moveTo(left, top)
        path.lineTo(right, top)
        path.lineTo(right, bottom)
        path.lineTo(left + bw * 0.34f, bottom)
        path.lineTo(left + bw * 0.12f, bottom + s * 0.16f)
        path.lineTo(left + bw * 0.14f, bottom)
        path.lineTo(left, bottom)
        path.close()
        canvas.drawPath(path, fillPaint)

        val dotY = top + bh * 0.5f
        val dotR = s * 0.048f
        val spacing = bw * 0.23f
        canvas.drawCircle(cx - spacing, dotY, dotR, clearFillPaint)
        canvas.drawCircle(cx, dotY, dotR, clearFillPaint)
        canvas.drawCircle(cx + spacing, dotY, dotR, clearFillPaint)
    }

    /** 1:1 复刻 Windows Phone 7 原版「圆角对话气泡 + 右下尾巴 + ;-) 字符笑脸」短信图标 */
    private fun drawWp7SmileySms(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val bw = s * 0.72f
        val bh = s * 0.50f
        val left = cx - bw * 0.5f
        val top = cy - bh * 0.54f
        val right = cx + bw * 0.5f
        val bottom = top + bh
        val corner = s * 0.08f

        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, corner, corner, fillPaint)

        // WP7 原版右下侧小三角气泡尾
        path.reset()
        path.moveTo(right - bw * 0.34f, bottom - 1f)
        path.lineTo(right - bw * 0.14f, bottom - 1f)
        path.lineTo(right - bw * 0.08f, bottom + s * 0.14f)
        path.close()
        canvas.drawPath(path, fillPaint)

        // WP7 标志性横版字符笑脸「:-)」镂空绘制
        val emoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = bh * 0.58f
            textAlign = Paint.Align.CENTER
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        val fm = emoPaint.fontMetrics
        val baseline = top + bh * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(":-)", cx, baseline, emoPaint)
    }

    /** 1:1 纯几何精绘 Windows Phone 7 官方 Internet Explorer 9「饱满 e + 月牙轨道光环」徽标 */
    private fun drawWp7IeLogo(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val eCx = cx + s * 0.02f
        val eCy = cy + s * 0.02f
        val outerR = s * 0.34f
        val innerR = s * 0.165f

        // 1. 纯几何绘制饱满圆润的 IE 小写「e」主体
        canvas.drawCircle(eCx, eCy, outerR, fillPaint)
        // 内部上半圆与下半圆镂空
        canvas.drawCircle(eCx, eCy, innerR, clearFillPaint)
        // 水平中间横杠
        val barHalfH = s * 0.055f
        canvas.drawRect(eCx - innerR - s * 0.02f, eCy - barHalfH, eCx + outerR + s * 0.01f, eCy + barHalfH, fillPaint)
        // 右下方经典斜向开口（让「e」清晰利落）
        path.reset()
        path.moveTo(eCx + s * 0.02f, eCy + barHalfH)
        path.lineTo(eCx + outerR * 1.15f, eCy + barHalfH)
        path.lineTo(eCx + outerR * 1.15f, eCy + outerR * 0.64f)
        path.lineTo(eCx + s * 0.06f, eCy + outerR * 0.44f)
        path.close()
        canvas.drawPath(path, clearFillPaint)

        // 2. 斜向 38° 经典 IE 月牙渐粗轨道光环（左下粗、右上尖，带干净断口）
        canvas.save()
        canvas.rotate(-38f, eCx, eCy)
        val rxOut = s * 0.48f
        val ryOut = s * 0.24f
        val rxIn = s * 0.40f
        val ryIn = s * 0.155f

        // 先切出光环穿过字母时的优雅断口
        rect.set(eCx - rxOut * 0.96f, eCy - ryOut * 0.96f, eCx + rxOut * 0.96f, eCy + ryOut * 0.96f)
        clearStrokePaint.strokeWidth = s * 0.105f
        canvas.drawArc(rect, 152f, 212f, false, clearStrokePaint)

        // 再绘制实心月牙轨道（外弧与偏移内弧闭合，形成天然左下厚、右上尖的官方动感）
        path.reset()
        rect.set(eCx - rxOut, eCy - ryOut, eCx + rxOut, eCy + ryOut)
        path.arcTo(rect, 148f, 224f, true)
        rect.set(eCx - rxIn + s * 0.03f, eCy - ryIn - s * 0.015f, eCx + rxIn + s * 0.03f, eCy + ryIn - s * 0.015f)
        path.arcTo(rect, 372f, -224f, false)
        path.close()
        canvas.drawPath(path, fillPaint)
        canvas.restore()
    }

    private fun drawSolidCamera(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val bw = s * 0.76f
        val bh = s * 0.50f
        val left = cx - bw * 0.5f
        val top = cy - bh * 0.40f
        val right = cx + bw * 0.5f
        val bottom = top + bh

        // 实心机身 + 顶部梯形取景器
        path.reset()
        path.moveTo(left, top)
        path.lineTo(cx - bw * 0.22f, top)
        path.lineTo(cx - bw * 0.14f, top - s * 0.11f)
        path.lineTo(cx + bw * 0.14f, top - s * 0.11f)
        path.lineTo(cx + bw * 0.22f, top)
        path.lineTo(right, top)
        path.lineTo(right, bottom)
        path.lineTo(left, bottom)
        path.close()
        canvas.drawPath(path, fillPaint)

        // 中央镂空大镜头圆环 + 实心中心圆
        val lensCy = top + bh * 0.52f
        canvas.drawCircle(cx, lensCy, s * 0.175f, clearFillPaint)
        canvas.drawCircle(cx, lensCy, s * 0.105f, fillPaint)

        // 右上角镂空闪光灯点
        canvas.drawCircle(right - bw * 0.14f, top + bh * 0.22f, s * 0.032f, clearFillPaint)
    }

    private fun drawSolidStore(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 正宗 Win8 Store：实心纯白购物袋 + 拱形提手 + 中央镂空 Windows 四格徽标
        val bw = s * 0.68f
        val bh = s * 0.56f
        val left = cx - bw * 0.5f
        val top = cy - bh * 0.34f
        val right = cx + bw * 0.5f
        val bottom = top + bh

        strokePaint.strokeWidth = s * 0.07f
        rect.set(cx - bw * 0.22f, top - s * 0.18f, cx + bw * 0.22f, top + s * 0.14f)
        canvas.drawArc(rect, 180f, 180f, false, strokePaint)

        canvas.drawRect(left, top, right, bottom, fillPaint)

        // 袋身中央镂空四格窗口
        val wSize = s * 0.135f
        val gap = s * 0.038f
        val wCy = top + bh * 0.52f
        canvas.drawRect(cx - wSize - gap * 0.5f, wCy - wSize - gap * 0.5f, cx - gap * 0.5f, wCy - gap * 0.5f, clearFillPaint)
        canvas.drawRect(cx + gap * 0.5f, wCy - wSize - gap * 0.5f, cx + wSize + gap * 0.5f, wCy - gap * 0.5f, clearFillPaint)
        canvas.drawRect(cx - wSize - gap * 0.5f, wCy + gap * 0.5f, cx - gap * 0.5f, wCy + wSize + gap * 0.5f, clearFillPaint)
        canvas.drawRect(cx + gap * 0.5f, wCy + gap * 0.5f, cx + wSize + gap * 0.5f, wCy + wSize + gap * 0.5f, clearFillPaint)
    }

    private fun drawSolidIeBrowser(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 纯几何精绘 Win8 实心地球经纬浏览器图标（对称饱满、无变形）
        val r = s * 0.36f
        canvas.drawCircle(cx, cy, r, fillPaint)

        clearStrokePaint.strokeWidth = s * 0.048f
        // 中央椭圆经线
        rect.set(cx - r * 0.46f, cy - r * 1.02f, cx + r * 0.46f, cy + r * 1.02f)
        canvas.drawOval(rect, clearStrokePaint)
        // 赤道与南北纬线
        canvas.drawLine(cx - r * 1.02f, cy, cx + r * 1.02f, cy, clearStrokePaint)
        canvas.drawLine(cx - r * 0.90f, cy - r * 0.46f, cx + r * 0.90f, cy - r * 0.46f, clearStrokePaint)
        canvas.drawLine(cx - r * 0.90f, cy + r * 0.46f, cx + r * 0.90f, cy + r * 0.46f, clearStrokePaint)
    }

    private fun drawSolidCalculator(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val bw = s * 0.58f
        val bh = s * 0.74f
        val left = cx - bw * 0.5f
        val top = cy - bh * 0.5f
        val right = cx + bw * 0.5f
        val bottom = top + bh

        canvas.drawRect(left, top, right, bottom, fillPaint)

        // 镂空顶部显示屏
        val pad = bw * 0.13f
        canvas.drawRect(left + pad, top + pad, right - pad, top + bh * 0.29f, clearFillPaint)

        // 镂空 3x3 按键矩阵
        val gridTop = top + bh * 0.38f
        val gridH = bottom - pad - gridTop
        val gridW = bw - pad * 2f
        val gap = bw * 0.08f
        val keyW = (gridW - gap * 2f) / 3f
        val keyH = (gridH - gap * 2f) / 3f
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                val kl = left + pad + c * (keyW + gap)
                val kt = gridTop + r * (keyH + gap)
                canvas.drawRect(kl, kt, kl + keyW, kt + keyH, clearFillPaint)
            }
        }
    }

    private fun drawSolidFiles(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 正宗 Win8 实心文件夹剪影
        val bw = s * 0.74f
        val bh = s * 0.56f
        val left = cx - bw * 0.5f
        val top = cy - bh * 0.46f
        val right = cx + bw * 0.5f
        val bottom = top + bh

        path.reset()
        path.moveTo(left, top - s * 0.06f)
        path.lineTo(left + bw * 0.34f, top - s * 0.06f)
        path.lineTo(left + bw * 0.44f, top + s * 0.04f)
        path.lineTo(right, top + s * 0.04f)
        path.lineTo(right, bottom)
        path.lineTo(left, bottom)
        path.close()
        canvas.drawPath(path, fillPaint)

        // 镂空横条分隔翻页感
        clearStrokePaint.strokeWidth = s * 0.04f
        canvas.drawLine(left + bw * 0.08f, top + bh * 0.28f, right - bw * 0.08f, top + bh * 0.28f, clearStrokePaint)
    }

    private fun drawSolidAlarm(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val r = s * 0.30f
        // 顶部双耳铃铛
        canvas.drawCircle(cx - r * 0.78f, cy - r * 0.78f, r * 0.30f, fillPaint)
        canvas.drawCircle(cx + r * 0.78f, cy - r * 0.78f, r * 0.30f, fillPaint)

        // 实心主表盘
        canvas.drawCircle(cx, cy + s * 0.03f, r, fillPaint)

        // 镂空指针
        clearStrokePaint.strokeWidth = s * 0.055f
        val dialCy = cy + s * 0.03f
        canvas.drawLine(cx, dialCy, cx, dialCy - r * 0.54f, clearStrokePaint)
        canvas.drawLine(cx, dialCy, cx + r * 0.42f, dialCy + r * 0.22f, clearStrokePaint)
    }

    private fun drawSolidSettings(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 正宗 Win8 厚实纯白齿轮 + 中央大镂空圆孔
        val outerR = s * 0.35f
        val teethR = s * 0.28f
        val holeR = s * 0.145f

        strokePaint.strokeWidth = s * 0.125f
        strokePaint.strokeCap = Paint.Cap.BUTT
        for (i in 0 until 8) {
            val rad = Math.toRadians((i * 45).toDouble())
            val sx = cx + (cos(rad) * (teethR * 0.55f)).toFloat()
            val sy = cy + (sin(rad) * (teethR * 0.55f)).toFloat()
            val ex = cx + (cos(rad) * outerR).toFloat()
            val ey = cy + (sin(rad) * outerR).toFloat()
            canvas.drawLine(sx, sy, ex, ey, strokePaint)
        }
        strokePaint.strokeCap = Paint.Cap.ROUND

        canvas.drawCircle(cx, cy, teethR, fillPaint)
        canvas.drawCircle(cx, cy, holeR, clearFillPaint)
    }

    /** 微软 Xbox Music / Windows Phone 官方经典纯白双连音符剪影 */
    private fun drawSolidMusic(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val stemW = s * 0.085f
        val leftX = cx - s * 0.16f
        val rightX = cx + s * 0.20f
        val topLeftY = cy - s * 0.25f
        val topRightY = cy - s * 0.34f
        val botLeftY = cy + s * 0.22f
        val botRightY = cy + s * 0.15f

        // 顶部倾斜粗连梁
        path.reset()
        path.moveTo(leftX - stemW * 0.5f, topLeftY)
        path.lineTo(rightX + stemW * 0.5f, topRightY)
        path.lineTo(rightX + stemW * 0.5f, topRightY + s * 0.13f)
        path.lineTo(leftX - stemW * 0.5f, topLeftY + s * 0.13f)
        path.close()
        canvas.drawPath(path, fillPaint)

        // 两根垂直音符杆
        canvas.drawRect(leftX - stemW * 0.5f, topLeftY, leftX + stemW * 0.5f, botLeftY, fillPaint)
        canvas.drawRect(rightX - stemW * 0.5f, topRightY, rightX + stemW * 0.5f, botRightY, fillPaint)

        // 底部两枚饱满倾斜音符头
        val noteRx = s * 0.135f
        val noteRy = s * 0.10f
        canvas.save()
        canvas.rotate(-18f, leftX - noteRx * 0.55f, botLeftY)
        rect.set(leftX - noteRx * 1.55f, botLeftY - noteRy, leftX + noteRx * 0.45f, botLeftY + noteRy)
        canvas.drawOval(rect, fillPaint)
        canvas.restore()

        canvas.save()
        canvas.rotate(-18f, rightX - noteRx * 0.55f, botRightY)
        rect.set(rightX - noteRx * 1.55f, botRightY - noteRy, rightX + noteRx * 0.45f, botRightY + noteRy)
        canvas.drawOval(rect, fillPaint)
        canvas.restore()
    }

    private fun drawSolidScan(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val r = s * 0.34f
        val arm = r * 0.52f
        strokePaint.strokeWidth = s * 0.075f
        strokePaint.strokeCap = Paint.Cap.SQUARE
        strokePaint.strokeJoin = Paint.Join.MITER

        // 左上角
        path.reset()
        path.moveTo(cx - r, cy - r + arm)
        path.lineTo(cx - r, cy - r)
        path.lineTo(cx - r + arm, cy - r)
        canvas.drawPath(path, strokePaint)

        // 右上角
        path.reset()
        path.moveTo(cx + r - arm, cy - r)
        path.lineTo(cx + r, cy - r)
        path.lineTo(cx + r, cy - r + arm)
        canvas.drawPath(path, strokePaint)

        // 左下角
        path.reset()
        path.moveTo(cx - r, cy + r - arm)
        path.lineTo(cx - r, cy + r)
        path.lineTo(cx - r + arm, cy + r)
        canvas.drawPath(path, strokePaint)

        // 右下角
        path.reset()
        path.moveTo(cx + r - arm, cy + r)
        path.lineTo(cx + r, cy + r)
        path.lineTo(cx + r, cy + r - arm)
        canvas.drawPath(path, strokePaint)

        // 中央扫描横线
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx - r * 0.72f, cy, cx + r * 0.72f, cy, strokePaint)
    }

    private fun drawSolidPayCode(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 极简高辨识度条形付款码
        val totalW = s * 0.70f
        val barH = s * 0.46f
        val left = cx - totalW * 0.5f
        val top = cy - barH * 0.5f
        val bottom = cy + barH * 0.5f
        val bars = listOf(
            0.00f to 0.10f,
            0.16f to 0.22f,
            0.29f to 0.41f,
            0.48f to 0.55f,
            0.62f to 0.76f,
            0.82f to 0.88f,
            0.93f to 1.00f
        )
        for ((a, b) in bars) {
            canvas.drawRect(left + totalW * a, top, left + totalW * b, bottom, fillPaint)
        }
    }

    private fun drawSolidTransitCode(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // 极简扁平公交车剪影（乘车码）
        val w = s * 0.58f
        val h = s * 0.64f
        val left = cx - w * 0.5f
        val top = cy - h * 0.52f
        val right = cx + w * 0.5f
        val bottom = cy + h * 0.36f

        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, s * 0.08f, s * 0.08f, fillPaint)

        // 车窗挖空
        rect.set(left + w * 0.14f, top + h * 0.16f, right - w * 0.14f, top + h * 0.52f)
        canvas.drawRoundRect(rect, s * 0.03f, s * 0.03f, clearFillPaint)

        // 左右前车灯挖空
        val lampR = s * 0.052f
        val lampY = bottom - h * 0.17f
        canvas.drawCircle(left + w * 0.24f, lampY, lampR, clearFillPaint)
        canvas.drawCircle(right - w * 0.24f, lampY, lampR, clearFillPaint)

        // 底部两枚车轮脚
        val legW = w * 0.16f
        val legH = h * 0.13f
        canvas.drawRect(left + w * 0.14f, bottom - 1f, left + w * 0.14f + legW, bottom + legH, fillPaint)
        canvas.drawRect(right - w * 0.14f - legW, bottom - 1f, right - w * 0.14f, bottom + legH, fillPaint)
    }
}
