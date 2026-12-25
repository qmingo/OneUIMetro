package com.oneui.metro.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.provider.ContactsContract
import com.oneui.metro.model.MetroConfig
import com.oneui.metro.model.PeopleAvatarItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

object PeopleCollector {

    private const val MAX_PERSISTED_AVATARS = 16
    private val notificationAvatars = ConcurrentHashMap<String, PeopleAvatarItem>()
    @Volatile
    private var diskLoaded = false

    private fun ensureDiskLoaded(context: Context) {
        if (diskLoaded) return
        synchronized(this) {
            if (diskLoaded) return
            diskLoaded = true
            runCatching {
                val dir = File(context.filesDir, "people_avatars")
                val indexFile = File(dir, "index.json")
                if (!indexFile.exists()) return@runCatching
                val arr = JSONArray(indexFile.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    val fileName = o.optString("file").trim()
                    val color = o.optInt("color", MetroConfig.METRO_SWATCHES[0])
                    if (name.isEmpty() || fileName.isEmpty()) continue
                    val imgFile = File(dir, fileName)
                    if (!imgFile.exists() || imgFile.length() !in 1..65_536L) continue
                    val bytes = imgFile.readBytes()
                    notificationAvatars.putIfAbsent(name, PeopleAvatarItem(name, bytes, color))
                }
            }
        }
    }

    private fun persistAvatarsToDisk(context: Context) {
        runCatching {
            val dir = File(context.filesDir, "people_avatars")
            if (!dir.exists()) dir.mkdirs()
            val list = notificationAvatars.values.take(MAX_PERSISTED_AVATARS)
            val arr = JSONArray()
            val keepFiles = mutableSetOf("index.json")
            list.forEach { item ->
                val bytes = item.avatarBytes ?: return@forEach
                val fileName = "av_${item.name.hashCode().toUInt().toString(16)}.jpg"
                keepFiles.add(fileName)
                File(dir, fileName).writeBytes(bytes)
                arr.put(
                    JSONObject().apply {
                        put("name", item.name)
                        put("file", fileName)
                        put("color", item.color)
                    }
                )
            }
            File(dir, "index.json").writeText(arr.toString())
            dir.listFiles()?.forEach { f ->
                if (!keepFiles.contains(f.name)) runCatching { f.delete() }
            }
        }
    }

    fun recordNotificationAvatar(context: Context, senderName: String, icon: Icon?) {
        if (senderName.isBlank() || icon == null) return
        ensureDiskLoaded(context)
        runCatching {
            val drawable = icon.loadDrawable(context) ?: return@runCatching
            val bmp = if (drawable is BitmapDrawable && drawable.bitmap != null) {
                drawable.bitmap
            } else {
                val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                val c = Canvas(b)
                drawable.setBounds(0, 0, 64, 64)
                drawable.draw(c)
                b
            }
            val bytes = compressThumbnail(bmp) ?: return@runCatching
            val swatch = MetroConfig.METRO_SWATCHES[Math.abs(senderName.hashCode()) % MetroConfig.METRO_SWATCHES.size]
            notificationAvatars[senderName] = PeopleAvatarItem(senderName, bytes, swatch)
            if (notificationAvatars.size > MAX_PERSISTED_AVATARS) {
                val oldestKey = notificationAvatars.keys.firstOrNull { it != senderName }
                if (oldestKey != null) notificationAvatars.remove(oldestKey)
            }
            persistAvatarsToDisk(context)
        }
    }

    fun collectAll(context: Context, maxCount: Int = 18): List<PeopleAvatarItem> {
        ensureDiskLoaded(context)
        val result = mutableListOf<PeopleAvatarItem>()
        val seenNames = mutableSetOf<String>()

        // 1. 优先加入社交通知收集并持久化缓存的真实头像
        notificationAvatars.values.take(maxCount).forEach { item ->
            if (seenNames.add(item.name)) {
                result.add(item)
            }
        }

        // 2. 读取通讯录联系人（优先有头像，再补纯姓名）
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            val withPhoto = mutableListOf<PeopleAvatarItem>()
            val nameOnly = mutableListOf<PeopleAvatarItem>()
            runCatching {
                // 先批量映射联系人 ID -> 首选电话号码，方便单联系人直拨磁贴使用
                val phoneByContactId = HashMap<Long, String>()
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ),
                    null,
                    null,
                    null
                )?.use { pc ->
                    val idIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                    val numIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (pc.moveToNext()) {
                        val cid = if (idIdx >= 0) pc.getLong(idIdx) else continue
                        if (phoneByContactId.containsKey(cid)) continue
                        val num = if (numIdx >= 0) pc.getString(numIdx)?.trim().orEmpty() else ""
                        if (num.isNotBlank()) phoneByContactId[cid] = num
                    }
                }

