package com.oneui.metro.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * 宿主进程统一位图下采样解码器：
 * - 先 inJustDecodeBounds 读原始尺寸，按磁贴实际目标像素计算 2 的幂 inSampleSize
 * - 对不透明图片（相册/新闻配图/专辑封面/头像/壁纸）优先使用 RGB_565，内存占用直降 50%
 * - 避免 One UI Home 宿主进程因大图解码导致内存上涨或 GC 抖动
 */
object MetroBitmapPool {

    fun decodeSampled(
        bytes: ByteArray?,
        reqMaxWidth: Int,
        reqMaxHeight: Int,
        opaque: Boolean = true
    ): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return@runCatching null

            var inSample = 1
            val targetW = reqMaxWidth.coerceAtLeast(32)
            val targetH = reqMaxHeight.coerceAtLeast(32)
            while ((srcW / (inSample * 2)) >= targetW && (srcH / (inSample * 2)) >= targetH) {
                inSample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = inSample
                inPreferredConfig = if (opaque) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }
}
