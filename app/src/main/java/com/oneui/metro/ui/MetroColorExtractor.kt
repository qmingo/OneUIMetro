package com.oneui.metro.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import java.util.concurrent.ConcurrentHashMap

object MetroColorExtractor {

    private val cache = ConcurrentHashMap<String, Int>()

    fun getCached(packageName: String): Int? = cache[packageName]

    fun extract(packageName: String, drawable: Drawable?, fallbackColor: Int): Int {
        cache[packageName]?.let { return it }
        if (drawable == null) return fallbackColor

        val computed = runCatching {
            val size = 24
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val oldBounds = drawable.copyBounds()
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            drawable.bounds = oldBounds

            val hsv = FloatArray(3)
            val buckets = IntArray(12)
            val rSum = LongArray(12)
            val gSum = LongArray(12)
            val bSum = LongArray(12)
            var totalColorful = 0

            for (y in 0 until size) {
                for (x in 0 until size) {
                    val px = bmp.getPixel(x, y)
                    if (Color.alpha(px) < 140) continue
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    Color.RGBToHSV(r, g, b, hsv)
                    // 跳过几乎纯白、纯黑和极低饱和度的背景像素
                    if (hsv[1] < 0.20f || hsv[2] < 0.16f || (hsv[1] < 0.14f && hsv[2] > 0.88f)) {
                        continue
                    }
                    val idx = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
                    val weight = (1 + (hsv[1] * 3f).toInt())
                    buckets[idx] += weight
                    rSum[idx] += r.toLong() * weight
                    gSum[idx] += g.toLong() * weight
                    bSum[idx] += b.toLong() * weight
                    totalColorful += weight
                }
            }
            bmp.recycle()

            if (totalColorful < 12) {
                fallbackColor
            } else {
                var bestIdx = 0
                for (i in 1 until 12) {
                    if (buckets[i] > buckets[bestIdx]) bestIdx = i
                }
                val w = buckets[bestIdx].coerceAtLeast(1)
                val avgR = (rSum[bestIdx] / w).toInt().coerceIn(0, 255)
                val avgG = (gSum[bestIdx] / w).toInt().coerceIn(0, 255)
                val avgB = (bSum[bestIdx] / w).toInt().coerceIn(0, 255)
                Color.RGBToHSV(avgR, avgG, avgB, hsv)
                // 调校为纯正 Win8 Metro 磁贴色：高对比度、不刺眼、确保白字清晰可读
                hsv[1] = hsv[1].coerceIn(0.48f, 0.84f)
                hsv[2] = hsv[2].coerceIn(0.40f, 0.70f)
                Color.HSVToColor(hsv)
            }
        }.getOrDefault(fallbackColor)

        cache[packageName] = computed
        return computed
    }
}
