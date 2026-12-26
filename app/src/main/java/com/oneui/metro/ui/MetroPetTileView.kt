package com.oneui.metro.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.OvershootInterpolator
import com.oneui.metro.model.PetKind
import kotlin.math.sin

/**
 * Metro 极简电子宠物动态磁贴视图：
 * - 纯白极简矢量剪影，100% 契合 WP8 / Win8 扁平美学
 * - 实时联动手机状态：充电睡觉 / 低电量求投喂 / 雨雪天撑小白伞 / 听歌戴耳机 / 点击摸头冒爱心
 * - 极致省电：仅在亮屏且处于可见区时低频眨眼，离屏/息屏完全静止
 */
class MetroPetTileView(
    context: Context,
    private var petKind: PetKind = PetKind.CAT,
    private var petName: String = "小猫"
) : View(context) {

    enum class Mood { NORMAL, CHARGING, LOW_BATTERY, RAINING, MUSIC, HAPPY }

    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val visibleRect = Rect()

    private var isActive = false
    private var isCharging = false
    private var batteryLevel = 100
    private var isRaining = false
    private var isMusicPlaying = false
    private var happyUntilMs = 0L

    private var blinkClosed = false
    private var beatPhase = 0f
    private var heartProgress = 0f
    private var bounceScale = 1f
    private var tapAnimator: ValueAnimator? = null

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val softFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(46, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val statusTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 255, 255, 255)
        textSize = 11f * density
    }
    private val path = Path()
    private val oval = RectF()

    private val idleRunnable = object : Runnable {
        override fun run() {
            if (!isActive) return
            if (isAttachedToWindow && isShown && getGlobalVisibleRect(visibleRect) && visibleRect.width() > 0) {
                val now = System.currentTimeMillis()
                if (now > happyUntilMs) {
                    blinkClosed = !blinkClosed
                    beatPhase = (beatPhase + 1f) % 4f
                    invalidate()
                    if (blinkClosed) {
                        handler.postDelayed(this, 160L)
                        return
                    }
                }
            }
            val interval = if (isMusicPlaying) 900L else 2_800L
            handler.postDelayed(this, interval)
        }
    }

    fun updatePet(kind: PetKind, name: String) {
        petKind = kind
        petName = name
        invalidate()
    }

    fun updateEnvironment(charging: Boolean, batteryPct: Int, raining: Boolean, musicPlaying: Boolean) {
        val changed = isCharging != charging || batteryLevel != batteryPct ||
            isRaining != raining || isMusicPlaying != musicPlaying
        isCharging = charging
        batteryLevel = batteryPct
        isRaining = raining
        isMusicPlaying = musicPlaying
        if (changed) invalidate()
    }

    fun setActive(active: Boolean) {
        if (isActive == active) return
        isActive = active
        handler.removeCallbacks(idleRunnable)
        if (!active) {
            tapAnimator?.cancel()
            blinkClosed = false
            heartProgress = 0f
            bounceScale = 1f
        } else {
            handler.postDelayed(idleRunnable, 1_400L)
        }
    }

    /** 点击摸头互动：冒出爱心 + 开心表情 + 轻弹跳 */
    fun triggerPetTap() {
        happyUntilMs = System.currentTimeMillis() + 2_200L
        blinkClosed = false
        tapAnimator?.cancel()
        tapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            interpolator = OvershootInterpolator(1.3f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                heartProgress = t
                bounceScale = 1f + 0.11f * sin(t * Math.PI).toFloat()
                invalidate()
            }
            start()
        }
    }

    private fun currentMood(): Mood {
        if (System.currentTimeMillis() < happyUntilMs) return Mood.HAPPY
        if (isMusicPlaying) return Mood.MUSIC
        if (isCharging) return Mood.CHARGING
        if (batteryLevel in 1..20) return Mood.LOW_BATTERY
        if (isRaining) return Mood.RAINING
        return Mood.NORMAL
    }

    override fun onDetachedFromWindow() {
        setActive(false)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val mood = currentMood()
        val unit = minOf(w, h)
        val cx = w * 0.5f
        val cy = h * 0.45f
        val r = unit * 0.25f
        strokePaint.strokeWidth = (unit * 0.032f).coerceIn(2f * density, 4.2f * density)

        canvas.save()
        val musicBob = if (mood == Mood.MUSIC) ((if (beatPhase.toInt() % 2 == 0) -2.2f else 2.2f) * density) else 0f
        canvas.translate(0f, musicBob)
        canvas.scale(bounceScale, bounceScale, cx, cy)

        // 宠物主体剪影
        when (petKind) {
            PetKind.CAT -> drawCat(canvas, cx, cy, r, mood)
            PetKind.DOG -> drawDog(canvas, cx, cy, r, mood)
            PetKind.GHOST -> drawGhost(canvas, cx, cy, r, mood)
            PetKind.ASTRO -> drawAstro(canvas, cx, cy, r, mood)
        }

        // 状态装饰物
        when (mood) {
            Mood.MUSIC -> drawHeadphones(canvas, cx, cy, r)
            Mood.RAINING -> drawUmbrella(canvas, cx + r * 0.78f, cy - r * 0.72f, r * 0.68f)
            Mood.CHARGING -> drawZzzAndBolt(canvas, cx + r * 0.9f, cy - r * 0.65f, r)
            Mood.LOW_BATTERY -> drawSweatDrop(canvas, cx + r * 0.85f, cy - r * 0.45f, r * 0.28f)
            Mood.HAPPY -> drawFloatingHeart(canvas, cx, cy - r * 1.05f - heartProgress * r * 0.55f, r * 0.34f, 1f - heartProgress * 0.65f)
            Mood.NORMAL -> Unit
        }
        canvas.restore()

        // 左下角极简标题 + 右下角心情短词（仅非极小尺寸展示）
        if (unit >= 86f * density) {
            statusTextPaint.textSize = (11.5f * density).coerceAtMost(unit * 0.11f)
            statusTextPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(petName, 10f * density, h - 8f * density, statusTextPaint)

            val moodLabel = when (mood) {
                Mood.HAPPY -> "开心 ♥"
                Mood.MUSIC -> "听歌中 ♪"
                Mood.CHARGING -> "充电打盹"
                Mood.LOW_BATTERY -> "饿了 $batteryLevel%"
                Mood.RAINING -> "带伞咯"
                Mood.NORMAL -> ""
            }
            if (moodLabel.isNotEmpty()) {
                statusTextPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(moodLabel, w - 10f * density, h - 8f * density, statusTextPaint)
            }
        }
    }

    private fun drawCat(canvas: Canvas, cx: Float, cy: Float, r: Float, mood: Mood) {
        // 尖猫耳
        path.reset()
        path.moveTo(cx - r * 0.82f, cy - r * 0.32f)
        path.lineTo(cx - r * 0.68f, cy - r * 1.10f)
        path.lineTo(cx - r * 0.16f, cy - r * 0.78f)
        path.moveTo(cx + r * 0.82f, cy - r * 0.32f)
        path.lineTo(cx + r * 0.68f, cy - r * 1.10f)
        path.lineTo(cx + r * 0.16f, cy - r * 0.78f)
        canvas.drawPath(path, strokePaint)

        // 圆润猫脸轮廓
        oval.set(cx - r, cy - r * 0.82f, cx + r, cy + r * 0.82f)
        canvas.drawOval(oval, softFillPaint)
        canvas.drawOval(oval, strokePaint)

        // 胡须
        canvas.drawLine(cx - r * 1.24f, cy + r * 0.02f, cx - r * 0.78f, cy + r * 0.08f, strokePaint)
        canvas.drawLine(cx - r * 1.20f, cy + r * 0.26f, cx - r * 0.76f, cy + r * 0.22f, strokePaint)
        canvas.drawLine(cx + r * 1.24f, cy + r * 0.02f, cx + r * 0.78f, cy + r * 0.08f, strokePaint)
        canvas.drawLine(cx + r * 1.20f, cy + r * 0.26f, cx + r * 0.76f, cy + r * 0.22f, strokePaint)

        drawEyesAndMouth(canvas, cx, cy, r, mood)
    }

    private fun drawDog(canvas: Canvas, cx: Float, cy: Float, r: Float, mood: Mood) {
        // 柴犬饱满三角耳
        path.reset()
        path.moveTo(cx - r * 0.90f, cy - r * 0.18f)
        path.lineTo(cx - r * 0.72f, cy - r * 1.05f)
        path.lineTo(cx - r * 0.12f, cy - r * 0.76f)
        path.moveTo(cx + r * 0.90f, cy - r * 0.18f)
        path.lineTo(cx + r * 0.72f, cy - r * 1.05f)
        path.lineTo(cx + r * 0.12f, cy - r * 0.76f)
        canvas.drawPath(path, strokePaint)

        // 脸颊偏宽
        oval.set(cx - r * 1.06f, cy - r * 0.78f, cx + r * 1.06f, cy + r * 0.84f)
        canvas.drawOval(oval, softFillPaint)
        canvas.drawOval(oval, strokePaint)

        // 小圆鼻头
        canvas.drawCircle(cx, cy + r * 0.12f, r * 0.10f, fillPaint)
        drawEyesAndMouth(canvas, cx, cy - r * 0.04f, r, mood)
    }

    private fun drawGhost(canvas: Canvas, cx: Float, cy: Float, r: Float, mood: Mood) {
        path.reset()
        oval.set(cx - r * 0.86f, cy - r * 0.96f, cx + r * 0.86f, cy + r * 0.60f)
        path.arcTo(oval, 180f, 180f, false)
        path.lineTo(cx + r * 0.86f, cy + r * 0.84f)
        path.lineTo(cx + r * 0.42f, cy + r * 0.56f)
        path.lineTo(cx, cy + r * 0.86f)
        path.lineTo(cx - r * 0.42f, cy + r * 0.56f)
        path.lineTo(cx - r * 0.86f, cy + r * 0.84f)
        path.close()
        canvas.drawPath(path, softFillPaint)
        canvas.drawPath(path, strokePaint)

        drawEyesAndMouth(canvas, cx, cy - r * 0.12f, r * 0.88f, mood)
    }

    private fun drawAstro(canvas: Canvas, cx: Float, cy: Float, r: Float, mood: Mood) {
        // 头盔外圈
        canvas.drawCircle(cx, cy, r * 0.96f, softFillPaint)
        canvas.drawCircle(cx, cy, r * 0.96f, strokePaint)
        // 面罩圆角矩形
        oval.set(cx - r * 0.66f, cy - r * 0.46f, cx + r * 0.66f, cy + r * 0.42f)
        canvas.drawRoundRect(oval, r * 0.34f, r * 0.34f, strokePaint)
        // 头顶天线
        canvas.drawLine(cx, cy - r * 0.96f, cx, cy - r * 1.24f, strokePaint)
        canvas.drawCircle(cx, cy - r * 1.28f, r * 0.11f, fillPaint)

        drawEyesAndMouth(canvas, cx, cy - r * 0.02f, r * 0.72f, mood)
    }

    private fun drawEyesAndMouth(canvas: Canvas, cx: Float, cy: Float, r: Float, mood: Mood) {
        val ex = r * 0.36f
        val ey = cy - r * 0.08f
        val er = r * 0.11f

        when {
            mood == Mood.HAPPY -> {
                // 弯弯笑眼 ^ ^
                oval.set(cx - ex - er * 1.4f, ey - er, cx - ex + er * 1.4f, ey + er * 1.4f)
                canvas.drawArc(oval, 190f, 160f, false, strokePaint)
                oval.set(cx + ex - er * 1.4f, ey - er, cx + ex + er * 1.4f, ey + er * 1.4f)
                canvas.drawArc(oval, 190f, 160f, false, strokePaint)
            }
            mood == Mood.CHARGING || blinkClosed -> {
                // 闭眼睡觉 - -
                canvas.drawLine(cx - ex - er * 1.3f, ey, cx - ex + er * 1.3f, ey, strokePaint)
                canvas.drawLine(cx + ex - er * 1.3f, ey, cx + ex + er * 1.3f, ey, strokePaint)
            }
            mood == Mood.LOW_BATTERY -> {
                // 委屈 > <
                canvas.drawLine(cx - ex - er, ey - er, cx - ex + er, ey, strokePaint)
                canvas.drawLine(cx - ex - er, ey + er, cx - ex + er, ey, strokePaint)
                canvas.drawLine(cx + ex + er, ey - er, cx + ex - er, ey, strokePaint)
                canvas.drawLine(cx + ex + er, ey + er, cx + ex - er, ey, strokePaint)
            }
            else -> {
                canvas.drawCircle(cx - ex, ey, er, fillPaint)
                canvas.drawCircle(cx + ex, ey, er, fillPaint)
            }
        }

        // 嘴巴
        val my = cy + r * 0.28f
        when (mood) {
            Mood.LOW_BATTERY -> {
                oval.set(cx - r * 0.18f, my, cx + r * 0.18f, my + r * 0.22f)
                canvas.drawArc(oval, 200f, 140f, false, strokePaint)
            }
            Mood.CHARGING -> {
                canvas.drawCircle(cx, my + r * 0.04f, r * 0.07f, strokePaint)
            }
            else -> {
                oval.set(cx - r * 0.20f, my - r * 0.12f, cx + r * 0.20f, my + r * 0.14f)
                canvas.drawArc(oval, 15f, 150f, false, strokePaint)
            }
        }
    }

    private fun drawHeadphones(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        oval.set(cx - r * 1.18f, cy - r * 1.15f, cx + r * 1.18f, cy + r * 0.95f)
        canvas.drawArc(oval, 185f, 170f, false, strokePaint)
        oval.set(cx - r * 1.32f, cy - r * 0.30f, cx - r * 1.00f, cy + r * 0.28f)
        canvas.drawRoundRect(oval, r * 0.14f, r * 0.14f, fillPaint)
        oval.set(cx + r * 1.00f, cy - r * 0.30f, cx + r * 1.32f, cy + r * 0.28f)
        canvas.drawRoundRect(oval, r * 0.14f, r * 0.14f, fillPaint)
    }

    private fun drawUmbrella(canvas: Canvas, ux: Float, uy: Float, ur: Float) {
        oval.set(ux - ur, uy - ur * 0.7f, ux + ur, uy + ur * 0.7f)
        canvas.drawArc(oval, 180f, 180f, true, softFillPaint)
        canvas.drawArc(oval, 180f, 180f, false, strokePaint)
        canvas.drawLine(ux - ur, uy, ux + ur, uy, strokePaint)
        canvas.drawLine(ux, uy, ux, uy + ur * 0.95f, strokePaint)
    }

    private fun drawZzzAndBolt(canvas: Canvas, x: Float, y: Float, r: Float) {
        statusTextPaint.textSize = (r * 0.45f).coerceIn(10f * density, 16f * density)
        statusTextPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("Zzz", x, y, statusTextPaint)
    }

    private fun drawSweatDrop(canvas: Canvas, x: Float, y: Float, sr: Float) {
        path.reset()
        path.moveTo(x, y - sr * 1.3f)
        path.quadTo(x + sr, y + sr * 0.2f, x, y + sr)
        path.quadTo(x - sr, y + sr * 0.2f, x, y - sr * 1.3f)
        canvas.drawPath(path, fillPaint)
    }

    private fun drawFloatingHeart(canvas: Canvas, x: Float, y: Float, hr: Float, alpha: Float) {
        val prev = fillPaint.alpha
        fillPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        path.reset()
        path.moveTo(x, y + hr * 0.9f)
        path.cubicTo(x - hr * 1.3f, y + hr * 0.1f, x - hr * 1.1f, y - hr * 0.9f, x, y - hr * 0.25f)
        path.cubicTo(x + hr * 1.1f, y - hr * 0.9f, x + hr * 1.3f, y + hr * 0.1f, x, y + hr * 0.9f)
        canvas.drawPath(path, fillPaint)
        fillPaint.alpha = prev
    }
}
