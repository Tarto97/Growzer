package com.example.downloads.storage

/**
 * Automatic organization categories for completed downloads.
 * Each maps to a dedicated subfolder under the chosen download root.
 */
enum class DownloadCategory(
    val id: String,
    val folderName: String,
    val displayName: String
) {
    ARCHIVE("archive", "Archive", "Archive"),
    MEDIA("media", "Media", "Media"),
    PICTURE("picture", "Picture", "Picture"),
    OTHER("other", "Other", "Other");

    companion object {
        fun fromId(id: String?): DownloadCategory =
            entries.firstOrNull {
                it.id.equals(id, ignoreCase = true) ||
                    it.name.equals(id, ignoreCase = true) ||
                    it.folderName.equals(id, ignoreCase = true)
            } ?: OTHER
    }
}

/**
 * UI filter tabs shown inside the Downloads sheet.
 */
enum class DownloadCategoryFilter(val label: String, val category: DownloadCategory?) {
    ALL("All Downloads", null),
    ARCHIVE("Archive", DownloadCategory.ARCHIVE),
    MEDIA("Media", DownloadCategory.MEDIA),
    PICTURE("Picture", DownloadCategory.PICTURE),
    OTHER("Other", DownloadCategory.OTHER)
}

/**
 * Supported persistent download destination modes.
 */
enum class DownloadStorageMode(val id: String, val label: String) {
    GROWZER_DEFAULT("growzer_default", "Default Growzer Storage"),
    PUBLIC_DOWNLOADS("public_downloads", "Android Public Downloads"),
    CUSTOM_SAF("custom_saf", "Custom Directory");

    companion object {
        const val LEGACY_APP_INTERNAL = "APP_INTERNAL"

        fun fromId(id: String?): DownloadStorageMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }
                ?: GROWZER_DEFAULT
    }
}

/**
 * Persistent configuration stored in DataStore via SettingsStore.
 */
data class DownloadStorageConfig(
    val mode: DownloadStorageMode = DownloadStorageMode.GROWZER_DEFAULT,
    val customTreeUri: String? = null,
    val customTreeLabel: String? = null
)

/**
 * Describes a resolved destination error using clear recovery-oriented categories.
 */
enum class StorageErrorCode(val defaultMessage: String) {
    PERMISSION_DENIED("Storage permission denied. Choose a destination folder again to authorize access."),
    DIRECTORY_UNAVAILABLE("Selected download directory is unavailable or was deleted."),
    SD_CARD_DISCONNECTED("Removable storage (SD card) appears disconnected. Reconnect it or choose another folder."),
    INSUFFICIENT_STORAGE("Insufficient storage space to save the completed download."),
    FILE_ALREADY_EXISTS("A file with the same name already exists in the destination folder."),
    WRITE_FAILED("Failed to write the completed download to the selected destination."),
    URI_PERMISSION_REVOKED("Access permission for the custom folder was revoked. Re-select the folder to continue."),
    TEMP_FILE_MISSING("Verified temporary download file is missing and cannot be published."),
    MIGRATION_FAILED("Failed to move the file to the new download location."),
    NONE("")
}

/**
 * Result of publishing a verified temporary file into its final categorized destination.
 */
sealed class PublishResult {
    data class Success(
        val finalUri: String,
        val displayPath: String,
        val fileName: String,
        val sizeBytes: Long,
        val category: DownloadCategory,
        val storageMode: DownloadStorageMode
    ) : PublishResult()

    data class Failure(
        val reason: String,
        val errorCode: StorageErrorCode,
        val preservedTempPath: String
    ) : PublishResult()
}

/**
 * Summary snapshot of the currently selected download destination for the UI.
 */
data class StorageDestinationInfo(
    val mode: DownloadStorageMode = DownloadStorageMode.GROWZER_DEFAULT,
    val displayPath: String = DEFAULT_SCOPED_DISPLAY_PATH,
    val customTreeUri: String? = null,
    val customTreeLabel: String? = null,
    val isAvailable: Boolean = true,
    val isFallbackStorage: Boolean = false,
    val warningMessage: String? = null,
    val freeBytes: Long? = null,
    val totalBytes: Long? = null,
    val categoryFolders: List<String> = DownloadCategory.entries.map { it.folderName },
    val legacyMigratableCount: Int = 0
) {
    companion object {
        const val DEFAULT_LEGACY_DISPLAY_PATH = "Internal Storage/Growzer/Downloads/"
        const val DEFAULT_SCOPED_DISPLAY_PATH = "Internal Storage/Download/Growzer/Downloads/"
        const val PUBLIC_DOWNLOADS_DISPLAY_PATH = "Internal Storage/Download/"
    }
}

/**
 * Outcome for a single file during optional legacy download migration.
 */
data class MigrationItemResult(
    val downloadId: String,
    val fileName: String,
    val status: Status,
    val newPath: String? = null,
    val displayPath: String? = null,
    val category: DownloadCategory? = null,
    val error: String? = null
) {
    enum class Status { MOVED, SKIPPED_ALREADY_MIGRATED, SKIPPED_MISSING, FAILED }
}

/**
 * Aggregate result returned after user-initiated migration of completed downloads.
 */
data class MigrationSummary(
    val totalCandidates: Int = 0,
    val movedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val renamedCount: Int = 0,
    val errors: List<String> = emptyList(),
    val items: List<MigrationItemResult> = emptyList()
)
