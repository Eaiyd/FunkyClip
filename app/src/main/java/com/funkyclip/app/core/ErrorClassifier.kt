package com.funkyclip.app.core

/**
 * Turns raw yt-dlp / FFmpeg / Android exceptions into clear beginner-friendly guidance.
 */
object ErrorClassifier {

    enum class Kind {
        CORRUPTED_YTDLP,
        YOUTUBE_SIGN_IN_OR_BOT,
        OUTDATED_YTDLP,
        MISSING_LIBCPP_FFMPEG,
        NETWORK,
        LOW_STORAGE,
        INVALID_INPUT,
        CANCELLED,
        UNKNOWN
    }

    data class ClassifiedError(
        val kind: Kind,
        val headline: String,
        val guidance: String,
        val suggestUpdateYtdlp: Boolean,
        val rawDetail: String
    )

    fun isCorruptedRuntime(rawMessage: String): Boolean {
        val lower = rawMessage.lowercase()
        return lower.contains("eoferror") ||
            lower.contains("eof read where not expected") ||
            lower.contains("zipimport") ||
            lower.contains("badzipfile") ||
            lower.contains("file is not a zip file") ||
            lower.contains("truncated")
    }

    fun classify(rawMessage: String): ClassifiedError {
        val lower = rawMessage.lowercase()

        return when {
            lower.contains("cancelled") || lower.contains("canceled") || lower.contains("destroyed") -> {
                ClassifiedError(
                    kind = Kind.CANCELLED,
                    headline = "Download cancelled",
                    guidance = "Temporary files were cleaned up. You can start again anytime.",
                    suggestUpdateYtdlp = false,
                    rawDetail = rawMessage
                )
            }
            isCorruptedRuntime(rawMessage) -> {
                ClassifiedError(
                    kind = Kind.CORRUPTED_YTDLP,
                    headline = "yt-dlp engine file was corrupted",
                    guidance = "The bundled yt-dlp archive was incomplete or interrupted. Open Settings → Repair Engine to re-extract a clean copy, then retry.",
                    suggestUpdateYtdlp = true,
                    rawDetail = rawMessage
                )
            }
            lower.contains("libc++_shared.so") -> {
                ClassifiedError(
                    kind = Kind.MISSING_LIBCPP_FFMPEG,
                    headline = "FFmpeg runtime library missing",
                    guidance = "This matches a known issue in youtubedl-android ffmpeg 0.18.1 (missing libc++_shared.so). Tap Copy Log in Settings and share it so we can switch to a patched build.",
                    suggestUpdateYtdlp = false,
                    rawDetail = rawMessage
                )
            }
            lower.contains("sign in to confirm") ||
                lower.contains("not a bot") ||
                lower.contains("cookies-from-browser") ||
                lower.contains("confirm your age") ||
                lower.contains("login required") ||
                lower.contains("private video") -> {
                ClassifiedError(
                    kind = Kind.YOUTUBE_SIGN_IN_OR_BOT,
                    headline = "YouTube requested sign-in or verification",
                    guidance = "YouTube temporarily blocked this request. Try updating yt-dlp, switching between Wi-Fi and mobile data, or retrying later.",
                    suggestUpdateYtdlp = true,
                    rawDetail = rawMessage
                )
            }
            lower.contains("http error 403") ||
                lower.contains("unable to extract") ||
                lower.contains("nsig extraction") ||
                lower.contains("requested format is not available") ||
                lower.contains("player response") -> {
                ClassifiedError(
                    kind = Kind.OUTDATED_YTDLP,
                    headline = "YouTube blocked or changed this format",
                    guidance = "Tap Update yt-dlp, then retry fetching or downloading the clip.",
                    suggestUpdateYtdlp = true,
                    rawDetail = rawMessage
                )
            }
            lower.contains("no space left") ||
                lower.contains("enospc") ||
                lower.contains("not enough storage") ||
                lower.contains("low storage") -> {
                ClassifiedError(
                    kind = Kind.LOW_STORAGE,
                    headline = "Not enough free storage",
                    guidance = "Free up space on your phone or tap Clean Temp Files in Settings, then retry.",
                    suggestUpdateYtdlp = false,
                    rawDetail = rawMessage
                )
            }
            lower.contains("unable to resolve host") ||
                lower.contains("network is unreachable") ||
                lower.contains("timed out") ||
                lower.contains("connection reset") ||
                lower.contains("failed to connect") ||
                lower.contains("read timed out") -> {
                ClassifiedError(
                    kind = Kind.NETWORK,
                    headline = "Connection dropped",
                    guidance = "Check your internet connection and tap Retry Clip.",
                    suggestUpdateYtdlp = false,
                    rawDetail = rawMessage
                )
            }
            lower.contains("invalid") && lower.contains("url") -> {
                ClassifiedError(
                    kind = Kind.INVALID_INPUT,
                    headline = "Invalid YouTube link",
                    guidance = "Paste a full youtube.com or youtu.be link and try again.",
                    suggestUpdateYtdlp = false,
                    rawDetail = rawMessage
                )
            }
            else -> {
                ClassifiedError(
                    kind = Kind.UNKNOWN,
                    headline = "Something went wrong",
                    guidance = "You can try updating or repairing yt-dlp, retrying the clip, or copying the error log in Settings.",
                    suggestUpdateYtdlp = true,
                    rawDetail = rawMessage.ifBlank { "No error details were returned." }
                )
            }
        }
    }
}
