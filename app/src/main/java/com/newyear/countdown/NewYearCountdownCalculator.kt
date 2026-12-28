package com.newyear.countdown

import android.os.SystemClock
import java.util.Calendar

enum class CountdownPhase {
    NORMAL,
    FINAL_MINUTE,
    CHIMES,
    CELEBRATION
}

data class CountdownState(
    val targetYear: Int,
    val days: Long,
    val hours: Long,
    val minutes: Long,
    val seconds: Long,
    val remainingMillis: Long,
    val phase: CountdownPhase,
    val isTestMode: Boolean
) {
    val isNewYearDay: Boolean
        get() = phase == CountdownPhase.CELEBRATION
}

object NewYearCountdownCalculator {

    private var testActive: Boolean = false
    private var testAnchorUptimeMs: Long = 0L
    private var testStartVirtualTimeMs: Long = 0L

    val isTestModeActive: Boolean
        get() = testActive

    /**
     * Starts a realistic New Year's Eve simulation starting [secondsBeforeMidnight]
     * before the upcoming January 1st 00:00:00 (e.g., 60 for 23:59:00, 15 for 23:59:45, 0 for 00:00:00).
     */
    fun startTestSimulation(secondsBeforeMidnight: Int) {
        val realNow = Calendar.getInstance().apply { timeInMillis = NtpTimeSync.currentTimeMillis() }
        val realYear = realNow.get(Calendar.YEAR)
        val isRealJanFirst = realNow.get(Calendar.MONTH) == Calendar.JANUARY &&
            realNow.get(Calendar.DAY_OF_MONTH) == 1
        val targetYear = if (isRealJanFirst) realYear else realYear + 1

        val midnight = Calendar.getInstance().apply {
            clear()
            set(targetYear, Calendar.JANUARY, 1, 0, 0, 0)
        }

        testStartVirtualTimeMs = midnight.timeInMillis - (secondsBeforeMidnight * 1000L)
        testAnchorUptimeMs = SystemClock.uptimeMillis()
        testActive = true
    }

    fun stopTestSimulation() {
        testActive = false
    }

    fun currentEffectiveTimeMillis(): Long {
        return if (testActive) {
            testStartVirtualTimeMs + (SystemClock.uptimeMillis() - testAnchorUptimeMs)
        } else {
            NtpTimeSync.currentTimeMillis()
        }
    }

    fun calculate(): CountdownState {
        return calculateForTime(currentEffectiveTimeMillis(), testActive)
    }

    fun calculateForTime(nowMillis: Long, isTestMode: Boolean = false): CountdownState {
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val currentYear = now.get(Calendar.YEAR)
        val isJanFirst = now.get(Calendar.MONTH) == Calendar.JANUARY &&
            now.get(Calendar.DAY_OF_MONTH) == 1

        if (isJanFirst) {
            return CountdownState(
                targetYear = currentYear,
                days = 0,
                hours = 0,
                minutes = 0,
                seconds = 0,
                remainingMillis = 0L,
                phase = CountdownPhase.CELEBRATION,
                isTestMode = isTestMode
            )
        }

        val targetYear = currentYear + 1
        val target = Calendar.getInstance().apply {
            clear()
            set(targetYear, Calendar.JANUARY, 1, 0, 0, 0)
        }

        val diffMillis = (target.timeInMillis - nowMillis).coerceAtLeast(0L)
        // Use ceiling for final countdown seconds so 12.0s..11.001s shows "12", ..., 1.0s..0.001s shows "1"
        val totalSeconds = if (diffMillis in 1L..60_000L) {
            (diffMillis + 999L) / 1000L
        } else {
            diffMillis / 1000L
        }

        val days = totalSeconds / 86400L
        val hours = (totalSeconds % 86400L) / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        val phase = when {
            diffMillis == 0L -> CountdownPhase.CELEBRATION
            // Real Kremlin chimes audio: 00:00..00:19 is 4-quarter melody, 00:19..01:00 is 12 bell strokes!
            diffMillis <= 41_000L -> CountdownPhase.CHIMES
            diffMillis <= 60_000L -> CountdownPhase.FINAL_MINUTE
            else -> CountdownPhase.NORMAL
        }

        return CountdownState(
            targetYear = targetYear,
            days = days,
            hours = hours,
            minutes = minutes,
            seconds = seconds,
            remainingMillis = diffMillis,
            phase = phase,
            isTestMode = isTestMode
        )
    }

    fun pluralRu(value: Long, one: String, few: String, many: String): String {
        val mod100 = (value % 100).toInt()
        val mod10 = (value % 10).toInt()
        return when {
            mod100 in 11..19 -> many
            mod10 == 1 -> one
            mod10 in 2..4 -> few
            else -> many
        }
    }
}
