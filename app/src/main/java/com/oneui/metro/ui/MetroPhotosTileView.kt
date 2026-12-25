package com.oneui.metro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

class MetroPhotosTileView(context: Context) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val layerA = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val layerB = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = 0f
    }
    private val fallbackCanvas = View(context)
    private var showingA = true
    private var photos: List<Bitmap> = emptyList()
    private var cursor = 0

    private val fallbackGradients = listOf(
        intArrayOf(Color.parseColor("#005A9E"), Color.parseColor("#008272")),
        intArrayOf(Color.parseColor("#4B1D77"), Color.parseColor("#A4262C")),
        intArrayOf(Color.parseColor("#004E8C"), Color.parseColor("#0078D7")),
        intArrayOf(Color.parseColor("#107C10"), Color.parseColor("#008272"))
    )

    init {
        fallbackCanvas.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            fallbackGradients[0]
        )
        addView(fallbackCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(layerA, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(layerB, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val scrim = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, Color.parseColor("#A6000000"))
            )
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, (42 * density).toInt(), Gravity.BOTTOM))

        val label = TextView(context).apply {
            text = "相册"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding((10 * density).toInt(), 0, 0, (6 * density).toInt())
        }
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
    }

    fun updatePhotoBytes(byteList: List<ByteArray>) {
        val targetPx = (maxOf(width, height).takeIf { it > 0 } ?: (260 * density).toInt()).coerceIn(180, 420)
        // 限制宿主侧最多缓存 6 张相册轮播图，并按磁贴像素尺寸 RGB_565 下采样
        val decoded = byteList.take(6).mapNotNull { bytes ->
            MetroBitmapPool.decodeSampled(bytes, targetPx, targetPx, opaque = true)
        }
        if (decoded.isEmpty()) return
        val oldPhotos = photos
        photos = decoded
        cursor = 0
        fallbackCanvas.visibility = View.GONE
        layerA.animate().cancel()
        layerB.animate().cancel()
        layerA.setImageBitmap(photos[0])
        layerB.setImageDrawable(null)
        layerA.alpha = 1f
        layerA.scaleX = 1f
        layerA.scaleY = 1f
        layerB.alpha = 0f
        showingA = true
        oldPhotos.forEach { bmp -> if (!bmp.isRecycled) bmp.recycle() }
        if (isAttachedToWindow) startKenBurns(layerA)
    }

    fun pauseAnimations() {
        layerA.animate().cancel()
        layerB.animate().cancel()
    }

    override fun onDetachedFromWindow() {
        pauseAnimations()
        layerA.setImageDrawable(null)
        layerB.setImageDrawable(null)
        val oldPhotos = photos
        photos = emptyList()
        oldPhotos.forEach { bmp -> if (!bmp.isRecycled) bmp.recycle() }
        super.onDetachedFromWindow()
    }

    fun advancePhoto() {
        if (!isAttachedToWindow || width <= 0 || height <= 0) return
        if (photos.isEmpty()) {
            cursor++
            fallbackCanvas.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                fallbackGradients[cursor % fallbackGradients.size]
            )
            return
        }
        if (photos.size == 1) return

        cursor = (cursor + 1) % photos.size
        val nextBmp = photos[cursor]
        val incoming = if (showingA) layerB else layerA
        val outgoing = if (showingA) layerA else layerB
        showingA = !showingA

        incoming.setImageBitmap(nextBmp)
        incoming.alpha = 0f
        incoming.scaleX = 1.0f
        incoming.scaleY = 1.0f
        incoming.animate()
            .alpha(1f)
            .setDuration(750L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        outgoing.animate()
            .alpha(0f)
            .setDuration(750L)
            .start()
        startKenBurns(incoming)
    }

    private fun startKenBurns(target: ImageView) {
        target.animate()
            .scaleX(1.10f)
            .scaleY(1.10f)
            .setDuration(5_200L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }
}
