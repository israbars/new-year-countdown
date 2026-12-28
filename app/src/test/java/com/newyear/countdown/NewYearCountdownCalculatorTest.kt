package com.newyear.countdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class NewYearCountdownCalculatorTest {

    private fun jerusalemTime(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
        ms: Int = 0
    ): Long {
        val tz = TimeZone.getTimeZone("Asia/Jerusalem")
        TimeZone.setDefault(tz)
        return Calendar.getInstance(tz).apply {
            clear()
            set(year, month, day, hour, minute, second)
            set(Calendar.MILLISECOND, ms)
        }.timeInMillis
    }

    @Test
    fun exactTransitionAtDec31_235900_intoFinalMinute() {
        // 1ms before 23:59:00 -> still NORMAL
        val before = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 58, 59, 999)
        )
        assertEquals(CountdownPhase.NORMAL, before.phase)
        assertEquals(60_001L, before.remainingMillis)
        assertEquals(2027, before.targetYear)

        // Exactly 23:59:00.000 -> FINAL_MINUTE!
        val exactStart = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 59, 0, 0)
        )
        assertEquals(CountdownPhase.FINAL_MINUTE, exactStart.phase)
        assertEquals(60_000L, exactStart.remainingMillis)
        assertEquals(60L, ((exactStart.remainingMillis + 999L) / 1000L))
        assertEquals(2027, exactStart.targetYear)

        // 23:59:00.500 -> still 60s ceiling (displays 01:00, NOT 00:01)
        val halfSecIn = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 59, 0, 500)
        )
        assertEquals(CountdownPhase.FINAL_MINUTE, halfSecIn.phase)
        assertEquals(59_500L, halfSecIn.remainingMillis)
        assertEquals(60L, ((halfSecIn.remainingMillis + 999L) / 1000L))

        // 23:59:01.000 -> displays 00:59
        val oneSecIn = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 59, 1, 0)
        )
        assertEquals(CountdownPhase.FINAL_MINUTE, oneSecIn.phase)
        assertEquals(59_000L, oneSecIn.remainingMillis)
        assertEquals(59L, ((oneSecIn.remainingMillis + 999L) / 1000L))
    }

    @Test
    fun exactTransitionAt235919_intoChimesAndMidnightCelebration() {
        // 23:59:18.999 -> still FINAL_MINUTE (4-quarter chimes melody)
        val beforeChimes = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 59, 18, 999)
        )
        assertEquals(CountdownPhase.FINAL_MINUTE, beforeChimes.phase)

        // 23:59:19.000 -> CHIMES (12 strokes begin!)
        val chimesStart = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 59, 19, 0)
        )
        assertEquals(CountdownPhase.CHIMES, chimesStart.phase)
        assertEquals(41_000L, chimesStart.remainingMillis)

        // 23:59:59.999 -> final millisecond of CHIMES (displays 00:01)
        val lastMs = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2026, Calendar.DECEMBER, 31, 23, 59, 59, 999)
        )
        assertEquals(CountdownPhase.CHIMES, lastMs.phase)
        assertEquals(1L, lastMs.remainingMillis)
        assertEquals(1L, ((lastMs.remainingMillis + 999L) / 1000L))
        assertFalse(lastMs.isNewYearDay)

        // 2027-01-01 00:00:00.000 -> CELEBRATION (Israel Anthem + Fireworks!)
        val midnight = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2027, Calendar.JANUARY, 1, 0, 0, 0, 0)
        )
        assertEquals(CountdownPhase.CELEBRATION, midnight.phase)
        assertEquals(2027, midnight.targetYear)
        assertEquals(0L, midnight.remainingMillis)
        assertTrue(midnight.isNewYearDay)

        // 2027-01-01 23:59:59.999 -> still CELEBRATION all day Jan 1
        val endOfJan1 = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2027, Calendar.JANUARY, 1, 23, 59, 59, 999)
        )
        assertEquals(CountdownPhase.CELEBRATION, endOfJan1.phase)
        assertEquals(2027, endOfJan1.targetYear)

        // 2027-01-02 00:00:00.000 -> back to NORMAL counting down to 2028
        val jan2 = NewYearCountdownCalculator.calculateForTime(
            jerusalemTime(2027, Calendar.JANUARY, 2, 0, 0, 0, 0)
        )
        assertEquals(CountdownPhase.NORMAL, jan2.phase)
        assertEquals(2028, jan2.targetYear)
    }

    @Test
    fun versionComparisonForAutoUpdater() {
        assertTrue(AppUpdater.isNewerVersion("1.4.1", "1.4.0"))
        assertTrue(AppUpdater.isNewerVersion("1.5.0", "1.4.9"))
        assertTrue(AppUpdater.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(AppUpdater.isNewerVersion("1.4.0", "1.4.0"))
        assertFalse(AppUpdater.isNewerVersion("1.3.1", "1.4.0"))
    }

    @Test
    fun worldCitiesCountdownAcrossTimeZones() {
        // 2026-12-31 20:00:00 UTC = 22:00 Jerusalem/Kyiv (UTC+2), 23:00 Rostov (UTC+3), 00:00 Jan 1 Saratov (UTC+4)
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.DECEMBER, 31, 20, 0, 0)
        }
        val nowUtc = utcCal.timeInMillis

        val saratov = WorldCitiesManager.allCities.first { it.id == "saratov" }
        val rostov = WorldCitiesManager.allCities.first { it.id == "rostov" }
        val kyiv = WorldCitiesManager.allCities.first { it.id == "kyiv" }

        val saratovSnap = WorldCitiesManager.calculateCitySnapshot(saratov, nowUtc)
        val rostovSnap = WorldCitiesManager.calculateCitySnapshot(rostov, nowUtc)
        val kyivSnap = WorldCitiesManager.calculateCitySnapshot(kyiv, nowUtc)

        assertTrue(saratovSnap.isNewYearDay)
        assertTrue(saratovSnap.justCelebrated)
        assertEquals(2027, saratovSnap.targetYear)

        assertFalse(rostovSnap.isNewYearDay)
        assertEquals("01:00:00", rostovSnap.formattedRemaining)

        assertFalse(kyivSnap.isNewYearDay)
        assertEquals("02:00:00", kyivSnap.formattedRemaining)
    }
}
