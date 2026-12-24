package com.funkyclip.app.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.funkyclip.app.BuildConfig
import com.funkyclip.app.core.AiProviderConfig
import com.funkyclip.app.core.AiProviderStore
import com.funkyclip.app.core.AppUpdateChecker
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.CommentTimestampMiner
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.ErrorLogStore
import com.funkyclip.app.core.PrefsStore
import com.funkyclip.app.core.ReplayRanker
import com.funkyclip.app.core.SrtHelper
import com.funkyclip.app.core.StorageHelper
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class FunkyUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val previousScreen: AppScreen = AppScreen.HOME,

    // Screen 1: Home
    val urlInput: String = "",
    val urlError: String? = null,
    val isFetching: Boolean = false,
    val fetchError: ErrorClassifier.ClassifiedError? = null,
    val videoMetadata: VideoMetadata? = null,
    val sharedBannerText: String? = null,

    // Screen 2: Clip Settings
    val clipCountInput: String = "3",
    val targetLengthSeconds: Long = 30L,
    val aspectRatio: AspectRatioOption = AspectRatioOption.ORIGINAL_16_9,
    val resolution: ResolutionOption = ResolutionOption.P720,
    val downloadMode: DownloadMode = DownloadMode.AUTO,
    val defaultCropPosition: Float = 0.5f,
    val includeCaptions: Boolean = false,
    val useAudioEnergyFallback: Boolean = true,
    val useCommentMining: Boolean = true,
    val useFullTranscriptScan: Boolean = true,
    val useAiViralScoring: Boolean = true,
    val viralStyle: ViralStylePreset = ViralStylePreset.BALANCED,
    val isAnalyzingClips: Boolean = false,
    val analysisStatusMessage: String? = null,

    // Screen 3: Clip List
    val clips: List<ClipDraft> = emptyList(),
    val clipErrors: Map<String, String> = emptyMap(),
    val capacityWarning: String? = null,
    val listNotice: String? = null,
    val timelineLabel: String = "Clip Timeline",
    val audioEnergyPoints: List<ReplayRanker.HeatmapPoint> = emptyList(),

    // AI Providers & Editable Prompt Template (local-only, never committed to GitHub)
    val aiProviders: List<AiProviderConfig> = emptyList(),
    val promptTemplate: String = AiProviderStore.DEFAULT_PROMPT_TEMPLATE,
    val fetchedModels: List<String> = emptyList(),
    val isFetchingModels: Boolean = false,
    val aiModelFetchMessage: String? = null,

    // In-App Update Checker
    val isCheckingUpdate: Boolean = false,
    val updateCheckMessage: String? = null,
    val updateDownloadUrl: String? = null,

    // Diagnostics & Storage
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
    val isUrlValid: Boolean
        get() = YouTubeUrlValidator.isValid(urlInput)

    val requestedClipCount: Int
        get() = clipCountInput.toIntOrNull()?.coerceAtLeast(1) ?: 0

    val activeAiProviderCount: Int
        get() = aiProviders.count { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }

    val previewCapacityWarning: String?
        get() {
            val meta = videoMetadata ?: return null
            if (requestedClipCount <= 0) return null
            val maxFit = ReplayRanker.maxClipsThatFit(meta.durationSeconds, targetLengthSeconds)
            return ReplayRanker.buildCapacityWarning(
                requestedCount = requestedClipCount,
                actualCount = maxFit,
                clipLengthSeconds = targetLengthSeconds,
                videoDurationSeconds = meta.durationSeconds
            )
        }

    val totalClipDurationSeconds: Long
        get() = clips.sumOf { it.durationSeconds }

    val estimatedTotalSizeMb: Long
        get() = clips.sumOf {
            ClipValidator.estimateSizeMb(
                it.durationSeconds,
                aspectRatio.isVerticalCrop,
                resolution.maxHeight
            )
        }

    val canDownloadAll: Boolean
        get() = clips.isNotEmpty() && clipErrors.isEmpty()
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
                viralStyle = AiProviderStore.getViralStyle(ctx),
                promptTemplate = AiProviderStore.getPromptTemplate(ctx)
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
            it.copy(
                currentScreen = AppScreen.HOME,
                urlInput = extracted,
                urlError = null,
                fetchError = null,
                sharedBannerText = "Link received from YouTube — fetching details..."
            )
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
        _uiState.update {
            it.copy(
                urlInput = value,
                urlError = error,
                fetchError = null,
                sharedBannerText = null
            )
        }
    }

    fun clearUrl() {
        _uiState.update {
            it.copy(
                urlInput = "",
                urlError = null,
                fetchError = null,
                videoMetadata = null,
                sharedBannerText = null,
                clips = emptyList(),
                clipErrors = emptyMap(),
                capacityWarning = null,
                audioEnergyPoints = emptyList()
            )
        }
    }

    fun fetchVideo() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (!YouTubeUrlValidator.isValid(rawUrl)) {
            _uiState.update { it.copy(urlError = "Enter a valid YouTube or youtu.be link.") }
            return
        }

        _uiState.update {
            it.copy(
                isFetching = true,
                fetchError = null,
                urlError = null,
                videoMetadata = null,
                clips = emptyList(),
                clipErrors = emptyMap(),
                capacityWarning = null,
                audioEnergyPoints = emptyList()
            )
        }

        viewModelScope.launch {
            launch {
                val quick = YouTubeRepository.fetchQuickPreview(rawUrl)
                if (quick != null) {
                    _uiState.update { cur ->
                        if (cur.isFetching && cur.videoMetadata == null && cur.urlInput.trim() == rawUrl) {
                            cur.copy(videoMetadata = quick)
                        } else cur
                    }
                }
            }
            val result = YouTubeRepository.fetchVideoMetadata(getApplication(), rawUrl)
            result.fold(
                onSuccess = { meta ->
                    _uiState.update {
                        it.copy(
                            isFetching = false,
                            videoMetadata = meta,
                            sharedBannerText = null
                        )
                    }
                    refreshDiagnostics()
                },
                onFailure = { throwable ->
                    val classified = ErrorClassifier.classify(
                        throwable.message ?: "Failed to fetch video info."
                    )
                    _uiState.update {
                        it.copy(
                            isFetching = false,
                            fetchError = classified,
                            sharedBannerText = null
                        )
                    }
                    refreshDiagnostics()
                }
            )
        }
    }

    fun openClipSettings() {
        if (_uiState.value.videoMetadata != null) {
            _uiState.update {
                it.copy(
                    previousScreen = it.currentScreen,
                    currentScreen = AppScreen.CLIP_SETTINGS,
                    analysisStatusMessage = null
                )
            }
            refreshDiagnostics()
        }
    }

    fun onClipCountChanged(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }
        _uiState.update { it.copy(clipCountInput = digitsOnly) }
    }

    fun onTargetLengthChanged(seconds: Long) {
        val clamped = seconds.coerceIn(
            ClipValidator.MIN_CLIP_SECONDS,
            ClipValidator.MAX_CLIP_SECONDS
        )
        _uiState.update { it.copy(targetLengthSeconds = clamped) }
    }

    fun onAspectRatioChanged(option: AspectRatioOption) {
        _uiState.update { it.copy(aspectRatio = option) }
    }

    fun onResolutionChanged(option: ResolutionOption) {
        _uiState.update { it.copy(resolution = option) }
    }

    fun onDownloadModeChanged(mode: DownloadMode) {
        _uiState.update { it.copy(downloadMode = mode) }
    }

    fun onDefaultCropPositionChanged(position: Float) {
        val clamped = position.coerceIn(0f, 1f)
        _uiState.update { state ->
            state.copy(
                defaultCropPosition = clamped,
                clips = state.clips.map { it.copy(cropPosition = clamped) }
            )
        }
    }

    fun onIncludeCaptionsChanged(enabled: Boolean) {
        _uiState.update { it.copy(includeCaptions = enabled) }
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

    fun onViralStyleChanged(style: ViralStylePreset) {
        AiProviderStore.setViralStyle(getApplication(), style)
        _uiState.update { it.copy(viralStyle = style) }
    }

    fun onSavePromptTemplate(template: String) {
        val cleaned = template.trim().ifBlank { AiProviderStore.DEFAULT_PROMPT_TEMPLATE }
        AiProviderStore.setPromptTemplate(getApplication(), cleaned)
        _uiState.update { it.copy(promptTemplate = cleaned) }
    }

    fun checkForAppUpdate() {
        if (_uiState.value.isCheckingUpdate) return
        _uiState.update {
            it.copy(
                isCheckingUpdate = true,
                updateCheckMessage = "Checking GitHub for updates...",
                updateDownloadUrl = null
            )
        }
        viewModelScope.launch {
            val res = AppUpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
            res.fold(
                onSuccess = { info ->
                    val msg = if (info.hasUpdate) {
                        "Update available: v${info.latestVersion}"
                    } else {
                        "You're on the latest version (v${BuildConfig.VERSION_NAME})."
                    }
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateCheckMessage = msg,
                            updateDownloadUrl = info.apkDownloadUrl ?: info.releaseUrl
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateCheckMessage = "Check failed: ${err.message ?: "Offline"}",
                            updateDownloadUrl = AppUpdateChecker.ACTIONS_FALLBACK_URL
                        )
                    }
                }
            )
        }
    }

    fun fetchModelsForProvider(baseUrl: String, apiKey: String) {
        if (_uiState.value.isFetchingModels) return
        _uiState.update {
            it.copy(
                isFetchingModels = true,
                aiModelFetchMessage = "Fetching available models...",
                fetchedModels = emptyList()
            )
        }
        viewModelScope.launch {
            val res = ViralScorer.fetchAvailableModels(baseUrl, apiKey)
            res.fold(
                onSuccess = { models ->
                    _uiState.update {
                        it.copy(
                            isFetchingModels = false,
                            fetchedModels = models,
                            aiModelFetchMessage = "Connected! Found ${models.size} models."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isFetchingModels = false,
                            aiModelFetchMessage = "Failed: ${err.message ?: "Check Base URL & API Key"}"
                        )
                    }
                }
            )
        }
    }

    fun saveAiProvider(config: AiProviderConfig) {
        val current = _uiState.value.aiProviders.toMutableList()
        val idx = current.indexOfFirst { it.id == config.id }
        if (idx >= 0) current[idx] = config else current.add(config)
        AiProviderStore.saveProviders(getApplication(), current)
        _uiState.update {
            it.copy(
                aiProviders = current,
                aiModelFetchMessage = "Saved ${config.name} (${config.model.ifBlank { "auto" }})"
            )
        }
    }

    fun deleteAiProvider(id: String) {
        val updated = _uiState.value.aiProviders.filterNot { it.id == id }
        AiProviderStore.saveProviders(getApplication(), updated)
        _uiState.update { it.copy(aiProviders = updated) }
    }

    fun toggleAiProvider(id: String, enabled: Boolean) {
        val updated = _uiState.value.aiProviders.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        AiProviderStore.saveProviders(getApplication(), updated)
        _uiState.update { it.copy(aiProviders = updated) }
    }

    fun generateClipList() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        if (state.isAnalyzingClips) return
        val requested = state.requestedClipCount.coerceAtLeast(1)
        val length = state.targetLengthSeconds.coerceIn(
            ClipValidator.MIN_CLIP_SECONDS,
            ClipValidator.MAX_CLIP_SECONDS
        )
        val shouldRunAudioFallback = !meta.hasReplayData && state.useAudioEnergyFallback
        val shouldRunComments = state.useCommentMining
        val shouldRunAi = state.useAiViralScoring && state.activeAiProviderCount > 0

        _uiState.update {
            it.copy(
                isAnalyzingClips = true,
                analysisStatusMessage = "Analyzing viral signals..."
            )
        }

        viewModelScope.launch {
            val ctx = getApplication<Application>()
            var energyPoints: List<ReplayRanker.HeatmapPoint> = emptyList()
            var usedAudioEnergy = false

            // Step 1: Base signal (YouTube heatmap OR FFmpeg audio-energy fallback)
            val baseSignal: List<ReplayRanker.HeatmapPoint> = if (meta.hasReplayData) {
                meta.heatmap
            } else if (shouldRunAudioFallback) {
                _uiState.update { it.copy(analysisStatusMessage = "Analyzing audio energy (no heatmap)...") }
                val res = YouTubeRepository.analyzeAudioEnergyFallback(ctx, meta)
                val pts = res.getOrNull().orEmpty()
                if (pts.isNotEmpty()) {
                    energyPoints = pts
                    usedAudioEnergy = true
                }
                pts
            } else {
                emptyList()
            }

            // Step 2: Mine viewer-comment timestamps (0 tokens)
            val commentMoments = if (shouldRunComments) {
                _uiState.update { it.copy(analysisStatusMessage = "Mining top comment timestamps...") }
                YouTubeRepository.fetchCommentMoments(ctx, meta)
            } else emptyList()
            val commentPoints = CommentTimestampMiner.toHeatmapPoints(
                moments = commentMoments,
                videoDurationSeconds = meta.durationSeconds,
                clipLengthSeconds = length
            )
            val mergedSignal = CommentTimestampMiner.mergeSignals(
                base = baseSignal,
                commentBoost = commentPoints,
                videoDurationSeconds = meta.durationSeconds
            )
            val displayTimeline = if (energyPoints.isNotEmpty() || !meta.hasReplayData) {
                mergedSignal
            } else emptyList()

            val candidatePoolCount = if (shouldRunAi) (requested * 2).coerceIn(requested, 12) else requested
            val ranking = if (mergedSignal.isNotEmpty()) {
                ReplayRanker.rankTopWindows(
                    heatmap = mergedSignal,
                    videoDurationSeconds = meta.durationSeconds,
                    requestedCount = candidatePoolCount,
                    clipLengthSeconds = length
                )
            } else {
                ReplayRanker.generateManualStarterWindows(
                    videoDurationSeconds = meta.durationSeconds,
                    requestedCount = candidatePoolCount,
                    clipLengthSeconds = length
                )
            }

            val commentHitSet = commentMoments.take(15).map { it.timestampSeconds }.toSet()
            fun overlapsCommentPeak(s: Long, e: Long): Boolean =
                commentHitSet.any { ts -> ts in (s - 5L)..(e + 5L) }

            var notice: String? = when {
                meta.hasReplayData && commentMoments.isNotEmpty() ->
                    "Heatmap + ${commentMoments.size} comment timestamp boosts."
                meta.hasReplayData -> "Ranked from YouTube Most Replayed heatmap."
                usedAudioEnergy && commentMoments.isNotEmpty() ->
                    "Audio energy + ${commentMoments.size} comment timestamp boosts."
                usedAudioEnergy -> "Ranked from FFmpeg audio-energy peaks."
                commentMoments.isNotEmpty() -> "Ranked from ${commentMoments.size} comment timestamps."
                else -> "Even starter windows (no signals found)."
            }
            val timelineLabel = when {
                meta.hasReplayData && commentMoments.isNotEmpty() -> "Most Replayed + Comments Timeline"
                meta.hasReplayData -> "Most Replayed Timeline"
                usedAudioEnergy -> "Audio Energy Timeline"
                commentMoments.isNotEmpty() -> "Comment Timestamps Timeline"
                else -> "Clip Timeline"
            }

            // Step 3: Optional AI viral scoring (Full Transcript compact scan OR Candidate windows)
            var generatedClips: List<ClipDraft>? = null
            if (shouldRunAi && ranking.windows.isNotEmpty()) {
                _uiState.update { it.copy(analysisStatusMessage = "Fetching captions & scoring (${state.viralStyle.label})...") }
                val rawSrt = YouTubeRepository.fetchCaptionsRaw(ctx, meta)
                val compactFull = if (state.useFullTranscriptScan && !rawSrt.isNullOrBlank()) {
                    SrtHelper.buildCompactTranscript(rawSrt, bucketSeconds = 15L, maxChars = 6000)
                } else ""

                val aiRes = if (compactFull.isNotBlank()) {
                    val hints = commentMoments.take(6).joinToString(", ") { "${it.timestampSeconds}s" }
                    ViralScorer.scoreFullTranscriptWithFailover(
                        providers = state.aiProviders,
                        videoTitle = meta.title,
                        videoDurationSeconds = meta.durationSeconds,
                        compactTranscript = compactFull,
                        signalHints = hints,
                        targetLengthSeconds = length,
                        requestedCount = requested,
                        style = state.viralStyle,
                        customTemplate = state.promptTemplate
                    )
                } else {
                    val candidates = ranking.windows.mapIndexed { idx, w ->
                        val snippet = if (!rawSrt.isNullOrBlank()) {
                            SrtHelper.extractWindowText(rawSrt, w.startSeconds, w.endSeconds)
                        } else ""
                        ViralScorer.CandidateWindow(
                            index = idx + 1,
                            startSeconds = w.startSeconds,
                            endSeconds = w.endSeconds,
                            signalScore = w.averageScore,
                            transcriptSnippet = snippet
                        )
                    }
                    ViralScorer.scoreWithFailover(
                        providers = state.aiProviders,
                        videoTitle = meta.title,
                        videoDurationSeconds = meta.durationSeconds,
                        candidates = candidates,
                        targetLengthSeconds = length,
                        requestedCount = requested,
                        style = state.viralStyle,
                        customTemplate = state.promptTemplate
                    )
                }

                aiRes.fold(
                    onSuccess = { scored ->
                        generatedClips = scored.clips.take(requested).sortedBy { it.startSeconds }.mapIndexed { idx, c ->
                            ClipDraft(
                                id = UUID.randomUUID().toString(),
                                number = idx + 1,
                                startSeconds = c.startSeconds,
                                endSeconds = c.endSeconds,
                                isPeakReplay = meta.hasReplayData,
                                isAudioEnergyPeak = usedAudioEnergy,
                                isCommentPeak = overlapsCommentPeak(c.startSeconds, c.endSeconds),
                                viralScore = c.viralScore,
                                viralReason = c.reason,
                                hookTitle = c.hookTitle.ifBlank { null },
                                hookScore = c.hookScore,
                                emotionScore = c.emotionScore,
                                clarityScore = c.clarityScore,
                                cropPosition = state.defaultCropPosition
                            )
                        }
                        val modeLabel = if (scored.usedFullTranscript) "full transcript" else "candidates"
                        notice = "AI ${state.viralStyle.label} ($modeLabel) via ${scored.providerUsed} (${scored.modelUsed})"
                    },
                    onFailure = { err ->
                        ErrorLogStore.append(ctx, "AI_VIRAL_SCORE", err.message.orEmpty())
                        notice = "$notice (AI skipped: ${err.message?.take(60)})"
                    }
                )
            }

            val finalClips = generatedClips ?: ranking.windows.take(requested).sortedBy { it.startSeconds }.mapIndexed { index, window ->
                ClipDraft(
                    id = UUID.randomUUID().toString(),
                    number = index + 1,
                    startSeconds = window.startSeconds,
                    endSeconds = window.endSeconds,
                    isPeakReplay = meta.hasReplayData && window.averageScore > 0.0,
                    isAudioEnergyPeak = usedAudioEnergy && window.averageScore > 0.0,
                    isCommentPeak = overlapsCommentPeak(window.startSeconds, window.endSeconds),
                    avgReplayScore = window.averageScore,
                    cropPosition = state.defaultCropPosition
                )
            }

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

    fun addClip() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val entries = state.clips.map {
            ClipValidator.RangeEntry(it.id, it.number, it.startSeconds, it.endSeconds)
        }
        val slot = ClipValidator.findNextFreeSlot(
            existing = entries,
            videoDurationSeconds = meta.durationSeconds,
            preferredLength = state.targetLengthSeconds
        )
        if (slot == null) {
            _uiState.update {
                it.copy(listNotice = "No free 15s+ slot left in this video. Shorten or delete a clip first.")
            }
            return
        }

        val updated = renumberClips(
            state.clips + ClipDraft(
                id = UUID.randomUUID().toString(),
                number = state.clips.size + 1,
                startSeconds = slot.first,
                endSeconds = slot.second,
                isPeakReplay = false,
                cropPosition = state.defaultCropPosition
            )
        )
        _uiState.update {
            it.copy(
                clips = updated,
                clipErrors = validateDrafts(updated, meta.durationSeconds),
                listNotice = null
            )
        }
    }

    fun deleteClip(clipId: String) {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val updated = renumberClips(state.clips.filterNot { it.id == clipId })
        _uiState.update {
            it.copy(
                clips = updated,
                clipErrors = validateDrafts(updated, meta.durationSeconds),
                listNotice = null
            )
        }
    }

    fun updateClipRange(clipId: String, startSeconds: Long, endSeconds: Long) {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val updated = state.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(
                    startSeconds = startSeconds.coerceAtLeast(0L),
                    endSeconds = endSeconds.coerceAtLeast(0L),
                    isPeakReplay = false,
                    isAudioEnergyPeak = false,
                    isCommentPeak = false
                )
            } else clip
        }
        _uiState.update {
            it.copy(
                clips = updated,
                clipErrors = validateDrafts(updated, meta.durationSeconds),
                listNotice = null
            )
        }
    }

    fun updateClipCropPosition(clipId: String, position: Float) {
        val clamped = position.coerceIn(0f, 1f)
        _uiState.update { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == clipId) clip.copy(cropPosition = clamped) else clip
                }
            )
        }
    }

    fun startDownloads() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val errors = validateDrafts(state.clips, meta.durationSeconds)
        if (state.clips.isEmpty() || errors.isNotEmpty()) {
            _uiState.update { it.copy(clipErrors = errors) }
            return
        }

        _uiState.update {
            it.copy(
                previousScreen = AppScreen.CLIP_LIST,
                currentScreen = AppScreen.DOWNLOAD_PROGRESS
            )
        }
        DownloadForegroundService.startQueue(
            context = getApplication(),
            metadata = meta,
            clips = state.clips,
            aspectRatio = state.aspectRatio,
            resolution = state.resolution,
            downloadMode = state.downloadMode,
            includeCaptions = state.includeCaptions
        )
    }

    fun pauseQueue() {
        DownloadForegroundService.pauseQueue(getApplication())
    }

    fun resumeQueue() {
        DownloadForegroundService.resumeQueue(getApplication())
    }

    fun retryClip(clipId: String) {
        DownloadForegroundService.retryClip(getApplication(), clipId)
    }

    fun cancelAllDownloads() {
        DownloadForegroundService.cancelAll(getApplication())
    }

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
                AppScreen.DOWNLOAD_PROGRESS -> AppScreen.CLIP_LIST
                AppScreen.SETTINGS -> it.previousScreen.takeIf { prev -> prev != AppScreen.SETTINGS }
                    ?: AppScreen.HOME
            }
            it.copy(currentScreen = target)
        }
        refreshDiagnostics()
    }

    fun openSettings() {
        refreshDiagnostics()
        _uiState.update {
            it.copy(
                previousScreen = it.currentScreen,
                currentScreen = AppScreen.SETTINGS
            )
        }
    }

    fun updateYtDlp() {
        if (_uiState.value.isUpdatingYtDlp) return
        _uiState.update {
            it.copy(
                isUpdatingYtDlp = true,
                ytDlpUpdateMessage = "Checking for yt-dlp updates..."
            )
        }
        viewModelScope.launch {
            val result = YouTubeRepository.updateYtDlp(getApplication())
            result.fold(
                onSuccess = { message ->
                    _uiState.update {
                        it.copy(
                            isUpdatingYtDlp = false,
                            ytDlpUpdateMessage = message,
                            ytDlpVersion = YouTubeRepository.getInstalledVersion(getApplication()),
                            ytDlpLastUpdated = PrefsStore.getLastYtDlpUpdate(getApplication())
                        )
                    }
                },
                onFailure = { error ->
                    val classified = ErrorClassifier.classify(error.message ?: "Update failed.")
                    _uiState.update {
                        it.copy(
                            isUpdatingYtDlp = false,
                            ytDlpUpdateMessage = "Update failed: ${classified.headline}"
                        )
                    }
                }
            )
            refreshDiagnostics()
        }
    }

    fun repairYtDlp() {
        if (_uiState.value.isUpdatingYtDlp) return
        _uiState.update {
            it.copy(
                isUpdatingYtDlp = true,
                ytDlpUpdateMessage = "Repairing yt-dlp engine..."
            )
        }
        viewModelScope.launch {
            val result = YouTubeRepository.repairYtDlpRuntime(getApplication())
            result.fold(
                onSuccess = { message ->
                    _uiState.update {
                        it.copy(
                            isUpdatingYtDlp = false,
                            ytDlpUpdateMessage = message,
                            ytDlpVersion = YouTubeRepository.getInstalledVersion(getApplication())
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isUpdatingYtDlp = false,
                            ytDlpUpdateMessage = "Repair failed: ${error.message ?: "Unknown error"}"
                        )
                    }
                }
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
                ytDlpLastUpdated = PrefsStore.getLastYtDlpUpdate(ctx)
            )
        }
    }

    private fun renumberClips(list: List<ClipDraft>): List<ClipDraft> {
        return list.mapIndexed { idx, clip -> clip.copy(number = idx + 1) }
    }

    private fun validateDrafts(list: List<ClipDraft>, videoDurationSeconds: Long): Map<String, String> {
        return ClipValidator.validateClipList(
            clips = list.map {
                ClipValidator.RangeEntry(it.id, it.number, it.startSeconds, it.endSeconds)
            },
            videoDurationSeconds = videoDurationSeconds
        )
    }
}
