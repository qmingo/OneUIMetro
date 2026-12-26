package com.oneui.metro.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.oneui.metro.model.AlbumEffect
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.random.Random

/**
 * 自定义相册动态磁贴视图：
 * 支持 6 种高颜值动态切图特效 + 随机轮播：
 * - 淡入淡出 (CROSSFADE)
 * - 爱心缩放绽放 (HEART_ZOOM)
 * - 电影推拉 (KEN_BURNS)
 * - 3D 翻转 (METRO_FLIP)
 * - 滑动推入 (SLIDE_PUSH)
 * - 圆形光圈绽放 (CIRCLE_REVEAL)
 */
class MetroCustomAlbumTileView(
    context: Context,
    private val title: String,
    private val hideTitle: Boolean,
    private var effect: AlbumEffect,
    private val switchIntervalMs: Long = 4_600L,
    private val allowKenBurnsDrift: Boolean = true
) : FrameLayout(context) {

    companion object {
        private val decodeExecutor = Executors.newSingleThreadExecutor()
    }

    private val density = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val easeCurve = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private val baseImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val overlayImageView = ClipEffectImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.INVISIBLE
    }
    private val emptyHintView = TextView(context).apply {
        text = "点击添加照片"
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#CCFFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    }

    private var photoFiles: List<File> = emptyList()
    private var currentIndex: Int = 0
    private var currentBitmap: Bitmap? = null
    private var pendingBitmap: Bitmap? = null
    private var active: Boolean = false
    private var activeAnimator: ValueAnimator? = null
    private var kenBurnsAnimator: ValueAnimator? = null
    private val visibleRect = android.graphics.Rect()
    // 轻量内存缓存（最多缓存 8 张已解码 RGB_565 缩略图，避免每次轮播重复磁盘解码耗电）
    private val bitmapCache = object : android.util.LruCache<String, Bitmap>(8) {}

    private fun isVisibleOnScreen(): Boolean {
        if (!isAttachedToWindow || !isShown) return false
        return getGlobalVisibleRect(visibleRect) && visibleRect.width() > 0 && visibleRect.height() > 0
    }

    private val switchRunnable = object : Runnable {
        override fun run() {
            if (!active || photoFiles.size < 2) return
            if (isVisibleOnScreen()) {
                advanceToNextPhoto()
            } else {
                kenBurnsAnimator?.cancel()
            }
            handler.postDelayed(this, switchIntervalMs)
        }
    }

    init {
        addView(baseImageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(overlayImageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(emptyHintView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        if (!hideTitle) {
            val scrim = View(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor("#88000000"))
                )
            }
            addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, (42 * density).toInt(), Gravity.BOTTOM))

            val labelTv = TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding((10 * density).toInt(), 0, (10 * density).toInt(), (7 * density).toInt())
                setShadowLayer(4f, 0f, 1f, Color.argb(150, 0, 0, 0))
            }
            addView(labelTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        }
    }

    fun setPhotos(files: List<File>, newEffect: AlbumEffect) {
        effect = newEffect
        photoFiles = files.filter { it.exists() && it.length() > 0L }
        currentIndex = 0
        if (photoFiles.isEmpty()) {
            emptyHintView.visibility = View.VISIBLE
            baseImageView.setImageDrawable(null)
            overlayImageView.visibility = View.INVISIBLE
            return
        }
        emptyHintView.visibility = View.GONE
        decodePhotoAsync(photoFiles[0]) { bmp ->
            if (bmp == null) return@decodePhotoAsync
            currentBitmap = bmp
            baseImageView.setImageBitmap(bmp)
            baseImageView.alpha = 1f
            baseImageView.scaleX = 1f
            baseImageView.scaleY = 1f
            baseImageView.translationX = 0f
            if (allowKenBurnsDrift && (effect == AlbumEffect.KEN_BURNS || effect == AlbumEffect.RANDOM) && active && isVisibleOnScreen()) {
                startKenBurnsDrift(baseImageView)
            }
        }
        if (active && photoFiles.size >= 2) {
            handler.removeCallbacks(switchRunnable)
            handler.postDelayed(switchRunnable, switchIntervalMs)
        }
    }

    fun setActive(isActive: Boolean) {
        if (active == isActive) return
        active = isActive
        handler.removeCallbacks(switchRunnable)
        if (!isActive) {
            activeAnimator?.cancel()
            kenBurnsAnimator?.cancel()
        } else if (photoFiles.size >= 2) {
            handler.postDelayed(switchRunnable, switchIntervalMs)
        }
    }

    override fun onDetachedFromWindow() {
        setActive(false)
        activeAnimator?.cancel()
        kenBurnsAnimator?.cancel()
        baseImageView.setImageDrawable(null)
        overlayImageView.setImageDrawable(null)
        bitmapCache.evictAll()
        currentBitmap = null
        pendingBitmap = null
        super.onDetachedFromWindow()
    }

    private fun advanceToNextPhoto() {
        if (photoFiles.size < 2) return
        val nextIdx = (currentIndex + 1) % photoFiles.size
        val nextFile = photoFiles[nextIdx]
        decodePhotoAsync(nextFile) { nextBmp ->
            if (!active || nextBmp == null || !isVisibleOnScreen()) {
                return@decodePhotoAsync
            }
            currentIndex = nextIdx
            pendingBitmap = nextBmp

            val chosen = if (effect == AlbumEffect.RANDOM) {
                val pool = listOf(
                    AlbumEffect.HEART_ZOOM,
                    AlbumEffect.CROSSFADE,
                    AlbumEffect.KEN_BURNS,
                    AlbumEffect.METRO_FLIP,
                    AlbumEffect.SLIDE_PUSH,
                    AlbumEffect.CIRCLE_REVEAL
                )
                pool[Random.nextInt(pool.size)]
            } else effect

            runTransition(nextBmp, chosen)
        }
    }

    private fun runTransition(nextBmp: Bitmap, mode: AlbumEffect) {
        activeAnimator?.cancel()
        kenBurnsAnimator?.cancel()
        resetLayerTransforms()

        when (mode) {
            AlbumEffect.CROSSFADE, AlbumEffect.KEN_BURNS -> {
                overlayImageView.clearClip()
                overlayImageView.setImageBitmap(nextBmp)
                overlayImageView.alpha = 0f
                overlayImageView.scaleX = if (mode == AlbumEffect.KEN_BURNS) 1.08f else 1f
                overlayImageView.scaleY = if (mode == AlbumEffect.KEN_BURNS) 1.08f else 1f
                overlayImageView.visibility = View.VISIBLE

                activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 720L
                    interpolator = easeCurve
                    addUpdateListener { anim ->
                        val t = anim.animatedValue as Float
                        overlayImageView.alpha = t
                        if (mode == AlbumEffect.KEN_BURNS) {
                            val s = 1.08f - 0.08f * t
                            overlayImageView.scaleX = s
                            overlayImageView.scaleY = s
                        }
                    }
                    addListener(commitListener(nextBmp, startKenBurns = mode == AlbumEffect.KEN_BURNS))
                    start()
                }
            }

            AlbumEffect.HEART_ZOOM -> {
                overlayImageView.setImageBitmap(nextBmp)
                overlayImageView.alpha = 1f
                overlayImageView.setClipMode(ClipEffectImageView.ClipMode.HEART, 0.05f)
                overlayImageView.visibility = View.VISIBLE

                activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 860L
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener { anim ->
                        val t = anim.animatedValue as Float
                        overlayImageView.setClipMode(ClipEffectImageView.ClipMode.HEART, t)
                        val s = 1.12f - 0.12f * t
                        overlayImageView.scaleX = s
                        overlayImageView.scaleY = s
                        baseImageView.scaleX = 1f - 0.05f * t
                        baseImageView.scaleY = 1f - 0.05f * t
                    }
                    addListener(commitListener(nextBmp, startKenBurns = false))
                    start()
                }
            }

            AlbumEffect.CIRCLE_REVEAL -> {
                overlayImageView.setImageBitmap(nextBmp)
                overlayImageView.alpha = 1f
                overlayImageView.setClipMode(ClipEffectImageView.ClipMode.CIRCLE, 0f)
                overlayImageView.visibility = View.VISIBLE

                activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 780L
                    interpolator = DecelerateInterpolator(1.6f)
                    addUpdateListener { anim ->
                        val t = anim.animatedValue as Float
                        overlayImageView.setClipMode(ClipEffectImageView.ClipMode.CIRCLE, t)
                    }
                    addListener(commitListener(nextBmp, startKenBurns = false))
                    start()
                }
            }

            AlbumEffect.SLIDE_PUSH -> {
                val w = width.takeIf { it > 0 }?.toFloat() ?: (160f * density)
                overlayImageView.clearClip()
                overlayImageView.setImageBitmap(nextBmp)
                overlayImageView.alpha = 1f
                overlayImageView.translationX = w
                overlayImageView.visibility = View.VISIBLE

                activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 620L
                    interpolator = easeCurve
                    addUpdateListener { anim ->
                        val t = anim.animatedValue as Float
                        overlayImageView.translationX = w * (1f - t)
                        baseImageView.translationX = -w * 0.35f * t
                    }
                    addListener(commitListener(nextBmp, startKenBurns = false))
                    start()
                }
            }

            AlbumEffect.METRO_FLIP -> {
                cameraDistance = 6000f * density
                baseImageView.cameraDistance = 6000f * density
                var swapped = false
                activeAnimator = ValueAnimator.ofFloat(0f, 180f).apply {
                    duration = 680L
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener { anim ->
                        val deg = anim.animatedValue as Float
                        if (deg <= 90f) {
                            baseImageView.rotationY = deg
                        } else {
                            if (!swapped) {
                                swapped = true
                                baseImageView.setImageBitmap(nextBmp)
                            }
                            baseImageView.rotationY = deg - 180f
                        }
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            baseImageView.rotationY = 0f
                            commitBitmap(nextBmp)
                        }
                    })
                    start()
                }
            }

            AlbumEffect.RANDOM -> runTransition(nextBmp, AlbumEffect.CROSSFADE)
        }
    }

    private fun commitListener(nextBmp: Bitmap, startKenBurns: Boolean): AnimatorListenerAdapter {
        return object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                baseImageView.setImageBitmap(nextBmp)
                resetLayerTransforms()
                overlayImageView.visibility = View.INVISIBLE
                overlayImageView.clearClip()
                overlayImageView.setImageDrawable(null)
                commitBitmap(nextBmp)
                if (allowKenBurnsDrift && startKenBurns && active) {
                    startKenBurnsDrift(baseImageView)
                }
            }
        }
    }

    private fun commitBitmap(nextBmp: Bitmap) {
        currentBitmap = nextBmp
        pendingBitmap = null
    }

    private fun resetLayerTransforms() {
        baseImageView.alpha = 1f
        baseImageView.scaleX = 1f
        baseImageView.scaleY = 1f
        baseImageView.translationX = 0f
        baseImageView.translationY = 0f
        baseImageView.rotationY = 0f

        overlayImageView.alpha = 1f
        overlayImageView.scaleX = 1f
        overlayImageView.scaleY = 1f
        overlayImageView.translationX = 0f
        overlayImageView.translationY = 0f
    }

    private fun startKenBurnsDrift(target: View) {
        kenBurnsAnimator?.cancel()
        kenBurnsAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3_800L
            interpolator = DecelerateInterpolator(1.2f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                val s = 1f + 0.08f * t
                target.scaleX = s
                target.scaleY = s
            }
            start()
        }
    }

    private fun decodePhotoAsync(file: File, onDone: (Bitmap?) -> Unit) {
        val cacheKey = "${file.absolutePath}|${file.lastModified()}"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { cached ->
            onDone(cached)
            return
        }
        decodeExecutor.execute {
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            }.getOrNull()
            if (bmp != null) {
                bitmapCache.put(cacheKey, bmp)
            }
            handler.post { onDone(bmp) }
        }
    }

    /** 支持爱心缩放与圆形光圈 Path 裁剪的 ImageView */
    private class ClipEffectImageView(context: Context) : ImageView(context) {
        enum class ClipMode { NONE, HEART, CIRCLE }

        private var mode: ClipMode = ClipMode.NONE
        private var progress: Float = 1f
        private val clipPath = Path()

        fun clearClip() {
            mode = ClipMode.NONE
            progress = 1f
            invalidate()
        }

        fun setClipMode(m: ClipMode, p: Float) {
            mode = m
            progress = p.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (mode == ClipMode.NONE || progress >= 0.995f) {
                super.onDraw(canvas)
                return
            }
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            clipPath.reset()
            val cx = w * 0.5f
            val cy = h * 0.5f
            when (mode) {
                ClipMode.CIRCLE -> {
                    val maxR = hypot(cx, cy) * 1.05f
                    clipPath.addCircle(cx, cy, maxR * progress, Path.Direction.CW)
                }
                ClipMode.HEART -> {
                    // 居中爱心蒙版从中心 0.08x 放大到 2.4x 完整包覆四角
                    val s = maxOf(w, h) * (0.06f + progress * 1.45f)
                    val topY = cy - s * 0.18f
                    clipPath.moveTo(cx, topY + s * 0.68f)
                    clipPath.cubicTo(
                        cx - s * 0.95f, topY + s * 0.08f,
                        cx - s * 0.85f, topY - s * 0.78f,
                        cx, topY - s * 0.22f
                    )
                    clipPath.cubicTo(
                        cx + s * 0.85f, topY - s * 0.78f,
                        cx + s * 0.95f, topY + s * 0.08f,
                        cx, topY + s * 0.68f
                    )
                    clipPath.close()
                }
                ClipMode.NONE -> Unit
            }

            val save = canvas.save()
            canvas.clipPath(clipPath)
            super.onDraw(canvas)
            canvas.restoreToCount(save)
        }
    }
}
