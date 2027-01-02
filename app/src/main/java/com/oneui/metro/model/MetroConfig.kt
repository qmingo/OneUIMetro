package com.oneui.metro.model

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ThemeStyle(val id: Int, val label: String) {
    CLASSIC_METRO(0, "复古撞色"),
    FLUENT_ACRYLIC(1, "透明毛玻璃"),
    ONEUI_FUSION(2, "One UI 融合");

    companion object {
        fun fromId(id: Int): ThemeStyle = entries.firstOrNull { it.id == id } ?: FLUENT_ACRYLIC
    }
}

enum class OuterScreenStyle(val id: Int, val label: String) {
    WP7(1, "WP7 经典"),
    WP8(2, "WP8 满屏"),
    CURRENT(0, "Win8 分组");

    companion object {
        fun fromId(id: Int): OuterScreenStyle = entries.firstOrNull { it.id == id } ?: WP8
    }
}

enum class ColorAppearance(val id: Int, val label: String) {
    SYSTEM(0, "跟随系统"),
    DARK(1, "深色"),
    LIGHT(2, "浅色");

    companion object {
        fun fromId(id: Int): ColorAppearance = entries.firstOrNull { it.id == id } ?: LIGHT
    }
}

enum class BgPreset(
    val id: Int,
    val label: String,
    val previewColors: IntArray,
    val isLight: Boolean = false
) {
    DEEP_TEAL(0, "瑞羊祥云", intArrayOf(Color.parseColor("#240750"), Color.parseColor("#511A96"))),
    AURORA_RIBBON(1, "经典蓝环", intArrayOf(Color.parseColor("#0A3F8F"), Color.parseColor("#1362C6"))),
    CRIMSON_PRISM(2, "翠林花涡", intArrayOf(Color.parseColor("#042923"), Color.parseColor("#065F46"))),
    VIOLET_CIRCLES(3, "深紫烟波", intArrayOf(Color.parseColor("#1A003D"), Color.parseColor("#2E085E"))),
    AMBER_SHARDS(4, "暖橙奇境", intArrayOf(Color.parseColor("#3D1306"), Color.parseColor("#7C2D12"))),
    BOTANICAL_DARK(5, "钴蓝羽翼", intArrayOf(Color.parseColor("#004A94"), Color.parseColor("#0067C2"))),
    FROST_AZURE(6, "晴空浅灰", intArrayOf(Color.parseColor("#F5F9FD"), Color.parseColor("#D9EBF8")), isLight = true);

    companion object {
        fun fromId(id: Int): BgPreset = entries.firstOrNull { it.id == id } ?: AURORA_RIBBON
    }
}

enum class TileSize(val id: Int, val colSpan: Int, val rowSpan: Int, val label: String) {
    SMALL(0, 1, 1, "小 1×1"),
    MEDIUM(1, 2, 2, "中 2×2"),
    WIDE(2, 4, 2, "宽 4×2"),
    LARGE(3, 4, 4, "大 4×4");

    fun next(): TileSize = when (this) {
        SMALL -> MEDIUM
        MEDIUM -> WIDE
        WIDE -> LARGE
        LARGE -> SMALL
    }

    companion object {
        fun fromId(id: Int): TileSize = entries.firstOrNull { it.id == id } ?: MEDIUM
    }
}

data class PinnedTile(
    val packageName: String,
    val size: TileSize = TileSize.MEDIUM,
    val group: String = DEFAULT_GROUP,
    val customColor: Int? = null,
    val customLabel: String? = null,
    val forceOpaque: Boolean = false
) {
    companion object {
        const val GROUP_DAILY = "日常"
        const val GROUP_TOOLS = "探索与工具"
        const val DEFAULT_GROUP = "常用应用"
        val PRESET_GROUPS = listOf(GROUP_DAILY, GROUP_TOOLS, DEFAULT_GROUP, "效率办公", "影音娱乐")
        const val SYS_PREFIX = "sys:"
        const val LIVE_PREFIX = "live:"
        const val FOLDER_PREFIX = "folder:"
        const val CONTACT_PREFIX = "contact:"
        const val NEWS_PREFIX = "news:"
        const val ALBUM_PREFIX = "album:"
        const val COUNTDOWN_PREFIX = "countdown:"
        const val NOTE_PREFIX = "note:"
        const val PAIR_PREFIX = "pair:"
        const val PET_PREFIX = "pet:"
        const val HABIT_PREFIX = "habit:"
        const val WIDGET_PREFIX = "widget:"
        const val SHORTCUT_PREFIX = "shortcut:"
    }
}

enum class PetKind(val id: Int, val label: String) {
    CAT(0, "极简小猫"),
    DOG(1, "元气柴犬"),
    GHOST(2, "像素幽灵"),
    ASTRO(3, "太空人");

    companion object {
        fun fromId(id: Int): PetKind = entries.firstOrNull { it.id == id } ?: CAT
    }
}

data class PetTileData(
    val id: String,
    val name: String,
    val kindId: Int = PetKind.CAT.id,
    val color: Int = Color.parseColor("#0072C6")
)

data class HabitTileData(
    val id: String,
    val title: String,
    val unit: String = "次",
    val dailyTarget: Int = 1,
    val todayCount: Int = 0,
    val lastDate: String = "",
    val streak: Int = 0,
    val color: Int = Color.parseColor("#008A17")
)

/** 经典怀旧一键主题套装（Lumia / Zune / Surface / WP7） */
enum class ClassicThemePack(
    val title: String,
    val subtitle: String,
    val previewColor: Int,
    val appearance: ColorAppearance,
    val bgPreset: BgPreset,
    val uniformSystemTileColor: Boolean,
    val accentColorIndex: Int,
    val tileAlphaPercent: Int,
    val monochromeIcons: Boolean
) {
    DEFAULT_COLORFUL(
        title = "↺ 恢复默认多彩",
        subtitle = "退出怀旧套装 · 默认浅色多彩",
        previewColor = Color.parseColor("#334155"),
        appearance = ColorAppearance.LIGHT,
        bgPreset = BgPreset.DEEP_TEAL,
        uniformSystemTileColor = false,
        accentColorIndex = 0,
        tileAlphaPercent = 88,
        monochromeIcons = false
    ),
    LUMIA_920_CYAN(
        title = "Lumia 920 湖蓝青",
        subtitle = "经典诺基亚蓝 · 纯黑极简",
        previewColor = Color.parseColor("#1080DD"),
        appearance = ColorAppearance.DARK,
        bgPreset = BgPreset.DEEP_TEAL,
        uniformSystemTileColor = true,
        accentColorIndex = 0,
        tileAlphaPercent = 100,
        monochromeIcons = false
    ),
    LUMIA_1020_YELLOW(
        title = "Lumia 1020 柠檬黄",
        subtitle = "传奇明黄高亮 · 纯黑高对比",
        previewColor = Color.parseColor("#E3C800"),
        appearance = ColorAppearance.DARK,
        bgPreset = BgPreset.AMBER_SHARDS,
        uniformSystemTileColor = true,
        accentColorIndex = 5,
        tileAlphaPercent = 100,
        monochromeIcons = false
    ),
    ZUNE_HD_MAGENTA(
        title = "Zune HD 暗夜洋红",
        subtitle = "微软音乐传奇 · 品红暗黑",
        previewColor = Color.parseColor("#D80073"),
        appearance = ColorAppearance.DARK,
        bgPreset = BgPreset.CRIMSON_PRISM,
        uniformSystemTileColor = true,
        accentColorIndex = 9,
        tileAlphaPercent = 96,
        monochromeIcons = false
    ),
    SURFACE_RT_TEAL(
        title = "Surface RT 极光青",
        subtitle = "Win8.1 官方青绿 · 清爽白底",
        previewColor = Color.parseColor("#00ABA9"),
        appearance = ColorAppearance.LIGHT,
        bgPreset = BgPreset.AURORA_RIBBON,
        uniformSystemTileColor = false,
        accentColorIndex = 2,
        tileAlphaPercent = 92,
        monochromeIcons = false
    ),
    WP7_MONO_CONTRAST(
        title = "WP7 纯白高对比",
        subtitle = "初代芒果风 · 翠绿纯平",
        previewColor = Color.parseColor("#339933"),
        appearance = ColorAppearance.LIGHT,
        bgPreset = BgPreset.BOTANICAL_DARK,
        uniformSystemTileColor = true,
        accentColorIndex = 3,
        tileAlphaPercent = 100,
        monochromeIcons = false
    )
}

data class LiveNotice(
    val packageName: String,
    val title: String,
    val text: String,
    val count: Int,
    val timestamp: Long = System.currentTimeMillis()
)

data class MediaState(
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val packageName: String = "",
    val albumArtBytes: ByteArray? = null
)

data class ForecastDay(
    val dayLabel: String,
    val wmoCode: Int,
    val maxTemp: Int,
    val minTemp: Int
)

data class WeatherData(
    val city: String,
    val tempC: Int,
    val wmoCode: Int,
    val isDay: Boolean = true,
    val todayHigh: Int,
    val todayLow: Int,
    val forecasts: List<ForecastDay> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString("w_city", city)
        putInt("w_temp", tempC)
        putInt("w_code", wmoCode)
        putBoolean("w_day", isDay)
        putInt("w_high", todayHigh)
        putInt("w_low", todayLow)
        putLong("w_ts", updatedAt)
        val fStr = forecasts.joinToString("|") { "${it.dayLabel},${it.wmoCode},${it.maxTemp},${it.minTemp}" }
        putString("w_fc", fStr)
    }

    companion object {
        fun fromBundle(b: Bundle?): WeatherData? {
            if (b == null || !b.containsKey("w_temp")) return null
            val fcRaw = b.getString("w_fc").orEmpty()
            val fcList = if (fcRaw.isBlank()) emptyList() else fcRaw.split('|').mapNotNull { seg ->
                val p = seg.split(',')
                if (p.size < 4) null
                else ForecastDay(
                    dayLabel = p[0],
                    wmoCode = p[1].toIntOrNull() ?: 0,
                    maxTemp = p[2].toIntOrNull() ?: 0,
                    minTemp = p[3].toIntOrNull() ?: 0
                )
            }
            return WeatherData(
                city = b.getString("w_city", "北京"),
                tempC = b.getInt("w_temp", 0),
                wmoCode = b.getInt("w_code", 0),
                isDay = b.getBoolean("w_day", true),
                todayHigh = b.getInt("w_high", 0),
                todayLow = b.getInt("w_low", 0),
                forecasts = fcList,
                updatedAt = b.getLong("w_ts", 0L)
            )
        }
    }
}

