package com.oneui.metro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.oneui.metro.model.TileSize

/**
 * Windows Phone 8.1 Update 1 / Win10 Mobile 经典 Live Folder 磁贴封面：
 * - 非空时：每个子应用以独立微缩 Metro 色块 + 1px 亮边呈现，无多余空灰格
 * - 空文件夹时：居中绘制极简纯白 Metro 文件夹线框图标
 * - 支持后续异步高清图标更新（避免首次打开空白）
 */
class MetroFolderTileView(
    context: Context,
    private val folderTitle: String,
    private val tileSize: TileSize,
    private val items: List<FolderSlotItem>,
    private val totalUnread: Int = 0,
    private val totalAppCount: Int = items.size,
    private val onSlotClick: ((String) -> Unit)? = null,
    private val onExpandClick: (() -> Unit)? = null
) : FrameLayout(context) {

    data class FolderSlotItem(
        val pkg: String,
        val icon: Drawable?,
        val color: Int
    )

    private val density = resources.displayMetrics.density
    private val slotImageViews = mutableMapOf<String, ImageView>()
    private val slotContainers = mutableMapOf<String, FrameLayout>()
    private val badgeView = TextView(context)

    init {
        clipChildren = true
        clipToPadding = true

        val pad = when (tileSize) {
            TileSize.SMALL -> (5 * density).toInt()
            TileSize.LARGE -> (14 * density).toInt()
            else -> (9 * density).toInt()
        }
        val bottomReserve = when (tileSize) {
            TileSize.SMALL -> pad
            TileSize.LARGE -> (36 * density).toInt()
            else -> (26 * density).toInt()
        }

        if (items.isEmpty()) {
            // 空文件夹：居中绘制极简 Metro 文件夹矢量轮廓
            val glyphSize = when (tileSize) {
                TileSize.SMALL -> (26 * density).toInt()
                TileSize.LARGE -> (64 * density).toInt()
                else -> (42 * density).toInt()
            }
            val glyph = EmptyFolderGlyphView(context)
            addView(
                glyph,
                LayoutParams(glyphSize, glyphSize, Gravity.CENTER).apply {
                    if (tileSize != TileSize.SMALL) bottomMargin = (8 * density).toInt()
                }
            )
        } else {
            val cols = when (tileSize) {
                TileSize.WIDE -> 4
                TileSize.LARGE -> 3
                else -> 2
            }
            val rows = when (tileSize) {
                TileSize.LARGE -> 3
                else -> 2
            }
            val gap = when (tileSize) {
                TileSize.SMALL -> (2.5f * density).toInt().coerceAtLeast(2)
                TileSize.LARGE -> (5 * density).toInt()
                else -> (4 * density).toInt()
            }

            val gridCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad, pad, bottomReserve)
            }

            val maxSlots = cols * rows
            val directLaunchEnabled = (tileSize == TileSize.WIDE || tileSize == TileSize.LARGE) && onSlotClick != null
            val showOverflowMore = directLaunchEnabled && totalAppCount > maxSlots

            var idx = 0
            for (r in 0 until rows) {
                val rowLayout = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (c in 0 until cols) {
                    val isLastOverflowSlot = showOverflowMore && idx == maxSlots - 1
                    val slot = if (isLastOverflowSlot) null else items.getOrNull(idx)
                    idx++
                    val cell = FrameLayout(context)
                    if (isLastOverflowSlot) {
                        cell.background = GradientDrawable().apply {
                            setColor(Color.parseColor("#33FFFFFF"))
                            setStroke(1, Color.parseColor("#44FFFFFF"))
                        }
                        val moreTv = TextView(context).apply {
                            text = "⋯"
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                            typeface = Typeface.DEFAULT_BOLD
                        }
                        cell.addView(moreTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                        cell.setOnClickListener { onExpandClick?.invoke() }
                    } else if (slot != null) {
                        applyMiniTileStyle(cell, slot.color)
                        val iconPad = when (tileSize) {
                            TileSize.SMALL -> (2 * density).toInt()
                            TileSize.LARGE -> (8 * density).toInt()
                            else -> (5 * density).toInt()
                        }
                        val iv = ImageView(context).apply {
                            setImageDrawable(slot.icon)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setPadding(iconPad, iconPad, iconPad, iconPad)
                        }
                        cell.addView(iv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                        slotImageViews[slot.pkg] = iv
                        slotContainers[slot.pkg] = cell
                        if (directLaunchEnabled) {
                            cell.setOnClickListener { onSlotClick?.invoke(slot.pkg) }
                        }
                    } else {
                        // 空槽位完全透明，不画多余灰块
                        cell.setBackgroundColor(Color.TRANSPARENT)
                    }
                    val cellLp = LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                        if (c < cols - 1) marginEnd = gap
                    }
                    rowLayout.addView(cell, cellLp)
                }
                val rowLp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    if (r < rows - 1) bottomMargin = gap
                }
                gridCol.addView(rowLayout, rowLp)
            }
            addView(gridCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        // 底部轻暗色渐变衬底，确保文件夹标题清晰锐利
        if (tileSize != TileSize.SMALL) {
            val bottomScrim = View(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor("#66000000"))
                )
            }
            addView(bottomScrim, LayoutParams(LayoutParams.MATCH_PARENT, (34 * density).toInt(), Gravity.BOTTOM))

            val titleTv = TextView(context).apply {
                text = folderTitle
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tileSize == TileSize.LARGE) 14.5f else 11.5f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding((10 * density).toInt(), 0, (36 * density).toInt(), (6 * density).toInt())
            }
            addView(
                titleTv,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
            )
        }

        badgeView.apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tileSize == TileSize.SMALL) 12f else 17f)
            setPadding(0, 0, (10 * density).toInt(), (5 * density).toInt())
        }
        addView(badgeView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        updateUnreadCount(totalUnread)
    }

    fun updateUnreadCount(count: Int) {
        if (count <= 0) {
            badgeView.visibility = View.GONE
        } else {
            badgeView.text = if (count > 99) "99+" else count.toString()
            badgeView.visibility = View.VISIBLE
        }
    }

    fun updateSlot(pkg: String, icon: Drawable?, color: Int?) {
        slotImageViews[pkg]?.let { iv ->
            iv.setImageDrawable(icon)
            iv.alpha = 0f
            iv.animate().alpha(1f).setDuration(180L).start()
        }
        if (color != null) {
            slotContainers[pkg]?.let { applyMiniTileStyle(it, color) }
        }
    }

    private fun applyMiniTileStyle(cell: View, color: Int) {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val left = Color.argb(235, (r - 8).coerceAtLeast(0), (g - 8).coerceAtLeast(0), (b - 8).coerceAtLeast(0))
        val right = Color.argb(245, (r + 14).coerceAtMost(255), (g + 14).coerceAtMost(255), (b + 14).coerceAtMost(255))
        cell.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(left, right)).apply {
            shape = GradientDrawable.RECTANGLE
            setStroke(1, Color.parseColor("#38FFFFFF"))
        }
    }

    /** 极简 Win8 纯白矢量文件夹图标（空文件夹时显示） */
    private class EmptyFolderGlyphView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDFFFFFF")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.MITER
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            paint.strokeWidth = (minOf(w, h) * 0.065f).coerceAtLeast(2f)
            val l = w * 0.12f
            val r = w * 0.88f
            val t = h * 0.22f
            val b = h * 0.80f
            val tabR = w * 0.44f
            val bodyT = h * 0.34f

            path.reset()
            path.moveTo(l, b)
            path.lineTo(l, t)
            path.lineTo(tabR, t)
            path.lineTo(tabR + w * 0.08f, bodyT)
            path.lineTo(r, bodyT)
            path.lineTo(r, b)
            path.close()
            canvas.drawPath(path, paint)
        }
    }
}
