package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.funkyclip.app.core.TimeUtils
import com.funkyclip.app.core.ViralStylePreset
import com.funkyclip.app.data.AspectRatioOption
import com.funkyclip.app.data.DownloadMode
import com.funkyclip.app.data.ResolutionOption
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.components.StickyPillCtaBar
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipSettingsScreen(
    state: FunkyUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onClipCountChanged: (String) -> Unit,
    onTargetLengthChanged: (Long) -> Unit,
    onAspectRatioChanged: (AspectRatioOption) -> Unit,
    onResolutionChanged: (ResolutionOption) -> Unit,
    onDownloadModeChanged: (DownloadMode) -> Unit,
    onDefaultCropPositionChanged: (Float) -> Unit,
    onIncludeCaptionsChanged: (Boolean) -> Unit,
    onUseAudioEnergyFallbackChanged: (Boolean) -> Unit,
    onUseCommentMiningChanged: (Boolean) -> Unit,
    onUseFullTranscriptScanChanged: (Boolean) -> Unit,
    onUseAiViralScoringChanged: (Boolean) -> Unit,
    onViralStyleChanged: (ViralStylePreset) -> Unit,
    onGenerateClipList: () -> Unit
) {
    val meta = state.videoMetadata ?: return
    val haptics = LocalHapticFeedback.current
    val previewWarning = state.previewCapacityWarning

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
                        text = "Clip Settings",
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
                ctaText = when {
                    state.isAnalyzingClips -> "Analyzing Video..."
                    meta.hasReplayData || state.useAudioEnergyFallback || state.useCommentMining || state.activeAiProviderCount > 0 ->
                        "Generate Viral Clip List"
                    else -> "Continue to Manual Times"
                },
                enabled = state.requestedClipCount > 0 && !state.isAnalyzingClips,
                onClick = onGenerateClipList
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.isAnalyzingClips) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FunkyColors.Cyan.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, FunkyColors.Cyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = state.analysisStatusMessage ?: "Analyzing video...",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FunkyColors.Cyan
                        )
                        LinearProgressIndicator(
                            color = FunkyColors.Cyan,
                            trackColor = FunkyColors.SurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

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
                            .size(width = 56.dp, height = 32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(FunkyColors.SurfaceVariant)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = meta.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FunkyColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = TimeUtils.formatTimestamp(meta.durationSeconds),
                            fontSize = 12.sp,
                            color = FunkyColors.TextSecondary,
                            style = TabularStyle
                        )
                    }
                }
            }

            // Card 1: Number of Clips
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("How many clips?", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    OutlinedTextField(
                        value = state.clipCountInput,
                        onValueChange = onClipCountChanged,
                        singleLine = true,
                        placeholder = { Text("Enter any number (e.g. 5)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TabularStyle.copy(color = FunkyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = FunkyColors.SurfaceVariant,
                            unfocusedContainerColor = FunkyColors.SurfaceVariant,
                            focusedBorderColor = FunkyColors.Ember,
                            unfocusedBorderColor = FunkyColors.Divider
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3, 5, 6, 7, 15).forEach { count ->
                            PresetPill(
                                text = count.toString(),
                                selected = state.requestedClipCount == count,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onClipCountChanged(count.toString())
                                }
                            )
                        }
                    }
                }
            }

            // Card 2: Target length
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Target length per clip", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                        Text("${state.targetLengthSeconds}s", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = FunkyColors.Ember, style = TabularStyle)
                    }
                    Slider(
                        value = state.targetLengthSeconds.toFloat(),
                        onValueChange = { raw ->
                            val snapped = (raw / 5f).roundToLong() * 5L
                            if (snapped != state.targetLengthSeconds) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTargetLengthChanged(snapped)
                            }
                        },
                        valueRange = 15f..90f,
                        steps = 14,
                        colors = SliderDefaults.colors(thumbColor = FunkyColors.Ember, activeTrackColor = FunkyColors.Ember, inactiveTrackColor = FunkyColors.SurfaceVariant)
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15L, 30L, 45L, 60L, 90L).forEach { sec ->
                            PresetPill(
                                text = "${sec}s",
                                selected = state.targetLengthSeconds == sec,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTargetLengthChanged(sec)
                                }
                            )
                        }
                    }
                }
            }

            // Card 3: Viral Detection (v1.3)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Viral clip detection (v1.3)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("Viral style preset", fontSize = 13.sp, color = FunkyColors.TextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ViralStylePreset.entries.forEach { preset ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (state.viralStyle == preset) FunkyColors.Cyan.copy(alpha = 0.25f) else FunkyColors.SurfaceVariant,
                                border = BorderStroke(1.dp, if (state.viralStyle == preset) FunkyColors.Cyan else FunkyColors.Divider),
                                modifier = Modifier.clickable { onViralStyleChanged(preset) }
                            ) {
                                Text(
                                    text = preset.label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (state.viralStyle == preset) FunkyColors.Cyan else FunkyColors.TextPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    ToggleRow(
                        title = "Comment timestamp mining",
                        subtitle = "Boosts moments viewers mention in top comments (0 tokens)",
                        checked = state.useCommentMining,
                        accent = FunkyColors.Ember,
                        onCheckedChange = onUseCommentMiningChanged
                    )
                    ToggleRow(
                        title = "Audio energy fallback",
                        subtitle = "Local FFmpeg loudness peaks when no heatmap exists (0 tokens)",
                        checked = state.useAudioEnergyFallback,
                        accent = FunkyColors.Ember,
                        onCheckedChange = onUseAudioEnergyFallbackChanged
                    )
                    ToggleRow(
                        title = "AI viral scoring",
                        subtitle = if (state.activeAiProviderCount > 0) {
                            "${state.activeAiProviderCount} provider(s) active • returns hook title & breakdown"
                        } else {
                            "Add DeepSeek / custom API key in Settings to enable"
                        },
                        checked = state.useAiViralScoring,
                        accent = FunkyColors.Cyan,
                        onCheckedChange = onUseAiViralScoringChanged
                    )
                    ToggleRow(
                        title = "Full-transcript AI scan",
                        subtitle = "Scans compact full SRT so quiet viral gems aren't missed",
                        checked = state.useFullTranscriptScan,
                        accent = FunkyColors.Cyan,
                        onCheckedChange = onUseFullTranscriptScanChanged
                    )
                }
            }

            // Card 4: Aspect Ratio & Horizontal Crop Framing
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Aspect ratio", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AspectRatioCard(
                            title = "Original 16:9",
                            subtitle = "Stream copy • Fastest",
                            isVertical = false,
                            cropPosition = state.defaultCropPosition,
                            selected = state.aspectRatio == AspectRatioOption.ORIGINAL_16_9,
                            modifier = Modifier.weight(1f),
                            onClick = { onAspectRatioChanged(AspectRatioOption.ORIGINAL_16_9) }
                        )
                        AspectRatioCard(
                            title = "Vertical 9:16",
                            subtitle = "Shorts • Pan crop",
                            isVertical = true,
                            cropPosition = state.defaultCropPosition,
                            selected = state.aspectRatio == AspectRatioOption.CROP_9_16,
                            modifier = Modifier.weight(1f),
                            onClick = { onAspectRatioChanged(AspectRatioOption.CROP_9_16) }
                        )
                    }
                    if (state.aspectRatio == AspectRatioOption.CROP_9_16) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Crop framing", fontSize = 13.sp, color = FunkyColors.TextSecondary)
                                Text(
                                    text = when {
                                        state.defaultCropPosition < 0.35f -> "Left"
                                        state.defaultCropPosition > 0.65f -> "Right"
                                        else -> "Center"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = FunkyColors.Ember
                                )
                            }
                            Slider(
                                value = state.defaultCropPosition,
                                onValueChange = onDefaultCropPositionChanged,
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(thumbColor = FunkyColors.Ember, activeTrackColor = FunkyColors.Ember, inactiveTrackColor = FunkyColors.SurfaceVariant)
                            )
                        }
                    }
                }
            }

            // Card 5: Speed, Resolution & Captions
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Resolution", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ResolutionOption.entries.forEach { res ->
                            PresetPill(
                                text = if (res == ResolutionOption.P720) "720p ★" else res.label,
                                selected = state.resolution == res,
                                modifier = Modifier.weight(1f),
                                onClick = { onResolutionChanged(res) }
                            )
                        }
                    }
                    Text("Download engine mode", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadMode.entries.forEach { mode ->
                            val shortLabel = when (mode) {
                                DownloadMode.AUTO -> "Auto"
                                DownloadMode.STREAM_CACHE -> "Stream"
                                DownloadMode.DOWNLOAD_ONCE -> "Once"
                            }
                            PresetPill(
                                text = shortLabel,
                                selected = state.downloadMode == mode,
                                modifier = Modifier.weight(1f),
                                onClick = { onDownloadModeChanged(mode) }
                            )
                        }
                    }
                    Text(state.downloadMode.subtitle, fontSize = 12.sp, color = FunkyColors.TextSecondary, lineHeight = 16.sp)
                    ToggleRow(
                        title = "Burn-in auto captions",
                        subtitle = "Adds English YouTube subtitles if available",
                        checked = state.includeCaptions,
                        accent = FunkyColors.Ember,
                        onCheckedChange = onIncludeCaptionsChanged
                    )
                }
            }

            if (previewWarning != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FunkyColors.Warning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, FunkyColors.Warning.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FunkyColors.Warning, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(previewWarning, color = FunkyColors.Warning, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
            Text(subtitle, fontSize = 11.sp, color = FunkyColors.TextSecondary, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
        )
    }
}

