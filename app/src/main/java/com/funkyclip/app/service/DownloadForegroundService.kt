package com.funkyclip.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.funkyclip.app.FunkyClipApp
import com.funkyclip.app.MainActivity
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.QueueStore
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.data.AspectRatioOption
import com.funkyclip.app.data.ClipDraft
import com.funkyclip.app.data.ClipQueueItem
import com.funkyclip.app.data.ClipTaskStatus
import com.funkyclip.app.data.DownloadMode
import com.funkyclip.app.data.QueueProgressState
import com.funkyclip.app.data.ResolutionOption
import com.funkyclip.app.data.VideoMetadata
import com.funkyclip.app.data.YouTubeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Foreground service with sequential multi-clip execution, live speed/ETA notifications,
 * Pause/Resume queue persistence, Cancel button, and individual per-clip retry.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var queueJob: Job? = null

    @Volatile
    private var cancelRequested = false
    @Volatile
    private var pauseRequested = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_ALL -> {
                cancelRequested = true
                pauseRequested = false
                YouTubeRepository.cancelActiveDownload()
                queueJob?.cancel()
                YouTubeRepository.clearSessionCache(deleteFiles = true)
                StorageHelper.cleanTempDir(applicationContext)
                _queueState.update { state ->
                    state.copy(
                        isRunning = false,
                        isPaused = false,
                        isCancelled = true,
                        items = state.items.map { item ->
                            if (item.status is ClipTaskStatus.Queued ||
                                item.status is ClipTaskStatus.Running ||
                                item.status is ClipTaskStatus.Paused
                            ) {
                                item.copy(status = ClipTaskStatus.Cancelled)
                            } else item
                        }
                    )
                }
                QueueStore.clear(applicationContext)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PAUSE_QUEUE -> {
                pauseRequested = true
                cancelRequested = false
                YouTubeRepository.cancelActiveDownload()
                queueJob?.cancel()
                _queueState.update { state ->
                    state.copy(
                        isRunning = false,
                        isPaused = true,
                        items = state.items.map { item ->
                            if (item.status is ClipTaskStatus.Running || item.status is ClipTaskStatus.Queued) {
                                item.copy(status = ClipTaskStatus.Paused)
                            } else item
                        }
                    )
                }
                QueueStore.save(applicationContext, _queueState.value)
                notifyFinished("Queue paused — tap Resume anytime")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_QUEUE, ACTION_RESUME_QUEUE -> {
                val state = _queueState.value
                val meta = state.metadata ?: return START_NOT_STICKY
                if (state.items.isEmpty()) return START_NOT_STICKY
                cancelRequested = false
                pauseRequested = false
                _queueState.update { current ->
                    current.copy(
                        isPaused = false,
                        isCancelled = false,
                        items = current.items.map {
                            if (it.status is ClipTaskStatus.Paused) it.copy(status = ClipTaskStatus.Queued) else it
                        }
                    )
                }
                startForegroundCompat(buildNotification("Starting queue...", 0, indeterminate = true))
                queueJob?.cancel()
                queueJob = serviceScope.launch {
                    runPendingItems(meta, onlyClipId = null)
                }
            }

            ACTION_RETRY_CLIP -> {
                val clipId = intent.getStringExtra(EXTRA_CLIP_ID) ?: return START_NOT_STICKY
                val state = _queueState.value
                val meta = state.metadata ?: return START_NOT_STICKY
                cancelRequested = false
                pauseRequested = false
                _queueState.update { current ->
                    current.copy(
                        isCancelled = false,
                        isPaused = false,
                        items = current.items.map {
                            if (it.clipId == clipId) it.copy(status = ClipTaskStatus.Queued) else it
                        }
                    )
                }
                startForegroundCompat(buildNotification("Retrying clip...", 0, indeterminate = true))
                queueJob?.cancel()
                queueJob = serviceScope.launch {
                    runPendingItems(meta, onlyClipId = clipId)
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runPendingItems(metadata: VideoMetadata, onlyClipId: String?) {
        val currentState = _queueState.value
        val strategy = YouTubeRepository.resolveStrategy(
            mode = currentState.downloadMode,
            metadata = metadata,
            clipCount = currentState.items.size
        )
        val strategyLabel = when (strategy) {
            DownloadMode.DOWNLOAD_ONCE -> "Download Once + Local Cut"
            else -> "Stream Cache"
        }
        _queueState.update {
            it.copy(
                isRunning = true,
                isPaused = false,
                isCancelled = false,
                activeStrategyLabel = strategyLabel
            )
        }
        QueueStore.save(applicationContext, _queueState.value)

        val total = _queueState.value.items.size

        for (index in 0 until total) {
            if (cancelRequested || pauseRequested) break
            val item = _queueState.value.items.getOrNull(index) ?: continue
            if (onlyClipId != null && item.clipId != onlyClipId) continue
            if (item.status is ClipTaskStatus.Completed) continue

            val clipPosition = index + 1
            updateItemStatus(item.clipId, ClipTaskStatus.Running(0, "Starting...", null, null))
            updateNotification(
                text = "Clip $clipPosition/$total • Starting...",
                percent = _queueState.value.overallPercent,
                indeterminate = false
            )

            val result = YouTubeRepository.downloadClipItem(
                context = applicationContext,
                metadata = metadata,
                item = item,
                strategy = strategy
            ) { percent, eta, speed, stage ->
                if (!cancelRequested && !pauseRequested) {
                    updateItemStatus(item.clipId, ClipTaskStatus.Running(percent, stage, eta, speed))
                    val speedPart = speed?.let { " • $it" } ?: ""
                    val etaPart = eta?.let { " • ${it}s" } ?: ""
                    updateNotification(
                        text = "Clip $clipPosition/$total ($percent%)$speedPart$etaPart",
                        percent = _queueState.value.overallPercent,
                        indeterminate = false
                    )
                }
            }

            if (pauseRequested) {
                updateItemStatus(item.clipId, ClipTaskStatus.Paused)
                break
            } else if (cancelRequested) {
                updateItemStatus(item.clipId, ClipTaskStatus.Cancelled)
                break
            } else if (result.isSuccess) {
                updateItemStatus(item.clipId, ClipTaskStatus.Completed(result.getOrThrow()))
            } else {
                val raw = result.exceptionOrNull()?.message ?: "Download failed."
                val classified = ErrorClassifier.classify(raw)
                updateItemStatus(
                    item.clipId,
                    if (classified.kind == ErrorClassifier.Kind.CANCELLED) {
                        ClipTaskStatus.Cancelled
                    } else {
                        ClipTaskStatus.Failed(classified)
                    }
                )
            }
            QueueStore.save(applicationContext, _queueState.value)
        }

        _queueState.update { it.copy(isRunning = false) }
        val finalState = _queueState.value
        if (!pauseRequested && !cancelRequested && finalState.failedCount == 0 && finalState.completedCount == finalState.totalCount) {
            YouTubeRepository.clearSessionCache(deleteFiles = true)
            QueueStore.clear(applicationContext)
        } else {
            QueueStore.save(applicationContext, finalState)
        }

        val summary = when {
            pauseRequested -> "Queue paused"
            cancelRequested -> "Downloads cancelled"
            finalState.failedCount > 0 ->
                "Finished: ${finalState.completedCount}/${finalState.totalCount} saved, ${finalState.failedCount} failed"
            else -> "All ${finalState.completedCount} clip${if (finalState.completedCount == 1) "" else "s"} saved to Downloads/FunkyClip"
        }
        notifyFinished(summary)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateItemStatus(clipId: String, status: ClipTaskStatus) {
        _queueState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.clipId == clipId) item.copy(status = status) else item
                }
            )
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: String, percent: Int, indeterminate: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE_QUEUE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, FunkyClipApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("FunkyClip")
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                pauseIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                cancelIntent
            )
            .build()
    }

    private fun updateNotification(text: String, percent: Int, indeterminate: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification(text, percent, indeterminate))
    }

    private fun notifyFinished(message: String) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, FunkyClipApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("FunkyClip")
            .setContentText(message)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(FINISHED_NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val FINISHED_NOTIFICATION_ID = 1002

        const val ACTION_START_QUEUE = "com.funkyclip.app.action.START_QUEUE"
        const val ACTION_RESUME_QUEUE = "com.funkyclip.app.action.RESUME_QUEUE"
        const val ACTION_PAUSE_QUEUE = "com.funkyclip.app.action.PAUSE_QUEUE"
        const val ACTION_RETRY_CLIP = "com.funkyclip.app.action.RETRY_CLIP"
        const val ACTION_CANCEL_ALL = "com.funkyclip.app.action.CANCEL_ALL"

        private const val EXTRA_CLIP_ID = "extra_clip_id"

        private val _queueState = MutableStateFlow(QueueProgressState())
        val queueState: StateFlow<QueueProgressState> = _queueState.asStateFlow()

        fun restoreSavedQueue(context: Context): Boolean {
            if (_queueState.value.isRunning || _queueState.value.items.isNotEmpty()) return false
            val saved = QueueStore.load(context) ?: return false
            _queueState.value = saved
            return true
        }

        fun resetState(context: Context? = null) {
            if (!_queueState.value.isRunning) {
                _queueState.value = QueueProgressState()
                context?.let { QueueStore.clear(it) }
            }
        }

        fun startQueue(
            context: Context,
            metadata: VideoMetadata,
            clips: List<ClipDraft>,
            aspectRatio: AspectRatioOption,
            resolution: ResolutionOption,
            downloadMode: DownloadMode,
            includeCaptions: Boolean
        ) {
            val queueItems = clips.map { clip ->
                ClipQueueItem(
                    clipId = clip.id,
                    number = clip.number,
                    startSeconds = clip.startSeconds,
                    endSeconds = clip.endSeconds,
                    aspectRatio = aspectRatio,
                    resolution = resolution,
                    cropPosition = clip.cropPosition,
                    includeCaptions = includeCaptions,
                    fileName = ClipValidator.buildOutputFileName(
                        title = metadata.title,
                        videoId = metadata.videoId,
                        clipNumber = clip.number,
                        startSeconds = clip.startSeconds,
                        endSeconds = clip.endSeconds,
                        isVerticalCrop = aspectRatio.isVerticalCrop,
                        resolutionLabel = resolution.label
                    ),
                    status = ClipTaskStatus.Queued
                )
            }
            val resolved = YouTubeRepository.resolveStrategy(downloadMode, metadata, clips.size)
            val newState = QueueProgressState(
                isRunning = true,
                isPaused = false,
                isCancelled = false,
                items = queueItems,
                metadata = metadata,
                aspectRatio = aspectRatio,
                resolution = resolution,
                downloadMode = downloadMode,
                activeStrategyLabel = if (resolved == DownloadMode.DOWNLOAD_ONCE) "Download Once + Local Cut" else "Stream Cache",
                includeCaptions = includeCaptions
            )
            _queueState.value = newState
            QueueStore.save(context, newState)

            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START_QUEUE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun pauseQueue(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE_QUEUE
            }
            context.startService(intent)
        }

        fun resumeQueue(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_RESUME_QUEUE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun retryClip(context: Context, clipId: String) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_RETRY_CLIP
                putExtra(EXTRA_CLIP_ID, clipId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelAll(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_ALL
            }
            context.startService(intent)
        }
    }
}
