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
import com.funkyclip.app.data.DownloadState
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
import kotlinx.coroutines.launch

/**
 * Foreground service that runs a Step 1 clip download reliably even if the user leaves the app.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    @Volatile
    private var cancelRequested = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelRequested = true
                YouTubeRepository.cancelActiveDownload()
                downloadJob?.cancel()
                _downloadState.value = DownloadState.Cancelled
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val videoId = intent.getStringExtra(EXTRA_VIDEO_ID) ?: return START_NOT_STICKY
                val canonicalUrl = intent.getStringExtra(EXTRA_CANONICAL_URL) ?: return START_NOT_STICKY
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "YouTube Video"
                val channel = intent.getStringExtra(EXTRA_CHANNEL) ?: "YouTube"
                val thumb = intent.getStringExtra(EXTRA_THUMBNAIL)
                val duration = intent.getLongExtra(EXTRA_DURATION, 0L)
                val startSec = intent.getLongExtra(EXTRA_START_SEC, 0L)
                val endSec = intent.getLongExtra(EXTRA_END_SEC, 30L)

                val metadata = VideoMetadata(
                    videoId = videoId,
                    canonicalUrl = canonicalUrl,
                    title = title,
                    channelName = channel,
                    thumbnailUrl = thumb,
                    durationSeconds = duration
                )
                val fileName = ClipValidator.buildOutputFileName(title, videoId, startSec, endSec)

                cancelRequested = false
                val notification = buildNotification("Preparing clip...", 0, indeterminate = true)
                startForegroundCompat(notification)

                _downloadState.value = DownloadState.Running(
                    progressPercent = 0,
                    statusText = "Preparing download...",
                    etaSeconds = null,
                    fileName = fileName
                )

                downloadJob?.cancel()
                downloadJob = serviceScope.launch {
                    val result = YouTubeRepository.downloadSection(
                        context = applicationContext,
                        metadata = metadata,
                        startSeconds = startSec,
                        endSeconds = endSec
                    ) { percent, eta, status ->
                        if (!cancelRequested) {
                            _downloadState.value = DownloadState.Running(
                                progressPercent = percent,
                                statusText = status,
                                etaSeconds = eta,
                                fileName = fileName
                            )
                            updateNotification(
                                text = "FunkyClip: $status",
                                percent = percent,
                                indeterminate = percent == 0
                            )
                        }
                    }

                    if (cancelRequested) {
                        _downloadState.value = DownloadState.Cancelled
                    } else if (result.isSuccess) {
                        val saved = result.getOrThrow()
                        _downloadState.value = DownloadState.Completed(saved)
                        notifyFinished("Saved to ${saved.displayPath}")
                    } else {
                        val raw = result.exceptionOrNull()?.message ?: "Download failed."
                        val classified = ErrorClassifier.classify(raw)
                        _downloadState.value = if (classified.kind == ErrorClassifier.Kind.CANCELLED) {
                            DownloadState.Cancelled
                        } else {
                            DownloadState.Failed(classified)
                        }
                        if (classified.kind != ErrorClassifier.Kind.CANCELLED) {
                            notifyFinished(classified.headline)
                        }
                    }

                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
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

        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL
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

        const val ACTION_START = "com.funkyclip.app.action.START_DOWNLOAD"
        const val ACTION_CANCEL = "com.funkyclip.app.action.CANCEL_DOWNLOAD"

        private const val EXTRA_VIDEO_ID = "video_id"
        private const val EXTRA_CANONICAL_URL = "canonical_url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_CHANNEL = "channel"
        private const val EXTRA_THUMBNAIL = "thumbnail"
        private const val EXTRA_DURATION = "duration"
        private const val EXTRA_START_SEC = "start_sec"
        private const val EXTRA_END_SEC = "end_sec"

        private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
        val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

        fun resetState() {
            if (_downloadState.value !is DownloadState.Running) {
                _downloadState.value = DownloadState.Idle
            }
        }

        fun start(
            context: Context,
            metadata: VideoMetadata,
            startSeconds: Long,
            endSeconds: Long
        ) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VIDEO_ID, metadata.videoId)
                putExtra(EXTRA_CANONICAL_URL, metadata.canonicalUrl)
                putExtra(EXTRA_TITLE, metadata.title)
                putExtra(EXTRA_CHANNEL, metadata.channelName)
                putExtra(EXTRA_THUMBNAIL, metadata.thumbnailUrl)
                putExtra(EXTRA_DURATION, metadata.durationSeconds)
                putExtra(EXTRA_START_SEC, startSeconds)
                putExtra(EXTRA_END_SEC, endSeconds)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
