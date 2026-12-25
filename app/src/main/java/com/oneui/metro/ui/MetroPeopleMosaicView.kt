package com.oneui.metro.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.oneui.metro.model.PeopleAvatarItem
import java.util.Random

class MetroPeopleMosaicView(
    context: Context,
    private val cols: Int = 6,
    private val rows: Int = 3
) : FrameLayout(context) {

    private data class DecodedPerson(
        val name: String,
        val initial: String,
        val bitmap: Bitmap?,
        val color: Int
    )

    private val density = resources.displayMetrics.density
    private val random = Random()
    private val mosaicGrid = MosaicGrid(context, cols, rows)
    private val cells = mutableListOf<PersonCell>()
    private var cellPersonIndices = IntArray(cols * rows) { -1 }
    private var peoplePool: List<DecodedPerson> = emptyList()

    // 正宗 Win8 People 同色系青蓝深浅阶梯（柔和统一，不出现突兀红绿撞色）
    private val defaultColors = intArrayOf(
        Color.parseColor("#0072C6"),
        Color.parseColor("#005A9E"),
        Color.parseColor("#008299"),
        Color.parseColor("#1B6EC2"),
        Color.parseColor("#004E8C"),
        Color.parseColor("#006B7F")
    )

    init {
        addView(mosaicGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        repeat(cols * rows) { idx ->
            val cell = PersonCell(context).apply {
                showSolid(defaultColors[idx % defaultColors.size], "")
            }
            cells.add(cell)
            mosaicGrid.addView(cell)
        }

        // 左下角 Win8 经典底部渐变与 People 标题
        val scrim = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, Color.parseColor("#99000000"))
            )
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, (38 * density).toInt(), Gravity.BOTTOM))

        val label = TextView(context).apply {
            text = "人脉"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding((10 * density).toInt(), 0, 0, (6 * density).toInt())
        }
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
    }

    fun updatePeople(items: List<PeopleAvatarItem>) {
        val oldPool = peoplePool
        // 按人脉小格实际像素（<= 96px）下采样并限制池上限为 16 人
        peoplePool = items.take(16).map { item ->
            val bmp = MetroBitmapPool.decodeSampled(item.avatarBytes, 96, 96, opaque = true)
            val initChar = item.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "☺"
            DecodedPerson(item.name, initChar, bmp, item.color)
        }
        refreshAllCells()
        oldPool.forEach { p -> p.bitmap?.takeIf { !it.isRecycled }?.recycle() }
    }

    override fun onDetachedFromWindow() {
        cells.forEach { it.clearAndCancel() }
        val oldPool = peoplePool
        peoplePool = emptyList()
        oldPool.forEach { p -> p.bitmap?.takeIf { !it.isRecycled }?.recycle() }
        super.onDetachedFromWindow()
    }

    private fun refreshAllCells() {
        cellPersonIndices = IntArray(cells.size) { -1 }
        if (peoplePool.isEmpty()) {
            cells.forEachIndexed { idx, cell ->
                cell.showSolid(defaultColors[idx % defaultColors.size], "")
            }
            return
        }
        // 严格去重分配：每个联系人最多占用 1 个格子，剩余格子用青蓝阶梯色块留白，绝不重复贴同一张头像
        val shuffledPeople = peoplePool.indices.shuffled()
        val cellSlots = cells.indices.shuffled()
        val maxPeopleToShow = minOf(shuffledPeople.size, (cells.size * 0.8f).toInt().coerceAtLeast(1))
        val assignedCells = cellSlots.take(maxPeopleToShow)

        cells.forEachIndexed { idx, cell ->
            cell.showSolid(defaultColors[idx % defaultColors.size], "")
        }
        assignedCells.forEachIndexed { i, cellIdx ->
            val pIdx = shuffledPeople[i]
            cellPersonIndices[cellIdx] = pIdx
            showPersonInCell(cells[cellIdx], peoplePool[pIdx])
        }
    }

    private fun showPersonInCell(cell: PersonCell, person: DecodedPerson) {
        if (person.bitmap != null) {
            cell.showBitmap(person.bitmap)
        } else {
            cell.showSolid(person.color, person.initial)
        }
    }

    fun flipRandomCells() {
        if (cells.isEmpty() || width <= 0 || height <= 0) return
        val flips = if (cells.size >= 9) 1 + random.nextInt(2) else 1
        val pickedCells = cells.indices.shuffled().take(flips)
        pickedCells.forEach { cellIdx ->
            val cell = cells[cellIdx]
            if (peoplePool.isEmpty()) {
                val col = defaultColors[random.nextInt(defaultColors.size)]
                cell.flipTo { cell.showSolid(col, "") }
                return@forEach
            }
            val visibleSet = cellPersonIndices.filter { it >= 0 }.toSet()
            val hiddenCandidates = peoplePool.indices.filter { !visibleSet.contains(it) }
            if (hiddenCandidates.isNotEmpty() && (cellPersonIndices[cellIdx] == -1 || random.nextInt(4) != 0)) {
                // 优先翻出屏幕外尚未展示的联系人，确保九宫格永远无重复照片
                val nextPersonIdx = hiddenCandidates[random.nextInt(hiddenCandidates.size)]
                cellPersonIndices[cellIdx] = nextPersonIdx
                cell.flipTo { showPersonInCell(cell, peoplePool[nextPersonIdx]) }
            } else {
                // 翻回青蓝留白块，营造 WP8 标志性局部呼吸微动
                cellPersonIndices[cellIdx] = -1
                val col = defaultColors[random.nextInt(defaultColors.size)]
                cell.flipTo { cell.showSolid(col, "") }
            }
        }
    }

    private class PersonCell(context: Context) : FrameLayout(context) {
        private val density = resources.displayMetrics.density
        private val imageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        private val textView = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        private var flipping = false

        init {
            cameraDistance = 6000f * density
            addView(imageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(textView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        fun showBitmap(bmp: Bitmap) {
            setBackgroundColor(Color.TRANSPARENT)
            textView.visibility = View.GONE
            imageView.visibility = View.VISIBLE
            imageView.setImageBitmap(bmp)
        }

        fun showSolid(color: Int, text: String) {
            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
            textView.visibility = View.VISIBLE
            textView.text = text
            setBackgroundColor(color)
        }

        fun clearAndCancel() {
            animate().cancel()
            imageView.setImageDrawable(null)
            flipping = false
            rotationX = 0f
        }

        fun flipTo(applyNext: () -> Unit) {
            if (flipping || !isAttachedToWindow) return
            flipping = true
            val first = ObjectAnimator.ofFloat(this, View.ROTATION_X, 0f, 90f).apply {
                duration = 190L
                interpolator = AccelerateInterpolator()
            }
            first.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!isAttachedToWindow) {
                        flipping = false
                        rotationX = 0f
                        return
                    }
                    applyNext()
                    rotationX = -90f
                    ObjectAnimator.ofFloat(this@PersonCell, View.ROTATION_X, -90f, 0f).apply {
                        duration = 210L
                        interpolator = DecelerateInterpolator()
                        addListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                flipping = false
                                rotationX = 0f
                            }
                        })
                        start()
                    }
                }
            })
            first.start()
        }
    }

    private class MosaicGrid(
        context: Context,
        private val cols: Int,
        private val rows: Int
    ) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            for (i in 0 until childCount) {
                val col = i % cols
                val row = i / cols
                if (row >= rows) break
                val left = col * w / cols
                val right = (col + 1) * w / cols
                val top = row * h / rows
                val bottom = (row + 1) * h / rows
                getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec((right - left).coerceAtLeast(0), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((bottom - top).coerceAtLeast(0), MeasureSpec.EXACTLY)
                )
            }
            setMeasuredDimension(w, h)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            val h = b - t
            for (i in 0 until childCount) {
                val col = i % cols
                val row = i / cols
                if (row >= rows) break
                val left = col * w / cols
                val right = (col + 1) * w / cols
                val top = row * h / rows
                val bottom = (row + 1) * h / rows
                getChildAt(i).layout(left, top, right, bottom)
            }
        }
    }
}
