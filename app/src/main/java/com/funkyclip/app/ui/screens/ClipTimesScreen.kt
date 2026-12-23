package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.TimeUtils
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.components.StatusPill
import com.funkyclip.app.ui.components.StickyPillCtaBar
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipTimesScreen(
    state: FunkyUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onTimesChanged: (startSec: Long, endSec: Long) -> Unit,
    onStartDownload: () -> Unit
) {
    val meta = state.videoMetadata ?: return
    val haptics = LocalHapticFeedback.current

    var editingStart by remember { mutableStateOf(false) }
    var editingEnd by remember { mutableStateOf(false) }
    var dialogText by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf<String?>(null) }

    val estBytes = state.estimatedSizeMb * 1024L * 1024L
    val hasEnoughSpace = state.freeStorageBytes == 0L ||
        state.freeStorageBytes >= (estBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)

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
                        text = "Manual Clip Times",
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
            StickyPillCtaBar(
                ctaText = "Download Clip",
                enabled = state.rangeError == null && hasEnoughSpace,
                onClick = onStartDownload,
                leadingContent = {
                    Column {
                        Text(
                            text = "Est. ~${state.estimatedSizeMb} MB",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasEnoughSpace) FunkyColors.TextPrimary else FunkyColors.Error,
                            style = TabularStyle
                        )
                        Text(
                            text = if (hasEnoughSpace) {
                                "OK • ${StorageHelper.formatBytes(state.freeStorageBytes)} free"
                            } else {
                                "Low storage"
                            },
                            fontSize = 11.sp,
                            color = if (hasEnoughSpace) FunkyColors.Success else FunkyColors.Error,
                            style = TabularStyle
                        )
                    }
                }
            )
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
            // Top Summary Strip
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = meta.thumbnailUrl,
                        contentDescription = meta.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 72.dp, height = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(FunkyColors.SurfaceVariant)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = meta.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FunkyColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Total: ${TimeUtils.formatTimestamp(meta.durationSeconds)} • 16:9 MP4 (720p max)",
                            fontSize = 12.sp,
                            color = FunkyColors.TextSecondary,
                            style = TabularStyle
                        )
                    }
                }
            }

            // Single Clip Card (#1)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = FunkyColors.Surface,
                border = if (state.rangeError != null) {
                    BorderStroke(1.5.dp, FunkyColors.Error)
                } else {
                    BorderStroke(1.dp, FunkyColors.Divider)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(text = "#1 Clip", accentColor = FunkyColors.Ember)
                        StatusPill(
                            text = "${state.clipDurationSeconds}s (15–90s)",
                            accentColor = if (state.rangeError == null) FunkyColors.Cyan else FunkyColors.Error
                        )
                    }

                    // Start time stepper
                    TimeStepperRow(
                        label = "Start Time",
                        seconds = state.startSeconds,
                        onMinus = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTimesChanged((state.startSeconds - 5L).coerceAtLeast(0L), state.endSeconds)
                        },
                        onPlus = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val maxStart = (meta.durationSeconds - 1L).coerceAtLeast(0L)
                            onTimesChanged((state.startSeconds + 5L).coerceAtMost(maxStart), state.endSeconds)
                        },
                        onTapTime = {
                            dialogText = TimeUtils.formatTimestamp(state.startSeconds)
                            dialogError = null
                            editingStart = true
                        }
                    )

                    // End time stepper
                    TimeStepperRow(
                        label = "End Time",
                        seconds = state.endSeconds,
                        onMinus = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTimesChanged(state.startSeconds, (state.endSeconds - 5L).coerceAtLeast(0L))
                        },
                        onPlus = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTimesChanged(
                                state.startSeconds,
                                (state.endSeconds + 5L).coerceAtMost(meta.durationSeconds)
                            )
                        },
                        onTapTime = {
                            dialogText = TimeUtils.formatTimestamp(state.endSeconds)
                            dialogError = null
                            editingEnd = true
                        }
                    )

                    // Quick length presets from start time
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15L, 30L, 45L, 60L, 90L).forEach { len ->
                            val selected = state.clipDurationSeconds == len
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) FunkyColors.Ember else FunkyColors.SurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val newEnd = (state.startSeconds + len)
                                            .coerceAtMost(meta.durationSeconds)
                                        onTimesChanged(state.startSeconds, newEnd)
                                    }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "${len}s",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.White else FunkyColors.TextPrimary,
                                        style = TabularStyle
                                    )
                                }
                            }
                        }
                    }

                    if (state.rangeError != null) {
                        Text(
                            text = state.rangeError,
                            color = FunkyColors.Error,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Text(
                text = "Tap either timestamp to type exact MM:SS (or H:MM:SS) values. Saved clips go to Downloads/FunkyClip.",
                fontSize = 12.sp,
                color = FunkyColors.TextSecondary,
                lineHeight = 18.sp
            )

            Text(
                text = "Limits: ${ClipValidator.MIN_CLIP_SECONDS}–${ClipValidator.MAX_CLIP_SECONDS} seconds per clip.",
                fontSize = 12.sp,
                color = FunkyColors.TextSecondary,
                style = TabularStyle
            )
        }
    }

    if (editingStart || editingEnd) {
        val isStart = editingStart
        AlertDialog(
            containerColor = FunkyColors.Surface,
            onDismissRequest = {
                editingStart = false
                editingEnd = false
            },
            title = {
                Text(
                    text = if (isStart) "Set Start Time" else "Set End Time",
                    color = FunkyColors.TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter MM:SS, H:MM:SS, or seconds (max ${TimeUtils.formatTimestamp(meta.durationSeconds)}).",
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                    OutlinedTextField(
                        value = dialogText,
                        onValueChange = {
                            dialogText = it
                            dialogError = null
                        },
                        singleLine = true,
                        isError = dialogError != null,
                        placeholder = { Text("01:30") },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = FunkyColors.SurfaceVariant,
                            unfocusedContainerColor = FunkyColors.SurfaceVariant,
                            focusedBorderColor = FunkyColors.Ember,
                            unfocusedBorderColor = FunkyColors.Divider,
                            focusedTextColor = FunkyColors.TextPrimary,
                            unfocusedTextColor = FunkyColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dialogError != null) {
                        Text(dialogError!!, color = FunkyColors.Error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = TimeUtils.parseTimestamp(dialogText)
                        if (parsed == null) {
                            dialogError = "Enter a valid time like 01:30 or 90."
                            return@TextButton
                        }
                        if (isStart) {
                            onTimesChanged(parsed, state.endSeconds)
                        } else {
                            onTimesChanged(state.startSeconds, parsed)
                        }
                        editingStart = false
                        editingEnd = false
                    }
                ) {
                    Text("Apply", color = FunkyColors.Ember, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        editingStart = false
                        editingEnd = false
                    }
                ) {
                    Text("Cancel", color = FunkyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun TimeStepperRow(
    label: String,
    seconds: Long,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onTapTime: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = FunkyColors.TextSecondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepButton(text = "-5s", onClick = onMinus)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = FunkyColors.SurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clickable(onClick = onTapTime)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = TimeUtils.formatTimestamp(seconds),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = FunkyColors.TextPrimary,
                        style = TabularStyle
                    )
                }
            }
            StepButton(text = "+5s", onClick = onPlus)
        }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = FunkyColors.SurfaceVariant,
        border = BorderStroke(1.dp, FunkyColors.Divider),
        modifier = Modifier
            .size(width = 64.dp, height = 48.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = FunkyColors.TextPrimary,
                style = TabularStyle
            )
        }
    }
}
