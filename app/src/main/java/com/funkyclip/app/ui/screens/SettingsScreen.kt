package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.funkyclip.app.BuildConfig
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.ui.FunkyUiState
import com.funkyclip.app.ui.theme.FunkyColors
import com.funkyclip.app.ui.theme.TabularStyle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: FunkyUiState,
    onBack: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onRepairYtDlp: () -> Unit,
    onCleanTempFiles: () -> Long,
    onClearErrorLog: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = FunkyColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                        text = "App Settings",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "yt-dlp Engine",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary
                    )
                    Text(
                        text = "Installed version: ${state.ytDlpVersion}",
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                    Text(
                        text = "Last updated: ${state.ytDlpLastUpdated}",
                        fontSize = 12.sp,
                        color = FunkyColors.TextSecondary
                    )
                    if (state.isUpdatingYtDlp) {
                        LinearProgressIndicator(
                            color = FunkyColors.Ember,
                            trackColor = FunkyColors.SurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.ytDlpUpdateMessage != null) {
                        Text(
                            text = state.ytDlpUpdateMessage,
                            fontSize = 12.sp,
                            color = FunkyColors.Cyan
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onUpdateYtDlp,
                            enabled = !state.isUpdatingYtDlp,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FunkyColors.Ember,
                                contentColor = Color.White
                            )
                        ) {
                            Text(if (state.isUpdatingYtDlp) "Working..." else "Update yt-dlp")
                        }
                        OutlinedButton(
                            onClick = onRepairYtDlp,
                            enabled = !state.isUpdatingYtDlp,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, FunkyColors.Divider)
                        ) {
                            Text("Repair Engine", color = FunkyColors.TextPrimary)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Storage",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary
                    )
                    Text(
                        text = "Free space: ${StorageHelper.formatBytes(state.freeStorageBytes)}",
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                    Text(
                        text = "Temp files: ${StorageHelper.formatBytes(state.tempStorageBytes)}",
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                    OutlinedButton(
                        onClick = {
                            val freed = onCleanTempFiles()
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "Cleaned ${StorageHelper.formatBytes(freed)} of temp files."
                                )
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, FunkyColors.Divider)
                    ) {
                        Text("Clean Temp Files", color = FunkyColors.TextPrimary)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Error Log",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = FunkyColors.LogBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 100.dp, max = 240.dp)
                    ) {
                        Text(
                            text = state.errorLogText.ifBlank { "No errors recorded yet." },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (state.errorLogText.isBlank()) {
                                FunkyColors.TextSecondary
                            } else {
                                FunkyColors.TextPrimary
                            },
                            modifier = Modifier
                                .padding(12.dp)
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState())
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                val textToCopy = state.errorLogText.ifBlank { "No errors recorded." }
                                clipboard.setText(AnnotatedString(textToCopy))
                                scope.launch {
                                    snackbarHostState.showSnackbar("Error log copied to clipboard.")
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FunkyColors.SurfaceVariant,
                                contentColor = FunkyColors.TextPrimary
                            )
                        ) {
                            Text("Copy Log")
                        }
                        OutlinedButton(
                            onClick = {
                                onClearErrorLog()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Error log cleared.")
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, FunkyColors.Divider)
                        ) {
                            Text("Clear", color = FunkyColors.TextSecondary)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = FunkyColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "About",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FunkyColors.TextPrimary
                    )
                    Text(
                        text = "FunkyClip v${BuildConfig.VERSION_NAME}",
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary
                    )
                    Text(
                        text = state.androidVersionLabel,
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary
                    )
                    Text(
                        text = "CPU / ABIs: ${state.deviceAbi}",
                        fontSize = 13.sp,
                        color = FunkyColors.TextSecondary,
                        style = TabularStyle
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
