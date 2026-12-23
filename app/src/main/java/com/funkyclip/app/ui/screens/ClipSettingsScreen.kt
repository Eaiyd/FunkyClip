package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import com.funkyclip.app.data.AspectRatioOption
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
                ctaText = if (meta.hasReplayData) "Generate Clip List" else "Continue to Manual Times",
                enabled = state.requestedClipCount > 0,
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
                    Text(
                        text = "How many clips?",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary
                    )
                    OutlinedTextField(
                        value = state.clipCountInput,
                        onValueChange = onClipCountChanged,
                        singleLine = true,
                        placeholder = { Text("Enter any number (e.g. 5)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TabularStyle.copy(
                            color = FunkyColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = FunkyColors.SurfaceVariant,
                            unfocusedContainerColor = FunkyColors.SurfaceVariant,
                            focusedBorderColor = FunkyColors.Ember,
                            unfocusedBorderColor = FunkyColors.Divider
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(3, 5, 6, 7, 15).forEach { count ->
                            val selected = state.requestedClipCount == count
                            PresetPill(
                                text = count.toString(),
                                selected = selected,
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

            // Card 2: Clip Length (15-90s)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Target length per clip",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FunkyColors.TextPrimary
                        )
                        Text(
                            text = "${state.targetLengthSeconds}s",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = FunkyColors.Ember,
                            style = TabularStyle
                        )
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
                        colors = SliderDefaults.colors(
                            thumbColor = FunkyColors.Ember,
                            activeTrackColor = FunkyColors.Ember,
                            inactiveTrackColor = FunkyColors.SurfaceVariant
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15L, 30L, 45L, 60L, 90L).forEach { sec ->
                            val selected = state.targetLengthSeconds == sec
                            PresetPill(
                                text = "${sec}s",
                                selected = selected,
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

            // Card 3: Aspect Ratio Visual Toggle Cards
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Aspect ratio",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AspectRatioCard(
                            title = "Original 16:9",
                            subtitle = "Default • Fast",
                            isVertical = false,
                            selected = state.aspectRatio == AspectRatioOption.ORIGINAL_16_9,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAspectRatioChanged(AspectRatioOption.ORIGINAL_16_9)
                            }
                        )
                        AspectRatioCard(
                            title = "Center-crop 9:16",
                            subtitle = "Vertical Shorts",
                            isVertical = true,
                            selected = state.aspectRatio == AspectRatioOption.CROP_9_16,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAspectRatioChanged(AspectRatioOption.CROP_9_16)
                            }
                        )
                    }
                }
            }

            // Inline Capacity Warning
            if (previewWarning != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FunkyColors.Warning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, FunkyColors.Warning.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = FunkyColors.Warning,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = previewWarning,
                            color = FunkyColors.Warning,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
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
        modifier = modifier
            .height(40.dp)
            .clickable(onClick = onClick)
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
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = if (selected) FunkyColors.Ember else FunkyColors.TextSecondary
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) FunkyColors.Ember.copy(alpha = 0.12f) else FunkyColors.SurfaceVariant,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) FunkyColors.Ember else FunkyColors.Divider
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .width(72.dp)
                    .height(44.dp)
            ) {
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
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset((size.width - cropW) / 2f, 4f),
                        size = Size(cropW, size.height - 8f),
                        cornerRadius = CornerRadius(6f, 6f),
                        style = Stroke(width = 4f)
                    )
                }
            }
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = FunkyColors.TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = FunkyColors.TextSecondary
            )
        }
    }
}
