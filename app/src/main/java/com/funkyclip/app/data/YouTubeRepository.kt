package com.funkyclip.app.data

import android.content.Context
import com.funkyclip.app.core.AiProviderStore
import com.funkyclip.app.core.AudioEnergyAnalyzer
import com.funkyclip.app.core.CaptionLanguage
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.CommentTimestampMiner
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

object YouTubeRepository {

    const val ACTIVE_PROCESS_ID = "funkyclip_active_download"
    private const val STREAM_CACHE_TTL_MS = 30L * 60L * 1000L
    private const val SHORT_VIDEO_THRESHOLD_SECONDS = 20L * 60L

    /**
     * Ordered yt-dlp YouTube extractor profiles.
     * When YouTube returns HTTP 403 / access denied / format errors on one player client
     * (commonly the default ANDROID client passed to ffmpeg), downloads retry with the next profile.
     */
    private val CLIENT_PROFILES = listOf(
        "default" to "youtube:skip=translated_subs",
        "default_web_embedded" to "youtube:skip=translated_subs;player_client=default,web_embedded"
        
    )

    private data class CachedStreamUrls(
        val key: String,
        val videoUrl: String,
        val audioUrl: String?,
        val videoHeaders: Map<String, String>,
        val audioHeaders: Map<String, String>,
        val profileLabel: String,
        val fetchedAtMs: Long
    )

    private val speedRegex = Regex("at\\s+([0-9.]+\\s*[KMG]?i?B/s)", RegexOption.IGNORE_CASE)

    private val initMutex = Mutex()
    @Volatile private var isInitialized = false
    @Volatile private var initError: String? = null
    @Volatile private var activeFfmpegProcess: Process? = null
    @Volatile private var streamCache: CachedStreamUrls? = null
    @Volatile private var cachedSourceVideo: Pair<String, File>? = null
    @Volatile private var cachedSubtitleFile: Pair<String, File>? = null
    @Volatile private var cachedMetadata: Pair<String, VideoMetadata>? = null
    @Volatile private var cachedComments: Pair<String, List<CommentTimestampMiner.MinedMoment>>? = null
    @Volatile private var cachedAudioEnergy: Pair<String, List<ReplayRanker.HeatmapPoint>>? = null

    fun resolveStrategy(mode: DownloadMode, metadata: VideoMetadata, clipCount: Int): DownloadMode {
        return when (mode) {
            DownloadMode.STREAM_CACHE -> DownloadMode.STREAM_CACHE
            DownloadMode.DOWNLOAD_ONCE -> DownloadMode.DOWNLOAD_ONCE
            DownloadMode.AUTO -> {
                if (metadata.durationSeconds in 1L..SHORT_VIDEO_THRESHOLD_SECONDS && clipCount >= 3) {
                    DownloadMode.DOWNLOAD_ONCE
                } else DownloadMode.STREAM_CACHE
            }
        }
    }

    fun clearSessionCache(deleteFiles: Boolean = true) {
        if (deleteFiles) {
            try { cachedSourceVideo?.second?.takeIf { it.exists() }?.delete() } catch (_: Exception) {}
            try { cachedSubtitleFile?.second?.takeIf { it.exists() }?.delete() } catch (_: Exception) {}
        }
        streamCache = null
        cachedSourceVideo = null
        cachedSubtitleFile = null
        cachedMetadata = null
        cachedComments = null
        cachedAudioEnergy = null
    }

