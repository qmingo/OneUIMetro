package com.oneui.metro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.oneui.metro.model.NewsItem
import com.oneui.metro.model.TileSize

/**
 * 1:1 复刻微软 Windows 8.1 官方 Bing News（微软资讯）动态磁贴：
 * - 官方标志性双面 Peek 上下推拉：
 *   面 A（全幅新闻大图 + 底部深暗角渐变 + 白色大标题 + 左下角「资讯」标记）
 *   面 B（官方酒红纯色底 #A4262C + 大号轻体白色头条 + 正文摘要 + 来源）
 * - 每 6.5 秒以正宗 Win8 Peek 上下推拉动效在图文大图与酒红纯色头条之间交替切换
 * - 4×4 大磁贴模式同屏展示大图主头条 + 下方酒红区两条次头条
 */
class MetroNewsTileView(
    context: Context,
    private val tileSize: TileSize
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val officialCrimson = Color.parseColor("#A4262C")

    // 面 A：全幅大图层
    private val photoFace = FrameLayout(context)
    private val imageView = ImageView(context)
    private val scrimView = View(context)
    private val photoTitleTv = TextView(context)
    private val photoFooterTv = TextView(context)

    // 面 B：官方酒红纯色头条摘要层（Peek 上下推拉切换）
    private val textFace = FrameLayout(context)
    private val textHeadTv = TextView(context)
    private val textSummaryTv = TextView(context)
    private val textFooterTv = TextView(context)

    // 4×4 大磁贴底部次头条区
    private val subNewsContainer = LinearLayout(context)
    private val subLine1 = TextView(context)
    private val subLine2 = TextView(context)

    private var items: List<NewsItem> = emptyList()
    private var currentIndex = 0
    private var showingTextFace = false
    private var currentBitmap: Bitmap? = null
    private var activeState = true
    private val visibleRect = android.graphics.Rect()

    private val cycleRunnable = object : Runnable {
        override fun run() {
            if (activeState && items.isNotEmpty() && isAttachedToWindow && isShown &&
                getGlobalVisibleRect(visibleRect) && visibleRect.width() > 0 && visibleRect.height() > 0
            ) {
                advanceOfficialBingPeek()
            }
            if (activeState && isAttachedToWindow) {
                handler.postDelayed(this, 6500L)
            }
        }
    }

    init {
        clipChildren = true
        clipToPadding = true
        setBackgroundColor(officialCrimson)

        if (tileSize == TileSize.LARGE) {
            buildLargeLayout()
        } else {
            buildOfficialPeekLayout()
        }
    }

    fun setActive(active: Boolean) {
        activeState = active
        handler.removeCallbacks(cycleRunnable)
        if (active && isAttachedToWindow && items.isNotEmpty()) {
            handler.postDelayed(cycleRunnable, 6500L)
        }
    }

    private fun buildOfficialPeekLayout() {
        val pad = (12 * density).toInt()

        // 面 A：全幅大图 + 强暗角 + 白色大标题 + 左下角极简「资讯」
        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
        photoFace.addView(imageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        scrimView.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                0x1A000000,
                0x58000000,
                0xC4000000.toInt(),
                0xEE000000.toInt()
            )
        )
        photoFace.addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val photoBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(pad, pad, pad, (8 * density).toInt())
        }
        photoTitleTv.apply {
            setTextColor(Color.WHITE)
            setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                when (tileSize) {
                    TileSize.SMALL -> 10f
                    TileSize.MEDIUM -> 12.5f
                    else -> 15f
                }
            )
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(4f, 0f, 1.5f, 0xCC000000.toInt())
            maxLines = if (tileSize == TileSize.SMALL) 2 else 3
            ellipsize = TextUtils.TruncateAt.END
        }
        photoFooterTv.apply {
            setTextColor(Color.parseColor("#D8FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(3f, 0f, 1f, 0xCC000000.toInt())
            setPadding(0, (4 * density).toInt(), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        photoBox.addView(photoTitleTv)
        if (tileSize != TileSize.SMALL) {
            photoBox.addView(photoFooterTv)
        }
        photoFace.addView(photoBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // 面 B：官方 Bing News 酒红纯色头条摘要面
        textFace.setBackgroundColor(officialCrimson)
        val textBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (10 * density).toInt(), pad, (8 * density).toInt())
        }
        textHeadTv.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tileSize == TileSize.MEDIUM) 13.5f else 15.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        textSummaryTv.apply {
            setTextColor(Color.parseColor("#E6FFE4E6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        textFooterTv.apply {
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            maxLines = 1
        }
        textBox.addView(textHeadTv)
        if (tileSize != TileSize.SMALL) {
            textBox.addView(textSummaryTv, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            textBox.addView(textFooterTv)
        }
        textFace.addView(textBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        textFace.visibility = View.GONE

        addView(photoFace, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(textFace, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun buildLargeLayout() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 上半部（约 62%）：全幅头条大图 + 强暗角 + 白色轻体大标题
        val heroFrame = FrameLayout(context)
        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
        heroFrame.addView(imageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        scrimView.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                0x1A000000,
                0x60000000,
                0xC8000000.toInt(),
                0xF0000000.toInt()
            )
        )
        heroFrame.addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val pad = (14 * density).toInt()
        val heroText = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(pad, pad, pad, (10 * density).toInt())
        }
        photoTitleTv.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(5f, 0f, 1.5f, 0xCC000000.toInt())
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        photoFooterTv.apply {
            setTextColor(Color.parseColor("#D8FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(3f, 0f, 1f, 0xCC000000.toInt())
            setPadding(0, (4 * density).toInt(), 0, 0)
            maxLines = 1
        }
        heroText.addView(photoTitleTv)
        heroText.addView(photoFooterTv)
        heroFrame.addView(heroText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        root.addView(heroFrame, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.55f))

        // 下半部（约 38%）：官方酒红纯色次头条区
        subNewsContainer.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(officialCrimson)
            setPadding(pad, (8 * density).toInt(), pad, (10 * density).toInt())
        }
        val makeSubStyle: (TextView) -> Unit = { tv ->
            tv.setTextColor(Color.WHITE)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            tv.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            tv.maxLines = 1
            tv.ellipsize = TextUtils.TruncateAt.END
        }
        makeSubStyle(subLine1)
        makeSubStyle(subLine2)
        subLine2.setPadding(0, (6 * density).toInt(), 0, 0)

        subNewsContainer.addView(subLine1)
        subNewsContainer.addView(subLine2)
        root.addView(subNewsContainer, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun updateNews(newsList: List<NewsItem>) {
        if (newsList.isEmpty()) return
        items = newsList
        currentIndex = currentIndex.coerceIn(0, items.lastIndex)
        showingTextFace = false
        bindCurrentItem()
        if (tileSize != TileSize.LARGE) {
            val hasPhoto = currentBitmap != null
            photoFace.visibility = if (hasPhoto) View.VISIBLE else View.GONE
            photoFace.translationY = 0f
            textFace.visibility = if (hasPhoto) View.GONE else View.VISIBLE
            textFace.translationY = 0f
            showingTextFace = !hasPhoto
        }
        handler.removeCallbacks(cycleRunnable)
        if (activeState && isAttachedToWindow && items.isNotEmpty()) {
            handler.postDelayed(cycleRunnable, 6500L)
        }
    }

    fun currentLink(): String = items.getOrNull(currentIndex)?.link.orEmpty()

    private fun advanceOfficialBingPeek() {
        if (tileSize == TileSize.LARGE) {
            if (items.size > 1) {
                currentIndex = (currentIndex + 1) % items.size
                bindCurrentItem()
                photoTitleTv.alpha = 0f
                photoTitleTv.translationY = 10 * density
                photoTitleTv.animate().alpha(1f).translationY(0f).setDuration(300L).start()
            }
            return
        }

        val h = height.toFloat().coerceAtLeast(120f)
        val curHasPhoto = currentBitmap != null
        if (!showingTextFace && curHasPhoto) {
            // 面 A（全幅大图）向上 Peek 推出面 B（官方酒红纯色头条摘要）
            showingTextFace = true
            textFace.visibility = View.VISIBLE
            textFace.translationY = h
            photoFace.animate().translationY(-h).setDuration(380L).setInterpolator(DecelerateInterpolator(1.5f)).start()
            textFace.animate().translationY(0f).setDuration(380L).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction {
                photoFace.visibility = View.GONE
                photoFace.translationY = 0f
            }.start()
        } else {
            // 切换到下一条新闻并向上推入面 A（若有图）或面 B（若无图）
            if (items.size > 1) {
                currentIndex = (currentIndex + 1) % items.size
            }
            bindCurrentItem()
            val nextHasPhoto = currentBitmap != null
            if (nextHasPhoto) {
                showingTextFace = false
                photoFace.visibility = View.VISIBLE
                photoFace.translationY = h
                textFace.animate().translationY(-h).setDuration(380L).setInterpolator(DecelerateInterpolator(1.5f)).start()
                photoFace.animate().translationY(0f).setDuration(380L).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction {
                    textFace.visibility = View.GONE
                    textFace.translationY = 0f
                }.start()
            } else {
                showingTextFace = true
                textFace.visibility = View.VISIBLE
                textFace.alpha = 0f
                textFace.translationY = 14 * density
                textFace.animate().alpha(1f).translationY(0f).setDuration(320L).start()
            }
        }
    }

    private fun bindCurrentItem() {
        val item = items.getOrNull(currentIndex) ?: return
        photoTitleTv.text = item.title
        photoFooterTv.text = "资讯  ·  ${item.source}"
        textHeadTv.text = item.title
        textSummaryTv.text = item.summary.ifBlank { item.title }
        textFooterTv.text = "资讯  ·  ${item.source}"

        val targetW = (width.takeIf { it > 0 } ?: (340 * density).toInt()).coerceIn(200, 420)
        val targetH = (height.takeIf { it > 0 } ?: (220 * density).toInt()).coerceIn(140, 320)
        val newBmp = MetroBitmapPool.decodeSampled(item.imageBytes, targetW, targetH, opaque = true)
        if (newBmp != null) {
            imageView.visibility = View.VISIBLE
            imageView.setImageBitmap(newBmp)
            currentBitmap?.takeIf { !it.isRecycled && it !== newBmp }?.recycle()
            currentBitmap = newBmp
        } else {
            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
            currentBitmap?.takeIf { !it.isRecycled }?.recycle()
            currentBitmap = null
        }

        if (tileSize == TileSize.LARGE && items.size > 1) {
            val next1 = items[(currentIndex + 1) % items.size]
            val next2 = items[(currentIndex + 2) % items.size]
            subLine1.text = "▸ ${next1.title}"
            subLine2.text = if (items.size > 2) "▸ ${next2.title}" else "▸ ${next1.summary}"
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(cycleRunnable)
        if (activeState && items.isNotEmpty()) {
            handler.postDelayed(cycleRunnable, 6500L)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(cycleRunnable)
        photoFace.animate().cancel()
        textFace.animate().cancel()
        photoTitleTv.animate().cancel()
        imageView.setImageDrawable(null)
        currentBitmap?.takeIf { !it.isRecycled }?.recycle()
        currentBitmap = null
        super.onDetachedFromWindow()
    }
}
