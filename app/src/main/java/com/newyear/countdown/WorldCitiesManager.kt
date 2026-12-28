package com.newyear.countdown

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs

data class WorldCity(
    val id: String,
    val nameRu: String,
    val shortNameRu: String,
    val nameHe: String,
    val ianaTimeZone: String,
    val legacyTimeZone: String? = null
)

data class CityCountdownSnapshot(
    val city: WorldCity,
    val targetYear: Int,
    val remainingMillis: Long,
    val isNewYearDay: Boolean,
    val justCelebrated: Boolean, // True for first 3 minutes after this city's midnight!
    val formattedRemaining: String,
    val utcOffsetDisplay: String
)

/**
 * Manages selectable New Year cities and fetches authoritative UTC offsets from
 * online timezone APIs (timeapi.io with worldtimeapi.org fallback), caching them
 * locally and falling back to device tzdata when offline.
 */
object WorldCitiesManager {

    val allCities: List<WorldCity> = listOf(
        WorldCity("rostov", "Ростов-на-Дону", "Ростов", "רוסטוב", "Europe/Moscow"),
        WorldCity("kyiv", "Киев", "Киев", "קייב", "Europe/Kyiv", legacyTimeZone = "Europe/Kiev"),
        WorldCity("saratov", "Саратов", "Саратов", "סראטוב", "Europe/Saratov"),
        WorldCity("moscow", "Москва", "Москва", "מוסקבה", "Europe/Moscow"),
        WorldCity("jerusalem", "Иерусалим", "Иерусалим", "ירושלים", "Asia/Jerusalem"),
        WorldCity("dubai", "Дубай", "Дубай", "דובאי", "Asia/Dubai"),
        WorldCity("london", "Лондон", "Лондон", "לונדון", "Europe/London"),
        WorldCity("new_york", "Нью-Йорк", "Нью-Йорк", "ניו יורק", "America/New_York")
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    // Live online-fetched UTC offsets in milliseconds (keyed by city.id)
    private val onlineOffsetsMs = ConcurrentHashMap<String, Int>()

    @Volatile
    var onlineSyncCount: Int = 0
        private set

    fun loadCachedOffsets() {
        for (city in allCities) {
            AppSettings.getCachedTzOffsetMs(city.id)?.let { offsetMs ->
                onlineOffsetsMs[city.id] = offsetMs
            }
        }
    }

    /**
     * Fetches current UTC offsets for all cities from the internet in the background.
     * Uses timeapi.io with worldtimeapi.org fallback.
     */
    fun syncTimeZonesFromInternet(onComplete: ((syncedCount: Int) -> Unit)? = null) {
        executor.execute {
            val fetchedZones = HashMap<String, Int>()
            var count = 0

            for (city in allCities) {
                val tzKey = city.ianaTimeZone
                val offsetMs = fetchedZones[tzKey] ?: fetchZoneOffsetMs(tzKey)?.also {
                    fetchedZones[tzKey] = it
                }
                if (offsetMs != null) {
                    onlineOffsetsMs[city.id] = offsetMs
                    AppSettings.saveCachedTzOffsetMs(city.id, offsetMs)
                    count++
                }
            }

            if (count > 0) {
                onlineSyncCount = count
            }
            if (onComplete != null) {
                mainHandler.post { onComplete(count) }
            }
        }
    }

    fun getEnabledCitySnapshots(nowUtcMillis: Long): List<CityCountdownSnapshot> {
        val enabledIds = AppSettings.getEnabledCityIds()
        if (enabledIds.isEmpty()) return emptyList()

        val result = ArrayList<CityCountdownSnapshot>(enabledIds.size)
        for (city in allCities) {
            if (!enabledIds.contains(city.id)) continue
            result.add(calculateCitySnapshot(city, nowUtcMillis))
        }
        return result
    }

    fun getOffsetDisplayForCity(city: WorldCity, nowUtcMillis: Long = NtpTimeSync.currentTimeMillis()): String {
        val offsetMs = resolveOffsetMs(city, nowUtcMillis)
        return formatOffset(offsetMs)
    }

    fun calculateCitySnapshot(city: WorldCity, nowUtcMillis: Long): CityCountdownSnapshot {
        val offsetMs = resolveOffsetMs(city, nowUtcMillis)
        val tz = SimpleTimeZone(offsetMs, city.ianaTimeZone)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowUtcMillis }

        val year = cal.get(Calendar.YEAR)
        val isJan1 = cal.get(Calendar.MONTH) == Calendar.JANUARY && cal.get(Calendar.DAY_OF_MONTH) == 1

        if (isJan1) {
            val midnightToday = Calendar.getInstance(tz).apply {
                clear()
                set(year, Calendar.JANUARY, 1, 0, 0, 0)
            }.timeInMillis
            val sinceMidnight = (nowUtcMillis - midnightToday).coerceAtLeast(0L)
            val justCelebrated = sinceMidnight <= 180_000L // First 3 minutes after midnight!
            return CityCountdownSnapshot(
                city = city,
                targetYear = year,
                remainingMillis = 0L,
                isNewYearDay = true,
                justCelebrated = justCelebrated,
                formattedRemaining = "★ $year!",
                utcOffsetDisplay = formatOffset(offsetMs)
            )
        }

        val targetYear = year + 1
        val targetMidnight = Calendar.getInstance(tz).apply {
            clear()
            set(targetYear, Calendar.JANUARY, 1, 0, 0, 0)
        }.timeInMillis

        val diffMs = (targetMidnight - nowUtcMillis).coerceAtLeast(0L)
        val totalSec = diffMs / 1000L
        val days = totalSec / 86400L
        val hours = (totalSec % 86400L) / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L

        val formatted = if (days > 0) {
            String.format(Locale.US, "%dд %02d:%02d:%02d", days, hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        }

        return CityCountdownSnapshot(
            city = city,
            targetYear = targetYear,
            remainingMillis = diffMs,
            isNewYearDay = false,
            justCelebrated = false,
            formattedRemaining = formatted,
            utcOffsetDisplay = formatOffset(offsetMs)
        )
    }

    private fun resolveOffsetMs(city: WorldCity, nowUtcMillis: Long): Int {
        onlineOffsetsMs[city.id]?.let { return it }
        // Fallback to Android system tzdata (handling Europe/Kyiv vs legacy Europe/Kiev on older Android TVs!)
        val tzPrimary = TimeZone.getTimeZone(city.ianaTimeZone)
        if (tzPrimary.id != "GMT" || city.ianaTimeZone == "Europe/London") {
            return tzPrimary.getOffset(nowUtcMillis)
        }
        if (city.legacyTimeZone != null) {
            val tzLegacy = TimeZone.getTimeZone(city.legacyTimeZone)
            if (tzLegacy.id != "GMT") {
                return tzLegacy.getOffset(nowUtcMillis)
            }
        }
        return tzPrimary.getOffset(nowUtcMillis)
    }

    private fun fetchZoneOffsetMs(ianaZone: String): Int? {
        // Primary: timeapi.io (fast, clean JSON, supports Europe/Kyiv, Europe/Saratov, Asia/Jerusalem, etc.)
        fetchFromTimeApiIo(ianaZone)?.let { return it }
        // Fallback: worldtimeapi.org
        return fetchFromWorldTimeApi(ianaZone)
    }

    private fun fetchFromTimeApiIo(ianaZone: String): Int? {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(ianaZone, "UTF-8")
            val url = URL("https://timeapi.io/api/timezone/zone?timeZone=$encoded")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "NewYearCountdown/1.7")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val offsetObj = json.optJSONObject("currentUtcOffset") ?: return null
            val seconds = offsetObj.optInt("seconds", Int.MIN_VALUE)
            if (seconds == Int.MIN_VALUE) null else seconds * 1000
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFromWorldTimeApi(ianaZone: String): Int? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://worldtimeapi.org/api/timezone/$ianaZone")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "NewYearCountdown/1.7")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val rawOffset = json.optInt("raw_offset", Int.MIN_VALUE)
            val dstOffset = json.optInt("dst_offset", 0)
            if (rawOffset == Int.MIN_VALUE) null else (rawOffset + dstOffset) * 1000
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun formatOffset(offsetMs: Int): String {
        val totalMinutes = offsetMs / 60_000
        val sign = if (totalMinutes >= 0) "+" else "-"
        val absMin = abs(totalMinutes)
        val hrs = absMin / 60
        val mins = absMin % 60
        return if (mins == 0) "UTC$sign$hrs" else String.format(Locale.US, "UTC%s%d:%02d", sign, hrs, mins)
    }
}
