package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["url"], unique = true)]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val folder: String = "General",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "history",
    indices = [Index(value = ["visitedAt"])]
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_tabs")
data class SavedTabEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val isDesktopMode: Boolean = false,
    val showImages: Boolean = true,
    val zoomPercent: Int = 100,
    val sortOrder: Int = 0,
    val isActive: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val url: String,
    val localPath: String,
    val mimeType: String,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val status: String = STATUS_QUEUED,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val category: String = "other",
    val storageMode: String = "APP_INTERNAL",
    val displayPath: String? = null
) {
    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_DOWNLOADING = "DOWNLOADING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"
    }
}

@Entity(tableName = "download_tasks")
data class DownloadTaskMetaEntity(
    @PrimaryKey val downloadId: String,
    val originalUrl: String,
    val finalUrl: String,
    val destinationPath: String,
    val tempFilePath: String,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long = -1L,
    val supportsRanges: Boolean = false,
    val etag: String? = null,
    val lastModified: String? = null,
    val expectedChecksum: String? = null,
    val expectedChecksumAlgorithm: String? = null,
    val preferredConnections: Int = 8,
    val activeConnections: Int = 0,
    val userAgent: String? = null,
    val cookieHeader: String? = null,
    val referer: String? = null,
    val authHeader: String? = null,
    val engineState: String = "PREPARING",
    val verificationStatus: String = "PENDING",
    val bytesCommitted: Long = 0L,
    val lastCheckpointAt: Long = System.currentTimeMillis(),
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val category: String = "other",
    val storageMode: String = "growzer_default",
    val targetTreeUri: String? = null,
    val publishError: String? = null,
    val isPendingPublish: Boolean = false
)

@Entity(
    tableName = "download_segments",
    indices = [Index(value = ["downloadId"])]
)
data class DownloadSegmentEntity(
    @PrimaryKey val segmentId: String,
    val downloadId: String,
    val startOffset: Long,
    val endOffset: Long,
    val committedBytes: Long = 0L,
    val status: String = "PENDING",
    val retryCount: Int = 0,
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "menu_config")
data class MenuConfigEntity(
    @PrimaryKey val actionId: String,
    val pageIndex: Int,
    val positionIndex: Int,
    val isVisible: Boolean = true
)

@Entity(tableName = "site_policies")
data class SitePolicyEntity(
    @PrimaryKey val host: String,
    val blockingEnabled: Boolean = true,
    val javaScriptEnabled: Boolean = true,
    val imagesEnabled: Boolean = true,
    val desktopMode: Boolean = false,
    val userAgentOverride: String? = null,
    val allowPopups: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ad_block_rules")
data class AdBlockRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pattern: String,
    val hostScope: String = "",
    val ruleType: String = TYPE_CSS_SELECTOR,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val TYPE_DOMAIN = "DOMAIN"
        const val TYPE_CSS_SELECTOR = "CSS_SELECTOR"
    }
}

@Entity(tableName = "saved_pages")
data class SavedPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val filePath: String,
    val sizeBytes: Long = 0L,
    val savedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "homepage_shortcuts",
    indices = [Index(value = ["sortOrder"])]
)
data class HomepageShortcutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val customIconText: String? = null,
    val customColorHex: String? = null,
    val faviconUrl: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "marked_ads",
    indices = [Index(value = ["url"], unique = true)]
)
data class MarkedAdEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val domain: String,
    val label: String = "",
    val elementType: String = TYPE_LINK,
    val markedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val TYPE_LINK = "LINK"
        const val TYPE_IMAGE = "IMAGE"
    }
}

@Entity(tableName = "filter_subscriptions")
data class FilterSubscriptionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val category: String,
    val description: String = "",
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val ruleCount: Int = 0,
    val duplicateCount: Int = 0,
    val lastUpdatedAt: Long = 0L,
    val lastStatus: String = STATUS_IDLE,
    val lastError: String? = null,
    val filePath: String? = null
) {
    companion object {
        const val STATUS_IDLE = "IDLE"
        const val STATUS_UPDATING = "UPDATING"
        const val STATUS_OK = "OK"
        const val STATUS_ERROR = "ERROR"
    }
}

@Entity(tableName = "whitelisted_domains")
data class WhitelistedDomainEntity(
    @PrimaryKey val domain: String,
    val isTemporary: Boolean = false,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "privacy_stats")
data class PrivacyStatsEntity(
    @PrimaryKey val id: Int = 1,
    val totalBlocked: Long = 0L,
    val adsBlocked: Long = 0L,
    val trackersBlocked: Long = 0L,
    val analyticsBlocked: Long = 0L,
    val maliciousBlocked: Long = 0L,
    val socialBlocked: Long = 0L,
    val annoyancesBlocked: Long = 0L,
    val cookieNoticesBlocked: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)
