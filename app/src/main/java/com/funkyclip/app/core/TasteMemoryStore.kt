package com.funkyclip.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local-only store that remembers clips the user marked Thumbs Up / Thumbs Down
 * so future AI viral scoring prompts lean toward hooks that match the user's channel taste.
 */
object TasteMemoryStore {
    private const val PREFS_NAME = "funkyclip_taste_memory"
    private const val KEY_LIKED = "liked_hooks_json"
    private const val KEY_DISLIKED = "disliked_hooks_json"
    private const val MAX_ITEMS = 12

    fun recordVote(context: Context, hookOrReason: String, vote: Int) {
        val clean = hookOrReason.trim().take(70)
        if (clean.isBlank() || vote == 0) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val liked = readList(prefs.getString(KEY_LIKED, null)).toMutableList()
        val disliked = readList(prefs.getString(KEY_DISLIKED, null)).toMutableList()
        liked.removeAll { it.equals(clean, ignoreCase = true) }
        disliked.removeAll { it.equals(clean, ignoreCase = true) }
        if (vote > 0) {
            liked.add(0, clean)
        } else {
            disliked.add(0, clean)
        }
        prefs.edit()
            .putString(KEY_LIKED, JSONArray(liked.take(MAX_ITEMS)).toString())
            .putString(KEY_DISLIKED, JSONArray(disliked.take(MAX_ITEMS)).toString())
            .apply()
    }

    fun getLikedExamples(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LIKED, null)
        return readList(raw)
    }

    fun getDislikedExamples(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_DISLIKED, null)
        return readList(raw)
    }

    fun getTotalCount(context: Context): Int = getLikedExamples(context).size + getDislikedExamples(context).size

    fun buildPromptHint(context: Context): String {
        val liked = getLikedExamples(context).take(4)
        val disliked = getDislikedExamples(context).take(4)
        if (liked.isEmpty() && disliked.isEmpty()) return ""
        val parts = mutableListOf<String>()
        if (liked.isNotEmpty()) parts.add("User LIKED hooks like: ${liked.joinToString("; ")}")
        if (disliked.isNotEmpty()) parts.add("User SKIPPED weak clips like: ${disliked.joinToString("; ")}")
        return parts.joinToString(". ")
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun readList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