                val projection = arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Contacts.PHOTO_THUMBNAIL_URI
                )
                context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                    val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                    val photoIdx = cursor.getColumnIndex(ContactsContract.Contacts.PHOTO_THUMBNAIL_URI)
                    while (cursor.moveToNext() && (withPhoto.size < maxCount || nameOnly.size < maxCount)) {
                        val cid = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                        if (name.isBlank() || seenNames.contains(name)) continue
                        val phone = phoneByContactId[cid].orEmpty()
                        val uriStr = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                        val swatch = MetroConfig.METRO_SWATCHES[Math.abs(name.hashCode()) % MetroConfig.METRO_SWATCHES.size]
                        if (!uriStr.isNullOrBlank() && withPhoto.size < maxCount) {
                            val bytes = loadContactThumbBytes(context, Uri.parse(uriStr))
                            if (bytes != null) {
                                withPhoto.add(PeopleAvatarItem(name, bytes, swatch, phone))
                                seenNames.add(name)
                                continue
                            }
                        }
                        if (nameOnly.size < maxCount) {
                            nameOnly.add(PeopleAvatarItem(name, null, swatch, phone))
                            seenNames.add(name)
                        }
                    }
                }
            }
            for (item in withPhoto) {
                if (result.size >= maxCount) break
                result.add(item)
            }
            for (item in nameOnly) {
                if (result.size >= maxCount) break
                result.add(item)
            }
        }

        return result.take(maxCount)
    }

    /**
     * 轻量读取系统全量通讯录（不含位图，最多 500 人），以紧凑 TSV (name\tphone\tcolor) 返回，供 WP8 人脉抽屉搜索与长按固定。
     */
    fun collectAllDirectoryTsv(context: Context, maxCount: Int = 500): String {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return ""
        }
        val sb = StringBuilder()
        runCatching {
            val phoneByContactId = HashMap<Long, String>()
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { pc ->
                val idIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val numIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (pc.moveToNext()) {
                    val cid = if (idIdx >= 0) pc.getLong(idIdx) else continue
                    if (phoneByContactId.containsKey(cid)) continue
                    val num = if (numIdx >= 0) pc.getString(numIdx)?.trim().orEmpty() else ""
                    if (num.isNotBlank()) phoneByContactId[cid] = num
                }
            }

            val seen = HashSet<String>()
            var count = 0
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
                ),
                null,
                null,
                "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                while (cursor.moveToNext() && count < maxCount) {
                    val cid = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    if (name.isBlank()) continue
                    val phone = phoneByContactId[cid].orEmpty()
                    val dedupKey = "$name|$phone"
                    if (!seen.add(dedupKey)) continue
                    val swatch = MetroConfig.METRO_SWATCHES[Math.abs(name.hashCode()) % MetroConfig.METRO_SWATCHES.size]
                    val safeName = name.replace("\n", "").replace("\t", " ")
                    val safePhone = phone.replace("\n", "").replace("\t", "")
                    sb.append(safeName).append('\t').append(safePhone).append('\t').append(swatch).append('\n')
                    count++
                }
            }
        }
        return sb.toString()
    }

    private fun loadContactThumbBytes(context: Context, uri: Uri): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val bmp = BitmapFactory.decodeStream(stream) ?: return@runCatching null
            val bytes = compressThumbnail(bmp)
            bmp.recycle()
            bytes
        }
    }.getOrNull()

    private fun compressThumbnail(src: Bitmap): ByteArray? = runCatching {
        val scaled = Bitmap.createScaledBitmap(src, 64, 64, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        if (scaled !== src) scaled.recycle()
        out.toByteArray()
    }.getOrNull()
}
