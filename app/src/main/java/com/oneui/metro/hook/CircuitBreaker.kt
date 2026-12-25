package com.oneui.metro.hook

import android.content.Context
import java.io.File

object CircuitBreaker {
    private const val FILE_NAME = "oneui_metro_cb.txt"
    private const val WINDOW_MS = 30_000L
    private const val MAX_CRASHES = 3

    private fun file(context: Context): File = File(context.cacheDir, FILE_NAME)

    fun isTripped(context: Context): Boolean {
        val now = System.currentTimeMillis()
        val recent = readTimestamps(context).filter { now - it <= WINDOW_MS }
        return recent.size >= MAX_CRASHES
    }

    fun recordCrash(context: Context) {
        runCatching {
            val now = System.currentTimeMillis()
            val recent = readTimestamps(context).filter { now - it <= WINDOW_MS } + now
            file(context).writeText(recent.joinToString("\n"))
        }
    }

    fun reset(context: Context) {
        runCatching { file(context).delete() }
    }

    private fun readTimestamps(context: Context): List<Long> = runCatching {
        val f = file(context)
        if (!f.exists()) return emptyList()
        f.readLines().mapNotNull { it.trim().toLongOrNull() }
    }.getOrDefault(emptyList())
}
