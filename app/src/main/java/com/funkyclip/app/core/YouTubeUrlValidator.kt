package com.funkyclip.app.core

import java.net.URI

/**
 * Validates YouTube URLs, extracts video IDs, and pulls links out of shared text.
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
    private val URL_IN_TEXT_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

    /**
     * Pulls the first valid YouTube URL from arbitrary share-sheet text
     * (e.g., "Watch this video! https://youtu.be/dQw4w9WgXcQ?si=123").
     */
    fun extractFirstYouTubeUrl(sharedText: String): String? {
        if (sharedText.isBlank()) return null
        val matches = URL_IN_TEXT_REGEX.findAll(sharedText)
        for (match in matches) {
            val cleaned = match.value.trimEnd('.', ',', ';', ')', ']', '"', '\'')
            if (isValid(cleaned)) {
                return cleaned
            }
        }
        return if (isValid(sharedText.trim())) sharedText.trim() else null
    }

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
