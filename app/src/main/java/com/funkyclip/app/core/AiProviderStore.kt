package com.funkyclip.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AiProviderConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val enabled: Boolean = true
)

data class AiProviderPreset(
    val name: String,
    val baseUrl: String,
    val defaultModel: String
)

object AiProviderStore {
    private const val PREFS_NAME = "funkyclip_ai_providers"
    private const val KEY_PROVIDERS = "providers_json"
    private const val KEY_USE_AI_SCORING = "use_ai_viral_scoring"
    private const val KEY_USE_AUDIO_ENERGY = "use_audio_energy_fallback"
    private const val KEY_USE_COMMENT_MINING = "use_comment_mining"
    private const val KEY_USE_FULL_TRANSCRIPT = "use_full_transcript_scan"
    private const val KEY_LOCK_HEATMAP_PEAKS = "lock_heatmap_peaks"
    private const val KEY_TWO_PASS_CRITIC = "two_pass_critic"
    private const val KEY_SENTENCE_SNAP = "sentence_snap"
    private const val KEY_DEAD_AIR_CHECK = "dead_air_check"
    private const val KEY_QUALITY_FLOOR = "quality_floor_best_only"
    private const val KEY_CAPTION_LANG = "caption_language"
    private const val KEY_VIRAL_STYLE = "viral_style_preset"
    private const val KEY_PROMPT_TEMPLATE = "custom_prompt_template"

    const val DEFAULT_PROMPT_TEMPLATE =
        "Pick up to {{COUNT}} most viral standalone short-form clips (~{{LENGTH}}s each). {{STYLE}} " +
            "Skip slow warm-up lines so the FIRST 3 SECONDS start on a bold hook, question, or punchline. " +
            "Set needs_context=true if a stranger scrolling Shorts would be confused without earlier video context. " +
            "Return ONLY a JSON array (no markdown): " +
            "[{\"start\":int,\"end\":int,\"viral_score\":0-100,\"hook_score\":0-100,\"emotion_score\":0-100,\"clarity_score\":0-100,\"needs_context\":false,\"hook_title\":\"<=7 words\",\"reason\":\"<=8 words\"}]"

    val presets: List<AiProviderPreset> = listOf(
        AiProviderPreset("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        AiProviderPreset("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        AiProviderPreset("OpenRouter", "https://openrouter.ai/api/v1", "deepseek/deepseek-chat"),
        AiProviderPreset("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash")
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadProviders(context: Context): List<AiProviderConfig> {
        val raw = prefs(context).getString(KEY_PROVIDERS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val baseUrl = obj.optString("baseUrl").trim()
                    val apiKey = obj.optString("apiKey").trim()
                    val model = obj.optString("model").trim()
                    if (baseUrl.isBlank() || apiKey.isBlank()) continue
                    add(
                        AiProviderConfig(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name.ifBlank { "Custom API" },
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            model = model,
                            enabled = obj.optBoolean("enabled", true)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveProviders(context: Context, providers: List<AiProviderConfig>) {
        val arr = JSONArray()
        providers.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name.trim())
                    put("baseUrl", p.baseUrl.trim())
                    put("apiKey", p.apiKey.trim())
                    put("model", p.model.trim())
                    put("enabled", p.enabled)
                }
            )
        }
        prefs(context).edit().putString(KEY_PROVIDERS, arr.toString()).apply()
    }

    fun isAiScoringEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_USE_AI_SCORING, true)
    fun setAiScoringEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_USE_AI_SCORING, enabled).apply()

    fun isAudioEnergyEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_USE_AUDIO_ENERGY, true)
    fun setAudioEnergyEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_USE_AUDIO_ENERGY, enabled).apply()

    fun isCommentMiningEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_USE_COMMENT_MINING, true)
    fun setCommentMiningEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_USE_COMMENT_MINING, enabled).apply()

    fun isFullTranscriptScanEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_USE_FULL_TRANSCRIPT, true)
    fun setFullTranscriptScanEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_USE_FULL_TRANSCRIPT, enabled).apply()

    fun isLockHeatmapPeaksEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_LOCK_HEATMAP_PEAKS, true)
    fun setLockHeatmapPeaksEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_LOCK_HEATMAP_PEAKS, enabled).apply()

    fun isTwoPassCriticEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_TWO_PASS_CRITIC, true)
    fun setTwoPassCriticEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_TWO_PASS_CRITIC, enabled).apply()

    fun isSentenceSnapEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SENTENCE_SNAP, true)
    fun setSentenceSnapEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_SENTENCE_SNAP, enabled).apply()

    fun isDeadAirCheckEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_DEAD_AIR_CHECK, true)
    fun setDeadAirCheckEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_DEAD_AIR_CHECK, enabled).apply()

    fun isQualityFloorEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_QUALITY_FLOOR, false)
    fun setQualityFloorEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_QUALITY_FLOOR, enabled).apply()

    fun getCaptionLanguage(context: Context): CaptionLanguage {
        val raw = prefs(context).getString(KEY_CAPTION_LANG, CaptionLanguage.AUTO.name)
        return CaptionLanguage.entries.firstOrNull { it.name == raw } ?: CaptionLanguage.AUTO
    }
    fun setCaptionLanguage(context: Context, lang: CaptionLanguage) =
        prefs(context).edit().putString(KEY_CAPTION_LANG, lang.name).apply()

    fun getViralStyle(context: Context): ViralStylePreset {
        val raw = prefs(context).getString(KEY_VIRAL_STYLE, ViralStylePreset.BALANCED.name)
        return ViralStylePreset.entries.firstOrNull { it.name == raw } ?: ViralStylePreset.BALANCED
    }
    fun setViralStyle(context: Context, style: ViralStylePreset) =
        prefs(context).edit().putString(KEY_VIRAL_STYLE, style.name).apply()

    fun getPromptTemplate(context: Context): String {
        return prefs(context).getString(KEY_PROMPT_TEMPLATE, DEFAULT_PROMPT_TEMPLATE)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_PROMPT_TEMPLATE
    }
    fun setPromptTemplate(context: Context, template: String) {
        val cleaned = template.trim().ifBlank { DEFAULT_PROMPT_TEMPLATE }
        prefs(context).edit().putString(KEY_PROMPT_TEMPLATE, cleaned).apply()
    }
}
