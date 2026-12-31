package com.example.downloads

import com.example.data.DownloadEntity
import com.example.data.DownloadSegmentEntity
import com.example.data.DownloadTaskMetaEntity
import com.example.data.GrowzerRepository

/**
 * Abstraction separating AdvancedDownloadEngine from Room so the engine is
 * fully testable with in-memory persistence on the JVM without mocks.
 */
interface DownloadPersistenceAdapter {
    suspend fun upsertSummary(entity: DownloadEntity)
    suspend fun updateSummary(id: String, status: String, bytesDownloaded: Long, totalBytes: Long, error: String?)
    suspend fun updateLocation(
        id: String,
        fileName: String,
        localPath: String,
        category: String,
        storageMode: String,
        displayPath: String?
    ) {}
    suspend fun deleteSummary(id: String)
    suspend fun getTaskMeta(downloadId: String): DownloadTaskMetaEntity?
    suspend fun getUnfinishedTasks(): List<DownloadTaskMetaEntity>
    suspend fun getSegments(downloadId: String): List<SegmentState>
    suspend fun checkpoint(meta: DownloadTaskMetaEntity, segments: List<SegmentState>)
    suspend fun deleteMetadata(downloadId: String)
}

class RoomDownloadPersistence(
    private val repository: GrowzerRepository
) : DownloadPersistenceAdapter {

    override suspend fun upsertSummary(entity: DownloadEntity) {
        repository.upsertDownload(entity)
    }

    override suspend fun updateSummary(
        id: String,
        status: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        error: String?
    ) {
        repository.updateDownloadProgress(id, status, bytesDownloaded, totalBytes, error)
    }

    override suspend fun updateLocation(
        id: String,
        fileName: String,
        localPath: String,
        category: String,
        storageMode: String,
        displayPath: String?
    ) {
        repository.updateDownloadLocation(id, fileName, localPath, category, storageMode, displayPath)
    }

    override suspend fun deleteSummary(id: String) {
        repository.deleteDownload(id)
    }

    override suspend fun getTaskMeta(downloadId: String): DownloadTaskMetaEntity? =
        repository.getDownloadTaskMeta(downloadId)

    override suspend fun getUnfinishedTasks(): List<DownloadTaskMetaEntity> =
        repository.getUnfinishedDownloadTasks()

    override suspend fun getSegments(downloadId: String): List<SegmentState> =
        repository.getDownloadSegments(downloadId).map { it.toModel() }

    override suspend fun checkpoint(meta: DownloadTaskMetaEntity, segments: List<SegmentState>) {
        repository.checkpointDownloadTaskAndSegments(meta, segments.map { it.toEntity() })
    }

    override suspend fun deleteMetadata(downloadId: String) {
        repository.deleteDownloadMetadata(downloadId)
    }

    companion object {
        fun SegmentState.toEntity(): DownloadSegmentEntity = DownloadSegmentEntity(
            segmentId = segmentId,
            downloadId = downloadId,
            startOffset = startOffset,
            endOffset = endOffset,
            committedBytes = committedBytes,
            status = status.name,
            retryCount = retryCount,
            lastError = lastError,
            updatedAt = updatedAt
        )

        fun DownloadSegmentEntity.toModel(): SegmentState = SegmentState(
            segmentId = segmentId,
            downloadId = downloadId,
            startOffset = startOffset,
            endOffset = endOffset,
            committedBytes = committedBytes,
            status = SegmentStatus.fromName(status),
            retryCount = retryCount,
            lastError = lastError,
            updatedAt = updatedAt
        )
    }
}
