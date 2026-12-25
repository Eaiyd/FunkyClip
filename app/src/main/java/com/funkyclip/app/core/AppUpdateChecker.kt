package com.funkyclip.app.core

import android.content.Context
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases on Eaiyd/FunkyClip, downloads the APK directly inside the app
 * with live progress, and launches Android's package installer via FileProvider.
 */
object AppUpdateChecker {

    private const val RELEASES_API = "https://api.github.com/repos/Eaiyd/FunkyClip/releases/latest"
    const val ACTIONS_FALLBACK_URL = "https://github.com/Eaiyd/FunkyClip/actions"

    data class UpdateInfo(
        val latestVersion: String,
        val hasUpdate: Boolean,
        val releaseUrl: String,
        val apkDownloadUrl: String?
    )

    private val tagRegex = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"")
    private val htmlUrlRegex = Regex("\"html_url\"\\s*:\\s*\"(https://github\\.com/[^\"]+/releases/tag/[^\"]+)\"")
    private val apkUrlRegex = Regex("\"browser_download_url\"\\s*:\\s*\"(https://[^\"]+\\.apk)\"")

    fun parseVersionParts(version: String): List<Int> {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        return cleaned.split('.', '-', '_')
            .mapNotNull { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() }
            .ifEmpty { listOf(0) }
    }

    fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val latest = parseVersionParts(latestTag)
        val current = parseVersionParts(currentVersion)
        val len = maxOf(latest.size, current.size)
        for (i in 0 until len) {
            val l = latest.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    fun parseLatestReleaseJson(jsonBody: String, currentVersion: String): UpdateInfo? {
        val tag = tagRegex.find(jsonBody)?.groupValues?.get(1)?.trim() ?: return null
        val htmlUrl = htmlUrlRegex.find(jsonBody)?.groupValues?.get(1)?.trim()
            ?: "https://github.com/Eaiyd/FunkyClip/releases"
        val apkUrl = apkUrlRegex.find(jsonBody)?.groupValues?.get(1)?.trim()
        return UpdateInfo(
            latestVersion = tag.removePrefix("v").removePrefix("V"),
            hasUpdate = isNewerVersion(tag, currentVersion),
            releaseUrl = htmlUrl,
            apkDownloadUrl = apkUrl
        )
    }

    suspend fun checkForUpdate(currentVersion: String): Result<UpdateInfo> =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 12000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "FunkyClip/$currentVersion")
                }
                val code = conn.responseCode
                if (code == 404) {
                    return@withContext Result.success(
                        UpdateInfo(
                            latestVersion = currentVersion,
                            hasUpdate = false,
                            releaseUrl = ACTIONS_FALLBACK_URL,
                            apkDownloadUrl = null
                        )
                    )
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("GitHub API returned HTTP $code"))
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseLatestReleaseJson(body, currentVersion)
                    ?: return@withContext Result.failure(IllegalStateException("No release tag found."))
                Result.success(parsed)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                conn?.disconnect()
            }
        }

    fun getCachedApkFile(context: Context): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        return File(dir, "funkyclip-update.apk")
    }

    fun getCachedApkIfValid(context: Context): File? {
        val file = getCachedApkFile(context)
        return if (file.exists() && file.length() > 10L * 1024L * 1024L) file else null
    }

    suspend fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        onProgress: (percent: Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "funkyclip-update.apk")
        if (apkFile.exists()) apkFile.delete()

        var conn: HttpURLConnection? = null
        try {
            var currentUrl = apkUrl
            var redirects = 0
            while (redirects < 5) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15000
                    readTimeout = 60000
                    setRequestProperty("User-Agent", "FunkyClip-Updater")
                }
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    currentUrl = loc
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("Download failed (HTTP $code)"))
                }
                val totalBytes = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (apkFile.length() < 1024L) {
                    return@withContext Result.failure(IllegalStateException("Downloaded APK is empty or invalid."))
                }
                onProgress(100)
                return@withContext Result.success(apkFile)
            }
            Result.failure(IllegalStateException("Too many redirects while downloading APK."))
        } catch (e: Exception) {
            apkFile.delete()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
                if (context !is Activity) {
                    permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
                return Result.failure(
                    IllegalStateException("Allow 'Install unknown apps' for FunkyClip, then tap Install again.")
                )
            }
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("APK", apkUri)
            }
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                if (context !is Activity) Intent.FLAG_ACTIVITY_NEW_TASK else 0
            installIntent.addFlags(flags)
            context.startActivity(installIntent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
