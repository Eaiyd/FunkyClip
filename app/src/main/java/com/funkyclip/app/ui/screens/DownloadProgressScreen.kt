package com.funkyclip.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.TimeUtils
import com.funkyclip.app.data.ClipQueueItem
import com.funkyclip.app.data.ClipTaskStatus
import com.funkyclip.app.data.QueueProgressState
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.components.StatusPill
import com.funkyclip.app.ui.components.StickyPillCtaBar
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadProgressScreen(
    state: FunkyUiState,
    queueState: QueueProgressState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onPauseQueue: () -> Unit,
    onResumeQueue: () -> Unit,
    onCancelAll: () -> Unit,
    onRetryClip: (String) -> Unit,
    onUpdateYtDlp: () -> Unit,
    onDone: () -> Unit,
    onPlayClip: (Uri) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var logCopied by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = FunkyColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = FunkyColors.Background,
                    titleContentColor = FunkyColors.TextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = FunkyColors.TextPrimary
                        )
                    }
                },
                title = {
                    Text(
                        text = "Download Progress",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = FunkyColors.TextPrimary
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (!queueState.isRunning && queueState.items.isNotEmpty()) {
                StickyPillCtaBar(
                    ctaText = if (queueState.isPaused && queueState.hasPendingItems) {
                        "Resume Queue"
                    } else {
                        "Done — Back to Home"
                    },
                    enabled = true,
                    onClick = if (queueState.isPaused && queueState.hasPendingItems) {
                        onResumeQueue
                    } else {
                        onDone
                    }
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = FunkyColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${queueState.completedCount} of ${queueState.totalCount} completed",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = FunkyColors.TextPrimary,
                                style = TabularStyle
                            )
                            Text(
                                text = "${queueState.overallPercent}%",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (queueState.completedCount == queueState.totalCount && queueState.totalCount > 0) {
                                    FunkyColors.Success
                                } else {
                                    FunkyColors.Ember
                                },
                                style = TabularStyle
                            )
                        }

                        LinearProgressIndicator(
                            progress = { (queueState.overallPercent / 100f).coerceIn(0f, 1f) },
                            color = if (queueState.completedCount == queueState.totalCount && queueState.totalCount > 0) {
                                FunkyColors.Success
                            } else {
                                FunkyColors.Ember
                            },
                            trackColor = FunkyColors.SurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(queueState.activeStrategyLabel, FunkyColors.Cyan)
                            StatusPill(queueState.resolution.label, FunkyColors.TextSecondary)
                            if (queueState.includeCaptions) {
                                StatusPill("CC", FunkyColors.Ember)
                            }
                        }

                        Text(
                            text = when {
                                queueState.isRunning -> "Safe to leave the app — live speed & ETA appear in your notification."
                                queueState.isPaused -> "Queue paused & saved. You can resume even after closing the app."
                                queueState.isCancelled -> "Queue cancelled. Temporary files were cleaned up."
                                else -> "Queue finished (${queueState.aspectRatio.label})."
                            },
                            fontSize = 12.sp,
                            color = FunkyColors.TextSecondary
                        )

                        if (queueState.isRunning) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onPauseQueue,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, FunkyColors.Ember.copy(alpha = 0.6f)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp), tint = FunkyColors.Ember)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pause", color = FunkyColors.Ember)
                                }
                                OutlinedButton(
                                    onClick = onCancelAll,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, FunkyColors.Divider),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Cancel All", color = FunkyColors.TextPrimary)
                                }
                            }
                        } else if (queueState.isPaused && queueState.hasPendingItems) {
                            OutlinedButton(
                                onClick = onCancelAll,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, FunkyColors.Divider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Discard Saved Queue", color = FunkyColors.TextSecondary)
                            }
                        }
                    }
                }
            }

            if (queueState.hasYtDlpBlockError) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = FunkyColors.Warning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, FunkyColors.Warning.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "YouTube blocked this request. Try updating yt-dlp and retrying.",
                                color = FunkyColors.Warning,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Button(
                                onClick = onUpdateYtDlp,
                                enabled = !state.isUpdatingYtDlp,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FunkyColors.Warning,
                                    contentColor = Color(0xFF1A1600)
                                )
                            ) {
                                Icon(Icons.Rounded.Update, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (state.isUpdatingYtDlp) "Updating..." else "Update yt-dlp",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            if (state.ytDlpUpdateMessage != null) {
                item {
                    Text(
                        text = state.ytDlpUpdateMessage,
                        fontSize = 12.sp,
                        color = FunkyColors.Cyan
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(state.errorLogText))
                            logCopied = true
                        },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, FunkyColors.Cyan.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = FunkyColors.Cyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (logCopied) "Log Copied" else "Copy Full Log", color = FunkyColors.Cyan, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onUpdateYtDlp,
                        enabled = !state.isUpdatingYtDlp,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, FunkyColors.Warning.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Update, contentDescription = null, tint = FunkyColors.Warning, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isUpdatingYtDlp) "Updating..." else "Force Update yt-dlp", color = FunkyColors.Warning, fontSize = 12.sp)
                    }
                }
            }

            items(queueState.items, key = { it.clipId }) { item ->
                QueueClipCard(
                    item = item,
                    onRetry = { onRetryClip(item.clipId) },
                    onPlay = onPlayClip
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun QueueClipCard(
    item: ClipQueueItem,
    onRetry: () -> Unit,
    onPlay: (Uri) -> Unit
) {
    var showRawError by remember(item.clipId) { mutableStateOf(false) }
    val status = item.status
    val borderColor = when (status) {
        is ClipTaskStatus.Completed -> FunkyColors.Success.copy(alpha = 0.6f)
        is ClipTaskStatus.Failed -> FunkyColors.Error
        is ClipTaskStatus.Running -> FunkyColors.Ember.copy(alpha = 0.6f)
        is ClipTaskStatus.Paused -> FunkyColors.Warning.copy(alpha = 0.5f)
        else -> FunkyColors.Divider
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = FunkyColors.Surface,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(text = "#${item.number}", accentColor = FunkyColors.Ember)
                    Text(
                        text = "${TimeUtils.formatTimestamp(item.startSeconds)} - ${TimeUtils.formatTimestamp(item.endSeconds)}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary,
                        style = TabularStyle
                    )
                }

                when (status) {
                    is ClipTaskStatus.Queued -> StatusPill("Waiting...", FunkyColors.TextSecondary)
                    is ClipTaskStatus.Paused -> StatusPill("Paused", FunkyColors.Warning)
                    is ClipTaskStatus.Running -> Text(
                        text = "${status.percent}%",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = FunkyColors.Ember,
                        style = TabularStyle
                    )
                    is ClipTaskStatus.Completed -> Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Done",
                        tint = FunkyColors.Success,
                        modifier = Modifier.size(22.dp)
                    )
                    is ClipTaskStatus.Failed -> Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Failed",
                        tint = FunkyColors.Error,
                        modifier = Modifier.size(22.dp)
                    )
                    is ClipTaskStatus.Cancelled -> StatusPill("Cancelled", FunkyColors.TextSecondary)
                }
            }

            when (status) {
                is ClipTaskStatus.Running -> {
                    LinearProgressIndicator(
                        progress = { (status.percent / 100f).coerceIn(0f, 1f) },
                        color = FunkyColors.Ember,
                        trackColor = FunkyColors.SurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    val speedPart = status.speedText?.let { " • $it" } ?: ""
                    val etaPart = status.etaSeconds?.let { " • ETA ${it}s" } ?: ""
                    Text(
                        text = status.stageText + speedPart + etaPart,
                        fontSize = 12.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                }

                is ClipTaskStatus.Completed -> {
                    Text(
                        text = "Saved to Downloads/FunkyClip (${StorageHelper.formatBytes(status.result.sizeBytes)})",
                        fontSize = 12.sp,
                        color = FunkyColors.Success,
                        style = TabularStyle
                    )
                    OutlinedButton(
                        onClick = { onPlay(status.result.contentUri) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, FunkyColors.Success.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = FunkyColors.Success,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Play Clip", color = FunkyColors.Success, fontSize = 13.sp)
                    }
                }

                is ClipTaskStatus.Failed -> {
                    Text(
                        text = status.error.headline,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.Error
                    )
                    Text(
                        text = status.error.guidance,
                        fontSize = 12.sp,
                        color = FunkyColors.TextSecondary,
                        lineHeight = 17.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FunkyColors.Ember,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry Clip", fontSize = 13.sp)
                        }
                        TextButton(onClick = { showRawError = !showRawError }) {
                            Text(
                                text = if (showRawError) "Hide Details" else "Details",
                                color = FunkyColors.Cyan,
                                fontSize = 13.sp
                            )
                        }
                    }
                    if (showRawError) {
                        Text(
                            text = status.error.rawDetail,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = FunkyColors.TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FunkyColors.LogBackground)
                                .padding(10.dp)
                        )
                    }
                }

                is ClipTaskStatus.Cancelled -> {
                    OutlinedButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, FunkyColors.Divider)
                    ) {
                        Text("Retry Clip", color = FunkyColors.TextPrimary, fontSize = 13.sp)
                    }
                }

                is ClipTaskStatus.Queued, is ClipTaskStatus.Paused -> {}
            }
        }
    }
}
