package com.example.privacy.popup

enum class PopupMode(val id: String, val label: String, val description: String) {
    AUTOMATIC("automatic", "Automatic", "Automatically block suspicious popups and pop-unders while preserving legitimate navigation"),
    MANUAL("manual", "Manual", "Prompt you with destination details before blocking or allowing each popup event"),
    SMART("smart", "Smart", "Auto-block high-confidence ad popups and ask only when confidence is uncertain");

    companion object {
        fun fromId(id: String): PopupMode = entries.firstOrNull { it.id == id } ?: SMART
    }
}

enum class PopupEventType(val label: String) {
    JS_POPUP("JS Popup"),
    POP_UNDER("Pop-under"),
    AUTO_REDIRECT("Auto Redirect"),
    NEW_WINDOW("New Window"),
    USERSCRIPT_TAB("Userscript Tab")
}

enum class PopupDecisionAction {
    ALLOW,
    BLOCK,
    ASK_USER
}

data class PopupConfig(
    val enabled: Boolean = true,
    val mode: PopupMode = PopupMode.SMART,
    val blockPopUnder: Boolean = true,
    val blockAutoRedirects: Boolean = true,
    val suspiciousDetection: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val allowlist: Set<String> = emptySet(),
    val blocklist: Set<String> = emptySet()
)

data class PopupDecision(
    val action: PopupDecisionAction,
    val reason: String,
    val confidence: Int,
    val eventType: PopupEventType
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
    val timestampMs: Long = System.currentTimeMillis()
)

data class PopupPromptState(
    val id: String,
    val originHost: String,
    val destinationUrl: String,
    val destinationHost: String,
    val reason: String,
    val eventType: PopupEventType,
    val actionTaken: PopupDecisionAction
)