@Composable
private fun PresetPill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) FunkyColors.Ember else FunkyColors.SurfaceVariant,
        modifier = modifier.height(40.dp).clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else FunkyColors.TextPrimary,
                style = TabularStyle
            )
        }
    }
}

@Composable
private fun AspectRatioCard(
    title: String,
    subtitle: String,
    isVertical: Boolean,
    cropPosition: Float,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = if (selected) FunkyColors.Ember else FunkyColors.TextSecondary
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) FunkyColors.Ember.copy(alpha = 0.12f) else FunkyColors.SurfaceVariant,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) FunkyColors.Ember else FunkyColors.Divider),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Canvas(modifier = Modifier.width(72.dp).height(44.dp)) {
                val frameColor = accent.copy(alpha = if (isVertical) 0.35f else 1f)
                drawRoundRect(
                    color = frameColor,
                    topLeft = Offset(4f, 4f),
                    size = Size(size.width - 8f, size.height - 8f),
                    cornerRadius = CornerRadius(8f, 8f),
                    style = Stroke(width = 3f)
                )
                if (isVertical) {
                    val cropW = (size.height - 8f) * (9f / 16f)
                    val maxLeft = (size.width - 8f - cropW).coerceAtLeast(0f)
                    val leftX = 4f + maxLeft * cropPosition.coerceIn(0f, 1f)
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(leftX, 4f),
                        size = Size(cropW, size.height - 8f),
                        cornerRadius = CornerRadius(6f, 6f),
                        style = Stroke(width = 4f)
                    )
                }
            }
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
            Text(subtitle, fontSize = 11.sp, color = FunkyColors.TextSecondary)
        }
    }
}
