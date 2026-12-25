package com.oneui.metro.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min

class MetroGridLayout(context: Context) : ViewGroup(context) {

    class MetroLayoutParams(
        val colSpan: Int,
        val rowSpan: Int
    ) : LayoutParams(MATCH_PARENT, MATCH_PARENT) {
        var placedCol: Int = 0
        var placedRow: Int = 0
    }

    private val density = resources.displayMetrics.density
    var gapPx: Int = (6 * density).toInt()
    var forcedColumns: Int = 0
    var fixedCellSizePx: Int = 0
    /** 横向分组模式下限制最大行数（如 6 行），超出时自动向右拓展新列，复刻 Win8 官方布局 */
    var maxRowsLimit: Int = 0
    /** WP8 标志性「缝隙遮罩」：只把磁贴之间的缝隙与网格四周涂色（暗色为纯黑，浅色为纯白），磁贴内部完全挖空透出底层视差壁纸 */
    var wp8BlackGutterMask: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                setWillNotDraw(!value)
                invalidate()
            }
        }
    var wp8GutterMaskColor: Int = Color.BLACK
        set(value) {
            if (field != value) {
                field = value
                if (wp8BlackGutterMask) invalidate()
            }
        }

    private var currentColumns = 4
    private var cellSize = 0

    override fun generateDefaultLayoutParams(): LayoutParams = MetroLayoutParams(1, 1)

    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is MetroLayoutParams

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (wp8BlackGutterMask && width > 0 && height > 0) {
            val save = canvas.save()
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.VISIBLE && child.width > 0 && child.height > 0) {
                    canvas.clipOutRect(child.left, child.top, child.right, child.bottom)
                }
            }
            canvas.drawColor(wp8GutterMaskColor)
            canvas.restoreToCount(save)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalWidth = MeasureSpec.getSize(widthMeasureSpec)
        val availWidth = max(0, totalWidth - paddingLeft - paddingRight)
        val widthDp = availWidth / density

        currentColumns = when {
            forcedColumns > 0 -> forcedColumns
            widthDp >= 540f -> 8
            else -> 4
        }

        cellSize = when {
            fixedCellSizePx > 0 -> fixedCellSizePx
            availWidth > 0 -> (availWidth - gapPx * (currentColumns - 1)) / currentColumns
            else -> 0
        }

        if (maxRowsLimit > 0 && fixedCellSizePx > 0) {
            measureFixedHeightExpandRight(maxRowsLimit)
            return
        }

        val grid = mutableListOf<BooleanArray>()

        fun ensureRows(targetRowCount: Int) {
            while (grid.size < targetRowCount) {
                grid.add(BooleanArray(currentColumns))
            }
        }

        fun canPlace(row: Int, col: Int, cSpan: Int, rSpan: Int): Boolean {
            if (col + cSpan > currentColumns) return false
            ensureRows(row + rSpan)
            for (r in row until row + rSpan) {
                for (c in col until col + cSpan) {
                    if (grid[r][c]) return false
                }
            }
            return true
        }

        fun markOccupied(row: Int, col: Int, cSpan: Int, rSpan: Int) {
            for (r in row until row + rSpan) {
                for (c in col until col + cSpan) {
                    grid[r][c] = true
                }
            }
        }

        var maxRows = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue

            val lp = (child.layoutParams as? MetroLayoutParams) ?: MetroLayoutParams(1, 1)
            val cSpan = min(lp.colSpan, currentColumns).coerceAtLeast(1)
            val rSpan = lp.rowSpan.coerceAtLeast(1)

            var placed = false
            var r = 0
            while (!placed) {
                for (c in 0..(currentColumns - cSpan)) {
                    if (canPlace(r, c, cSpan, rSpan)) {
                        markOccupied(r, c, cSpan, rSpan)
                        lp.placedCol = c
                        lp.placedRow = r
                        maxRows = max(maxRows, r + rSpan)
                        placed = true
                        break
                    }
                }
                if (!placed) r++
            }

            val childW = cSpan * cellSize + (cSpan - 1) * gapPx
            val childH = rSpan * cellSize + (rSpan - 1) * gapPx
            child.measure(
                MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
            )
        }

        val contentWidth = if (fixedCellSizePx > 0) {
            currentColumns * cellSize + (currentColumns - 1) * gapPx + paddingLeft + paddingRight
        } else {
            totalWidth
        }
        val contentHeight = if (maxRows > 0) {
            maxRows * cellSize + (maxRows - 1) * gapPx
        } else {
            0
        }
        setMeasuredDimension(contentWidth, contentHeight + paddingTop + paddingBottom)
    }

    /**
     * Win8 官方横向分组算法：将每个分组划分为若干个“列块”（每块宽 forcedColumns，高 maxRows），
     * 优先填满第 0 块，填不下时自动向右拓展第 1 块、第 2 块，高度永不超出屏幕！
     */
    private fun measureFixedHeightExpandRight(maxRows: Int) {
        val blockCols = currentColumns.coerceAtLeast(4)
        // grid[row][col] 动态扩展列数
        val grid = Array(maxRows) { mutableListOf<Boolean>() }

        fun ensureCols(targetCols: Int) {
            for (r in 0 until maxRows) {
                while (grid[r].size < targetCols) {
                    grid[r].add(false)
                }
            }
        }

        fun canPlace(row: Int, col: Int, cSpan: Int, rSpan: Int): Boolean {
            if (row + rSpan > maxRows) return false
            ensureCols(col + cSpan)
            for (r in row until row + rSpan) {
                for (c in col until col + cSpan) {
                    if (grid[r][c]) return false
                }
            }
            return true
        }

        fun markOccupied(row: Int, col: Int, cSpan: Int, rSpan: Int) {
            ensureCols(col + cSpan)
            for (r in row until row + rSpan) {
                for (c in col until col + cSpan) {
                    grid[r][c] = true
                }
            }
        }

        var usedCols = 0
        var usedRows = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue

            val lp = (child.layoutParams as? MetroLayoutParams) ?: MetroLayoutParams(1, 1)
            val cSpan = min(lp.colSpan, blockCols).coerceAtLeast(1)
            val rSpan = min(lp.rowSpan, maxRows).coerceAtLeast(1)

            var placed = false
            var blockIdx = 0
            while (!placed) {
                val baseCol = blockIdx * blockCols
                for (r in 0..(maxRows - rSpan)) {
                    for (c in baseCol..(baseCol + blockCols - cSpan)) {
                        if (canPlace(r, c, cSpan, rSpan)) {
                            markOccupied(r, c, cSpan, rSpan)
                            lp.placedCol = c
                            lp.placedRow = r
                            usedCols = max(usedCols, c + cSpan)
                            usedRows = max(usedRows, r + rSpan)
                            placed = true
                            break
                        }
                    }
                    if (placed) break
                }
                if (!placed) blockIdx++
            }

            val childW = cSpan * cellSize + (cSpan - 1) * gapPx
            val childH = rSpan * cellSize + (rSpan - 1) * gapPx
            child.measure(
                MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
            )
        }

        val finalCols = max(usedCols, blockCols)
        val contentWidth = finalCols * cellSize + (finalCols - 1) * gapPx + paddingLeft + paddingRight
        val contentHeight = if (usedRows > 0) {
            usedRows * cellSize + (usedRows - 1) * gapPx
        } else {
            0
        }
        setMeasuredDimension(contentWidth, contentHeight + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val lp = (child.layoutParams as? MetroLayoutParams) ?: continue

            val left = paddingLeft + lp.placedCol * (cellSize + gapPx)
            val top = paddingTop + lp.placedRow * (cellSize + gapPx)
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }
}
