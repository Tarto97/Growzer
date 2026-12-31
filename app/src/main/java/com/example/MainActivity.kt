package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.GrowzerBrowserScreen
import com.example.ui.theme.GrowzerTheme
import com.example.video.PipParamsHelper
import com.example.viewmodel.BrowserViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == PipParamsHelper.ACTION_PIP_TOGGLE_PLAY) {
                viewModel.togglePipVideoPlayback()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.setPipSupported(PipParamsHelper.isPipSupported(this))
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(PipParamsHelper.ACTION_PIP_TOGGLE_PLAY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(
                state.pipState.shouldAutoEnterOnLeave,
                state.pipState.isPlaying,
                state.pipState.videoWidth,
                state.pipState.videoHeight,
                state.pipState.videoRect,
                state.pipState.isInPipMode
            ) {
                PipParamsHelper.updateActivityPipParams(
                    activity = this@MainActivity,
                    state = state.pipState,
                    sourceRectHint = viewModel.computePipSourceRectHint()
                )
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

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val pipState = viewModel.uiState.value.pipState
        if (pipState.shouldAutoEnterOnLeave) {
            // Isolate only the HTML5 <video> element immediately before the PiP transition settles
            viewModel.enterVideoPipIsolation()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                PipParamsHelper.enterPip(
                    activity = this,
                    state = pipState,
                    sourceRectHint = viewModel.computePipSourceRectHint()
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.onPictureInPictureModeChanged(
            inPipMode = isInPictureInPictureMode,
            shouldPauseOnExit = false
        )
        if (!isInPictureInPictureMode) {
            // Distinguish PiP Close (X -> stays STOPPED) from Expand (returns to STARTED/RESUMED)
            window?.decorView?.postDelayed({
                if (!isFinishing && !isDestroyed && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    viewModel.pausePipVideo()
                }
            }, 250L)
        }
    }

    fun enterPictureInPictureIfSupported(): Boolean {
        val pipState = viewModel.uiState.value.pipState
        if (!pipState.isSupportedOnDevice) {
            viewModel.showStatus("Picture-in-Picture is not supported on this device")
            return false
        }
        if (!pipState.canEnterPip) {
            viewModel.showStatus("Play a compatible video to enter Picture-in-Picture")
            return false
        }
        val sourceRect = viewModel.computePipSourceRectHint()
        // Isolate the actual playing <video> surface and wait one compositor frame before snapping into PiP
        viewModel.prepareVideoForPipEntry { isolated ->
            if (!isolated || isFinishing || isDestroyed) {
                viewModel.showStatus("Video player cannot be isolated for PiP on this site")
                return@prepareVideoForPipEntry
            }
            val latest = viewModel.uiState.value.pipState
            val entered = PipParamsHelper.enterPip(
                activity = this,
                state = latest,
                sourceRectHint = sourceRect
            )
            if (!entered) {
                viewModel.exitVideoPipIsolation()
                viewModel.showStatus("Could not enter Picture-in-Picture")
            }
        }
        return true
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
