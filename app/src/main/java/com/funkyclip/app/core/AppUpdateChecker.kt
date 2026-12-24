package com.funkyclip.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases on Eaiyd/FunkyClip for newer FunkyClip versions.
 * Pure-JVM parsing avoids Android org.json stubs during unit testing.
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
}
