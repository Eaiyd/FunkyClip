package com.funkyclip.app.core

import android.content.Context
import android.net.Uri
import com.funkyclip.app.data.AspectRatioOption
import com.funkyclip.app.data.ClipQueueItem
import com.funkyclip.app.data.ClipTaskStatus
import com.funkyclip.app.data.DownloadMode
import com.funkyclip.app.data.QueueProgressState
import com.funkyclip.app.data.ResolutionOption
import com.funkyclip.app.data.SavedClipResult
import com.funkyclip.app.data.VideoMetadata
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists the clip queue in SharedPreferences so users can pause or resume
 * interrupted queues even after Android kills the app.
 */
object QueueStore {
    private const val PREFS_NAME = "funkyclip_prefs"
    private const val KEY_SAVED_QUEUE = "saved_queue_json"

    fun save(context: Context, state: QueueProgressState) {
        val meta = state.metadata ?: return
        if (state.items.isEmpty()) {
            clear(context)
            return
        }
        try {
            val root = JSONObject().apply {
                put("isPaused", state.isPaused)
                put("isCancelled", state.isCancelled)
                put("aspectRatio", state.aspectRatio.name)
                put("resolution", state.resolution.name)
                put("downloadMode", state.downloadMode.name)
                put("activeStrategyLabel", state.activeStrategyLabel)
                put("includeCaptions", state.includeCaptions)
                put("metadata", JSONObject().apply {
                    put("videoId", meta.videoId)
                    put("canonicalUrl", meta.canonicalUrl)
                    put("title", meta.title)
                    put("channelName", meta.channelName)
                    put("thumbnailUrl", meta.thumbnailUrl ?: "")
                    put("durationSeconds", meta.durationSeconds)
                })
                val arr = JSONArray()
                state.items.forEach { item ->
                    val statusObj = JSONObject()
                    when (val s = item.status) {
                        is ClipTaskStatus.Completed -> {
                            statusObj.put("type", "COMPLETED")
                            statusObj.put("fileName", s.result.fileName)
                            statusObj.put("contentUri", s.result.contentUri.toString())
                            statusObj.put("sizeBytes", s.result.sizeBytes)
                            statusObj.put("displayPath", s.result.displayPath)
                        }
                        is ClipTaskStatus.Failed -> {
                            statusObj.put("type", "FAILED")
                            statusObj.put("rawDetail", s.error.rawDetail)
                        }
                        is ClipTaskStatus.Cancelled -> statusObj.put("type", "CANCELLED")
                        is ClipTaskStatus.Paused -> statusObj.put("type", "PAUSED")
                        is ClipTaskStatus.Running -> statusObj.put("type", "PAUSED")
                        is ClipTaskStatus.Queued -> statusObj.put("type", "QUEUED")
                    }
                    arr.put(JSONObject().apply {
                        put("clipId", item.clipId)
                        put("number", item.number)
                        put("startSeconds", item.startSeconds)
                        put("endSeconds", item.endSeconds)
                        put("aspectRatio", item.aspectRatio.name)
                        put("fileName", item.fileName)
                        put("resolution", item.resolution.name)
                        put("cropPosition", item.cropPosition.toDouble())
                        put("includeCaptions", item.includeCaptions)
                        put("status", statusObj)
                    })
                }
                put("items", arr)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SAVED_QUEUE, root.toString())
                .apply()
        } catch (_: Exception) {
        }
    }

    fun load(context: Context): QueueProgressState? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_QUEUE, null) ?: return null
        return try {
            val root = JSONObject(raw)
            val metaJson = root.getJSONObject("metadata")
            val meta = VideoMetadata(
                videoId = metaJson.getString("videoId"),
                canonicalUrl = metaJson.getString("canonicalUrl"),
                title = metaJson.getString("title"),
                channelName = metaJson.optString("channelName", "YouTube"),
                thumbnailUrl = metaJson.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                durationSeconds = metaJson.optLong("durationSeconds", 0L)
            )
            val aspectRatio = enumOrDefault(root.optString("aspectRatio"), AspectRatioOption.ORIGINAL_16_9)
            val resolution = enumOrDefault(root.optString("resolution"), ResolutionOption.P720)
            val downloadMode = enumOrDefault(root.optString("downloadMode"), DownloadMode.AUTO)
            val arr = root.getJSONArray("items")
            val items = mutableListOf<ClipQueueItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val statusObj = obj.optJSONObject("status")
                val status = when (statusObj?.optString("type")) {
                    "COMPLETED" -> ClipTaskStatus.Completed(
                        SavedClipResult(
                            fileName = statusObj.optString("fileName"),
                            contentUri = Uri.parse(statusObj.optString("contentUri")),
                            sizeBytes = statusObj.optLong("sizeBytes", 0L),
                            displayPath = statusObj.optString("displayPath")
                        )
                    )
                    "FAILED" -> ClipTaskStatus.Failed(
                        ErrorClassifier.classify(statusObj.optString("rawDetail", "Download failed."))
                    )
                    "CANCELLED" -> ClipTaskStatus.Cancelled
                    "PAUSED" -> ClipTaskStatus.Paused
                    else -> ClipTaskStatus.Queued
                }
                items.add(
                    ClipQueueItem(
                        clipId = obj.getString("clipId"),
                        number = obj.getInt("number"),
                        startSeconds = obj.getLong("startSeconds"),
                        endSeconds = obj.getLong("endSeconds"),
                        aspectRatio = enumOrDefault(obj.optString("aspectRatio"), aspectRatio),
                        fileName = obj.getString("fileName"),
                        resolution = enumOrDefault(obj.optString("resolution"), resolution),
                        cropPosition = obj.optDouble("cropPosition", 0.5).toFloat().coerceIn(0f, 1f),
                        includeCaptions = obj.optBoolean("includeCaptions", false),
                        status = status
                    )
                )
            }
            if (items.isEmpty()) return null
            QueueProgressState(
                isRunning = false,
                isPaused = root.optBoolean("isPaused", false) || items.any { it.status is ClipTaskStatus.Paused },
                isCancelled = root.optBoolean("isCancelled", false),
                items = items,
                metadata = meta,
                aspectRatio = aspectRatio,
                resolution = resolution,
                downloadMode = downloadMode,
                activeStrategyLabel = root.optString("activeStrategyLabel", downloadMode.label),
                includeCaptions = root.optBoolean("includeCaptions", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SAVED_QUEUE)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String, default: T): T {
        return try {
            enumValueOf<T>(name)
        } catch (_: Exception) {
            default
        }
    }
}