        private fun findSupportLib(appCtx: Context): File? { val candidates = listOf(File(appCtx.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib/libandroid-support.so"), File(appCtx.filesDir, "youtubedl-android/packages/python/usr/lib/libandroid-support.so"), File(appCtx.applicationInfo.nativeLibraryDir, "libandroid-support.so")); candidates.firstOrNull { it.exists() }?.let { return it }; val pythonRoots = listOf(File(appCtx.noBackupFilesDir, "youtubedl-android/packages/python"), File(appCtx.filesDir, "youtubedl-android/packages/python")); for (root in pythonRoots) { if (root.exists()) { val found = root.walkTopDown().maxDepth(5).firstOrNull { it.isFile && it.name == "libandroid-support.so" }; if (found != null) return found } }; return null }
    private fun hasRequiredRuntimeLibs(appCtx: Context): Boolean = findSupportLib(appCtx) != null
    private fun clearRuntimeState(appCtx: Context) { val targets = listOf(File(appCtx.noBackupFilesDir, "youtubedl-android"), File(appCtx.filesDir, "youtubedl-android")); val cleared = targets.map { dir -> if (dir.exists()) "${dir.absolutePath} (deleted=${dir.deleteRecursively()})" else "${dir.absolutePath} (missing)" }; val prefsCleared = appCtx.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE).edit().clear().commit(); ErrorLogStore.append(appCtx, "RUNTIME_CLEAR", "Cleared runtime state: ${cleared.joinToString(", ")}; prefsCleared=$prefsCleared") }
    
    private fun isStreamBlockedOr403(rawMessage: String): Boolean {
        val lower = rawMessage.lowercase()
        return lower.contains("http error 403") ||
            lower.contains("403 forbidden") ||
            lower.contains("server returned 403") ||
            lower.contains("access denied") ||
            lower.contains("ffmpeg exited with code 8") ||
            lower.contains("requested format is not available") ||
            lower.contains("nsig extraction") ||
            lower.contains("player response") ||
            lower.contains("unable to extract") ||
            lower.contains("sign in to confirm")
    }

    private fun isRuntimeLinkError(rawMessage: String): Boolean {
        return ErrorClassifier.isCorruptedRuntime(rawMessage) ||
            rawMessage.contains("libandroid-support.so", ignoreCase = true) ||
            rawMessage.contains("CANNOT LINK EXECUTABLE", ignoreCase = true)
    }

    suspend fun ensureInitialized(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (isInitialized) return@withContext Result.success(Unit); initMutex.withLock { if (isInitialized) return@withContext Result.success(Unit); try { YoutubeDL.getInstance().init(appCtx); FFmpeg.getInstance().init(appCtx); if (findSupportLib(appCtx) == null) { ErrorLogStore.append(appCtx, "INIT_WARN", "libandroid-support.so not found in standard paths after init (nativeLibraryDir=${appCtx.applicationInfo.nativeLibraryDir}); continuing anyway.") }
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
    private fun resetSingletonInitializedFlag(target: Any, label: String): String = try { val field = target.javaClass.getDeclaredField("initialized"); field.isAccessible = true; val prev = field.getBoolean(target); field.setBoolean(target, false); "$label.initialized:$prev->false" } catch (e: Exception) { "$label.initialized reset failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}" }; private fun resetRuntimeSingletons(appCtx: Context) { val ytRes = resetSingletonInitializedFlag(YoutubeDL.getInstance(), "YoutubeDL"); val ffRes = resetSingletonInitializedFlag(FFmpeg.getInstance(), "FFmpeg"); ErrorLogStore.append(appCtx, "RUNTIME_RESET", "$ytRes; $ffRes") }
    suspend fun repairYtDlpRuntime(context: Context): Result<String> = withContext(Dispatchers.IO) {
        initMutex.withLock {
            try {
                val appCtx = context.applicationContext
                clearRuntimeState(appCtx)
                isInitialized = false; resetRuntimeSingletons(appCtx)
                streamCache = null
                YoutubeDL.getInstance().init(appCtx)
                FFmpeg.getInstance().init(appCtx)
                if (findSupportLib(appCtx) == null) { ErrorLogStore.append(appCtx, "REPAIR_YTDLP_WARN", "libandroid-support.so not found in standard paths after clean re-extraction (nativeLibraryDir=${appCtx.applicationInfo.nativeLibraryDir}); continuing anyway.") }
                isInitialized = true
                initError = null
                val version = getInstalledVersion(appCtx)
                ErrorLogStore.append(appCtx, "REPAIR_YTDLP", "Re-extracted clean Python + yt-dlp runtime ($version).")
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
        if (initRes.isFailure) return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("Init failed"))
        try {
            var usedChannel = "NIGHTLY"; val status = try { YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.NIGHTLY) } catch (nightlyErr: Exception) { ErrorLogStore.append(context, "UPDATE_YTDLP", "NIGHTLY failed: ${nightlyErr.message.orEmpty()}; falling back to STABLE"); usedChannel = "STABLE"; YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE) }
            streamCache = null
            PrefsStore.saveYtDlpUpdatedNow(context)
            val version = getInstalledVersion(context)
            ErrorLogStore.append(context, "UPDATE_YTDLP", "channel=$usedChannel, status=${status?.name ?: "NULL"}, version=$version"); val message = when (status) {
                YoutubeDL.UpdateStatus.DONE -> "Updated yt-dlp to $version"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Already up to date ($version)"
                null -> "Update finished ($version)"
            }
            Result.success(message)
        } catch (e: Exception) {
            if (ErrorClassifier.isCorruptedRuntime(e.message.orEmpty())) repairYtDlpRuntime(context)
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

            cachedMetadata?.let { (id, meta) ->
                if (id == videoId && meta.durationSeconds > 0L) {
                    return@withContext Result.success(meta)
                }
            }

            val initRes = ensureInitialized(context)
            if (initRes.isFailure) {
                return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("Could not initialize yt-dlp."))
            }

            var lastError: Exception? = null
            var runtimeRepaired = false
            for (profileIdx in CLIENT_PROFILES.indices) {
                val (profileLabel, extractorArgs) = CLIENT_PROFILES[profileIdx]
                try {
                    val request = YoutubeDLRequest(canonicalUrl).apply {
                        addOption("--no-playlist")
                        addOption("--verbose")
                        addOption("--no-check-formats")
                        addOption("--no-call-home")
                        addOption("--skip-download")
                        addOption("--dump-single-json")
                        addOption("--extractor-args", extractorArgs)
                        if (profileIdx > 0) addOption("--no-cache-dir")
                        addOption("--socket-timeout", "15")
                    }
                    val response = YoutubeDL.getInstance().execute(request)
                    val rawOut = response.out.orEmpty().trim()
                    val jsonStart = rawOut.indexOf('{')
                    if (jsonStart < 0) {
                        throw IOException(response.err?.takeIf { it.isNotBlank() } ?: "yt-dlp returned empty metadata JSON.")
                    }

                    val json = JSONObject(rawOut.substring(jsonStart))
                    val durationSec = json.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
                    val title = json.optString("title").takeIf { it.isNotBlank() } ?: "YouTube Video ($videoId)"
                    val uploader = json.optString("uploader").ifBlank { json.optString("channel") }.ifBlank { "YouTube" }
                    val thumbnail = json.optString("thumbnail").takeIf { it.isNotBlank() }
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                    val meta = VideoMetadata(
                        videoId = videoId,
                        canonicalUrl = canonicalUrl,
                        title = title,
                        channelName = uploader,
                        thumbnailUrl = thumbnail,
                        durationSeconds = durationSec,
                        heatmap = parseHeatmap(json),
                        chapters = parseChapters(json)
                    )
                    cachedMetadata = videoId to meta
                    return@withContext Result.success(meta)
                } catch (e: Exception) {
                    if (lastError == null) lastError = e
                    val rawMsg = e.stackTraceToString()
                    if (!runtimeRepaired && isRuntimeLinkError(rawMsg)) {
                        runtimeRepaired = true
                        ErrorLogStore.append(context, "AUTO_REPAIR", "Detected runtime corruption. Repairing yt-dlp and retrying...")
                        if (repairYtDlpRuntime(context).isSuccess) continue
                    }
                    if (isStreamBlockedOr403(rawMsg) && profileIdx < CLIENT_PROFILES.lastIndex) {
                        ErrorLogStore.append(context, "FETCH_RETRY", "Client '$profileLabel' blocked; trying fallback client...")
                        continue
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
                thumbnailUrl = json.optString("thumbnail_url").ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
                durationSeconds = 0L,
                heatmap = emptyList()
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchCaptionsRaw(
        context: Context,
        metadata: VideoMetadata,
        language: CaptionLanguage = AiProviderStore.getCaptionLanguage(context)
    ): String? = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) return@withContext null
        val file = ensureSubtitlesCached(context, metadata, language) { _, _, _, _ -> } ?: return@withContext null
        try { file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    }

    suspend fun analyzeAudioEnergyFallback(
        context: Context,
        metadata: VideoMetadata
    ): Result<List<ReplayRanker.HeatmapPoint>> = withContext(Dispatchers.IO) {
        cachedAudioEnergy?.let { (id, pts) ->
            if (id == metadata.videoId && pts.isNotEmpty()) return@withContext Result.success(pts)
        }
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("Init failed"))
        val audioDir = File(StorageHelper.getTempDir(context), "energy_${metadata.videoId}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            val outTemplate = File(audioDir, "audio.%(ext)s").absolutePath
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--verbose")
                addOption("--no-part")
                addOption("--no-check-certificates")
                addOption("--concurrent-fragments", "3")
                addOption("--sleep-requests", "1")
                addOption("--extractor-args", "youtube:skip=translated_subs")
                addOption("--socket-timeout", "15")
                addOption("-f", "worstaudio[ext=m4a]/worstaudio/ba[abr<=64]/ba")
                addOption("-o", outTemplate)
            }
            YoutubeDL.getInstance().execute(request)
            val audioFile = audioDir.listFiles()?.firstOrNull { it.isFile && it.length() > 0L }
                ?: return@withContext Result.failure(IOException("No audio stream downloaded for energy analysis."))

            val ffmpegBinary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            if (!ffmpegBinary.exists()) return@withContext Result.failure(IOException("Bundled FFmpeg binary not found."))

            val cmd = listOf(
                ffmpegBinary.absolutePath,
                "-hide_banner", "-nostats",
                "-i", audioFile.absolutePath,
                "-vn",
                "-af", "aresample=8000,asetnsamples=n=8000:p=0,astats=metadata=1:reset=1,ametadata=print:key=lavfi.astats.Overall.RMS_level:file=-",
                "-f", "null", "-"
            )
            val libPaths = listOf(
                context.applicationInfo.nativeLibraryDir,
                File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
                File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath, File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib").absolutePath, File(context.filesDir, "youtubedl-android/packages/python/usr/lib").absolutePath
            ).filter { File(it).exists() }

            val pb = ProcessBuilder(cmd).apply {
                redirectErrorStream(true)
                val env = environment()
                val existingLd = env["LD_LIBRARY_PATH"].orEmpty()
                env["LD_LIBRARY_PATH"] = (libPaths + listOfNotNull(existingLd.takeIf { it.isNotBlank() })).joinToString(":")
            }
            val process = pb.start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()

            val points = AudioEnergyAnalyzer.parseRmsMetadata(output, metadata.durationSeconds)
            if (points.isEmpty()) Result.failure(IOException("Audio energy analysis returned no loudness samples."))
            else {
                cachedAudioEnergy = metadata.videoId to points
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
                points.add(ReplayRanker.HeatmapPoint(start, end, value.coerceIn(0.0, 1.0)))
            }
        }
        return points
    }

    private fun parseChapters(json: JSONObject): List<ChapterItem> {
        val arr = json.optJSONArray("chapters") ?: return emptyList()
        val list = mutableListOf<ChapterItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            val start = item.optDouble("start_time", -1.0).toLong()
            val end = item.optDouble("end_time", -1.0).toLong()
            if (title.isNotBlank() && start >= 0L && end > start) {
                list.add(ChapterItem(title, start, end))
            }
        }
        return list
    }

    private fun parseHeadersMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val map = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optString(key).trim()
            if (key.isNotBlank() && value.isNotBlank()) {
                map[key] = value
            }
        }
        return map
    }

    private fun appendFfmpegInputWithHeaders(cmd: MutableList<String>, url: String, headers: Map<String, String>, startSeconds: Long) {
        cmd.addAll(listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"))
        val uaEntry = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
        if (uaEntry != null) {
            cmd.addAll(listOf("-user_agent", uaEntry.value))
        }
        val otherHeaders = headers.entries
            .filter { !it.key.equals("User-Agent", ignoreCase = true) && !it.key.equals("Accept-Encoding", ignoreCase = true) }
            .joinToString("") { "${it.key}: ${it.value}\r\n" }
        if (otherHeaders.isNotBlank()) {
            cmd.addAll(listOf("-headers", otherHeaders))
        }
        cmd.addAll(listOf("-ss", startSeconds.toString(), "-i", url))
    }

    private fun formatSelector(maxHeight: Int): String {
        return "bv*[height<=$maxHeight][vcodec^=avc1]+ba[acodec^=mp4a]/" +
            "bv*[height<=$maxHeight][ext=mp4]+ba[ext=m4a]/" +
            "b[height<=$maxHeight][ext=mp4]/b[height<=$maxHeight]/b"
    }

    private fun parseSpeed(line: String): String? = speedRegex.find(line)?.groupValues?.getOrNull(1)?.trim()

    private fun ensureSubtitlesCached(
        context: Context,
        metadata: VideoMetadata,
        language: CaptionLanguage,
        onProgress: (percent: Int, etaSeconds: Long?, speedText: String?, stageText: String) -> Unit
    ): File? {
        val key = "${metadata.videoId}_${language.name}"
        cachedSubtitleFile?.let { (k, file) ->
            if (k == key && file.exists() && file.length() > 0L) return file
        }
        return try {
            onProgress(3, null, null, "Fetching captions (${language.label})...")
            val subDir = File(StorageHelper.getTempDir(context), "subs_$key").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--verbose")
                addOption("--extractor-args", "youtube:skip=translated_subs")
                addOption("--sleep-subtitles", "3")
                addOption("--sleep-requests", "1")
                addOption("--skip-download")
                addOption("--ignore-errors")
                addOption("--write-subs")
                addOption("--sub-lang", language.ytDlpArg)
                addOption("--sub-format", "srt")
                addOption("--convert-subs", "srt")
                addOption("--socket-timeout", "15")
                addOption("-o", File(subDir, "captions.%(ext)s").absolutePath)
            }
            try { YoutubeDL.getInstance().execute(request, processId = ACTIVE_PROCESS_ID) } catch (e: Exception) { ErrorLogStore.append(context, "SUBTITLES", "Manual captions skipped: ${e.message}") }
            var srtFile = subDir.listFiles()?.firstOrNull { it.isFile && (it.extension.equals("srt", ignoreCase = true) || it.extension.equals("vtt", ignoreCase = true)) && it.length() > 0L }
            if (srtFile == null) {
                onProgress(3, null, null, "Fetching auto captions (${language.label})...")
                val autoRequest = YoutubeDLRequest(metadata.canonicalUrl).apply {
                    addOption("--no-playlist")
                    addOption("--verbose")
                    addOption("--extractor-args", "youtube:skip=translated_subs")
                    addOption("--sleep-subtitles", "5")
                    addOption("--sleep-requests", "1")
                    addOption("--skip-download")
                    addOption("--ignore-errors")
                    addOption("--write-auto-subs")
                    addOption("--sub-langs", ".*-orig")
                    addOption("--sub-format", "srt")
                    addOption("--convert-subs", "srt")
                    addOption("--socket-timeout", "15")
                    addOption("-o", File(subDir, "captions.%(ext)s").absolutePath)
                }
                try { YoutubeDL.getInstance().execute(autoRequest, processId = ACTIVE_PROCESS_ID) } catch (e: Exception) { ErrorLogStore.append(context, "SUBTITLES", "Auto captions skipped: ${e.message}") }
                srtFile = subDir.listFiles()?.firstOrNull { it.isFile && (it.extension.equals("srt", ignoreCase = true) || it.extension.equals("vtt", ignoreCase = true)) && it.length() > 0L }
            }
            if (srtFile != null) cachedSubtitleFile = key to srtFile
            srtFile
        } catch (e: Exception) {
            ErrorLogStore.append(context, "SUBTITLES", "Skipping captions: ${e.message}")
            null
        }
    }

    /**
     * Resolves direct stream URLs along with the exact HTTP headers negotiated by yt-dlp
     * so FFmpeg sends the matching User-Agent/headers instead of getting HTTP 403 Forbidden.
     */
    private fun resolveDirectStreams(
        context: Context,
        metadata: VideoMetadata,
        resolution: ResolutionOption,
        profileLabel: String,
        extractorArgs: String,
        noCacheDir: Boolean
    ): CachedStreamUrls? {
        val cacheKey = "${metadata.videoId}_${resolution.maxHeight}"
        val now = System.currentTimeMillis()
        streamCache?.let { cached ->
            if (cached.key == cacheKey && cached.profileLabel == profileLabel && (now - cached.fetchedAtMs) < STREAM_CACHE_TTL_MS) {
                return cached
            }
        }
        return try {
            val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("--verbose")
                addOption("--no-check-certificates")
                addOption("--skip-download")
                addOption("--dump-single-json")
                addOption("--extractor-args", extractorArgs)
                if (noCacheDir) addOption("--no-cache-dir")
                addOption("-f", formatSelector(resolution.maxHeight))
                addOption("--socket-timeout", "18")
            }
            val response = YoutubeDL.getInstance().execute(request, processId = ACTIVE_PROCESS_ID)
            val rawOut = response.out.orEmpty().trim()
            val jsonStart = rawOut.indexOf('{')
            if (jsonStart < 0) return null
            val json = JSONObject(rawOut.substring(jsonStart))
            val fallbackHeaders = parseHeadersMap(json.optJSONObject("http_headers"))
            val reqFormats = json.optJSONArray("requested_formats")
            val entry = if (reqFormats != null && reqFormats.length() > 0) {
                val videoObj = reqFormats.optJSONObject(0)
                val audioObj = if (reqFormats.length() > 1) reqFormats.optJSONObject(1) else null
                val videoUrl = videoObj?.optString("url").orEmpty().trim()
                val audioUrl = audioObj?.optString("url").orEmpty().trim().takeIf { it.startsWith("http") }
                if (!videoUrl.startsWith("http")) return null
                CachedStreamUrls(
                    key = cacheKey,
                    videoUrl = videoUrl,
                    audioUrl = audioUrl,
                    videoHeaders = parseHeadersMap(videoObj?.optJSONObject("http_headers")).ifEmpty { fallbackHeaders },
                    audioHeaders = parseHeadersMap(audioObj?.optJSONObject("http_headers")).ifEmpty { fallbackHeaders },
                    profileLabel = profileLabel,
                    fetchedAtMs = now
                )
            } else {
                val singleUrl = json.optString("url").trim()
                if (!singleUrl.startsWith("http")) return null
                CachedStreamUrls(
                    key = cacheKey,
                    videoUrl = singleUrl,
                    audioUrl = null,
                    videoHeaders = fallbackHeaders,
                    audioHeaders = emptyMap(),
                    profileLabel = profileLabel,
                    fetchedAtMs = now
                )
            }
            streamCache = entry
            entry
        } catch (e: Exception) {
            ErrorLogStore.append(context, "STREAM_RESOLVE", "Client '$profileLabel' resolve failed: ${e.message}")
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
            if (key == cacheKey && file.exists() && file.length() > 0L) return@withContext Result.success(file)
        }
        val cacheDir = File(StorageHelper.getTempDir(context), "source_$cacheKey").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val outTemplate = File(cacheDir, "full_source.%(ext)s").absolutePath
        var lastError: Exception? = null
        for (profileIdx in CLIENT_PROFILES.indices) {
            val (profileLabel, extractorArgs) = CLIENT_PROFILES[profileIdx]
            try {
                onProgress(2, null, null, if (profileIdx == 0) "Downloading source once (${resolution.label})..." else "Retrying source ($profileLabel)...")
                val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                    addOption("--no-playlist")
                    addOption("--verbose")
                    addOption("--no-mtime")
                    addOption("--no-part")
                    addOption("--no-check-certificates")
                    addOption("--newline")
                    addOption("--concurrent-fragments", "3")
                    addOption("--sleep-requests", "1")
                    addOption("--http-chunk-size", "10M")
                    addOption("--extractor-args", extractorArgs)
                    if (profileIdx > 0) addOption("--no-cache-dir")
                    addOption("--socket-timeout", "20")
                    addOption("--retries", "3")
                    addOption("--fragment-retries", "3")
                    addOption("-f", formatSelector(resolution.maxHeight))
                    addOption("--merge-output-format", "mp4")
                    addOption("-o", outTemplate)
                }
                YoutubeDL.getInstance().execute(request = request, processId = ACTIVE_PROCESS_ID) { progress, etaInSeconds, line ->
                    val rawPct = progress.toInt().coerceIn(0, 100)
                    val speed = parseSpeed(line)
                    val stage = if (line.contains("Merging", ignoreCase = true)) "Merging source video & audio..." else "Downloading source once ($rawPct%)..."
                    onProgress((rawPct * 60) / 100, etaInSeconds.takeIf { it > 0L }, speed, stage)
                }
                val downloaded = cacheDir.listFiles()?.filter { it.isFile && it.length() > 0L }?.maxByOrNull { it.lastModified() }
                    ?: return@withContext Result.failure(IOException("Source video download produced no file."))
                cachedSourceVideo = cacheKey to downloaded
                return@withContext Result.success(downloaded)
            } catch (e: Exception) {
                if (lastError == null) lastError = e
                val rawMsg = e.stackTraceToString()
                if (isStreamBlockedOr403(rawMsg) && profileIdx < CLIENT_PROFILES.lastIndex) {
                    ErrorLogStore.append(context, "SOURCE_RETRY", "Client '$profileLabel' returned 403/format error; trying fallback client...")
                    cacheDir.listFiles()?.forEach { it.delete() }
                    continue
                }
                break
            }
        }
        cacheDir.deleteRecursively()
        Result.failure(lastError ?: IOException("Source video download failed."))
    }

