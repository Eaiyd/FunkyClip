package com.funkyclip.app.core

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight SharedPreferences helper for app diagnostics metadata.
 */
object PrefsStore {
    private const val PREFS_NAME = "funkyclip_prefs"
    private const val KEY_LAST_YTDLP_UPDATE = "last_ytdlp_update"
    private val dateFormat = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US)

    fun saveYtDlpUpdatedNow(context: Context) {
        val label = synchronized(dateFormat) { dateFormat.format(Date()) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_YTDLP_UPDATE, label)
            .apply()
    }
    const val DEFAULT_AI_MODEL = "gemini-2.5-flash"; const val DEFAULT_AI_PROMPT = "Find the 3 craziest, most engaging moments for YouTube Shorts (30–60s each)."; private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE); fun getAiProvider(context: Context): com.funkyclip.app.data.AiPromptClipFinder.Provider = runCatching { com.funkyclip.app.data.AiPromptClipFinder.Provider.valueOf(prefs(context).getString("ai_provider", "GEMINI") ?: "GEMINI") }.getOrDefault(com.funkyclip.app.data.AiPromptClipFinder.Provider.GEMINI); fun setAiProvider(context: Context, value: com.funkyclip.app.data.AiPromptClipFinder.Provider) { prefs(context).edit().putString("ai_provider", value.name).apply() }; fun getAiApiKey(context: Context): String = prefs(context).getString("ai_api_key", "") ?: ""; fun setAiApiKey(context: Context, value: String) { prefs(context).edit().putString("ai_api_key", value.trim()).apply() }; fun getAiBaseUrl(context: Context): String = prefs(context).getString("ai_base_url", "") ?: ""; fun setAiBaseUrl(context: Context, value: String) { prefs(context).edit().putString("ai_base_url", value.trim()).apply() }; fun getAiModel(context: Context): String = prefs(context).getString("ai_model", DEFAULT_AI_MODEL)?.ifBlank { DEFAULT_AI_MODEL } ?: DEFAULT_AI_MODEL; fun setAiModel(context: Context, value: String) { prefs(context).edit().putString("ai_model", value.trim().ifBlank { DEFAULT_AI_MODEL }).apply() }; fun getAiDefaultPrompt(context: Context): String = prefs(context).getString("ai_default_prompt", DEFAULT_AI_PROMPT)?.ifBlank { DEFAULT_AI_PROMPT } ?: DEFAULT_AI_PROMPT; fun setAiDefaultPrompt(context: Context, value: String) { prefs(context).edit().putString("ai_default_prompt", value.trim().ifBlank { DEFAULT_AI_PROMPT }).apply() }; fun getCropMode(context: Context): com.funkyclip.app.data.CropMode = runCatching { com.funkyclip.app.data.CropMode.valueOf(prefs(context).getString("crop_mode", "ORIGINAL") ?: "ORIGINAL") }.getOrDefault(com.funkyclip.app.data.CropMode.ORIGINAL); fun setCropMode(context: Context, value: com.funkyclip.app.data.CropMode) { prefs(context).edit().putString("crop_mode", value.name).apply() }; fun isPrefer1080p(context: Context): Boolean = prefs(context).getBoolean("prefer_1080p", false); fun setPrefer1080p(context: Context, value: Boolean) { prefs(context).edit().putBoolean("prefer_1080p", value).apply() }
    
    fun getLastYtDlpUpdate(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_YTDLP_UPDATE, "Never updated (bundled)")
            ?: "Never updated (bundled)"
    }
}
