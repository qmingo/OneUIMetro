package com.oneui.metro.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache

object MetroIconProcessor {

    data class ProcessedIcon(
        val frameless: Drawable,
        val monochrome: Drawable
    )

    // 限制宿主进程图标缓存上限为 96 个，控制内存峰值
    private val cache = LruCache<String, ProcessedIcon>(96)

    fun getCached(pkg: String): ProcessedIcon? = cache.get(pkg)

    fun process(pkg: String, rawIcon: Drawable?, res: Resources): ProcessedIcon? {
        if (rawIcon == null) return null
        cache.get(pkg)?.let { return it }

        // 对典型满铺方底图标提供纯正无框 Metro 矢量替代（高德地图纯白纸飞机、OneUI Metro 无黑框四色窗）
        buildCustomFramelessIcon(pkg, res)?.let { custom ->
            cache.put(pkg, custom)
            return custom
        }

        val result = runCatching {
            val size = 160
            // 1. 若是 AdaptiveIconDrawable，丢弃 background 圆角白底，提取中心 72dp 可见区前景并紧致裁剪放大
            val extractedBmp: Bitmap? = if (rawIcon is AdaptiveIconDrawable && rawIcon.foreground != null) {
                val fg = rawIcon.foreground
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val oldBounds = fg.copyBounds()
                // Android AdaptiveIcon 画布 108dp 中实际可见视口为中心 72dp (108/72 = 1.5x -> 四周各外扩 0.25x)
                val pad = (size * 0.25f).toInt()
                fg.setBounds(-pad, -pad, size + pad, size + pad)
                fg.draw(canvas)
                fg.bounds = oldBounds
                if (isCleanForeground(bmp)) {
                    normalizeContentBounds(bmp, 0.88f)
                } else {
                    bmp.recycle()
                    null
                }
            } else {
                null
            }

            if (extractedBmp != null) {
                val framelessDrawable = BitmapDrawable(res, extractedBmp)
                val monoBmp = tintPureWhite(extractedBmp)
                val monoDrawable = BitmapDrawable(res, monoBmp)
                ProcessedIcon(framelessDrawable, monoDrawable)
            } else {
                // 非 AdaptiveIcon 或满铺图：绘制标准图并检测是否具备透明边缘
                val rawBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(rawBmp)
                val oldBounds = rawIcon.copyBounds()
                rawIcon.setBounds(0, 0, size, size)
                rawIcon.draw(canvas)
                rawIcon.bounds = oldBounds

                val clean = isCleanForeground(rawBmp)
                val strippedBmp = if (!clean) stripWhiteBackgroundFloodFill(rawBmp) else null
                val isFramelessClean = clean || strippedBmp != null
                val finalBmp = when {
                    strippedBmp != null -> normalizeContentBounds(strippedBmp, 0.86f)
                    clean -> normalizeContentBounds(rawBmp, 0.88f)
                    else -> roundFullBleedIcon(rawBmp, 0.18f)
                }
                val framelessDrawable = BitmapDrawable(res, finalBmp)
                val monoBmp = if (isFramelessClean) {
                    tintPureWhite(finalBmp)
                } else {
                    toHighContrastGrayscale(finalBmp)
                }
                val monoDrawable = BitmapDrawable(res, monoBmp)
                ProcessedIcon(framelessDrawable, monoDrawable)
            }
        }.getOrNull() ?: ProcessedIcon(rawIcon, rawIcon)

        cache.put(pkg, result)
        return result
    }

