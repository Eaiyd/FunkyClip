package com.funkyclip.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.funkyclip.app.data.AppScreen
import com.funkyclip.app.ui.FunkyClipViewModel
import com.funkyclip.app.ui.screens.ClipListScreen
import com.funkyclip.app.ui.screens.ClipSettingsScreen
import com.funkyclip.app.ui.screens.DownloadProgressScreen
import com.funkyclip.app.ui.screens.HomeScreen
import com.funkyclip.app.ui.screens.SettingsScreen
import com.funkyclip.app.ui.theme.FunkyClipTheme
import com.funkyclip.app.ui.theme.FunkyColors

class MainActivity : ComponentActivity() {

    private val vm: FunkyClipViewModel by viewModels()
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val storagePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestRuntimePermissionsIfNeeded()
        handleShareIntent(intent)

        setContent {
            FunkyClipTheme {
                val uiState by vm.uiState.collectAsState()
                val queueState by vm.queueState.collectAsState()

                BackHandler(enabled = uiState.currentScreen != AppScreen.HOME) { vm.navigateBack() }

                Surface(modifier = Modifier.fillMaxSize(), color = FunkyColors.Background) {
                    when (uiState.currentScreen) {
                        AppScreen.HOME -> HomeScreen(
                            state = uiState,
                            onUrlChanged = vm::onUrlChanged,
                            onClearUrl = vm::clearUrl,
                            onFetchVideo = vm::fetchVideo,
                            onContinue = vm::openClipSettings,
                            onOpenSettings = vm::openSettings,
onOpenDownloads = vm::openDownloads,
                            
                            onUpdateYtDlp = vm::updateYtDlp,
                            onPreviewVideo = { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                        )

                        AppScreen.CLIP_SETTINGS -> ClipSettingsScreen(
                            state = uiState,
                            onBack = vm::navigateBack,
                            onOpenSettings = vm::openSettings,
                            onClipCountChanged = vm::onClipCountChanged,
                            onTargetLengthChanged = vm::onTargetLengthChanged,
                            onAspectRatioChanged = vm::onAspectRatioChanged,
                            onResolutionChanged = vm::onResolutionChanged,
                            onDownloadModeChanged = vm::onDownloadModeChanged,
                            onDefaultCropPositionChanged = vm::onDefaultCropPositionChanged,
                            onIncludeCaptionsChanged = vm::onIncludeCaptionsChanged,
                            onCaptionLanguageChanged = vm::onCaptionLanguageChanged,
                            onUseAudioEnergyFallbackChanged = vm::onUseAudioEnergyFallbackChanged,
                            onUseCommentMiningChanged = vm::onUseCommentMiningChanged,
                            onUseFullTranscriptScanChanged = vm::onUseFullTranscriptScanChanged,
                            onUseAiViralScoringChanged = vm::onUseAiViralScoringChanged,
                            onLockHeatmapPeaksChanged = vm::onLockHeatmapPeaksChanged,
                            onTwoPassCriticChanged = vm::onTwoPassCriticChanged,
                            onSentenceSnapChanged = vm::onSentenceSnapChanged,
                            onDeadAirCheckChanged = vm::onDeadAirCheckChanged,
                            onQualityFloorChanged = vm::onQualityFloorChanged,
                            onViralStyleChanged = vm::onViralStyleChanged,
                            onGenerateClipList = vm::generateClipList
                        )

                        AppScreen.CLIP_LIST -> ClipListScreen(
                            state = uiState,
                            onBack = vm::navigateBack,
                            onOpenSettings = vm::openSettings,
                            onAddClip = vm::addClip,
                            onAddClipAtTimestamp = vm::addClipAtTimestamp,
                            onDeleteClip = vm::deleteClip,
                            onVoteClipFeedback = vm::voteClipFeedback,
                            onUpdateClipRange = vm::updateClipRange,
                            onUpdateClipCropPosition = vm::updateClipCropPosition,
                            onStartDownloads = vm::startDownloads, cropMode = uiState.cropMode, prefer1080p = uiState.prefer1080p, aiPromptInput = uiState.aiPromptInput, isFindingAiClips = uiState.isFindingAiClips, aiFinderMessage = uiState.aiFinderMessage, onCropModeChanged = vm::onCropModeChanged, onPrefer1080pChanged = vm::onPrefer1080pChanged, onAiPromptInputChanged = vm::onAiPromptInputChanged, onFindClipsWithAi = vm::findClipsWithAiPrompt,
                            onPreviewMoment = { baseUrl, startSec ->
                                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$baseUrl&t=${startSec}s"))) }
                            }
                        )

                        AppScreen.DOWNLOAD_PROGRESS -> DownloadProgressScreen(
                            state = uiState,
                            queueState = queueState,
                            onBack = vm::navigateBack,
                            onOpenSettings = vm::openSettings,
                            onPauseQueue = vm::pauseQueue,
                            onResumeQueue = vm::resumeQueue,
                            onCancelAll = vm::cancelAllDownloads,
                            onRetryClip = vm::retryClip,
                            onUpdateYtDlp = vm::updateYtDlp,
                            onDone = vm::backToHomeAfterComplete,
                            onPlayClip = { uri ->
                                val playIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivity(Intent.createChooser(playIntent, "Play Clip"))
                            }
                        )

                        AppScreen.SETTINGS -> SettingsScreen(
                            state = uiState,
                            onBack = vm::navigateBack,
                            onUpdateYtDlp = vm::updateYtDlp,
                            onRepairYtDlp = vm::repairYtDlp,
                            onCleanTempFiles = vm::cleanTempFiles,
                            onClearErrorLog = vm::clearErrorLog,
                            onClearTasteMemory = vm::clearTasteMemory,
                            onFetchModels = vm::fetchModelsForProvider,
                            onSaveAiProvider = vm::saveAiProvider,
                            onDeleteAiProvider = vm::deleteAiProvider,
                            onToggleAiProvider = vm::toggleAiProvider,
                            onSavePromptTemplate = vm::onSavePromptTemplate,
                            onCheckAppUpdate = vm::checkForAppUpdate,
                            onDownloadInstallUpdate = vm::downloadAndInstallUpdate, aiProvider = uiState.aiProvider, aiApiKey = uiState.aiApiKey, aiBaseUrl = uiState.aiBaseUrl, aiModel = uiState.aiModel, aiDefaultPrompt = uiState.aiDefaultPrompt, onAiProviderChanged = vm::onAiProviderChanged, onAiApiKeyChanged = vm::onAiApiKeyChanged, onAiBaseUrlChanged = vm::onAiBaseUrlChanged, onAiModelChanged = vm::onAiModelChanged, onAiDefaultPromptChanged = vm::onAiDefaultPromptChanged, availableAiModels = uiState.availableAiModels, isFetchingAiModels = uiState.isFetchingAiModels, aiModelFetchMessage = uiState.aiModelFetchMessage, onFetchAiModels = vm::fetchAiModels,
                            onOpenUrl = { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (shared.isNotBlank()) vm.onSharedTextReceived(shared)
        }
    }

    private fun requestRuntimePermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }
}
