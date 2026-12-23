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

    fun getLastYtDlpUpdate(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_YTDLP_UPDATE, "Never updated (bundled)")
            ?: "Never updated (bundled)"
    }
}
