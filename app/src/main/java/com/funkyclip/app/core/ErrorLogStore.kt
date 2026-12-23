package com.funkyclip.app.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Simple persistent text error log stored inside app internal filesDir.
 */
object ErrorLogStore {

    private const val FILE_NAME = "funkyclip_error_log.txt"
    private const val MAX_LOG_CHARS = 30_000
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun append(context: Context, tag: String, message: String) {
        val file = File(context.filesDir, FILE_NAME)
        val timestamp = synchronized(dateFormat) { dateFormat.format(Date()) }
        val entry = "[$timestamp] [$tag]\n$message\n\n"
        val existing = if (file.exists()) file.readText() else ""
        val combined = (entry + existing).take(MAX_LOG_CHARS)
        file.writeText(combined)
    }

    @Synchronized
    fun readAll(context: Context): String {
        val file = File(context.filesDir, FILE_NAME)
        return if (file.exists()) file.readText().trim() else ""
    }

    @Synchronized
    fun clear(context: Context) {
        val file = File(context.filesDir, FILE_NAME)
        if (file.exists()) file.delete()
    }
}
