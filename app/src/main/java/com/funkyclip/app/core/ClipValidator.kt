package com.funkyclip.app.core

/**
 * Validates manual clip ranges and sanitizes output filenames.
 */
object ClipValidator {

    const val MIN_CLIP_SECONDS = 15L
    const val MAX_CLIP_SECONDS = 90L

    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null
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
     * Estimates MP4 file size in MB for 720p H.264/AAC (~2.5 Mbps rough estimate + buffer).
     */
    fun estimateSizeMb(clipDurationSeconds: Long): Long {
        val safe = clipDurationSeconds.coerceAtLeast(1L)
        return ((safe * 350L) / 1024L).coerceAtLeast(2L)
    }

    /**
     * Produces a safe MP4 filename for Downloads/FunkyClip.
     */
    fun buildOutputFileName(
        title: String,
        videoId: String,
        startSeconds: Long,
        endSeconds: Long
    ): String {
        val cleanTitle = title
            .replace(Regex("[^A-Za-z0-9 _-]+"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifEmpty { "clip_$videoId" }
        val startTag = TimeUtils.formatTimestamp(startSeconds).replace(':', '-')
        val endTag = TimeUtils.formatTimestamp(endSeconds).replace(':', '-')
        return "FunkyClip_${cleanTitle}_${startTag}_to_${endTag}.mp4"
    }
}
