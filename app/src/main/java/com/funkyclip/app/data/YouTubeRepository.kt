package com.funkyclip.app.data

import android.content.Context
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.ErrorLogStore
import com.funkyclip.app.core.PrefsStore
import com.funkyclip.app.core.ReplayRanker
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
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Full on-device yt-dlp + FFmpeg engine wrapper supporting:
 * - Metadata + "Most replayed" heatmap extraction via --dump-single-json
 * - Section downloading with audio via --download-sections
 * - Optional center-crop 9:16 via bundled libffmpeg.so
 * - Safe cancellation of active yt-dlp and FFmpeg processes
 */
object YouTubeRepository {

    const val ACTIVE_PROCESS_ID = "funkyclip_active_download"

    private val initMutex = Mutex()
    @Volatile
    private var isInitialized = false
    @Volatile
    private var initError: String? = null
    @Volatile
    private var activeFfmpegProcess: Process? = null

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
                initError = e.message ?: e.javaClass.simpleName
                ErrorLogStore.append(context, "INIT", e.stackTraceToString())
                Result.failure(e)
            }
        }
    }

    fun getInstalledVersion(context: Context): String {
        return try {
            YoutubeDL.getInstance().version(context.applicationContext) ?: "Bundled (0.18.1)"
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
            PrefsStore.saveYtDlpUpdatedNow(context)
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
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid YouTube URL."))
            val canonicalUrl = YouTubeUrlValidator.toCanonicalUrl(rawUrl)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid YouTube URL."))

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
                    addOption("--skip-download")
                    addOption("--dump-single-json")
                }
                val response = YoutubeDL.getInstance().execute(request)
                val rawOut = response.out.orEmpty().trim()
                val jsonStart = rawOut.indexOf('{')
                if (jsonStart < 0) {
                    throw IOException(
                        response.err?.takeIf { it.isNotBlank() }
                            ?: "yt-dlp returned empty metadata JSON."
                    )
                }

                val json = JSONObject(rawOut.substring(jsonStart))
                val durationSec = json.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
                val title = json.optString("title").takeIf { it.isNotBlank() }
                    ?: "YouTube Video ($videoId)"
                val uploader = json.optString("uploader")
                    .ifBlank { json.optString("channel") }
                    .ifBlank { "YouTube" }
                val thumbnail = json.optString("thumbnail").takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                val heatmapList = parseHeatmap(json)

                Result.success(
                    VideoMetadata(
                        videoId = videoId,
                        canonicalUrl = canonicalUrl,
                        title = title,
                        channelName = uploader,
                        thumbnailUrl = thumbnail,
                        durationSeconds = durationSec,
                        heatmap = heatmapList
                    )
                )
            } catch (e: Exception) {
                ErrorLogStore.append(context, "FETCH_INFO", e.stackTraceToString())
                Result.failure(e)
            }
        }

    private fun parseHeatmap(json: JSONObject): List<ReplayRanker.HeatmapPoint> {
        val arr = json.optJSONArray("heatmap") ?: return emptyList()
        val points = mutableListOf<ReplayRanker.HeatmapPoint>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val start = item.optDouble("start_time", Double.NaN)
            val end = item.optDouble("end_time", Double.NaN)
            val value = item.optDouble("value", Double.NaN)
            if (!start.isNaN() && !end.isNaN() && !value.isNaN() && end > start) {
                points.add(
                    ReplayRanker.HeatmapPoint(
                        startSeconds = start,
                        endSeconds = end,
                        value = value.coerceIn(0.0, 1.0)
                    )
                )
            }
        }
        return points
    }

    suspend fun downloadClipItem(
        context: Context,
        metadata: VideoMetadata,
        item: ClipQueueItem,
        onProgress: (percent: Int, etaSeconds: Long?, stageText: String) -> Unit
    ): Result<SavedClipResult> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) {
            return@withContext Result.failure(
                initRes.exceptionOrNull() ?: IllegalStateException("Could not initialize yt-dlp.")
            )
        }

        val clipTempDir = File(StorageHelper.getTempDir(context), "clip_${item.number}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val estimatedBytes = ClipValidator.estimateSizeMb(
            item.endSeconds - item.startSeconds,
            item.aspectRatio.isVerticalCrop
        ) * 1024L * 1024L
        val availableBytes = StorageHelper.getAvailableBytes(context)
        if (availableBytes in 1 until (estimatedBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)) {
            clipTempDir.deleteRecursively()
            return@withContext Result.failure(
                IllegalStateException(
                    "Low storage: ${StorageHelper.formatBytes(availableBytes)} free, need at least ${
                        StorageHelper.formatBytes(estimatedBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)
                    }."
                )
            )
        }

        val rawTemplate = File(clipTempDir, "raw_segment.%(ext)s").absolutePath
        val sectionArg = TimeUtils.toDownloadSectionArg(item.startSeconds, item.endSeconds)
        val isCrop = item.aspectRatio.isVerticalCrop

        try {
            onProgress(0, null, "Downloading segment...")

            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--no-part")
                addOption(
                    "-f",
                    "bv*[height<=720][vcodec^=avc1]+ba[acodec^=mp4a]/bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720][ext=mp4]/b[height<=720]/b"
                )
                addOption("--merge-output-format", "mp4")
                addOption("--download-sections", sectionArg)
                addOption("--force-keyframes-at-cuts")
                addOption("-o", rawTemplate)
            }

            YoutubeDL.getInstance().execute(
                request = request,
                processId = ACTIVE_PROCESS_ID
            ) { progress, etaInSeconds, line ->
                val rawPct = progress.toInt().coerceIn(0, 100)
                // Reserve 75..98% for 9:16 crop when enabled
                val scaledPct = if (isCrop) (rawPct * 72) / 100 else (rawPct * 96) / 100
                val stage = when {
                    line.contains("Merging", ignoreCase = true) ||
                        line.contains("ffmpeg", ignoreCase = true) -> "Trimming & merging audio..."
                    rawPct > 0 -> "Downloading segment ($rawPct%)..."
                    else -> "Downloading segment..."
                }
                onProgress(scaledPct, etaInSeconds.takeIf { it > 0L }, stage)
            }

            val rawFile = clipTempDir.listFiles()
                ?.filter { it.isFile && it.length() > 0L }
                ?.maxByOrNull { it.lastModified() }
                ?: return@withContext Result.failure(
                    IllegalStateException("yt-dlp finished, but no video file was produced.")
                )

            val fileToPublish = if (isCrop) {
                onProgress(76, null, "Cropping 9:16...")
                val croppedFile = File(clipTempDir, "cropped_9x16.mp4")
                val cropRes = runCenterCrop9x16(context, rawFile, croppedFile)
                if (cropRes.isFailure) {
                    return@withContext Result.failure(
                        cropRes.exceptionOrNull() ?: IOException("9:16 FFmpeg crop failed.")
                    )
                }
                croppedFile
            } else {
                rawFile
            }

            onProgress(98, null, "Saving to Downloads/FunkyClip...")
            val saved = MediaStorePublisher.publishToDownloads(context, fileToPublish, item.fileName)
            clipTempDir.deleteRecursively()
            Result.success(saved)
        } catch (e: Exception) {
            clipTempDir.deleteRecursively()
            ErrorLogStore.append(context, "DOWNLOAD_CLIP_${item.number}", e.stackTraceToString())
            Result.failure(e)
        }
    }

    /**
     * Runs the bundled libffmpeg.so binary to center-crop a downloaded clip into 720x1280 9:16 MP4
     * while preserving the original audio stream.
     */
    private fun runCenterCrop9x16(
        context: Context,
        inputFile: File,
        outputFile: File
    ): Result<File> {
        val ffmpegBinary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBinary.exists()) {
            return Result.failure(
                IOException("Bundled FFmpeg binary not found at ${ffmpegBinary.absolutePath}.")
            )
        }

        val cropFilter = "crop=min(iw\\,ih*9/16):min(ih\\,iw*16/9):(iw-ow)/2:(ih-oh)/2,scale=720:1280:force_original_aspect_ratio=decrease,pad=720:1280:(ow-iw)/2:(oh-ih)/2"
        val cmd = listOf(
            ffmpegBinary.absolutePath,
            "-y",
            "-i", inputFile.absolutePath,
            "-vf", cropFilter,
            "-c:v", "libx264",
            "-preset", "veryfast",
            "-crf", "23",
            "-c:a", "copy",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )

        val libPaths = listOf(
            context.applicationInfo.nativeLibraryDir,
            File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
            File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath
        ).filter { File(it).exists() }

        val pb = ProcessBuilder(cmd).apply {
            redirectErrorStream(true)
            val env = environment()
            val existingLd = env["LD_LIBRARY_PATH"].orEmpty()
            env["LD_LIBRARY_PATH"] = (libPaths + listOfNotNull(existingLd.takeIf { it.isNotBlank() }))
                .joinToString(":")
        }

        return try {
            val process = pb.start()
            activeFfmpegProcess = process
            val outputTail = StringBuilder()
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (outputTail.length > 4000) outputTail.delete(0, 2000)
                    outputTail.appendLine(line)
                }
            }
            val exitCode = process.waitFor()
            activeFfmpegProcess = null
            if (exitCode == 0 && outputFile.exists() && outputFile.length() > 0L) {
                Result.success(outputFile)
            } else {
                val errText = outputTail.toString().trim().ifBlank { "FFmpeg exited with code $exitCode." }
                Result.failure(IOException("9:16 crop failed (exit $exitCode): $errText"))
            }
        } catch (e: Exception) {
            activeFfmpegProcess = null
            Result.failure(e)
        }
    }

    fun cancelActiveDownload(): Boolean {
        try {
            activeFfmpegProcess?.destroy()
            activeFfmpegProcess = null
        } catch (_: Exception) {
        }
        return try {
            YoutubeDL.getInstance().destroyProcessById(ACTIVE_PROCESS_ID)
        } catch (_: Exception) {
            false
        }
    }
}
