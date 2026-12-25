package com.oneui.metro

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.oneui.metro.model.AlbumEffect
import com.oneui.metro.model.MetroConfig
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * 透明多选照片中转 Activity（运行在 com.oneui.metro 进程）：
 * 拉起系统多图选择器，选中 1~12 张照片后在后台线程采样压缩（最长边 720px），
 * 逐张通过广播同步落盘到宿主桌面目录，规避跨进程 URI 权限失效与 Binder 1MB 限制。
 */
class AlbumPickerActivity : Activity() {

    companion object {
        private const val REQ_PICK_ALBUM_IMAGES = 9102
        private const val MAX_PHOTOS = 12
        private val ioExecutor = Executors.newSingleThreadExecutor()
    }

    private var albumId: String = ""
    private var albumTitle: String = "精选相册"
    private var albumEffectId: Int = AlbumEffect.RANDOM.id
    private var isNewAlbum: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        albumId = intent?.getStringExtra(MetroConfig.EXTRA_ALBUM_ID).orEmpty()
        albumTitle = intent?.getStringExtra(MetroConfig.EXTRA_ALBUM_TITLE)?.ifBlank { "精选相册" } ?: "精选相册"
        albumEffectId = intent?.getIntExtra(MetroConfig.EXTRA_ALBUM_EFFECT, AlbumEffect.RANDOM.id) ?: AlbumEffect.RANDOM.id
        isNewAlbum = intent?.getBooleanExtra(MetroConfig.EXTRA_ALBUM_IS_NEW, true) ?: true

        if (albumId.isBlank()) {
            finish()
            return
        }

        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(pick, REQ_PICK_ALBUM_IMAGES)
        }.onFailure {
            val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            runCatching {
                @Suppress("DEPRECATION")
                startActivityForResult(fallback, REQ_PICK_ALBUM_IMAGES)
            }.onFailure {
                Toast.makeText(this, "无法打开系统相册", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_ALBUM_IMAGES || resultCode != RESULT_OK || data == null) {
            finish()
            return
        }

        val uris = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount.coerceAtMost(MAX_PHOTOS)) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        } else {
            data.data?.let { uris.add(it) }
        }

        if (uris.isEmpty()) {
            finish()
            return
        }

        Toast.makeText(this, "正在导入 ${uris.size} 张相册照片...", Toast.LENGTH_SHORT).show()
        val appCtx = applicationContext
        val targetId = albumId
        val targetTitle = albumTitle
        val targetEffect = albumEffectId
        val targetIsNew = isNewAlbum

        ioExecutor.execute {
            val encodedList = mutableListOf<ByteArray>()
            for (uri in uris) {
                decodeAndCompress(uri)?.let { encodedList.add(it) }
            }
            if (encodedList.isNotEmpty()) {
                val total = encodedList.size
                encodedList.forEachIndexed { idx, bytes ->
                    val photoIntent = Intent(MetroConfig.ACTION_CUSTOM_ALBUM_PHOTO).apply {
                        setPackage(MetroConfig.TARGET_LAUNCHER)
                        putExtra(MetroConfig.EXTRA_ALBUM_ID, targetId)
                        putExtra(MetroConfig.EXTRA_ALBUM_PHOTO_INDEX, idx)
                        putExtra(MetroConfig.EXTRA_ALBUM_PHOTO_TOTAL, total)
                        putExtra(MetroConfig.EXTRA_ALBUM_PHOTO_BYTES, bytes)
                    }
                    appCtx.sendBroadcast(photoIntent)
                    // 轻微间隔避免密集广播乱序或触发队列拥塞
                    runCatching { Thread.sleep(25L) }
                }
                val commitIntent = Intent(MetroConfig.ACTION_CUSTOM_ALBUM_COMMIT).apply {
                    setPackage(MetroConfig.TARGET_LAUNCHER)
                    putExtra(MetroConfig.EXTRA_ALBUM_ID, targetId)
                    putExtra(MetroConfig.EXTRA_ALBUM_TITLE, targetTitle)
                    putExtra(MetroConfig.EXTRA_ALBUM_EFFECT, targetEffect)
                    putExtra(MetroConfig.EXTRA_ALBUM_PHOTO_TOTAL, total)
                    putExtra(MetroConfig.EXTRA_ALBUM_IS_NEW, targetIsNew)
                }
                appCtx.sendBroadcast(commitIntent)
            }
        }
        finish()
    }

    private fun decodeAndCompress(uri: Uri): ByteArray? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        val maxSide = 720
        var sample = 1
        while (opts.outWidth / sample > maxSide * 2 || opts.outHeight / sample > maxSide * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val scaled = if (maxOf(bmp.width, bmp.height) > maxSide) {
            val ratio = maxSide.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
            val nw = (bmp.width * ratio).toInt().coerceAtLeast(1)
            val nh = (bmp.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bmp, nw, nh, true).also {
                if (it !== bmp) bmp.recycle()
            }
        } else bmp

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 84, baos)
        scaled.recycle()
        baos.toByteArray()
    }.getOrNull()
}