    private fun buildCustomFramelessIcon(pkg: String, res: Resources): ProcessedIcon? {
        val size = 160
        return when (pkg) {
            "com.autonavi.minimap" -> {
                // 高德地图：经典倾斜纸飞机纯白剪影（彻底去除原图标杂乱的方形地图底块）
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
                val s = size.toFloat()
                // 主机身左翼
                val leftWing = Path().apply {
                    moveTo(s * 0.84f, s * 0.16f)
                    lineTo(s * 0.14f, s * 0.48f)
                    lineTo(s * 0.47f, s * 0.56f)
                    close()
                }
                // 主机身右翼（微透层次）
                val rightWing = Path().apply {
                    moveTo(s * 0.84f, s * 0.16f)
                    lineTo(s * 0.50f, s * 0.59f)
                    lineTo(s * 0.62f, s * 0.86f)
                    close()
                }
                // 折痕尾翼
                val fold = Path().apply {
                    moveTo(s * 0.46f, s * 0.61f)
                    lineTo(s * 0.46f, s * 0.78f)
                    lineTo(s * 0.56f, s * 0.68f)
                    close()
                }
                canvas.drawPath(leftWing, paint)
                paint.alpha = 225
                canvas.drawPath(rightWing, paint)
                paint.alpha = 180
                canvas.drawPath(fold, paint)
                val drawable = BitmapDrawable(res, bmp)
                ProcessedIcon(drawable, BitmapDrawable(res, tintPureWhite(bmp)))
            }
            "com.oneui.metro" -> {
                // OneUI Metro 自身图标：无黑框纯净四色 Metro 方块
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                val pad = size * 0.14f
                val gap = size * 0.08f
                val cell = (size - pad * 2f - gap) * 0.5f
                paint.color = Color.parseColor("#60A5FA")
                canvas.drawRect(pad, pad, pad + cell, pad + cell, paint)
                paint.color = Color.parseColor("#34D399")
                canvas.drawRect(pad + cell + gap, pad, pad + cell * 2f + gap, pad + cell, paint)
                paint.color = Color.parseColor("#FB923C")
                canvas.drawRect(pad, pad + cell + gap, pad + cell, pad + cell * 2f + gap, paint)
                paint.color = Color.parseColor("#A78BFA")
                canvas.drawRect(pad + cell + gap, pad + cell + gap, pad + cell * 2f + gap, pad + cell * 2f + gap, paint)
                val drawable = BitmapDrawable(res, bmp)
                ProcessedIcon(drawable, BitmapDrawable(res, tintPureWhite(bmp)))
            }
            else -> null
        }
    }

    /**
     * 针对“把白色方底画死在图标里”的国产 App（如中国移动、小柠檬、农行等）：
     * 从外圈边缘向内做 BFS 连通域洪水填充，将与外缘连通的纯白/近白底色像素智能抠成透明，
     * 不误伤 Logo 内部白色区域，并对边缘半白过渡像素柔化抗锯齿。
     */
    private fun stripWhiteBackgroundFloodFill(src: Bitmap): Bitmap? {
        val w = src.width
        val h = src.height
        val total = w * h
        val pixels = IntArray(total)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        fun isNearWhiteBg(c: Int): Boolean {
            val a = (c ushr 24) and 0xFF
            if (a < 32) return true
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val maxC = maxOf(r, maxOf(g, b))
            val minC = minOf(r, minOf(g, b))
            return minC >= 224 && (maxC - minC) <= 24
        }

        // 先检测外圈内缩 6% 环带中近白/透明像素占比，只有明显是白底图才启动抠白底
        val inset = (w * 0.06f).toInt().coerceAtLeast(3)
        var ringTotal = 0
        var ringWhite = 0
        for (x in inset until w - inset step 3) {
            ringTotal += 2
            if (isNearWhiteBg(pixels[inset * w + x])) ringWhite++
            if (isNearWhiteBg(pixels[(h - 1 - inset) * w + x])) ringWhite++
        }
        for (y in inset until h - inset step 3) {
            ringTotal += 2
            if (isNearWhiteBg(pixels[y * w + inset])) ringWhite++
            if (isNearWhiteBg(pixels[y * w + (w - 1 - inset)])) ringWhite++
        }
        if (ringTotal == 0 || ringWhite.toFloat() / ringTotal < 0.68f) return null

        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0

        fun tryEnqueue(idx: Int) {
            if (!visited[idx] && isNearWhiteBg(pixels[idx])) {
                visited[idx] = true
                queue[tail++] = idx
            }
        }

        // 从四条最外边 + 内缩环带播种（兼容带一圈透明边距的圆角白底图）
        for (x in 0 until w) {
            tryEnqueue(x)
            tryEnqueue((h - 1) * w + x)
            tryEnqueue(inset * w + x)
            tryEnqueue((h - 1 - inset) * w + x)
        }
        for (y in 0 until h) {
            tryEnqueue(y * w)
            tryEnqueue(y * w + (w - 1))
            tryEnqueue(y * w + inset)
            tryEnqueue(y * w + (w - 1 - inset))
        }

        while (head < tail) {
            val cur = queue[head++]
            val cx = cur % w
            val cy = cur / w
            if (cx > 0) tryEnqueue(cur - 1)
            if (cx < w - 1) tryEnqueue(cur + 1)
            if (cy > 0) tryEnqueue(cur - w)
            if (cy < h - 1) tryEnqueue(cur + w)
        }

        var remainingOpaque = 0
        for (i in 0 until total) {
            if (visited[i]) {
                pixels[i] = Color.TRANSPARENT
            } else {
                val a = (pixels[i] ushr 24) and 0xFF
                if (a > 120) remainingOpaque++
            }
        }

        // 安全阈值：避免把全白图标抠空或几乎没抠掉任何东西
        val remainRatio = remainingOpaque.toFloat() / total
        if (remainRatio !in 0.04f..0.76f) return null

        // 对紧邻被抠区域的半白抗锯齿边做 1px 柔化，消除白毛边
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                if (visited[idx]) continue
                if (visited[idx - 1] || visited[idx + 1] || visited[idx - w] || visited[idx + w]) {
                    val c = pixels[idx]
                    val a = (c ushr 24) and 0xFF
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    val minC = minOf(r, minOf(g, b))
                    if (minC >= 195 && a > 40) {
                        val newA = (a * 0.45f).toInt().coerceIn(0, 255)
                        pixels[idx] = (newA shl 24) or (c and 0x00FFFFFF)
                    }
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        src.recycle()
        return out
    }

    private fun roundFullBleedIcon(src: Bitmap, radiusRatio: Float): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = minOf(w, h) * radiusRatio
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(src, 0f, 0f, paint)
        src.recycle()
        return out
    }

