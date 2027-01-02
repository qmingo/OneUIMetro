package com.oneui.metro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MetroCharmBar(
    context: Context,
    private val isPreviewMode: Boolean,
    private val onSearch: () -> Unit,
    private val onAddSpecialTile: () -> Unit,
    private val onOpenSettings: () -> Unit,
    private val onOpenNotificationAccess: () -> Unit,
    private val onBackupRestore: () -> Unit,
    private val onResetLayout: () -> Unit,
    private val onSwitchNative: (() -> Unit)?,
    private val onCheckUpdate: (() -> Unit)? = null,
    private val onDismissed: (() -> Unit)? = null
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val rightStrip = LinearLayout(context)
    private val clockCard = LinearLayout(context)
    private val bigTimeView = TextView(context)
    private val bigDateView = TextView(context)
    private val statusLineView = TextView(context)
    private val charmIconViews = mutableListOf<View>()
    private val charmLabelViews = mutableListOf<TextView>()
    private var updateBadgeDot: View? = null
    private var updateLabelView: TextView? = null
    private var bellStrokePaint: Paint? = null
    private var bottomInsetPx: Int = 0
    private var isLightTheme: Boolean = false

    fun applyTheme(light: Boolean) {
        isLightTheme = light
        setBackgroundColor(if (light) Color.parseColor("#26000000") else Color.parseColor("#44000000"))

        clockCard.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(if (light) Color.parseColor("#F5E5E5E5") else Color.parseColor("#F51F1F1F"))
            setStroke(1, if (light) Color.parseColor("#28000000") else Color.parseColor("#28FFFFFF"))
        }
        bigTimeView.setTextColor(if (light) Color.BLACK else Color.WHITE)
        bigDateView.setTextColor(if (light) Color.parseColor("#262626") else Color.parseColor("#E5E5E5"))
        statusLineView.setTextColor(if (light) Color.parseColor("#525252") else Color.parseColor("#A3A3A3"))

        rightStrip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(if (light) Color.parseColor("#F5E5E5E5") else Color.parseColor("#F51F1F1F"))
            setStroke(1, if (light) Color.parseColor("#24000000") else Color.parseColor("#22FFFFFF"))
        }
        val fgColor = if (light) Color.BLACK else Color.WHITE
        val ringColor = if (light) Color.parseColor("#D8000000") else Color.parseColor("#D8FFFFFF")
        val strokePx = (1.3f * density).toInt().coerceAtLeast(1)

        bellStrokePaint?.color = fgColor
        charmIconViews.forEach { v ->
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(strokePx, ringColor)
            }
            if (v is TextView) v.setTextColor(fgColor) else v.invalidate()
        }
        charmLabelViews.forEach { tv -> tv.setTextColor(fgColor) }
    }

    fun setBottomInset(insetPx: Int) {
        if (bottomInsetPx == insetPx) return
        bottomInsetPx = insetPx.coerceAtLeast(0)
        val lp = clockCard.layoutParams as? LayoutParams ?: return
        lp.bottomMargin = bottomInsetPx + (40 * density).toInt()
        clockCard.layoutParams = lp
    }

    init {
        visibility = View.GONE
        isClickable = true
        setBackgroundColor(Color.parseColor("#44000000"))
        setOnClickListener { hide() }

        buildClockCard()
        buildRightStrip()
    }

    private fun buildClockCard() {
        clockCard.apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.parseColor("#F20A0A0A"))
                setStroke(1, Color.parseColor("#22FFFFFF"))
            }
            val p = (22 * density).toInt()
            setPadding(p, (18 * density).toInt(), (28 * density).toInt(), (18 * density).toInt())
            isClickable = true
        }
        bigTimeView.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        bigDateView.apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        statusLineView.apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, (6 * density).toInt(), 0, 0)
        }
        clockCard.addView(bigTimeView)
        clockCard.addView(bigDateView)
        clockCard.addView(statusLineView)

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            marginStart = (24 * density).toInt()
            bottomMargin = bottomInsetPx + (40 * density).toInt()
        }
        addView(clockCard, lp)
    }

    private fun buildRightStrip() {
        rightStrip.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#EE0A0A0A"))
            isClickable = true
        }

        rightStrip.addView(makeCharmItem("⌕", "搜索") {
            hide()
            onSearch()
        })
        rightStrip.addView(makeCharmItem("+", "添加磁贴") {
            hide()
            onAddSpecialTile()
        })
        rightStrip.addView(makeCharmItem(customIcon = makeBellIconView(), label = "通知磁贴") {
            hide()
            onOpenNotificationAccess()
        })
        rightStrip.addView(makeCharmItem("⇅", "备份布局") {
            hide()
            onBackupRestore()
        })
        rightStrip.addView(makeCharmItem("⊞", "重置磁贴") {
            hide()
            onResetLayout()
        })
        rightStrip.addView(makeCharmItem("⚙", "模块设置") {
            hide()
            onOpenSettings()
        })
        if (!isPreviewMode && onCheckUpdate != null) {
            rightStrip.addView(makeCharmItem("↑", "检查更新", withRedDot = true) {
                hide()
                onCheckUpdate.invoke()
            })
        }
        if (!isPreviewMode && onSwitchNative != null) {
            rightStrip.addView(makeCharmItem("↺", "三星原生") {
                hide()
                onSwitchNative.invoke()
            })
        }

        val stripWidth = (86 * density).toInt()
        addView(rightStrip, LayoutParams(stripWidth, LayoutParams.MATCH_PARENT, Gravity.END))
    }

    private fun makeBellIconView(): View {
        val d = density
        return object : View(context) {
            private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 1.6f * d
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }.also { bellStrokePaint = it }
            private val bellPath = Path()
            private val clapperRect = RectF()

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val cx = width * 0.5f
                val cy = height * 0.5f
                val r = minOf(width, height) * 0.24f

                // 顶部小挂环
                canvas.drawLine(cx, cy - r * 1.18f, cx, cy - r * 0.92f, strokePaint)

                // 铃铛主体轮廓（扁平极简线框）
                bellPath.reset()
                bellPath.moveTo(cx - r * 0.98f, cy + r * 0.58f)
                bellPath.lineTo(cx - r * 0.72f, cy + r * 0.22f)
                bellPath.lineTo(cx - r * 0.72f, cy - r * 0.22f)
                bellPath.cubicTo(
                    cx - r * 0.72f, cy - r * 0.76f,
                    cx - r * 0.36f, cy - r * 0.92f,
                    cx, cy - r * 0.92f
                )
                bellPath.cubicTo(
                    cx + r * 0.36f, cy - r * 0.92f,
                    cx + r * 0.72f, cy - r * 0.76f,
                    cx + r * 0.72f, cy - r * 0.22f
                )
                bellPath.lineTo(cx + r * 0.72f, cy + r * 0.22f)
                bellPath.lineTo(cx + r * 0.98f, cy + r * 0.58f)
                bellPath.close()
                canvas.drawPath(bellPath, strokePaint)

                // 底部铃舌圆弧
                clapperRect.set(cx - r * 0.28f, cy + r * 0.58f - r * 0.14f, cx + r * 0.28f, cy + r * 0.98f)
                canvas.drawArc(clapperRect, 10f, 160f, false, strokePaint)
            }
        }
    }

    private fun makeCharmItem(
        glyph: String? = null,
        label: String,
        customIcon: View? = null,
        withRedDot: Boolean = false,
        onClick: () -> Unit
    ): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (11 * density).toInt(), 0, (11 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setOnClickListener { onClick() }
        }
        val circleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke((1.3f * density).toInt().coerceAtLeast(1), Color.parseColor("#CCFFFFFF"))
        }
        val iconView: View = customIcon?.apply {
            background = circleBg
        } ?: TextView(context).apply {
            text = glyph.orEmpty()
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            background = circleBg
        }
        val text = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, (6 * density).toInt(), 0, 0)
        }
        charmIconViews.add(iconView)
        charmLabelViews.add(text)
        val size = (42 * density).toInt()
        if (withRedDot) {
            val iconWrap = FrameLayout(context)
            iconWrap.addView(iconView, LayoutParams(size, size, Gravity.CENTER))
            val dotSize = (9 * density).toInt()
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#EF4444"))
                    setStroke((1.2f * density).toInt().coerceAtLeast(1), Color.WHITE)
                }
                visibility = View.GONE
            }
            updateBadgeDot = dot
            updateLabelView = text
            iconWrap.addView(dot, LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.END).apply {
                topMargin = (1 * density).toInt()
                marginEnd = (1 * density).toInt()
            })
            box.addView(iconWrap, LinearLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER_HORIZONTAL })
        } else {
            box.addView(iconView, LinearLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        box.addView(text, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return box
    }

    fun setHasUpdate(hasUpdate: Boolean, tagName: String? = null) {
        updateBadgeDot?.visibility = if (hasUpdate) View.VISIBLE else View.GONE
        updateLabelView?.text = if (hasUpdate && !tagName.isNullOrBlank()) "新版本" else "检查更新"
    }

    fun show() {
        val now = Date()
        val locale = Locale.getDefault()
        bigTimeView.text = SimpleDateFormat("HH:mm", locale).format(now)
        bigDateView.text = SimpleDateFormat("EEEE · M月d日", locale).format(now)
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        statusLineView.text = if (level >= 0) "OneUI Metro  ·  电量 $level%" else "OneUI Metro"

        visibility = View.VISIBLE
        alpha = 0f
        rightStrip.translationX = 96 * density
        clockCard.translationY = 40 * density
        animate().alpha(1f).setDuration(180L).start()
        rightStrip.animate().translationX(0f).setDuration(220L).setInterpolator(DecelerateInterpolator()).start()
        clockCard.animate().translationY(0f).setDuration(240L).setInterpolator(DecelerateInterpolator()).start()
    }

    fun hide(): Boolean {
        if (visibility != View.VISIBLE) return false
        rightStrip.animate().translationX(96 * density).setDuration(150L).start()
        animate().alpha(0f).setDuration(150L).withEndAction {
            visibility = View.GONE
            onDismissed?.invoke()
        }.start()
        return true
    }

    fun isShowing(): Boolean = visibility == View.VISIBLE
}