data class PeopleAvatarItem(
    val name: String,
    val avatarBytes: ByteArray?,
    val color: Int,
    val phone: String = ""
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString("p_name", name)
        if (avatarBytes != null) putByteArray("p_bytes", avatarBytes)
        putInt("p_color", color)
        if (phone.isNotBlank()) putString("p_phone", phone)
    }

    companion object {
        fun fromBundle(b: Bundle): PeopleAvatarItem? {
            val name = b.getString("p_name").orEmpty()
            if (name.isBlank()) return null
            return PeopleAvatarItem(
                name = name,
                avatarBytes = b.getByteArray("p_bytes"),
                color = b.getInt("p_color", Color.parseColor("#0078D7")),
                phone = b.getString("p_phone").orEmpty()
            )
        }
    }
}

data class NewsItem(
    val title: String,
    val source: String,
    val summary: String,
    val link: String,
    val imageBytes: ByteArray? = null,
    val accentColor: Int = Color.parseColor("#A4262C")
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString("n_title", title)
        putString("n_source", source)
        putString("n_summary", summary)
        putString("n_link", link)
        if (imageBytes != null) putByteArray("n_img", imageBytes)
        putInt("n_color", accentColor)
    }

    companion object {
        fun fromBundle(b: Bundle): NewsItem? {
            val title = b.getString("n_title").orEmpty()
            if (title.isBlank()) return null
            return NewsItem(
                title = title,
                source = b.getString("n_source", "资讯"),
                summary = b.getString("n_summary", ""),
                link = b.getString("n_link", ""),
                imageBytes = b.getByteArray("n_img"),
                accentColor = b.getInt("n_color", Color.parseColor("#A4262C"))
            )
        }
    }
}

data class FolderData(
    val id: String,
    val title: String,
    val packages: List<String>
)

data class ContactTileData(
    val id: String,
    val name: String,
    val phone: String,
    val color: Int,
    val avatarBase64: String? = null
)

data class CustomNewsFeedData(
    val id: String,
    val name: String,
    val url: String,
    val color: Int
)

enum class AlbumEffect(val id: Int, val label: String) {
    RANDOM(0, "随机轮换特效"),
    CROSSFADE(1, "淡入淡出"),
    HEART_ZOOM(2, "爱心缩放"),
    KEN_BURNS(3, "电影推拉"),
    METRO_FLIP(4, "3D 翻转"),
    SLIDE_PUSH(5, "滑动推入"),
    CIRCLE_REVEAL(6, "圆形绽放");

    companion object {
        fun fromId(id: Int): AlbumEffect = entries.firstOrNull { it.id == id } ?: RANDOM
    }
}

data class CustomAlbumData(
    val id: String,
    val title: String,
    val effectId: Int = AlbumEffect.RANDOM.id,
    val imageFiles: List<String> = emptyList()
)

data class CountdownTileData(
    val id: String,
    val title: String,
    val targetDateYmd: String,
    val color: Int
)

data class NoteCheckItem(
    val text: String,
    val done: Boolean = false
)

data class NoteTileData(
    val id: String,
    val title: String,
    val items: List<NoteCheckItem> = emptyList(),
    val color: Int
)

data class AppPairTileData(
    val id: String,
    val title: String,
    val leftPkg: String,
    val rightPkg: String,
    val leftColor: Int,
    val rightColor: Int
)

data class LiveActivityState(
    val packageName: String,
    val category: String,
    val title: String,
    val detail: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class CalendarEventItem(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean = false,
    val location: String = ""
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString("c_title", title)
        putLong("c_start", startMillis)
        putLong("c_end", endMillis)
        putBoolean("c_allday", allDay)
        if (location.isNotBlank()) putString("c_loc", location)
    }

    companion object {
        fun fromBundle(b: Bundle): CalendarEventItem? {
            val title = b.getString("c_title").orEmpty()
            if (title.isBlank()) return null
            return CalendarEventItem(
                title = title,
                startMillis = b.getLong("c_start", 0L),
                endMillis = b.getLong("c_end", 0L),
                allDay = b.getBoolean("c_allday", false),
                location = b.getString("c_loc", "")
            )
        }
    }
}

