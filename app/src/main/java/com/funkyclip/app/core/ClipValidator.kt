package com.funkyclip.app.core

/**
 * Validates individual and multi-clip lists (bounds, duration 15-90s, non-overlapping)
 * and sanitizes output MP4 filenames.
 */
object ClipValidator {

    const val MIN_CLIP_SECONDS = 15L
    const val MAX_CLIP_SECONDS = 90L

    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null
    )

    data class RangeEntry(
        val id: String,
        val displayNumber: Int,
        val startSeconds: Long,
        val endSeconds: Long
    )

    fun validateRange(
        startSeconds: Long,
        endSeconds: Long,
        videoDurationSeconds: Long
    ): ValidationResult {
        if (videoDurationSeconds <= 0L) {
            return ValidationResult(false, "Video duration is unavailable.")
        }
        if (startSeconds < 0L) {
            return ValidationResult(false, "Start time cannot be negative.")
        }
        if (startSeconds >= endSeconds) {
            return ValidationResult(false, "End time must be after start time.")
        }
        if (endSeconds > videoDurationSeconds) {
            return ValidationResult(
                false,
                "End time exceeds ${TimeUtils.formatTimestamp(videoDurationSeconds)}."
            )
        }
        val length = endSeconds - startSeconds
        if (length < MIN_CLIP_SECONDS && videoDurationSeconds >= MIN_CLIP_SECONDS) {
            return ValidationResult(false, "Clip must be at least ${MIN_CLIP_SECONDS}s long.")
        }
        if (length > MAX_CLIP_SECONDS) {
            return ValidationResult(false, "Clip must be ${MAX_CLIP_SECONDS}s or shorter.")
        }
        return ValidationResult(true)
    }

    /**
     * Validates every clip in a list and returns a map of clipId -> error message.
     * An empty map means all clips are valid and ready to download.
     */
    fun validateClipList(
        clips: List<RangeEntry>,
        videoDurationSeconds: Long
    ): Map<String, String> {
        val errors = mutableMapOf<String, String>()

        for (clip in clips) {
            val single = validateRange(clip.startSeconds, clip.endSeconds, videoDurationSeconds)
            if (!single.isValid && single.errorMessage != null) {
                errors[clip.id] = single.errorMessage
            }
        }

        // Pairwise overlap detection
        for (i in clips.indices) {
            val a = clips[i]
            if (a.startSeconds >= a.endSeconds) continue
            for (j in i + 1 until clips.size) {
                val b = clips[j]
                if (b.startSeconds >= b.endSeconds) continue
                val overlaps = a.startSeconds < b.endSeconds && b.startSeconds < a.endSeconds
                if (overlaps) {
                    errors.putIfAbsent(a.id, "Overlaps Clip #${b.displayNumber}")
                    errors.putIfAbsent(b.id, "Overlaps Clip #${a.displayNumber}")
                }
            }
        }

        return errors
    }

    /**
     * Finds the first free slot of length `preferredLength` (or MIN_CLIP_SECONDS)
     * that does not overlap any existing clips. Returns null if the timeline is full.
     */
    fun findNextFreeSlot(
        existing: List<RangeEntry>,
        videoDurationSeconds: Long,
        preferredLength: Long
    ): Pair<Long, Long>? {
        val targetLen = preferredLength.coerceIn(MIN_CLIP_SECONDS, MAX_CLIP_SECONDS)
        if (videoDurationSeconds < MIN_CLIP_SECONDS) return null

        val sorted = existing
            .filter { it.endSeconds > it.startSeconds }
            .sortedBy { it.startSeconds }

        var cursor = 0L
        for (clip in sorted) {
            val gap = clip.startSeconds - cursor
            if (gap >= targetLen) {
                return cursor to (cursor + targetLen)
            }
            if (gap >= MIN_CLIP_SECONDS) {
                return cursor to (cursor + minOf(gap, targetLen))
            }
            cursor = maxOf(cursor, clip.endSeconds)
        }

        val tail = videoDurationSeconds - cursor
        if (tail >= MIN_CLIP_SECONDS) {
            return cursor to (cursor + minOf(tail, targetLen))
        }
        return null
    }

    fun estimateSizeMb(clipDurationSeconds: Long, isVerticalCrop: Boolean = false): Long {
        val safe = clipDurationSeconds.coerceAtLeast(1L)
        val kbPerSec = if (isVerticalCrop) 300L else 350L
        return ((safe * kbPerSec) / 1024L).coerceAtLeast(2L)
    }

    fun buildOutputFileName(
        title: String,
        videoId: String,
        clipNumber: Int,
        startSeconds: Long,
        endSeconds: Long,
        isVerticalCrop: Boolean
    ): String {
        val cleanTitle = title
            .replace(Regex("[^A-Za-z0-9 _-]+"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(36)
            .ifEmpty { "clip_$videoId" }
        val startTag = TimeUtils.formatTimestamp(startSeconds).replace(':', '-')
        val endTag = TimeUtils.formatTimestamp(endSeconds).replace(':', '-')
        val ratioTag = if (isVerticalCrop) "9x16" else "16x9"
        return "FunkyClip_${clipNumber}_${cleanTitle}_${startTag}_to_${endTag}_${ratioTag}.mp4"
    }
}
