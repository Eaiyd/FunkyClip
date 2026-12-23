package com.funkyclip.app.data

import android.net.Uri
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.ReplayRanker

enum class AspectRatioOption(val label: String, val isVerticalCrop: Boolean) {
    ORIGINAL_16_9("Original 16:9", false),
    CROP_9_16("Center-crop 9:16", true)
}

data class VideoMetadata(
    val videoId: String,
    val canonicalUrl: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long,
    val heatmap: List<ReplayRanker.HeatmapPoint> = emptyList()
) {
    val hasReplayData: Boolean get() = heatmap.isNotEmpty()
}

data class ClipDraft(
    val id: String,
    val number: Int,
    val startSeconds: Long,
    val endSeconds: Long,
    val isPeakReplay: Boolean = false,
    val avgReplayScore: Double = 0.0
) {
    val durationSeconds: Long get() = (endSeconds - startSeconds).coerceAtLeast(0L)
}

data class SavedClipResult(
    val fileName: String,
    val contentUri: Uri,
    val sizeBytes: Long,
    val displayPath: String = "Downloads/FunkyClip/$fileName"
)

sealed interface ClipTaskStatus {
    data object Queued : ClipTaskStatus
    data class Running(
        val percent: Int,
        val stageText: String,
        val etaSeconds: Long? = null
    ) : ClipTaskStatus
    data class Completed(val result: SavedClipResult) : ClipTaskStatus
    data class Failed(val error: ErrorClassifier.ClassifiedError) : ClipTaskStatus
    data object Cancelled : ClipTaskStatus
}

data class ClipQueueItem(
    val clipId: String,
    val number: Int,
    val startSeconds: Long,
    val endSeconds: Long,
    val aspectRatio: AspectRatioOption,
    val fileName: String,
    val status: ClipTaskStatus = ClipTaskStatus.Queued
)

data class QueueProgressState(
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
    val items: List<ClipQueueItem> = emptyList(),
    val metadata: VideoMetadata? = null,
    val aspectRatio: AspectRatioOption = AspectRatioOption.ORIGINAL_16_9
) {
    val totalCount: Int get() = items.size
    val completedCount: Int get() = items.count { it.status is ClipTaskStatus.Completed }
    val failedCount: Int get() = items.count { it.status is ClipTaskStatus.Failed }
    val overallPercent: Int
        get() {
            if (items.isEmpty()) return 0
            val totalProgress = items.sumOf { item ->
                when (val s = item.status) {
                    is ClipTaskStatus.Completed -> 100
                    is ClipTaskStatus.Running -> s.percent.coerceIn(0, 99)
                    else -> 0
                }
            }
            return (totalProgress / items.size).coerceIn(0, 100)
        }
    val hasYtDlpBlockError: Boolean
        get() = items.any {
            val s = it.status
            s is ClipTaskStatus.Failed && s.error.suggestUpdateYtdlp
        }
}

enum class AppScreen {
    HOME,
    CLIP_SETTINGS,
    CLIP_LIST,
    DOWNLOAD_PROGRESS,
    SETTINGS
}
