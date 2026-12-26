package com.funkyclip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.funkyclip.app.BuildConfig
import com.funkyclip.app.core.AiProviderConfig
import com.funkyclip.app.core.AiProviderStore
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
    onClearErrorLog: () -> Unit,
    onClearTasteMemory: () -> Unit,
    onFetchModels: (baseUrl: String, apiKey: String) -> Unit,
    onSaveAiProvider: (AiProviderConfig) -> Unit,
    onDeleteAiProvider: (String) -> Unit,
    onToggleAiProvider: (String, Boolean) -> Unit,
    onSavePromptTemplate: (String) -> Unit,
    onCheckAppUpdate: () -> Unit,
    onDownloadInstallUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit, aiProvider: com.funkyclip.app.data.AiPromptClipFinder.Provider = state.aiProvider, aiApiKey: String = state.aiApiKey, aiBaseUrl: String = state.aiBaseUrl, aiModel: String = state.aiModel, aiDefaultPrompt: String = state.aiDefaultPrompt, onAiProviderChanged: (com.funkyclip.app.data.AiPromptClipFinder.Provider) -> Unit = {}, onAiApiKeyChanged: (String) -> Unit = {}, onAiBaseUrlChanged: (String) -> Unit = {}, onAiModelChanged: (String) -> Unit = {}, onAiDefaultPromptChanged: (String) -> Unit = {}, availableAiModels: List<String> = state.availableAiModels, isFetchingAiModels: Boolean = state.isFetchingAiModels, aiModelFetchMessage: String = state.aiModelFetchMessage, onFetchAiModels: () -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var providerName by remember { mutableStateOf("DeepSeek") }
    var baseUrl by remember { mutableStateOf("https://api.deepseek.com/v1") }
    var apiKey by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf("deepseek-chat") }
    var promptDraft by remember(state.promptTemplate) { mutableStateOf(state.promptTemplate) }; var finderApiKey by remember { mutableStateOf("") }

    Scaffold(
        containerColor = FunkyColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FunkyColors.Background, titleContentColor = FunkyColors.TextPrimary),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = FunkyColors.TextPrimary) } },
                title = { Text("App Settings", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) { Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("AI Clip Finder", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary); OutlinedTextField(value = aiBaseUrl, onValueChange = onAiBaseUrlChanged, label = { Text("Base URL") }, placeholder = { Text("https://api.openai.com/v1") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth()); OutlinedTextField(value = finderApiKey, onValueChange = { finderApiKey = it; onAiApiKeyChanged(it) }, label = { Text(if (aiApiKey.isNotBlank()) "API Key (saved)" else "API Key") }, placeholder = { Text("Enter API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth()); Button(onClick = onFetchAiModels, enabled = !isFetchingAiModels && aiBaseUrl.isNotBlank() && finderApiKey.isNotBlank(), shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.Ember, contentColor = Color.White), modifier = Modifier.fillMaxWidth()) { if (isFetchingAiModels) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)); Text("Fetching...", fontWeight = FontWeight.SemiBold) } else { Text("Fetch Models", fontWeight = FontWeight.SemiBold) } }; if (aiModelFetchMessage.isNotBlank()) { Text(aiModelFetchMessage, fontSize = 12.sp, color = FunkyColors.Cyan) }; if (availableAiModels.isNotEmpty()) { Text("Available Models", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextSecondary); Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { availableAiModels.forEach { m -> val selected = aiModel == m; Surface(shape = RoundedCornerShape(999.dp), color = if (selected) FunkyColors.Ember else FunkyColors.SurfaceVariant, border = BorderStroke(1.dp, if (selected) FunkyColors.Ember else FunkyColors.Divider), modifier = Modifier.clickable { onAiModelChanged(m) }) { Text(m, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (selected) Color.White else FunkyColors.TextPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) } } } } else if (aiModel.isNotBlank()) { Text("Selected Model: $aiModel", fontSize = 12.sp, color = FunkyColors.TextSecondary) }; OutlinedTextField(value = aiDefaultPrompt, onValueChange = onAiDefaultPromptChanged, label = { Text("Default AI Prompt") }, minLines = 3, maxLines = 6, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Cyan, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth()) } }; // AI Viral Scoring Providers Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AI Viral Scoring APIs (Local Only)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("Add DeepSeek, Groq, OpenRouter, or any OpenAI-compatible Base URL + API key. Keys stay on your phone.", fontSize = 12.sp, color = FunkyColors.TextSecondary, lineHeight = 16.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiProviderStore.presets.forEach { preset ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (providerName == preset.name) FunkyColors.Ember else FunkyColors.SurfaceVariant,
                                modifier = Modifier.clickable { providerName = preset.name; baseUrl = preset.baseUrl; modelName = preset.defaultModel }
                            ) {
                                Text(preset.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (providerName == preset.name) Color.White else FunkyColors.TextPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                    }
                    OutlinedTextField(value = providerName, onValueChange = { providerName = it }, label = { Text("Provider Name") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = modelName, onValueChange = { modelName = it }, label = { Text("Model ID (or Fetch below)") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Ember, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth())
                    if (state.isFetchingModels) LinearProgressIndicator(color = FunkyColors.Cyan, trackColor = FunkyColors.SurfaceVariant, modifier = Modifier.fillMaxWidth())
                    if (state.aiModelFetchMessage.isNotBlank()) Text(state.aiModelFetchMessage, fontSize = 12.sp, color = FunkyColors.Cyan)
                    if (state.fetchedModels.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.fetchedModels.take(15).forEach { m ->
                                Surface(shape = RoundedCornerShape(999.dp), color = if (modelName == m) FunkyColors.Cyan.copy(alpha = 0.25f) else FunkyColors.SurfaceVariant, border = BorderStroke(1.dp, if (modelName == m) FunkyColors.Cyan else FunkyColors.Divider), modifier = Modifier.clickable { modelName = m }) {
                                    Text(m, fontSize = 11.sp, color = FunkyColors.TextPrimary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { onFetchModels(baseUrl, apiKey) }, enabled = !state.isFetchingModels && baseUrl.isNotBlank() && apiKey.isNotBlank(), shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Cyan)) { Text("Fetch Models", color = FunkyColors.Cyan) }
                        Button(
                            onClick = {
                                if (baseUrl.isBlank() || apiKey.isBlank()) { scope.launch { snackbarHostState.showSnackbar("Enter Base URL and API Key first.") }; return@Button }
                                onSaveAiProvider(AiProviderConfig(name = providerName.ifBlank { "Custom API" }, baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), model = modelName.trim(), enabled = true))
                                apiKey = ""
                                scope.launch { snackbarHostState.showSnackbar("AI provider saved locally.") }
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.Ember, contentColor = Color.White)
                        ) { Text("Save Provider") }
                    }
                    if (state.aiProviders.isNotEmpty()) {
                        Text("Saved Providers (${state.aiProviders.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
                        state.aiProviders.forEach { p ->
                            Surface(shape = RoundedCornerShape(12.dp), color = FunkyColors.SurfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                                        Text("${p.model.ifBlank { "auto model" }} • key ****${p.apiKey.takeLast(4)}", fontSize = 11.sp, color = FunkyColors.TextSecondary)
                                    }
                                    Switch(checked = p.enabled, onCheckedChange = { onToggleAiProvider(p.id, it) }, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FunkyColors.Ember))
                                    IconButton(onClick = { onDeleteAiProvider(p.id) }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete provider", tint = FunkyColors.TextSecondary) }
                                }
                            }
                        }
                    }
                }
            }

            // Taste Memory Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Taste Memory (Local)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("Saved votes: ${state.tasteMemoryCount} — Tap 👍 / 👎 on Clip List cards so the AI learns your favorite hook styles.", fontSize = 12.sp, color = FunkyColors.TextSecondary)
                    OutlinedButton(onClick = { onClearTasteMemory(); scope.launch { snackbarHostState.showSnackbar("Taste memory cleared.") } }, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Divider)) {
                        Text("Reset Taste Memory", color = FunkyColors.TextSecondary)
                    }
                }
            }

            // Editable AI Prompt Template Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Editable AI Prompt Template", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("Use {{COUNT}}, {{LENGTH}}, and {{STYLE}} placeholders to tune scoring without rebuilding.", fontSize = 12.sp, color = FunkyColors.TextSecondary)
                    OutlinedTextField(value = promptDraft, onValueChange = { promptDraft = it }, minLines = 3, maxLines = 6, shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = FunkyColors.SurfaceVariant, unfocusedContainerColor = FunkyColors.SurfaceVariant, focusedBorderColor = FunkyColors.Cyan, unfocusedBorderColor = FunkyColors.Divider), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { onSavePromptTemplate(promptDraft); scope.launch { snackbarHostState.showSnackbar("Prompt template saved.") } }, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.Cyan, contentColor = FunkyColors.Background)) { Text("Save Prompt") }
                        OutlinedButton(onClick = { promptDraft = AiProviderStore.DEFAULT_PROMPT_TEMPLATE; onSavePromptTemplate(AiProviderStore.DEFAULT_PROMPT_TEMPLATE); scope.launch { snackbarHostState.showSnackbar("Reset to default prompt.") } }, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Divider)) { Text("Reset Default", color = FunkyColors.TextSecondary) }
                    }
                }
            }

            // yt-dlp Engine Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("yt-dlp Engine", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("Installed version: ${state.ytDlpVersion}", fontSize = 13.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
                    Text("Last updated: ${state.ytDlpLastUpdated}", fontSize = 12.sp, color = FunkyColors.TextSecondary)
                    if (state.isUpdatingYtDlp) LinearProgressIndicator(color = FunkyColors.Ember, trackColor = FunkyColors.SurfaceVariant, modifier = Modifier.fillMaxWidth())
                    if (state.ytDlpUpdateMessage != null) Text(state.ytDlpUpdateMessage, fontSize = 12.sp, color = FunkyColors.Cyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onUpdateYtDlp, enabled = !state.isUpdatingYtDlp, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.Ember, contentColor = Color.White)) { Text(if (state.isUpdatingYtDlp) "Working..." else "Update yt-dlp") }
                        OutlinedButton(onClick = onRepairYtDlp, enabled = !state.isUpdatingYtDlp, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Divider)) { Text("Repair Engine", color = FunkyColors.TextPrimary) }
                    }
                }
            }

            // Storage Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Storage", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("Free space: ${StorageHelper.formatBytes(state.freeStorageBytes)}", fontSize = 13.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
                    Text("Temp files: ${StorageHelper.formatBytes(state.tempStorageBytes)}", fontSize = 13.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
                    OutlinedButton(onClick = { val freed = onCleanTempFiles(); scope.launch { snackbarHostState.showSnackbar("Cleaned ${StorageHelper.formatBytes(freed)} of temp files.") } }, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Divider)) { Text("Clean Temp Files", color = FunkyColors.TextPrimary) }
                }
            }

            // Error Log Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Error Log", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Surface(shape = RoundedCornerShape(12.dp), color = FunkyColors.LogBackground, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 240.dp)) {
                        Text(state.errorLogText.ifBlank { "No errors recorded yet." }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = if (state.errorLogText.isBlank()) FunkyColors.TextSecondary else FunkyColors.TextPrimary, modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { clipboard.setText(AnnotatedString(state.errorLogText.ifBlank { "No errors recorded." })); scope.launch { snackbarHostState.showSnackbar("Error log copied.") } }, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.SurfaceVariant, contentColor = FunkyColors.TextPrimary)) { Text("Copy Log") }
                        OutlinedButton(onClick = { onClearErrorLog(); scope.launch { snackbarHostState.showSnackbar("Error log cleared.") } }, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Divider)) { Text("Clear", color = FunkyColors.TextSecondary) }
                    }
                }
            }

            // About & In-App Self-Updater Card
            Surface(shape = RoundedCornerShape(16.dp), color = FunkyColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("About & In-App Updates", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FunkyColors.TextPrimary)
                    Text("FunkyClip v${BuildConfig.VERSION_NAME}", fontSize = 13.sp, color = FunkyColors.TextSecondary)
                    Text(state.androidVersionLabel, fontSize = 13.sp, color = FunkyColors.TextSecondary)
                    Text("CPU / ABIs: ${state.deviceAbi}", fontSize = 13.sp, color = FunkyColors.TextSecondary, style = TabularStyle)
                    if (state.isCheckingUpdate || state.isDownloadingUpdate) {
                        if (state.isDownloadingUpdate) {
                            LinearProgressIndicator(progress = { state.updateDownloadPercent / 100f }, color = FunkyColors.Ember, trackColor = FunkyColors.SurfaceVariant, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(color = FunkyColors.Cyan, trackColor = FunkyColors.SurfaceVariant, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    if (state.updateCheckMessage != null) Text(state.updateCheckMessage, fontSize = 12.sp, color = FunkyColors.Cyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onCheckAppUpdate, enabled = !state.isCheckingUpdate && !state.isDownloadingUpdate, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, FunkyColors.Cyan)) {
                            Text("Check for Update", color = FunkyColors.Cyan)
                        }
                        if (state.updateHasNewer && !state.updateApkDirectUrl.isNullOrBlank()) {
                            Button(onClick = onDownloadInstallUpdate, enabled = !state.isDownloadingUpdate, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.Ember, contentColor = Color.White)) {
                                Text(if (state.isDownloadingUpdate) "${state.updateDownloadPercent}%" else if (state.downloadedUpdatePath != null) "Install Update" else "Download & Install")
                            }
                        } else if (!state.updateDownloadUrl.isNullOrBlank()) {
                            Button(onClick = { onOpenUrl(state.updateDownloadUrl) }, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = FunkyColors.SurfaceVariant, contentColor = FunkyColors.TextPrimary)) {
                                Text("Open GitHub")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
