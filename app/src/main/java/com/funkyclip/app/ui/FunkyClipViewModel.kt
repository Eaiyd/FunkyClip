package com.funkyclip.app.ui

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.funkyclip.app.BuildConfig
import com.funkyclip.app.core.AiProviderConfig
import com.funkyclip.app.core.AiProviderStore
import com.funkyclip.app.core.AppUpdateChecker
import com.funkyclip.app.core.CaptionLanguage
import com.funkyclip.app.core.ClipSignalsAnalyzer
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.CommentTimestampMiner
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.ErrorLogStore
import com.funkyclip.app.core.PrefsStore
import com.funkyclip.app.core.ReplayRanker
import com.funkyclip.app.core.SrtHelper
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.TasteMemoryStore
import com.funkyclip.app.core.ViralScorer
import com.funkyclip.app.core.ViralStylePreset
import com.funkyclip.app.core.YouTubeUrlValidator
import com.funkyclip.app.data.AppScreen
import com.funkyclip.app.data.AspectRatioOption
import com.funkyclip.app.data.ClipDraft
import com.funkyclip.app.data.DownloadMode
import com.funkyclip.app.data.QueueProgressState
import com.funkyclip.app.data.ResolutionOption
import com.funkyclip.app.data.VideoMetadata
import com.funkyclip.app.data.YouTubeRepository
import com.funkyclip.app.service.DownloadForegroundService
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class FunkyUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val previousScreen: AppScreen = AppScreen.HOME,
    val urlInput: String = "",
    val urlError: String? = null,
    val isFetching: Boolean = false,
    val fetchError: ErrorClassifier.ClassifiedError? = null,
    val videoMetadata: VideoMetadata? = null,
    val sharedBannerText: String? = null,
    val clipCountInput: String = "5",
    val targetLengthSeconds: Long = 35L,
    val aspectRatio: AspectRatioOption = AspectRatioOption.ORIGINAL_16_9,
    val resolution: ResolutionOption = ResolutionOption.P720,
    val downloadMode: DownloadMode = DownloadMode.AUTO,
    val defaultCropPosition: Float = 0.5f,
    val includeCaptions: Boolean = false,
    val captionLanguage: CaptionLanguage = CaptionLanguage.AUTO,
    val useAudioEnergyFallback: Boolean = true,
    val useCommentMining: Boolean = true,
    val useFullTranscriptScan: Boolean = true,
    val useAiViralScoring: Boolean = true,
    val lockHeatmapPeaks: Boolean = true,
    val twoPassCriticEnabled: Boolean = true,
    val sentenceSnapEnabled: Boolean = true,
    val deadAirCheckEnabled: Boolean = true,
    val qualityFloorBestOnly: Boolean = false,
    val viralStyle: ViralStylePreset = ViralStylePreset.BALANCED,
    val isAnalyzingClips: Boolean = false,
    val analysisStatusMessage: String? = null,
    val clips: List<ClipDraft> = emptyList(),
    val clipErrors: Map<String, String> = emptyMap(),
    val capacityWarning: String? = null,
    val listNotice: String? = null,
    val timelineLabel: String = "Clip Timeline",
    val audioEnergyPoints: List<ReplayRanker.HeatmapPoint> = emptyList(),
    val aiProviders: List<AiProviderConfig> = emptyList(),
    val promptTemplate: String = AiProviderStore.DEFAULT_PROMPT_TEMPLATE, val aiProvider: com.funkyclip.app.data.AiPromptClipFinder.Provider = com.funkyclip.app.data.AiPromptClipFinder.Provider.GEMINI, val aiApiKey: String = "", val aiBaseUrl: String = "", val aiModel: String = PrefsStore.DEFAULT_AI_MODEL, val aiDefaultPrompt: String = PrefsStore.DEFAULT_AI_PROMPT, val cropMode: com.funkyclip.app.data.CropMode = com.funkyclip.app.data.CropMode.ORIGINAL, val prefer1080p: Boolean = false, val aiPromptInput: String = PrefsStore.DEFAULT_AI_PROMPT, val isFindingAiClips: Boolean = false, val aiFinderMessage: String? = null,
    val fetchedModels: List<String> = emptyList(),
    val isFetchingModels: Boolean = false,
    val availableAiModels: List<String> = emptyList(), val isFetchingAiModels: Boolean = false, val aiModelFetchMessage: String = "",
    val tasteMemoryCount: Int = 0,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadPercent: Int = 0,
    val updateHasNewer: Boolean = false,
    val updateCheckMessage: String? = null,
    val updateDownloadUrl: String? = null,
    val updateApkDirectUrl: String? = null,
    val downloadedUpdatePath: String? = null,
    val freeStorageBytes: Long = 0L,
    val tempStorageBytes: Long = 0L,
    val ytDlpVersion: String = "Checking...",
    val ytDlpLastUpdated: String = "Never updated (bundled)",
    val isUpdatingYtDlp: Boolean = false,
    val ytDlpUpdateMessage: String? = null,
    val errorLogText: String = "",
    val deviceAbi: String = Build.SUPPORTED_ABIS.joinToString(", ").ifBlank { "unknown" },
    val androidVersionLabel: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
) {
    val isUrlValid: Boolean get() = YouTubeUrlValidator.isValid(urlInput)
    val requestedClipCount: Int get() = clipCountInput.toIntOrNull()?.coerceAtLeast(1) ?: 0
    val activeAiProviderCount: Int get() = aiProviders.count { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }

    val previewCapacityWarning: String?
        get() {
            val meta = videoMetadata ?: return null
            if (requestedClipCount <= 0) return null
            val maxFit = ReplayRanker.maxClipsThatFit(meta.durationSeconds, targetLengthSeconds)
            return ReplayRanker.buildCapacityWarning(requestedClipCount, maxFit, targetLengthSeconds, meta.durationSeconds)
        }

    val totalClipDurationSeconds: Long get() = clips.sumOf { it.durationSeconds }
    val estimatedTotalSizeMb: Long get() = clips.sumOf { ClipValidator.estimateSizeMb(it.durationSeconds, aspectRatio.isVerticalCrop, resolution.maxHeight) }
    val canDownloadAll: Boolean get() = clips.isNotEmpty() && clipErrors.isEmpty()
}

class FunkyClipViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(FunkyUiState())
    val uiState: StateFlow<FunkyUiState> = _uiState.asStateFlow()
    val queueState: StateFlow<QueueProgressState> = DownloadForegroundService.queueState

    init {
        val ctx = getApplication<Application>()
        _uiState.update {
            it.copy(
                aiProviders = AiProviderStore.loadProviders(ctx),
                useAiViralScoring = AiProviderStore.isAiScoringEnabled(ctx),
                useAudioEnergyFallback = AiProviderStore.isAudioEnergyEnabled(ctx),
                useCommentMining = AiProviderStore.isCommentMiningEnabled(ctx),
                useFullTranscriptScan = AiProviderStore.isFullTranscriptScanEnabled(ctx),
                lockHeatmapPeaks = AiProviderStore.isLockHeatmapPeaksEnabled(ctx),
                twoPassCriticEnabled = AiProviderStore.isTwoPassCriticEnabled(ctx),
                sentenceSnapEnabled = AiProviderStore.isSentenceSnapEnabled(ctx),
                deadAirCheckEnabled = AiProviderStore.isDeadAirCheckEnabled(ctx),
                qualityFloorBestOnly = AiProviderStore.isQualityFloorEnabled(ctx),
                captionLanguage = AiProviderStore.getCaptionLanguage(ctx),
                viralStyle = AiProviderStore.getViralStyle(ctx),
                promptTemplate = AiProviderStore.getPromptTemplate(ctx),
                tasteMemoryCount = TasteMemoryStore.getTotalCount(ctx), aiProvider = PrefsStore.getAiProvider(ctx), aiApiKey = PrefsStore.getAiApiKey(ctx), aiBaseUrl = PrefsStore.getAiBaseUrl(ctx), aiModel = PrefsStore.getAiModel(ctx), aiDefaultPrompt = PrefsStore.getAiDefaultPrompt(ctx), aiPromptInput = PrefsStore.getAiDefaultPrompt(ctx), cropMode = PrefsStore.getCropMode(ctx), prefer1080p = PrefsStore.isPrefer1080p(ctx), aspectRatio = if (PrefsStore.getCropMode(ctx) == com.funkyclip.app.data.CropMode.ORIGINAL) AspectRatioOption.ORIGINAL_16_9 else AspectRatioOption.CROP_9_16, resolution = if (PrefsStore.isPrefer1080p(ctx)) ResolutionOption.P1080 else ResolutionOption.P720
            )
        }
        val restored = DownloadForegroundService.restoreSavedQueue(ctx)
        if (restored && DownloadForegroundService.queueState.value.hasPendingItems) {
            _uiState.update { it.copy(currentScreen = AppScreen.DOWNLOAD_PROGRESS) }
        }
        refreshDiagnostics()
        viewModelScope.launch {
            YouTubeRepository.ensureInitialized(ctx)
            refreshDiagnostics()
        }
    }

    fun onSharedTextReceived(sharedText: String) {
        val extracted = YouTubeUrlValidator.extractFirstYouTubeUrl(sharedText) ?: return
        _uiState.update {
            it.copy(currentScreen = AppScreen.HOME, urlInput = extracted, urlError = null, fetchError = null, sharedBannerText = "Link received from YouTube — fetching details...")
        }
        fetchVideo()
    }

    fun onUrlChanged(value: String) {
        val trimmed = value.trim()
        val error = when {
            trimmed.isEmpty() -> null
            !YouTubeUrlValidator.isValid(trimmed) -> "Enter a valid YouTube or youtu.be link."
            else -> null
        }
        _uiState.update { it.copy(urlInput = value, urlError = error, fetchError = null, sharedBannerText = null) }
    }

    fun clearUrl() {
        _uiState.update {
            it.copy(urlInput = "", urlError = null, fetchError = null, videoMetadata = null, sharedBannerText = null, clips = emptyList(), clipErrors = emptyMap(), capacityWarning = null, audioEnergyPoints = emptyList())
        }
    }

    fun fetchVideo() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (!YouTubeUrlValidator.isValid(rawUrl)) {
            _uiState.update { it.copy(urlError = "Enter a valid YouTube or youtu.be link.") }
            return
        }
        _uiState.update {
            it.copy(isFetching = true, fetchError = null, urlError = null, videoMetadata = null, clips = emptyList(), clipErrors = emptyMap(), capacityWarning = null, audioEnergyPoints = emptyList())
        }
        viewModelScope.launch {
            launch {
                val quick = YouTubeRepository.fetchQuickPreview(rawUrl)
                if (quick != null) {
                    _uiState.update { cur -> if (cur.isFetching && cur.videoMetadata == null && cur.urlInput.trim() == rawUrl) cur.copy(videoMetadata = quick) else cur }
                }
            }
            YouTubeRepository.fetchVideoMetadata(getApplication(), rawUrl).fold(
                onSuccess = { meta ->
                    _uiState.update { it.copy(isFetching = false, videoMetadata = meta, sharedBannerText = null) }
                    refreshDiagnostics()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isFetching = false, fetchError = ErrorClassifier.classify(err.message ?: "Failed to fetch video info."), sharedBannerText = null) }
                    refreshDiagnostics()
                }
            )
        }
    }

    fun openClipSettings() {
        if (_uiState.value.videoMetadata != null) {
            _uiState.update { it.copy(previousScreen = it.currentScreen, currentScreen = AppScreen.CLIP_SETTINGS, analysisStatusMessage = null) }
            refreshDiagnostics()
        }
    }

    fun onClipCountChanged(raw: String) = _uiState.update { it.copy(clipCountInput = raw.filter { ch -> ch.isDigit() }) }
    fun onTargetLengthChanged(seconds: Long) = _uiState.update { it.copy(targetLengthSeconds = seconds.coerceIn(ClipValidator.MIN_CLIP_SECONDS, ClipValidator.MAX_CLIP_SECONDS)) }
    fun onAspectRatioChanged(option: AspectRatioOption) = _uiState.update { it.copy(aspectRatio = option) }
    fun onResolutionChanged(option: ResolutionOption) = _uiState.update { it.copy(resolution = option) }
    fun onDownloadModeChanged(mode: DownloadMode) = _uiState.update { it.copy(downloadMode = mode) }
    fun onDefaultCropPositionChanged(position: Float) {
        val clamped = position.coerceIn(0f, 1f)
        _uiState.update { st -> st.copy(defaultCropPosition = clamped, clips = st.clips.map { it.copy(cropPosition = clamped) }) }
    }
    fun onIncludeCaptionsChanged(enabled: Boolean) = _uiState.update { it.copy(includeCaptions = enabled) }
    fun onCaptionLanguageChanged(lang: CaptionLanguage) {
        AiProviderStore.setCaptionLanguage(getApplication(), lang)
        _uiState.update { it.copy(captionLanguage = lang) }
    }
    fun onUseAudioEnergyFallbackChanged(enabled: Boolean) {
        AiProviderStore.setAudioEnergyEnabled(getApplication(), enabled)
        _uiState.update { it.copy(useAudioEnergyFallback = enabled) }
    }
    fun onUseCommentMiningChanged(enabled: Boolean) {
        AiProviderStore.setCommentMiningEnabled(getApplication(), enabled)
        _uiState.update { it.copy(useCommentMining = enabled) }
    }
    fun onUseFullTranscriptScanChanged(enabled: Boolean) {
        AiProviderStore.setFullTranscriptScanEnabled(getApplication(), enabled)
        _uiState.update { it.copy(useFullTranscriptScan = enabled) }
    }
    fun onUseAiViralScoringChanged(enabled: Boolean) {
        AiProviderStore.setAiScoringEnabled(getApplication(), enabled)
        _uiState.update { it.copy(useAiViralScoring = enabled) }
    }
    fun onLockHeatmapPeaksChanged(enabled: Boolean) {
        AiProviderStore.setLockHeatmapPeaksEnabled(getApplication(), enabled)
        _uiState.update { it.copy(lockHeatmapPeaks = enabled) }
    }
    fun onTwoPassCriticChanged(enabled: Boolean) {
        AiProviderStore.setTwoPassCriticEnabled(getApplication(), enabled)
        _uiState.update { it.copy(twoPassCriticEnabled = enabled) }
    }
    fun onSentenceSnapChanged(enabled: Boolean) {
        AiProviderStore.setSentenceSnapEnabled(getApplication(), enabled)
        _uiState.update { it.copy(sentenceSnapEnabled = enabled) }
    }
    fun onDeadAirCheckChanged(enabled: Boolean) {
        AiProviderStore.setDeadAirCheckEnabled(getApplication(), enabled)
        _uiState.update { it.copy(deadAirCheckEnabled = enabled) }
    }
    fun onQualityFloorChanged(enabled: Boolean) {
        AiProviderStore.setQualityFloorEnabled(getApplication(), enabled)
        _uiState.update { it.copy(qualityFloorBestOnly = enabled) }
    }
    fun onViralStyleChanged(style: ViralStylePreset) {
        AiProviderStore.setViralStyle(getApplication(), style)
        _uiState.update { it.copy(viralStyle = style) }
    }
    fun onSavePromptTemplate(template: String) {
        val cleaned = template.trim().ifBlank { AiProviderStore.DEFAULT_PROMPT_TEMPLATE }
        AiProviderStore.setPromptTemplate(getApplication(), cleaned)
        _uiState.update { it.copy(promptTemplate = cleaned) }
    }

    fun voteClipFeedback(clipId: String, vote: Int) {
        val ctx = getApplication<Application>()
        val target = _uiState.value.clips.firstOrNull { it.id == clipId } ?: return
        val newVote = if (target.feedbackVote == vote) 0 else vote
        if (newVote != 0) {
            val label = target.hookTitle?.takeIf { it.isNotBlank() } ?: target.viralReason.orEmpty()
            if (label.isNotBlank()) TasteMemoryStore.recordVote(ctx, label, newVote)
        }
        _uiState.update { st ->
            st.copy(
                clips = st.clips.map { if (it.id == clipId) it.copy(feedbackVote = newVote) else it },
                tasteMemoryCount = TasteMemoryStore.getTotalCount(ctx), aiProvider = PrefsStore.getAiProvider(ctx), aiApiKey = PrefsStore.getAiApiKey(ctx), aiBaseUrl = PrefsStore.getAiBaseUrl(ctx), aiModel = PrefsStore.getAiModel(ctx), aiDefaultPrompt = PrefsStore.getAiDefaultPrompt(ctx), aiPromptInput = PrefsStore.getAiDefaultPrompt(ctx), cropMode = PrefsStore.getCropMode(ctx), prefer1080p = PrefsStore.isPrefer1080p(ctx), aspectRatio = if (PrefsStore.getCropMode(ctx) == com.funkyclip.app.data.CropMode.ORIGINAL) AspectRatioOption.ORIGINAL_16_9 else AspectRatioOption.CROP_9_16, resolution = if (PrefsStore.isPrefer1080p(ctx)) ResolutionOption.P1080 else ResolutionOption.P720
            )
        }
    }

    fun onAiProviderChanged(p: com.funkyclip.app.data.AiPromptClipFinder.Provider) { PrefsStore.setAiProvider(getApplication(), p); _uiState.update { it.copy(aiProvider = p) } }; fun onAiApiKeyChanged(v: String) { PrefsStore.setAiApiKey(getApplication(), v); _uiState.update { it.copy(aiApiKey = v) } }; fun onAiBaseUrlChanged(v: String) { PrefsStore.setAiBaseUrl(getApplication(), v); _uiState.update { it.copy(aiBaseUrl = v) } }; fun onAiModelChanged(v: String) { PrefsStore.setAiModel(getApplication(), v); _uiState.update { it.copy(aiModel = v) } }; fun onAiDefaultPromptChanged(v: String) { PrefsStore.setAiDefaultPrompt(getApplication(), v); _uiState.update { it.copy(aiDefaultPrompt = v, aiPromptInput = v) } }; fun onAiPromptInputChanged(v: String) { _uiState.update { it.copy(aiPromptInput = v) } }; fun onCropModeChanged(m: com.funkyclip.app.data.CropMode) { PrefsStore.setCropMode(getApplication(), m); _uiState.update { it.copy(cropMode = m, aspectRatio = if (m == com.funkyclip.app.data.CropMode.ORIGINAL) AspectRatioOption.ORIGINAL_16_9 else AspectRatioOption.CROP_9_16) } }; fun onPrefer1080pChanged(e: Boolean) { PrefsStore.setPrefer1080p(getApplication(), e); _uiState.update { it.copy(prefer1080p = e, resolution = if (e) ResolutionOption.P1080 else ResolutionOption.P720) } }; fun findClipsWithAiPrompt() { val st = _uiState.value; val meta = st.videoMetadata ?: return; if (st.isFindingAiClips) return; if (st.aiApiKey.isBlank()) { _uiState.update { it.copy(aiFinderMessage = "Please set your AI API key in Settings first.") }; return }; val promptText = st.aiPromptInput.trim().ifBlank { st.aiDefaultPrompt }; _uiState.update { it.copy(isFindingAiClips = true, aiFinderMessage = "Finding clips with AI...") }; viewModelScope.launch { val ctx = getApplication<Application>(); val rawSrt = YouTubeRepository.fetchCaptionsRaw(ctx, meta, st.captionLanguage); val heatmapSummary = meta.heatmap.take(8).joinToString(", ") { "${it.startSeconds}s" }; val transcriptExcerpt = rawSrt?.take(4000).orEmpty(); val cfg = com.funkyclip.app.data.AiPromptClipFinder.Config(provider = st.aiProvider, apiKey = st.aiApiKey, model = st.aiModel.ifBlank { PrefsStore.DEFAULT_AI_MODEL }, baseUrl = st.aiBaseUrl.trim().ifBlank { null }); com.funkyclip.app.data.AiPromptClipFinder.findClips(cfg, promptText, meta.title, meta.durationSeconds.toDouble(), heatmapSummary, transcriptExcerpt).fold(onSuccess = { list -> if (list.isEmpty()) { _uiState.update { it.copy(isFindingAiClips = false, aiFinderMessage = "AI returned no clip suggestions for this prompt.") } } else { val added = list.mapIndexed { i, s -> ClipDraft(id = UUID.randomUUID().toString(), number = st.clips.size + i + 1, startSeconds = s.startSec.toLong(), endSeconds = s.endSec.toLong(), hookTitle = s.title.ifBlank { null }, viralReason = s.reason.ifBlank { "AI prompt suggestion" }, cropPosition = st.defaultCropPosition) }; val merged = renumberClips((st.clips + added).sortedBy { it.startSeconds }); _uiState.update { it.copy(isFindingAiClips = false, clips = merged, clipErrors = validateDrafts(merged, meta.durationSeconds), aiFinderMessage = "Added ${added.size} AI clip suggestion${if (added.size == 1) "" else "s"}!") } } }, onFailure = { err -> _uiState.update { it.copy(isFindingAiClips = false, aiFinderMessage = "AI failed: ${err.message ?: "Unknown error"}") } }) } }; fun clearTasteMemory() {
        TasteMemoryStore.clearAll(getApplication())
        _uiState.update { it.copy(tasteMemoryCount = 0) }
    }

    fun checkForAppUpdate() {
        if (_uiState.value.isCheckingUpdate) return
        _uiState.update { it.copy(isCheckingUpdate = true, updateCheckMessage = "Checking GitHub Releases...", updateHasNewer = false) }
        viewModelScope.launch {
            AppUpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME).fold(
                onSuccess = { info ->
                        val cached = if (info.hasUpdate) AppUpdateChecker.getCachedApkIfValid(getApplication<Application>()) else null
                    val msg = if (info.hasUpdate) {
                        if (cached != null) "Update v${info.latestVersion} already downloaded — tap Install Update." else if (info.apkDownloadUrl != null) "Update available: v${info.latestVersion} (ready to install in-app)"
                        else "Update available: v${info.latestVersion} (open GitHub Releases)"
                    } else "You're on the latest version (v${BuildConfig.VERSION_NAME})."
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateHasNewer = info.hasUpdate,
                            updateCheckMessage = msg,
                            updateDownloadUrl = info.releaseUrl,
                            updateApkDirectUrl = info.apkDownloadUrl,
                                downloadedUpdatePath = cached?.absolutePath
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateHasNewer = false,
                            updateCheckMessage = "Check failed: ${err.message ?: "Offline"}",
                            updateDownloadUrl = AppUpdateChecker.ACTIONS_FALLBACK_URL,
                            updateApkDirectUrl = null
                        )
                    }
                }
            )
        }
    }

    fun downloadAndInstallUpdate(launchContext: Context? = null) {
        val ctx = launchContext ?: getApplication<Application>()
        val existing = AppUpdateChecker.getCachedApkIfValid(getApplication<Application>())
        if (existing != null) {
            _uiState.update { it.copy(downloadedUpdatePath = existing.absolutePath) }
            val launchRes = AppUpdateChecker.launchApkInstaller(ctx, existing)
            launchRes.fold(
                onSuccess = {
                    _uiState.update { it.copy(updateCheckMessage = "Installer opened — tap Install to finish updating.") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(updateCheckMessage = err.message ?: "Tap Install to finish updating.") }
                }
            )
            return
        }
        val apkUrl = _uiState.value.updateApkDirectUrl ?: return
        if (_uiState.value.isDownloadingUpdate) return
        _uiState.update { it.copy(isDownloadingUpdate = true, updateDownloadPercent = 0, updateCheckMessage = "Downloading update (0%)...") }
        viewModelScope.launch {
           
            val dl = AppUpdateChecker.downloadApkToCache(ctx, apkUrl) { pct ->
                _uiState.update { it.copy(updateDownloadPercent = pct, updateCheckMessage = "Downloading update ($pct%)...") }
            }
            dl.fold(
                onSuccess = { file ->
                    _uiState.update { it.copy(isDownloadingUpdate = false, updateDownloadPercent = 100, downloadedUpdatePath = file.absolutePath, updateCheckMessage = "Launching Android installer...") }
                    val launchRes = AppUpdateChecker.launchApkInstaller(ctx, file)
                    launchRes.onSuccess { _uiState.update { it.copy(updateCheckMessage = "Installer opened — tap Install to finish updating.") } }
                    launchRes.onFailure { err ->
                        _uiState.update { it.copy(updateCheckMessage = err.message ?: "Tap Install to finish updating.") }
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isDownloadingUpdate = false, updateCheckMessage = "Download failed: ${err.message ?: "Retry or open GitHub."}") }
                }
            )
        }
    }

    fun fetchAiModels() { val st = _uiState.value; if (st.isFetchingAiModels) return; val baseUrl = st.aiBaseUrl.trim(); val apiKey = st.aiApiKey.trim(); if (baseUrl.isBlank() || apiKey.isBlank()) { _uiState.update { it.copy(aiModelFetchMessage = "Enter Base URL and API Key first.") }; return }; _uiState.update { it.copy(isFetchingAiModels = true, aiModelFetchMessage = "Fetching models...") }; viewModelScope.launch { com.funkyclip.app.data.AiPromptClipFinder.fetchAvailableModels(baseUrl, apiKey).fold(onSuccess = { models -> val selected = st.aiModel.takeIf { it.isNotBlank() && models.contains(it) } ?: models.firstOrNull().orEmpty(); if (selected.isNotBlank() && selected != st.aiModel) { PrefsStore.setAiModel(getApplication(), selected) }; _uiState.update { it.copy(isFetchingAiModels = false, availableAiModels = models, aiModel = selected, aiModelFetchMessage = "Loaded ${models.size} model${if (models.size == 1) "" else "s"}") } }, onFailure = { err -> _uiState.update { it.copy(isFetchingAiModels = false, aiModelFetchMessage = err.message ?: "Failed to fetch models.") } }) } }; fun fetchModelsForProvider(baseUrl: String, apiKey: String) {
        if (_uiState.value.isFetchingModels) return
        _uiState.update { it.copy(isFetchingModels = true, aiModelFetchMessage = "Fetching available models...", fetchedModels = emptyList()) }
        viewModelScope.launch {
            ViralScorer.fetchAvailableModels(baseUrl, apiKey).fold(
                onSuccess = { models -> _uiState.update { it.copy(isFetchingModels = false, fetchedModels = models, aiModelFetchMessage = "Connected! Found ${models.size} models.") } },
                onFailure = { err -> _uiState.update { it.copy(isFetchingModels = false, aiModelFetchMessage = "Failed: ${err.message ?: "Check Base URL & API Key"}") } }
            )
        }
    }

    fun saveAiProvider(config: AiProviderConfig) {
        val current = _uiState.value.aiProviders.toMutableList()
        val idx = current.indexOfFirst { it.id == config.id }
        if (idx >= 0) current[idx] = config else current.add(config)
        AiProviderStore.saveProviders(getApplication(), current)
        _uiState.update { it.copy(aiProviders = current, aiModelFetchMessage = "Saved ${config.name} (${config.model.ifBlank { "auto" }})") }
    }

    fun deleteAiProvider(id: String) {
        val updated = _uiState.value.aiProviders.filterNot { it.id == id }
        AiProviderStore.saveProviders(getApplication(), updated)
        _uiState.update { it.copy(aiProviders = updated) }
    }

    fun toggleAiProvider(id: String, enabled: Boolean) {
        val updated = _uiState.value.aiProviders.map { if (it.id == id) it.copy(enabled = enabled) else it }
        AiProviderStore.saveProviders(getApplication(), updated)
        _uiState.update { it.copy(aiProviders = updated) }
    }

    fun generateClipList() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        if (state.isAnalyzingClips) return
        val requested = state.requestedClipCount.coerceAtLeast(1)
        val length = state.targetLengthSeconds.coerceIn(ClipValidator.MIN_CLIP_SECONDS, ClipValidator.MAX_CLIP_SECONDS)
        val shouldRunAudioFallback = !meta.hasReplayData && state.useAudioEnergyFallback
        val shouldRunComments = state.useCommentMining
        val shouldRunAi = state.useAiViralScoring && state.activeAiProviderCount > 0

        _uiState.update { it.copy(isAnalyzingClips = true, analysisStatusMessage = "Fetching comments, captions & signals in parallel...") }

        viewModelScope.launch {
            val ctx = getApplication<Application>()
            // Parallel data fetch for speed!
            var energyPoints: List<ReplayRanker.HeatmapPoint> = emptyList()
            var commentMoments: List<CommentTimestampMiner.MinedMoment> = emptyList()
            var rawSrt: String? = null

            coroutineScope {
                val energyJob = async { if (shouldRunAudioFallback) YouTubeRepository.analyzeAudioEnergyFallback(ctx, meta).getOrNull().orEmpty() else emptyList() }
                val commentsJob = async { if (shouldRunComments) YouTubeRepository.fetchCommentMoments(ctx, meta) else emptyList() }
                val captionsJob = async { if (shouldRunAi || state.sentenceSnapEnabled || state.deadAirCheckEnabled) YouTubeRepository.fetchCaptionsRaw(ctx, meta, state.captionLanguage) else null }

                energyPoints = energyJob.await()
                commentMoments = commentsJob.await()
                rawSrt = captionsJob.await()
            }

            val cues = if (!rawSrt.isNullOrBlank()) SrtHelper.parseCues(rawSrt!!) else emptyList()
            val pacePoints = if (cues.isNotEmpty()) ClipSignalsAnalyzer.buildSpeakingPaceSignal(cues, meta.durationSeconds) else emptyList()
            val commentPoints = CommentTimestampMiner.toHeatmapPoints(commentMoments, meta.durationSeconds, length)
            val usedAudioEnergy = energyPoints.isNotEmpty()

            val blendedSignal = ReplayRanker.blendSignals(
                videoDurationSeconds = meta.durationSeconds,
                heatmap = meta.heatmap,
                comments = commentPoints,
                audioEnergy = energyPoints,
                speakingPace = pacePoints
            )
            val displayTimeline = if (meta.heatmap.isNotEmpty()) meta.heatmap else blendedSignal

            val rawHeatmapTop = if (meta.hasReplayData && state.lockHeatmapPeaks) {
                ReplayRanker.rankTopWindows(
                    heatmap = meta.heatmap,
                    videoDurationSeconds = meta.durationSeconds,
                    requestedCount = minOf(3, maxOf(1, requested / 2)),
                    clipLengthSeconds = length
                ).windows
            } else emptyList()

            val ranking = if (blendedSignal.isNotEmpty()) {
                ReplayRanker.rankTopWindows(blendedSignal, meta.durationSeconds, (requested * 2).coerceIn(requested, 15), length)
            } else {
                ReplayRanker.generateManualStarterWindows(meta.durationSeconds, (requested * 2).coerceIn(requested, 15), length)
            }

            val commentHitSet = commentMoments.take(15).map { it.timestampSeconds }.toSet()
            fun overlapsCommentPeak(s: Long, e: Long) = commentHitSet.any { ts -> ts in (s - 5L)..(e + 5L) }
            fun overlapsLockedPeak(s: Long, e: Long) = rawHeatmapTop.any { w ->
                minOf(w.endSeconds, e) - maxOf(w.startSeconds, s) >= 8L
            }

            val chaptersHint = meta.chapters.take(12).joinToString(", ") { "${it.startSeconds}s:${it.title.take(28)}" }
            val tasteHint = TasteMemoryStore.buildPromptHint(ctx)
            val signalHints = buildString {
                if (rawHeatmapTop.isNotEmpty()) append("Heatmap highs: ${rawHeatmapTop.joinToString(", ") { "${it.startSeconds}s" }}. ")
                if (commentMoments.isNotEmpty()) append("Comment spikes: ${commentMoments.take(6).joinToString(", ") { "${it.timestampSeconds}s" }}.")
            }.trim()

            var notice = buildString {
                append(
                    when {
                        meta.hasReplayData && commentMoments.isNotEmpty() -> "Heatmap + ${commentMoments.size} comment boosts"
                        meta.hasReplayData -> "YouTube Most Replayed"
                        usedAudioEnergy -> "FFmpeg audio energy"
                        commentMoments.isNotEmpty() -> "${commentMoments.size} comment timestamps"
                        else -> "Even starter windows"
                    }
                )
                if (pacePoints.isNotEmpty()) append(" + speaking pace")
            }
            val timelineLabel = when {
                meta.hasReplayData && commentMoments.isNotEmpty() -> "Most Replayed + Comments Timeline (tap to add clip)"
                meta.hasReplayData -> "Most Replayed Timeline (tap to add clip)"
                usedAudioEnergy -> "Audio Energy Timeline (tap to add clip)"
                else -> "Clip Timeline (tap to add clip)"
            }

            var aiClips: List<ViralScorer.ScoredClip> = emptyList()
            if (shouldRunAi && !rawSrt.isNullOrBlank()) {
                val chunks = if (state.useFullTranscriptScan) {
                    SrtHelper.buildTranscriptChunks(rawSrt!!, bucketSeconds = 15L, chunkMaxChars = 4500, overlapBuckets = 2, maxChunks = 6)
                } else emptyList()

                _uiState.update {
                    it.copy(analysisStatusMessage = if (chunks.size > 1) "Scanning ${chunks.size} transcript chunks in parallel..." else "AI scoring (${state.viralStyle.label})...")
                }

                val pass1Res = if (chunks.isNotEmpty()) {
                    ViralScorer.scoreTranscriptChunksParallel(
                        providers = state.aiProviders,
                        videoTitle = meta.title,
                        videoDurationSeconds = meta.durationSeconds,
                        chunks = chunks,
                        signalHints = signalHints,
                        targetLengthSeconds = length,
                        requestedCount = requested,
                        style = state.viralStyle,
                        customTemplate = state.promptTemplate,
                        chaptersHint = chaptersHint,
                        tasteHint = tasteHint
                    )
                } else {
                    val candidates = ranking.windows.mapIndexed { idx, w ->
                        ViralScorer.CandidateWindow(idx + 1, w.startSeconds, w.endSeconds, w.averageScore, SrtHelper.extractWindowText(rawSrt!!, w.startSeconds, w.endSeconds))
                    }
                    ViralScorer.scoreWithFailover(
                        providers = state.aiProviders,
                        videoTitle = meta.title,
                        videoDurationSeconds = meta.durationSeconds,
                        candidates = candidates,
                        targetLengthSeconds = length,
                        requestedCount = requested,
                        style = state.viralStyle,
                        customTemplate = state.promptTemplate,
                        chaptersHint = chaptersHint,
                        tasteHint = tasteHint
                    )
                }

                pass1Res.fold(
                    onSuccess = { pass1 ->
                        aiClips = pass1.clips
                        notice = "AI ${state.viralStyle.label} (${pass1.chunksScanned} chunk${if (pass1.chunksScanned == 1) "" else "s"}) via ${pass1.providerUsed}"

                        // Pass 2 Strict Critic
                        if (state.twoPassCriticEnabled && (aiClips.size >= 4 || rawHeatmapTop.isNotEmpty())) {
                            _uiState.update { it.copy(analysisStatusMessage = "Running Pass 2 Shorts-editor critic...") }
                            val combinedForCritic = mutableListOf<ViralScorer.CandidateWindow>()
                            aiClips.take(10).forEach { c ->
                                combinedForCritic.add(
                                    ViralScorer.CandidateWindow(combinedForCritic.size + 1, c.startSeconds, c.endSeconds, c.viralScore / 100.0, SrtHelper.extractWindowText(rawSrt!!, c.startSeconds, c.endSeconds))
                                )
                            }
                            rawHeatmapTop.forEach { hw ->
                                val already = combinedForCritic.any { minOf(it.endSeconds, hw.endSeconds) - maxOf(it.startSeconds, hw.startSeconds) >= 10L }
                                if (!already) {
                                    combinedForCritic.add(
                                        ViralScorer.CandidateWindow(combinedForCritic.size + 1, hw.startSeconds, hw.endSeconds, hw.averageScore.coerceAtLeast(0.85), SrtHelper.extractWindowText(rawSrt!!, hw.startSeconds, hw.endSeconds))
                                    )
                                }
                            }
                            val pass2 = ViralScorer.runTwoPassCritic(
                                providers = state.aiProviders,
                                videoTitle = meta.title,
                                videoDurationSeconds = meta.durationSeconds,
                                shortlist = combinedForCritic,
                                targetLengthSeconds = length,
                                requestedCount = requested,
                                style = state.viralStyle,
                                chaptersHint = chaptersHint,
                                tasteHint = tasteHint
                            )
                            pass2.getOrNull()?.let { crit ->
                                aiClips = crit.clips
                                notice = "$notice + Critic"
                            }
                        }
                    },
                    onFailure = { err ->
                        ErrorLogStore.append(ctx, "AI_VIRAL_SCORE", err.message.orEmpty())
                        notice = "$notice (AI skipped: ${err.message?.take(50)})"
                    }
                )
            }

            // Build final ClipDraft list with GUARANTEED Locked Heatmap Peaks + quality floor + sentence snap + dead-air check
            val assembled = mutableListOf<ClipDraft>()
            fun addUnique(draft: ClipDraft) {
                val overlaps = assembled.any { ex ->
                    val ov = minOf(ex.endSeconds, draft.endSeconds) - maxOf(ex.startSeconds, draft.startSeconds)
                    ov > (minOf(ex.durationSeconds, draft.durationSeconds) / 2L)
                }
                if (!overlaps) assembled.add(draft)
            }

            // 1. Add AI clips (applying dead-air penalty & quality floor)
            val filteredAi = if (state.qualityFloorBestOnly) {
                aiClips.filter { it.viralScore >= 72 && !it.needsContext }.ifEmpty { aiClips.take(2) }
            } else {
                aiClips.sortedByDescending { it.viralScore - (if (it.needsContext) 15 else 0) }
            }

            for (c in filteredAi) {
                val (s, e) = if (state.sentenceSnapEnabled && cues.isNotEmpty()) {
                    ClipSignalsAnalyzer.snapToSentenceBoundaries(c.startSeconds, c.endSeconds, cues, meta.durationSeconds)
                } else c.startSeconds to c.endSeconds
                val deadAir = if (state.deadAirCheckEnabled && cues.isNotEmpty()) {
                    ClipSignalsAnalyzer.estimateDeadAirRatio(s, e, cues)
                } else null
                val adjustedScore = if (deadAir != null && deadAir > 0.35f) (c.viralScore - 10).coerceAtLeast(0) else c.viralScore
                addUnique(
                    ClipDraft(
                        id = UUID.randomUUID().toString(),
                        number = assembled.size + 1,
                        startSeconds = s,
                        endSeconds = e,
                        isPeakReplay = meta.hasReplayData,
                        isLockedHeatmapPeak = overlapsLockedPeak(s, e),
                        isAudioEnergyPeak = usedAudioEnergy,
                        isCommentPeak = overlapsCommentPeak(s, e),
                        viralScore = adjustedScore,
                        viralReason = c.reason,
                        hookTitle = c.hookTitle.ifBlank { null },
                        hookScore = c.hookScore,
                        emotionScore = c.emotionScore,
                        clarityScore = c.clarityScore,
                        needsContext = c.needsContext,
                        deadAirRatio = deadAir,
                        cropPosition = state.defaultCropPosition
                    )
                )
            }

            // 2. Guarantee top raw heatmap peaks are NEVER missed!
            if (state.lockHeatmapPeaks && rawHeatmapTop.isNotEmpty()) {
                for (hw in rawHeatmapTop) {
                    val alreadyCovered = assembled.any { ex ->
                        minOf(ex.endSeconds, hw.endSeconds) - maxOf(ex.startSeconds, hw.startSeconds) >= 8L
                    }
                    if (!alreadyCovered) {
                        val (s, e) = if (state.sentenceSnapEnabled && cues.isNotEmpty()) {
                            ClipSignalsAnalyzer.snapToSentenceBoundaries(hw.startSeconds, hw.endSeconds, cues, meta.durationSeconds)
                        } else hw.startSeconds to hw.endSeconds
                        val deadAir = if (state.deadAirCheckEnabled && cues.isNotEmpty()) ClipSignalsAnalyzer.estimateDeadAirRatio(s, e, cues) else null
                        if (assembled.size >= requested) {
                            val lowestIdx = assembled.indices.filter { !assembled[it].isLockedHeatmapPeak }.minByOrNull { assembled[it].viralScore ?: 0 }
                            if (lowestIdx != null) assembled.removeAt(lowestIdx)
                        }
                        addUnique(
                            ClipDraft(
                                id = UUID.randomUUID().toString(),
                                number = assembled.size + 1,
                                startSeconds = s,
                                endSeconds = e,
                                isPeakReplay = true,
                                isLockedHeatmapPeak = true,
                                isCommentPeak = overlapsCommentPeak(s, e),
                                avgReplayScore = hw.averageScore,
                                viralReason = "Top heatmap replay spike",
                                deadAirRatio = deadAir,
                                cropPosition = state.defaultCropPosition
                            )
                        )
                    }
                }
            }

            // 3. Fill remaining slots with signal-ranked windows if needed (unless quality floor Best Only is on)
            if (assembled.isEmpty() || (!state.qualityFloorBestOnly && assembled.size < requested)) {
                for (w in ranking.windows) {
                    if (assembled.size >= requested) break
                    val (s, e) = if (state.sentenceSnapEnabled && cues.isNotEmpty()) {
                        ClipSignalsAnalyzer.snapToSentenceBoundaries(w.startSeconds, w.endSeconds, cues, meta.durationSeconds)
                    } else w.startSeconds to w.endSeconds
                    val deadAir = if (state.deadAirCheckEnabled && cues.isNotEmpty()) ClipSignalsAnalyzer.estimateDeadAirRatio(s, e, cues) else null
                    addUnique(
                        ClipDraft(
                            id = UUID.randomUUID().toString(),
                            number = assembled.size + 1,
                            startSeconds = s,
                            endSeconds = e,
                            isPeakReplay = meta.hasReplayData && w.averageScore > 0.0,
                            isLockedHeatmapPeak = overlapsLockedPeak(s, e),
                            isAudioEnergyPeak = usedAudioEnergy && w.averageScore > 0.0,
                            isCommentPeak = overlapsCommentPeak(s, e),
                            avgReplayScore = w.averageScore,
                            deadAirRatio = deadAir,
                            cropPosition = state.defaultCropPosition
                        )
                    )
                }
            }

            val finalClips = renumberClips(assembled.sortedBy { it.startSeconds }.take(requested))
            val errors = validateDrafts(finalClips, meta.durationSeconds)
            _uiState.update {
                it.copy(
                    isAnalyzingClips = false,
                    analysisStatusMessage = null,
                    clips = finalClips,
                    clipErrors = errors,
                    capacityWarning = ranking.capacityWarning,
                    listNotice = notice,
                    timelineLabel = timelineLabel,
                    audioEnergyPoints = displayTimeline,
                    previousScreen = AppScreen.CLIP_SETTINGS,
                    currentScreen = AppScreen.CLIP_LIST
                )
            }
            refreshDiagnostics()
        }
    }

    fun addClipAtTimestamp(centerSeconds: Long) {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val len = state.targetLengthSeconds.coerceIn(ClipValidator.MIN_CLIP_SECONDS, ClipValidator.MAX_CLIP_SECONDS)
        val half = len / 2L
        val start = (centerSeconds - half).coerceIn(0L, (meta.durationSeconds - len).coerceAtLeast(0L))
        val end = (start + len).coerceAtMost(meta.durationSeconds)
        val updated = renumberClips(
            (state.clips + ClipDraft(
                id = UUID.randomUUID().toString(),
                number = state.clips.size + 1,
                startSeconds = start,
                endSeconds = end,
                isPeakReplay = meta.hasReplayData,
                isLockedHeatmapPeak = meta.hasReplayData,
                viralReason = "Added from heatmap tap",
                cropPosition = state.defaultCropPosition
            )).sortedBy { it.startSeconds }
        )
        _uiState.update { it.copy(clips = updated, clipErrors = validateDrafts(updated, meta.durationSeconds), listNotice = "Added clip at ${centerSeconds}s.") }
    }

    fun addClip() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val entries = state.clips.map { ClipValidator.RangeEntry(it.id, it.number, it.startSeconds, it.endSeconds) }
        val slot = ClipValidator.findNextFreeSlot(entries, meta.durationSeconds, state.targetLengthSeconds)
        if (slot == null) {
            _uiState.update { it.copy(listNotice = "No free 15s+ slot left in this video. Shorten or delete a clip first.") }
            return
        }
        val updated = renumberClips(
            state.clips + ClipDraft(UUID.randomUUID().toString(), state.clips.size + 1, slot.first, slot.second, cropPosition = state.defaultCropPosition)
        )
        _uiState.update { it.copy(clips = updated, clipErrors = validateDrafts(updated, meta.durationSeconds), listNotice = null) }
    }

    fun deleteClip(clipId: String) {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val updated = renumberClips(state.clips.filterNot { it.id == clipId })
        _uiState.update { it.copy(clips = updated, clipErrors = validateDrafts(updated, meta.durationSeconds), listNotice = null) }
    }

    fun updateClipRange(clipId: String, startSeconds: Long, endSeconds: Long) {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val updated = state.clips.map { clip ->
            if (clip.id == clipId) clip.copy(startSeconds = startSeconds.coerceAtLeast(0L), endSeconds = endSeconds.coerceAtLeast(0L), isPeakReplay = false, isAudioEnergyPeak = false, isCommentPeak = false)
            else clip
        }
        _uiState.update { it.copy(clips = updated, clipErrors = validateDrafts(updated, meta.durationSeconds), listNotice = null) }
    }

    fun updateClipCropPosition(clipId: String, position: Float) {
        val clamped = position.coerceIn(0f, 1f)
        _uiState.update { st -> st.copy(clips = st.clips.map { if (it.id == clipId) it.copy(cropPosition = clamped) else it }) }
    }

    fun startDownloads() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val errors = validateDrafts(state.clips, meta.durationSeconds)
        if (state.clips.isEmpty() || errors.isNotEmpty()) {
            _uiState.update { it.copy(clipErrors = errors) }
            return
        }
        _uiState.update { it.copy(previousScreen = AppScreen.CLIP_LIST, currentScreen = AppScreen.DOWNLOAD_PROGRESS) }
        DownloadForegroundService.startQueue(getApplication(), meta, state.clips, state.aspectRatio, state.resolution, state.downloadMode, state.includeCaptions)
    }

    fun pauseQueue() = DownloadForegroundService.pauseQueue(getApplication())
    fun resumeQueue() = DownloadForegroundService.resumeQueue(getApplication())
    fun retryClip(clipId: String) = DownloadForegroundService.retryClip(getApplication(), clipId)
    fun cancelAllDownloads() = DownloadForegroundService.cancelAll(getApplication())

    fun backToHomeAfterComplete() {
        DownloadForegroundService.resetState(getApplication())
        _uiState.update { it.copy(currentScreen = AppScreen.HOME) }
        refreshDiagnostics()
    }

    fun navigateBack() {
        _uiState.update {
            val target = when (it.currentScreen) {
                AppScreen.HOME -> AppScreen.HOME
                AppScreen.CLIP_SETTINGS -> AppScreen.HOME
                AppScreen.CLIP_LIST -> AppScreen.CLIP_SETTINGS
                AppScreen.DOWNLOAD_PROGRESS -> if (it.previousScreen == AppScreen.HOME) AppScreen.HOME else AppScreen.CLIP_LIST
                AppScreen.SETTINGS -> it.previousScreen.takeIf { prev -> prev != AppScreen.SETTINGS } ?: AppScreen.HOME
            }
            it.copy(currentScreen = target)
        }
        refreshDiagnostics()
    }

    fun openDownloads() { refreshDiagnostics(); _uiState.update { it.copy(previousScreen = it.currentScreen, currentScreen = AppScreen.DOWNLOAD_PROGRESS) } } fun openSettings() {
        refreshDiagnostics()
        _uiState.update { it.copy(previousScreen = it.currentScreen, currentScreen = AppScreen.SETTINGS) }
    }

    fun updateYtDlp() {
        if (_uiState.value.isUpdatingYtDlp) return
        _uiState.update { it.copy(isUpdatingYtDlp = true, ytDlpUpdateMessage = "Checking for yt-dlp updates...") }
        viewModelScope.launch {
            YouTubeRepository.updateYtDlp(getApplication()).fold(
                onSuccess = { msg -> _uiState.update { it.copy(isUpdatingYtDlp = false, ytDlpUpdateMessage = msg, ytDlpVersion = YouTubeRepository.getInstalledVersion(getApplication()), ytDlpLastUpdated = PrefsStore.getLastYtDlpUpdate(getApplication())) } },
                onFailure = { err -> _uiState.update { it.copy(isUpdatingYtDlp = false, ytDlpUpdateMessage = "Update failed: ${ErrorClassifier.classify(err.message ?: "Update failed.").headline}") } }
            )
            refreshDiagnostics()
        }
    }

    fun repairYtDlp() {
        if (_uiState.value.isUpdatingYtDlp) return
        _uiState.update { it.copy(isUpdatingYtDlp = true, ytDlpUpdateMessage = "Repairing yt-dlp engine...") }
        viewModelScope.launch {
            YouTubeRepository.repairYtDlpRuntime(getApplication()).fold(
                onSuccess = { msg -> _uiState.update { it.copy(isUpdatingYtDlp = false, ytDlpUpdateMessage = msg, ytDlpVersion = YouTubeRepository.getInstalledVersion(getApplication())) } },
                onFailure = { err -> _uiState.update { it.copy(isUpdatingYtDlp = false, ytDlpUpdateMessage = "Repair failed: ${err.message ?: "Unknown error"}") } }
            )
            refreshDiagnostics()
        }
    }

    fun cleanTempFiles(): Long {
        YouTubeRepository.clearSessionCache(deleteFiles = true)
        val freed = StorageHelper.cleanTempDir(getApplication())
        refreshDiagnostics()
        return freed
    }

    fun clearErrorLog() {
        ErrorLogStore.clear(getApplication())
        refreshDiagnostics()
    }

    fun refreshDiagnostics() {
        val ctx = getApplication<Application>()
        _uiState.update {
            it.copy(
                freeStorageBytes = StorageHelper.getAvailableBytes(ctx),
                tempStorageBytes = StorageHelper.getTempDirSizeBytes(ctx),
                errorLogText = ErrorLogStore.readAll(ctx),
                ytDlpVersion = YouTubeRepository.getInstalledVersion(ctx),
                ytDlpLastUpdated = PrefsStore.getLastYtDlpUpdate(ctx),
                tasteMemoryCount = TasteMemoryStore.getTotalCount(ctx), aiProvider = PrefsStore.getAiProvider(ctx), aiApiKey = PrefsStore.getAiApiKey(ctx), aiBaseUrl = PrefsStore.getAiBaseUrl(ctx), aiModel = PrefsStore.getAiModel(ctx), aiDefaultPrompt = PrefsStore.getAiDefaultPrompt(ctx), aiPromptInput = PrefsStore.getAiDefaultPrompt(ctx), cropMode = PrefsStore.getCropMode(ctx), prefer1080p = PrefsStore.isPrefer1080p(ctx), aspectRatio = if (PrefsStore.getCropMode(ctx) == com.funkyclip.app.data.CropMode.ORIGINAL) AspectRatioOption.ORIGINAL_16_9 else AspectRatioOption.CROP_9_16, resolution = if (PrefsStore.isPrefer1080p(ctx)) ResolutionOption.P1080 else ResolutionOption.P720
            )
        }
    }

    private fun renumberClips(list: List<ClipDraft>) = list.mapIndexed { idx, clip -> clip.copy(number = idx + 1) }

    private fun validateDrafts(list: List<ClipDraft>, videoDurationSeconds: Long): Map<String, String> =
        ClipValidator.validateClipList(list.map { ClipValidator.RangeEntry(it.id, it.number, it.startSeconds, it.endSeconds) }, videoDurationSeconds)
}
