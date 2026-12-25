package com.oneui.metro.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.PinnedTile

class MetroAppBar(
    context: Context,
    private val onCycleSize: () -> Unit,
    private val onMovePrev: () -> Unit,
    private val onMoveNext: () -> Unit,
    private val onCycleGroup: () -> Unit,
    private val onPickColor: (Int?) -> Unit,
    private val onRename: () -> Unit,
    private val onToggleOpaque: () -> Unit,
    private val onAppInfo: () -> Unit,
    private val onUninstall: () -> Unit,
    private val onFolderAction: () -> Unit,
    private val onUnpin: () -> Unit,
    private val onClose: () -> Unit
) : LinearLayout(context) {

    data class ShortcutAction(
        val label: String,
        val icon: Drawable?,
        val onClick: () -> Unit
    )

    private val density = resources.displayMetrics.density
    private val dividerView = View(context)
    private val titleView = TextView(context)
    private val subtitleView = TextView(context)
    private val shortcutRowContainer = HorizontalScrollView(context)
    private val shortcutStrip = LinearLayout(context)
    private val swatchRowContainer = HorizontalScrollView(context)
    private val actionButtonCircles = mutableListOf<TextView>()
    private val actionButtonLabels = mutableListOf<TextView>()
    private var autoColorChip: TextView? = null
    private val swatchItemViews = mutableListOf<Pair<View, Int>>()
    private var opaqueGlyphView: TextView? = null
    private var opaqueLabelView: TextView? = null
    private var appInfoBtn: View? = null
    private var uninstallBtn: View? = null
    private var currentDockTop: Boolean = false
    private var isLightTheme: Boolean = false

    init {
        orientation = VERTICAL
        visibility = View.GONE
        isClickable = true
        setBackgroundColor(Color.parseColor("#F50A0A0A"))

        dividerView.setBackgroundColor(Color.parseColor("#33FFFFFF"))
        addView(dividerView, LayoutParams(LayoutParams.MATCH_PARENT, 1))

        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (4 * density).toInt())
        }
        titleView.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        subtitleView.apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding((10 * density).toInt(), 0, 0, 0)
        }
        headerRow.addView(titleView)
        headerRow.addView(subtitleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(headerRow)

        shortcutRowContainer.apply {
            visibility = View.GONE
            isHorizontalScrollBarEnabled = false
        }
        shortcutStrip.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * density).toInt(), (4 * density).toInt(), (14 * density).toInt(), (6 * density).toInt())
        }
        shortcutRowContainer.addView(shortcutStrip)
        addView(shortcutRowContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        buildColorSwatches()
        addView(swatchRowContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val actionsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val actionsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (12 * density).toInt())
        }

        // 按日常操作频率与重要性排序：高频编辑与管理在前，低频微调在后
        actionsRow.addView(makeActionButton("◱", "尺寸") { onCycleSize() })
        actionsRow.addView(makeActionButton("✕", "取消固定") { onUnpin() })
        val infoBtn = makeActionButton("i", "应用信息") { onAppInfo() }
        appInfoBtn = infoBtn
        actionsRow.addView(infoBtn)
        val delBtn = makeActionButton("⌫", "卸载") { onUninstall() }
        uninstallBtn = delBtn
        actionsRow.addView(delBtn)
        actionsRow.addView(makeActionButton("←", "前移") { onMovePrev() })
        actionsRow.addView(makeActionButton("→", "后移") { onMoveNext() })
        actionsRow.addView(makeActionButton("◉", "颜色") {
            swatchRowContainer.visibility = if (swatchRowContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        actionsRow.addView(makeActionButton("✎", "名称") { onRename() })
        val opaqueBtn = makeActionButton("■", "锁定实色") { onToggleOpaque() }
        opaqueGlyphView = opaqueBtn.getChildAt(0) as? TextView
        opaqueLabelView = opaqueBtn.getChildAt(1) as? TextView
        actionsRow.addView(opaqueBtn)
        actionsRow.addView(makeActionButton("▣", "文件夹") { onFolderAction() })
        actionsRow.addView(makeActionButton("▤", "分组") { onCycleGroup() })
        actionsRow.addView(makeActionButton("✓", "完成") { onClose() })

        actionsScroll.addView(actionsRow)
        addView(actionsScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun buildColorSwatches() {
        swatchRowContainer.apply {
            visibility = View.GONE
            isHorizontalScrollBarEnabled = false
        }
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * density).toInt(), (6 * density).toInt(), (16 * density).toInt(), (6 * density).toInt())
        }

        val autoChip = TextView(context).apply {
            text = "自动"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22FFFFFF"))
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.WHITE)
            }
            setOnClickListener {
                swatchRowContainer.visibility = View.GONE
                onPickColor(null)
            }
        }
        autoColorChip = autoChip
        row.addView(autoChip, LayoutParams(LayoutParams.WRAP_CONTENT, (28 * density).toInt()).apply {
            marginEnd = (8 * density).toInt()
        })

        val swatchSize = (28 * density).toInt()
        MetroConfig.METRO_SWATCHES.forEach { color ->
            val v = View(context).apply {
                background = GradientDrawable().apply {
                    setColor(color)
                    setStroke(1, Color.parseColor("#66FFFFFF"))
                }
                setOnClickListener {
                    swatchRowContainer.visibility = View.GONE
                    onPickColor(color)
                }
            }
            swatchItemViews.add(v to color)
            row.addView(v, LayoutParams(swatchSize, swatchSize).apply {
                marginEnd = (8 * density).toInt()
            })
        }
        swatchRowContainer.addView(row)
    }

    private fun makeActionButton(glyph: String, label: String, onClick: () -> Unit): LinearLayout {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            minimumWidth = (60 * density).toInt()
            setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt())
            setOnClickListener { onClick() }
        }
        val circleSize = (36 * density).toInt()
        val circle = TextView(context).apply {
            text = glyph
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke((1.3f * density).toInt().coerceAtLeast(1), Color.WHITE)
            }
        }
        val tv = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(0, (5 * density).toInt(), 0, 0)
        }
        actionButtonCircles.add(circle)
        actionButtonLabels.add(tv)
        col.addView(circle, LayoutParams(circleSize, circleSize).apply { gravity = Gravity.CENTER_HORIZONTAL })
        col.addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return col
    }

    private fun applyTheme(light: Boolean) {
        isLightTheme = light
        // 原版 Windows Phone App Bar 经典层次灰：浅色 #E5E5E5 配纯黑图标，深色 #1F1F1F 配纯白图标
        val bgColor = if (light) Color.parseColor("#F5E5E5E5") else Color.parseColor("#F51F1F1F")
        val divColor = if (light) Color.parseColor("#2A000000") else Color.parseColor("#30FFFFFF")
        val primaryText = if (light) Color.BLACK else Color.WHITE
        val secondaryText = if (light) Color.parseColor("#525252") else Color.parseColor("#A3A3A3")
        val labelText = if (light) Color.parseColor("#171717") else Color.parseColor("#EBEBEB")
        val circleStroke = if (light) Color.BLACK else Color.WHITE
        val strokePx = (1.3f * density).toInt().coerceAtLeast(1)

        setBackgroundColor(bgColor)
        dividerView.setBackgroundColor(divColor)
        titleView.setTextColor(primaryText)
        subtitleView.setTextColor(secondaryText)

        actionButtonCircles.forEach { c ->
            c.setTextColor(circleStroke)
            c.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(strokePx, circleStroke)
            }
        }
        actionButtonLabels.forEach { l -> l.setTextColor(labelText) }

        autoColorChip?.let { chip ->
            chip.setTextColor(primaryText)
            chip.background = GradientDrawable().apply {
                setColor(if (light) Color.parseColor("#140F172A") else Color.parseColor("#22FFFFFF"))
                setStroke((1 * density).toInt().coerceAtLeast(1), circleStroke)
            }
        }
        val swatchBorder = if (light) Color.parseColor("#33000000") else Color.parseColor("#66FFFFFF")
        swatchItemViews.forEach { (v, color) ->
            v.background = GradientDrawable().apply {
                setColor(color)
                setStroke(1, swatchBorder)
            }
        }
    }

    fun showFor(
        label: String,
        pin: PinnedTile,
        canOpenAppInfo: Boolean = false,
        canUninstall: Boolean = false,
        shortcuts: List<ShortcutAction> = emptyList(),
        dockAtTop: Boolean = false,
        topInsetPx: Int = 0,
        bottomInsetPx: Int = 0,
        lightTheme: Boolean = false
    ) {
        applyTheme(lightTheme)
        titleView.text = label
        val opaqueTag = if (pin.forceOpaque) "  ·  实色" else ""
        subtitleView.text = "${pin.size.label}  ·  ${pin.group}$opaqueTag"
        opaqueGlyphView?.text = if (pin.forceOpaque) "■" else "◧"
        opaqueLabelView?.text = if (pin.forceOpaque) "已锁实色" else "跟随透底"
        appInfoBtn?.visibility = if (canOpenAppInfo) View.VISIBLE else View.GONE
        uninstallBtn?.visibility = if (canUninstall) View.VISIBLE else View.GONE
        swatchRowContainer.visibility = View.GONE

        // 填充系统 App Shortcuts 快捷功能胶囊（如微信扫一扫/付款码、系统设置子项等）
        shortcutStrip.removeAllViews()
        if (shortcuts.isNotEmpty()) {
            shortcuts.forEach { sc ->
                val chip = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((10 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                    background = GradientDrawable().apply {
                        cornerRadius = 16 * density
                        setColor(if (isLightTheme) Color.parseColor("#140F172A") else Color.parseColor("#24FFFFFF"))
                        setStroke(1, if (isLightTheme) Color.parseColor("#280F172A") else Color.parseColor("#44FFFFFF"))
                    }
                    setOnClickListener { sc.onClick() }
                }
                if (sc.icon != null) {
                    val iv = ImageView(context).apply {
                        setImageDrawable(sc.icon)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    val iconSz = (18 * density).toInt()
                    chip.addView(iv, LayoutParams(iconSz, iconSz).apply { marginEnd = (6 * density).toInt() })
                }
                val tv = TextView(context).apply {
                    text = sc.label
                    setTextColor(if (isLightTheme) Color.parseColor("#0F172A") else Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                chip.addView(tv)
                shortcutStrip.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = (8 * density).toInt()
                })
            }
            shortcutRowContainer.visibility = View.VISIBLE
        } else {
            shortcutRowContainer.visibility = View.GONE
        }

        // 智能上下避让：选中的磁贴在屏幕下半区时，操作栏自动停靠到顶部，永不遮挡磁贴与缩放角标
        val lp = layoutParams as? FrameLayout.LayoutParams
        val targetGravity = if (dockAtTop) Gravity.TOP else Gravity.BOTTOM
        val dockChanged = currentDockTop != dockAtTop
        currentDockTop = dockAtTop
        if (lp != null && lp.gravity != targetGravity) {
            lp.gravity = targetGravity
            layoutParams = lp
        }
        setPadding(0, if (dockAtTop) topInsetPx else 0, 0, if (dockAtTop) 0 else bottomInsetPx)

        val slideOffset = if (dockAtTop) -140 * density else 140 * density
        if (visibility != View.VISIBLE || dockChanged) {
            animate().cancel()
            visibility = View.VISIBLE
            translationY = slideOffset
            alpha = 0f
            animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    fun hide(): Boolean {
        if (visibility != View.VISIBLE) return false
        swatchRowContainer.visibility = View.GONE
        shortcutRowContainer.visibility = View.GONE
        val slideOut = if (currentDockTop) -120 * density else 120 * density
        animate()
            .translationY(slideOut)
            .alpha(0f)
            .setDuration(150L)
            .withEndAction { visibility = View.GONE }
            .start()
        return true
    }
}
