package com.funkyclip.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Finds clip suggestions from video metadata, heatmap summaries, and transcript excerpts
 * using a user-supplied Base URL + API key. Uses a unified OpenAI-compatible API flow
 * (DeepSeek, OpenRouter, Groq, RelayModels, Gemini OpenAI-compat, etc.) with optional
 * native Gemini fallback when a non-/openai generativelanguage.googleapis.com URL is passed.
 * Uses only OkHttp and org.json (no extra dependencies).
 */
object AiPromptClipFinder {

    private const val DEFAULT_OPENAI_BASE_URL = "https://api.deepseek.com/v1"
    private const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    enum class Provider {
        GEMINI,
        OPENAI_COMPATIBLE
    }

    data class Config(
        val provider: Provider = Provider.OPENAI_COMPATIBLE,
        val apiKey: String,
        val model: String = defaultModel(provider),
        val baseUrl: String? = null
    )

    data class ClipSuggestion(
        val startSec: Double,
        val endSec: Double,
        val title: String,
        val reason: String
    )

    fun defaultModel(provider: Provider): String = when (provider) {
        Provider.GEMINI -> "gemini-2.0-flash"
        Provider.OPENAI_COMPATIBLE -> "deepseek-chat"
    }

    /**
     * Normalizes a user-supplied API base URL by trimming whitespace, stripping trailing slashes,
     * and removing any accidental `/chat/completions` or `/models` suffix.
     */
    fun normalizeBaseUrl(rawBaseUrl: String?, fallback: String = DEFAULT_OPENAI_BASE_URL): String {
        val trimmed = rawBaseUrl?.trim()?.trimEnd('/').orEmpty()
        if (trimmed.isEmpty()) return fallback
        return trimmed
            .removeSuffix("/chat/completions")
            .removeSuffix("/models")
            .trimEnd('/')
    }

