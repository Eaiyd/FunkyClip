package com.funkyclip.app.data

import android.content.Context
import com.funkyclip.app.core.AudioEnergyAnalyzer
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.ErrorLogStore
import com.funkyclip.app.core.PrefsStore
import com.funkyclip.app.core.ReplayRanker
import com.funkyclip.app.core.SrtHelper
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
import java.util.Locale

/**
 * FunkyClip v1.3.0 on-device yt-dlp + FFmpeg engine:
 * - Self-healing EOFError / zipimport auto-repair
 * - Fast yt-dlp flags (--concurrent-fragments 4, --http-chunk-size 10M)
 * - Smart download strategy: stream URL caching OR download-once-slice-locally
 * - FFmpeg audio-energy fallback when YouTube Most Replayed heatmap is missing
 * - Cached SRT auto-caption fetch for both burned-in subtitles & low-token AI viral scoring
 * - FFmpeg stream copy (-c copy) for 16:9 cuts & h264_mediacodec hardware crop for 9:16
 */
object YouTubeRepository {

    const val ACTIVE_PROCESS_ID = "funkyclip_active_download"
    private const val STREAM_CACHE_TTL_MS = 30L * 60L * 1000L
    private const val SHORT_VIDEO_THRESHOLD_SECONDS = 20L * 60L

    private data class CachedStreamUrls(
        val key: String,
        val videoUrl: String,
        val audioUrl: String?,
        val fetchedAtMs: Long
    )

    private val speedRegex = Regex("at\\s+([0-9.]+\\s*[KMG]?i?B/s)", RegexOption.IGNORE_CASE)

    private val initMutex = Mutex()
    @Volatile
    private var isInitialized = false
    @Volatile
    private var initError: String? = null
    @Volatile
    private var activeFfmpegProcess: Process? = null
    @Volatile
    private var streamCache: CachedStreamUrls? = null
    @Volatile
    private var cachedSourceVideo: Pair<String, File>? = null
    @Volatile
    private var cachedSubtitleFile: Pair<String, File>? = null

    fun resolveStrategy(
        mode: DownloadMode,
        metadata: VideoMetadata,
        clipCount: Int
    ): DownloadMode {
        return when (mode) {
            DownloadMode.STREAM_CACHE -> DownloadMode.STREAM_CACHE
            DownloadMode.DOWNLOAD_ONCE -> DownloadMode.DOWNLOAD_ONCE
            DownloadMode.AUTO -> {
                if (metadata.durationSeconds in 1L..SHORT_VIDEO_THRESHOLD_SECONDS && clipCount >= 3) {
                    DownloadMode.DOWNLOAD_ONCE
                } else {
                    DownloadMode.STREAM_CACHE
                }
            }
        }
    }

    fun clearSessionCache(deleteFiles: Boolean = true) {
        if (deleteFiles) {
            try {
                cachedSourceVideo?.second?.takeIf { it.exists() }?.delete()
            } catch (_: Exception) {
            }
            try {
                cachedSubtitleFile?.second?.takeIf { it.exists() }?.delete()
            } catch (_: Exception) {
            }
        }
        cachedSourceVideo = null
        cachedSubtitleFile = null
    }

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

