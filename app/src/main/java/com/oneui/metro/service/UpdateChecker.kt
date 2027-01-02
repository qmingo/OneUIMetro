package com.oneui.metro.service

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 零后台耗电的 GitHub Release 检查更新工具：
 * - 仅在用户打开设置 App 时按需检查（带 6 小时静默缓存，手动点击随时强刷）
 * - 优先走 GitHub Releases API 获取版本号、更新说明与 APK 直链
 * - 若 API 触发限流（403）则自动回退解析 /releases/latest 302 重定向，永不失效
 */
object UpdateChecker {

    private const val REPO_OWNER = "qmingo"
    private const val REPO_NAME = "OneUIMetro"
    private const val API_LATEST_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val WEB_LATEST_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val CACHE_PREFS = "metro_update_check_cache"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_DESKTOP_LAST_CHECK_MS = "desktop_last_check_ms"
    private const val KEY_IGNORED_VERSION = "ignored_version"
    private const val KEY_CACHED_TAG = "cached_tag"
    private const val KEY_CACHED_VER = "cached_ver"
    private const val KEY_CACHED_NOTES = "cached_notes"
    private const val KEY_CACHED_APK = "cached_apk"
    private const val KEY_CACHED_HTML = "cached_html"

    data class ReleaseInfo(
        val tagName: String,
        val versionName: String,
        val releaseNotes: String,
        val apkDownloadUrl: String?,
        val htmlUrl: String
    )

    fun getCurrentVersionName(context: Context, targetPackage: String = context.packageName): String = runCatching {
        context.packageManager.getPackageInfo(targetPackage, 0).versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")

    fun shouldRunSilentCheck(context: Context): Boolean {
        val sp = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val last = sp.getLong(KEY_LAST_CHECK_MS, 0L)
        return System.currentTimeMillis() - last > 6 * 3600_000L
    }

    fun markCheckedNow(context: Context) {
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
    }

    fun shouldRunDesktopCheck(context: Context): Boolean {
        val sp = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val last = sp.getLong(KEY_DESKTOP_LAST_CHECK_MS, 0L)
        return System.currentTimeMillis() - last > 24 * 3600_000L
    }

    fun markDesktopCheckedNow(context: Context) {
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_DESKTOP_LAST_CHECK_MS, System.currentTimeMillis()).apply()
    }

    fun isVersionIgnored(context: Context, versionName: String): Boolean {
        val sp = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val ignored = sp.getString(KEY_IGNORED_VERSION, "")?.trim().orEmpty()
        return ignored.isNotEmpty() && ignored.equals(versionName.removePrefix("v").removePrefix("V").trim(), ignoreCase = true)
    }

    fun ignoreVersion(context: Context, versionName: String) {
        val clean = versionName.removePrefix("v").removePrefix("V").trim()
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_IGNORED_VERSION, clean).apply()
    }

    fun saveCachedRelease(context: Context, info: ReleaseInfo) {
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHED_TAG, info.tagName)
            .putString(KEY_CACHED_VER, info.versionName)
            .putString(KEY_CACHED_NOTES, info.releaseNotes.take(1500))
            .putString(KEY_CACHED_APK, info.apkDownloadUrl ?: "")
            .putString(KEY_CACHED_HTML, info.htmlUrl)
            .apply()
    }

    fun loadCachedRelease(context: Context): ReleaseInfo? {
        val sp = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val tag = sp.getString(KEY_CACHED_TAG, "")?.trim().orEmpty()
        val ver = sp.getString(KEY_CACHED_VER, "")?.trim().orEmpty()
        if (tag.isEmpty() || ver.isEmpty()) return null
        val notes = sp.getString(KEY_CACHED_NOTES, "").orEmpty()
        val apk = sp.getString(KEY_CACHED_APK, "")?.takeIf { it.isNotBlank() }
        val html = sp.getString(KEY_CACHED_HTML, WEB_LATEST_URL).orEmpty().ifBlank { WEB_LATEST_URL }
        return ReleaseInfo(tag, ver, notes, apk, html)
    }

    fun fetchLatestRelease(): ReleaseInfo? {
        // 1. 优先尝试 GitHub Releases API（完整拿到更新说明和 APK 下载链接）
        fetchViaApi()?.let { return it }
        // 2. API 限流或失败时，通过 302 重定向兜底获取最新 tag
        return fetchViaRedirect()
    }

    private fun fetchViaApi(): ReleaseInfo? = runCatching {
        val conn = (URL(API_LATEST_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OneUIMetro-Updater")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(body)
            val tag = root.optString("tag_name").trim()
            if (tag.isEmpty()) return@runCatching null
            val ver = tag.removePrefix("v").removePrefix("V").trim()
            val notes = root.optString("body").trim()
            val htmlUrl = root.optString("html_url").ifBlank { WEB_LATEST_URL }
            var apkUrl: String? = null
            val assets = root.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val dl = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                        apkUrl = dl
                        break
                    }
                }
            }
            ReleaseInfo(tag, ver, notes, apkUrl, htmlUrl)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun fetchViaRedirect(): ReleaseInfo? = runCatching {
        val conn = (URL(WEB_LATEST_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "OneUIMetro-Updater")
        }
        try {
            val loc = conn.getHeaderField("Location") ?: return@runCatching null
            val idx = loc.lastIndexOf("/tag/")
            if (idx < 0) return@runCatching null
            val tag = loc.substring(idx + 5).substringBefore('?').trim()
            if (tag.isEmpty()) return@runCatching null
            val ver = tag.removePrefix("v").removePrefix("V").trim()
            val guessedApk = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$tag/OneUIMetro-$tag-release.apk"
            ReleaseInfo(
                tagName = tag,
                versionName = ver,
                releaseNotes = "发现新版本 $tag，请前往发布页查看详细更新说明并下载安装。",
                apkDownloadUrl = guessedApk,
                htmlUrl = loc
            )
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /** 语义化版本比对：若 latest > current 返回 true */
    fun isNewerVersion(latest: String, current: String): Boolean {
        val a = latest.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val b = current.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val va = a.getOrElse(i) { 0 }
            val vb = b.getOrElse(i) { 0 }
            if (va != vb) return va > vb
        }
        return false
    }
}
