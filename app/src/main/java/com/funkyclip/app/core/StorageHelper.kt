package com.funkyclip.app.core

import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File

/**
 * Checks free device storage and manages FunkyClip temporary download directory.
 */
object StorageHelper {

    const val TEMP_DIR_NAME = "funkyclip_tmp"
    const val MIN_REQUIRED_BUFFER_BYTES = 100L * 1024L * 1024L // 100 MB safety buffer

    fun getTempDir(context: Context): File {
        val dir = File(context.cacheDir, TEMP_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getAvailableBytes(context: Context): Long {
        return try {
            val target = Environment.getExternalStorageDirectory() ?: context.filesDir
            val stat = StatFs(target.path)
            stat.availableBytes
        } catch (_: Exception) {
            try {
                StatFs(context.filesDir.path).availableBytes
            } catch (_: Exception) {
                0L
            }
        }
    }

    fun getTempDirSizeBytes(context: Context): Long {
        val dir = File(context.cacheDir, TEMP_DIR_NAME)
        if (!dir.exists()) return 0L
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    fun cleanTempDir(context: Context): Long {
        val dir = File(context.cacheDir, TEMP_DIR_NAME)
        if (!dir.exists()) return 0L
        val freed = getTempDirSizeBytes(context)
        dir.listFiles()?.forEach { it.deleteRecursively() }
        return freed
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> "%.1f GB".format(safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> "%.1f MB".format(safe / (1024.0 * 1024.0))
            safe >= 1024L -> "%.0f KB".format(safe / 1024.0)
            else -> "$safe B"
        }
    }
}
