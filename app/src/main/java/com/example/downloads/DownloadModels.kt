package com.example.downloads

import com.example.data.DownloadEntity

enum class DownloadEngineState(val label: String) {
    DETECTING_SERVER("Detecting server support"),
    PREPARING("Preparing"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    RESUMING("Resuming"),
    RECOVERING_SEGMENT("Recovering segment"),
    MERGING("Merging"),
    VERIFYING("Verifying"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    fun toLegacyStatus(): String = when (this) {
        DETECTING_SERVER, PREPARING -> DownloadEntity.STATUS_QUEUED
        DOWNLOADING, RESUMING, RECOVERING_SEGMENT, MERGING, VERIFYING -> DownloadEntity.STATUS_DOWNLOADING
        PAUSED -> DownloadEntity.STATUS_PAUSED
        COMPLETED -> DownloadEntity.STATUS_COMPLETED
        FAILED -> DownloadEntity.STATUS_FAILED
        CANCELLED -> DownloadEntity.STATUS_CANCELLED
    }

    val isActive: Boolean
        get() = this == DETECTING_SERVER ||
            this == PREPARING ||
            this == DOWNLOADING ||
            this == RESUMING ||
            this == RECOVERING_SEGMENT ||
            this == MERGING ||
            this == VERIFYING

    companion object {
        fun fromName(name: String?): DownloadEngineState =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PREPARING
    }
}

enum class SegmentStatus(val label: String) {
    PENDING("Pending"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    INVALID("Invalid"),
    RECOVERING("Recovering"),
    FAILED("Failed");

    companion object {
        fun fromName(name: String?): SegmentStatus =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PENDING
    }
}

enum class VerificationStatus(val label: String) {
    PENDING("Pending"),
    VERIFIED_CHECKSUM("Checksum verified"),
    VERIFIED_SIZE_AND_RANGES("Size & byte ranges verified"),
    UNVERIFIED_NO_REMOTE_HASH("No remote hash (size verified)"),
    RESOURCE_CHANGED("Remote resource changed"),
    FAILED("Verification failed");

    companion object {
        fun fromName(name: String?): VerificationStatus =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PENDING
    }
}

data class SegmentState(
    val segmentId: String,
    val downloadId: String,
    val startOffset: Long,
    val endOffset: Long,
    val committedBytes: Long = 0L,
    val status: SegmentStatus = SegmentStatus.PENDING,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val totalLength: Long
        get() = if (endOffset >= startOffset) (endOffset - startOffset + 1L) else 0L

    val remainingBytes: Long
        get() = (totalLength - committedBytes).coerceAtLeast(0L)

    val nextByteOffset: Long
        get() = startOffset + committedBytes

    val isComplete: Boolean
        get() = totalLength > 0L && committedBytes == totalLength && status == SegmentStatus.COMPLETED

    val progressFraction: Float
        get() = if (totalLength > 0L) (committedBytes.toFloat() / totalLength.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ContentRangeInfo(
    val start: Long,
    val end: Long,
    val totalLength: Long? // null when server specifies '*'
)

data class ServerCapability(
    val finalUrl: String,
    val statusCode: Int,
    val contentLength: Long, // -1 if unknown
    val acceptsRanges: Boolean,
    val etag: String?,
    val lastModified: String?,
    val contentDisposition: String?,
    val mimeType: String?,
    val expectedChecksum: String? = null,
    val expectedChecksumAlgorithm: String? = null,
    val authRequired: Boolean = false,
    val probeError: String? = null
)

data class DownloadRequestOptions(
    val url: String,
    val contentDisposition: String? = null,
    val mimeType: String? = null,
    val userAgent: String? = null,
    val cookieHeader: String? = null,
    val referer: String? = null,
    val authHeader: String? = null,
    val preferredConnections: Int = DownloadEngineConfig.DEFAULT_CONNECTIONS,
    val expectedChecksum: String? = null,
    val expectedChecksumAlgorithm: String? = null
)

data class DownloadEngineConfig(
    val defaultConnections: Int = DEFAULT_CONNECTIONS,
    val maxConnections: Int = MAX_CONNECTIONS,
    val minSplitSizeBytes: Long = DEFAULT_MIN_SPLIT_BYTES,
    val minSegmentSizeBytes: Long = DEFAULT_MIN_SEGMENT_BYTES,
    val maxRetriesPerSegment: Int = DEFAULT_MAX_RETRIES,
    val checkpointIntervalMs: Long = 400L,
    val readBufferSizeBytes: Int = 32 * 1024,
    val storageSafetyMarginBytes: Long = 2 * 1024 * 1024L
) {
    companion object {
        const val DEFAULT_CONNECTIONS = 8
        const val MAX_CONNECTIONS = 16
        const val DEFAULT_MIN_SEGMENT_BYTES = 64 * 1024L
        const val DEFAULT_MIN_SPLIT_BYTES = 128 * 1024L
        const val DEFAULT_MAX_RETRIES = 4
    }
}

data class DownloadLiveSnapshot(
    val downloadId: String,
    val engineState: DownloadEngineState,
    val bytesCommitted: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val activeConnections: Int = 0,
    val preferredConnections: Int = DownloadEngineConfig.DEFAULT_CONNECTIONS,
    val supportsRanges: Boolean = false,
    val segments: List<SegmentState> = emptyList(),
    val recoveringCount: Int = 0,
    val verificationStatus: VerificationStatus = VerificationStatus.PENDING,
    val errorMessage: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastCheckpointAt: Long = 0L,
    val category: String = "other",
    val storageMode: String = "growzer_default",
    val isPendingPublish: Boolean = false
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesCommitted.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}
