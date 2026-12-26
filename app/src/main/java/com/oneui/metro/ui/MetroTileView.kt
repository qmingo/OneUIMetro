package com.oneui.metro.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.oneui.metro.model.LiveNotice
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.ThemeStyle
import com.oneui.metro.model.TileSize
import kotlin.math.roundToInt

class MetroTileView(
    context: Context,
    val title: String,
    val isLiveCard: Boolean = false
) : FrameLayout(context) {

    enum class LiveAnimMode { FLIP_3D, PEEK_SLIDE }

    private val density = resources.displayMetrics.density
    private val frontContainer = FrameLayout(context)
    private val backContainer = FrameLayout(context)
    private val badgeView = TextView(context)
    private val unpinCornerBtn = TextView(context)
    private val resizeCornerBtn = TextView(context)
    private val selectionBorderView = View(context)

    var onCornerResizeClick: (() -> Unit)? = null
    var onCornerUnpinClick: (() -> Unit)? = null
    var onDragStartRequest: (() -> Unit)? = null
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var dragTriggered = false
    private var readyToDragInCurrentTouch = false

    /** 长按触发瞬间调用：震动反馈 + 锁住外层滚动容器，手指不松开即可无缝开拖 */
    fun notifyLongPressEnteredEdit() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        parent?.requestDisallowInterceptTouchEvent(true)
        dragDownX = lastTouchX
        dragDownY = lastTouchY
        dragTriggered = false
        readyToDragInCurrentTouch = true
    }

    private var showingBack = false
    private var hasBackContent = false
    private var baseColor: Int = Color.parseColor("#0078D7")
    private var animMode: LiveAnimMode = LiveAnimMode.FLIP_3D

    private var isFlipping = false
    private var isPressedTilt = false
    private var gyroSheenActive = false
    private var gyroSheenX = 0f
    private var gyroSheenY = 0f
    private val gyroSheenPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val gyroBorderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private var isEditSelected = false
    private var wp7VisualMode = false
    private var wp8FlatMode = false
    private var forceOpaqueTile = false
    private var activeAnimator: ObjectAnimator? = null
    private var appIconView: ImageView? = null
    private var appSubtitleView: TextView? = null
    private var currentTileSize: TileSize = TileSize.MEDIUM

    private val backTitleView = TextView(context)
    private val backDetailView = TextView(context)
    private var defaultBackTitle: String = ""
    private var defaultBackDetail: String = ""

    init {
        isClickable = true
        isFocusable = true
        clipChildren = true
        clipToPadding = false
        cameraDistance = 9000f * density

        addView(frontContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(backContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        backContainer.visibility = View.GONE

        setupBackTemplate()
        setupBadges()
    }

    private fun setupBackTemplate() {
        val pad = (12 * density).toInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        backTitleView.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        backDetailView.apply {
            setTextColor(Color.parseColor("#E6F0FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        box.addView(backTitleView)
        box.addView(backDetailView)
        backContainer.addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun setupBadges() {
        badgeView.apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            visibility = View.GONE
            setPadding(0, 0, (10 * density).toInt(), (6 * density).toInt())
        }
        addView(
            badgeView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
        )

        selectionBorderView.visibility = View.GONE
        addView(selectionBorderView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val cornerBtnSize = (26 * density).toInt()
        val cornerMargin = (4 * density).toInt()
        unpinCornerBtn.apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F2FFFFFF"))
            }
            visibility = View.GONE
            setOnClickListener { onCornerUnpinClick?.invoke() }
        }
        addView(
            unpinCornerBtn,
            LayoutParams(cornerBtnSize, cornerBtnSize, Gravity.TOP or Gravity.END).apply {
                topMargin = cornerMargin
                marginEnd = cornerMargin
            }
        )

        resizeCornerBtn.apply {
            text = "↘"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F2FFFFFF"))
            }
            visibility = View.GONE
            setOnClickListener { onCornerResizeClick?.invoke() }
        }
        addView(
            resizeCornerBtn,
            LayoutParams(cornerBtnSize, cornerBtnSize, Gravity.BOTTOM or Gravity.END).apply {
                bottomMargin = cornerMargin
                marginEnd = cornerMargin
            }
        )
    }

    fun setLiveAnimMode(mode: LiveAnimMode) {
        animMode = mode
    }

    /** 启用 1:1 WP8 / 8.1 视觉模式：0dp 绝对纯平直角（无左右光泽与亮边），支持按不透明度透出背景 */
    fun setWp8FlatMode(enabled: Boolean) {
        wp8FlatMode = enabled
    }

    /** 单磁贴独立锁定实色（忽略 WP8 透底与全局半透明设置，保留品牌实色） */
    fun setForceOpaque(enabled: Boolean) {
        forceOpaqueTile = enabled
    }

    /** 拖拽换位/入夹时的目标槽位高亮边框预览 */
    fun setDragDropHighlight(highlighted: Boolean, accentColor: Int) {
        if (highlighted) {
            selectionBorderView.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(42, 255, 255, 255))
                setStroke((2.5f * density).toInt().coerceAtLeast(3), Color.WHITE)
            }
            selectionBorderView.visibility = View.VISIBLE
            animate().scaleX(1.03f).scaleY(1.03f).setDuration(120L).start()
        } else if (!isEditSelected) {
            selectionBorderView.visibility = View.GONE
            animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
        } else {
            setSelectedForEdit(true, accentColor, currentTileSize)
        }
    }

    /** 启用 1:1 WP7 视觉模式：有未读时图标与超大等高数字并排居中、纯平绝对直角实色无渐变 */
    fun setWp7Mode(enabled: Boolean) {
        wp7VisualMode = enabled
        val lp = badgeView.layoutParams as? LayoutParams ?: return
        if (enabled) {
            lp.gravity = Gravity.CENTER_VERTICAL or Gravity.END
            badgeView.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            badgeView.setPadding(0, 0, (18 * density).toInt(), (10 * density).toInt())
            badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f)
        } else {
            lp.gravity = Gravity.BOTTOM or Gravity.END
            badgeView.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            badgeView.setPadding(0, 0, (10 * density).toInt(), (6 * density).toInt())
            badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (currentTileSize == TileSize.SMALL) 13f else 20f)
        }
        badgeView.layoutParams = lp
    }

    private fun shiftFrontIconForWp7Badge(hasBadge: Boolean) {
        if (!wp7VisualMode) return
        val firstChild = frontContainer.getChildAt(0) as? FrameLayout
        val iconChild = firstChild?.getChildAt(0) ?: appIconView
        iconChild?.translationX = if (hasBadge) -24 * density else 0f
    }

    fun setBackLiveContent(headline: String, detail: String) {
        hasBackContent = true
        defaultBackTitle = headline
        defaultBackDetail = detail
        backTitleView.text = headline
        backDetailView.text = detail
    }

    fun clearBackLiveContent() {
        defaultBackTitle = ""
        defaultBackDetail = ""
        hasBackContent = false
        if (showingBack) resetToFront()
    }

    fun applyLiveNotice(notice: LiveNotice?) {
        if (notice == null || notice.count <= 0) {
            badgeView.visibility = View.GONE
            shiftFrontIconForWp7Badge(false)
            appSubtitleView?.apply {
                text = ""
                visibility = View.GONE
            }
            if (defaultBackTitle.isNotEmpty() || defaultBackDetail.isNotEmpty()) {
                backTitleView.text = defaultBackTitle
                backDetailView.text = defaultBackDetail
                hasBackContent = true
            } else {
                hasBackContent = false
                if (showingBack) resetToFront()
            }
            return
        }

        badgeView.text = if (notice.count > 99) "99+" else notice.count.toString()
        badgeView.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            when {
                wp7VisualMode -> if (notice.count >= 10) 38f else 48f
                currentTileSize == TileSize.SMALL -> 13f
                else -> 20f
            }
        )
        badgeView.visibility = View.VISIBLE
        shiftFrontIconForWp7Badge(true)

        // 宽磁贴正面直接显示发信人与消息摘要（无通知时克制留白）
        val previewLine = when {
            notice.title.isNotBlank() && notice.text.isNotBlank() -> "${notice.title}: ${notice.text}"
            notice.text.isNotBlank() -> notice.text
            notice.title.isNotBlank() -> notice.title
            else -> "${notice.count} 条新消息"
        }
        appSubtitleView?.apply {
            text = previewLine
            visibility = View.VISIBLE
        }

        if (currentTileSize != TileSize.SMALL) {
            val head = notice.title.ifBlank { title }
            val body = notice.text.ifBlank { "${notice.count} 条新通知" }
            backTitleView.text = head
            backDetailView.text = body
            hasBackContent = true
        }
    }

    fun setSelectedForEdit(selected: Boolean, accentColor: Int, tileSize: TileSize = currentTileSize) {
        isEditSelected = selected
        currentTileSize = tileSize
        if (selected) {
            selectionBorderView.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.TRANSPARENT)
                setStroke((2.2f * density).toInt().coerceAtLeast(2), Color.WHITE)
            }
            selectionBorderView.visibility = View.VISIBLE
            // 取消固定统一收敛到操作栏，小磁贴上仅保留右下角缩放按钮，彻底防误触
            unpinCornerBtn.visibility = View.GONE
            resizeCornerBtn.text = if (tileSize == TileSize.LARGE) "↖" else "↘"
            resizeCornerBtn.visibility = View.VISIBLE
            animate().scaleX(0.95f).scaleY(0.95f).setDuration(140L).start()
        } else {
            selectionBorderView.visibility = View.GONE
            unpinCornerBtn.visibility = View.GONE
            resizeCornerBtn.visibility = View.GONE
            animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
        }
    }

    fun setAppContent(
        icon: Drawable?,
        size: TileSize,
        subtitle: String? = null
    ) {
        currentTileSize = size
        appSubtitleView = null
        frontContainer.removeAllViews()
        when (size) {
            TileSize.WIDE -> {
                val pad = (16 * density).toInt()
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(pad, pad, pad, pad)
                }
                val iconSize = (60 * density).toInt()
                val iv = ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                appIconView = iv
                row.addView(iv, LinearLayout.LayoutParams(iconSize, iconSize))

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding((16 * density).toInt(), 0, (24 * density).toInt(), 0)
                }
                val titleTv = TextView(context).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val subTv = TextView(context).apply {
                    text = subtitle.orEmpty()
                    setTextColor(Color.parseColor("#E2EFFF"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, (3 * density).toInt(), 0, 0)
                    visibility = if (subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
                }
                appSubtitleView = subTv
                textCol.addView(titleTv)
                textCol.addView(subTv)
                row.addView(textCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                frontContainer.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            TileSize.LARGE -> {
                val iconSize = (108 * density).toInt()
                val iv = ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                appIconView = iv
                val ivLp = LayoutParams(iconSize, iconSize, Gravity.CENTER).apply {
                    bottomMargin = (14 * density).toInt()
                }
                frontContainer.addView(iv, ivLp)

                val tv = TextView(context).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding((16 * density).toInt(), 0, (42 * density).toInt(), (12 * density).toInt())
                }
                frontContainer.addView(
                    tv,
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
                )
            }

            TileSize.MEDIUM -> {
                val iconSize = ((if (wp7VisualMode) 64 else 44) * density).toInt()
                val iv = ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                appIconView = iv
                val ivLp = LayoutParams(iconSize, iconSize, Gravity.CENTER).apply {
                    bottomMargin = ((if (wp7VisualMode) 10 else 8) * density).toInt()
                }
                frontContainer.addView(iv, ivLp)

                val tv = TextView(context).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (wp7VisualMode) 14f else 11.5f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding((12 * density).toInt(), 0, (14 * density).toInt(), (8 * density).toInt())
                }
                frontContainer.addView(
                    tv,
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
                )
            }

            TileSize.SMALL -> {
                val iconSize = (32 * density).toInt()
                val iv = ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                appIconView = iv
                frontContainer.addView(iv, LayoutParams(iconSize, iconSize, Gravity.CENTER))
            }
        }
    }

    fun updateAppIcon(icon: Drawable?) {
        appIconView?.setImageDrawable(icon)
    }

    fun setCustomFrontView(view: View) {
        appIconView = null
        frontContainer.removeAllViews()
        frontContainer.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setCustomBackView(view: View) {
        hasBackContent = true
        backContainer.removeAllViews()
        backContainer.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun applyStyle(config: MetroConfig, assignedColor: Int) {
        baseColor = assignedColor
        if (wp7VisualMode) {
            // 1:1 复刻 Windows Phone 7：绝对纯平实色、0dp 锐利直角、无玻璃渐变、无外框
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(Color.rgb(Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor)))
            }
            backContainer.setBackgroundColor(Color.argb(32, 0, 0, 0))
            return
        }
        if (wp8FlatMode) {
            // 1:1 复刻 Windows Phone 8：绝对纯平 0dp 直角，磁贴内部按不透明度透出底层视差壁纸（0% 即全透明窗格）
            val pct = config.tileAlphaPercent.coerceIn(0, 100)
            val wp8Alpha = when {
                forceOpaqueTile -> 255
                pct == 0 -> 0
                config.theme == ThemeStyle.FLUENT_ACRYLIC -> (pct * 1.20f).roundToInt().coerceIn(0, 150)
                pct >= 98 -> 255
                else -> (pct * 1.72f).roundToInt().coerceIn(0, 205)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(Color.argb(wp8Alpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor)))
            }
            backContainer.setBackgroundColor(Color.argb(if (wp8Alpha == 0) 48 else 32, 0, 0, 0))
            return
        }
        val alpha = if (forceOpaqueTile) {
            255
        } else {
            when (config.theme) {
                ThemeStyle.CLASSIC_METRO -> (config.tileAlphaPercent * 2.55f).roundToInt().coerceIn(155, 255)
                ThemeStyle.FLUENT_ACRYLIC -> (config.tileAlphaPercent * 1.45f).roundToInt().coerceIn(55, 165)
                ThemeStyle.ONEUI_FUSION -> (config.tileAlphaPercent * 2.40f).roundToInt().coerceIn(130, 245)
            }
        }
        val effectiveRadiusDp = when (config.theme) {
            ThemeStyle.CLASSIC_METRO -> config.cornerRadiusDp.coerceAtMost(4)
            ThemeStyle.FLUENT_ACRYLIC -> config.cornerRadiusDp
            ThemeStyle.ONEUI_FUSION -> maxOf(config.cornerRadiusDp, 12)
        }

        val r = Color.red(baseColor)
        val g = Color.green(baseColor)
        val b = Color.blue(baseColor)

        val drawable = when (config.theme) {
            ThemeStyle.FLUENT_ACRYLIC -> {
                val topColor = Color.argb(
                    (alpha + 24).coerceAtMost(200),
                    (r + 22).coerceAtMost(255),
                    (g + 22).coerceAtMost(255),
                    (b + 26).coerceAtMost(255)
                )
                val bottomColor = Color.argb(alpha, r, g, b)
                GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(topColor, bottomColor)).apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = effectiveRadiusDp * density
                    setStroke((1.1f * density).toInt().coerceAtLeast(1), Color.parseColor("#66FFFFFF"))
                }
            }
            ThemeStyle.ONEUI_FUSION -> {
                val topColor = Color.argb(
                    alpha,
                    (r + 12).coerceAtMost(255),
                    (g + 12).coerceAtMost(255),
                    (b + 12).coerceAtMost(255)
                )
                val bottomColor = Color.argb(
                    alpha,
                    (r - 10).coerceAtLeast(0),
                    (g - 10).coerceAtLeast(0),
                    (b - 10).coerceAtLeast(0)
                )
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topColor, bottomColor)).apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = effectiveRadiusDp * density
                    setStroke((0.8f * density).toInt().coerceAtLeast(1), Color.parseColor("#2AFFFFFF"))
                }
            }
            ThemeStyle.CLASSIC_METRO -> {
                // Win8 官方标志性由左至右水平微光泽 + 极细 1px 亮边
                val leftColor = Color.argb(
                    alpha,
                    (r - 6).coerceAtLeast(0),
                    (g - 6).coerceAtLeast(0),
                    (b - 6).coerceAtLeast(0)
                )
                val rightColor = Color.argb(
                    alpha,
                    (r + 12).coerceAtMost(255),
                    (g + 12).coerceAtMost(255),
                    (b + 12).coerceAtMost(255)
                )
                GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(leftColor, rightColor)).apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = effectiveRadiusDp * density
                    setStroke(1, Color.parseColor("#28FFFFFF"))
                }
            }
        }
        background = drawable
        backContainer.setBackgroundColor(Color.argb(40, 0, 0, 0))
    }

    fun canFlip(): Boolean = hasBackContent && width > 0 && height > 0 && !isFlipping && !isPressedTilt && !isEditSelected

    fun resetToFront() {
        cancelAllAnimations()
        showingBack = false
        frontContainer.visibility = View.VISIBLE
        frontContainer.translationY = 0f
        backContainer.visibility = View.GONE
        backContainer.translationY = 0f
    }

    fun triggerLiveFlip() {
        if (!canFlip()) return
        if (animMode == LiveAnimMode.PEEK_SLIDE) {
            triggerPeekSlide()
            return
        }
        triggerFlip3D()
    }

    private fun triggerPeekSlide() {
        isFlipping = true
        val h = height.toFloat()
        if (!showingBack) {
            backContainer.visibility = View.VISIBLE
            backContainer.translationY = h
            frontContainer.animate()
                .translationY(-h)
                .setDuration(360L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
            val anim = ObjectAnimator.ofFloat(backContainer, View.TRANSLATION_Y, h, 0f).apply {
                duration = 360L
                interpolator = DecelerateInterpolator(1.5f)
            }
            activeAnimator = anim
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    showingBack = true
                    isFlipping = false
                    activeAnimator = null
                    frontContainer.visibility = View.INVISIBLE
                    frontContainer.translationY = 0f
                }

                override fun onAnimationCancel(animation: Animator) {
                    isFlipping = false
                    activeAnimator = null
                    frontContainer.translationY = 0f
                }
            })
            anim.start()
        } else {
            frontContainer.visibility = View.VISIBLE
            frontContainer.translationY = -h
            frontContainer.animate()
                .translationY(0f)
                .setDuration(340L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
            val anim = ObjectAnimator.ofFloat(backContainer, View.TRANSLATION_Y, 0f, h).apply {
                duration = 340L
                interpolator = DecelerateInterpolator(1.5f)
            }
            activeAnimator = anim
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    showingBack = false
                    backContainer.visibility = View.GONE
                    backContainer.translationY = 0f
                    frontContainer.translationY = 0f
                    isFlipping = false
                    activeAnimator = null
                }

                override fun onAnimationCancel(animation: Animator) {
                    isFlipping = false
                    activeAnimator = null
                    frontContainer.translationY = 0f
                }
            })
            anim.start()
        }
    }

    private fun triggerFlip3D() {
        isFlipping = true
        animate().cancel()
        rotationX = 0f
        rotationY = 0f
        scaleX = 1f
        scaleY = 1f

        val firstHalf = ObjectAnimator.ofFloat(this, View.ROTATION_X, 0f, 90f).apply {
            duration = 230L
            interpolator = AccelerateInterpolator()
        }
        activeAnimator = firstHalf
        firstHalf.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
                isFlipping = false
                activeAnimator = null
            }

            override fun onAnimationEnd(animation: Animator) {
                if (cancelled || !isAttachedToWindow) {
                    isFlipping = false
                    activeAnimator = null
                    return
                }
                showingBack = !showingBack
                frontContainer.visibility = if (showingBack) View.GONE else View.VISIBLE
                backContainer.visibility = if (showingBack) View.VISIBLE else View.GONE
                backContainer.translationY = 0f
                rotationX = -90f
                val secondHalf = ObjectAnimator.ofFloat(this@MetroTileView, View.ROTATION_X, -90f, 0f).apply {
                    duration = 260L
                    interpolator = DecelerateInterpolator()
                }
                activeAnimator = secondHalf
                secondHalf.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        isFlipping = false
                        activeAnimator = null
                        rotationX = 0f
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        isFlipping = false
                        activeAnimator = null
                        rotationX = 0f
                    }
                })
                secondHalf.start()
            }
        })
        firstHalf.start()
    }

    fun cancelAllAnimations() {
        activeAnimator?.cancel()
        activeAnimator = null
        isFlipping = false
        isPressedTilt = false
        animate().cancel()
        rotationX = 0f
        rotationY = 0f
        if (!isEditSelected) {
            scaleX = 1f
            scaleY = 1f
        }
    }

    override fun onDetachedFromWindow() {
        cancelAllAnimations()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        lastTouchX = event.x
        lastTouchY = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (isFlipping) {
                    cancelAllAnimations()
                }
                dragDownX = event.x
                dragDownY = event.y
                dragTriggered = false
                readyToDragInCurrentTouch = isEditSelected
                if (isEditSelected && onDragStartRequest != null) {
                    // 编辑态下按住已选中磁贴时，立即禁止外层滚动容器抢走滑动事件
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                isPressedTilt = true
                applyTouchTilt(event)
            }
            MotionEvent.ACTION_MOVE -> {
                if ((isEditSelected || readyToDragInCurrentTouch) && !dragTriggered && onDragStartRequest != null) {
                    val dx = kotlin.math.abs(event.x - dragDownX)
                    val dy = kotlin.math.abs(event.y - dragDownY)
                    if (dx > 8 * density || dy > 8 * density) {
                        dragTriggered = true
                        readyToDragInCurrentTouch = false
                        isPressedTilt = false
                        onDragStartRequest?.invoke()
                        return true
                    }
                }
                if (isPressedTilt && !isFlipping) {
                    applyTouchTilt(event)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPressedTilt = false
                readyToDragInCurrentTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!isFlipping) {
                    val targetScale = if (isEditSelected) 0.95f else 1f
                    animate()
                        .rotationY(0f)
                        .rotationX(0f)
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .setDuration(170L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
            }
        }
        return super.onTouchEvent(event)
    }

    /** 更新微重力 3D 高光与视差微倾角（由 MetroGyroRevealController 驱动） */
    fun setGyroReveal(nx: Float, ny: Float, enabled: Boolean) {
        if (!enabled || isPressedTilt || isFlipping) {
            if (gyroSheenActive) {
                gyroSheenActive = false
                if (!isPressedTilt && !isFlipping) {
                    rotationX = 0f
                    rotationY = 0f
                    translationX = 0f
                    translationY = 0f
                }
                invalidate()
            }
            return
        }
        gyroSheenActive = true
        gyroSheenX = nx
        gyroSheenY = ny
        rotationY = nx * 5.2f
        rotationX = -ny * 4.6f
        translationX = nx * 2.6f * density
        translationY = ny * 2.2f * density
        invalidate()
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        if (gyroSheenActive && width > 0 && height > 0) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w * (0.5f + gyroSheenX * 0.52f)
            val cy = h * (0.5f + gyroSheenY * 0.52f)
            val radius = maxOf(w, h) * 0.92f
            gyroSheenPaint.shader = android.graphics.RadialGradient(
                cx, cy, radius,
                intArrayOf(Color.argb(78, 255, 255, 255), Color.argb(18, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.48f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, gyroSheenPaint)
            gyroBorderPaint.color = Color.argb(86, 255, 255, 255)
            canvas.drawRect(0.6f, 0.6f, w - 0.6f, h - 0.6f, gyroBorderPaint)
        }
    }

    private fun applyTouchTilt(event: MotionEvent) {
        if (width <= 0 || height <= 0) return
        val nx = ((event.x / width) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
        val ny = ((event.y / height) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
        val targetScale = if (isEditSelected) 0.91f else 0.96f
        animate()
            .rotationY(nx * 7f)
            .rotationX(-ny * 7f)
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(75L)
            .start()
    }
}
