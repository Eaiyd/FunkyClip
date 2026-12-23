package com.funkyclip.app.core

/**
 * Formatting and parsing helpers for MM:SS and H:MM:SS timestamps.
 */
object TimeUtils {

    fun formatTimestamp(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatDurationBadge(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        return when {
            safe >= 3600L -> formatTimestamp(safe)
            safe >= 60L -> {
                val m = safe / 60L
                val s = safe % 60L
                if (s == 0L) "${m}m" else "${m}m ${s}s"
            }
            else -> "${safe}s"
        }
    }

    /**
     * Parses "MM:SS", "H:MM:SS", or plain integer seconds into total seconds.
     * Returns null when input is malformed or contains out-of-range minutes/seconds.
     */
    fun parseTimestamp(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        if (!trimmed.contains(':')) {
            val sec = trimmed.toLongOrNull() ?: return null
            return sec.takeIf { it >= 0L }
        }

        val parts = trimmed.split(':')
        return when (parts.size) {
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toLongOrNull() ?: return null
                if (m < 0L || s !in 0L..59L) null else m * 60L + s
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toLongOrNull() ?: return null
                if (h < 0L || m !in 0L..59L || s !in 0L..59L) null
                else h * 3600L + m * 60L + s
            }
            else -> null
        }
    }

    /**
     * Builds the yt-dlp --download-sections range string, e.g. "*01:15-02:00".
     */
    fun toDownloadSectionArg(startSeconds: Long, endSeconds: Long): String {
        return "*${formatTimestamp(startSeconds)}-${formatTimestamp(endSeconds)}"
    }
}
