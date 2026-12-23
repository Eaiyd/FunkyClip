package com.funkyclip.app.core

import java.net.URI

/**
 * Validates and extracts video IDs from YouTube URLs without relying on android.net.Uri
 * so it can be unit tested directly on the JVM.
 */
object YouTubeUrlValidator {

    private val VALID_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be"
    )

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    fun extractVideoId(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else if (
            trimmed.startsWith("youtube.com/") ||
            trimmed.startsWith("www.youtube.com/") ||
            trimmed.startsWith("m.youtube.com/") ||
            trimmed.startsWith("youtu.be/")
        ) {
            "https://$trimmed"
        } else {
            return null
        }

        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.lowercase() ?: return null
        if (host !in VALID_HOSTS) return null

        val path = uri.path.orEmpty()

        val candidate = when {
            host == "youtu.be" || host == "www.youtu.be" -> {
                path.trimStart('/').substringBefore('/')
            }
            path.startsWith("/watch") -> {
                parseQueryParam(uri.rawQuery.orEmpty(), "v")
            }
            path.startsWith("/shorts/") -> {
                path.removePrefix("/shorts/").substringBefore('/')
            }
            path.startsWith("/embed/") -> {
                path.removePrefix("/embed/").substringBefore('/')
            }
            path.startsWith("/live/") -> {
                path.removePrefix("/live/").substringBefore('/')
            }
            else -> null
        }

        return candidate?.takeIf { VIDEO_ID_REGEX.matches(it) }
    }

    fun isValid(rawInput: String): Boolean = extractVideoId(rawInput) != null

    /**
     * Returns a clean canonical watch URL for yt-dlp to avoid playlist/tracking confusion.
     */
    fun toCanonicalUrl(rawInput: String): String? {
        val id = extractVideoId(rawInput) ?: return null
        return "https://www.youtube.com/watch?v=$id"
    }

    private fun parseQueryParam(rawQuery: String, key: String): String? {
        if (rawQuery.isBlank()) return null
        return rawQuery.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else pair.substring(0, idx) to pair.substring(idx + 1)
            }
            .firstOrNull { it.first == key }
            ?.second
    }
}
