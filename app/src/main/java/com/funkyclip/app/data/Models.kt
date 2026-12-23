package com.funkyclip.app.data

import android.net.Uri
import com.funkyclip.app.core.ErrorClassifier

data class VideoMetadata(
    val videoId: String,
    val canonicalUrl: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long
)

data class SavedClipResult(
    val fileName: String,
    val contentUri: Uri,
    val sizeBytes: Long,
    val displayPath: String = "Downloads/FunkyClip/$fileName"
)

sealed interface DownloadState {
    data object Idle : DownloadState

    data class Running(
        val progressPercent: Int,
        val statusText: String,
        val etaSeconds: Long? = null,
        val fileName: String
    ) : DownloadState

    data class Completed(
        val result: SavedClipResult
    ) : DownloadState

    data class Failed(
        val error: ErrorClassifier.ClassifiedError
    ) : DownloadState

    data object Cancelled : DownloadState
}

enum class AppScreen {
    HOME,
    CLIP_TIMES,
    DOWNLOAD_PROGRESS,
    SETTINGS
}
