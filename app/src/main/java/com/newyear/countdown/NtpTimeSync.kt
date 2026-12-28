package com.newyear.countdown

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.abs

data class TimeSyncStatus(
    val isSynced: Boolean,
    val source: String,
    val accuracyMs: Long,
    val deviceClockOffsetMs: Long,
    val timeZoneDisplay: String
)

/**
 * High-precision SNTP (NTP v4, RFC 4330) time synchronization anchored to
 * monotonic SystemClock.elapsedRealtime() for ±5-20ms accuracy even when
 * a TV box's system clock drifts or is off by seconds/minutes.
 */
object NtpTimeSync {

    private const val NTP_PORT = 123
    private const val NTP_PACKET_SIZE = 48
    private const val NTP_OFFSET_1900_TO_1970 = 2208988800L
    private const val TIMEOUT_MS = 2500

    private val ntpHosts = listOf(
        "il.pool.ntp.org",
        "time.google.com",
        "time.cloudflare.com",
        "pool.ntp.org"
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var syncedEpochMs: Long = 0L

    @Volatile
    private var syncedElapsedMs: Long = 0L

    @Volatile
    private var hasSync: Boolean = false

    @Volatile
    private var lastStatus: TimeSyncStatus = buildUnsyncedStatus()

    val status: TimeSyncStatus
        get() = lastStatus

    fun currentTimeMillis(): Long {
        return if (hasSync) {
            syncedEpochMs + (SystemClock.elapsedRealtime() - syncedElapsedMs)
        } else {
            System.currentTimeMillis()
        }
    }

    fun syncAsync(onComplete: ((TimeSyncStatus) -> Unit)? = null) {
        executor.execute {
            val result = performBestSync()
            lastStatus = result
            if (onComplete != null) {
                mainHandler.post { onComplete(result) }
            }
        }
    }

    private data class NtpSample(
        val host: String,
        val epochAtRespMs: Long,
        val elapsedAtRespMs: Long,
        val rttMs: Long,
        val deviceOffsetMs: Long
    )

    private fun performBestSync(): TimeSyncStatus {
        val samples = ArrayList<NtpSample>(6)

        for (host in ntpHosts) {
            // Take up to 2 quick samples per reachable host to catch minimum network jitter
            val s1 = queryNtpHost(host)
            if (s1 != null) {
                samples.add(s1)
                val s2 = queryNtpHost(host)
                if (s2 != null) samples.add(s2)
            }
            if (samples.size >= 4) break
        }

        val best = samples.minByOrNull { it.rttMs }
        if (best != null) {
            syncedEpochMs = best.epochAtRespMs
            syncedElapsedMs = best.elapsedAtRespMs
            hasSync = true
            val accuracy = (best.rttMs / 2L).coerceAtLeast(1L)
            return TimeSyncStatus(
                isSynced = true,
                source = "NTP (${best.host})",
                accuracyMs = accuracy,
                deviceClockOffsetMs = best.deviceOffsetMs,
                timeZoneDisplay = formatTimeZone()
            )
        }

        // Fallback to HTTPS Date header if UDP port 123 is blocked by router/ISP
        val httpsSample = queryHttpsFallback()
        if (httpsSample != null) {
            syncedEpochMs = httpsSample.epochAtRespMs
            syncedElapsedMs = httpsSample.elapsedAtRespMs
            hasSync = true
            return TimeSyncStatus(
                isSynced = true,
                source = "HTTPS",
                accuracyMs = (httpsSample.rttMs / 2L).coerceAtLeast(250L),
                deviceClockOffsetMs = httpsSample.deviceOffsetMs,
                timeZoneDisplay = formatTimeZone()
            )
        }

        return if (hasSync) lastStatus else buildUnsyncedStatus()
    }

    private fun queryNtpHost(host: String): NtpSample? {
        var socket: DatagramSocket? = null
        return try {
            val address = InetAddress.getByName(host)
            socket = DatagramSocket().apply { soTimeout = TIMEOUT_MS }

            val buffer = ByteArray(NTP_PACKET_SIZE)
            // LI = 0 (no warning), VN = 4 (NTP v4), Mode = 3 (Client) -> 0b00_100_011 = 0x23
            buffer[0] = 0x23

            val reqElapsed = SystemClock.elapsedRealtime()
            val reqPacket = DatagramPacket(buffer, buffer.size, address, NTP_PORT)
            socket.send(reqPacket)

            val respBuffer = ByteArray(NTP_PACKET_SIZE)
            val respPacket = DatagramPacket(respBuffer, respBuffer.size)
            socket.receive(respPacket)
            val respElapsed = SystemClock.elapsedRealtime()
            val sysNowAtResp = System.currentTimeMillis()

            // Byte offsets: Receive Timestamp (T2) = 32, Transmit Timestamp (T3) = 40
            val t2 = readNtpTimestampMs(respBuffer, 32)
            val t3 = readNtpTimestampMs(respBuffer, 40)
            if (t2 <= 0L || t3 <= 0L) return null

            val totalElapsed = (respElapsed - reqElapsed).coerceAtLeast(0L)
            val serverProc = (t3 - t2).coerceIn(0L, totalElapsed)
            val rtt = (totalElapsed - serverProc).coerceAtLeast(0L)
            val exactEpochAtResp = t3 + rtt / 2L

            NtpSample(
                host = host,
                epochAtRespMs = exactEpochAtResp,
                elapsedAtRespMs = respElapsed,
                rttMs = rtt,
                deviceOffsetMs = exactEpochAtResp - sysNowAtResp
            )
        } catch (_: Exception) {
            null
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun queryHttpsFallback(): NtpSample? {
        var conn: HttpURLConnection? = null
        return try {
            val reqElapsed = SystemClock.elapsedRealtime()
            conn = (URL("https://www.google.com/generate_204").openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                useCaches = false
            }
            conn.connect()
            val respElapsed = SystemClock.elapsedRealtime()
            val sysNowAtResp = System.currentTimeMillis()
            val serverDateMs = conn.date
            if (serverDateMs <= 0L) return null

            val rtt = (respElapsed - reqElapsed).coerceAtLeast(0L)
            // HTTP Date header has 1-second resolution -> +500ms centers expected quantization error
            val exactEpochAtResp = serverDateMs + 500L + rtt / 2L
            NtpSample(
                host = "google.com",
                epochAtRespMs = exactEpochAtResp,
                elapsedAtRespMs = respElapsed,
                rttMs = rtt,
                deviceOffsetMs = exactEpochAtResp - sysNowAtResp
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readNtpTimestampMs(buf: ByteArray, offset: Int): Long {
        val seconds = readUint32(buf, offset)
        val fraction = readUint32(buf, offset + 4)
        if (seconds == 0L && fraction == 0L) return 0L
        val unixSeconds = seconds - NTP_OFFSET_1900_TO_1970
        val millis = (fraction * 1000L) / 0x100000000L
        return unixSeconds * 1000L + millis
    }

    private fun readUint32(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
            (buf[offset + 3].toLong() and 0xFFL)
    }

    private fun buildUnsyncedStatus(): TimeSyncStatus = TimeSyncStatus(
        isSynced = false,
        source = "Системные часы",
        accuracyMs = 0L,
        deviceClockOffsetMs = 0L,
        timeZoneDisplay = formatTimeZone()
    )

    private fun formatTimeZone(): String {
        val tz = TimeZone.getDefault()
        val offsetHours = tz.getOffset(System.currentTimeMillis()) / 3600_000
        val sign = if (offsetHours >= 0) "+" else "-"
        return "${tz.id} (UTC$sign${abs(offsetHours)})"
    }
}
