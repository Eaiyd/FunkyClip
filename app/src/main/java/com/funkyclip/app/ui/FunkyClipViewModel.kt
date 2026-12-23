package com.funkyclip.app.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.funkyclip.app.core.ClipValidator
import com.funkyclip.app.core.ErrorClassifier
import com.funkyclip.app.core.ErrorLogStore
import com.funkyclip.app.core.StorageHelper
import com.funkyclip.app.core.YouTubeUrlValidator
import com.funkyclip.app.data.AppScreen
import com.funkyclip.app.data.DownloadState
import com.funkyclip.app.data.VideoMetadata
import com.funkyclip.app.data.YouTubeRepository
import com.funkyclip.app.service.DownloadForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FunkyUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val previousScreen: AppScreen = AppScreen.HOME,

    // Home
    val urlInput: String = "",
    val urlError: String? = null,
    val isFetching: Boolean = false,
    val fetchError: ErrorClassifier.ClassifiedError? = null,
    val videoMetadata: VideoMetadata? = null,

    // Step 1 manual clip times
    val startSeconds: Long = 0L,
    val endSeconds: Long = 30L,
    val rangeError: String? = null,

    // Storage
    val freeStorageBytes: Long = 0L,
    val tempStorageBytes: Long = 0L,

    // Settings
    val ytDlpVersion: String = "Checking...",
    val isUpdatingYtDlp: Boolean = false,
    val ytDlpUpdateMessage: String? = null,
    val errorLogText: String = "",
    val deviceAbi: String = Build.SUPPORTED_ABIS.joinToString(", ").ifBlank { "unknown" },
    val androidVersionLabel: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
) {
    val isUrlValid: Boolean
        get() = YouTubeUrlValidator.isValid(urlInput)

    val clipDurationSeconds: Long
        get() = (endSeconds - startSeconds).coerceAtLeast(0L)

    val estimatedSizeMb: Long
        get() = ClipValidator.estimateSizeMb(clipDurationSeconds)
}

class FunkyClipViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(FunkyUiState())
    val uiState: StateFlow<FunkyUiState> = _uiState.asStateFlow()

    val downloadState: StateFlow<DownloadState> = DownloadForegroundService.downloadState

    init {
        refreshDiagnostics()
        viewModelScope.launch {
            YouTubeRepository.ensureInitialized(getApplication())
            refreshDiagnostics()
        }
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
                fetchError = null
            )
        }
    }

    fun clearUrl() {
        _uiState.update {
            it.copy(
                urlInput = "",
                urlError = null,
                fetchError = null,
                videoMetadata = null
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
                videoMetadata = null
            )
        }

        viewModelScope.launch {
            val result = YouTubeRepository.fetchVideoMetadata(getApplication(), rawUrl)
            result.fold(
                onSuccess = { meta ->
                    val defaultStart = 0L
                    val defaultEnd = when {
                        meta.durationSeconds <= 0L -> 30L
                        meta.durationSeconds < 30L -> meta.durationSeconds
                        else -> 30L
                    }
                    val validation = ClipValidator.validateRange(
                        defaultStart,
                        defaultEnd,
                        meta.durationSeconds
                    )
                    _uiState.update {
                        it.copy(
                            isFetching = false,
                            videoMetadata = meta,
                            startSeconds = defaultStart,
                            endSeconds = defaultEnd,
                            rangeError = validation.errorMessage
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
                            fetchError = classified
                        )
                    }
                    refreshDiagnostics()
                }
            )
        }
    }

    fun openClipTimes() {
        if (_uiState.value.videoMetadata != null) {
            _uiState.update {
                it.copy(
                    previousScreen = it.currentScreen,
                    currentScreen = AppScreen.CLIP_TIMES
                )
            }
            refreshDiagnostics()
        }
    }

    fun updateClipTimes(startSeconds: Long, endSeconds: Long) {
        val meta = _uiState.value.videoMetadata ?: return
        val clampedStart = startSeconds.coerceAtLeast(0L)
        val clampedEnd = endSeconds.coerceAtLeast(0L)
        val validation = ClipValidator.validateRange(clampedStart, clampedEnd, meta.durationSeconds)
        _uiState.update {
            it.copy(
                startSeconds = clampedStart,
                endSeconds = clampedEnd,
                rangeError = validation.errorMessage
            )
        }
    }

    fun startDownload() {
        val state = _uiState.value
        val meta = state.videoMetadata ?: return
        val validation = ClipValidator.validateRange(
            state.startSeconds,
            state.endSeconds,
            meta.durationSeconds
        )
        if (!validation.isValid) {
            _uiState.update { it.copy(rangeError = validation.errorMessage) }
            return
        }

        _uiState.update {
            it.copy(
                previousScreen = AppScreen.CLIP_TIMES,
                currentScreen = AppScreen.DOWNLOAD_PROGRESS
            )
        }
        DownloadForegroundService.start(
            context = getApplication(),
            metadata = meta,
            startSeconds = state.startSeconds,
            endSeconds = state.endSeconds
        )
    }

    fun cancelDownload() {
        DownloadForegroundService.cancel(getApplication())
    }

    fun retryDownload() {
        startDownload()
    }

    fun backToHomeFromProgress() {
        DownloadForegroundService.resetState()
        _uiState.update { it.copy(currentScreen = AppScreen.HOME) }
        refreshDiagnostics()
    }

    fun navigateBack() {
        _uiState.update {
            val target = when (it.currentScreen) {
                AppScreen.HOME -> AppScreen.HOME
                AppScreen.CLIP_TIMES -> AppScreen.HOME
                AppScreen.DOWNLOAD_PROGRESS -> AppScreen.CLIP_TIMES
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
                            ytDlpVersion = YouTubeRepository.getInstalledVersion(getApplication())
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

    fun cleanTempFiles(): Long {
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
                ytDlpVersion = YouTubeRepository.getInstalledVersion(ctx)
            )
        }
    }
}
