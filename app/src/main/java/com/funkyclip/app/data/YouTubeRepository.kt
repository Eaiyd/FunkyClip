package com.funkyclip.app.data

import android.content.Context
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.ErrorLogStore
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.TimeUtils
import com.funkyclip.app.core.YouTubeUrlValidator
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Wraps youtubedl-android (yt-dlp + FFmpeg) for Step 1 single-clip fetching and downloading.
 */
object YouTubeRepository {

    const val ACTIVE_PROCESS_ID = "funkyclip_step1_download"

    private val initMutex = Mutex()
    @Volatile
    private var isInitialized = false
    @Volatile
    private var initError: String? = null

    suspend fun ensureInitialized(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        if (isInitialized) return@withContext Result.success(Unit)
        initMutex.withLock {
            if (isInitialized) return@withLock Result.success(Unit)
            try {
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                isInitialized = true
                initError = null
                Result.success(Unit)
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                initError = msg
                ErrorLogStore.append(context, "INIT", e.stackTraceToString())
                Result.failure(e)
            }
        }
    }

    fun getInstalledVersion(context: Context): String {
        return try {
            YoutubeDL.getInstance().version(context.applicationContext)
                ?: "Bundled (0.18.1)"
        } catch (_: Exception) {
            if (initError != null) "Init failed" else "Not initialized"
        }
    }

    suspend fun updateYtDlp(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) {
            return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("Init failed"))
        }
        try {
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                context.applicationContext,
                YoutubeDL.UpdateChannel.STABLE
            )
            val version = getInstalledVersion(context)
            val message = when (status) {
                YoutubeDL.UpdateStatus.DONE -> "Updated yt-dlp to $version"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Already up to date ($version)"
                null -> "Update finished ($version)"
            }
            Result.success(message)
        } catch (e: Exception) {
            ErrorLogStore.append(context, "UPDATE_YTDLP", e.stackTraceToString())
            Result.failure(e)
        }
    }

    suspend fun fetchVideoMetadata(context: Context, rawUrl: String): Result<VideoMetadata> =
        withContext(Dispatchers.IO) {
            val videoId = YouTubeUrlValidator.extractVideoId(rawUrl)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Invalid YouTube URL.")
                )
            val canonicalUrl = YouTubeUrlValidator.toCanonicalUrl(rawUrl)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Invalid YouTube URL.")
                )

            val initRes = ensureInitialized(context)
            if (initRes.isFailure) {
                return@withContext Result.failure(
                    initRes.exceptionOrNull() ?: IllegalStateException("Could not initialize yt-dlp.")
                )
            }

            try {
                val request = YoutubeDLRequest(canonicalUrl).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                }
                val info = YoutubeDL.getInstance().getInfo(request)
                val durationSec = info.duration.toLong().coerceAtLeast(0L)
                val thumbnail = info.thumbnail
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                Result.success(
                    VideoMetadata(
                        videoId = videoId,
                        canonicalUrl = canonicalUrl,
                        title = info.title?.takeIf { it.isNotBlank() } ?: "YouTube Video ($videoId)",
                        channelName = info.uploader?.takeIf { it.isNotBlank() } ?: "YouTube",
                        thumbnailUrl = thumbnail,
                        durationSeconds = durationSec
                    )
                )
            } catch (e: Exception) {
                ErrorLogStore.append(context, "FETCH_INFO", e.stackTraceToString())
                Result.failure(e)
            }
        }

    suspend fun downloadSection(
        context: Context,
        metadata: VideoMetadata,
        startSeconds: Long,
        endSeconds: Long,
        onProgress: (percent: Int, etaSeconds: Long?, statusText: String) -> Unit
    ): Result<SavedClipResult> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) {
            return@withContext Result.failure(
                initRes.exceptionOrNull() ?: IllegalStateException("Could not initialize yt-dlp.")
            )
        }

        // Check storage space before downloading
        StorageHelper.cleanTempDir(context)
        val estimatedBytes = ClipValidator.estimateSizeMb(endSeconds - startSeconds) * 1024L * 1024L
        val availableBytes = StorageHelper.getAvailableBytes(context)
        if (availableBytes in 1 until (estimatedBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Low storage: ${StorageHelper.formatBytes(availableBytes)} free, need at least ${
                        StorageHelper.formatBytes(estimatedBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)
                    }."
                )
            )
        }

        val tempDir = StorageHelper.getTempDir(context)
        val targetFileName = ClipValidator.buildOutputFileName(
            title = metadata.title,
            videoId = metadata.videoId,
            startSeconds = startSeconds,
            endSeconds = endSeconds
        )
        val tempOutputTemplate = File(tempDir, "clip_output.%(ext)s").absolutePath
        val sectionArg = TimeUtils.toDownloadSectionArg(startSeconds, endSeconds)

        try {
            onProgress(0, null, "Starting yt-dlp...")

            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--no-part")
                // H.264/AAC MP4 capped at 720p for fast phone downloads and smooth CapCut import
                addOption(
                    "-f",
                    "bv*[height<=720][vcodec^=avc1]+ba[acodec^=mp4a]/bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720][ext=mp4]/b[height<=720]/b"
                )
                addOption("--merge-output-format", "mp4")
                addOption("--download-sections", sectionArg)
                addOption("--force-keyframes-at-cuts")
                addOption("-o", tempOutputTemplate)
            }

            YoutubeDL.getInstance().execute(
                request = request,
                processId = ACTIVE_PROCESS_ID
            ) { progress, etaInSeconds, line ->
                val clamped = progress.toInt().coerceIn(0, 100)
                val status = when {
                    line.contains("Merging", ignoreCase = true) ||
                        line.contains("ffmpeg", ignoreCase = true) -> "Trimming & merging audio..."
                    line.contains("Destination", ignoreCase = true) -> "Downloading segment..."
                    clamped >= 99 -> "Finalizing clip..."
                    clamped > 0 -> "Downloading segment ($clamped%)..."
                    else -> "Preparing download..."
                }
                onProgress(
                    clamped,
                    etaInSeconds.takeIf { it > 0L },
                    status
                )
            }

            val outputFile = tempDir.listFiles()
                ?.filter { it.isFile && it.length() > 0L }
                ?.maxByOrNull { it.lastModified() }
                ?: return@withContext Result.failure(
                    IllegalStateException("yt-dlp finished, but no video file was produced.")
                )

            onProgress(99, null, "Saving to Downloads/FunkyClip...")
            val saved = MediaStorePublisher.publishToDownloads(context, outputFile, targetFileName)
            StorageHelper.cleanTempDir(context)
            Result.success(saved)
        } catch (e: Exception) {
            StorageHelper.cleanTempDir(context)
            ErrorLogStore.append(context, "DOWNLOAD_CLIP", e.stackTraceToString())
            Result.failure(e)
        }
    }

    fun cancelActiveDownload(): Boolean {
        return try {
            YoutubeDL.getInstance().destroyProcessById(ACTIVE_PROCESS_ID)
        } catch (_: Exception) {
            false
        }
    }
}
