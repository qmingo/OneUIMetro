package com.oneui.metro.service

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import com.oneui.metro.model.CalendarEventItem

/**
 * 读取系统日历未来 3 天内的真实日程事件，驱动 Win8.1 动态日历磁贴。
 */
object CalendarCollector {

    fun collectUpcomingEvents(context: Context, maxCount: Int = 5): List<CalendarEventItem> {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val now = System.currentTimeMillis()
        val endRange = now + 3L * 24 * 60 * 60_000L
        val result = mutableListOf<CalendarEventItem>()

        runCatching {
            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder, now - 30 * 60_000L)
            ContentUris.appendId(builder, endRange)
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION
            )
            context.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                val locIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val seen = mutableSetOf<String>()
                while (cursor.moveToNext() && result.size < maxCount) {
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx)?.trim().orEmpty() else ""
                    if (title.isBlank()) continue
                    val start = if (beginIdx >= 0) cursor.getLong(beginIdx) else 0L
                    val end = if (endIdx >= 0) cursor.getLong(endIdx) else 0L
                    if (end > 0 && end < now) continue
                    val allDay = if (allDayIdx >= 0) cursor.getInt(allDayIdx) != 0 else false
                    val loc = if (locIdx >= 0) cursor.getString(locIdx)?.trim().orEmpty() else ""
                    val key = "$title|$start"
                    if (seen.add(key)) {
                        result.add(CalendarEventItem(title, start, end, allDay, loc))
                    }
                }
            }
        }
        return result
    }
}
