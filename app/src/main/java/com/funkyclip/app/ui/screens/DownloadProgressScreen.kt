package com.funkyclip.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Update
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
import com.funkyclip.app.data.DownloadState
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.components.StatusPill
import com.funkyclip.app.ui.components.StickyPillCtaBar
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadProgressScreen(
    state: FunkyUiState,
    downloadState: DownloadState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onDone: () -> Unit,
    onPlayClip: (Uri) -> Unit
) {
    var showRawError by remember { mutableStateOf(false) }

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
            when (downloadState) {
                is DownloadState.Completed -> {
                    StickyPillCtaBar(
                        ctaText = "Done — Back to Home",
                        enabled = true,
                        onClick = onDone
                    )
                }
                is DownloadState.Failed, is DownloadState.Cancelled -> {
                    StickyPillCtaBar(
                        ctaText = "Retry Clip",
                        enabled = true,
                        onClick = onRetry
                    )
                }
                else -> {}
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (downloadState) {
                is DownloadState.Idle -> {
                    Text("Preparing download...", color = FunkyColors.TextSecondary)
                }

                is DownloadState.Running -> {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = FunkyColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Forging clip 1 of 1",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FunkyColors.TextPrimary
                                )
                                Text(
                                    text = "${downloadState.progressPercent}%",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FunkyColors.Ember,
                                    style = TabularStyle
                                )
                            }

                            LinearProgressIndicator(
                                progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                                color = FunkyColors.Ember,
                                trackColor = FunkyColors.SurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )

                            Text(
                                text = downloadState.statusText,
                                fontSize = 14.sp,
                                color = FunkyColors.TextPrimary
                            )

                            Text(
                                text = "Range: ${TimeUtils.formatTimestamp(state.startSeconds)} → ${TimeUtils.formatTimestamp(state.endSeconds)}" +
                                    (downloadState.etaSeconds?.let { " • ETA ${it}s" } ?: ""),
                                fontSize = 12.sp,
                                color = FunkyColors.TextSecondary,
                                style = TabularStyle
                            )

                            Text(
                                text = "Safe to leave the app — check your notification bar.",
                                fontSize = 12.sp,
                                color = FunkyColors.TextSecondary
                            )

                            OutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, FunkyColors.Divider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Cancel", color = FunkyColors.TextPrimary)
                            }
                        }
                    }
                }

                is DownloadState.Completed -> {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = FunkyColors.Surface,
                        border = BorderStroke(1.dp, FunkyColors.Success.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = FunkyColors.Success,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Clip Ready!",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FunkyColors.TextPrimary
                                )
                            }

                            StatusPill(
                                text = "Saved to Downloads/FunkyClip",
                                accentColor = FunkyColors.Success
                            )

                            Text(
                                text = downloadState.result.fileName,
                                fontSize = 13.sp,
                                color = FunkyColors.TextPrimary
                            )
                            Text(
                                text = "Size: ${StorageHelper.formatBytes(downloadState.result.sizeBytes)}",
                                fontSize = 12.sp,
                                color = FunkyColors.TextSecondary,
                                style = TabularStyle
                            )

                            Button(
                                onClick = { onPlayClip(downloadState.result.contentUri) },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FunkyColors.Success,
                                    contentColor = Color(0xFF062112)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Play Clip (Check Sound)", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                is DownloadState.Failed -> {
                    val err = downloadState.error
                    if (err.suggestUpdateYtdlp) {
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
                                    text = "YouTube may have blocked this request. Try updating yt-dlp and retrying.",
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

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = FunkyColors.Surface,
                        border = BorderStroke(1.dp, FunkyColors.Error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = FunkyColors.Error
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = err.headline,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = FunkyColors.Error
                                )
                            }
                            Text(
                                text = err.guidance,
                                fontSize = 13.sp,
                                color = FunkyColors.TextSecondary,
                                lineHeight = 18.sp
                            )

                            TextButton(onClick = { showRawError = !showRawError }) {
                                Text(
                                    text = if (showRawError) "Hide Details" else "Details",
                                    color = FunkyColors.Cyan
                                )
                            }

                            if (showRawError) {
                                Text(
                                    text = err.rawDetail,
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
                    }
                }

                is DownloadState.Cancelled -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = FunkyColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Download Cancelled",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = FunkyColors.TextPrimary
                            )
                            Text(
                                text = "Temporary files were cleaned up. Tap Retry Clip whenever you want to try again.",
                                fontSize = 13.sp,
                                color = FunkyColors.TextSecondary
                            )
                        }
                    }
                }
            }

            if (state.ytDlpUpdateMessage != null) {
                Text(
                    text = state.ytDlpUpdateMessage,
                    fontSize = 12.sp,
                    color = FunkyColors.Cyan
                )
            }
        }
    }
}
