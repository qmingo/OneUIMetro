package com.oneui.metro.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.oneui.metro.model.HabitTileData

/**
 * Metro 一键习惯打卡动态磁贴视图（如喝水 / 运动 / 吃药 / 背单词）：
 * - 底部带平滑上升的半透明水位进度层
 * - 单击磁贴直接 +1，自动记录连续打卡天数（Streak），跨午夜自动清零开启新一天
 */
class MetroHabitTileView(
    context: Context,
    initialData: HabitTileData,
    private val isSmall: Boolean = false
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private var data: HabitTileData = initialData
    private var waterProgress: Float = computeProgress(initialData)
    private var waterAnimator: ValueAnimator? = null

    private val waterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(66, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val waterLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(130, 255, 255, 255)
        style = Paint.Style.FILL
    }

    private val countTv = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 18f else 30f)
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        maxLines = 1
    }
    private val subTv = TextView(context).apply {
        setTextColor(Color.argb(215, 255, 255, 255))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSmall) 10f else 12f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val titleTv = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding((10 * density).toInt(), 0, (10 * density).toInt(), (7 * density).toInt())
        visibility = if (isSmall) View.GONE else View.VISIBLE
    }
    private val streakTv = TextView(context).apply {
        setTextColor(Color.argb(230, 255, 255, 255))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        setPadding(0, (8 * density).toInt(), (10 * density).toInt(), 0)
        visibility = if (isSmall) View.GONE else View.VISIBLE
    }

    init {
        setWillNotDraw(false)
        val centerCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (if (isSmall) 6 else 18) * density.toInt())
        }
        centerCol.addView(countTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        centerCol.addView(subTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(centerCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(titleTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        addView(streakTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        bindData(initialData, animate = false)
    }

    private fun computeProgress(d: HabitTileData): Float {
        if (d.dailyTarget <= 0) return 0f
        return (d.todayCount.toFloat() / d.dailyTarget.toFloat()).coerceIn(0f, 1f)
    }

    fun bindData(newData: HabitTileData, animate: Boolean = true) {
        data = newData
        val done = newData.todayCount >= newData.dailyTarget
        countTv.text = if (newData.dailyTarget == 1) {
            if (done) "✓" else "0/1"
        } else {
            "${newData.todayCount}/${newData.dailyTarget}"
        }
        subTv.text = when {
            isSmall -> newData.title
            done -> "今日已达成 · 点击继续 +1"
            else -> "点击 +1 ${newData.unit}"
        }
        titleTv.text = newData.title
        streakTv.text = if (newData.streak > 0) "连续 ${newData.streak} 天" else ""

        val target = computeProgress(newData)
        waterAnimator?.cancel()
        if (animate) {
            val start = waterProgress
            waterAnimator = ValueAnimator.ofFloat(start, target).apply {
                duration = 380L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { anim ->
                    waterProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            waterProgress = target
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        waterAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (waterProgress > 0.005f) {
            val w = width.toFloat()
            val h = height.toFloat()
            val fillH = h * waterProgress
            val top = h - fillH
            canvas.drawRect(0f, top, w, h, waterPaint)
            // 仅在未满格时绘制液面亮线；满格已完成时隐藏顶线，保证四边颜色均匀一致
            if (waterProgress < 0.995f) {
                canvas.drawRect(0f, top, w, (top + 2f * density).coerceAtMost(h), waterLinePaint)
            }
        }
        super.onDraw(canvas)
    }
}
