package com.oneui.metro.service

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.oneui.metro.model.MetroConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 静态注册在 com.oneui.metro 进程的布局备份读写接收器：
 * 将布局 JSON 保存至 Android/data/com.oneui.metro/files/backups/metro_layout_yyyyMMdd_HHmmss.json，
 * 无需额外存储权限且用户可在文件管理器中直接查看或分享备份文件。
 */
class LayoutBackupReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            MetroConfig.ACTION_SAVE_LAYOUT_BACKUP -> {
                val json = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_JSON).orEmpty()
                if (json.isBlank()) return
                val dir = getBackupDir(context)
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(dir, "metro_layout_$ts.json")
                val ok = runCatching {
                    file.writeText(json, Charsets.UTF_8)
                    mirrorBackupToDownloads(context, file.name, json)
                    true
                }.getOrDefault(false)
                val reply = Intent(MetroConfig.ACTION_LAYOUT_BACKUP_SAVED)
                    .setPackage(MetroConfig.TARGET_LAUNCHER)
                    .putExtra(MetroConfig.EXTRA_BACKUP_OK, ok)
                    .putExtra(MetroConfig.EXTRA_BACKUP_FILENAME, file.name)
                    .putExtra(MetroConfig.EXTRA_BACKUP_PATH, file.absolutePath)
                context.sendBroadcast(reply)
            }

            MetroConfig.ACTION_LIST_LAYOUT_BACKUPS -> {
                val dir = getBackupDir(context)
                val names = ArrayList<String>(
                    dir.listFiles { f -> f.isFile && f.name.endsWith(".json", ignoreCase = true) }
                        ?.sortedByDescending { it.lastModified() }
                        ?.take(20)
                        ?.map { it.name }
                        .orEmpty()
                )
                val reply = Intent(MetroConfig.ACTION_LAYOUT_BACKUPS_LIST)
                    .setPackage(MetroConfig.TARGET_LAUNCHER)
                    .putStringArrayListExtra(MetroConfig.EXTRA_BACKUP_FILES, names)
                    .putExtra(MetroConfig.EXTRA_BACKUP_PATH, dir.absolutePath)
                context.sendBroadcast(reply)
            }

            MetroConfig.ACTION_LOAD_LAYOUT_BACKUP -> {
                val fileName = intent.getStringExtra(MetroConfig.EXTRA_BACKUP_FILENAME)?.trim().orEmpty()
                if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) return
                val file = File(getBackupDir(context), fileName)
                val content = runCatching { if (file.exists()) file.readText(Charsets.UTF_8) else "" }.getOrDefault("")
                val reply = Intent(MetroConfig.ACTION_LAYOUT_BACKUP_LOADED)
                    .setPackage(MetroConfig.TARGET_LAUNCHER)
                    .putExtra(MetroConfig.EXTRA_BACKUP_OK, content.isNotBlank())
                    .putExtra(MetroConfig.EXTRA_BACKUP_FILENAME, fileName)
                    .putExtra(MetroConfig.EXTRA_BACKUP_JSON, content)
                context.sendBroadcast(reply)
            }

            MetroConfig.ACTION_REQUEST_ALL_CONTACTS -> {
                val pending = goAsync()
                Thread {
                    try {
                        val tsv = PeopleCollector.collectAllDirectoryTsv(context, maxCount = 500)
                        val reply = Intent(MetroConfig.ACTION_ALL_CONTACTS_RESULT)
                            .setPackage(MetroConfig.TARGET_LAUNCHER)
                            .putExtra(MetroConfig.EXTRA_CONTACTS_TSV, tsv)
                        context.sendBroadcast(reply)
                    } finally {
                        pending.finish()
                    }
                }.start()
            }
        }
    }

    private fun getBackupDir(context: Context): File {
        val base = context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups")
        if (!base.exists()) base.mkdirs()
        return base
    }

    /** 同步通过 MediaStore.Downloads 备份一份到手机公共 Download/OneUIMetro 目录，卸载重装后仍可保留 */
    private fun mirrorBackupToDownloads(context: Context, fileName: String, json: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OneUIMetro")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    }
}
