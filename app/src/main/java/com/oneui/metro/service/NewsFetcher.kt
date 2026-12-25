package com.oneui.metro.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Xml
import com.oneui.metro.model.NewsItem
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 免 Key 公开中文科技/综合 RSS 资讯拉取器（带多源容错与小图压缩）。
 */
object NewsFetcher {

    data class FeedSource(val name: String, val url: String, val accent: Int)

    val PRESETS: List<FeedSource> = listOf(
        FeedSource("IT之家", "https://www.ithome.com/rss/", Color.parseColor("#A4262C")),
        FeedSource("少数派", "https://sspai.com/feed", Color.parseColor("#B91C1C")),
        FeedSource("36氪", "https://36kr.com/feed", Color.parseColor("#1D4ED8")),
        FeedSource("爱范儿", "https://www.ifanr.com/feed", Color.parseColor("#0E7490")),
        FeedSource("机核", "https://www.gcores.com/rss", Color.parseColor("#C2410C")),
        FeedSource("V2EX", "https://www.v2ex.com/index.xml", Color.parseColor("#334155")),
        FeedSource("Hacker News", "https://hnrss.org/frontpage", Color.parseColor("#B45309"))
    )

    private val SOURCES = PRESETS.take(3)

    private val IMG_REGEX = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

    fun fetchNews(maxItems: Int = 5): List<NewsItem> {
        for (src in SOURCES) {
            val parsed = runCatching { fetchFromSource(src, maxItems) }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        return fallbackItems()
    }

    fun fetchFromCustomFeed(
        name: String,
        url: String,
        accent: Int,
        maxItems: Int = 4
    ): List<NewsItem> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return listOf(
                NewsItem(
                    title = "RSS 地址格式无效",
                    source = name,
                    summary = "请填写以 http:// 或 https:// 开头的 RSS/Atom 订阅地址",
                    link = cleanUrl,
                    accentColor = accent
                )
            )
        }
        val parsed = runCatching {
            fetchFromSource(FeedSource(name, cleanUrl, accent), maxItems)
        }.getOrNull()
        if (!parsed.isNullOrEmpty()) return parsed
        return listOf(
            NewsItem(
                title = "暂时无法拉取「$name」",
                source = name,
                summary = "请检查网络或确认该地址返回标准 RSS / Atom XML",
                link = cleanUrl,
                accentColor = accent
            )
        )
    }

    private fun fetchFromSource(src: FeedSource, maxItems: Int): List<NewsItem> {
        val xml = httpGetText(src.url, timeoutMs = 6000) ?: return emptyList()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        val items = mutableListOf<NewsItem>()
        var inItem = false
        var title = ""
        var link = ""
        var desc = ""
        var imgUrl = ""
        var currentTag = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && items.size < maxItems) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase().orEmpty()
                    if (tag == "item" || tag == "entry") {
                        inItem = true
                        title = ""
                        link = ""
                        desc = ""
                        imgUrl = ""
                    } else if (inItem) {
                        currentTag = tag
                        if (tag == "enclosure" || tag == "content") {
                            val u = parser.getAttributeValue(null, "url").orEmpty()
                            if (imgUrl.isBlank() && isLikelyImage(u)) imgUrl = u
                        } else if (tag == "link") {
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                            if (link.isBlank() && href.startsWith("http")) link = href
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inItem) {
                        val txt = parser.text.orEmpty()
                        when (currentTag) {
                            "title" -> title += txt
                            "link" -> if (link.isBlank()) link += txt
                            "description", "summary", "content:encoded" -> desc += txt
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.lowercase().orEmpty()
                    if (tag == "item" || tag == "entry") {
                        inItem = false
                        val cleanTitle = cleanText(title)
                        if (cleanTitle.isNotBlank()) {
                            if (imgUrl.isBlank()) {
                                val m = IMG_REGEX.find(desc)
                                imgUrl = m?.groupValues?.getOrNull(1).orEmpty()
                            }
                            val cleanDesc = cleanText(desc).take(90)
                            val imgBytes = if (imgUrl.startsWith("http") && items.size < 4) {
                                fetchThumbnail(imgUrl)
                            } else {
                                null
                            }
                            items.add(
                                NewsItem(
                                    title = cleanTitle,
                                    source = src.name,
                                    summary = cleanDesc,
                                    link = link.trim(),
                                    imageBytes = imgBytes,
                                    accentColor = src.accent
                                )
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return items
    }

    private fun isLikelyImage(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http") && (
            lower.contains(".jpg") || lower.contains(".jpeg") ||
                lower.contains(".png") || lower.contains(".webp")
            )
    }

    private fun cleanText(raw: String): String {
        return HTML_TAG_REGEX.replace(raw, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun httpGetText(urlStr: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "OneUIMetro/1.0")
            }
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchThumbnail(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "OneUIMetro/1.0")
            }
            if (conn.responseCode != 200) return null
            val raw = conn.inputStream.use { it.readBytes() }
            if (raw.isEmpty() || raw.size > 4 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > 480 && bounds.outHeight / sample > 480) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return null
            val maxEdge = 320
            val scale = minOf(1f, maxEdge.toFloat() / maxOf(bmp.width, bmp.height))
            val scaled = if (scale < 0.99f) {
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 72, out)
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            out.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fallbackItems(): List<NewsItem> = listOf(
        NewsItem(
            title = "欢迎使用 OneUI Metro 动态资讯磁贴",
            source = "微软资讯风格",
            summary = "联网后自动拉取最新科技与数码头条，点击可直接阅读原文",
            link = "https://www.ithome.com/",
            accentColor = Color.parseColor("#A4262C")
        ),
        NewsItem(
            title = "长按磁贴可调整 4 种标准尺寸与专属配色",
            source = "使用技巧",
            summary = "切换至 4×4 大磁贴可同屏浏览主头条与两条次头条摘要",
            link = "https://sspai.com/",
            accentColor = Color.parseColor("#8C1D40")
        )
    )
}
