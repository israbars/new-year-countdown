package com.newyear.countdown

import android.content.Context
import android.content.SharedPreferences

enum class MainSceneTheme(val labelRu: String) {
    TREE("🎄 Зимняя ёлка"),
    FIREPLACE("🔥 Новогодний камин");

    fun next(): MainSceneTheme = values()[(ordinal + 1) % values().size]
}

enum class SnowLevel(val labelRu: String, val countFactor: Float) {
    OFF("Выкл", 0f),
    LIGHT("Лёгкий", 0.45f),
    MEDIUM("Средний", 1.0f),
    BLIZZARD("Метель", 1.85f);

    fun next(): SnowLevel = values()[(ordinal + 1) % values().size]
}

enum class StarsLevel(val labelRu: String, val minDelaySec: Float, val maxDelaySec: Float) {
    OFF("Выкл", 9999f, 9999f),
    RARE("Редко", 14f, 24f),
    MEDIUM("Средне", 5f, 11f),
    SHOWER("Звездопад", 1.6f, 4.2f);

    fun next(): StarsLevel = values()[(ordinal + 1) % values().size]
}

enum class FireworksLevel(val labelRu: String, val sparkMultiplier: Float, val speedFactor: Float) {
    CALM("Спокойный", 0.65f, 1.45f),
    FESTIVE("Праздничный", 1.0f, 1.0f),
    GRAND("Грандиозный", 1.40f, 0.72f);

    fun next(): FireworksLevel = values()[(ordinal + 1) % values().size]
}

object AppSettings {

    private const val PREFS_NAME = "new_year_settings"

    private const val KEY_MAIN_THEME = "main_scene_theme"
    private const val KEY_SNOW = "snow_level"
    private const val KEY_STARS = "stars_level"
    private const val KEY_FIREWORKS_LEVEL = "fireworks_level"
    private const val KEY_FIREWORKS_BG = "fireworks_bg_enabled"
    private const val KEY_MUSIC_VOL = "music_volume_pct"
    private const val KEY_SFX_VOL = "sfx_volume_pct"
    private const val KEY_ENABLED_CITIES = "enabled_cities"
    private const val KEY_TZ_OFFSETS_PREFIX = "tz_offset_ms_"

    private val musicVolumeSteps = intArrayOf(0, 20, 40, 60, 80, 100)
    private val sfxVolumeSteps = intArrayOf(0, 15, 25, 40, 60)

    private var prefs: SharedPreferences? = null

    var mainSceneTheme: MainSceneTheme = MainSceneTheme.TREE
        private set
    var snowLevel: SnowLevel = SnowLevel.MEDIUM
        private set
    var starsLevel: StarsLevel = StarsLevel.MEDIUM
        private set
    var fireworksLevel: FireworksLevel = FireworksLevel.FESTIVE
        private set
    var backgroundFireworksEnabled: Boolean = false
        private set
    var musicVolumePercent: Int = 80
        private set
    var fireworksVolumePercent: Int = 25
        private set

    private val enabledCityIds = LinkedHashSet<String>()

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p

        mainSceneTheme = MainSceneTheme.values().getOrElse(p.getInt(KEY_MAIN_THEME, MainSceneTheme.TREE.ordinal)) { MainSceneTheme.TREE }
        snowLevel = SnowLevel.values().getOrElse(p.getInt(KEY_SNOW, SnowLevel.MEDIUM.ordinal)) { SnowLevel.MEDIUM }
        starsLevel = StarsLevel.values().getOrElse(p.getInt(KEY_STARS, StarsLevel.MEDIUM.ordinal)) { StarsLevel.MEDIUM }
        fireworksLevel = FireworksLevel.values().getOrElse(p.getInt(KEY_FIREWORKS_LEVEL, FireworksLevel.FESTIVE.ordinal)) { FireworksLevel.FESTIVE }
        backgroundFireworksEnabled = p.getBoolean(KEY_FIREWORKS_BG, false)
        musicVolumePercent = p.getInt(KEY_MUSIC_VOL, 80).coerceIn(0, 100)
        fireworksVolumePercent = p.getInt(KEY_SFX_VOL, 25).coerceIn(0, 100)

        enabledCityIds.clear()
        val savedCities = p.getStringSet(KEY_ENABLED_CITIES, null)
        if (savedCities != null) {
            enabledCityIds.addAll(savedCities)
        } else {
            // Sensible default: Ростов-на-Дону, Киев, Саратов enabled out of the box!
            enabledCityIds.addAll(listOf("rostov", "kyiv", "saratov"))
        }
    }

    fun cycleMainSceneTheme(): MainSceneTheme {
        mainSceneTheme = mainSceneTheme.next()
        prefs?.edit()?.putInt(KEY_MAIN_THEME, mainSceneTheme.ordinal)?.apply()
        return mainSceneTheme
    }

    fun cycleSnowLevel(): SnowLevel {
        snowLevel = snowLevel.next()
        prefs?.edit()?.putInt(KEY_SNOW, snowLevel.ordinal)?.apply()
        return snowLevel
    }

    fun cycleStarsLevel(): StarsLevel {
        starsLevel = starsLevel.next()
        prefs?.edit()?.putInt(KEY_STARS, starsLevel.ordinal)?.apply()
        return starsLevel
    }

    fun cycleFireworksLevel(): FireworksLevel {
        fireworksLevel = fireworksLevel.next()
        prefs?.edit()?.putInt(KEY_FIREWORKS_LEVEL, fireworksLevel.ordinal)?.apply()
        return fireworksLevel
    }

    fun setBackgroundFireworks(enabled: Boolean) {
        backgroundFireworksEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_FIREWORKS_BG, enabled)?.apply()
    }

    fun cycleMusicVolume(): Int {
        val idx = musicVolumeSteps.indexOfFirst { it >= musicVolumePercent }
        val nextIdx = if (idx == -1) 0 else (idx + 1) % musicVolumeSteps.size
        musicVolumePercent = musicVolumeSteps[nextIdx]
        prefs?.edit()?.putInt(KEY_MUSIC_VOL, musicVolumePercent)?.apply()
        return musicVolumePercent
    }

    fun cycleFireworksVolume(): Int {
        val idx = sfxVolumeSteps.indexOfFirst { it >= fireworksVolumePercent }
        val nextIdx = if (idx == -1) 0 else (idx + 1) % sfxVolumeSteps.size
        fireworksVolumePercent = sfxVolumeSteps[nextIdx]
        prefs?.edit()?.putInt(KEY_SFX_VOL, fireworksVolumePercent)?.apply()
        return fireworksVolumePercent
    }

    fun isCityEnabled(cityId: String): Boolean = enabledCityIds.contains(cityId)

    fun toggleCity(cityId: String): Boolean {
        val nowEnabled = if (enabledCityIds.contains(cityId)) {
            enabledCityIds.remove(cityId)
            false
        } else {
            enabledCityIds.add(cityId)
            true
        }
        prefs?.edit()?.putStringSet(KEY_ENABLED_CITIES, HashSet(enabledCityIds))?.apply()
        return nowEnabled
    }

    fun getEnabledCityIds(): Set<String> = HashSet(enabledCityIds)

    fun saveCachedTzOffsetMs(cityId: String, offsetMs: Int) {
        prefs?.edit()?.putInt(KEY_TZ_OFFSETS_PREFIX + cityId, offsetMs)?.apply()
    }

    fun getCachedTzOffsetMs(cityId: String): Int? {
        val p = prefs ?: return null
        val key = KEY_TZ_OFFSETS_PREFIX + cityId
        return if (p.contains(key)) p.getInt(key, 0) else null
    }
}
