package com.example

import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.GrowzerBrowserScreen
import com.example.ui.theme.GrowzerTheme
import com.example.video.PipParamsHelper
import com.example.viewmodel.BrowserViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.setPipSupported(PipParamsHelper.isPipSupported(this))
        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(
                state.pipState.shouldAutoEnterOnLeave,
                state.pipState.videoWidth,
                state.pipState.videoHeight,
                state.pipState.isInPipMode
            ) {
                PipParamsHelper.updateActivityPipParams(this@MainActivity, state.pipState)
            }

            GrowzerTheme(
                themeMode = state.settings.themeMode,
                accentPreset = state.settings.accentPreset
            ) {
                GrowzerBrowserScreen(
                    viewModel = viewModel,
                    onEnterPipRequest = { enterPictureInPictureIfSupported() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val pipState = viewModel.uiState.value.pipState
        if (pipState.shouldAutoEnterOnLeave) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                PipParamsHelper.enterPip(this, pipState)
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.onPictureInPictureModeChanged(isInPictureInPictureMode)
    }

    fun enterPictureInPictureIfSupported(): Boolean {
        val pipState = viewModel.uiState.value.pipState
        if (!pipState.isSupportedOnDevice) {
            viewModel.showStatus("Picture-in-Picture is not supported on this device")
            return false
        }
        val entered = PipParamsHelper.enterPip(this, pipState)
        if (!entered) {
            viewModel.showStatus("Play a compatible video to enter Picture-in-Picture")
        }
        return entered
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val url = intent.dataString
            if (!url.isNullOrBlank()) {
                viewModel.createNewTab(url = url, isPrivate = false)
            }
        }
    }
}