data class MetroConfig(
    val enabled: Boolean = true,
    val theme: ThemeStyle = ThemeStyle.CLASSIC_METRO,
    val cornerRadiusDp: Int = 0,
    val tileAlphaPercent: Int = 88,
    val liveFlipEnabled: Boolean = true,
    val autoIconColor: Boolean = true,
    val horizontalOnWide: Boolean = true,
    val entranceAnimEnabled: Boolean = true,
    val monochromeIcons: Boolean = false,
    val bgPreset: BgPreset = BgPreset.AURORA_RIBBON,
    val autoLocateWeather: Boolean = true,
    val uniformSystemTileColor: Boolean = false,
    val accentColorIndex: Int = 0,
    val outerStyle: OuterScreenStyle = OuterScreenStyle.WP8,
    val wp8BlackGutterMask: Boolean = true,
    val appearance: ColorAppearance = ColorAppearance.LIGHT,
    val hideNavBar: Boolean = false,
    val doubleTapToSleep: Boolean = true,
    val autoTimeWallpaper: Boolean = false,
    val flexDeskClockEnabled: Boolean = false,
    val flexDeskShowAlbum: Boolean = true,
    val userName: String = "",
    val weatherCity: String = "北京",
    val weatherLat: Double = 39.9042,
    val weatherLon: Double = 116.4074
) {
    fun saveTo(prefs: SharedPreferences) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_THEME, theme.id)
            .putInt(KEY_RADIUS, cornerRadiusDp.coerceIn(0, 24))
            .putInt(KEY_ALPHA, tileAlphaPercent.coerceIn(MIN_ALPHA_PERCENT, 100))
            .putBoolean(KEY_FLIP, liveFlipEnabled)
            .putBoolean(KEY_AUTO_COLOR, autoIconColor)
            .putBoolean(KEY_HORIZ_WIDE, horizontalOnWide)
            .putBoolean(KEY_ENTRANCE, entranceAnimEnabled)
            .putBoolean(KEY_MONO_ICONS, monochromeIcons)
            .putInt(KEY_BG_PRESET, bgPreset.id)
            .putBoolean(KEY_AUTO_LOCATE, autoLocateWeather)
            .putBoolean(KEY_UNIFORM_SYS_COLOR, uniformSystemTileColor)
            .putInt(KEY_ACCENT_INDEX, accentColorIndex.coerceIn(0, WIN81_ACCENT_COLORS.lastIndex))
            .putInt(KEY_OUTER_STYLE, outerStyle.id)
            .putBoolean(KEY_WP8_BLACK_GUTTER, wp8BlackGutterMask)
            .putInt(KEY_APPEARANCE, appearance.id)
            .putBoolean(KEY_HIDE_NAV_BAR, hideNavBar)
            .putBoolean(KEY_DOUBLE_TAP_SLEEP, doubleTapToSleep)
            .putBoolean(KEY_AUTO_TIME_WP, autoTimeWallpaper)
            .putBoolean(KEY_FLEX_DESK_CLOCK, flexDeskClockEnabled)
            .putBoolean(KEY_FLEX_DESK_ALBUM, flexDeskShowAlbum)
            .putString(KEY_USER_NAME, userName)
            .putString(KEY_WEATHER_CITY, weatherCity)
            .putString(KEY_WEATHER_LAT, weatherLat.toString())
            .putString(KEY_WEATHER_LON, weatherLon.toString())
            .apply()
    }

    fun toBundle(): Bundle = Bundle().apply {
        putBoolean(KEY_ENABLED, enabled)
        putInt(KEY_THEME, theme.id)
        putInt(KEY_RADIUS, cornerRadiusDp.coerceIn(0, 24))
        putInt(KEY_ALPHA, tileAlphaPercent.coerceIn(MIN_ALPHA_PERCENT, 100))
        putBoolean(KEY_FLIP, liveFlipEnabled)
        putBoolean(KEY_AUTO_COLOR, autoIconColor)
        putBoolean(KEY_HORIZ_WIDE, horizontalOnWide)
        putBoolean(KEY_ENTRANCE, entranceAnimEnabled)
        putBoolean(KEY_MONO_ICONS, monochromeIcons)
        putInt(KEY_BG_PRESET, bgPreset.id)
        putBoolean(KEY_AUTO_LOCATE, autoLocateWeather)
        putBoolean(KEY_UNIFORM_SYS_COLOR, uniformSystemTileColor)
        putInt(KEY_ACCENT_INDEX, accentColorIndex.coerceIn(0, WIN81_ACCENT_COLORS.lastIndex))
        putInt(KEY_OUTER_STYLE, outerStyle.id)
        putBoolean(KEY_WP8_BLACK_GUTTER, wp8BlackGutterMask)
        putInt(KEY_APPEARANCE, appearance.id)
        putBoolean(KEY_HIDE_NAV_BAR, hideNavBar)
        putBoolean(KEY_DOUBLE_TAP_SLEEP, doubleTapToSleep)
        putBoolean(KEY_AUTO_TIME_WP, autoTimeWallpaper)
        putBoolean(KEY_FLEX_DESK_CLOCK, flexDeskClockEnabled)
        putBoolean(KEY_FLEX_DESK_ALBUM, flexDeskShowAlbum)
        putString(KEY_USER_NAME, userName)
        putString(KEY_WEATHER_CITY, weatherCity)
        putDouble(KEY_WEATHER_LAT, weatherLat)
        putDouble(KEY_WEATHER_LON, weatherLon)
    }

    fun palette(): IntArray = when (theme) {
        ThemeStyle.CLASSIC_METRO -> intArrayOf(
            Color.parseColor("#0072C6"),
            Color.parseColor("#008299"),
            Color.parseColor("#5133AB"),
            Color.parseColor("#AC193D"),
            Color.parseColor("#D24726"),
            Color.parseColor("#008A17"),
            Color.parseColor("#094AB2"),
            Color.parseColor("#2672EC")
        )
        ThemeStyle.FLUENT_ACRYLIC -> intArrayOf(
            Color.parseColor("#334155"),
            Color.parseColor("#1E3A5F"),
            Color.parseColor("#312E81"),
            Color.parseColor("#164E63"),
            Color.parseColor("#3F2E56"),
            Color.parseColor("#1E293B")
        )
        ThemeStyle.ONEUI_FUSION -> intArrayOf(
            Color.parseColor("#6B8472"),
            Color.parseColor("#B56D52"),
            Color.parseColor("#C2A98A"),
            Color.parseColor("#4D5B53"),
            Color.parseColor("#5C6B7A"),
            Color.parseColor("#3A403D")
        )
    }

    fun accentColor(): Int = WIN81_ACCENT_COLORS[accentColorIndex.coerceIn(0, WIN81_ACCENT_COLORS.lastIndex)]

    fun isLightTheme(context: Context): Boolean = when (appearance) {
        ColorAppearance.LIGHT -> true
        ColorAppearance.DARK -> false
        ColorAppearance.SYSTEM -> (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    companion object {
        const val MODULE_PACKAGE = "com.oneui.metro"
        const val TARGET_LAUNCHER = "com.sec.android.app.launcher"
        const val PREFS_NAME = "metro_prefs"
        const val HOST_PINS_PREFS = "oneui_metro_host_pins"
        private const val HOST_CONFIG_MIRROR_PREFS = "oneui_metro_host_cfg_mirror"
        private const val KEY_CACHED_WEATHER_JSON = "cached_weather_json_v1"
        private const val KEY_CACHED_NEWS_PREFIX = "cached_news_json_v1_"
        private const val KEY_CACHED_PEOPLE_JSON = "cached_people_json_v1"
        private const val KEY_CUSTOM_ALBUMS_JSON = "custom_albums_json_v1"
        private const val KEY_COUNTDOWNS_JSON = "custom_countdowns_json_v1"
        private const val KEY_NOTES_JSON = "custom_notes_json_v1"
        private const val KEY_APP_PAIRS_JSON = "custom_app_pairs_json_v1"
        private const val KEY_PET_TILES_JSON = "custom_pet_tiles_json_v1"
        private const val KEY_HABIT_TILES_JSON = "custom_habit_tiles_json_v1"
        private const val KEY_HIDDEN_PACKAGES_JSON = "hidden_packages_json_v1"

        const val ACTION_LIVE_ACTIVITY_UPDATE = "com.oneui.metro.ACTION_LIVE_ACTIVITY_UPDATE"
        const val EXTRA_LA_ACTIVE = "la_active"
        const val EXTRA_LA_PKG = "la_pkg"
        const val EXTRA_LA_CAT = "la_cat"
        const val EXTRA_LA_TITLE = "la_title"
        const val EXTRA_LA_DETAIL = "la_detail"

        const val ACTION_CUSTOM_ALBUM_PHOTO = "com.oneui.metro.ACTION_CUSTOM_ALBUM_PHOTO"
        const val ACTION_CUSTOM_ALBUM_COMMIT = "com.oneui.metro.ACTION_CUSTOM_ALBUM_COMMIT"
        const val EXTRA_ALBUM_ID = "album_id"
        const val EXTRA_ALBUM_TITLE = "album_title"
        const val EXTRA_ALBUM_EFFECT = "album_effect"
        const val EXTRA_ALBUM_PHOTO_INDEX = "album_photo_index"
        const val EXTRA_ALBUM_PHOTO_TOTAL = "album_photo_total"
        const val EXTRA_ALBUM_PHOTO_BYTES = "album_photo_bytes"
        const val EXTRA_ALBUM_IS_NEW = "album_is_new"

        const val ACTION_RELOAD_CONFIG = "com.oneui.metro.ACTION_RELOAD_CONFIG"
        const val ACTION_RESET_CB = "com.oneui.metro.ACTION_RESET_CB"
        const val ACTION_RESET_PINS = "com.oneui.metro.ACTION_RESET_PINS"
        const val ACTION_RESTART_LAUNCHER = "com.oneui.metro.ACTION_RESTART_LAUNCHER"
        const val ACTION_RESTART_LAUNCHER_ACK = "com.oneui.metro.ACTION_RESTART_LAUNCHER_ACK"
        const val ACTION_LIVE_NOTIFICATION = "com.oneui.metro.ACTION_LIVE_NOTIFICATION"
        const val ACTION_MEDIA_UPDATE = "com.oneui.metro.ACTION_MEDIA_UPDATE"
        const val ACTION_MEDIA_CONTROL = "com.oneui.metro.ACTION_MEDIA_CONTROL"
        const val ACTION_REQUEST_LIVE_SYNC = "com.oneui.metro.ACTION_REQUEST_LIVE_SYNC"
        const val ACTION_WEATHER_UPDATE = "com.oneui.metro.ACTION_WEATHER_UPDATE"
        const val ACTION_PEOPLE_UPDATE = "com.oneui.metro.ACTION_PEOPLE_UPDATE"
        const val ACTION_PHOTOS_UPDATE = "com.oneui.metro.ACTION_PHOTOS_UPDATE"
        const val ACTION_WALLPAPER_UPDATE = "com.oneui.metro.ACTION_WALLPAPER_UPDATE"
        const val ACTION_NEWS_UPDATE = "com.oneui.metro.ACTION_NEWS_UPDATE"
        const val ACTION_REQUEST_CUSTOM_NEWS = "com.oneui.metro.ACTION_REQUEST_CUSTOM_NEWS"
        const val ACTION_CALENDAR_UPDATE = "com.oneui.metro.ACTION_CALENDAR_UPDATE"
        const val ACTION_USER_AVATAR_UPDATE = "com.oneui.metro.ACTION_USER_AVATAR_UPDATE"
        const val ACTION_SAVE_LAYOUT_BACKUP = "com.oneui.metro.ACTION_SAVE_LAYOUT_BACKUP"
        const val ACTION_LAYOUT_BACKUP_SAVED = "com.oneui.metro.ACTION_LAYOUT_BACKUP_SAVED"
        const val ACTION_LIST_LAYOUT_BACKUPS = "com.oneui.metro.ACTION_LIST_LAYOUT_BACKUPS"
        const val ACTION_LAYOUT_BACKUPS_LIST = "com.oneui.metro.ACTION_LAYOUT_BACKUPS_LIST"
        const val ACTION_LOAD_LAYOUT_BACKUP = "com.oneui.metro.ACTION_LOAD_LAYOUT_BACKUP"
        const val ACTION_LAYOUT_BACKUP_LOADED = "com.oneui.metro.ACTION_LAYOUT_BACKUP_LOADED"
        const val ACTION_REQUEST_ALL_CONTACTS = "com.oneui.metro.ACTION_REQUEST_ALL_CONTACTS"
        const val ACTION_ALL_CONTACTS_RESULT = "com.oneui.metro.ACTION_ALL_CONTACTS_RESULT"

        const val EXTRA_PKG = "pkg"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_COUNT = "count"
        const val EXTRA_REMOVED = "removed"
        const val EXTRA_ARTIST = "artist"
        const val EXTRA_PLAYING = "playing"
        const val EXTRA_ALBUM_ART = "album_art"
        const val EXTRA_MEDIA_CMD = "media_cmd"
        const val EXTRA_PEOPLE_LIST = "people_list"
        const val EXTRA_PHOTOS_LIST = "photos_list"
        const val EXTRA_WALLPAPER_BYTES = "wallpaper_bytes"
        const val EXTRA_NEWS_LIST = "news_list"
        const val EXTRA_NEWS_FEED_ID = "news_feed_id"
        const val EXTRA_NEWS_FEED_NAME = "news_feed_name"
        const val EXTRA_NEWS_FEED_URL = "news_feed_url"
        const val EXTRA_NEWS_FEED_COLOR = "news_feed_color"
        const val EXTRA_NEWS_FORCE = "news_force"
        const val EXTRA_CALENDAR_LIST = "calendar_list"
        const val EXTRA_USER_AVATAR_BYTES = "user_avatar_bytes"
        const val EXTRA_BACKUP_JSON = "backup_json"
        const val EXTRA_BACKUP_FILENAME = "backup_filename"
        const val EXTRA_BACKUP_PATH = "backup_path"
        const val EXTRA_BACKUP_FILES = "backup_files"
        const val EXTRA_BACKUP_OK = "backup_ok"
        const val EXTRA_CONTACTS_TSV = "contacts_tsv"
        private const val WALLPAPER_FILE_NAME = "oneui_metro_custom_bg.jpg"
        private const val USER_AVATAR_FILE_NAME = "oneui_metro_user_avatar.jpg"

        const val MEDIA_CMD_PLAY_PAUSE = "play_pause"
        const val MEDIA_CMD_NEXT = "next"
        const val MEDIA_CMD_PREV = "prev"

        const val MIN_ALPHA_PERCENT = 0

        private const val KEY_ENABLED = "enabled"
        private const val KEY_THEME = "theme"
        private const val KEY_RADIUS = "corner_radius_dp"
        private const val KEY_ALPHA = "tile_alpha_percent"
        private const val KEY_FLIP = "live_flip_enabled"
        private const val KEY_AUTO_COLOR = "auto_icon_color"
        private const val KEY_HORIZ_WIDE = "horizontal_on_wide"
        private const val KEY_ENTRANCE = "entrance_anim_enabled"
        private const val KEY_MONO_ICONS = "monochrome_icons"
        private const val KEY_BG_PRESET = "bg_preset"
        private const val KEY_AUTO_LOCATE = "auto_locate_weather"
        private const val KEY_UNIFORM_SYS_COLOR = "uniform_sys_color"
        private const val KEY_ACCENT_INDEX = "accent_color_index"
        private const val KEY_OUTER_STYLE = "outer_screen_style"
        private const val KEY_WP8_BLACK_GUTTER = "wp8_black_gutter_mask"
        private const val KEY_APPEARANCE = "color_appearance"
        private const val KEY_LIGHT_THEME = "light_theme"
        private const val KEY_HIDE_NAV_BAR = "hide_nav_bar"
        private const val KEY_DOUBLE_TAP_SLEEP = "double_tap_to_sleep"
        private const val KEY_AUTO_TIME_WP = "auto_time_wallpaper"
        private const val KEY_FLEX_DESK_CLOCK = "flex_desk_clock_enabled"
        private const val KEY_FLEX_DESK_ALBUM = "flex_desk_show_album"
        private const val KEY_KNOWN_SHORTCUTS = "known_pinned_shortcuts_v2"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_WEATHER_CITY = "weather_city"
        private const val KEY_WEATHER_LAT = "weather_lat"
        private const val KEY_WEATHER_LON = "weather_lon"
        private const val KEY_PINNED_TILES = "pinned_tiles_v2"
        private const val KEY_HAS_CUSTOM_PINS = "has_custom_pins_v2"

        /** 微软 WP7.5 Mango 官方精确 11 色（含 Lumia 诺基亚蓝）+ Win8.1 经典 5 色 = 16 色强调色板 */
        val WIN81_ACCENT_COLORS = intArrayOf(
            Color.parseColor("#1080DD"), // 诺基亚蓝 Nokia Blue (WP7)
            Color.parseColor("#1BA1E2"), // 天蓝 Blue (WP7)
            Color.parseColor("#00ABA9"), // 青绿 Teal (WP7)
            Color.parseColor("#339933"), // 翠绿 Green (WP7)
            Color.parseColor("#8CBF26"), // 青柠 Lime (WP7)
            Color.parseColor("#E3C800"), // 柠檬黄 Yellow (WP8/Lumia)
            Color.parseColor("#F09609"), // 芒果橙 Mango (WP7.5)
            Color.parseColor("#A05000"), // 棕色 Brown (WP7)
            Color.parseColor("#E51400"), // 正红 Red (WP7)
            Color.parseColor("#D80073"), // 品红 Magenta (WP7)
            Color.parseColor("#E671B8"), // 粉红 Pink (WP7)
            Color.parseColor("#A200FF"), // 亮紫 Purple (WP7)
            Color.parseColor("#0072C6"), // 钴蓝 Cobalt (Win8.1)
            Color.parseColor("#FA6800"), // 琥珀橙 Orange (Win8.1)
            Color.parseColor("#AC193D"), // 石榴红 Crimson (Win8.1)
            Color.parseColor("#5133AB"), // 皇家紫 Indigo (Win8.1)
            Color.parseColor("#475569")  // 石墨灰 Steel (Win8.1)
        )

        val ACCENT_COLOR_NAMES = arrayOf(
            "诺基亚蓝 (WP7)", "天蓝 (WP7)", "青绿 (WP7)", "翠绿 (WP7)", "青柠 (WP7)",
            "柠檬黄 (WP8)", "芒果橙 (WP7)", "棕色 (WP7)", "正红 (WP7)", "品红 (WP7)", "粉红 (WP7)", "亮紫 (WP7)",
            "钴蓝 (Win8)", "琥珀橙 (Win8)", "石榴红 (Win8)", "皇家紫 (Win8)", "石墨灰 (Win8)"
        )

        val METRO_SWATCHES = WIN81_ACCENT_COLORS

        fun loadFrom(prefs: SharedPreferences): MetroConfig = MetroConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            theme = ThemeStyle.fromId(prefs.getInt(KEY_THEME, ThemeStyle.CLASSIC_METRO.id)),
            cornerRadiusDp = prefs.getInt(KEY_RADIUS, 0).coerceIn(0, 24),
            tileAlphaPercent = prefs.getInt(KEY_ALPHA, 88).coerceIn(MIN_ALPHA_PERCENT, 100),
            liveFlipEnabled = prefs.getBoolean(KEY_FLIP, true),
            autoIconColor = prefs.getBoolean(KEY_AUTO_COLOR, true),
            horizontalOnWide = prefs.getBoolean(KEY_HORIZ_WIDE, true),
            entranceAnimEnabled = prefs.getBoolean(KEY_ENTRANCE, true),
            monochromeIcons = prefs.getBoolean(KEY_MONO_ICONS, false),
            bgPreset = BgPreset.fromId(prefs.getInt(KEY_BG_PRESET, BgPreset.AURORA_RIBBON.id)),
            autoLocateWeather = prefs.getBoolean(KEY_AUTO_LOCATE, true),
            uniformSystemTileColor = prefs.getBoolean(KEY_UNIFORM_SYS_COLOR, false),
            accentColorIndex = prefs.getInt(KEY_ACCENT_INDEX, 0).coerceIn(0, WIN81_ACCENT_COLORS.lastIndex),
            outerStyle = OuterScreenStyle.fromId(prefs.getInt(KEY_OUTER_STYLE, OuterScreenStyle.WP8.id)),
            wp8BlackGutterMask = prefs.getBoolean(KEY_WP8_BLACK_GUTTER, true),
            appearance = if (prefs.contains(KEY_APPEARANCE)) {
                ColorAppearance.fromId(prefs.getInt(KEY_APPEARANCE, ColorAppearance.LIGHT.id))
            } else if (prefs.contains(KEY_LIGHT_THEME)) {
                if (prefs.getBoolean(KEY_LIGHT_THEME, true)) ColorAppearance.LIGHT else ColorAppearance.DARK
            } else {
                ColorAppearance.LIGHT
            },
            hideNavBar = prefs.getBoolean(KEY_HIDE_NAV_BAR, false),
            doubleTapToSleep = prefs.getBoolean(KEY_DOUBLE_TAP_SLEEP, true),
            autoTimeWallpaper = prefs.getBoolean(KEY_AUTO_TIME_WP, false),
            flexDeskClockEnabled = prefs.getBoolean(KEY_FLEX_DESK_CLOCK, false),
            flexDeskShowAlbum = prefs.getBoolean(KEY_FLEX_DESK_ALBUM, true),
            userName = prefs.getString(KEY_USER_NAME, "") ?: "",
            weatherCity = prefs.getString(KEY_WEATHER_CITY, "北京") ?: "北京",
            weatherLat = prefs.getString(KEY_WEATHER_LAT, "39.9042")?.toDoubleOrNull() ?: 39.9042,
            weatherLon = prefs.getString(KEY_WEATHER_LON, "116.4074")?.toDoubleOrNull() ?: 116.4074
        )

        fun fromBundle(b: Bundle?): MetroConfig? {
            if (b == null || !b.containsKey(KEY_THEME)) return null
            return MetroConfig(
                enabled = b.getBoolean(KEY_ENABLED, true),
                theme = ThemeStyle.fromId(b.getInt(KEY_THEME, ThemeStyle.CLASSIC_METRO.id)),
                cornerRadiusDp = b.getInt(KEY_RADIUS, 0).coerceIn(0, 24),
                tileAlphaPercent = b.getInt(KEY_ALPHA, 88).coerceIn(MIN_ALPHA_PERCENT, 100),
                liveFlipEnabled = b.getBoolean(KEY_FLIP, true),
                autoIconColor = b.getBoolean(KEY_AUTO_COLOR, true),
                horizontalOnWide = b.getBoolean(KEY_HORIZ_WIDE, true),
                entranceAnimEnabled = b.getBoolean(KEY_ENTRANCE, true),
                monochromeIcons = b.getBoolean(KEY_MONO_ICONS, false),
                bgPreset = BgPreset.fromId(b.getInt(KEY_BG_PRESET, BgPreset.AURORA_RIBBON.id)),
                autoLocateWeather = b.getBoolean(KEY_AUTO_LOCATE, true),
                uniformSystemTileColor = b.getBoolean(KEY_UNIFORM_SYS_COLOR, false),
                accentColorIndex = b.getInt(KEY_ACCENT_INDEX, 0).coerceIn(0, WIN81_ACCENT_COLORS.lastIndex),
                outerStyle = OuterScreenStyle.fromId(b.getInt(KEY_OUTER_STYLE, OuterScreenStyle.WP8.id)),
                wp8BlackGutterMask = b.getBoolean(KEY_WP8_BLACK_GUTTER, true),
                appearance = ColorAppearance.fromId(b.getInt(KEY_APPEARANCE, ColorAppearance.LIGHT.id)),
                hideNavBar = b.getBoolean(KEY_HIDE_NAV_BAR, false),
                doubleTapToSleep = b.getBoolean(KEY_DOUBLE_TAP_SLEEP, true),
                autoTimeWallpaper = b.getBoolean(KEY_AUTO_TIME_WP, false),
                flexDeskClockEnabled = b.getBoolean(KEY_FLEX_DESK_CLOCK, false),
                flexDeskShowAlbum = b.getBoolean(KEY_FLEX_DESK_ALBUM, true),
                userName = b.getString(KEY_USER_NAME, "") ?: "",
                weatherCity = b.getString(KEY_WEATHER_CITY, "北京") ?: "北京",
                weatherLat = b.getDouble(KEY_WEATHER_LAT, 39.9042),
                weatherLon = b.getDouble(KEY_WEATHER_LON, 116.4074)
            )
        }

        @Suppress("DEPRECATION")
        fun getModulePrefs(context: Context): SharedPreferences {
            return try {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE)
            } catch (_: SecurityException) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
        }

        fun loadPinnedTiles(context: Context): List<PinnedTile>? {
            val prefs = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_HAS_CUSTOM_PINS, false)) return null
            val raw = prefs.getString(KEY_PINNED_TILES, "").orEmpty()
            if (raw.isBlank()) return emptyList()
            return raw.split('|').mapNotNull { entry ->
                val parts = entry.split('~')
                val pkg = parts.getOrNull(0)?.trim().orEmpty()
                if (pkg.isEmpty()) return@mapNotNull null
                val sizeId = parts.getOrNull(1)?.toIntOrNull() ?: TileSize.MEDIUM.id
                val grp = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: PinnedTile.DEFAULT_GROUP
                val customCol = parts.getOrNull(3)?.toIntOrNull()
                val rawLabel = parts.getOrNull(4)
                val customLbl = when {
                    rawLabel == null || rawLabel == "__NONE__" -> null
                    rawLabel == "__HIDE__" -> ""
                    else -> rawLabel
                }
                val forceOp = parts.getOrNull(5) == "1"
                PinnedTile(pkg, TileSize.fromId(sizeId), grp, customCol, customLbl, forceOp)
            }
        }

        fun savePinnedTiles(context: Context, tiles: List<PinnedTile>) {
            val serialized = tiles.joinToString("|") { t ->
                val safeGroup = t.group.replace("|", "").replace("~", "")
                val colStr = t.customColor?.toString() ?: ""
                val lblStr = when (t.customLabel) {
                    null -> "__NONE__"
                    "" -> "__HIDE__"
                    else -> t.customLabel.replace("|", "").replace("~", "")
                }
                val opStr = if (t.forceOpaque) "1" else "0"
                "${t.packageName}~${t.size.id}~$safeGroup~$colStr~$lblStr~$opStr"
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_HAS_CUSTOM_PINS, true)
                .putString(KEY_PINNED_TILES, serialized)
                .apply()
        }

        fun clearPinnedTiles(context: Context) {
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_HAS_CUSTOM_PINS)
                .remove(KEY_PINNED_TILES)
                .apply()
        }

        fun loadGroupTitle(context: Context, key: String, defaultTitle: String): String {
            val prefs = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
            return prefs.getString("grp_title_$key", null)?.takeIf { it.isNotBlank() } ?: defaultTitle
        }

        fun saveGroupTitle(context: Context, key: String, newTitle: String) {
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString("grp_title_$key", newTitle.trim())
                .apply()
        }

        fun broadcastReload(context: Context, config: MetroConfig) {
            val intent = Intent(ACTION_RELOAD_CONFIG).apply {
                setPackage(TARGET_LAUNCHER)
                putExtras(config.toBundle())
            }
            context.sendBroadcast(intent)
        }

        fun broadcastResetCircuitBreaker(context: Context) {
            context.sendBroadcast(Intent(ACTION_RESET_CB).setPackage(TARGET_LAUNCHER))
        }

        fun broadcastRestartLauncher(context: Context) {
            context.sendBroadcast(Intent(ACTION_RESTART_LAUNCHER).setPackage(TARGET_LAUNCHER))
        }

        fun broadcastResetPins(context: Context) {
            context.sendBroadcast(Intent(ACTION_RESET_PINS).setPackage(TARGET_LAUNCHER))
        }

        fun sendMediaControl(context: Context, cmd: String) {
            val intent = Intent(ACTION_MEDIA_CONTROL).apply {
                setPackage(MODULE_PACKAGE)
                putExtra(EXTRA_MEDIA_CMD, cmd)
            }
            context.sendBroadcast(intent)
        }

        fun requestLiveSync(context: Context) {
            context.sendBroadcast(Intent(ACTION_REQUEST_LIVE_SYNC).setPackage(MODULE_PACKAGE))
        }

        fun broadcastWeather(context: Context, weather: WeatherData) {
            val bundle = weather.toBundle()
            context.sendBroadcast(Intent(ACTION_WEATHER_UPDATE).setPackage(TARGET_LAUNCHER).putExtras(bundle))
            context.sendBroadcast(Intent(ACTION_WEATHER_UPDATE).setPackage(MODULE_PACKAGE).putExtras(bundle))
        }

        fun broadcastPeople(context: Context, items: List<PeopleAvatarItem>) {
            val list = ArrayList<Bundle>(items.size)
            items.forEach { list.add(it.toBundle()) }
            context.sendBroadcast(
                Intent(ACTION_PEOPLE_UPDATE)
                    .setPackage(TARGET_LAUNCHER)
                    .putParcelableArrayListExtra(EXTRA_PEOPLE_LIST, list)
            )
            context.sendBroadcast(
                Intent(ACTION_PEOPLE_UPDATE)
                    .setPackage(MODULE_PACKAGE)
                    .putParcelableArrayListExtra(EXTRA_PEOPLE_LIST, list)
            )
        }

        fun broadcastPhotos(context: Context, photos: List<ByteArray>) {
            val list = ArrayList<Bundle>(photos.size)
            photos.forEach { bytes ->
                list.add(Bundle().apply { putByteArray("img", bytes) })
            }
            context.sendBroadcast(
                Intent(ACTION_PHOTOS_UPDATE)
                    .setPackage(TARGET_LAUNCHER)
                    .putParcelableArrayListExtra(EXTRA_PHOTOS_LIST, list)
            )
            context.sendBroadcast(
                Intent(ACTION_PHOTOS_UPDATE)
                    .setPackage(MODULE_PACKAGE)
                    .putParcelableArrayListExtra(EXTRA_PHOTOS_LIST, list)
            )
        }

        fun saveLocalWallpaper(context: Context, bytes: ByteArray?) {
            runCatching {
                val f = File(context.filesDir, WALLPAPER_FILE_NAME)
                if (bytes == null || bytes.isEmpty()) {
                    f.delete()
                } else {
                    f.writeBytes(bytes)
                }
            }
        }

        fun loadLocalWallpaper(context: Context): ByteArray? = runCatching {
            val f = File(context.filesDir, WALLPAPER_FILE_NAME)
            if (f.exists() && f.length() > 0L) f.readBytes() else null
        }.getOrNull()

        fun broadcastWallpaper(context: Context, bytes: ByteArray?) {
            saveLocalWallpaper(context, bytes)
            val intentLauncher = Intent(ACTION_WALLPAPER_UPDATE).setPackage(TARGET_LAUNCHER).apply {
                if (bytes != null) putExtra(EXTRA_WALLPAPER_BYTES, bytes)
            }
            val intentModule = Intent(ACTION_WALLPAPER_UPDATE).setPackage(MODULE_PACKAGE).apply {
                if (bytes != null) putExtra(EXTRA_WALLPAPER_BYTES, bytes)
            }
            context.sendBroadcast(intentLauncher)
            context.sendBroadcast(intentModule)
        }

        fun saveLocalUserAvatar(context: Context, bytes: ByteArray?) {
            runCatching {
                val f = File(context.filesDir, USER_AVATAR_FILE_NAME)
                if (bytes == null || bytes.isEmpty()) f.delete() else f.writeBytes(bytes)
            }
        }

        fun loadLocalUserAvatar(context: Context): ByteArray? = runCatching {
            val f = File(context.filesDir, USER_AVATAR_FILE_NAME)
            if (f.exists() && f.length() > 0L) f.readBytes() else null
        }.getOrNull()

        fun broadcastUserAvatar(context: Context, bytes: ByteArray?) {
            saveLocalUserAvatar(context, bytes)
            val intentLauncher = Intent(ACTION_USER_AVATAR_UPDATE).setPackage(TARGET_LAUNCHER).apply {
                if (bytes != null) putExtra(EXTRA_USER_AVATAR_BYTES, bytes)
            }
            val intentModule = Intent(ACTION_USER_AVATAR_UPDATE).setPackage(MODULE_PACKAGE).apply {
                if (bytes != null) putExtra(EXTRA_USER_AVATAR_BYTES, bytes)
            }
            context.sendBroadcast(intentLauncher)
            context.sendBroadcast(intentModule)
        }

        fun broadcastNews(context: Context, items: List<NewsItem>, feedId: String? = null) {
            val list = ArrayList<Bundle>(items.size)
            items.forEach { list.add(it.toBundle()) }
            val buildIntent: (String) -> Intent = { targetPkg ->
                Intent(ACTION_NEWS_UPDATE)
                    .setPackage(targetPkg)
                    .putParcelableArrayListExtra(EXTRA_NEWS_LIST, list)
                    .apply { if (!feedId.isNullOrBlank()) putExtra(EXTRA_NEWS_FEED_ID, feedId) }
            }
            context.sendBroadcast(buildIntent(TARGET_LAUNCHER))
            context.sendBroadcast(buildIntent(MODULE_PACKAGE))
        }

        fun requestCustomNewsSync(context: Context, feed: CustomNewsFeedData, force: Boolean = false) {
            runCatching {
                context.sendBroadcast(
                    Intent(ACTION_REQUEST_CUSTOM_NEWS)
                        .setPackage(MODULE_PACKAGE)
                        .putExtra(EXTRA_NEWS_FEED_ID, feed.id)
                        .putExtra(EXTRA_NEWS_FEED_NAME, feed.name)
                        .putExtra(EXTRA_NEWS_FEED_URL, feed.url)
                        .putExtra(EXTRA_NEWS_FEED_COLOR, feed.color)
                        .putExtra(EXTRA_NEWS_FORCE, force)
                )
            }
        }

        private const val KEY_FOLDERS = "metro_folders_v1"
        private const val KEY_CONTACTS = "metro_contacts_v1"
        private const val KEY_CUSTOM_NEWS_FEEDS = "metro_custom_news_v1"
        private const val KEY_WIDGET_LABELS = "metro_widget_labels_v1"

        fun loadFolders(context: Context): MutableMap<String, FolderData> {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_FOLDERS, "").orEmpty()
            val map = linkedMapOf<String, FolderData>()
            if (raw.isBlank()) return map
            raw.split('\n').forEach { line ->
                val parts = line.split('\t')
                val id = parts.getOrNull(0)?.trim().orEmpty()
                if (id.isBlank()) return@forEach
                val title = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "文件夹"
                val pkgs = parts.getOrNull(2).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                map[id] = FolderData(id, title, pkgs)
            }
            return map
        }

        fun saveFolders(context: Context, folders: Map<String, FolderData>) {
            val raw = folders.values.joinToString("\n") { f ->
                val safeTitle = f.title.replace("\n", "").replace("\t", " ")
                val pkgStr = f.packages.joinToString(",")
                "${f.id}\t$safeTitle\t$pkgStr"
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_FOLDERS, raw)
                .apply()
        }

        fun loadContactTiles(context: Context): MutableMap<String, ContactTileData> {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CONTACTS, "").orEmpty()
            val map = linkedMapOf<String, ContactTileData>()
            if (raw.isBlank()) return map
            raw.split('\n').forEach { line ->
                val parts = line.split('\t')
                val id = parts.getOrNull(0)?.trim().orEmpty()
                if (id.isBlank()) return@forEach
                val name = parts.getOrNull(1).orEmpty()
                val phone = parts.getOrNull(2).orEmpty()
                val color = parts.getOrNull(3)?.toIntOrNull() ?: Color.parseColor("#0072C6")
                val avatar = parts.getOrNull(4)?.takeIf { it.isNotBlank() }
                map[id] = ContactTileData(id, name, phone, color, avatar)
            }
            return map
        }

        fun saveContactTiles(context: Context, contacts: Map<String, ContactTileData>) {
            val raw = contacts.values.joinToString("\n") { c ->
                val safeName = c.name.replace("\n", "").replace("\t", " ")
                val safePhone = c.phone.replace("\n", "").replace("\t", "")
                val av = c.avatarBase64?.replace("\n", "")?.replace("\t", "") ?: ""
                "${c.id}\t$safeName\t$safePhone\t${c.color}\t$av"
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CONTACTS, raw)
                .apply()
        }

        fun loadCustomNewsFeeds(context: Context): MutableMap<String, CustomNewsFeedData> {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CUSTOM_NEWS_FEEDS, "").orEmpty()
            val map = linkedMapOf<String, CustomNewsFeedData>()
            if (raw.isBlank()) return map
            raw.split('\n').forEach { line ->
                val parts = line.split('\t')
                val id = parts.getOrNull(0)?.trim().orEmpty()
                if (id.isBlank()) return@forEach
                val name = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "资讯"
                val url = parts.getOrNull(2)?.trim().orEmpty()
                if (url.isBlank()) return@forEach
                val color = parts.getOrNull(3)?.toIntOrNull() ?: Color.parseColor("#A4262C")
                map[id] = CustomNewsFeedData(id, name, url, color)
            }
            return map
        }

        fun saveCustomNewsFeeds(context: Context, feeds: Map<String, CustomNewsFeedData>) {
            val raw = feeds.values.joinToString("\n") { f ->
                val safeName = f.name.replace("\n", "").replace("\t", " ")
                val safeUrl = f.url.replace("\n", "").replace("\t", "")
                "${f.id}\t$safeName\t$safeUrl\t${f.color}"
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CUSTOM_NEWS_FEEDS, raw)
                .apply()
        }

        fun loadWidgetLabels(context: Context): MutableMap<Int, String> {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_WIDGET_LABELS, "").orEmpty()
            val map = linkedMapOf<Int, String>()
            if (raw.isBlank()) return map
            raw.split('\n').forEach { line ->
                val idx = line.indexOf('\t')
                if (idx <= 0) return@forEach
                val id = line.substring(0, idx).toIntOrNull() ?: return@forEach
                val label = line.substring(idx + 1).trim()
                if (label.isNotEmpty()) map[id] = label
            }
            return map
        }

        fun saveWidgetLabels(context: Context, labels: Map<Int, String>) {
            val raw = labels.entries.joinToString("\n") { (id, label) ->
                "$id\t${label.replace("\n", "").replace("\t", " ")}"
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_WIDGET_LABELS, raw)
                .apply()
        }

        fun broadcastCalendar(context: Context, events: List<CalendarEventItem>) {
            val list = ArrayList<Bundle>(events.size)
            events.forEach { list.add(it.toBundle()) }
            context.sendBroadcast(
                Intent(ACTION_CALENDAR_UPDATE)
                    .setPackage(TARGET_LAUNCHER)
                    .putParcelableArrayListExtra(EXTRA_CALENDAR_LIST, list)
            )
            context.sendBroadcast(
                Intent(ACTION_CALENDAR_UPDATE)
                    .setPackage(MODULE_PACKAGE)
                    .putParcelableArrayListExtra(EXTRA_CALENDAR_LIST, list)
            )
        }

        private const val KEY_GROUP_ORDER = "metro_group_order_v1"
        private const val KEY_LAST_MUSIC_PKG = "metro_last_music_pkg"

        fun loadGroupOrder(context: Context): MutableList<String> {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_GROUP_ORDER, "").orEmpty()
            if (raw.isBlank()) return mutableListOf()
            return raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        }

        fun saveGroupOrder(context: Context, order: List<String>) {
            val raw = order.distinct().joinToString("|") { it.replace("|", "") }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_GROUP_ORDER, raw)
                .apply()
        }

        fun loadLastMusicPackage(context: Context): String {
            return context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_MUSIC_PKG, "").orEmpty()
        }

        fun loadKnownShortcutKeys(context: Context): MutableSet<String> {
            val prefs = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
            return prefs.getStringSet(KEY_KNOWN_SHORTCUTS, emptySet()).orEmpty().toMutableSet()
        }

        fun saveKnownShortcutKeys(context: Context, keys: Set<String>) {
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_KNOWN_SHORTCUTS, keys.toSet())
                .apply()
        }

        fun saveHostConfigMirror(context: Context, cfg: MetroConfig) {
            runCatching {
                val prefs = context.getSharedPreferences(HOST_CONFIG_MIRROR_PREFS, Context.MODE_PRIVATE)
                cfg.saveTo(prefs)
            }
        }

        fun loadHostConfigMirror(context: Context): MetroConfig? = runCatching {
            val prefs = context.getSharedPreferences(HOST_CONFIG_MIRROR_PREFS, Context.MODE_PRIVATE)
            if (prefs.all.isEmpty()) null else loadFrom(prefs)
        }.getOrNull()

        fun saveCachedWeather(context: Context, data: WeatherData) {
            runCatching {
                val obj = JSONObject().apply {
                    put("city", data.city)
                    put("tempC", data.tempC)
                    put("wmoCode", data.wmoCode)
                    put("isDay", data.isDay)
                    put("todayHigh", data.todayHigh)
                    put("todayLow", data.todayLow)
                    put("updatedAt", data.updatedAt)
                    val arr = JSONArray()
                    data.forecasts.forEach { f ->
                        arr.put(
                            JSONObject().apply {
                                put("dayLabel", f.dayLabel)
                                put("wmoCode", f.wmoCode)
                                put("maxTemp", f.maxTemp)
                                put("minTemp", f.minTemp)
                            }
                        )
                    }
                    put("forecasts", arr)
                }
                context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_CACHED_WEATHER_JSON, obj.toString())
                    .apply()
            }
        }

        fun loadCachedWeather(context: Context): WeatherData? = runCatching {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CACHED_WEATHER_JSON, null) ?: return null
            val o = JSONObject(raw)
            val city = o.optString("city").trim()
            if (city.isEmpty()) return null
            val forecasts = mutableListOf<ForecastDay>()
            val arr = o.optJSONArray("forecasts")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    forecasts.add(
                        ForecastDay(
                            dayLabel = f.optString("dayLabel", ""),
                            wmoCode = f.optInt("wmoCode", 0),
                            maxTemp = f.optInt("maxTemp", 0),
                            minTemp = f.optInt("minTemp", 0)
                        )
                    )
                }
            }
            WeatherData(
                city = city,
                tempC = o.optInt("tempC", 0),
                wmoCode = o.optInt("wmoCode", 0),
                isDay = o.optBoolean("isDay", true),
                todayHigh = o.optInt("todayHigh", 0),
                todayLow = o.optInt("todayLow", 0),
                forecasts = forecasts,
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
            )
        }.getOrNull()

        fun saveCachedNews(context: Context, items: List<NewsItem>, feedId: String? = null) {
            if (items.isEmpty()) return
            runCatching {
                val safeId = (feedId ?: "default").replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val arr = JSONArray()
                items.take(6).forEachIndexed { idx, item ->
                    var thumbName = ""
                    val bytes = item.imageBytes
                    if (bytes != null && bytes.isNotEmpty() && idx < 3) {
                        val file = File(context.cacheDir, "metro_news_${safeId}_$idx.jpg")
                        runCatching {
                            file.writeBytes(bytes)
                            thumbName = file.name
                        }
                    }
                    arr.put(
                        JSONObject().apply {
                            put("title", item.title)
                            put("source", item.source)
                            put("summary", item.summary)
                            put("link", item.link)
                            put("color", item.accentColor)
                            if (thumbName.isNotEmpty()) put("thumb", thumbName)
                        }
                    )
                }
                context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString("$KEY_CACHED_NEWS_PREFIX$safeId", arr.toString())
                    .apply()
            }
        }

        fun loadCachedNews(context: Context, feedId: String? = null): List<NewsItem> = runCatching {
            val safeId = (feedId ?: "default").replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString("$KEY_CACHED_NEWS_PREFIX$safeId", null) ?: return emptyList()
            val arr = JSONArray(raw)
            val list = mutableListOf<NewsItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                if (title.isEmpty()) continue
                val thumbName = o.optString("thumb", "")
                val imgBytes = if (thumbName.isNotEmpty()) {
                    val f = File(context.cacheDir, thumbName)
                    if (f.exists() && f.length() in 1..400_000L) runCatching { f.readBytes() }.getOrNull() else null
                } else null
                list.add(
                    NewsItem(
                        title = title,
                        source = o.optString("source", "资讯"),
                        summary = o.optString("summary", ""),
                        link = o.optString("link", ""),
                        imageBytes = imgBytes,
                        accentColor = o.optInt("color", Color.parseColor("#A4262C"))
                    )
                )
            }
            list
        }.getOrDefault(emptyList())

        fun saveCachedPeople(context: Context, items: List<PeopleAvatarItem>) {
            if (items.isEmpty()) return
            runCatching {
                val dir = File(context.cacheDir, "metro_people_cache")
                if (!dir.exists()) dir.mkdirs()
                val arr = JSONArray()
                val keep = mutableSetOf<String>()
                items.take(16).forEachIndexed { idx, item ->
                    var fileName = ""
                    val bytes = item.avatarBytes
                    if (bytes != null && bytes.isNotEmpty()) {
                        fileName = "p_$idx.jpg"
                        keep.add(fileName)
                        runCatching { File(dir, fileName).writeBytes(bytes) }
                    }
                    arr.put(
                        JSONObject().apply {
                            put("name", item.name)
                            put("phone", item.phone)
                            put("color", item.color)
                            if (fileName.isNotEmpty()) put("file", fileName)
                        }
                    )
                }
                context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_CACHED_PEOPLE_JSON, arr.toString())
                    .apply()
                dir.listFiles()?.forEach { f ->
                    if (!keep.contains(f.name)) runCatching { f.delete() }
                }
            }
        }

        fun loadCachedPeople(context: Context): List<PeopleAvatarItem> = runCatching {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CACHED_PEOPLE_JSON, null) ?: return emptyList()
            val dir = File(context.cacheDir, "metro_people_cache")
            val arr = JSONArray(raw)
            val list = mutableListOf<PeopleAvatarItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isEmpty()) continue
                val fileName = o.optString("file", "")
                val bytes = if (fileName.isNotEmpty()) {
                    val f = File(dir, fileName)
                    if (f.exists() && f.length() in 1..65_536L) runCatching { f.readBytes() }.getOrNull() else null
                } else null
                list.add(
                    PeopleAvatarItem(
                        name = name,
                        avatarBytes = bytes,
                        color = o.optInt("color", Color.parseColor("#1BA1E2")),
                        phone = o.optString("phone", "")
                    )
                )
            }
            list
        }.getOrDefault(emptyList())

        fun saveLastMusicPackage(context: Context, pkg: String) {
            if (pkg.isBlank()) return
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_MUSIC_PKG, pkg)
                .apply()
        }

        fun getCustomAlbumDir(context: Context, albumId: String): File {
            val safe = albumId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val dir = File(File(context.filesDir, "metro_custom_albums"), safe)
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

        fun saveCustomAlbumPhoto(context: Context, albumId: String, index: Int, bytes: ByteArray): String? = runCatching {
            val dir = getCustomAlbumDir(context, albumId)
            val fileName = "img_$index.jpg"
            File(dir, fileName).writeBytes(bytes)
            fileName
        }.getOrNull()

        fun clearCustomAlbumPhotos(context: Context, albumId: String) {
            runCatching {
                val safe = albumId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val dir = File(File(context.filesDir, "metro_custom_albums"), safe)
                if (dir.exists()) {
                    dir.listFiles()?.forEach { runCatching { it.delete() } }
                }
            }
        }

        fun deleteCustomAlbumFiles(context: Context, albumId: String) {
            runCatching {
                val safe = albumId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val dir = File(File(context.filesDir, "metro_custom_albums"), safe)
                if (dir.exists()) {
                    dir.listFiles()?.forEach { runCatching { it.delete() } }
                    dir.delete()
                }
            }
        }

        fun saveCustomAlbums(context: Context, albums: Map<String, CustomAlbumData>) {
            val arr = JSONArray()
            albums.values.forEach { a ->
                val imgs = JSONArray()
                a.imageFiles.forEach { imgs.put(it) }
                arr.put(
                    JSONObject().apply {
                        put("id", a.id)
                        put("title", a.title)
                        put("effectId", a.effectId)
                        put("files", imgs)
                    }
                )
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CUSTOM_ALBUMS_JSON, arr.toString())
                .apply()
        }

        fun loadCustomAlbums(context: Context): MutableMap<String, CustomAlbumData> = runCatching {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CUSTOM_ALBUMS_JSON, null) ?: return linkedMapOf()
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, CustomAlbumData>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                val filesArr = o.optJSONArray("files")
                val files = mutableListOf<String>()
                if (filesArr != null) {
                    for (j in 0 until filesArr.length()) {
                        val fn = filesArr.optString(j).trim()
                        if (fn.isNotEmpty()) files.add(fn)
                    }
                }
                map[id] = CustomAlbumData(
                    id = id,
                    title = o.optString("title", "精选相册").ifBlank { "精选相册" },
                    effectId = o.optInt("effectId", AlbumEffect.RANDOM.id),
                    imageFiles = files
                )
            }
            map
        }.getOrDefault(linkedMapOf())

        fun saveCountdowns(context: Context, items: Map<String, CountdownTileData>) {
            val arr = JSONArray()
            items.values.forEach { c ->
                arr.put(JSONObject().apply {
                    put("id", c.id)
                    put("title", c.title)
                    put("date", c.targetDateYmd)
                    put("color", c.color)
                })
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_COUNTDOWNS_JSON, arr.toString()).apply()
        }

        fun loadCountdowns(context: Context): MutableMap<String, CountdownTileData> = runCatching {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_COUNTDOWNS_JSON, null) ?: return linkedMapOf()
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, CountdownTileData>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val date = o.optString("date").trim()
                if (id.isEmpty() || date.isEmpty()) continue
                map[id] = CountdownTileData(
                    id = id,
                    title = o.optString("title", "纪念日").ifBlank { "纪念日" },
                    targetDateYmd = date,
                    color = o.optInt("color", Color.parseColor("#D80073"))
                )
            }
            map
        }.getOrDefault(linkedMapOf())

        fun saveNoteTiles(context: Context, items: Map<String, NoteTileData>) {
            val arr = JSONArray()
            items.values.forEach { n ->
                val listArr = JSONArray()
                n.items.forEach { it ->
                    listArr.put(JSONObject().apply {
                        put("text", it.text)
                        put("done", it.done)
                    })
                }
                arr.put(JSONObject().apply {
                    put("id", n.id)
                    put("title", n.title)
                    put("color", n.color)
                    put("items", listArr)
                })
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_NOTES_JSON, arr.toString()).apply()
        }

        fun loadNoteTiles(context: Context): MutableMap<String, NoteTileData> = runCatching {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_NOTES_JSON, null) ?: return linkedMapOf()
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, NoteTileData>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                val list = mutableListOf<NoteCheckItem>()
                val iArr = o.optJSONArray("items")
                if (iArr != null) {
                    for (j in 0 until iArr.length()) {
                        val io = iArr.optJSONObject(j) ?: continue
                        val t = io.optString("text").trim()
                        if (t.isNotEmpty()) list.add(NoteCheckItem(t, io.optBoolean("done", false)))
                    }
                }
                map[id] = NoteTileData(
                    id = id,
                    title = o.optString("title", "桌面便签").ifBlank { "桌面便签" },
                    items = list,
                    color = o.optInt("color", Color.parseColor("#D97706"))
                )
            }
            map
        }.getOrDefault(linkedMapOf())

        fun saveAppPairs(context: Context, items: Map<String, AppPairTileData>) {
            val arr = JSONArray()
            items.values.forEach { p ->
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("leftPkg", p.leftPkg)
                    put("rightPkg", p.rightPkg)
                    put("leftColor", p.leftColor)
                    put("rightColor", p.rightColor)
                })
            }
            context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_APP_PAIRS_JSON, arr.toString()).apply()
        }

        fun loadAppPairs(context: Context): MutableMap<String, AppPairTileData> = runCatching {
            val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_APP_PAIRS_JSON, null) ?: return linkedMapOf()
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, AppPairTileData>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val lp = o.optString("leftPkg").trim()
                val rp = o.optString("rightPkg").trim()
                if (id.isEmpty() || lp.isEmpty() || rp.isEmpty()) continue
                map[id] = AppPairTileData(
                    id = id,
                    title = o.optString("title", "分屏组合").ifBlank { "分屏组合" },
                    leftPkg = lp,
                    rightPkg = rp,
                    leftColor = o.optInt("leftColor", Color.parseColor("#0072C6")),
                    rightColor = o.optInt("rightColor", Color.parseColor("#008A17"))
                )
            }
            map
        }.getOrDefault(linkedMapOf())

        fun broadcastLiveActivity(context: Context, state: LiveActivityState?) {
            val intent = Intent(ACTION_LIVE_ACTIVITY_UPDATE).apply {
                setPackage(TARGET_LAUNCHER)
                putExtra(EXTRA_LA_ACTIVE, state != null)
                if (state != null) {
                    putExtra(EXTRA_LA_PKG, state.packageName)
                    putExtra(EXTRA_LA_CAT, state.category)
                    putExtra(EXTRA_LA_TITLE, state.title)
                    putExtra(EXTRA_LA_DETAIL, state.detail)
                }
            }
            context.sendBroadcast(intent)
        }

        fun exportLayoutJson(context: Context): String {
            val root = JSONObject()
            val pinsArr = JSONArray()
            loadPinnedTiles(context).orEmpty().forEach { p ->
                pinsArr.put(
                    JSONObject().apply {
                        put("pkg", p.packageName)
                        put("size", p.size.id)
                        put("group", p.group)
                        if (p.customColor != null) put("color", p.customColor)
                        if (p.customLabel != null) put("label", p.customLabel)
                        if (p.forceOpaque) put("opaque", true)
                    }
                )
            }
            root.put("pins", pinsArr)

            val foldersArr = JSONArray()
            loadFolders(context).values.forEach { f ->
                foldersArr.put(
                    JSONObject().apply {
                        put("id", f.id)
                        put("title", f.title)
                        put("pkgs", JSONArray(f.packages))
                    }
                )
            }
            root.put("folders", foldersArr)

            val contactsArr = JSONArray()
            loadContactTiles(context).values.forEach { c ->
                contactsArr.put(
                    JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("phone", c.phone)
                        put("color", c.color)
                        if (!c.avatarBase64.isNullOrBlank()) put("avatar", c.avatarBase64)
                    }
                )
            }
            root.put("contacts", contactsArr)

            val newsFeedsArr = JSONArray()
            loadCustomNewsFeeds(context).values.forEach { f ->
                newsFeedsArr.put(
                    JSONObject().apply {
                        put("id", f.id)
                        put("name", f.name)
                        put("url", f.url)
                        put("color", f.color)
                    }
                )
            }
            root.put("customNewsFeeds", newsFeedsArr)

            val albumsArr = JSONArray()
            loadCustomAlbums(context).values.forEach { a ->
                val filesArr = JSONArray()
                a.imageFiles.forEach { filesArr.put(it) }
                albumsArr.put(
                    JSONObject().apply {
                        put("id", a.id)
                        put("title", a.title)
                        put("effectId", a.effectId)
                        put("files", filesArr)
                    }
                )
            }
            root.put("customAlbums", albumsArr)
            root.put("groupOrder", JSONArray(loadGroupOrder(context)))

            val titlesObj = JSONObject()
            val prefs = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
            prefs.all.forEach { (k, v) ->
                if (k.startsWith("grp_title_") && v is String) {
                    titlesObj.put(k.removePrefix("grp_title_"), v)
                }
            }
            root.put("groupTitles", titlesObj)
            return root.toString(2)
        }

        fun importLayoutJson(context: Context, jsonStr: String): Boolean = runCatching {
            val root = JSONObject(jsonStr)
            val pinsArr = root.optJSONArray("pins") ?: return false
            val pins = mutableListOf<PinnedTile>()
            for (i in 0 until pinsArr.length()) {
                val o = pinsArr.optJSONObject(i) ?: continue
                val pkg = o.optString("pkg").trim()
                if (pkg.isEmpty()) continue
                val size = TileSize.fromId(o.optInt("size", TileSize.MEDIUM.id))
                val grp = o.optString("group", PinnedTile.DEFAULT_GROUP).ifBlank { PinnedTile.DEFAULT_GROUP }
                val col = if (o.has("color")) o.optInt("color") else null
                val lbl = if (o.has("label")) o.optString("label") else null
                val op = o.optBoolean("opaque", false)
                pins.add(PinnedTile(pkg, size, grp, col, lbl, op))
            }
            savePinnedTiles(context, pins)

            val foldersMap = linkedMapOf<String, FolderData>()
            val foldersArr = root.optJSONArray("folders")
            if (foldersArr != null) {
                for (i in 0 until foldersArr.length()) {
                    val o = foldersArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    val title = o.optString("title", "文件夹")
                    val pkgsArr = o.optJSONArray("pkgs")
                    val pkgs = mutableListOf<String>()
                    if (pkgsArr != null) {
                        for (j in 0 until pkgsArr.length()) {
                            pkgsArr.optString(j).takeIf { it.isNotBlank() }?.let { pkgs.add(it) }
                        }
                    }
                    foldersMap[id] = FolderData(id, title, pkgs)
                }
            }
            saveFolders(context, foldersMap)

            val contactsMap = linkedMapOf<String, ContactTileData>()
            val contactsArr = root.optJSONArray("contacts")
            if (contactsArr != null) {
                for (i in 0 until contactsArr.length()) {
                    val o = contactsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    contactsMap[id] = ContactTileData(
                        id = id,
                        name = o.optString("name", "联系人"),
                        phone = o.optString("phone", ""),
                        color = o.optInt("color", Color.parseColor("#0072C6")),
                        avatarBase64 = o.optString("avatar", "").takeIf { it.isNotBlank() }
                    )
                }
            }
            saveContactTiles(context, contactsMap)

            val newsFeedsMap = linkedMapOf<String, CustomNewsFeedData>()
            val newsFeedsArr = root.optJSONArray("customNewsFeeds")
            if (newsFeedsArr != null) {
                for (i in 0 until newsFeedsArr.length()) {
                    val o = newsFeedsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val url = o.optString("url").trim()
                    if (id.isEmpty() || url.isEmpty()) continue
                    newsFeedsMap[id] = CustomNewsFeedData(
                        id = id,
                        name = o.optString("name", "资讯"),
                        url = url,
                        color = o.optInt("color", Color.parseColor("#A4262C"))
                    )
                }
            }
            saveCustomNewsFeeds(context, newsFeedsMap)

            val albumsMap = linkedMapOf<String, CustomAlbumData>()
            val albumsArr = root.optJSONArray("customAlbums")
            if (albumsArr != null) {
                for (i in 0 until albumsArr.length()) {
                    val o = albumsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    val fArr = o.optJSONArray("files")
                    val files = mutableListOf<String>()
                    if (fArr != null) {
                        for (j in 0 until fArr.length()) {
                            val fn = fArr.optString(j).trim()
                            if (fn.isNotEmpty()) files.add(fn)
                        }
                    }
                    albumsMap[id] = CustomAlbumData(
                        id = id,
                        title = o.optString("title", "精选相册"),
                        effectId = o.optInt("effectId", AlbumEffect.RANDOM.id),
                        imageFiles = files
                    )
                }
            }
            if (albumsMap.isNotEmpty()) saveCustomAlbums(context, albumsMap)

            val order = mutableListOf<String>()
            val orderArr = root.optJSONArray("groupOrder")
            if (orderArr != null) {
                for (i in 0 until orderArr.length()) {
                    orderArr.optString(i).takeIf { it.isNotBlank() }?.let { order.add(it) }
                }
            }
            saveGroupOrder(context, order)

            val titlesObj = root.optJSONObject("groupTitles")
            if (titlesObj != null) {
                val keys = titlesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = titlesObj.optString(k)
                    if (v.isNotBlank()) saveGroupTitle(context, k, v)
                }
            }
            true
        }.getOrDefault(false)

        fun loadPetTiles(context: Context): LinkedHashMap<String, PetTileData> {
            val out = linkedMapOf<String, PetTileData>()
            runCatching {
                val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_PET_TILES_JSON, null) ?: return@runCatching
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    out[id] = PetTileData(
                        id = id,
                        name = o.optString("name", "小宠").ifBlank { "小宠" },
                        kindId = o.optInt("kindId", PetKind.CAT.id),
                        color = o.optInt("color", Color.parseColor("#0072C6"))
                    )
                }
            }
            return out
        }

        fun savePetTiles(context: Context, map: Map<String, PetTileData>) {
            runCatching {
                val arr = org.json.JSONArray()
                map.values.forEach { p ->
                    arr.put(org.json.JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("kindId", p.kindId)
                        put("color", p.color)
                    })
                }
                context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_PET_TILES_JSON, arr.toString()).apply()
            }
        }

        fun loadHabitTiles(context: Context): LinkedHashMap<String, HabitTileData> {
            val out = linkedMapOf<String, HabitTileData>()
            runCatching {
                val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_HABIT_TILES_JSON, null) ?: return@runCatching
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    out[id] = HabitTileData(
                        id = id,
                        title = o.optString("title", "喝水").ifBlank { "喝水" },
                        unit = o.optString("unit", "次").ifBlank { "次" },
                        dailyTarget = o.optInt("dailyTarget", 1).coerceIn(1, 99),
                        todayCount = o.optInt("todayCount", 0).coerceAtLeast(0),
                        lastDate = o.optString("lastDate", ""),
                        streak = o.optInt("streak", 0).coerceAtLeast(0),
                        color = o.optInt("color", Color.parseColor("#008A17"))
                    )
                }
            }
            return out
        }

        fun saveHabitTiles(context: Context, map: Map<String, HabitTileData>) {
            runCatching {
                val arr = org.json.JSONArray()
                map.values.forEach { h ->
                    arr.put(org.json.JSONObject().apply {
                        put("id", h.id)
                        put("title", h.title)
                        put("unit", h.unit)
                        put("dailyTarget", h.dailyTarget)
                        put("todayCount", h.todayCount)
                        put("lastDate", h.lastDate)
                        put("streak", h.streak)
                        put("color", h.color)
                    })
                }
                context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_HABIT_TILES_JSON, arr.toString()).apply()
            }
        }

        fun loadHiddenPackages(context: Context): MutableSet<String> {
            val out = linkedSetOf<String>()
            runCatching {
                val raw = context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_HIDDEN_PACKAGES_JSON, null) ?: return@runCatching
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) out.add(pkg)
                }
            }
            return out
        }

        fun saveHiddenPackages(context: Context, pkgs: Set<String>) {
            runCatching {
                val arr = org.json.JSONArray()
                pkgs.forEach { arr.put(it) }
                    context.getSharedPreferences(HOST_PINS_PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_HIDDEN_PACKAGES_JSON, arr.toString()).apply()
            }
        }
    }
}
