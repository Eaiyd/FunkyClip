package com.funkyclip.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Low-token OpenAI-compatible AI viral scorer.
 * Works with DeepSeek, Groq, OpenRouter, Gemini OpenAI endpoint, or any custom base URL + API key.
 * Supports automatic model discovery (/models) and multi-provider failover.
 */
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
        val reason: String
    )

    data class ScoringResult(
        val clips: List<ScoredClip>,
        val providerUsed: String,
        val modelUsed: String
    )

    private val modelIdRegex = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"")
    private val objectBlockRegex = Regex("\\{[^{}]*\\}")
    private val startNumRegex = Regex("\"start\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
    private val endNumRegex = Regex("\"end\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
    private val scoreNumRegex = Regex("\"viral_score\"\\s*:\\s*([0-9]+)")
    private val reasonStrRegex = Regex("\"reason\"\\s*:\\s*\"([^\"]*)\"")

    /**
     * Normalizes a user-entered base URL so `/models` and `/chat/completions` work
     * whether the user enters `https://api.deepseek.com` or `https://api.deepseek.com/v1`.
     */
    fun normalizeBaseUrl(rawUrl: String): String {
        val cleaned = rawUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) return ""
        val withScheme = if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            cleaned
        } else {
            "https://$cleaned"
        }
        return when {
            withScheme.endsWith("/v1") -> withScheme
            withScheme.endsWith("/openai") -> withScheme
            withScheme.endsWith("/v1beta/openai") -> withScheme
            withScheme.contains("/api/v1") -> withScheme
            withScheme.contains("/openai/v1") -> withScheme
            else -> "$withScheme/v1"
        }
    }

    /**
     * Pure-JVM parser for OpenAI-compatible `/models` responses (avoids Android org.json stub issues in unit tests).
     */
    fun parseModelsResponse(jsonBody: String): List<String> {
        return modelIdRegex.findAll(jsonBody)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()
    }

    suspend fun fetchAvailableModels(
        baseUrl: String,
        apiKey: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val normBase = normalizeBaseUrl(baseUrl)
        if (normBase.isBlank() || apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter both Base URL and API Key."))
        }
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$normBase/models")
            conn = (url.openConnection() as HttpURLConnection).apply {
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
                return@withContext Result.failure(
                    IOException("HTTP $code from /models: ${body.take(180).ifBlank { "No details" }}")
                )
            }
            val models = parseModelsResponse(body)
            if (models.isEmpty()) {
                return@withContext Result.failure(IOException("Connected, but provider returned 0 models."))
            }
            Result.success(models)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun buildCompactPrompt(
        videoTitle: String,
        videoDurationSeconds: Long,
        candidates: List<CandidateWindow>,
        targetLengthSeconds: Long,
        requestedCount: Int
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Pick the top $requestedCount most viral short-form clips from these candidate windows.")
        sb.appendLine("Video: \"${videoTitle.take(80)}\" (${videoDurationSeconds}s). Target length: ~${targetLengthSeconds}s.")
        sb.appendLine("Score for strong hook, curiosity, humor, debate, or standalone takeaway.")
        sb.appendLine("Return ONLY a JSON array (no markdown): [{\"start\":int,\"end\":int,\"viral_score\":0-100,\"reason\":\"<=8 words\"}]")
        sb.appendLine("Candidates:")
        candidates.forEach { c ->
            val snippet = c.transcriptSnippet.take(260).replace('\n', ' ').trim()
            val sig = String.format(java.util.Locale.US, "%.2f", c.signalScore)
            sb.appendLine(
                "#${c.index} [${c.startSeconds}-${c.endSeconds}s] sig=$sig" +
                    if (snippet.isNotBlank()) " text: $snippet" else " (no captions)"
            )
        }
        return sb.toString().trim()
    }

    /**
     * Pure-JVM parser for LLM viral scoring JSON arrays (supports markdown fences).
     */
    fun parseViralScoreJson(
        rawContent: String,
        videoDurationSeconds: Long
    ): List<ScoredClip> {
        val stripped = rawContent
            .replace("```json", "")
            .replace("```", "")
            .trim()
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
            val reason = reasonStrRegex.find(obj)?.groupValues?.get(1)?.trim()?.take(80)
                ?.ifBlank { "Strong hook" } ?: "Strong hook"
            out.add(ScoredClip(s, e, score, reason))
        }
        return out.sortedByDescending { it.viralScore }
    }

    suspend fun scoreWithFailover(
        providers: List<AiProviderConfig>,
        videoTitle: String,
        videoDurationSeconds: Long,
        candidates: List<CandidateWindow>,
        targetLengthSeconds: Long,
        requestedCount: Int
    ): Result<ScoringResult> = withContext(Dispatchers.IO) {
        val active = providers.filter { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }
        if (active.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No enabled AI providers configured."))
        }
        if (candidates.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No candidate windows to score."))
        }

        val prompt = buildCompactPrompt(
            videoTitle = videoTitle,
            videoDurationSeconds = videoDurationSeconds,
            candidates = candidates,
            targetLengthSeconds = targetLengthSeconds,
            requestedCount = requestedCount
        )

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
                    put("temperature", 0.2)
                    put("max_tokens", 500)
                    put(
                        "messages",
                        JSONArray().apply {
                            put(
                                JSONObject().apply {
                                    put("role", "system")
                                    put("content", "You are a concise viral short-form clip selector. Reply only with valid JSON.")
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
                    readTimeout = 30000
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
                        modelUsed = modelToUse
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
