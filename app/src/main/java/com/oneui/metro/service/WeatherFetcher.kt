package com.oneui.metro.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import com.oneui.metro.model.ForecastDay
import com.oneui.metro.model.WeatherData
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

object WeatherFetcher {

    data class GeoResult(val name: String, val lat: Double, val lon: Double)

    /**
     * 双级零耗电自动定位：
     * 1. 优先读取系统缓存粗略定位（LocationManager.getLastKnownLocation + Geocoder 反地理编码城市/区名）；
     * 2. 若未授权或无缓存坐标，自动回退免费 IP 定位接口。
     */
    fun resolveCurrentLocation(context: Context): GeoResult? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            val loc = getBestLastKnownLocation(context)
            if (loc != null) {
                val cityName = reverseGeocodeCity(context, loc.latitude, loc.longitude)
                    ?: reverseGeocodeOnline(loc.latitude, loc.longitude)
                    ?: resolveByIp()?.name
                if (!cityName.isNullOrBlank()) {
                    return GeoResult(cityName, loc.latitude, loc.longitude)
                }
            }
        }
        return resolveByIp()
    }

    /** 免 Key 在线反向地理编码兜底（解决部分设备 Geocoder 无服务返回 null 导致显示「当前位置」的问题） */
    private fun reverseGeocodeOnline(lat: Double, lon: Double): String? = runCatching {
        val url = "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=zh"
        val body = httpGet(url) ?: return@runCatching null
        val json = JSONObject(body)
        val city = json.optString("city").removeSuffix("市").trim()
        val locality = json.optString("locality").trim()
        val subdiv = json.optString("principalSubdivision").removeSuffix("市").removeSuffix("省").trim()
        when {
            city.isNotEmpty() && locality.isNotEmpty() && city != locality -> "$city · $locality"
            city.isNotEmpty() -> city
            locality.isNotEmpty() -> locality
            subdiv.isNotEmpty() -> subdiv
            else -> null
        }
    }.getOrNull()

    private fun getBestLastKnownLocation(context: Context): Location? = runCatching {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return@runCatching null
        val providers = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        var best: Location? = null
        for (p in providers) {
            val l = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || l.time > best.time) {
                best = l
            }
        }
        best
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun reverseGeocodeCity(context: Context, lat: Double, lon: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        val geocoder = Geocoder(context, Locale.CHINA)
        val list = geocoder.getFromLocation(lat, lon, 1)
        val addr = list?.firstOrNull() ?: return@runCatching null
        val city = addr.locality?.removeSuffix("市")?.trim().orEmpty()
        val district = addr.subLocality?.trim().orEmpty()
        val admin = addr.adminArea?.removeSuffix("市")?.removeSuffix("省")?.trim().orEmpty()
        when {
            city.isNotEmpty() && district.isNotEmpty() && city != district -> "$city · $district"
            city.isNotEmpty() -> city
            district.isNotEmpty() -> district
            admin.isNotEmpty() -> admin
            else -> null
        }
    }.getOrNull()

    private fun resolveByIp(): GeoResult? {
        runCatching {
            val body = httpGet("https://ipwho.is/?lang=zh-CN") ?: return@runCatching null
            val json = JSONObject(body)
            if (!json.optBoolean("success", false)) return@runCatching null
            val city = json.optString("city").ifBlank { json.optString("region") }
            val lat = json.optDouble("latitude", Double.NaN)
            val lon = json.optDouble("longitude", Double.NaN)
            if (city.isNotBlank() && !lat.isNaN() && !lon.isNaN()) {
                return GeoResult(city, lat, lon)
            }
        }
        return runCatching {
            val body = httpGet("http://ip-api.com/json/?lang=zh-CN") ?: return@runCatching null
            val json = JSONObject(body)
            if (json.optString("status") != "success") return@runCatching null
            val city = json.optString("city").ifBlank { json.optString("regionName") }
            val lat = json.optDouble("lat", Double.NaN)
            val lon = json.optDouble("lon", Double.NaN)
            if (city.isNotBlank() && !lat.isNaN() && !lon.isNaN()) {
                GeoResult(city, lat, lon)
            } else null
        }.getOrNull()
    }

    fun geocodeCity(query: String): GeoResult? = runCatching {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=zh&format=json"
        val body = httpGet(url) ?: return@runCatching null
        val root = JSONObject(body)
        val results = root.optJSONArray("results") ?: return@runCatching null
        if (results.length() == 0) return@runCatching null
        val first = results.getJSONObject(0)
        GeoResult(
            name = first.optString("name", query),
            lat = first.getDouble("latitude"),
            lon = first.getDouble("longitude")
        )
    }.getOrNull()

    fun fetchWeather(city: String, lat: Double, lon: Double): WeatherData? = runCatching {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=4"
        val body = httpGet(url) ?: return@runCatching null
        val root = JSONObject(body)
        val current = root.getJSONObject("current")
        val curTemp = current.getDouble("temperature_2m").roundToInt()
        val curCode = current.getInt("weather_code")
        val isDay = current.optInt("is_day", 1) == 1

        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val maxs = daily.getJSONArray("temperature_2m_max")
        val mins = daily.getJSONArray("temperature_2m_min")

        val todayHigh = if (maxs.length() > 0) maxs.getDouble(0).roundToInt() else curTemp
        val todayLow = if (mins.length() > 0) mins.getDouble(0).roundToInt() else curTemp

        val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val outFmt = SimpleDateFormat("EEE", Locale.CHINA)
        val forecasts = mutableListOf<ForecastDay>()
        for (i in 1 until minOf(4, dates.length())) {
            val dayStr = runCatching {
                val d = inFmt.parse(dates.getString(i))
                if (d != null) outFmt.format(d) else "第${i}天"
            }.getOrDefault("第${i}天")
            forecasts.add(
                ForecastDay(
                    dayLabel = dayStr,
                    wmoCode = codes.getInt(i),
                    maxTemp = maxs.getDouble(i).roundToInt(),
                    minTemp = mins.getDouble(i).roundToInt()
                )
            )
        }

        WeatherData(
            city = city,
            tempC = curTemp,
            wmoCode = curCode,
            isDay = isDay,
            todayHigh = todayHigh,
            todayLow = todayLow,
            forecasts = forecasts,
            updatedAt = System.currentTimeMillis()
        )
    }.getOrNull()

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "OneUIMetro/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    fun wmoToDescription(code: Int): String = when (code) {
        0 -> "晴朗"
        1 -> "大部晴朗"
        2 -> "局部多云"
        3 -> "阴天"
        45, 48 -> "雾"
        51, 53, 55 -> "毛毛雨"
        61, 63, 65 -> "降雨"
        66, 67 -> "冻雨"
        71, 73, 75, 77 -> "降雪"
        80, 81, 82 -> "阵雨"
        85, 86 -> "阵雪"
        95, 96, 99 -> "雷阵雨"
        else -> "多云"
    }

    fun wmoToGlyph(code: Int, isDay: Boolean = true): String = when (code) {
        0, 1 -> if (isDay) "☀" else "☾"
        2 -> if (isDay) "⛅" else "☁"
        3 -> "☁"
        45, 48 -> "🌫"
        51, 53, 55, 61, 63, 65, 66, 67, 80, 81, 82 -> "🌧"
        71, 73, 75, 77, 85, 86 -> "❄"
        95, 96, 99 -> "⛈"
        else -> "⛅"
    }

    fun wmoToMetroColor(code: Int, isDay: Boolean): Int {
        if (!isDay) return Color.parseColor("#132A4A")
        return when (code) {
            0, 1 -> Color.parseColor("#0078D7")
            2 -> Color.parseColor("#1B6EC2")
            3, 45, 48 -> Color.parseColor("#3B526B")
            51, 53, 55, 61, 63, 65, 80, 81, 82 -> Color.parseColor("#1E4E79")
            71, 73, 75, 77, 85, 86 -> Color.parseColor("#2B6CB0")
            95, 96, 99 -> Color.parseColor("#2A2F5B")
            else -> Color.parseColor("#1B6EC2")
        }
    }
}