    suspend fun repairYtDlpRuntime(context: Context): Result<String> = withContext(Dispatchers.IO) {
        initMutex.withLock {
            try {
                val appCtx = context.applicationContext
                val candidates = listOf(
                    File(appCtx.noBackupFilesDir, "youtubedl-android/yt-dlp"),
                    File(appCtx.noBackupFilesDir, "youtubedl-android/packages"),
                    File(appCtx.filesDir, "youtubedl-android/yt-dlp")
                )
                candidates.forEach { dir ->
                    if (dir.exists()) dir.deleteRecursively()
                }
                isInitialized = false
                streamCache = null
                YoutubeDL.getInstance().init(appCtx)
                FFmpeg.getInstance().init(appCtx)
                isInitialized = true
                initError = null
                val version = getInstalledVersion(appCtx)
                ErrorLogStore.append(appCtx, "REPAIR_YTDLP", "Re-extracted clean yt-dlp runtime ($version).")
                Result.success("Repaired yt-dlp engine ($version)")
            } catch (e: Exception) {
                isInitialized = false
                initError = e.message ?: e.javaClass.simpleName
                ErrorLogStore.append(context, "REPAIR_YTDLP_FAILED", e.stackTraceToString())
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
            if (ErrorClassifier.isCorruptedRuntime(e.message.orEmpty())) {
                repairYtDlpRuntime(context)
            }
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

            var lastError: Exception? = null
            for (attempt in 0..1) {
                try {
                    val request = YoutubeDLRequest(canonicalUrl).apply {
                        addOption("--no-playlist")
                        addOption("--no-warnings")
                        addOption("--no-check-formats")
                        addOption("--no-call-home")
                        addOption("--skip-download")
                        addOption("--dump-single-json")
                        addOption("--extractor-args", "youtube:skip=dash,hls,translated_subs")
                        addOption("--socket-timeout", "15")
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

                    return@withContext Result.success(
                        VideoMetadata(
                            videoId = videoId,
                            canonicalUrl = canonicalUrl,
                            title = title,
                            channelName = uploader,
                            thumbnailUrl = thumbnail,
                            durationSeconds = durationSec,
                            heatmap = parseHeatmap(json)
                        )
                    )
                } catch (e: Exception) {
                    lastError = e
                    val rawMsg = e.stackTraceToString()
                    if (attempt == 0 && ErrorClassifier.isCorruptedRuntime(rawMsg)) {
                        ErrorLogStore.append(context, "AUTO_REPAIR", "Detected EOFError/zipimport corruption. Repairing yt-dlp and retrying...")
                        val repair = repairYtDlpRuntime(context)
                        if (repair.isSuccess) continue
                    }
                    ErrorLogStore.append(context, "FETCH_INFO", rawMsg)
                    break
                }
            }
            Result.failure(lastError ?: IOException("Failed to fetch video metadata."))
        }

    suspend fun fetchQuickPreview(rawUrl: String): VideoMetadata? = withContext(Dispatchers.IO) {
        val videoId = YouTubeUrlValidator.extractVideoId(rawUrl) ?: return@withContext null
        val canonicalUrl = YouTubeUrlValidator.toCanonicalUrl(rawUrl) ?: return@withContext null
        try {
            val encoded = java.net.URLEncoder.encode(canonicalUrl, "UTF-8")
            val conn = (java.net.URL("https://www.youtube.com/oembed?url=$encoded&format=json")
                .openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
            }
            if (conn.responseCode != 200) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            VideoMetadata(
                videoId = videoId,
                canonicalUrl = canonicalUrl,
                title = json.optString("title").ifBlank { "YouTube Video ($videoId)" },
                channelName = json.optString("author_name").ifBlank { "YouTube" },
                thumbnailUrl = json.optString("thumbnail_url").ifBlank {
                    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                },
                durationSeconds = 0L,
                heatmap = emptyList()
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Fetches cached YouTube SRT captions text (if available) for low-token AI viral scoring.
     */
    suspend fun fetchCaptionsRaw(context: Context, metadata: VideoMetadata): String? =
        withContext(Dispatchers.IO) {
            val initRes = ensureInitialized(context)
            if (initRes.isFailure) return@withContext null
            val file = ensureSubtitlesCached(context, metadata) { _, _, _, _ -> } ?: return@withContext null
            try {
                file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }

    /**
     * Downloads a lightweight audio-only stream and computes per-second RMS loudness energy
     * locally using FFmpeg (0 API tokens). Used as a fallback when YouTube provides no heatmap.
     */
    suspend fun analyzeAudioEnergyFallback(
        context: Context,
        metadata: VideoMetadata
    ): Result<List<ReplayRanker.HeatmapPoint>> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) {
            return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("Init failed"))
        }
        val audioDir = File(StorageHelper.getTempDir(context), "energy_${metadata.videoId}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            val outTemplate = File(audioDir, "audio.%(ext)s").absolutePath
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--no-part")
                addOption("--no-check-certificates")
                addOption("--concurrent-fragments", "4")
                addOption("--extractor-args", "youtube:skip=translated_subs")
                addOption("--socket-timeout", "15")
                addOption("-f", "worstaudio[ext=m4a]/worstaudio/ba[abr<=64]/ba")
                addOption("-o", outTemplate)
            }
            YoutubeDL.getInstance().execute(request)
            val audioFile = audioDir.listFiles()
                ?.firstOrNull { it.isFile && it.length() > 0L }
                ?: return@withContext Result.failure(IOException("No audio stream downloaded for energy analysis."))

            val ffmpegBinary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            if (!ffmpegBinary.exists()) {
                return@withContext Result.failure(IOException("Bundled FFmpeg binary not found."))
            }

            val cmd = listOf(
                ffmpegBinary.absolutePath,
                "-hide_banner",
                "-nostats",
                "-i", audioFile.absolutePath,
                "-vn",
                "-af", "aresample=8000,asetnsamples=n=8000:p=0,astats=metadata=1:reset=1,ametadata=print:key=lavfi.astats.Overall.RMS_level:file=-",
                "-f", "null",
                "-"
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
            val process = pb.start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()

            val points = AudioEnergyAnalyzer.parseRmsMetadata(output, metadata.durationSeconds)
            if (points.isEmpty()) {
                Result.failure(IOException("Audio energy analysis returned no loudness samples."))
            } else {
                Result.success(points)
            }
        } catch (e: Exception) {
            ErrorLogStore.append(context, "AUDIO_ENERGY", e.message.orEmpty())
            Result.failure(e)
        } finally {
            audioDir.deleteRecursively()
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

    private fun formatSelector(maxHeight: Int): String {
        return "bv*[height<=$maxHeight][vcodec^=avc1]+ba[acodec^=mp4a]/" +
            "bv*[height<=$maxHeight][ext=mp4]+ba[ext=m4a]/" +
            "b[height<=$maxHeight][ext=mp4]/b[height<=$maxHeight]/b"
    }

    private fun parseSpeed(line: String): String? {
        return speedRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun ensureSubtitlesCached(
        context: Context,
        metadata: VideoMetadata,
        onProgress: (percent: Int, etaSeconds: Long?, speedText: String?, stageText: String) -> Unit
    ): File? {
        cachedSubtitleFile?.let { (id, file) ->
            if (id == metadata.videoId && file.exists() && file.length() > 0L) return file
        }
        return try {
            onProgress(3, null, null, "Fetching captions...")
            val subDir = File(StorageHelper.getTempDir(context), "subs_${metadata.videoId}").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--skip-download")
                addOption("--write-auto-sub")
                addOption("--write-sub")
                addOption("--sub-lang", "en.*,en")
                addOption("--sub-format", "srt")
                addOption("--convert-subs", "srt")
                addOption("--socket-timeout", "15")
                addOption("-o", File(subDir, "captions.%(ext)s").absolutePath)
            }
            YoutubeDL.getInstance().execute(request, processId = ACTIVE_PROCESS_ID)
            val srtFile = subDir.listFiles()
                ?.firstOrNull { it.isFile && it.extension.equals("srt", ignoreCase = true) && it.length() > 0L }
            if (srtFile != null) {
                cachedSubtitleFile = metadata.videoId to srtFile
            }
            srtFile
        } catch (e: Exception) {
            ErrorLogStore.append(context, "SUBTITLES", "Skipping captions: ${e.message}")
            null
        }
    }

    private fun resolveDirectStreams(
        context: Context,
        metadata: VideoMetadata,
        resolution: ResolutionOption
    ): CachedStreamUrls? {
        val cacheKey = "${metadata.videoId}_${resolution.maxHeight}"
        val now = System.currentTimeMillis()
        streamCache?.let { cached ->
            if (cached.key == cacheKey && (now - cached.fetchedAtMs) < STREAM_CACHE_TTL_MS) {
                return cached
            }
        }
        return try {
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--no-check-certificates")
                addOption("--extractor-args", "youtube:skip=translated_subs")
                addOption("-f", formatSelector(resolution.maxHeight))
                addOption("-g")
                addOption("--socket-timeout", "15")
            }
            val response = YoutubeDL.getInstance().execute(request, processId = ACTIVE_PROCESS_ID)
            val urls = response.out.orEmpty().lines().map { it.trim() }.filter { it.startsWith("http") }
            if (urls.isNotEmpty()) {
                val entry = CachedStreamUrls(
                    key = cacheKey,
                    videoUrl = urls[0],
                    audioUrl = urls.getOrNull(1),
                    fetchedAtMs = now
                )
                streamCache = entry
                entry
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun ensureFullSourceCached(
        context: Context,
        metadata: VideoMetadata,
        resolution: ResolutionOption,
        onProgress: (percent: Int, etaSeconds: Long?, speedText: String?, stageText: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val cacheKey = "${metadata.videoId}_${resolution.maxHeight}"
        cachedSourceVideo?.let { (key, file) ->
            if (key == cacheKey && file.exists() && file.length() > 0L) {
                return@withContext Result.success(file)
            }
        }

        val cacheDir = File(StorageHelper.getTempDir(context), "source_$cacheKey").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val outTemplate = File(cacheDir, "full_source.%(ext)s").absolutePath
        try {
            onProgress(2, null, null, "Downloading source once (${resolution.label})...")
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--no-part")
                addOption("--no-check-certificates")
                addOption("--newline")
                addOption("--concurrent-fragments", "4")
                addOption("--http-chunk-size", "10M")
                addOption("--extractor-args", "youtube:skip=translated_subs")
                addOption("--socket-timeout", "20")
                addOption("--retries", "3")
                addOption("--fragment-retries", "3")
                addOption("-f", formatSelector(resolution.maxHeight))
                addOption("--merge-output-format", "mp4")
                addOption("-o", outTemplate)
            }
            YoutubeDL.getInstance().execute(
                request = request,
                processId = ACTIVE_PROCESS_ID
            ) { progress, etaInSeconds, line ->
                val rawPct = progress.toInt().coerceIn(0, 100)
                val speed = parseSpeed(line)
                val stage = if (line.contains("Merging", ignoreCase = true)) {
                    "Merging source video & audio..."
                } else {
                    "Downloading source once ($rawPct%)..."
                }
                onProgress((rawPct * 60) / 100, etaInSeconds.takeIf { it > 0L }, speed, stage)
            }
            val downloaded = cacheDir.listFiles()
                ?.filter { it.isFile && it.length() > 0L }
                ?.maxByOrNull { it.lastModified() }
                ?: return@withContext Result.failure(IOException("Source video download produced no file."))
            cachedSourceVideo = cacheKey to downloaded
            Result.success(downloaded)
        } catch (e: Exception) {
            cacheDir.deleteRecursively()
            Result.failure(e)
        }
    }

    suspend fun downloadClipItem(
        context: Context,
        metadata: VideoMetadata,
        item: ClipQueueItem,
        strategy: DownloadMode,
        onProgress: (percent: Int, etaSeconds: Long?, speedText: String?, stageText: String) -> Unit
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
            item.aspectRatio.isVerticalCrop,
            item.resolution.maxHeight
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

        val isCrop = item.aspectRatio.isVerticalCrop
        val clipDuration = (item.endSeconds - item.startSeconds).coerceAtLeast(1L)

        var lastError: Exception? = null
        for (attempt in 0..1) {
            try {
                val trimmedSrtFile: File? = if (item.includeCaptions) {
                    val fullSrt = ensureSubtitlesCached(context, metadata, onProgress)
                    if (fullSrt != null) {
                        val trimmed = SrtHelper.trimSrt(
                            fullSrt.readText(Charsets.UTF_8),
                            item.startSeconds,
                            item.endSeconds
                        )
                        if (trimmed.isNotBlank()) {
                            File(clipTempDir, "clip.srt").apply { writeText(trimmed, Charsets.UTF_8) }
                        } else null
                    } else null
                } else null

                val rawFile: File = if (strategy == DownloadMode.DOWNLOAD_ONCE) {
                    val sourceRes = ensureFullSourceCached(context, metadata, item.resolution, onProgress)
                    val sourceFile = sourceRes.getOrElse { throw it }
                    val localCut = File(clipTempDir, "local_cut.mp4")
                    onProgress(65, null, null, "Cutting clip locally (fast)...")
                    val cutRes = runFastStreamCopyCut(context, sourceFile, localCut, item.startSeconds, clipDuration)
                    if (cutRes.isFailure) throw cutRes.exceptionOrNull() ?: IOException("Local cut failed.")
                    localCut
                } else {
                    onProgress(5, null, null, "Resolving cached stream link...")
                    val cachedUrls = resolveDirectStreams(context, metadata, item.resolution)
                    val fastCutFile = File(clipTempDir, "stream_cut.mp4")
                    val usedFastStream = if (cachedUrls != null) {
                        onProgress(20, null, null, "Downloading clip (stream cache)...")
                        val streamRes = runRemoteStreamCut(
                            context = context,
                            videoUrl = cachedUrls.videoUrl,
                            audioUrl = cachedUrls.audioUrl,
                            outputFile = fastCutFile,
                            startSeconds = item.startSeconds,
                            durationSeconds = clipDuration
                        )
                        streamRes.isSuccess && fastCutFile.exists() && fastCutFile.length() > 0L
                    } else false

                    if (usedFastStream) {
                        fastCutFile
                    } else {
                        val rawTemplate = File(clipTempDir, "raw_segment.%(ext)s").absolutePath
                        val sectionArg = TimeUtils.toDownloadSectionArg(item.startSeconds, item.endSeconds)
                        val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                            addOption("--no-playlist")
                            addOption("--no-mtime")
                            addOption("--no-part")
                            addOption("--no-check-certificates")
                            addOption("--newline")
                            addOption("--concurrent-fragments", "4")
                            addOption("--http-chunk-size", "10M")
                            addOption("--extractor-args", "youtube:skip=translated_subs")
                            addOption("--socket-timeout", "20")
                            addOption("--retries", "3")
                            addOption("--fragment-retries", "3")
                            addOption("-f", formatSelector(item.resolution.maxHeight))
                            addOption("--merge-output-format", "mp4")
                            addOption("--download-sections", sectionArg)
                            addOption("-o", rawTemplate)
                        }

                        YoutubeDL.getInstance().execute(
                            request = request,
                            processId = ACTIVE_PROCESS_ID
                        ) { progress, etaInSeconds, line ->
                            val rawPct = progress.toInt().coerceIn(0, 100)
                            val scaledPct = if (isCrop || trimmedSrtFile != null) (rawPct * 70) / 100 else (rawPct * 95) / 100
                            val speed = parseSpeed(line)
                            val stage = when {
                                line.contains("Merging", ignoreCase = true) ||
                                    line.contains("ffmpeg", ignoreCase = true) -> "Trimming & merging audio..."
                                rawPct > 0 -> "Downloading segment ($rawPct%)..."
                                else -> "Downloading segment..."
                            }
                            onProgress(scaledPct, etaInSeconds.takeIf { it > 0L }, speed, stage)
                        }

                        clipTempDir.listFiles()
                            ?.filter { it.isFile && it.extension.equals("mp4", true) && it.length() > 0L }
                            ?.maxByOrNull { it.lastModified() }
                            ?: clipTempDir.listFiles()
                                ?.filter { it.isFile && !it.extension.equals("srt", true) && it.length() > 0L }
                                ?.maxByOrNull { it.lastModified() }
                            ?: throw IllegalStateException("yt-dlp finished, but no video file was produced.")
                    }
                }

                val fileToPublish = if (isCrop || trimmedSrtFile != null) {
                    val stageMsg = when {
                        isCrop && trimmedSrtFile != null -> "Cropping 9:16 + burning captions..."
                        isCrop -> "Cropping 9:16 (${item.resolution.label})..."
                        else -> "Burning captions..."
                    }
                    onProgress(76, null, null, stageMsg)
                    val processedFile = File(clipTempDir, "processed.mp4")
                    val procRes = runVideoTransform(
                        context = context,
                        inputFile = rawFile,
                        outputFile = processedFile,
                        isVerticalCrop = isCrop,
                        resolution = item.resolution,
                        cropPosition = item.cropPosition,
                        srtFile = trimmedSrtFile
                    )
                    if (procRes.isSuccess) {
                        processedFile
                    } else if (!isCrop && trimmedSrtFile != null) {
                        ErrorLogStore.append(context, "CAPTIONS_SKIPPED", procRes.exceptionOrNull()?.message.orEmpty())
                        rawFile
                    } else {
                        throw procRes.exceptionOrNull() ?: IOException("Video processing failed.")
                    }
                } else {
                    rawFile
                }

                onProgress(98, null, null, "Saving to Downloads/FunkyClip...")
                val saved = MediaStorePublisher.publishToDownloads(context, fileToPublish, item.fileName)
                clipTempDir.deleteRecursively()
                return@withContext Result.success(saved)
            } catch (e: Exception) {
                lastError = e
                val rawMsg = e.stackTraceToString()
                if (attempt == 0 && ErrorClassifier.isCorruptedRuntime(rawMsg)) {
                    onProgress(0, null, null, "Repairing yt-dlp engine...")
                    val repair = repairYtDlpRuntime(context)
                    if (repair.isSuccess) continue
                }
                clipTempDir.deleteRecursively()
                ErrorLogStore.append(context, "DOWNLOAD_CLIP_${item.number}", rawMsg)
                break
            }
        }
        clipTempDir.deleteRecursively()
        Result.failure(lastError ?: IOException("Download failed."))
    }

    private fun runFastStreamCopyCut(
        context: Context,
        inputFile: File,
        outputFile: File,
        startSeconds: Long,
        durationSeconds: Long
    ): Result<File> {
        val cmd = listOf(
            "-y",
            "-ss", startSeconds.toString(),
            "-i", inputFile.absolutePath,
            "-t", durationSeconds.toString(),
            "-c", "copy",
            "-avoid_negative_ts", "make_zero",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        return runFfmpeg(context, cmd, outputFile, "Stream-copy cut")
    }

    private fun runRemoteStreamCut(
        context: Context,
        videoUrl: String,
        audioUrl: String?,
        outputFile: File,
        startSeconds: Long,
        durationSeconds: Long
    ): Result<File> {
        val cmd = mutableListOf(
            "-y",
            "-reconnect", "1",
            "-reconnect_streamed", "1",
            "-reconnect_delay_max", "5",
            "-ss", startSeconds.toString(),
            "-i", videoUrl
        )
        if (!audioUrl.isNullOrBlank()) {
            cmd.addAll(
                listOf(
                    "-reconnect", "1",
                    "-reconnect_streamed", "1",
                    "-reconnect_delay_max", "5",
                    "-ss", startSeconds.toString(),
                    "-i", audioUrl
                )
            )
        }
        cmd.addAll(
            listOf(
                "-t", durationSeconds.toString(),
                "-c", "copy",
                "-avoid_negative_ts", "make_zero",
                "-movflags", "+faststart",
                outputFile.absolutePath
            )
        )
        return runFfmpeg(context, cmd, outputFile, "Remote stream-copy cut")
    }

    private fun runVideoTransform(
        context: Context,
        inputFile: File,
        outputFile: File,
        isVerticalCrop: Boolean,
        resolution: ResolutionOption,
        cropPosition: Float,
        srtFile: File?
    ): Result<File> {
        val filters = mutableListOf<String>()
        if (isVerticalCrop) {
            val pan = String.format(Locale.US, "%.3f", cropPosition.coerceIn(0f, 1f))
            val w = resolution.verticalWidth
            val h = resolution.verticalHeight
            filters.add("crop=min(iw\\,ih*9/16):min(ih\\,iw*16/9):(iw-ow)*$pan:(ih-oh)/2")
            filters.add("scale=$w:$h:force_original_aspect_ratio=decrease")
            filters.add("pad=$w:$h:(ow-iw)/2:(oh-ih)/2")
        }
        if (srtFile != null && srtFile.exists() && srtFile.length() > 0L) {
            val escapedPath = srtFile.absolutePath.replace(":", "\\:").replace("'", "\\'")
            filters.add(
                "subtitles='$escapedPath':force_style='Fontsize=18,PrimaryColour=&H00FFFFFF,OutlineColour=&H00000000,BorderStyle=1,Outline=2,Alignment=2,MarginV=36'"
            )
        }
        val vf = filters.joinToString(",")

        val hwCmd = listOf(
            "-y",
            "-i", inputFile.absolutePath,
            "-vf", vf,
            "-c:v", "h264_mediacodec",
            "-b:v", if (resolution == ResolutionOption.P1080) "5M" else "2500k",
            "-c:a", "copy",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        val hwResult = runFfmpeg(context, hwCmd, outputFile, "Hardware encode")
        if (hwResult.isSuccess) return hwResult

        val swCmd = listOf(
            "-y",
            "-i", inputFile.absolutePath,
            "-vf", vf,
            "-c:v", "libx264",
            "-preset", "ultrafast",
            "-crf", "24",
            "-c:a", "copy",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        return runFfmpeg(context, swCmd, outputFile, "Software x264 encode")
    }

    private fun runFfmpeg(
        context: Context,
        args: List<String>,
        outputFile: File,
        label: String
    ): Result<File> {
        val ffmpegBinary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBinary.exists()) {
            return Result.failure(
                IOException("Bundled FFmpeg binary not found at ${ffmpegBinary.absolutePath}.")
            )
        }
        val cmd = listOf(ffmpegBinary.absolutePath) + args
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
                Result.failure(IOException("$label failed (exit $exitCode): $errText"))
            }
        } catch (e: Exception) {
            activeFfmpegProcess = null
            Result.failure(e)
        }
    }


    /**
     * Pulls top YouTube comments (0 AI tokens) and mines viewer-mentioned timestamps
     * (e.g. "4:12", "12:30") weighted by likes. Gracefully returns empty if comments are blocked.
     */
    suspend fun fetchCommentMoments(
        context: Context,
        metadata: VideoMetadata
    ): List<com.funkyclip.app.core.CommentTimestampMiner.MinedMoment> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) return@withContext emptyList()
        try {
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--no-check-formats")
                addOption("--skip-download")
                addOption("--dump-single-json")
                addOption("--write-comments")
                addOption("--extractor-args", "youtube:comment_sort=top;max_comments=50,50,0,0")
                addOption("--socket-timeout", "18")
            }
            val response = YoutubeDL.getInstance().execute(request)
            val rawOut = response.out.orEmpty().trim()
            val jsonStart = rawOut.indexOf('{')
            if (jsonStart < 0) return@withContext emptyList()
            val json = JSONObject(rawOut.substring(jsonStart))
            val commentsArr = json.optJSONArray("comments") ?: return@withContext emptyList()
            val entries = mutableListOf<com.funkyclip.app.core.CommentTimestampMiner.CommentEntry>()
            for (i in 0 until commentsArr.length()) {
                val obj = commentsArr.optJSONObject(i) ?: continue
                val text = obj.optString("text")
                val likes = obj.optLong("like_count", 0L)
                if (text.isNotBlank()) {
                    entries.add(com.funkyclip.app.core.CommentTimestampMiner.CommentEntry(text, likes))
                }
            }
            com.funkyclip.app.core.CommentTimestampMiner.mineMoments(entries, metadata.durationSeconds)
        } catch (e: Exception) {
            ErrorLogStore.append(context, "COMMENT_MINE", "Skipping comments: ${e.message}")
            emptyList()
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
