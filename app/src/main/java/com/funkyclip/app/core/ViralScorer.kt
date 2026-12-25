package com.funkyclip.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object ViralScorer {

    data class CandidateWindow(
        val index: Int,
        val startSeconds: Long,
        val endSeconds: Long,
        val signalScore: Double,
        val transcriptSnippet: String
    )

    data class ScoredClip(
        val startSeconds: Long,
        val endSeconds: Long,
        val viralScore: Int,
        val reason: String,
        val hookTitle: String = "",
        val hookScore: Int? = null,
        val emotionScore: Int? = null,
        val clarityScore: Int? = null,
        val needsContext: Boolean = false
    )

    data class ScoringResult(
        val clips: List<ScoredClip>,
        val providerUsed: String,
        val modelUsed: String,
        val usedFullTranscript: Boolean = false,
        val chunksScanned: Int = 1,
        val usedTwoPassCritic: Boolean = false
    )

    private val modelIdRegex = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"")
    private val objectBlockRegex = Regex("\\{[^{}]*\\}")
    private val startNumRegex = Regex("\"start\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
    private val endNumRegex = Regex("\"end\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
    private val scoreNumRegex = Regex("\"viral_score\"\\s*:\\s*([0-9]+)")
    private val hookScoreRegex = Regex("\"hook_score\"\\s*:\\s*([0-9]+)")
    private val emotionScoreRegex = Regex("\"emotion_score\"\\s*:\\s*([0-9]+)")
    private val clarityScoreRegex = Regex("\"clarity_score\"\\s*:\\s*([0-9]+)")
    private val needsContextRegex = Regex("\"needs_context\"\\s*:\\s*(true|false)", RegexOption.IGNORE_CASE)
    private val reasonStrRegex = Regex("\"reason\"\\s*:\\s*\"([^\"]*)\"")
    private val hookTitleRegex = Regex("\"hook_title\"\\s*:\\s*\"([^\"]*)\"")

    fun normalizeBaseUrl(rawUrl: String): String {
        val cleaned = rawUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) return ""
        val withScheme = if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) cleaned else "https://$cleaned"
        return when {
            withScheme.endsWith("/v1") -> withScheme
            withScheme.endsWith("/openai") -> withScheme
            withScheme.endsWith("/v1beta/openai") -> withScheme
            withScheme.contains("/api/v1") -> withScheme
            withScheme.contains("/openai/v1") -> withScheme
            else -> "$withScheme/v1"
        }
    }

    fun parseModelsResponse(jsonBody: String): List<String> {
        return modelIdRegex.findAll(jsonBody)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()
    }

    suspend fun fetchAvailableModels(baseUrl: String, apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val normBase = normalizeBaseUrl(baseUrl)
        if (normBase.isBlank() || apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter both Base URL and API Key."))
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$normBase/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return@withContext Result.failure(IOException("HTTP $code from /models: ${body.take(180).ifBlank { "No details" }}"))
            }
            val models = parseModelsResponse(body)
            if (models.isEmpty()) return@withContext Result.failure(IOException("Connected, but provider returned 0 models."))
            Result.success(models)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun renderHeader(
        template: String,
        style: ViralStylePreset,
        requestedCount: Int,
        targetLengthSeconds: Long
    ): String {
        return template
            .replace("{{COUNT}}", requestedCount.toString())
            .replace("{{LENGTH}}", targetLengthSeconds.toString())
            .replace("{{STYLE}}", style.instruction)
    }

    fun buildCompactPrompt(
        videoTitle: String,
        videoDurationSeconds: Long,
        candidates: List<CandidateWindow>,
        targetLengthSeconds: Long,
        requestedCount: Int,
        style: ViralStylePreset = ViralStylePreset.BALANCED,
        customTemplate: String = AiProviderStore.DEFAULT_PROMPT_TEMPLATE,
        chaptersHint: String = "",
        tasteHint: String = ""
    ): String {
        val sb = StringBuilder()
        sb.appendLine(renderHeader(customTemplate, style, requestedCount, targetLengthSeconds))
        sb.appendLine("Video: \"${videoTitle.take(80)}\" (${videoDurationSeconds}s).")
        if (chaptersHint.isNotBlank()) sb.appendLine("Chapters: $chaptersHint")
        if (tasteHint.isNotBlank()) sb.appendLine("Taste guide: $tasteHint")
        sb.appendLine("Candidates:")
        candidates.forEach { c ->
            val snippet = c.transcriptSnippet.take(280).replace('\n', ' ').trim()
            val sig = String.format(Locale.US, "%.2f", c.signalScore)
            sb.appendLine(
                "#${c.index} [${c.startSeconds}-${c.endSeconds}s] sig=$sig" +
                    if (snippet.isNotBlank()) " text: $snippet" else " (visual/no captions)"
            )
        }
        return sb.toString().trim()
    }

    fun buildFullTranscriptPrompt(
        videoTitle: String,
        videoDurationSeconds: Long,
        compactTranscript: String,
        signalHints: String,
        targetLengthSeconds: Long,
        requestedCount: Int,
        style: ViralStylePreset = ViralStylePreset.BALANCED,
        customTemplate: String = AiProviderStore.DEFAULT_PROMPT_TEMPLATE,
        chaptersHint: String = "",
        tasteHint: String = ""
    ): String {
        val sb = StringBuilder()
        sb.appendLine(renderHeader(customTemplate, style, requestedCount, targetLengthSeconds))
        sb.appendLine("Video: \"${videoTitle.take(80)}\" (${videoDurationSeconds}s).")
        if (chaptersHint.isNotBlank()) sb.appendLine("Chapters: $chaptersHint")
        if (signalHints.isNotBlank()) sb.appendLine("Signal peaks (heatmap/comments/energy): $signalHints")
        if (tasteHint.isNotBlank()) sb.appendLine("Taste guide: $tasteHint")
        sb.appendLine("Compact transcript:")
        sb.appendLine(compactTranscript)
        return sb.toString().trim()
    }

    fun parseViralScoreJson(rawContent: String, videoDurationSeconds: Long): List<ScoredClip> {
        val stripped = rawContent.replace("```json", "").replace("```", "").trim()
        val startIdx = stripped.indexOf('[')
        val endIdx = stripped.lastIndexOf(']')
        if (startIdx < 0 || endIdx <= startIdx) return emptyList()

        val arraySlice = stripped.substring(startIdx, endIdx + 1)
        val out = mutableListOf<ScoredClip>()
        for (block in objectBlockRegex.findAll(arraySlice)) {
            val obj = block.value
            var s = startNumRegex.find(obj)?.groupValues?.get(1)?.toDoubleOrNull()?.toLong() ?: -1L
            var e = endNumRegex.find(obj)?.groupValues?.get(1)?.toDoubleOrNull()?.toLong() ?: -1L
            if (s < 0L || e <= s) continue
            if (videoDurationSeconds > 0L) {
                s = s.coerceIn(0L, (videoDurationSeconds - ClipValidator.MIN_CLIP_SECONDS).coerceAtLeast(0L))
                e = e.coerceIn(s + ClipValidator.MIN_CLIP_SECONDS, videoDurationSeconds)
            }
            if (e - s < ClipValidator.MIN_CLIP_SECONDS) continue
            val score = (scoreNumRegex.find(obj)?.groupValues?.get(1)?.toIntOrNull() ?: 70).coerceIn(0, 100)
            val hScore = hookScoreRegex.find(obj)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
            val eScore = emotionScoreRegex.find(obj)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
            val cScore = clarityScoreRegex.find(obj)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
            val needsCtx = needsContextRegex.find(obj)?.groupValues?.get(1)?.equals("true", ignoreCase = true) == true
            val hookTitle = hookTitleRegex.find(obj)?.groupValues?.get(1)?.trim()?.take(80).orEmpty()
            val reason = reasonStrRegex.find(obj)?.groupValues?.get(1)?.trim()?.take(80)?.ifBlank { "Strong hook" } ?: "Strong hook"
            out.add(
                ScoredClip(
                    startSeconds = s,
                    endSeconds = e,
                    viralScore = score,
                    reason = reason,
                    hookTitle = hookTitle,
                    hookScore = hScore,
                    emotionScore = eScore,
                    clarityScore = cScore,
                    needsContext = needsCtx
                )
            )
        }
        return out.sortedByDescending { it.viralScore }
    }

    suspend fun scoreWithFailover(
        providers: List<AiProviderConfig>,
        videoTitle: String,
        videoDurationSeconds: Long,
        candidates: List<CandidateWindow>,
        targetLengthSeconds: Long,
        requestedCount: Int,
        style: ViralStylePreset = ViralStylePreset.BALANCED,
        customTemplate: String = AiProviderStore.DEFAULT_PROMPT_TEMPLATE,
        chaptersHint: String = "",
        tasteHint: String = ""
    ): Result<ScoringResult> {
        val prompt = buildCompactPrompt(
            videoTitle, videoDurationSeconds, candidates, targetLengthSeconds,
            requestedCount, style, customTemplate, chaptersHint, tasteHint
        )
        return executePromptWithFailover(providers, prompt, videoDurationSeconds, usedFullTranscript = false, chunksScanned = 1)
    }

    suspend fun scoreTranscriptChunksParallel(
        providers: List<AiProviderConfig>,
        videoTitle: String,
        videoDurationSeconds: Long,
        chunks: List<SrtHelper.TranscriptChunk>,
        signalHints: String,
        targetLengthSeconds: Long,
        requestedCount: Int,
        style: ViralStylePreset = ViralStylePreset.BALANCED,
        customTemplate: String = AiProviderStore.DEFAULT_PROMPT_TEMPLATE,
        chaptersHint: String = "",
        tasteHint: String = ""
    ): Result<ScoringResult> = coroutineScope {
        if (chunks.isEmpty()) return@coroutineScope Result.failure(IllegalStateException("No transcript chunks."))
        val perChunkCount = if (chunks.size == 1) requestedCount else maxOf(3, (requestedCount * 2) / chunks.size + 1)

        val deferreds = chunks.map { chunk ->
            async(Dispatchers.IO) {
                val prompt = buildFullTranscriptPrompt(
                    videoTitle = videoTitle,
                    videoDurationSeconds = videoDurationSeconds,
                    compactTranscript = chunk.text,
                    signalHints = signalHints,
                    targetLengthSeconds = targetLengthSeconds,
                    requestedCount = perChunkCount,
                    style = style,
                    customTemplate = customTemplate,
                    chaptersHint = chaptersHint,
                    tasteHint = tasteHint
                )
                executePromptWithFailover(providers, prompt, videoDurationSeconds, usedFullTranscript = true, chunksScanned = chunks.size)
            }
        }
        val results = deferreds.awaitAll()
        val successes = results.mapNotNull { it.getOrNull() }
        if (successes.isEmpty()) {
            return@coroutineScope Result.failure(
                results.firstNotNullOfOrNull { it.exceptionOrNull() } ?: IOException("All transcript chunks failed.")
            )
        }
        // Deduplicate near-overlapping clips, keeping the highest score
        val merged = mutableListOf<ScoredClip>()
        for (clip in successes.flatMap { it.clips }.sortedByDescending { it.viralScore }) {
            val overlaps = merged.any { existing ->
                val overlap = minOf(existing.endSeconds, clip.endSeconds) - maxOf(existing.startSeconds, clip.startSeconds)
                overlap > (minOf(existing.endSeconds - existing.startSeconds, clip.endSeconds - clip.startSeconds) / 2)
            }
            if (!overlaps) merged.add(clip)
        }
        val firstOk = successes.first()
        Result.success(
            ScoringResult(
                clips = merged,
                providerUsed = firstOk.providerUsed,
                modelUsed = firstOk.modelUsed,
                usedFullTranscript = true,
                chunksScanned = chunks.size
            )
        )
    }

    /**
     * Pass 2 Strict Shorts-Editor Critic: re-scores the shortlisted moments, trims warm-up
     * filler from the start for a stronger first 3 seconds, and flags needs_context.
     */
    suspend fun runTwoPassCritic(
        providers: List<AiProviderConfig>,
        videoTitle: String,
        videoDurationSeconds: Long,
        shortlist: List<CandidateWindow>,
        targetLengthSeconds: Long,
        requestedCount: Int,
        style: ViralStylePreset,
        chaptersHint: String = "",
        tasteHint: String = ""
    ): Result<ScoringResult> {
        val sb = StringBuilder()
        sb.appendLine("You are a brutal YouTube Shorts & Reels editor. Review these shortlisted moments and keep ONLY the top $requestedCount most viral-worthy, standalone clips (~${targetLengthSeconds}s).")
        sb.appendLine("Style goal: ${style.instruction}")
        sb.appendLine("Rules: 1) Trim weak warm-up lines so the FIRST 3 SECONDS open immediately on a hook, question, emotion, or bold claim. 2) Set needs_context=true if a stranger scrolling wouldn't understand it without earlier context. 3) Score ruthlessly (average clip = 55-65, viral banger = 85+).")
        sb.appendLine("Video: \"${videoTitle.take(80)}\" (${videoDurationSeconds}s).")
        if (chaptersHint.isNotBlank()) sb.appendLine("Chapters: $chaptersHint")
        if (tasteHint.isNotBlank()) sb.appendLine("Taste guide: $tasteHint")
        sb.appendLine("Shortlist:")
        shortlist.forEach { c ->
            val snippet = c.transcriptSnippet.take(360).replace('\n', ' ').trim()
            val sig = String.format(Locale.US, "%.2f", c.signalScore)
            sb.appendLine("#${c.index} [${c.startSeconds}-${c.endSeconds}s] sig=$sig text: ${snippet.ifBlank { "(visual/replay peak)" }}")
        }
        sb.appendLine("Return ONLY valid JSON array: [{\"start\":int,\"end\":int,\"viral_score\":0-100,\"hook_score\":0-100,\"emotion_score\":0-100,\"clarity_score\":0-100,\"needs_context\":false,\"hook_title\":\"<=7 words\",\"reason\":\"<=8 words\"}]")
        return executePromptWithFailover(
            providers = providers,
            prompt = sb.toString().trim(),
            videoDurationSeconds = videoDurationSeconds,
            usedFullTranscript = true,
            chunksScanned = 1,
            usedTwoPassCritic = true
        )
    }

    private suspend fun executePromptWithFailover(
        providers: List<AiProviderConfig>,
        prompt: String,
        videoDurationSeconds: Long,
        usedFullTranscript: Boolean,
        chunksScanned: Int,
        usedTwoPassCritic: Boolean = false
    ): Result<ScoringResult> = withContext(Dispatchers.IO) {
        val active = providers.filter { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }
        if (active.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No enabled AI providers configured."))
        }

        var lastError: Exception? = null
        for (provider in active) {
            val modelToUse = provider.model.ifBlank {
                fetchAvailableModels(provider.baseUrl, provider.apiKey).getOrNull()?.firstOrNull().orEmpty()
            }
            if (modelToUse.isBlank()) {
                lastError = IOException("${provider.name}: no model selected.")
                continue
            }
            val normBase = normalizeBaseUrl(provider.baseUrl)
            var conn: HttpURLConnection? = null
            try {
                val payload = JSONObject().apply {
                    put("model", modelToUse)
                    put("temperature", if (usedTwoPassCritic) 0.15 else 0.25)
                    put("max_tokens", 1000)
                    put(
                        "messages",
                        JSONArray().apply {
                            put(
                                JSONObject().apply {
                                    put("role", "system")
                                    put("content", "You are a concise viral short-form clip editor. Reply only with a valid JSON array.")
                                }
                            )
                            put(
                                JSONObject().apply {
                                    put("role", "user")
                                    put("content", prompt)
                                }
                            )
                        }
                    )
                }

                conn = (URL("$normBase/chat/completions").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 15000
                    readTimeout = 40000
                    setRequestProperty("Authorization", "Bearer ${provider.apiKey.trim()}")
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IOException("${provider.name} HTTP $code: ${body.take(180)}")
                }

                val root = JSONObject(body)
                val content = root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                val clips = parseViralScoreJson(content, videoDurationSeconds)
                if (clips.isEmpty()) {
                    throw IOException("${provider.name} returned unparseable viral clip JSON.")
                }
                return@withContext Result.success(
                    ScoringResult(
                        clips = clips,
                        providerUsed = provider.name,
                        modelUsed = modelToUse,
                        usedFullTranscript = usedFullTranscript,
                        chunksScanned = chunksScanned,
                        usedTwoPassCritic = usedTwoPassCritic
                    )
                )
            } catch (e: Exception) {
                lastError = e
            } finally {
                conn?.disconnect()
            }
        }
        Result.failure(lastError ?: IOException("All configured AI providers failed."))
    }
}
