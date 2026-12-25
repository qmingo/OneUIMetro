package com.oneui.metro.service

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import java.io.ByteArrayOutputStream

object PhotosCollector {

    fun collectRecentPhotos(context: Context, maxCount: Int = 8): List<ByteArray> {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            @Suppress("DEPRECATION")
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (context.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }

        // 优先只取相机实拍照片（DCIM/Camera），过滤掉截屏与聊天缓存图
        val cameraPhotos = queryByFilter(
            context = context,
            selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            selectionArgs = arrayOf("%DCIM/Camera%"),
            maxCount = maxCount
        )
        if (cameraPhotos.isNotEmpty()) return cameraPhotos

        // 若无相机目录照片，再回退到非截屏/非微信缓存的普通照片
        return queryByFilter(
            context = context,
            selection = "${MediaStore.Images.Media.RELATIVE_PATH} NOT LIKE ? AND ${MediaStore.Images.Media.RELATIVE_PATH} NOT LIKE ? AND ${MediaStore.Images.Media.RELATIVE_PATH} NOT LIKE ?",
            selectionArgs = arrayOf("%Screenshot%", "%WeiXin%", "%WeChat%"),
            maxCount = maxCount
        )
    }

    private fun queryByFilter(
        context: Context,
        selection: String?,
        selectionArgs: Array<String>?,
        maxCount: Int
    ): List<ByteArray> {
        val list = mutableListOf<ByteArray>()
        runCatching {
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                while (cursor.moveToNext() && list.size < maxCount) {
                    if (idCol < 0) break
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    decodeCompact(context, uri)?.let { list.add(it) }
                }
            }
        }
        return list
    }

    private fun decodeCompact(context: Context, uri: android.net.Uri): ByteArray? = runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        // 过滤极端长图（如聊天长截图，高宽比 > 2.4）
        if (boundsOpts.outWidth > 0 && boundsOpts.outHeight > boundsOpts.outWidth * 2.4f) {
            return@runCatching null
        }
        val targetW = 280
        var sample = 1
        while (boundsOpts.outWidth / (sample * 2) >= targetW) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return@runCatching null

        val outW = 280
        val outH = (bmp.height * outW / bmp.width.coerceAtLeast(1)).coerceIn(130, 220)
        val scaled = Bitmap.createScaledBitmap(bmp, outW, outH, true)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        baos.toByteArray()
    }.getOrNull()
}
