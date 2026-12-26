package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.TimeUtils
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.components.FrogLogo
import com.funkyclip.app.ui.components.StatusPill
import com.funkyclip.app.ui.components.StickyPillCtaBar
import com.funkyclip.app.ui.components.VideoPreviewShimmerCard
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: FunkyUiState,
    onUrlChanged: (String) -> Unit,
    onClearUrl: () -> Unit,
    onFetchVideo: () -> Unit,
    onContinue: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onPreviewVideo: (String) -> Unit, onOpenDownloads: () -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current

    Scaffold(
        containerColor = FunkyColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = FunkyColors.Background,
                    titleContentColor = FunkyColors.TextPrimary
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FrogLogo()
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "FunkyClip",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                actions = {
                    TextButton(onClick = onOpenDownloads) { Text("Queue", color = FunkyColors.Ember, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }; IconButton(onClick = onOpenSettings) {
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
            if (state.videoMetadata != null && !state.isFetching && state.videoMetadata.durationSeconds > 0L) {
                StickyPillCtaBar(
                    ctaText = "Configure Clips →",
                    enabled = true,
                    onClick = onContinue
                )
            } else {
                StickyPillCtaBar(
                    ctaText = if (state.isFetching) "Fetching Video..." else "Fetch Video",
                    enabled = state.isUrlValid,
                    isLoading = state.isFetching,
                    onClick = onFetchVideo
                )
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
            Text(
                text = "Paste a YouTube link to forge clips.",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = FunkyColors.TextPrimary,
                lineHeight = 28.sp
            )

            if (state.sharedBannerText != null) {
                StatusPill(
                    text = state.sharedBannerText,
                    accentColor = FunkyColors.Cyan
                )
            }

            // Pill URL Input Bar
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = state.urlInput,
                    onValueChange = onUrlChanged,
                    singleLine = true,
                    isError = state.urlError != null,
                    shape = RoundedCornerShape(999.dp),
                    placeholder = {
                        Text(
                            text = "https://youtube.com/watch?v=...",
                            color = FunkyColors.TextSecondary.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = if (state.urlError != null) FunkyColors.Error else FunkyColors.TextSecondary
                        )
                    },
                    trailingIcon = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            if (state.urlInput.isNotEmpty()) {
                                IconButton(onClick = onClearUrl) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear link",
                                        tint = FunkyColors.TextSecondary
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = {
                                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                        if (pasted.isNotEmpty()) onUrlChanged(pasted)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = FunkyColors.Ember
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Paste",
                                        color = FunkyColors.Ember,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (state.isUrlValid) onFetchVideo() }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = FunkyColors.SurfaceVariant,
                        unfocusedContainerColor = FunkyColors.SurfaceVariant,
                        errorContainerColor = FunkyColors.SurfaceVariant,
                        focusedBorderColor = FunkyColors.Ember,
                        unfocusedBorderColor = Color.Transparent,
                        errorBorderColor = FunkyColors.Error,
                        focusedTextColor = FunkyColors.TextPrimary,
                        unfocusedTextColor = FunkyColors.TextPrimary,
                        cursorColor = FunkyColors.Ember
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (state.urlError != null) {
                    Text(
                        text = state.urlError,
                        color = FunkyColors.Error,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 16.dp)
                    )
                }
            }

            if (state.isFetching && state.videoMetadata == null) {
                VideoPreviewShimmerCard()
            }

            val fetchErr = state.fetchError
            if (fetchErr != null && !state.isFetching) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = FunkyColors.Surface,
                    border = BorderStroke(1.dp, FunkyColors.Error.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = fetchErr.headline,
                            color = FunkyColors.Error,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = fetchErr.guidance,
                            color = FunkyColors.TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            if (fetchErr.suggestUpdateYtdlp) {
                                Button(
                                    onClick = onUpdateYtDlp,
                                    enabled = !state.isUpdatingYtDlp,
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FunkyColors.Warning,
                                        contentColor = Color(0xFF1A1600)
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Update,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (state.isUpdatingYtDlp) "Updating..." else "Update yt-dlp",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onFetchVideo,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, FunkyColors.Divider)
                            ) {
                                Text("Retry", color = FunkyColors.TextPrimary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            val meta = state.videoMetadata
            if (meta != null) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = FunkyColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(FunkyColors.SurfaceVariant)
                        ) {
                            AsyncImage(
                                model = meta.thumbnailUrl,
                                contentDescription = meta.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.68f),
                                onClick = { onPreviewVideo(meta.canonicalUrl) },
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Preview video",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Preview Video",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.78f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = TimeUtils.formatTimestamp(meta.durationSeconds),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TabularStyle,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = meta.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FunkyColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 22.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = meta.channelName,
                                fontSize = 13.sp,
                                color = FunkyColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Free space: ${StorageHelper.formatBytes(state.freeStorageBytes)}",
                                fontSize = 12.sp,
                                color = FunkyColors.TextSecondary,
                                style = TabularStyle
                            )
                        }

                        if (state.isFetching) {
                            StatusPill(
                                text = "Loading duration & replay data...",
                                accentColor = FunkyColors.Cyan
                            )
                        } else if (meta.hasReplayData) {
                            StatusPill(
                                text = "Most replayed data available",
                                accentColor = FunkyColors.Cyan
                            )
                        } else {
                            StatusPill(
                                text = "No replay data — manual times only",
                                accentColor = FunkyColors.Warning
                            )
                        }
                    }
                }
            }

            if (state.ytDlpUpdateMessage != null) {
                Text(
                    text = state.ytDlpUpdateMessage,
                    fontSize = 12.sp,
                    color = FunkyColors.Cyan,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
