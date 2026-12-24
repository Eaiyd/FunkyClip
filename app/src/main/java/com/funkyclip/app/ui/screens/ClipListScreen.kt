package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.funkyclip.app.core.ReplayRanker
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.TimeUtils
import com.funkyclip.app.data.ClipDraft
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.components.StatusPill
import com.funkyclip.app.ui.components.StickyPillCtaBar
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipListScreen(
    state: FunkyUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddClip: () -> Unit,
    onDeleteClip: (String) -> Unit,
    onUpdateClipRange: (clipId: String, startSec: Long, endSec: Long) -> Unit,
    onUpdateClipCropPosition: (clipId: String, position: Float) -> Unit,
    onStartDownloads: () -> Unit,
    onPreviewMoment: (videoUrl: String, startSeconds: Long) -> Unit
) {
    val meta = state.videoMetadata ?: return
    val haptics = LocalHapticFeedback.current

    var editingClipId by remember { mutableStateOf<String?>(null) }
    var editingStart by remember { mutableStateOf(true) }
    var dialogText by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf<String?>(null) }

    val estBytes = state.estimatedTotalSizeMb * 1024L * 1024L
    val hasEnoughSpace = state.freeStorageBytes == 0L ||
        state.freeStorageBytes >= (estBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)
    val activeTimelinePoints = if (meta.heatmap.isNotEmpty()) meta.heatmap else state.audioEnergyPoints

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
                        text = "Clip List",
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
            val count = state.clips.size
            StickyPillCtaBar(
                ctaText = "Download $count Clip${if (count == 1) "" else "s"}",
                enabled = state.canDownloadAll && hasEnoughSpace,
                onClick = onStartDownloads,
                leadingContent = {
                    Column {
                        Text(
                            text = "Est. ~${state.estimatedTotalSizeMb} MB • ${state.resolution.label} • ${if (hasEnoughSpace) "OK" else "Low"}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasEnoughSpace) FunkyColors.TextPrimary else FunkyColors.Error,
                            style = TabularStyle
                        )
                        Text(
                            text = "${state.aspectRatio.label} • ${StorageHelper.formatBytes(state.freeStorageBytes)} free",
                            fontSize = 11.sp,
                            color = if (hasEnoughSpace) FunkyColors.TextSecondary else FunkyColors.Error,
                            style = TabularStyle
                        )
                    }
                }
            )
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
                HeatmapTimelineCard(
                    title = state.timelineLabel,
                    heatmap = activeTimelinePoints,
                    clips = state.clips,
                    durationSeconds = meta.durationSeconds
                )
            }

            if (state.capacityWarning != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = FunkyColors.Warning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, FunkyColors.Warning.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = FunkyColors.Warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = state.capacityWarning,
                                color = FunkyColors.Warning,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.clips.size} clip${if (state.clips.size == 1) "" else "s"} • ${TimeUtils.formatDurationBadge(state.totalClipDurationSeconds)} total",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                    TextButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAddClip()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = FunkyColors.Ember,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Add Clip",
                            color = FunkyColors.Ember,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (state.listNotice != null) {
                item {
                    Text(
                        text = state.listNotice,
                        fontSize = 12.sp,
                        color = FunkyColors.Cyan
                    )
                }
            }

            items(state.clips, key = { it.id }) { clip ->
                val errorText = state.clipErrors[clip.id]
                ClipDraftCard(
                    clip = clip,
                    videoDurationSeconds = meta.durationSeconds,
                    isVerticalCrop = state.aspectRatio.isVerticalCrop,
                    errorText = errorText,
                    onPreview = { onPreviewMoment(meta.canonicalUrl, clip.startSeconds) },
                    onDelete = { onDeleteClip(clip.id) },
                    onAdjustStart = { delta ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val newStart = (clip.startSeconds + delta).coerceIn(0L, meta.durationSeconds)
                        onUpdateClipRange(clip.id, newStart, clip.endSeconds)
                    },
                    onAdjustEnd = { delta ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val newEnd = (clip.endSeconds + delta).coerceIn(0L, meta.durationSeconds)
                        onUpdateClipRange(clip.id, clip.startSeconds, newEnd)
                    },
                    onScrubRange = { newStart, newEnd ->
                        onUpdateClipRange(clip.id, newStart, newEnd)
                    },
                    onCropPanChanged = { pos ->
                        onUpdateClipCropPosition(clip.id, pos)
                    },
                    onEditStart = {
                        editingClipId = clip.id
                        editingStart = true
                        dialogText = TimeUtils.formatTimestamp(clip.startSeconds)
                        dialogError = null
                    },
                    onEditEnd = {
                        editingClipId = clip.id
                        editingStart = false
                        dialogText = TimeUtils.formatTimestamp(clip.endSeconds)
                        dialogError = null
                    }
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    val targetClip = state.clips.firstOrNull { it.id == editingClipId }
    if (targetClip != null) {
        AlertDialog(
            containerColor = FunkyColors.Surface,
            onDismissRequest = { editingClipId = null },
            title = {
                Text(
                    text = if (editingStart) "Clip #${targetClip.number} Start Time" else "Clip #${targetClip.number} End Time",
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
                        if (editingStart) {
                            onUpdateClipRange(targetClip.id, parsed, targetClip.endSeconds)
                        } else {
                            onUpdateClipRange(targetClip.id, targetClip.startSeconds, parsed)
                        }
                        editingClipId = null
                    }
                ) {
                    Text("Apply", color = FunkyColors.Ember, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingClipId = null }) {
                    Text("Cancel", color = FunkyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun HeatmapTimelineCard(
    title: String,
    heatmap: List<ReplayRanker.HeatmapPoint>,
    clips: List<ClipDraft>,
    durationSeconds: Long
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = FunkyColors.Surface,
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
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = FunkyColors.TextPrimary
                )
                Text(
                    text = "00:00 — ${TimeUtils.formatTimestamp(durationSeconds)}",
                    fontSize = 11.sp,
                    color = FunkyColors.TextSecondary,
                    style = TabularStyle
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .background(FunkyColors.SurfaceVariant, RoundedCornerShape(10.dp))
            ) {
                val safeDuration = durationSeconds.coerceAtLeast(1L).toFloat()

                if (heatmap.isNotEmpty()) {
                    val linePath = Path()
                    val fillPath = Path()
                    fillPath.moveTo(0f, size.height)

                    heatmap.forEachIndexed { idx, pt ->
                        val x = ((pt.startSeconds + pt.endSeconds) / 2.0 / safeDuration).toFloat()
                            .coerceIn(0f, 1f) * size.width
                        val y = size.height - (pt.value.toFloat().coerceIn(0f, 1f) * (size.height - 8f))
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }

                    fillPath.lineTo(size.width, size.height)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        color = FunkyColors.Cyan.copy(alpha = 0.30f)
                    )
                    drawPath(
                        path = linePath,
                        color = FunkyColors.Cyan,
                        style = Stroke(
                            width = 3f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                clips.forEach { clip ->
                    val startX = (clip.startSeconds.toFloat() / safeDuration).coerceIn(0f, 1f) * size.width
                    val endX = (clip.endSeconds.toFloat() / safeDuration).coerceIn(0f, 1f) * size.width
                    val blockW = (endX - startX).coerceAtLeast(4f)
                    drawRect(
                        color = FunkyColors.Ember.copy(alpha = 0.42f),
                        topLeft = Offset(startX, 0f),
                        size = Size(blockW, size.height)
                    )
                    drawLine(
                        color = FunkyColors.Ember,
                        start = Offset(startX, 0f),
                        end = Offset(startX, size.height),
                        strokeWidth = 2f
                    )
                }
            }
        }
    }
}

@Composable
private fun ClipDraftCard(
    clip: ClipDraft,
    videoDurationSeconds: Long,
    isVerticalCrop: Boolean,
    errorText: String?,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
    onAdjustStart: (Long) -> Unit,
    onAdjustEnd: (Long) -> Unit,
    onScrubRange: (Long, Long) -> Unit,
    onCropPanChanged: (Float) -> Unit,
    onEditStart: () -> Unit,
    onEditEnd: () -> Unit
) {
    var showFineTrim by remember(clip.id) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = FunkyColors.Surface,
        border = BorderStroke(
            width = if (errorText != null) 1.5.dp else 1.dp,
            color = if (errorText != null) FunkyColors.Error else FunkyColors.Divider
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(text = "#${clip.number}", accentColor = FunkyColors.Ember)
                    if (clip.viralScore != null) {
                        StatusPill(text = "AI ${clip.viralScore}", accentColor = FunkyColors.Cyan)
                    } else if (clip.isPeakReplay) {
                        StatusPill(text = "Peak Replay", accentColor = FunkyColors.Cyan)
                    } else if (clip.isAudioEnergyPeak) {
                        StatusPill(text = "Energy Peak", accentColor = FunkyColors.Cyan)
                    }
                    StatusPill(
                        text = "${clip.durationSeconds}s",
                        accentColor = if (errorText == null) FunkyColors.TextSecondary else FunkyColors.Error
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showFineTrim = !showFineTrim },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Fine trim & crop",
                            tint = if (showFineTrim) FunkyColors.Ember else FunkyColors.TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onPreview,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Preview clip moment",
                            tint = FunkyColors.Cyan
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete clip",
                            tint = FunkyColors.TextSecondary
                        )
                    }
                }
            }

            if (!clip.viralReason.isNullOrBlank()) {
                Text(
                    text = "Hook: ${clip.viralReason}",
                    fontSize = 12.sp,
                    color = FunkyColors.Cyan
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniStepper(text = "-5s", onClick = { onAdjustStart(-5L) })
                TimeChip(
                    seconds = clip.startSeconds,
                    modifier = Modifier.weight(1f),
                    onClick = onEditStart
                )
                MiniStepper(text = "+5s", onClick = { onAdjustStart(5L) })

                Text("→", color = FunkyColors.TextSecondary, fontSize = 14.sp)

                MiniStepper(text = "-5s", onClick = { onAdjustEnd(-5L) })
                TimeChip(
                    seconds = clip.endSeconds,
                    modifier = Modifier.weight(1f),
                    onClick = onEditEnd
                )
                MiniStepper(text = "+5s", onClick = { onAdjustEnd(5L) })
            }

            if (showFineTrim) {
                val maxDur = videoDurationSeconds.coerceAtLeast(1L).toFloat()
                val curStart = clip.startSeconds.toFloat().coerceIn(0f, maxDur)
                val curEnd = clip.endSeconds.toFloat().coerceIn(curStart, maxDur)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Timeline scrubber (${TimeUtils.formatTimestamp(clip.startSeconds)} → ${TimeUtils.formatTimestamp(clip.endSeconds)})",
                        fontSize = 11.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                    RangeSlider(
                        value = curStart..curEnd,
                        onValueChange = { range ->
                            val s = range.start.roundToLong().coerceIn(0L, videoDurationSeconds)
                            val e = range.endInclusive.roundToLong().coerceIn(s, videoDurationSeconds)
                            onScrubRange(s, e)
                        },
                        valueRange = 0f..maxDur,
                        colors = SliderDefaults.colors(
                            thumbColor = FunkyColors.Ember,
                            activeTrackColor = FunkyColors.Ember,
                            inactiveTrackColor = FunkyColors.SurfaceVariant
                        )
                    )
                    if (isVerticalCrop) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("9:16 pan", fontSize = 11.sp, color = FunkyColors.TextSecondary)
                            Text(
                                text = when {
                                    clip.cropPosition < 0.35f -> "Left"
                                    clip.cropPosition > 0.65f -> "Right"
                                    else -> "Center"
                                },
                                fontSize = 11.sp,
                                color = FunkyColors.Ember,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Slider(
                            value = clip.cropPosition,
                            onValueChange = onCropPanChanged,
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = FunkyColors.Cyan,
                                activeTrackColor = FunkyColors.Cyan,
                                inactiveTrackColor = FunkyColors.SurfaceVariant
                            )
                        )
                    }
                }
            }

            if (errorText != null) {
                Text(
                    text = errorText,
                    color = FunkyColors.Error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            } else if (clip.endSeconds > videoDurationSeconds) {
                Text(
                    text = "End time exceeds ${TimeUtils.formatTimestamp(videoDurationSeconds)}",
                    color = FunkyColors.Error,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun TimeChip(seconds: Long, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = FunkyColors.SurfaceVariant,
        modifier = modifier
            .height(40.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = TimeUtils.formatTimestamp(seconds),
                color = FunkyColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = TabularStyle
            )
        }
    }
}

@Composable
private fun MiniStepper(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = FunkyColors.SurfaceVariant,
        border = BorderStroke(1.dp, FunkyColors.Divider),
        modifier = Modifier
            .size(width = 34.dp, height = 40.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                color = FunkyColors.TextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                style = TabularStyle
            )
        }
    }
}
