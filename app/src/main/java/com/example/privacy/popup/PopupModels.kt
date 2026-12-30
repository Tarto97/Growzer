package com.example.privacy.popup

enum class PopupMode(val id: String, val label: String, val description: String) {
    AUTOMATIC("automatic", "Automatic", "Automatically block confirmed ads, popups, redirects, and overlays without nagging"),
    MANUAL("manual", "Manual", "Detect and notify so you choose whether to dismiss, allow, or create a rule"),
    SMART("smart", "Smart", "Auto-block high-confidence ads, ask when uncertain, and learn locally from your choices");

    companion object {
        fun fromId(id: String): PopupMode = entries.firstOrNull { it.id == id } ?: SMART
    }
}

enum class AdClassification(val label: String) {
    CONFIRMED_AD("Confirmed Ad"),
    HIGH_CONFIDENCE_AD("High-Confidence Ad"),
    SUSPICIOUS_AD("Suspicious Ad"),
    UNKNOWN("Unknown Content"),
    LEGITIMATE_UI("Legitimate UI")
}

enum class ProtectionCategory(val id: String, val label: String) {
    POPUP("popup", "Browser Popup"),
    POP_UNDER("pop_under", "Pop-under"),
    REDIRECT("redirect", "Redirect"),
    NETWORK_AD("network_ad", "Network Ad"),
    IN_PAGE_AD("in_page_ad", "In-page Ad"),
    OVERLAY("overlay", "Ad Overlay"),
    BANNER("banner", "Ad Banner"),
    CLICK_LAYER("click_layer", "Click Layer"),
    VIDEO_AD("video_ad", "Video Ad"),
    REPEATED_AD("repeated_ad", "Repeated Ad")
}

enum class PopupEventType(val label: String) {
    JS_POPUP("JS Popup"),
    POP_UNDER("Pop-under"),
    AUTO_REDIRECT("Auto Redirect"),
    REDIRECT_CHAIN("Redirect Chain"),
    META_REFRESH("Meta Refresh"),
    NEW_WINDOW("New Window"),
    USERSCRIPT_TAB("Userscript Tab"),
    IN_PAGE_AD("In-page Ad"),
    OVERLAY("Ad Overlay"),
    CLICK_LAYER("Click Layer"),
    VIDEO_AD("Video Ad"),
    BANNER("Ad Banner")
}

enum class PopupDecisionAction {
    ALLOW,
    BLOCK,
    ASK_USER
}

/**
 * Per-domain granular protection overrides so users can keep specific features
 * (for example, an embedded video iframe or pop-up checkout) without disabling global protection.
 */
data class DomainProtectionProfile(
    val allowPopups: Boolean = false,
    val allowRedirects: Boolean = false,
    val allowInPageAds: Boolean = false,
    val allowOverlays: Boolean = false,
    val allowBanners: Boolean = false,
    val allowNetworkAds: Boolean = false,
    val allowClickProtectionDisabled: Boolean = false,
    val allowVideoAds: Boolean = false
)

/**
 * Real counters incremented ONLY after a blocking/dismissal/removal action succeeds.
 */
data class ProtectionStats(
    val blockedPopups: Long = 0L,
    val blockedPopUnders: Long = 0L,
    val blockedRedirects: Long = 0L,
    val blockedNetworkAds: Long = 0L,
    val removedInPageAds: Long = 0L,
    val dismissedOverlays: Long = 0L,
    val removedBanners: Long = 0L,
    val neutralizedClickLayers: Long = 0L,
    val blockedVideoAds: Long = 0L,
    val suppressedRepeatedAds: Long = 0L
) {
    val totalActions: Long
        get() = blockedPopups + blockedPopUnders + blockedRedirects + blockedNetworkAds +
            removedInPageAds + dismissedOverlays + removedBanners + neutralizedClickLayers +
            blockedVideoAds + suppressedRepeatedAds
}

data class MultiSignalInput(
    val networkSignalCount: Int = 0,
    val domSignalCount: Int = 0,
    val visualSignalCount: Int = 0,
    val behavioralSignalCount: Int = 0,
    val isKnownAdOrigin: Boolean = false,
    val hasLegitimateContext: Boolean = false,
    val isUserGesture: Boolean = false,
    val signature: String? = null
)

data class PopupConfig(
    val enabled: Boolean = true,
    val mode: PopupMode = PopupMode.SMART,
    val notificationsEnabled: Boolean = true,
    // Browser Popup Protection
    val blockNewWindows: Boolean = true,
    val blockPopUnder: Boolean = true,
    val userGestureValidation: Boolean = true,
    // Redirect Protection
    val blockAutoRedirects: Boolean = true,
    val detectRedirectChains: Boolean = true,
    val redirectNotifications: Boolean = true,
    // In-page Advertisement Protection
    val blockInPageAds: Boolean = true,
    val detectFullScreenOverlays: Boolean = true,
    val detectModalAds: Boolean = true,
    val blockStickyAds: Boolean = true,
    val blockFloatingBanners: Boolean = true,
    val detectSuspiciousClickLayers: Boolean = true,
    val detectThirdPartyWidgets: Boolean = true,
    val smartCloseButtonDetection: Boolean = true,
    val protectVideoAds: Boolean = true,
    // Adaptive Detection & Local Learning
    val suspiciousDetection: Boolean = true,
    val localLearningEnabled: Boolean = true,
    // Domain Management
    val allowlist: Set<String> = emptySet(),
    val blocklist: Set<String> = emptySet(),
    val domainProfiles: Map<String, DomainProtectionProfile> = emptyMap(),
    val learnedBlockedSignatures: Set<String> = emptySet(),
    val learnedAllowedSignatures: Set<String> = emptySet()
)

data class PopupDecision(
    val action: PopupDecisionAction,
    val reason: String,
    val confidence: Int,
    val eventType: PopupEventType,
    val classification: AdClassification = AdClassification.UNKNOWN
)

data class PopupEventRecord(
    val id: String,
    val originHost: String,
    val destinationHost: String,
    val destinationUrl: String,
    val reason: String,
    val action: PopupDecisionAction,
    val eventType: PopupEventType,
    val confidence: Int,
    val timestampMs: Long = System.currentTimeMillis(),
    val category: ProtectionCategory = ProtectionCategory.POPUP,
    val classification: AdClassification = AdClassification.SUSPICIOUS_AD,
    val result: String = when (action) {
        PopupDecisionAction.BLOCK -> "Blocked"
        PopupDecisionAction.ALLOW -> "Allowed"
        PopupDecisionAction.ASK_USER -> "Prompted"
    }
)

data class PopupPromptState(
    val id: String,
    val originHost: String,
    val destinationUrl: String,
    val destinationHost: String,
    val reason: String,
    val eventType: PopupEventType,
    val actionTaken: PopupDecisionAction,
    val canGoBack: Boolean = false,
    val isInPageCandidate: Boolean = false,
    val selector: String? = null,
    val signature: String? = null
)

data class ElementInspectionCandidate(
    val host: String,
    val selector: String,
    val tagName: String,
    val origin: String,
    val attributesSummary: String,
    val previewHidden: Boolean = true
)
