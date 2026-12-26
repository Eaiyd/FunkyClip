package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke; import androidx.compose.foundation.horizontalScroll; import androidx.compose.foundation.rememberScrollState; import androidx.compose.material3.Button; import androidx.compose.material3.ButtonDefaults; import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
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
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipListScreen(
    state: FunkyUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddClip: () -> Unit,
    onAddClipAtTimestamp: (Long) -> Unit,
    onDeleteClip: (String) -> Unit,
    onVoteClipFeedback: (String, Int) -> Unit,
    onUpdateClipRange: (clipId: String, startSec: Long, endSec: Long) -> Unit,
    onUpdateClipCropPosition: (clipId: String, position: Float) -> Unit,
    onStartDownloads: () -> Unit,
    onPreviewMoment: (videoUrl: String, startSeconds: Long) -> Unit, cropMode: com.funkyclip.app.data.CropMode = state.cropMode, prefer1080p: Boolean = state.prefer1080p, aiPromptInput: String = state.aiPromptInput, isFindingAiClips: Boolean = state.isFindingAiClips, aiFinderMessage: String? = state.aiFinderMessage, onCropModeChanged: (com.funkyclip.app.data.CropMode) -> Unit = {}, onPrefer1080pChanged: (Boolean) -> Unit = {}, onAiPromptInputChanged: (String) -> Unit = {}, onFindClipsWithAi: () -> Unit = {}
) {
    val meta = state.videoMetadata ?: return
    val haptics = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var editingClipId by remember { mutableStateOf<String?>(null) }
    var editingStart by remember { mutableStateOf(true) }
    var dialogText by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf<String?>(null) }

    val estBytes = state.estimatedTotalSizeMb * 1024L * 1024L
    val hasEnoughSpace = state.freeStorageBytes == 0L || state.freeStorageBytes >= (estBytes + StorageHelper.MIN_REQUIRED_BUFFER_BYTES)
    val activeTimelinePoints = if (meta.heatmap.isNotEmpty()) meta.heatmap else state.audioEnergyPoints

    Scaffold(
        containerColor = FunkyColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FunkyColors.Background, titleContentColor = FunkyColors.TextPrimary),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = FunkyColors.TextPrimary) }
                },
                title = { Text("Clip List", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = FunkyColors.TextPrimary) }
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
                        Text("Est. ~${state.estimatedTotalSizeMb} MB • ${state.resolution.label} • ${if (hasEnoughSpace) "OK" else "Low"}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (hasEnoughSpace) FunkyColors.TextPrimary else FunkyColors.Error, style = TabularStyle)
                        Text("${state.aspectRatio.label} • ${StorageHelper.formatBytes(state.freeStorageBytes)} free", fontSize = 11.sp, color = if (hasEnoughSpace) FunkyColors.TextSecondary else FunkyColors.Error, style = TabularStyle)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                HeatmapTimelineCard(
                    title = state.timelineLabel,
                    heatmap = activeTimelinePoints,
                    clips = state.clips,
                    durationSeconds = meta.durationSeconds,
                    onUpdateClipRange = onUpdateClipRange,
                    onTapSecond = { sec ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAddClipAtTimestamp(sec)
                        scope.launch { snackbarHostState.showSnackbar("Added clip at ${TimeUtils.formatTimestamp(sec)}.") }
                    }
                )
            }

            item { Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { com.funkyclip.app.data.CropMode.values().forEach { mode -> val selected = cropMode == mode; Surface(shape = RoundedCornerShape(999.dp), color = if (selected) FunkyColors.Ember else FunkyColors.SurfaceVariant, border = BorderStroke(1.dp, if (selected) FunkyColors.Ember else FunkyColors.Divider), modifier = Modifier.clickable { onCropModeChanged(mode) }) { Text(mode.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.White else FunkyColors.TextPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) } }; Surface(shape = RoundedCornerShape(999.dp), color = if (prefer1080p) FunkyColors.Cyan.copy(alpha = 0.25f) else FunkyColors.SurfaceVariant, border = BorderStroke(1.dp, if (prefer1080p) FunkyColors.Cyan else FunkyColors.Divider), modifier = Modifier.clickable { onPrefer1080pChanged(!prefer1080p) }) { Text("1080p", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (prefer1080p) FunkyColors.Cyan else FunkyColors.TextPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) } } }; item { Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) { Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("AI Prompt Clip Finder", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary); OutlinedTextField(value = aiPromptInput, onValueChange = onAiPromptInputChanged, label = { Text("What clips should AI find?") }, minLines = 2, maxLines = 4, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Cyan, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth()); Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Craziest moments", "Funniest reactions", "Best Shorts hook").forEach { chip -> Surface(shape = RoundedCornerShape(999.dp), color = FunkyColors.SurfaceVariant, border = BorderStroke(1.dp, FunkyColors.Divider), modifier = Modifier.clickable { onAiPromptInputChanged(chip) }) { Text(chip, fontSize = 11.sp, color = FunkyColors.TextPrimary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) } } }; Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button(onClick = onFindClipsWithAi, enabled = !isFindingAiClips, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.Ember, contentColor = Color.White)) { if (isFindingAiClips) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)); Text("Finding...") } else { Text("Find with AI") } }; if (!aiFinderMessage.isNullOrBlank()) { Text(aiFinderMessage, fontSize = 12.sp, color = if (aiFinderMessage.startsWith("AI failed") || aiFinderMessage.startsWith("Please")) FunkyColors.Warning else FunkyColors.Cyan, modifier = Modifier.weight(1f)) } } } } }; if (state.capacityWarning != null) {
                item {
                    Surface(shape = RoundedCornerShape(14.dp), color = FunkyColors.Warning.copy(alpha = 0.14f), border = BorderStroke(1.dp, FunkyColors.Warning.copy(alpha = 0.6f)), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FunkyColors.Warning, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(state.capacityWarning, color = FunkyColors.Warning, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    }
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${state.clips.size} clip${if (state.clips.size == 1) "" else "s"} • ${TimeUtils.formatDurationBadge(state.totalClipDurationSeconds)} total", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextSecondary, style = TabularStyle)
                    TextButton(onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onAddClip() }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = FunkyColors.Ember, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Clip", color = FunkyColors.Ember, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (state.listNotice != null) {
                item { Text(state.listNotice, fontSize = 12.sp, color = FunkyColors.Cyan) }
            }

            items(state.clips, key = { it.id }) { clip ->
                ClipDraftCard(
                    clip = clip,
                    videoDurationSeconds = meta.durationSeconds,
                    isVerticalCrop = state.aspectRatio.isVerticalCrop,
                    errorText = state.clipErrors[clip.id],
                    onCopyHook = { text ->
                        clipboard.setText(AnnotatedString(text))
                        scope.launch { snackbarHostState.showSnackbar("Hook title copied.") }
                    },
                    onVote = { vote -> onVoteClipFeedback(clip.id, vote) },
                    onPreview = { onPreviewMoment(meta.canonicalUrl, clip.startSeconds) },
                    onDelete = { onDeleteClip(clip.id) },
                    onAdjustStart = { delta ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdateClipRange(clip.id, (clip.startSeconds + delta).coerceIn(0L, meta.durationSeconds), clip.endSeconds)
                    },
                    onAdjustEnd = { delta ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdateClipRange(clip.id, clip.startSeconds, (clip.endSeconds + delta).coerceIn(0L, meta.durationSeconds))
                    },
                    onScrubRange = { s, e -> onUpdateClipRange(clip.id, s, e) },
                    onCropPanChanged = { pos -> onUpdateClipCropPosition(clip.id, pos) },
                    onEditStart = { editingClipId = clip.id; editingStart = true; dialogText = TimeUtils.formatTimestamp(clip.startSeconds); dialogError = null },
                    onEditEnd = { editingClipId = clip.id; editingStart = false; dialogText = TimeUtils.formatTimestamp(clip.endSeconds); dialogError = null }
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
            title = { Text(if (editingStart) "Clip #${targetClip.number} Start Time" else "Clip #${targetClip.number} End Time", color = FunkyColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter MM:SS, H:MM:SS, or seconds (max ${TimeUtils.formatTimestamp(meta.durationSeconds)}).", fontSize = 13.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
                    OutlinedTextField(
                        value = dialogText, onValueChange = { dialogText = it; dialogError = null }, singleLine = true, isError = dialogError != null,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider, focusedTextColor = FunkyColors.TextPrimary, unfocusedTextColor = FunkyColors.TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dialogError != null) Text(dialogError!!, color = FunkyColors.Error, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = TimeUtils.parseTimestamp(dialogText)
                    if (parsed == null) { dialogError = "Enter a valid time like 01:30 or 90."; return@TextButton }
                    if (editingStart) onUpdateClipRange(targetClip.id, parsed, targetClip.endSeconds) else onUpdateClipRange(targetClip.id, targetClip.startSeconds, parsed)
                    editingClipId = null
                }) { Text("Apply", color = FunkyColors.Ember, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { editingClipId = null }) { Text("Cancel", color = FunkyColors.TextSecondary) } }
        )
    }
}

@Composable
private fun HeatmapTimelineCard(
    title: String,
    heatmap: List<ReplayRanker.HeatmapPoint>,
    clips: List<ClipDraft>,
    durationSeconds: Long,
    onTapSecond: (Long) -> Unit,
    onUpdateClipRange: (clipId: String, startSec: Long, endSec: Long) -> Unit
) {
    var selectedPreset by remember { mutableStateOf<Long?>(30L) }
    var selectedClipId by remember(clips) { mutableStateOf(clips.firstOrNull()?.id) }
    val activeClip = clips.firstOrNull { it.id == selectedClipId } ?: clips.firstOrNull()
    val presets = listOf(15L to "15s", 30L to "30s", 45L to "45s", 60L to "1m", null to "Custom")
    Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                Text("00:00 — ${TimeUtils.formatTimestamp(durationSeconds)}", fontSize = 11.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                presets.forEach { (dur, label) ->
                    val selected = selectedPreset == dur
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) FunkyColors.Ember.copy(alpha = 0.24f) else FunkyColors.SurfaceVariant,
                        border = BorderStroke(1.dp, if (selected) FunkyColors.Ember else FunkyColors.Divider),
                        modifier = Modifier.clickable {
                            selectedPreset = dur
                            if (dur != null && activeClip != null) {
                                val maxStart = (durationSeconds - dur).coerceAtLeast(0L)
                                val newStart = activeClip.startSeconds.coerceIn(0L, maxStart)
                                onUpdateClipRange(activeClip.id, newStart, (newStart + dur).coerceAtMost(durationSeconds))
                            }
                        }
                    ) {
                        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (selected) FunkyColors.Ember else FunkyColors.TextSecondary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .background(FunkyColors.SurfaceVariant, RoundedCornerShape(10.dp))
                    .pointerInput(durationSeconds) {
                        detectTapGestures { offset ->
                            if (size.width > 0 && durationSeconds > 0L) {
                                val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                onTapSecond((ratio * durationSeconds).roundToLong())
                            }
                        }
                    }
                    .pointerInput(durationSeconds, clips, selectedClipId, selectedPreset) {
                        var dragAccumPx = 0f
                        var dragBaseStart = 0L
                        var dragTargetId: String? = null
                        var dragDur = 30L
                        val safeDur = durationSeconds.coerceAtLeast(1L).toFloat()
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val hit = clips.firstOrNull { c ->
                                    val sx = (c.startSeconds.toFloat() / safeDur) * size.width
                                    val ex = (c.endSeconds.toFloat() / safeDur) * size.width
                                    offset.x in (sx - 12f)..(ex + 12f)
                                } ?: clips.firstOrNull { it.id == selectedClipId } ?: clips.firstOrNull()
                                if (hit != null) {
                                    selectedClipId = hit.id
                                    dragTargetId = hit.id
                                    dragBaseStart = hit.startSeconds
                                    dragDur = (selectedPreset ?: (hit.endSeconds - hit.startSeconds)).coerceIn(1L, durationSeconds.coerceAtLeast(1L))
                                    dragAccumPx = 0f
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                val id = dragTargetId ?: return@detectHorizontalDragGestures
                                if (size.width > 0 && durationSeconds > 0L) {
                                    change.consume()
                                    dragAccumPx += dragAmount
                                    val deltaSec = ((dragAccumPx / size.width.toFloat()) * durationSeconds.toFloat()).roundToLong()
                                    val newStart = (dragBaseStart + deltaSec).coerceIn(0L, (durationSeconds - dragDur).coerceAtLeast(0L))
                                    onUpdateClipRange(id, newStart, newStart + dragDur)
                                }
                            }
                        )
                    }
            ) {
                val safeDuration = durationSeconds.coerceAtLeast(1L).toFloat()
                if (heatmap.isNotEmpty()) {
                    val linePath = Path()
                    val fillPath = Path()
                    fillPath.moveTo(0f, size.height)
                    heatmap.forEachIndexed { idx, pt ->
                        val x = ((pt.startSeconds + pt.endSeconds) / 2.0 / safeDuration).toFloat().coerceIn(0f, 1f) * size.width
                        val y = size.height - (pt.value.toFloat().coerceIn(0f, 1f) * (size.height - 8f))
                        if (idx == 0) { linePath.moveTo(x, y); fillPath.lineTo(x, y) } else { linePath.lineTo(x, y); fillPath.lineTo(x, y) }
                    }
                    fillPath.lineTo(size.width, size.height)
                    fillPath.close()
                    drawPath(path = fillPath, color = FunkyColors.Cyan.copy(alpha = 0.30f))
                    drawPath(path = linePath, color = FunkyColors.Cyan, style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                clips.forEach { clip ->
                    val startX = (clip.startSeconds.toFloat() / safeDuration).coerceIn(0f, 1f) * size.width
                    val endX = (clip.endSeconds.toFloat() / safeDuration).coerceIn(0f, 1f) * size.width
                    val blockW = (endX - startX).coerceAtLeast(4f)
                    drawRect(color = FunkyColors.Ember.copy(alpha = 0.42f), topLeft = Offset(startX, 0f), size = Size(blockW, size.height))
                    drawLine(color = FunkyColors.Ember, start = Offset(startX, 0f), end = Offset(startX, size.height), strokeWidth = 2f)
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
    onCopyHook: (String) -> Unit,
    onVote: (Int) -> Unit,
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

    Surface(shape = RoundedCornerShape(14.dp), color = FunkyColors.Surface, border = BorderStroke(if (errorText != null) 1.5.dp else 1.dp, if (errorText != null) FunkyColors.Error else FunkyColors.Divider), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    StatusPill("#${clip.number}", FunkyColors.Ember)
                    if (clip.viralScore != null) StatusPill("AI ${clip.viralScore}", FunkyColors.Cyan)
                    if (clip.isLockedHeatmapPeak) StatusPill("Heatmap", FunkyColors.Ember)
                    else if (clip.isPeakReplay) StatusPill("Peak", FunkyColors.Cyan)
                    else if (clip.isAudioEnergyPeak) StatusPill("Energy", FunkyColors.Cyan)
                    if (clip.isCommentPeak) StatusPill("Comment", FunkyColors.Ember)
                    StatusPill("${clip.durationSeconds}s", if (errorText == null) FunkyColors.TextSecondary else FunkyColors.Error)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showFineTrim = !showFineTrim }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Fine trim", tint = if (showFineTrim) FunkyColors.Ember else FunkyColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onPreview, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Preview", tint = FunkyColors.Cyan, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = FunkyColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (clip.needsContext || (clip.deadAirRatio != null && clip.deadAirRatio > 0.35f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (clip.needsContext) StatusPill("Needs Context", FunkyColors.Warning)
                    if (clip.deadAirRatio != null && clip.deadAirRatio > 0.35f) StatusPill("Dead Air ${(clip.deadAirRatio * 100).toInt()}%", FunkyColors.Warning)
                }
            }

            if (!clip.hookTitle.isNullOrBlank()) {
                Row(modifier = Modifier.fillMaxWidth().background(FunkyColors.SurfaceVariant, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clip.hookTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onCopyHook(clip.hookTitle) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy hook title", tint = FunkyColors.Cyan, modifier = Modifier.size(16.dp))
                    }
                }
            }

            val breakdown = listOfNotNull(
                clip.hookScore?.let { "Hook $it" },
                clip.emotionScore?.let { "Emotion $it" },
                clip.clarityScore?.let { "Clarity $it" }
            ).joinToString(" • ")
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = listOfNotNull(clip.viralReason?.takeIf { it.isNotBlank() }, breakdown.takeIf { it.isNotBlank() }).joinToString(" — "),
                    fontSize = 11.sp, color = FunkyColors.Cyan, modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onVote(1) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.ThumbUp, contentDescription = "Good clip", tint = if (clip.feedbackVote > 0) FunkyColors.Cyan else FunkyColors.TextSecondary, modifier = Modifier.size(15.dp))
                    }
                    IconButton(onClick = { onVote(-1) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.ThumbDown, contentDescription = "Weak clip", tint = if (clip.feedbackVote < 0) FunkyColors.Ember else FunkyColors.TextSecondary, modifier = Modifier.size(15.dp))
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MiniStepper("-5s") { onAdjustStart(-5L) }
                TimeChip(clip.startSeconds, Modifier.weight(1f), onEditStart)
                MiniStepper("+5s") { onAdjustStart(5L) }
                Text("→", color = FunkyColors.TextSecondary, fontSize = 14.sp)
                MiniStepper("-5s") { onAdjustEnd(-5L) }
                TimeChip(clip.endSeconds, Modifier.weight(1f), onEditEnd)
                MiniStepper("+5s") { onAdjustEnd(5L) }
            }

            if (showFineTrim) {
                val maxDur = videoDurationSeconds.coerceAtLeast(1L).toFloat()
                val curStart = clip.startSeconds.toFloat().coerceIn(0f, maxDur)
                val curEnd = clip.endSeconds.toFloat().coerceIn(curStart, maxDur)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Timeline scrubber (${TimeUtils.formatTimestamp(clip.startSeconds)} → ${TimeUtils.formatTimestamp(clip.endSeconds)})", fontSize = 11.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
                    RangeSlider(
                        value = curStart..curEnd,
                        onValueChange = { range ->
                            val s = range.start.roundToLong().coerceIn(0L, videoDurationSeconds)
                            val e = range.endInclusive.roundToLong().coerceIn(s, videoDurationSeconds)
                            onScrubRange(s, e)
                        },
                        valueRange = 0f..maxDur,
                        colors = SliderDefaults.colors(thumbColor = FunkyColors.Ember, activeTrackColor = FunkyColors.Ember, inactiveTrackColor = FunkyColors.SurfaceVariant)
                    )
                    if (isVerticalCrop) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("9:16 pan", fontSize = 11.sp, color = FunkyColors.TextSecondary)
                            Text(when { clip.cropPosition < 0.35f -> "Left"; clip.cropPosition > 0.65f -> "Right"; else -> "Center" }, fontSize = 11.sp, color = FunkyColors.Ember, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(value = clip.cropPosition, onValueChange = onCropPanChanged, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = FunkyColors.Cyan, activeTrackColor = FunkyColors.Cyan, inactiveTrackColor = FunkyColors.SurfaceVariant))
                    }
                }
            }
            if (errorText != null) Text(errorText, color = FunkyColors.Error, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            else if (clip.endSeconds > videoDurationSeconds) Text("End time exceeds ${TimeUtils.formatTimestamp(videoDurationSeconds)}", color = FunkyColors.Error, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TimeChip(seconds: Long, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = FunkyColors.SurfaceVariant, modifier = modifier.height(40.dp).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center) { Text(TimeUtils.formatTimestamp(seconds), color = FunkyColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = TabularStyle) }
    }
}

@Composable
private fun MiniStepper(text: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(8.dp), color = FunkyColors.SurfaceVariant, border = BorderStroke(1.dp, FunkyColors.Divider), modifier = Modifier.size(width = 34.dp, height = 40.dp).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center) { Text(text, color = FunkyColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, style = TabularStyle) }
    }
}
