package com.example.userscripts

import java.util.UUID

enum class UserscriptRunAt(val id: String, val label: String) {
    DOCUMENT_START("document-start", "Document Start"),
    DOCUMENT_END("document-end", "Document End"),
    DOCUMENT_IDLE("document-idle", "Document Idle");

    companion object {
        fun fromId(raw: String?): UserscriptRunAt {
            return when (raw?.trim()?.lowercase()) {
                "document-start" -> DOCUMENT_START
                "document-idle" -> DOCUMENT_IDLE
                else -> DOCUMENT_END
            }
        }
    }
}

enum class UserscriptPermission(val id: String, val label: String, val description: String, val riskHigh: Boolean = false) {
    STORAGE("storage", "Local Script Storage", "Read and save private key-value data for this script"),
    NETWORK("network", "Cross-Origin Requests", "Make network requests using GM_xmlhttpRequest", riskHigh = true),
    STYLE("style", "Inject Custom Styles", "Insert CSS rules into matching webpages"),
    MENU("menu", "Register Menu Commands", "Add quick actions inside the Userscripts menu"),
    NOTIFICATION("notification", "Show Notifications", "Display in-app notification banners"),
    OPEN_TAB("open_tab", "Open New Tabs", "Request opening tabs (checked by Popup Protection)"),
    CLIPBOARD("clipboard", "Write Clipboard", "Copy text to the device clipboard"),
    DOWNLOAD("download", "Start Downloads", "Queue file downloads via Growzer's download manager", riskHigh = true);

    companion object {
        fun fromId(id: String): UserscriptPermission? = entries.firstOrNull { it.id == id }
    }
}

enum class UserscriptSourceType(val id: String, val label: String) {
    GREASY_FORK("greasy_fork", "Greasy Fork"),
    OPEN_USER_JS("open_user_js", "OpenUserJS"),
    SCRIPT_CAT("script_cat", "ScriptCat"),
    DIRECT_URL("direct_url", "Direct URL"),
    LOCAL_FILE("local_file", "Local File"),
    MANUAL("manual", "Manual Editor");

    companion object {
        fun fromId(id: String?): UserscriptSourceType =
            entries.firstOrNull { it.id == id } ?: MANUAL
    }
}

data class UserscriptRepoPreset(
    val id: String,
    val name: String,
    val url: String,
    val description: String,
    val sourceType: UserscriptSourceType
) {
    companion object {
        val ALL = listOf(
            UserscriptRepoPreset(
                id = "greasyfork",
                name = "Greasy Fork",
                url = "https://greasyfork.org/en/scripts",
                description = "Community userscript directory with ratings and version history",
                sourceType = UserscriptSourceType.GREASY_FORK
            ),
            UserscriptRepoPreset(
                id = "openuserjs",
                name = "OpenUserJS",
                url = "https://openuserjs.org/",
                description = "Open-source userscripts hosted and reviewed by contributors",
                sourceType = UserscriptSourceType.OPEN_USER_JS
            ),
            UserscriptRepoPreset(
                id = "scriptcat",
                name = "ScriptCat",
                url = "https://scriptcat.org/en",
                description = "Modern userscript catalog supporting GM APIs and background scripts",
                sourceType = UserscriptSourceType.SCRIPT_CAT
            )
        )
    }
}

data class UserscriptMetadata(
    val name: String = "Untitled Script",
    val namespace: String = "growzer.local",
    val version: String = "1.0.0",
    val description: String = "",
    val author: String = "",
    val matches: List<String> = emptyList(),
    val includes: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
    val runAt: UserscriptRunAt = UserscriptRunAt.DOCUMENT_END,
    val grants: List<String> = emptyList(),
    val requires: List<String> = emptyList(),
    val resources: Map<String, String> = emptyMap(),
    val updateUrl: String? = null,
    val downloadUrl: String? = null,
    val noFrames: Boolean = false
) {
    val permissions: Set<UserscriptPermission>
        get() = UserscriptParser.mapPermissions(grants)
}

data class UserscriptRecord(
    val id: String = UUID.randomUUID().toString(),
    val metadata: UserscriptMetadata,
    val code: String,
    val enabled: Boolean = true,
    val sourceType: UserscriptSourceType = UserscriptSourceType.MANUAL,
    val sourceUrl: String? = null,
    val grantedPermissions: Set<UserscriptPermission> = emptySet(),
    val disabledHosts: Set<String> = emptySet(),
    val installedAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val lastUpdateCheckMs: Long = 0L,
    val availableVersion: String? = null,
    val lastError: String? = null,
    val executionCount: Int = 0
)

data class PendingUserscriptInstall(
    val metadata: UserscriptMetadata,
    val code: String,
    val sourceType: UserscriptSourceType,
    val sourceUrl: String?,
    val isUpdateForScriptId: String? = null
)

data class UserscriptSettings(
    val globalEnabled: Boolean = true,
    val autoCheckUpdates: Boolean = false,
    val allowOnInternalPages: Boolean = false,
    val strictPermissionChecks: Boolean = true,
    val disabledHosts: Set<String> = emptySet()
)

data class UserscriptMenuCommand(
    val scriptId: String,
    val scriptName: String,
    val commandId: String,
    val caption: String
)

data class UserscriptUpdateResult(
    val scriptId: String,
    val scriptName: String,
    val currentVersion: String,
    val latestVersion: String?,
    val updated: Boolean,
    val message: String
)
