package com.funkyclip.app.data

import android.net.Uri
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.ReplayRanker

enum class AspectRatioOption(val label: String, val isVerticalCrop: Boolean) {
    ORIGINAL_16_9("Original 16:9", false),
    CROP_9_16("Vertical 9:16", true)
}
enum class CropMode(val label: String) { ORIGINAL("Original"), SHORTS_CENTER("9:16 Center"), SHORTS_AI_FACE_TRACK("9:16 Auto-Track") }

enum class ResolutionOption(val label: String, val maxHeight: Int, val verticalWidth: Int, val verticalHeight: Int) {
    P480("480p", 480, 480, 854),
    P720("720p", 720, 720, 1280),
    P1080("1080p", 1080, 1080, 1920)
}

enum class DownloadMode(val label: String, val subtitle: String) {
    AUTO("Auto (Smart)", "Download-once for short videos with 3+ clips, stream cache for long videos"),
    STREAM_CACHE("Stream Cache", "Caches link once, downloads only clip segments"),
    DOWNLOAD_ONCE("Download Once", "Downloads source once, slices all clips locally")
}

data class ChapterItem(
    val title: String,
    val startSeconds: Long,
    val endSeconds: Long
)

data class VideoMetadata(
    val videoId: String,
    val canonicalUrl: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long,
    val heatmap: List<ReplayRanker.HeatmapPoint> = emptyList(),
    val chapters: List<ChapterItem> = emptyList()
) {
    val hasReplayData: Boolean get() = heatmap.isNotEmpty()
}

data class ClipDraft(
    val id: String,
    val number: Int,
    val startSeconds: Long,
    val endSeconds: Long,
    val isPeakReplay: Boolean = false,
    val isLockedHeatmapPeak: Boolean = false,
    val avgReplayScore: Double = 0.0,
    val cropPosition: Float = 0.5f,
    val viralScore: Int? = null,
    val viralReason: String? = null,
    val isAudioEnergyPeak: Boolean = false,
    val isCommentPeak: Boolean = false,
    val hookTitle: String? = null,
    val hookScore: Int? = null,
    val emotionScore: Int? = null,
    val clarityScore: Int? = null,
    val needsContext: Boolean = false,
    val deadAirRatio: Float? = null,
    val feedbackVote: Int = 0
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
    data object Paused : ClipTaskStatus
    data class Running(
        val percent: Int,
        val stageText: String,
        val etaSeconds: Long? = null,
        val speedText: String? = null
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
    val resolution: ResolutionOption = ResolutionOption.P720,
    val cropPosition: Float = 0.5f,
    val includeCaptions: Boolean = false,
    val status: ClipTaskStatus = ClipTaskStatus.Queued
)

data class QueueProgressState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isCancelled: Boolean = false,
    val items: List<ClipQueueItem> = emptyList(),
    val metadata: VideoMetadata? = null,
    val aspectRatio: AspectRatioOption = AspectRatioOption.ORIGINAL_16_9,
    val resolution: ResolutionOption = ResolutionOption.P720,
    val downloadMode: DownloadMode = DownloadMode.AUTO,
    val activeStrategyLabel: String = "Auto",
    val includeCaptions: Boolean = false
) {
    val totalCount: Int get() = items.size
    val completedCount: Int get() = items.count { it.status is ClipTaskStatus.Completed }
    val failedCount: Int get() = items.count { it.status is ClipTaskStatus.Failed }
    val hasPendingItems: Boolean
        get() = items.any {
            it.status is ClipTaskStatus.Queued ||
                it.status is ClipTaskStatus.Paused ||
                it.status is ClipTaskStatus.Failed
        }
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
