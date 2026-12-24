package com.funkyclip.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local-only storage for OpenAI-compatible AI provider profiles (DeepSeek, OpenRouter, Groq, etc.).
 * API keys are NEVER written to GitHub or logged to ErrorLogStore.
 */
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

    val presets: List<AiProviderPreset> = listOf(
        AiProviderPreset("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        AiProviderPreset("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        AiProviderPreset("OpenRouter", "https://openrouter.ai/api/v1", "deepseek/deepseek-chat"),
        AiProviderPreset("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash")
    )

    fun loadProviders(context: Context): List<AiProviderConfig> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROVIDERS, null)
            ?: return emptyList()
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
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROVIDERS, arr.toString())
            .apply()
    }

    fun isAiScoringEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_AI_SCORING, true)
    }

    fun setAiScoringEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_AI_SCORING, enabled)
            .apply()
    }

    fun isAudioEnergyEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_AUDIO_ENERGY, true)
    }

    fun setAudioEnergyEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_AUDIO_ENERGY, enabled)
            .apply()
    }
}
