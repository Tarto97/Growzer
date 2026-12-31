package com.example.video

/**
 * Normalized bounding rect of the primary inline HTML5 video inside the WebView CSS viewport.
 */
data class PipVideoRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f,
    val viewportWidth: Float = 0f,
    val viewportHeight: Float = 0f
) {
    val isValid: Boolean
        get() = viewportWidth > 0f && viewportHeight > 0f &&
            right > left && bottom > top &&
            (right - left) >= 40f && (bottom - top) >= 40f
}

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
    val isVideoIsolated: Boolean = false,
    val isSupportedOnDevice: Boolean = false,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val videoRect: PipVideoRect = PipVideoRect(),
    val isCrossOriginUnobservable: Boolean = false,
    val isDrmProtected: Boolean = false,
    val isChipDismissedForTab: Boolean = false
) {
    val canEnterPip: Boolean
        get() = isSupportedOnDevice && tabId.isNotBlank() &&
            (isCustomFullscreen || (hasActiveVideo && isPlaying && !isCrossOriginUnobservable))

    val shouldAutoEnterOnLeave: Boolean
        get() = isSupportedOnDevice && !isInPipMode && tabId.isNotBlank() &&
            (isCustomFullscreen || (hasActiveVideo && isPlaying && !isCrossOriginUnobservable))

    val shouldShowFloatingChip: Boolean
        get() = isSupportedOnDevice && !isInPipMode && !isCustomFullscreen &&
            hasActiveVideo && isPlaying && !isCrossOriginUnobservable && !isChipDismissedForTab
}