    suspend fun downloadClipItem(
        context: Context,
        metadata: VideoMetadata,
        item: ClipQueueItem,
        strategy: DownloadMode,
        onProgress: (percent: Int, etaSeconds: Long?, speedText: String?, stageText: String) -> Unit
    ): Result<SavedClipResult> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(context)
        if (initRes.isFailure) return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("Could not initialize yt-dlp."))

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
                IllegalStateException("Low storage: ${StorageHelper.formatBytes(availableBytes)} free.")
            )
        }

        val activeCropMode = PrefsStore.getCropMode(context); val isCrop = item.aspectRatio.isVerticalCrop || activeCropMode != CropMode.ORIGINAL; val effectiveResolution = if (PrefsStore.isPrefer1080p(context)) ResolutionOption.P1080 else item.resolution
        val clipDuration = (item.endSeconds - item.startSeconds).coerceAtLeast(1L)
        val lang = AiProviderStore.getCaptionLanguage(context); val updateRes = updateYtDlp(context); ErrorLogStore.append(context, "YTDLP_VERSION", "Using yt-dlp version: ${getInstalledVersion(context)} (${updateRes.getOrElse { "update failed: ${it.message}" }})")

        var lastError: Exception? = null
        var runtimeRepaired = false
        for (profileIdx in CLIENT_PROFILES.indices) {
            val (profileLabel, extractorArgs) = CLIENT_PROFILES[profileIdx]
            try {
                clipTempDir.listFiles()?.filter { !it.extension.equals("srt", true) }?.forEach { it.delete() }

                val trimmedSrtFile: File? = if (item.includeCaptions) {
                    val existingSrt = File(clipTempDir, "clip.srt").takeIf { it.exists() && it.length() > 0L }
                    if (existingSrt != null) existingSrt else {
                        val fullSrt = ensureSubtitlesCached(context, metadata, lang, onProgress)
                        if (fullSrt != null) {
                            val trimmed = SrtHelper.trimSrt(fullSrt.readText(Charsets.UTF_8), item.startSeconds, item.endSeconds)
                            if (trimmed.isNotBlank()) File(clipTempDir, "clip.srt").apply { writeText(trimmed, Charsets.UTF_8) } else null
                        } else null
                    }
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
                    onProgress(5, null, null, if (profileIdx == 0) "Resolving stream link..." else "Trying fallback client ($profileLabel)...")
                    val cachedUrls = resolveDirectStreams(context, metadata, item.resolution, profileLabel, extractorArgs, noCacheDir = profileIdx > 0)
                    val fastCutFile = File(clipTempDir, "stream_cut.mp4")
                    val usedFastStream = if (cachedUrls != null) {
                        onProgress(20, null, null, "Downloading clip ($profileLabel)...")
                        val streamRes = runRemoteStreamCut(
                            context = context,
                            videoUrl = cachedUrls.videoUrl,
                            audioUrl = cachedUrls.audioUrl,
                            videoHeaders = cachedUrls.videoHeaders,
                            audioHeaders = cachedUrls.audioHeaders,
                            outputFile = fastCutFile,
                            startSeconds = item.startSeconds,
                            durationSeconds = clipDuration
                        )
                        if (streamRes.isFailure) {
                            // Clear stale cached URL immediately so the next attempt fetches a fresh link.
                            streamCache = null
                            ErrorLogStore.append(context, "STREAM_CUT_FALLBACK", "Client '$profileLabel' ffmpeg stream cut failed: ${streamRes.exceptionOrNull()?.message}")
                        }
                        streamRes.isSuccess && fastCutFile.exists() && fastCutFile.length() > 0L
                    } else false

                    if (usedFastStream) fastCutFile else {
                        val rawTemplate = File(clipTempDir, "raw_segment.%(ext)s").absolutePath
                        val sectionArg = TimeUtils.toDownloadSectionArg(item.startSeconds, item.endSeconds)
                        val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                            addOption("--no-playlist")
                            addOption("--verbose")
                            addOption("--no-mtime")
                            addOption("--no-part")
                            addOption("--no-check-certificates")
                            addOption("--newline")
                            addOption("--concurrent-fragments", "3")
                            addOption("--sleep-requests", "1")
                            addOption("--http-chunk-size", "10M")
                            addOption("--extractor-args", extractorArgs)
                            if (profileIdx > 0) addOption("--no-cache-dir")
                            addOption("--downloader-args", "ffmpeg_i:-reconnect 1 -reconnect_streamed 1 -reconnect_delay_max 5")
                            addOption("--socket-timeout", "20")
                            addOption("--retries", "3")
                            addOption("--fragment-retries", "3")
                            addOption("-f", formatSelector(if (PrefsStore.isPrefer1080p(context)) 1080 else item.resolution.maxHeight))
                            addOption("--merge-output-format", "mp4")
                            addOption("--download-sections", sectionArg)
                            addOption("-o", rawTemplate)
                        }
                        YoutubeDL.getInstance().execute(request = request, processId = ACTIVE_PROCESS_ID) { progress, etaInSeconds, line ->
                            val rawPct = progress.toInt().coerceIn(0, 100)
                            val scaledPct = if (isCrop || trimmedSrtFile != null) (rawPct * 70) / 100 else (rawPct * 95) / 100
                            val speed = parseSpeed(line)
                            val stage = when {
                                line.contains("Merging", ignoreCase = true) || line.contains("ffmpeg", ignoreCase = true) -> "Trimming & merging audio..."
                                rawPct > 0 -> "Downloading segment ($rawPct%)..."
                                else -> "Downloading segment..."
                            }
                            onProgress(scaledPct, etaInSeconds.takeIf { it > 0L }, speed, stage)
                        }
                        clipTempDir.listFiles()?.filter { it.isFile && it.extension.equals("mp4", true) && it.length() > 0L }?.maxByOrNull { it.lastModified() }
                            ?: clipTempDir.listFiles()?.filter { it.isFile && !it.extension.equals("srt", true) && it.length() > 0L }?.maxByOrNull { it.lastModified() }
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
                    val procRes = runVideoTransform(context, rawFile, processedFile, isCrop, effectiveResolution, item.cropPosition, trimmedSrtFile, activeCropMode)
                    if (procRes.isSuccess) processedFile
                    else if (!isCrop && trimmedSrtFile != null) {
                        ErrorLogStore.append(context, "CAPTIONS_SKIPPED", procRes.exceptionOrNull()?.message.orEmpty())
                        rawFile
                    } else throw procRes.exceptionOrNull() ?: IOException("Video processing failed.")
                } else rawFile

                onProgress(98, null, null, "Saving to Downloads/FunkyClip...")
                val saved = MediaStorePublisher.publishToDownloads(context, fileToPublish, item.fileName)
                clipTempDir.deleteRecursively()
                return@withContext Result.success(saved)
            } catch (e: Exception) {
                if (lastError == null) lastError = e
                val rawMsg = e.stackTraceToString()
                if (!runtimeRepaired && isRuntimeLinkError(rawMsg)) {
                    runtimeRepaired = true
                    onProgress(0, null, null, "Repairing yt-dlp engine...")
                    if (repairYtDlpRuntime(context).isSuccess) continue
                }
                if (isStreamBlockedOr403(rawMsg) && profileIdx < CLIENT_PROFILES.lastIndex) {
                    streamCache = null
                    val nextLabel = CLIENT_PROFILES[profileIdx + 1].first
                    ErrorLogStore.append(context, "DOWNLOAD_RETRY", "Client '$profileLabel' got 403/format error on clip ${item.number}; retrying with '$nextLabel'... | $rawMsg")
                    onProgress(2, null, null, "YouTube blocked '$profileLabel', retrying ($nextLabel)...")
                    continue
                }
                clipTempDir.deleteRecursively()
                ErrorLogStore.append(context, "DOWNLOAD_CLIP_${item.number}", rawMsg)
                break
            }
        }
        clipTempDir.deleteRecursively()
        Result.failure(lastError ?: IOException("Download failed."))
    }

    private fun runFastStreamCopyCut(context: Context, inputFile: File, outputFile: File, startSeconds: Long, durationSeconds: Long): Result<File> {
        val cmd = listOf("-y", "-ss", startSeconds.toString(), "-i", inputFile.absolutePath, "-t", durationSeconds.toString(), "-c", "copy", "-avoid_negative_ts", "make_zero", "-movflags", "+faststart", outputFile.absolutePath)
        return runFfmpeg(context, cmd, outputFile, "Stream-copy cut")
    }

    private fun runRemoteStreamCut(
        context: Context,
        videoUrl: String,
        audioUrl: String?,
        videoHeaders: Map<String, String>,
        audioHeaders: Map<String, String>,
        outputFile: File,
        startSeconds: Long,
        durationSeconds: Long
    ): Result<File> {
        val cmd = mutableListOf("-y")
        appendFfmpegInputWithHeaders(cmd, videoUrl, videoHeaders, startSeconds)
        if (!audioUrl.isNullOrBlank()) {
            appendFfmpegInputWithHeaders(cmd, audioUrl, audioHeaders, startSeconds)
        }
        cmd.addAll(listOf("-t", durationSeconds.toString(), "-c", "copy", "-avoid_negative_ts", "make_zero", "-movflags", "+faststart", outputFile.absolutePath))
        return runFfmpeg(context, cmd, outputFile, "Remote stream-copy cut")
    }

    private suspend fun runVideoTransform(context: Context, inputFile: File, outputFile: File, isVerticalCrop: Boolean, resolution: ResolutionOption, cropPosition: Float, srtFile: File?, cropMode: CropMode = CropMode.ORIGINAL): Result<File> {
        val filters = mutableListOf<String>()
        if (cropMode == CropMode.SHORTS_AI_FACE_TRACK) { val mmr = android.media.MediaMetadataRetriever(); val dims = try { mmr.setDataSource(inputFile.absolutePath); val w = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0; val h = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0; w to h } catch (_: Exception) { 0 to 0 } finally { runCatching { mmr.release() } }; val kfs = SmartReframeProcessor.analyzeFaces(inputFile.absolutePath); filters.add(SmartReframeProcessor.buildCropFilter(kfs, dims.first, dims.second)) } else if (cropMode == CropMode.SHORTS_CENTER) { filters.add("crop=ih*9/16:ih:(iw-ih*9/16)/2:0,scale=1080:1920:flags=lanczos") } else if (isVerticalCrop) {
            val pan = String.format(Locale.US, "%.3f", cropPosition.coerceIn(0f, 1f))
            val w = resolution.verticalWidth
            val h = resolution.verticalHeight
            filters.add("crop=min(iw\\,ih*9/16):min(ih\\,iw*16/9):(iw-ow)*$pan:(ih-oh)/2")
            filters.add("scale=$w:$h:force_original_aspect_ratio=decrease")
            filters.add("pad=$w:$h:(ow-iw)/2:(oh-ih)/2")
        }
        if (srtFile != null && srtFile.exists() && srtFile.length() > 0L) {
            val escapedPath = srtFile.absolutePath.replace(":", "\\:").replace("'", "\\'")
            filters.add("subtitles='$escapedPath':force_style='Fontsize=18,PrimaryColour=&H00FFFFFF,OutlineColour=&H00000000,BorderStyle=1,Outline=2,Alignment=2,MarginV=36'")
        }
        val vf = filters.joinToString(",")
        val hwCmd = listOf("-y", "-i", inputFile.absolutePath, "-vf", vf, "-c:v", "h264_mediacodec", "-b:v", if (resolution == ResolutionOption.P1080) "5M" else "2500k", "-c:a", "copy", "-movflags", "+faststart", outputFile.absolutePath)
        val hwResult = runFfmpeg(context, hwCmd, outputFile, "Hardware encode")
        if (hwResult.isSuccess) return hwResult
        val swCmd = listOf("-y", "-i", inputFile.absolutePath, "-vf", vf, "-c:v", "libx264", "-preset", "ultrafast", "-crf", "24", "-c:a", "copy", "-movflags", "+faststart", outputFile.absolutePath)
        return runFfmpeg(context, swCmd, outputFile, "Software x264 encode")
    }

    private fun runFfmpeg(context: Context, args: List<String>, outputFile: File, label: String): Result<File> {
        val ffmpegBinary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBinary.exists()) return Result.failure(IOException("Bundled FFmpeg binary not found."))
        val cmd = listOf(ffmpegBinary.absolutePath) + args
        val libPaths = listOf(
            context.applicationInfo.nativeLibraryDir,
            File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
            File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath, File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib").absolutePath, File(context.filesDir, "youtubedl-android/packages/python/usr/lib").absolutePath
        ).filter { File(it).exists() }
        val pb = ProcessBuilder(cmd).apply {
            redirectErrorStream(true)
            val env = environment()
            val existingLd = env["LD_LIBRARY_PATH"].orEmpty()
            env["LD_LIBRARY_PATH"] = (libPaths + listOfNotNull(existingLd.takeIf { it.isNotBlank() })).joinToString(":")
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
            if (exitCode == 0 && outputFile.exists() && outputFile.length() > 0L) Result.success(outputFile)
            else Result.failure(IOException("$label failed (exit $exitCode): ${outputTail.toString().trim()}"))
        } catch (e: Exception) {
            activeFfmpegProcess = null
            Result.failure(e)
        }
    }

    suspend fun fetchCommentMoments(context: Context, metadata: VideoMetadata): List<CommentTimestampMiner.MinedMoment> =
        withContext(Dispatchers.IO) {
            cachedComments?.let { (id, list) ->
                if (id == metadata.videoId) return@withContext list
            }
            val initRes = ensureInitialized(context)
            if (initRes.isFailure) return@withContext emptyList()
            try {
                val request = YoutubeDLRequest(metadata.canonicalUrl).apply {
                    addOption("--no-playlist")
                    addOption("--verbose")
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
                val entries = mutableListOf<CommentTimestampMiner.CommentEntry>()
                for (i in 0 until commentsArr.length()) {
                    val obj = commentsArr.optJSONObject(i) ?: continue
                    val text = obj.optString("text")
                    val likes = obj.optLong("like_count", 0L)
                    if (text.isNotBlank()) entries.add(CommentTimestampMiner.CommentEntry(text, likes))
                }
                val mined = CommentTimestampMiner.mineMoments(entries, metadata.durationSeconds)
                cachedComments = metadata.videoId to mined
                mined
            } catch (e: Exception) {
                ErrorLogStore.append(context, "COMMENT_MINE", "Skipping comments: ${e.message}")
                emptyList()
            }
        }

    fun cancelActiveDownload(): Boolean {
        try { activeFfmpegProcess?.destroy(); activeFfmpegProcess = null } catch (_: Exception) {}
        return try { YoutubeDL.getInstance().destroyProcessById(ACTIVE_PROCESS_ID) } catch (_: Exception) { false }
    }
}