    private fun isNativeGeminiUrl(normalizedBaseUrl: String): Boolean =
        normalizedBaseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) &&
            !normalizedBaseUrl.contains("/openai", ignoreCase = true)

    /**
     * Fetches available model IDs from `<normalizedBaseUrl>/models` using
     * `Authorization: Bearer <apiKey>`. Parses `data[].id` (distinct and sorted cleanly)
     * and returns the list or a descriptive HTTP/network/parse error.
     */
    suspend fun fetchAvailableModels(
        baseUrl: String,
        apiKey: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotEmpty()) { "API key must not be empty." }

            val cleanBaseUrl = baseUrl.trim().trimEnd('/')
            require(cleanBaseUrl.isNotEmpty()) { "Base URL must not be empty." }

            val normalizedRoot = normalizeBaseUrl(cleanBaseUrl)
            val url = "$normalizedRoot/models"

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $cleanKey")
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(
                        "Failed to fetch models (HTTP ${response.code}): ${bodyStr.take(300)}"
                    )
                }

                val json = JSONObject(bodyStr)
                val dataArray = json.optJSONArray("data")
                    ?: throw IOException("Invalid /models response: missing 'data' array.")

                val models = mutableListOf<String>()
                for (i in 0 until dataArray.length()) {
                    val item = dataArray.optJSONObject(i) ?: continue
                    val id = item.optString("id").trim()
                    if (id.isNotEmpty()) {
                        models.add(id)
                    }
                }

                val sorted = models.distinct().sorted()
                if (sorted.isEmpty()) {
                    throw IOException("No models returned from $url.")
                }
                sorted
            }
        }
    }

    /**
     * Queries the configured OpenAI-compatible `<normalizedBaseUrl>/chat/completions` endpoint
     * (or native Gemini only when explicitly given a `generativelanguage.googleapis.com` URL
     * without `/openai`) and returns clip suggestions with timestamps clamped to [0, durationSec].
     */
    suspend fun findClips(
        config: Config,
        prompt: String,
        videoTitle: String,
        durationSec: Double,
        heatmapSummary: String,
        transcriptExcerpt: String
    ): Result<List<ClipSuggestion>> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = config.apiKey.trim()
            require(apiKey.isNotEmpty()) { "API key must not be empty." }
            val safeDuration = durationSec.coerceAtLeast(0.0)

            val systemInstruction = buildSystemInstruction()
            val userContent = buildUserPrompt(
                prompt = prompt,
                videoTitle = videoTitle,
                durationSec = safeDuration,
                heatmapSummary = heatmapSummary,
                transcriptExcerpt = transcriptExcerpt
            )

            val rawBase = config.baseUrl?.trim().orEmpty()
            val useNativeGemini = rawBase.isNotEmpty() && isNativeGeminiUrl(normalizeBaseUrl(rawBase))
            val selectedModel = config.model.trim().ifBlank { defaultModel(config.provider) }

            val rawText = if (useNativeGemini) {
                callGemini(
                    apiKey = apiKey,
                    model = selectedModel,
                    baseUrl = normalizeBaseUrl(rawBase, DEFAULT_GEMINI_BASE_URL),
                    systemInstruction = systemInstruction,
                    userPrompt = userContent
                )
            } else {
                callOpenAiCompatible(
                    apiKey = apiKey,
                    model = selectedModel,
                    baseUrl = normalizeBaseUrl(rawBase, DEFAULT_OPENAI_BASE_URL),
                    systemInstruction = systemInstruction,
                    userPrompt = userContent
                )
            }

            parseSuggestions(rawText, safeDuration)
        }
    }

    private fun buildSystemInstruction(): String = """
        You are a short-form video clip editor.
        Respond with ONLY a strict JSON array of objects, with no markdown fences and no extra commentary.
        Each object must have exactly these fields:
        - "startSec": number (seconds from start of video)
        - "endSec": number (seconds from start of video, greater than startSec)
        - "title": string (short punchy clip title)
        - "reason": string (concise explanation why this clip matches the prompt)
    """.trimIndent()

    private fun buildUserPrompt(
        prompt: String,
        videoTitle: String,
        durationSec: Double,
        heatmapSummary: String,
        transcriptExcerpt: String
    ): String = buildString {
        appendLine("User request: ${prompt.trim()}")
        appendLine("Video title: ${videoTitle.trim()}")
        appendLine("Duration (seconds): $durationSec")
        if (heatmapSummary.isNotBlank()) {
            appendLine("Heatmap summary: ${heatmapSummary.trim()}")
        }
        if (transcriptExcerpt.isNotBlank()) {
            appendLine("Transcript excerpt:")
            appendLine(transcriptExcerpt.trim())
        }
        appendLine("Return a strict JSON array of {startSec, endSec, title, reason}.")
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        baseUrl: String,
        systemInstruction: String,
        userPrompt: String
    ): String {
        val root = normalizeBaseUrl(baseUrl, DEFAULT_GEMINI_BASE_URL)
        val url = "$root/models/$model:generateContent?key=$apiKey"

        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", userPrompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.2)
                    .put("responseMimeType", "application/json")
            )
        }

        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Gemini API error (${response.code}): ${bodyStr.take(300)}")
            }
            val json = JSONObject(bodyStr)
            return json
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
        }
    }

    private fun callOpenAiCompatible(
        apiKey: String,
        model: String,
        baseUrl: String,
        systemInstruction: String,
        userPrompt: String
    ): String {
        val root = normalizeBaseUrl(baseUrl, DEFAULT_OPENAI_BASE_URL)
        val url = "$root/chat/completions"

        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.2)
            put(
                "messages",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", systemInstruction)
                    )
                    .put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", userPrompt)
                    )
            )
        }

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("OpenAI-compatible API error (${response.code}): ${bodyStr.take(300)}")
            }
            val json = JSONObject(bodyStr)
            return json
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
        }
    }

    internal fun parseSuggestions(rawText: String, durationSec: Double): List<ClipSuggestion> {
        val cleaned = extractJsonArray(rawText) ?: return emptyList()
        val array = JSONArray(cleaned)
        val maxSec = durationSec.coerceAtLeast(0.0)
        val suggestions = mutableListOf<ClipSuggestion>()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawStart = obj.optDouble("startSec", Double.NaN)
            val rawEnd = obj.optDouble("endSec", Double.NaN)
            if (rawStart.isNaN() || rawEnd.isNaN()) continue

            val startSec = rawStart.coerceIn(0.0, maxSec)
            val endSec = rawEnd.coerceIn(0.0, maxSec)
            if (endSec <= startSec) continue

            val title = obj.optString("title", "Suggested Clip ${i + 1}").trim()
            val reason = obj.optString("reason", "").trim()
            suggestions.add(
                ClipSuggestion(
                    startSec = startSec,
                    endSec = endSec,
                    title = title,
                    reason = reason
                )
            )
        }

        return suggestions
    }

    private fun extractJsonArray(rawText: String): String? {
        val trimmed = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val start = trimmed.indexOf('[')
        val end = trimmed.lastIndexOf(']')
        if (start == -1 || end <= start) return null
        return trimmed.substring(start, end + 1)
    }
}
