package com.example.video

/**
 * Tracks detected HTML5/custom fullscreen video capability for native Android PiP.
 * Never fabricates PiP support when a website uses inaccessible cross-origin or DRM players.
 */
data class PipVideoState(
    val tabId: String = "",
    val hasActiveVideo: Boolean = false,
    val isPlaying: Boolean = false,
    val isCustomFullscreen: Boolean = false,
    val isInPipMode: Boolean = false,
    val isSupportedOnDevice: Boolean = false,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val isCrossOriginUnobservable: Boolean = false,
    val isChipDismissedForTab: Boolean = false
) {
    val canEnterPip: Boolean
        get() = isSupportedOnDevice && tabId.isNotBlank() && (isCustomFullscreen || (hasActiveVideo && isPlaying))

    val shouldAutoEnterOnLeave: Boolean
        get() = isSupportedOnDevice && !isInPipMode && tabId.isNotBlank() && (isPlaying || isCustomFullscreen)

    val shouldShowFloatingChip: Boolean
        get() = isSupportedOnDevice && !isInPipMode && !isCustomFullscreen &&
            hasActiveVideo && isPlaying && !isChipDismissedForTab
}