    private fun isCleanForeground(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        var edgeTotal = 0
        var edgeTransparent = 0
        for (x in 0 until w step 4) {
            edgeTotal += 2
            if (Color.alpha(bmp.getPixel(x, 2)) < 40) edgeTransparent++
            if (Color.alpha(bmp.getPixel(x, h - 3)) < 40) edgeTransparent++
        }
        for (y in 0 until h step 4) {
            edgeTotal += 2
            if (Color.alpha(bmp.getPixel(2, y)) < 40) edgeTransparent++
            if (Color.alpha(bmp.getPixel(w - 3, y)) < 40) edgeTransparent++
        }
        val edgeRatio = if (edgeTotal > 0) edgeTransparent.toFloat() / edgeTotal else 0f
        if (edgeRatio < 0.48f) return false

        var sampleTotal = 0
        var opaqueCount = 0
        for (y in 8 until h - 8 step 8) {
            for (x in 8 until w - 8 step 8) {
                sampleTotal++
                if (Color.alpha(bmp.getPixel(x, y)) > 180) opaqueCount++
            }
        }
        val opaqueRatio = if (sampleTotal > 0) opaqueCount.toFloat() / sampleTotal else 1f
        return opaqueRatio in 0.04f..0.72f
    }

    /**
     * 扫描非透明像素的紧致外接矩形，将图标主体等比居中放大到占画布 targetFillRatio，
     * 消除 AdaptiveIcon foreground 自带的宽阔安全留白，使去底图标与标准满框图标视觉大小一致。
     */
    private fun normalizeContentBounds(src: Bitmap, targetFillRatio: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
                if (alpha > 20) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        if (maxX < minX || maxY < minY) return src
        val contentW = (maxX - minX + 1).toFloat()
        val contentH = (maxY - minY + 1).toFloat()
        val maxDim = maxOf(contentW, contentH)
        val targetMax = w * targetFillRatio

        // 原本已经足够饱满则保持原样
        if (maxDim >= targetMax * 0.96f) return src

        val scale = targetMax / maxDim
        val dstW = contentW * scale
        val dstH = contentH * scale
        val left = (w - dstW) / 2f
        val top = (h - dstH) / 2f

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val srcRect = Rect(minX, minY, maxX + 1, maxY + 1)
        val dstRect = RectF(left, top, left + dstW, top + dstH)
        canvas.drawBitmap(src, srcRect, dstRect, paint)
        src.recycle()
        return out
    }

    private fun tintPureWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun toHighContrastGrayscale(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix().apply {
            setSaturation(0f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1.15f, 0f, 0f, 0f, 45f,
                        0f, 1.15f, 0f, 0f, 45f,
                        0f, 0f, 1.15f, 0f, 45f,
                        0f, 0f, 0f, 0.94f, 0f
                    )
                )
            )
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }
}
