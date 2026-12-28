package com.newyear.countdown

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class UpdateInfo(
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String
)

/**
 * Checks GitHub Releases for newer APK versions and installs them in-place
 * using FileProvider (requires consistent release signing key across builds).
 */
object AppUpdater {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/israbars/new-year-countdown/releases/latest"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun checkForUpdate(
        currentVersionName: String,
        onResult: (update: UpdateInfo?, error: String?) -> Unit
    ) {
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "NewYearCountdown/$currentVersionName")
                }

                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    post { onResult(null, "HTTP ${conn.responseCode}") }
                    return@execute
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "").trim()
                val remoteVersion = tagName.removePrefix("v").removePrefix("V")
                val notes = json.optString("body", "").trim()

                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }

                if (remoteVersion.isNotEmpty() && !apkUrl.isNullOrEmpty() &&
                    isNewerVersion(remoteVersion, currentVersionName)
                ) {
                    val info = UpdateInfo(
                        versionName = remoteVersion,
                        apkUrl = apkUrl,
                        releaseNotes = notes
                    )
                    post { onResult(info, null) }
                } else {
                    post { onResult(null, null) }
                }
            } catch (e: Exception) {
                post { onResult(null, e.message ?: "Ошибка сети") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun downloadAndInstall(
        context: Context,
        update: UpdateInfo,
        onProgress: (percent: Int) -> Unit,
        onError: (message: String) -> Unit,
        onPermissionRequired: () -> Unit
    ) {
        val appContext = context.applicationContext

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            try {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(permIntent)
            } catch (_: Exception) {
            }
            onPermissionRequired()
            return
        }

        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "NewYearCountdown-${update.versionName}.apk")
                if (apkFile.exists()) apkFile.delete()

                conn = openFollowingRedirects(update.apkUrl)
                val totalBytes = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    post { onProgress(pct) }
                                }
                            }
                        }
                    }
                }

                post {
                    onProgress(100)
                    launchApkInstaller(context, apkFile, onError)
                }
            } catch (e: Exception) {
                post { onError(e.message ?: "Не удалось скачать обновление") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "NewYearCountdownUpdater")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrEmpty()) throw IllegalStateException("Redirect without Location")
                currentUrl = location
            } else if (code == HttpURLConnection.HTTP_OK) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("HTTP $code")
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun launchApkInstaller(context: Context, apkFile: File, onError: (String) -> Unit) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            onError(e.message ?: "Не удалось запустить установщик")
        }
    }

    fun isNewerVersion(remote: String, local: String): Boolean {
        val rParts = remote.split(".", "-").mapNotNull { it.toIntOrNull() }
        val lParts = local.split(".", "-").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val lv = lParts.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun post(action: () -> Unit) {
        mainHandler.post(action)
    }
}
