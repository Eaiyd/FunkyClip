package com.funkyclip.app.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/**
 * Publishes a completed MP4 file into public Downloads/FunkyClip/ on all Android versions (API 26+).
 */
object MediaStorePublisher {

    const val SUBFOLDER = "FunkyClip"

    fun publishToDownloads(context: Context, sourceFile: File, desiredFileName: String): SavedClipResult {
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            throw IOException("Downloaded clip file is missing or empty.")
        }

        val finalName = if (desiredFileName.endsWith(".mp4", ignoreCase = true)) {
            desiredFileName
        } else {
            "$desiredFileName.mp4"
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalName)
                put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create file in Downloads/$SUBFOLDER.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IOException("Could not open output stream for Downloads/$SUBFOLDER.")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)

                SavedClipResult(
                    fileName = finalName,
                    contentUri = uri,
                    sizeBytes = sourceFile.length(),
                    displayPath = "Downloads/$SUBFOLDER/$finalName"
                )
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, SUBFOLDER).apply {
                if (!exists() && !mkdirs()) {
                    throw IOException("Could not create folder ${absolutePath}.")
                }
            }
            val destFile = resolveUniqueFile(targetDir, finalName)
            sourceFile.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destFile
            )
            SavedClipResult(
                fileName = destFile.name,
                contentUri = uri,
                sizeBytes = destFile.length(),
                displayPath = "Downloads/$SUBFOLDER/${destFile.name}"
            )
        }
    }

    private fun resolveUniqueFile(dir: File, name: String): File {
        val base = name.removeSuffix(".mp4")
        var candidate = File(dir, "$base.mp4")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$counter.mp4")
            counter++
        }
        return candidate
    }
}
