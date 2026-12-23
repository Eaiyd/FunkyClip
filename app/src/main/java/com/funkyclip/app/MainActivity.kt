package com.funkyclip.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.funkyclip.app.data.AppScreen
import com.funkyclip.app.ui.FunkyClipViewModel
import com.funkyclip.app.ui.screens.ClipTimesScreen
import com.funkyclip.app.ui.screens.DownloadProgressScreen
import com.funkyclip.app.ui.screens.HomeScreen
import com.funkyclip.app.ui.screens.SettingsScreen
import com.funkyclip.app.ui.theme.FunkyClipTheme
import com.funkyclip.app.ui.theme.FunkyColors

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* Optional */ }

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* Handled gracefully */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestRuntimePermissionsIfNeeded()

        setContent {
            FunkyClipTheme {
                val vm: FunkyClipViewModel = viewModel()
                val uiState by vm.uiState.collectAsState()
                val downloadState by vm.downloadState.collectAsState()

                BackHandler(enabled = uiState.currentScreen != AppScreen.HOME) {
                    vm.navigateBack()
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = FunkyColors.Background
                ) {
                    when (uiState.currentScreen) {
                        AppScreen.HOME -> HomeScreen(
                            state = uiState,
                            onUrlChanged = vm::onUrlChanged,
                            onClearUrl = vm::clearUrl,
                            onFetchVideo = vm::fetchVideo,
                            onContinue = vm::openClipTimes,
                            onOpenSettings = vm::openSettings,
                            onUpdateYtDlp = vm::updateYtDlp
                        )

                        AppScreen.CLIP_TIMES -> ClipTimesScreen(
                            state = uiState,
                            onBack = vm::navigateBack,
                            onOpenSettings = vm::openSettings,
                            onTimesChanged = vm::updateClipTimes,
                            onStartDownload = vm::startDownload
                        )

                        AppScreen.DOWNLOAD_PROGRESS -> DownloadProgressScreen(
                            state = uiState,
                            downloadState = downloadState,
                            onBack = vm::navigateBack,
                            onOpenSettings = vm::openSettings,
                            onCancel = vm::cancelDownload,
                            onRetry = vm::retryDownload,
                            onUpdateYtDlp = vm::updateYtDlp,
                            onDone = vm::backToHomeFromProgress,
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
                            onCleanTempFiles = vm::cleanTempFiles,
                            onClearErrorLog = vm::clearErrorLog
                        )
                    }
                }
            }
        }
    }

    private fun requestRuntimePermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }
}
