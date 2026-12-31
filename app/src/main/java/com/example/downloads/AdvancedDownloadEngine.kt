package com.example.downloads

import com.example.core.UrlUtils
import com.example.data.DownloadEntity
import com.example.data.DownloadTaskMetaEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

import com.example.downloads.storage.DownloadFileCategorizer
import com.example.downloads.storage.PublishResult

/**
 * Independent IDM-inspired multi-connection download engine built on standard HTTP Range
 * requests, random-access positional FileChannel writes, dynamic tail splitting,
 * transactional metadata checkpoints, automatic damaged-segment recovery, and crash recovery.
 */
class AdvancedDownloadEngine(
    private val downloadDirProvider: () -> File,
    private val persistence: DownloadPersistenceAdapter,
    private val scope: CoroutineScope,
    private val clientProvider: () -> OkHttpClient,
    val config: DownloadEngineConfig = DownloadEngineConfig(),
    private val onActiveStateChanged: ((activeCount: Int, label: String, progressPercent: Int) -> Unit)? = null,
    private val filePublisher: (suspend (
        tempFile: File,
        fileName: String,
        mimeType: String?,
        contentDisposition: String?,
        sourceUrl: String,
        expectedSizeBytes: Long
    ) -> PublishResult)? = null,
    private val publishedFileDeleter: ((uriOrPath: String) -> Boolean)? = null
) {

    private val _liveSnapshots = MutableStateFlow<Map<String, DownloadLiveSnapshot>>(emptyMap())
    val liveSnapshots: StateFlow<Map<String, DownloadLiveSnapshot>> = _liveSnapshots.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, MutableSet<Call>>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    var defaultMaxConnections: Int = config.defaultConnections.coerceIn(1, config.maxConnections)

    /**
     * Reconstructs unfinished downloads after process restart / crash.
     * Reconciles persisted segment offsets against physical .growzerpart file length
     * and parks interrupted active tasks in PAUSED so no valid bytes are lost.
     */
    suspend fun restoreUnfinishedDownloads(): List<DownloadLiveSnapshot> {
        val restored = mutableListOf<DownloadLiveSnapshot>()
        val tasks = persistence.getUnfinishedTasks()
        for (meta in tasks) {
            if (activeJobs.containsKey(meta.downloadId)) continue
            val tempFile = File(meta.tempFilePath)
            val physicalLen = if (tempFile.exists()) tempFile.length() else 0L
            val existingSegments = persistence.getSegments(meta.downloadId)
            val state = DownloadEngineState.fromName(meta.engineState)
            val nextState = when (state) {
                DownloadEngineState.FAILED -> DownloadEngineState.FAILED
                DownloadEngineState.CANCELLED -> DownloadEngineState.CANCELLED
                DownloadEngineState.COMPLETED -> DownloadEngineState.COMPLETED
                else -> DownloadEngineState.PAUSED
            }
            val reconciled = if (meta.totalBytes > 0L && meta.supportsRanges && existingSegments.isNotEmpty()) {
                DynamicSegmentScheduler.reconcileSegments(
                    downloadId = meta.downloadId,
                    existingSegments = existingSegments,
                    totalBytes = meta.totalBytes,
                    physicalFileLength = physicalLen
                ).map { seg ->
                    if (seg.status == SegmentStatus.DOWNLOADING || seg.status == SegmentStatus.RECOVERING) {
                        seg.copy(status = SegmentStatus.PAUSED)
                    } else seg
                }
            } else {
                existingSegments.map { seg ->
                    val safeCommitted = seg.committedBytes.coerceIn(0L, physicalLen)
                    seg.copy(
                        committedBytes = safeCommitted,
                        status = if (seg.status == SegmentStatus.DOWNLOADING) SegmentStatus.PAUSED else seg.status
                    )
                }
            }
            val committed = if (reconciled.isNotEmpty()) {
                reconciled.sumOf { it.committedBytes }
            } else {
                physicalLen.coerceAtMost(if (meta.totalBytes > 0L) meta.totalBytes else physicalLen)
            }
            val updatedMeta = meta.copy(
                engineState = nextState.name,
                activeConnections = 0,
                bytesCommitted = committed,
                lastCheckpointAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            persistence.checkpoint(updatedMeta, reconciled)
            persistence.updateSummary(
                id = meta.downloadId,
                status = nextState.toLegacyStatus(),
                bytesDownloaded = committed,
                totalBytes = meta.totalBytes,
                error = updatedMeta.errorMessage
            )
            val snap = buildSnapshot(
                meta = updatedMeta,
                segments = reconciled,
                speedBytesPerSec = 0L,
                activeConnections = 0,
                errorOverride = updatedMeta.errorMessage
            )
            publishSnapshot(snap)
            restored.add(snap)
        }
        return restored
    }

    fun startDownload(
        options: DownloadRequestOptions,
        onQueued: ((DownloadEntity) -> Unit)? = null,
        onNotify: (String) -> Unit = {}
    ): String? {
        if (!options.url.startsWith("http://", true) && !options.url.startsWith("https://", true)) {
            onNotify("Unsupported download scheme")
            return null
        }
        val id = UUID.randomUUID().toString()
        val rawName = DownloadFileCategorizer.extractSafeFileName(
            url = options.url,
            contentDisposition = options.contentDisposition,
            mimeType = options.mimeType
        )
        val initialCategory = DownloadFileCategorizer.classify(
            fileName = rawName,
            mimeType = options.mimeType,
            contentDisposition = options.contentDisposition,
            url = options.url
        )
        val dir = downloadDirProvider().apply { if (!exists()) mkdirs() }
        val destination = ensureUniqueFile(File(dir, rawName))
        val tempFile = RandomAccessTempStorage.tempFileFor(destination)
        val preferredConns = options.preferredConnections.coerceIn(1, config.maxConnections)
        val now = System.currentTimeMillis()

        val summary = DownloadEntity(
            id = id,
            fileName = destination.name,
            url = options.url,
            localPath = destination.absolutePath,
            mimeType = options.mimeType ?: "application/octet-stream",
            bytesDownloaded = 0L,
            totalBytes = -1L,
            status = DownloadEntity.STATUS_QUEUED,
            createdAt = now,
            category = initialCategory.id,
            displayPath = if (filePublisher != null) "Staging (${initialCategory.folderName})" else null
        )
        val meta = DownloadTaskMetaEntity(
            downloadId = id,
            originalUrl = options.url,
            finalUrl = options.url,
            destinationPath = destination.absolutePath,
            tempFilePath = tempFile.absolutePath,
            fileName = destination.name,
            mimeType = summary.mimeType,
            totalBytes = -1L,
            supportsRanges = false,
            expectedChecksum = options.expectedChecksum,
            expectedChecksumAlgorithm = options.expectedChecksumAlgorithm,
            preferredConnections = preferredConns,
            activeConnections = 0,
            userAgent = options.userAgent,
            cookieHeader = options.cookieHeader,
            referer = options.referer,
            authHeader = options.authHeader,
            engineState = DownloadEngineState.DETECTING_SERVER.name,
            verificationStatus = VerificationStatus.PENDING.name,
            bytesCommitted = 0L,
            lastCheckpointAt = now,
            createdAt = now,
            updatedAt = now,
            category = initialCategory.id
        )

        onQueued?.invoke(summary)
        onNotify("Downloading ${destination.name}")
        launchTask(summary, meta, options, isResume = false)
        return id
    }

    fun pauseDownload(id: String) {
        pausedIds.add(id)
        activeCalls[id]?.toList()?.forEach { runCatching { it.cancel() } }
        activeJobs[id]?.cancel()
    }

    fun resumeDownload(entity: DownloadEntity, userAgentOverride: String? = null) {
        if (activeJobs.containsKey(entity.id)) return
        pausedIds.remove(entity.id)
        cancelledIds.remove(entity.id)
        scope.launch(Dispatchers.IO) {
            val existingMeta = persistence.getTaskMeta(entity.id)
            if (existingMeta != null) {
                val opts = DownloadRequestOptions(
                    url = existingMeta.finalUrl.ifBlank { existingMeta.originalUrl },
                    mimeType = existingMeta.mimeType,
                    userAgent = userAgentOverride ?: existingMeta.userAgent,
                    cookieHeader = existingMeta.cookieHeader,
                    referer = existingMeta.referer,
                    authHeader = existingMeta.authHeader,
                    preferredConnections = existingMeta.preferredConnections.coerceIn(1, config.maxConnections),
                    expectedChecksum = existingMeta.expectedChecksum,
                    expectedChecksumAlgorithm = existingMeta.expectedChecksumAlgorithm
                )
                launchTask(entity, existingMeta, opts, isResume = true)
            } else {
                // Legacy DownloadEntity created before v4 schema — migrate cleanly into new task metadata
                val dest = File(entity.localPath)
                val temp = RandomAccessTempStorage.tempFileFor(dest)
                if (dest.exists() && !temp.exists() && entity.status != DownloadEntity.STATUS_COMPLETED) {
                    runCatching { dest.renameTo(temp) }
                }
                val now = System.currentTimeMillis()
                val migrated = DownloadTaskMetaEntity(
                    downloadId = entity.id,
                    originalUrl = entity.url,
                    finalUrl = entity.url,
                    destinationPath = dest.absolutePath,
                    tempFilePath = temp.absolutePath,
                    fileName = entity.fileName,
                    mimeType = entity.mimeType,
                    totalBytes = entity.totalBytes,
                    supportsRanges = false,
                    preferredConnections = defaultMaxConnections,
                    userAgent = userAgentOverride,
                    engineState = DownloadEngineState.RESUMING.name,
                    bytesCommitted = if (temp.exists()) temp.length() else 0L,
                    createdAt = entity.createdAt,
                    updatedAt = now
                )
                val opts = DownloadRequestOptions(
                    url = entity.url,
                    mimeType = entity.mimeType,
                    userAgent = userAgentOverride,
                    preferredConnections = defaultMaxConnections
                )
                launchTask(entity, migrated, opts, isResume = true)
            }
        }
    }

    fun retryDownload(entity: DownloadEntity, userAgentOverride: String? = null) {
        scope.launch(Dispatchers.IO) {
            val existingMeta = persistence.getTaskMeta(entity.id)
            if (existingMeta != null &&
                existingMeta.isPendingPublish &&
                filePublisher != null &&
                File(existingMeta.tempFilePath).exists()
            ) {
                val segs = persistence.getSegments(entity.id)
                val verification = VerificationStatus.fromName(existingMeta.verificationStatus)
                val total = if (existingMeta.totalBytes > 0L) existingMeta.totalBytes else File(existingMeta.tempFilePath).length()
                publishOrPreserveVerifiedFile(
                    meta = existingMeta,
                    segments = segs,
                    tempFile = File(existingMeta.tempFilePath),
                    storage = null,
                    finalTotal = total,
                    finalVerification = verification,
                    contentDisposition = null,
                    sourceUrl = existingMeta.finalUrl.ifBlank { existingMeta.originalUrl }
                )
                return@launch
            }
            if (existingMeta?.verificationStatus == VerificationStatus.RESOURCE_CHANGED.name) {
                // Remote resource changed: clear incompatible temp file and restart fresh
                File(existingMeta.tempFilePath).delete()
                val resetMeta = existingMeta.copy(
                    etag = null,
                    lastModified = null,
                    totalBytes = -1L,
                    bytesCommitted = 0L,
                    verificationStatus = VerificationStatus.PENDING.name,
                    errorMessage = null,
                    engineState = DownloadEngineState.DETECTING_SERVER.name,
                    isPendingPublish = false,
                    publishError = null
                )
                persistence.checkpoint(resetMeta, emptyList())
            }
            resumeDownload(entity, userAgentOverride)
        }
    }

    fun cancelDownload(entity: DownloadEntity) {
        pausedIds.remove(entity.id)
        cancelledIds.add(entity.id)
        activeCalls[entity.id]?.toList()?.forEach { runCatching { it.cancel() } }
        activeJobs.remove(entity.id)?.cancel()
        scope.launch(Dispatchers.IO) {
            val meta = persistence.getTaskMeta(entity.id)
            if (meta != null) {
                File(meta.tempFilePath).delete()
                val updated = meta.copy(
                    engineState = DownloadEngineState.CANCELLED.name,
                    activeConnections = 0,
                    bytesCommitted = 0L,
                    updatedAt = System.currentTimeMillis()
                )
                persistence.checkpoint(updated, emptyList())
                publishSnapshot(buildSnapshot(updated, emptyList(), 0L, 0))
            }
            File(entity.localPath).delete()
            persistence.updateSummary(
                id = entity.id,
                status = DownloadEntity.STATUS_CANCELLED,
                bytesDownloaded = 0L,
                totalBytes = entity.totalBytes,
                error = null
            )
            notifyService()
        }
    }

    suspend fun removeFromHistory(entity: DownloadEntity, deleteFileOnDisk: Boolean = true) {
        pausedIds.remove(entity.id)
        cancelledIds.add(entity.id)
        activeCalls[entity.id]?.toList()?.forEach { runCatching { it.cancel() } }
        activeJobs.remove(entity.id)?.cancel()
        val meta = persistence.getTaskMeta(entity.id)
        if (deleteFileOnDisk) {
            meta?.let { File(it.tempFilePath).delete() }
            if (entity.localPath.startsWith("content://", ignoreCase = true) && publishedFileDeleter != null) {
                publishedFileDeleter.invoke(entity.localPath)
            } else {
                File(entity.localPath).delete()
            }
        }
        persistence.deleteMetadata(entity.id)
        persistence.deleteSummary(entity.id)
        _liveSnapshots.update { it - entity.id }
        notifyService()
    }

    fun awaitJobForTesting(id: String): Job? = activeJobs[id]

    /**
     * Marks a specific segment as INVALID and forces recovery on next resume (used for
     * corruption recovery workflows and deterministic acceptance tests).
     */
    suspend fun markSegmentInvalid(downloadId: String, segmentId: String, reason: String) {
        val meta = persistence.getTaskMeta(downloadId) ?: return
        val segments = persistence.getSegments(downloadId)
        val updated = segments.map { seg ->
            if (seg.segmentId == segmentId) {
                seg.copy(
                    status = SegmentStatus.INVALID,
                    committedBytes = 0L,
                    lastError = reason,
                    updatedAt = System.currentTimeMillis()
                )
            } else seg
        }
        val committed = updated.sumOf { if (it.status == SegmentStatus.INVALID) 0L else it.committedBytes }
        val updatedMeta = meta.copy(
            bytesCommitted = committed,
            engineState = DownloadEngineState.PAUSED.name,
            updatedAt = System.currentTimeMillis()
        )
        persistence.checkpoint(updatedMeta, updated)
        persistence.updateSummary(downloadId, DownloadEntity.STATUS_PAUSED, committed, meta.totalBytes, reason)
        publishSnapshot(buildSnapshot(updatedMeta, updated, 0L, 0, errorOverride = reason))
    }

    private fun launchTask(
        summary: DownloadEntity,
        initialMeta: DownloadTaskMetaEntity,
        options: DownloadRequestOptions,
        isResume: Boolean
    ) {
        val downloadId = initialMeta.downloadId
        activeCalls.putIfAbsent(downloadId, ConcurrentHashMap.newKeySet())

        val job = scope.launch(Dispatchers.IO) {
            var currentMeta = initialMeta
            val latestSegmentsRef = java.util.concurrent.atomic.AtomicReference<List<SegmentState>>(emptyList())
            val destination = File(currentMeta.destinationPath)
            val tempFile = File(currentMeta.tempFilePath)
            val storage = RandomAccessTempStorage(tempFile, destination)
            val speedTracker = SpeedTracker()
            val activeConnCounter = AtomicInteger(0)

            try {
                if (!isResume) {
                    persistence.upsertSummary(summary)
                }

                // 1. Detecting server capabilities (HEAD + fallback 1-byte Range GET)
                val initialState = if (isResume) DownloadEngineState.RESUMING else DownloadEngineState.DETECTING_SERVER
                currentMeta = currentMeta.copy(engineState = initialState.name, errorMessage = null, updatedAt = System.currentTimeMillis())
                persistence.checkpoint(currentMeta, latestSegmentsRef.get())
                publishSnapshot(buildSnapshot(currentMeta, latestSegmentsRef.get(), 0L, 0))
                notifyService()

                val detector = ServerCapabilityDetector(clientProvider())
                val probe = detector.probe(options)

                if (probe.authRequired) {
                    failTask(currentMeta, latestSegmentsRef.get(), probe.probeError ?: "Authentication required", VerificationStatus.PENDING)
                    return@launch
                }

                // 2. Revalidate resource identity on resume so incompatible bytes are never merged
                if (isResume && currentMeta.bytesCommitted > 0L) {
                    val compatible = SegmentValidator.isResourceIdentityCompatible(
                        savedEtag = currentMeta.etag,
                        savedLastModified = currentMeta.lastModified,
                        savedTotalBytes = currentMeta.totalBytes,
                        probe = probe
                    )
                    if (!compatible) {
                        failTask(
                            meta = currentMeta,
                            segments = latestSegmentsRef.get(),
                            error = "Remote file changed (ETag/size mismatch). Tap Retry to restart safely.",
                            verification = VerificationStatus.RESOURCE_CHANGED
                        )
                        return@launch
                    }
                    if (!probe.acceptsRanges) {
                        // Server no longer supports Range: safely restart single-stream rather than corrupting bytes
                        tempFile.delete()
                        currentMeta = currentMeta.copy(bytesCommitted = 0L, supportsRanges = false)
                    }
                }

                // Resolve final filename/mime from probe headers on fresh start
                val resolvedTotal = if (probe.contentLength > 0L) probe.contentLength else currentMeta.totalBytes
                val resolvedMime = options.mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                    ?: probe.mimeType
                    ?: currentMeta.mimeType

                // 3. Check available storage space before allocating temp file
                val dir = destination.parentFile ?: downloadDirProvider()
                val alreadyWritten = if (tempFile.exists()) tempFile.length() else 0L
                val needed = if (resolvedTotal > 0L) (resolvedTotal - alreadyWritten).coerceAtLeast(0L) else 0L
                if (needed > 0L && !SegmentValidator.hasEnoughStorage(dir, needed, config.storageSafetyMarginBytes)) {
                    failTask(currentMeta, latestSegmentsRef.get(), "Insufficient storage space (${UrlUtils.formatBytes(needed)} required)", VerificationStatus.PENDING)
                    return@launch
                }

                val supportsSegmented = probe.acceptsRanges && resolvedTotal > 0L
                currentMeta = currentMeta.copy(
                    finalUrl = probe.finalUrl.ifBlank { currentMeta.finalUrl },
                    mimeType = resolvedMime,
                    totalBytes = resolvedTotal,
                    supportsRanges = supportsSegmented,
                    etag = probe.etag ?: currentMeta.etag,
                    lastModified = probe.lastModified ?: currentMeta.lastModified,
                    expectedChecksum = probe.expectedChecksum ?: currentMeta.expectedChecksum,
                    expectedChecksumAlgorithm = probe.expectedChecksumAlgorithm ?: currentMeta.expectedChecksumAlgorithm,
                    engineState = DownloadEngineState.PREPARING.name,
                    verificationStatus = VerificationStatus.PENDING.name,
                    updatedAt = System.currentTimeMillis()
                )
                persistence.updateSummary(downloadId, DownloadEntity.STATUS_DOWNLOADING, currentMeta.bytesCommitted, resolvedTotal, null)

                if (supportsSegmented) {
                    val savedSegments = if (isResume) persistence.getSegments(downloadId) else emptyList()
                    val targetConns = DynamicSegmentScheduler.computeConnectionCount(
                        totalBytes = resolvedTotal,
                        requestedConnections = options.preferredConnections.coerceIn(1, config.maxConnections),
                        supportsRanges = true,
                        minSegmentBytes = config.minSegmentSizeBytes,
                        maxConnections = config.maxConnections
                    )
                    storage.open(preallocateLength = resolvedTotal)
                    val physicalLen = storage.physicalLength()
                    val initialSegs = if (savedSegments.isNotEmpty()) {
                        DynamicSegmentScheduler.reconcileSegments(
                            downloadId = downloadId,
                            existingSegments = savedSegments,
                            totalBytes = resolvedTotal,
                            physicalFileLength = physicalLen
                        )
                    } else {
                        DynamicSegmentScheduler.createInitialSegments(
                            downloadId = downloadId,
                            totalBytes = resolvedTotal,
                            targetConnections = targetConns,
                            minSegmentBytes = config.minSegmentSizeBytes
                        )
                    }
                    latestSegmentsRef.set(initialSegs)

                    // Ensure physical length does not drift beyond known Content-Length
                    if (physicalLen > resolvedTotal) {
                        storage.truncate(resolvedTotal)
                    }

                    val startCommitted = initialSegs.sumOf { it.committedBytes }
                    currentMeta = currentMeta.copy(
                        bytesCommitted = startCommitted,
                        engineState = DownloadEngineState.DOWNLOADING.name,
                        lastCheckpointAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                    persistence.checkpoint(currentMeta, initialSegs)
                    publishSnapshot(buildSnapshot(currentMeta, initialSegs, 0L, 0))

                    // 4. Execute parallel dynamic segmented download
                    val updatedResult = runSegmentedDownload(
                        meta = currentMeta,
                        initialSegments = initialSegs,
                        options = options.copy(url = currentMeta.finalUrl),
                        storage = storage,
                        speedTracker = speedTracker,
                        activeConnCounter = activeConnCounter,
                        latestSegmentsRef = latestSegmentsRef
                    )
                    currentMeta = updatedResult.first
                    latestSegmentsRef.set(updatedResult.second)
                    val currentSegments = updatedResult.second

                    if (pausedIds.contains(downloadId)) {
                        storage.flush()
                        val committed = currentSegments.sumOf { it.committedBytes }
                        currentMeta = currentMeta.copy(
                            engineState = DownloadEngineState.PAUSED.name,
                            activeConnections = 0,
                            bytesCommitted = committed,
                            lastCheckpointAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                        val pausedSegs = currentSegments.map {
                            if (it.status == SegmentStatus.DOWNLOADING || it.status == SegmentStatus.RECOVERING) {
                                it.copy(status = SegmentStatus.PAUSED)
                            } else it
                        }
                        persistence.checkpoint(currentMeta, pausedSegs)
                        persistence.updateSummary(downloadId, DownloadEntity.STATUS_PAUSED, committed, resolvedTotal, null)
                        publishSnapshot(buildSnapshot(currentMeta, pausedSegs, 0L, 0))
                        return@launch
                    }

                    if (cancelledIds.contains(downloadId)) {
                        storage.deleteTempFile()
                        return@launch
                    }

                    // 5. Merge check & full byte coverage verification
                    currentMeta = currentMeta.copy(engineState = DownloadEngineState.MERGING.name, activeConnections = 0)
                    publishSnapshot(buildSnapshot(currentMeta, currentSegments, 0L, 0))

                    if (!DynamicSegmentScheduler.verifyFullCoverage(currentSegments, resolvedTotal)) {
                        failTask(
                            meta = currentMeta,
                            segments = currentSegments,
                            error = "Incomplete or damaged byte ranges remain; tap Retry to recover",
                            verification = VerificationStatus.FAILED
                        )
                        return@launch
                    }

                    currentMeta = currentMeta.copy(engineState = DownloadEngineState.VERIFYING.name)
                    publishSnapshot(buildSnapshot(currentMeta, currentSegments, 0L, 0))

                    storage.flush()
                    if (storage.physicalLength() != resolvedTotal) {
                        storage.truncate(resolvedTotal)
                    }
                    if (storage.physicalLength() != resolvedTotal) {
                        failTask(
                            meta = currentMeta,
                            segments = currentSegments,
                            error = "File size mismatch after assembly (${storage.physicalLength()} != $resolvedTotal)",
                            verification = VerificationStatus.FAILED
                        )
                        return@launch
                    }

                    // 6. Optional trusted checksum verification
                    val hashStatus = SegmentValidator.verifyChecksumIfAvailable(
                        file = tempFile,
                        expectedChecksum = currentMeta.expectedChecksum,
                        algorithm = currentMeta.expectedChecksumAlgorithm
                    )
                    if (hashStatus == VerificationStatus.FAILED) {
                        failTask(
                            meta = currentMeta,
                            segments = currentSegments,
                            error = "Checksum verification failed against server hash",
                            verification = VerificationStatus.FAILED
                        )
                        return@launch
                    }

                    val finalVerification = if (hashStatus == VerificationStatus.VERIFIED_CHECKSUM) {
                        VerificationStatus.VERIFIED_CHECKSUM
                    } else {
                        VerificationStatus.VERIFIED_SIZE_AND_RANGES
                    }

                    // 7. Publish verified temp file to final categorized destination (or atomic commit when no publisher)
                    publishOrPreserveVerifiedFile(
                        meta = currentMeta,
                        segments = currentSegments,
                        tempFile = tempFile,
                        storage = storage,
                        finalTotal = resolvedTotal,
                        finalVerification = finalVerification,
                        contentDisposition = probe.contentDisposition ?: options.contentDisposition,
                        sourceUrl = currentMeta.finalUrl
                    )
                } else {
                    // Single-stream fallback (server lacks Range support or unknown file size)
                    runSingleStreamDownload(
                        meta = currentMeta,
                        options = options.copy(url = currentMeta.finalUrl),
                        tempFile = tempFile,
                        destination = destination,
                        storage = storage,
                        speedTracker = speedTracker
                    )
                }
            } catch (_: CancellationException) {
                withContext(NonCancellable) {
                    storage.flush()
                    val latestSegments = latestSegmentsRef.get()
                    val committed = if (latestSegments.isNotEmpty()) {
                        latestSegments.sumOf { it.committedBytes }
                    } else {
                        currentMeta.bytesCommitted
                    }
                    val isPaused = pausedIds.contains(downloadId)
                    val targetState = if (isPaused) DownloadEngineState.PAUSED else DownloadEngineState.CANCELLED
                    val nextSegs = latestSegments.map {
                        if (isPaused && (it.status == SegmentStatus.DOWNLOADING || it.status == SegmentStatus.RECOVERING)) {
                            it.copy(status = SegmentStatus.PAUSED)
                        } else it
                    }
                    val updated = currentMeta.copy(
                        engineState = targetState.name,
                        activeConnections = 0,
                        bytesCommitted = committed,
                        lastCheckpointAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                    runCatching {
                        persistence.checkpoint(updated, nextSegs)
                        persistence.updateSummary(downloadId, targetState.toLegacyStatus(), committed, updated.totalBytes, null)
                    }
                    if (!isPaused) {
                        storage.deleteTempFile()
                    }
                    publishSnapshot(buildSnapshot(updated, nextSegs, 0L, 0))
                }
            } catch (e: Exception) {
                storage.flush()
                val latestSegments = latestSegmentsRef.get()
                val committed = if (latestSegments.isNotEmpty()) {
                    latestSegments.sumOf { it.committedBytes }
                } else {
                    currentMeta.bytesCommitted
                }
                failTask(
                    meta = currentMeta.copy(bytesCommitted = committed),
                    segments = latestSegments,
                    error = e.message ?: "Download failed",
                    verification = VerificationStatus.PENDING
                )
            } finally {
                storage.close()
                activeCalls.remove(downloadId)
                activeJobs.remove(downloadId)
                notifyService()
            }
        }
        activeJobs[downloadId] = job
    }

    private suspend fun runSegmentedDownload(
        meta: DownloadTaskMetaEntity,
        initialSegments: List<SegmentState>,
        options: DownloadRequestOptions,
        storage: RandomAccessTempStorage,
        speedTracker: SpeedTracker,
        activeConnCounter: AtomicInteger,
        latestSegmentsRef: AtomicReference<List<SegmentState>>
    ): Pair<DownloadTaskMetaEntity, List<SegmentState>> {
        val downloadId = meta.downloadId
        val mutex = Mutex()
        val segmentMap = linkedMapOf<String, SegmentState>()
        initialSegments.forEach { segmentMap[it.segmentId] = it }
        latestSegmentsRef.set(segmentMap.values.sortedBy { it.startOffset })

        fun publishSegmentsRefLocked() {
            latestSegmentsRef.set(segmentMap.values.sortedBy { it.startOffset })
        }

        val lastCheckpointMs = AtomicLong(0L)
        val totalBytes = meta.totalBytes
        val maxWorkers = minOf(
            meta.preferredConnections.coerceIn(1, config.maxConnections),
            config.maxConnections
        )

        var fatalError: String? = null
        var resourceChanged = false

        suspend fun snapshotAndCheckpoint(force: Boolean) {
            val now = System.currentTimeMillis()
            if (!force && now - lastCheckpointMs.get() < config.checkpointIntervalMs) return
            lastCheckpointMs.set(now)

            val segList = mutex.withLock {
                segmentMap.values.sortedBy { it.startOffset }.also { latestSegmentsRef.set(it) }
            }
            val committed = segList.sumOf { it.committedBytes }
            val activeCount = activeConnCounter.get()
            val recoveringCount = segList.count { it.status == SegmentStatus.RECOVERING || it.status == SegmentStatus.INVALID }
            val state = when {
                pausedIds.contains(downloadId) -> DownloadEngineState.PAUSED
                recoveringCount > 0 -> DownloadEngineState.RECOVERING_SEGMENT
                else -> DownloadEngineState.DOWNLOADING
            }
            val speed = speedTracker.sample(committed)
            val eta = if (speed > 0L && totalBytes > committed) (totalBytes - committed) / speed else null

            val snap = DownloadLiveSnapshot(
                downloadId = downloadId,
                engineState = state,
                bytesCommitted = committed,
                totalBytes = totalBytes,
                speedBytesPerSec = speed,
                etaSeconds = eta,
                activeConnections = activeCount,
                preferredConnections = meta.preferredConnections,
                supportsRanges = true,
                segments = segList,
                recoveringCount = recoveringCount,
                verificationStatus = VerificationStatus.PENDING,
                etag = meta.etag,
                lastModified = meta.lastModified,
                lastCheckpointAt = now
            )
            publishSnapshot(snap)

            if (force || activeCount > 0) {
                storage.flush()
                val updatedMeta = meta.copy(
                    bytesCommitted = committed,
                    activeConnections = activeCount,
                    engineState = state.name,
                    lastCheckpointAt = now,
                    updatedAt = now
                )
                persistence.checkpoint(updatedMeta, segList)
                persistence.updateSummary(downloadId, state.toLegacyStatus(), committed, totalBytes, null)
                notifyService()
            }
        }

        suspend fun claimNextSegment(): SegmentState? = mutex.withLock {
            if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId) || fatalError != null) {
                return@withLock null
            }
            // 1. Prefer any PENDING or INVALID segment awaiting recovery
            val pending = segmentMap.values
                .filter { it.status == SegmentStatus.PENDING || it.status == SegmentStatus.INVALID }
                .minByOrNull { it.startOffset }
            if (pending != null) {
                val claimedStatus = if (pending.status == SegmentStatus.INVALID || pending.retryCount > 0) {
                    SegmentStatus.RECOVERING
                } else {
                    SegmentStatus.DOWNLOADING
                }
                val updated = pending.copy(status = claimedStatus, updatedAt = System.currentTimeMillis())
                segmentMap[updated.segmentId] = updated
                publishSegmentsRefLocked()
                return@withLock updated
            }
            // 2. Dynamic segmentation: split largest remaining active segment when idle worker is available
            val candidate = DynamicSegmentScheduler.findLargestSplittableSegment(
                segments = segmentMap.values.toList(),
                minSplitBytes = config.minSplitSizeBytes
            ) ?: return@withLock null
            val split = DynamicSegmentScheduler.splitSegment(candidate, config.minSplitSizeBytes) ?: return@withLock null
            val updatedOriginal = split.first
            val newTail = split.second.copy(status = SegmentStatus.DOWNLOADING)
            segmentMap[updatedOriginal.segmentId] = updatedOriginal
            segmentMap[newTail.segmentId] = newTail
            publishSegmentsRefLocked()
            return@withLock newTail
        }

        // Launch bounded parallel worker pool (up to maxWorkers, dynamically scaling via tail splits)
        coroutineScope {
            val workerJobs = (0 until maxWorkers).map {
                async(Dispatchers.IO) {
                    while (!pausedIds.contains(downloadId) && !cancelledIds.contains(downloadId) && fatalError == null) {
                        val claimed = claimNextSegment() ?: break
                        val connCount = activeConnCounter.incrementAndGet()
                        try {
                            val startAt = claimed.nextByteOffset
                            val targetEnd = claimed.endOffset
                            if (startAt > targetEnd) {
                                mutex.withLock {
                                    segmentMap[claimed.segmentId]?.let { cur ->
                                        segmentMap[claimed.segmentId] = cur.copy(status = SegmentStatus.COMPLETED, committedBytes = cur.totalLength)
                                        publishSegmentsRefLocked()
                                    }
                                }
                                continue
                            }

                            val reqBuilder = ServerCapabilityDetector.applyHeaders(
                                Request.Builder().url(options.url).get(),
                                options
                            )
                                .header("Range", "bytes=$startAt-$targetEnd")
                            if (!meta.etag.isNullOrBlank()) {
                                reqBuilder.header("If-Range", meta.etag)
                            } else if (!meta.lastModified.isNullOrBlank()) {
                                reqBuilder.header("If-Range", meta.lastModified)
                            }

                            val call = clientProvider().newCall(reqBuilder.build())
                            activeCalls[downloadId]?.add(call)
                            try {
                                call.execute().use { response ->
                                    val validationError = SegmentValidator.validateRangeResponse(
                                        expectedStart = startAt,
                                        expectedEnd = targetEnd,
                                        expectedTotalBytes = totalBytes,
                                        statusCode = response.code,
                                        contentRangeHeader = response.header("Content-Range"),
                                        responseContentLength = response.body?.contentLength() ?: -1L,
                                        expectedEtag = meta.etag,
                                        responseEtag = response.header("ETag")
                                    )
                                    if (validationError != null) {
                                        if (validationError.contains("ETag changed", ignoreCase = true) ||
                                            validationError.contains("total size changed", ignoreCase = true)
                                        ) {
                                            resourceChanged = true
                                            fatalError = validationError
                                            throw IOException(validationError)
                                        }
                                        throw IOException(validationError)
                                    }

                                    val body = response.body ?: throw IOException("Empty segment body")
                                    val buffer = ByteArray(config.readBufferSizeBytes)
                                    var offset = startAt
                                    var segmentWrittenThisAttempt = 0L

                                    body.byteStream().use { input ->
                                        while (true) {
                                            if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId)) {
                                                return@use
                                            }
                                            // Re-check dynamic upper bound so a split never causes overlap
                                            val allowedEnd = mutex.withLock {
                                                segmentMap[claimed.segmentId]?.endOffset ?: targetEnd
                                            }
                                            val remainingAllowed = allowedEnd - offset + 1L
                                            if (remainingAllowed <= 0L) break

                                            val maxRead = minOf(buffer.size.toLong(), remainingAllowed).toInt()
                                            val read = input.read(buffer, 0, maxRead)
                                            if (read == -1) break

                                            storage.writeAt(offset, buffer, read)
                                            offset += read
                                            segmentWrittenThisAttempt += read

                                            mutex.withLock {
                                                segmentMap[claimed.segmentId]?.let { cur ->
                                                    val newCommitted = (offset - cur.startOffset).coerceIn(0L, cur.totalLength)
                                                    segmentMap[claimed.segmentId] = cur.copy(
                                                        committedBytes = newCommitted,
                                                        updatedAt = System.currentTimeMillis()
                                                    )
                                                    publishSegmentsRefLocked()
                                                }
                                            }
                                            snapshotAndCheckpoint(force = false)
                                        }
                                    }

                                    if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId)) {
                                        mutex.withLock {
                                            segmentMap[claimed.segmentId]?.let { cur ->
                                                segmentMap[claimed.segmentId] = cur.copy(status = SegmentStatus.PAUSED)
                                                publishSegmentsRefLocked()
                                            }
                                        }
                                    } else {
                                        val finalSegState = mutex.withLock { segmentMap[claimed.segmentId] }
                                        val expectedFinalLen = finalSegState?.totalLength ?: (targetEnd - claimed.startOffset + 1L)
                                        val actualCommitted = finalSegState?.committedBytes ?: 0L
                                        if (actualCommitted != expectedFinalLen) {
                                            throw IOException("Segment short read: expected $expectedFinalLen bytes, committed $actualCommitted")
                                        }
                                        mutex.withLock {
                                            segmentMap[claimed.segmentId]?.let { cur ->
                                                segmentMap[claimed.segmentId] = cur.copy(
                                                    committedBytes = cur.totalLength,
                                                    status = SegmentStatus.COMPLETED,
                                                    lastError = null,
                                                    updatedAt = System.currentTimeMillis()
                                                )
                                                publishSegmentsRefLocked()
                                            }
                                        }
                                    }
                                }
                            } finally {
                                activeCalls[downloadId]?.remove(call)
                            }
                        } catch (e: CancellationException) {
                            withContext(NonCancellable) {
                                mutex.withLock {
                                    segmentMap[claimed.segmentId]?.let { cur ->
                                        if (cur.status != SegmentStatus.COMPLETED) {
                                            segmentMap[claimed.segmentId] = cur.copy(status = SegmentStatus.PAUSED)
                                            publishSegmentsRefLocked()
                                        }
                                    }
                                }
                            }
                            throw e
                        } catch (e: Exception) {
                            if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId)) {
                                withContext(NonCancellable) {
                                    mutex.withLock {
                                        segmentMap[claimed.segmentId]?.let { cur ->
                                            if (cur.status != SegmentStatus.COMPLETED) {
                                                segmentMap[claimed.segmentId] = cur.copy(status = SegmentStatus.PAUSED)
                                                publishSegmentsRefLocked()
                                            }
                                        }
                                    }
                                }
                            } else if (resourceChanged) {
                                fatalError = e.message ?: "Remote resource changed"
                            } else {
                                // Damaged/failed segment recovery: preserve all other valid ranges, reset only this segment
                                val nextRetry = claimed.retryCount + 1
                                mutex.withLock {
                                    segmentMap[claimed.segmentId]?.let { cur ->
                                        if (nextRetry <= config.maxRetriesPerSegment) {
                                            segmentMap[claimed.segmentId] = cur.copy(
                                                status = SegmentStatus.INVALID,
                                                retryCount = nextRetry,
                                                lastError = e.message ?: "Segment error",
                                                updatedAt = System.currentTimeMillis()
                                            )
                                        } else {
                                            segmentMap[claimed.segmentId] = cur.copy(
                                                status = SegmentStatus.FAILED,
                                                retryCount = nextRetry,
                                                lastError = e.message ?: "Max retries exceeded",
                                                updatedAt = System.currentTimeMillis()
                                            )
                                            fatalError = "Segment failed after $nextRetry retries: ${e.message}"
                                        }
                                        publishSegmentsRefLocked()
                                    }
                                }
                                snapshotAndCheckpoint(force = true)
                                if (nextRetry <= config.maxRetriesPerSegment) {
                                    delay((300L * nextRetry).coerceAtMost(2000L))
                                }
                            }
                        } finally {
                            if (connCount > 0) activeConnCounter.decrementAndGet()
                        }
                    }
                }
            }
            workerJobs.awaitAll()
        }

        snapshotAndCheckpoint(force = true)
        val finalSegs = mutex.withLock { segmentMap.values.sortedBy { it.startOffset } }
        val finalCommitted = finalSegs.sumOf { it.committedBytes }
        val finalMeta = meta.copy(
            bytesCommitted = finalCommitted,
            activeConnections = 0,
            verificationStatus = if (resourceChanged) VerificationStatus.RESOURCE_CHANGED.name else meta.verificationStatus,
            errorMessage = fatalError,
            updatedAt = System.currentTimeMillis()
        )
        if (fatalError != null && !pausedIds.contains(downloadId) && !cancelledIds.contains(downloadId)) {
            throw IOException(fatalError)
        }
        return finalMeta to finalSegs
    }

    private suspend fun runSingleStreamDownload(
        meta: DownloadTaskMetaEntity,
        options: DownloadRequestOptions,
        tempFile: File,
        destination: File,
        storage: RandomAccessTempStorage,
        speedTracker: SpeedTracker
    ) {
        val downloadId = meta.downloadId
        val req = ServerCapabilityDetector.applyHeaders(Request.Builder().url(options.url).get(), options).build()
        val call = clientProvider().newCall(req)
        activeCalls[downloadId]?.add(call)
        var downloaded = 0L
        var total = meta.totalBytes
        try {
            storage.close()
            tempFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    failTask(meta, emptyList(), "HTTP ${resp.code}", VerificationStatus.PENDING)
                    return
                }
                val body = resp.body ?: run {
                    failTask(meta, emptyList(), "Empty response body", VerificationStatus.PENDING)
                    return
                }
                val cl = body.contentLength()
                if (cl > 0L) total = cl
                val singleSegId = "${downloadId}_single_0"
                var lastEmit = 0L

                val startMeta = meta.copy(
                    totalBytes = total,
                    supportsRanges = false,
                    engineState = DownloadEngineState.DOWNLOADING.name,
                    activeConnections = 1,
                    bytesCommitted = 0L
                )
                val initialSeg = listOf(
                    SegmentState(
                        segmentId = singleSegId,
                        downloadId = downloadId,
                        startOffset = 0L,
                        endOffset = if (total > 0L) total - 1L else 0L,
                        committedBytes = 0L,
                        status = SegmentStatus.DOWNLOADING
                    )
                )
                persistence.checkpoint(startMeta, initialSeg)
                publishSnapshot(buildSnapshot(startMeta, initialSeg, 0L, 1))
                notifyService()

                body.byteStream().use { input ->
                    FileOutputStream(tempFile, false).use { output ->
                        val buffer = ByteArray(config.readBufferSizeBytes)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId)) {
                                output.flush()
                                val targetState = if (pausedIds.contains(downloadId)) {
                                    DownloadEngineState.PAUSED
                                } else {
                                    DownloadEngineState.CANCELLED
                                }
                                if (targetState == DownloadEngineState.CANCELLED) tempFile.delete()
                                val stoppedSeg = listOf(
                                    SegmentState(
                                        segmentId = singleSegId,
                                        downloadId = downloadId,
                                        startOffset = 0L,
                                        endOffset = if (total > 0L) total - 1L else downloaded,
                                        committedBytes = downloaded,
                                        status = SegmentStatus.PAUSED
                                    )
                                )
                                val stoppedMeta = startMeta.copy(
                                    engineState = targetState.name,
                                    activeConnections = 0,
                                    bytesCommitted = downloaded,
                                    updatedAt = System.currentTimeMillis()
                                )
                                persistence.checkpoint(stoppedMeta, if (targetState == DownloadEngineState.PAUSED) stoppedSeg else emptyList())
                                persistence.updateSummary(downloadId, targetState.toLegacyStatus(), downloaded, total, null)
                                publishSnapshot(buildSnapshot(stoppedMeta, stoppedSeg, 0L, 0))
                                return
                            }
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= config.checkpointIntervalMs) {
                                lastEmit = now
                                val speed = speedTracker.sample(downloaded)
                                val eta = if (speed > 0L && total > downloaded) (total - downloaded) / speed else null
                                val segs = listOf(
                                    SegmentState(
                                        segmentId = singleSegId,
                                        downloadId = downloadId,
                                        startOffset = 0L,
                                        endOffset = if (total > 0L) total - 1L else downloaded,
                                        committedBytes = downloaded,
                                        status = SegmentStatus.DOWNLOADING
                                    )
                                )
                                val tickMeta = startMeta.copy(bytesCommitted = downloaded, totalBytes = total, updatedAt = now)
                                persistence.checkpoint(tickMeta, segs)
                                persistence.updateSummary(downloadId, DownloadEntity.STATUS_DOWNLOADING, downloaded, total, null)
                                publishSnapshot(buildSnapshot(tickMeta, segs, speed, 1, etaOverride = eta))
                                notifyService()
                            }
                        }
                        output.flush()
                    }
                }

                val finalTotal = if (total > 0L) total else downloaded
                if (total > 0L && downloaded != total) {
                    failTask(startMeta.copy(bytesCommitted = downloaded), emptyList(), "Incomplete stream ($downloaded / $total bytes)", VerificationStatus.FAILED)
                    return
                }
                val hashStatus = SegmentValidator.verifyChecksumIfAvailable(
                    file = tempFile,
                    expectedChecksum = meta.expectedChecksum,
                    algorithm = meta.expectedChecksumAlgorithm
                )
                if (hashStatus == VerificationStatus.FAILED) {
                    failTask(startMeta.copy(bytesCommitted = downloaded), emptyList(), "Checksum mismatch", VerificationStatus.FAILED)
                    return
                }

                val doneSeg = listOf(
                    SegmentState(
                        segmentId = singleSegId,
                        downloadId = downloadId,
                        startOffset = 0L,
                        endOffset = (finalTotal - 1L).coerceAtLeast(0L),
                        committedBytes = finalTotal,
                        status = SegmentStatus.COMPLETED
                    )
                )
                publishOrPreserveVerifiedFile(
                    meta = startMeta,
                    segments = doneSeg,
                    tempFile = tempFile,
                    storage = storage,
                    finalTotal = finalTotal,
                    finalVerification = hashStatus,
                    contentDisposition = resp.header("Content-Disposition") ?: options.contentDisposition,
                    sourceUrl = options.url
                )
            }
        } finally {
            activeCalls[downloadId]?.remove(call)
        }
    }

    private suspend fun publishOrPreserveVerifiedFile(
        meta: DownloadTaskMetaEntity,
        segments: List<SegmentState>,
        tempFile: File,
        storage: RandomAccessTempStorage?,
        finalTotal: Long,
        finalVerification: VerificationStatus,
        contentDisposition: String?,
        sourceUrl: String
    ) {
        val publisher = filePublisher
        if (publisher == null) {
            storage?.let {
                it.open()
                it.commitToDestination()
            }
            val now = System.currentTimeMillis()
            val doneMeta = meta.copy(
                engineState = DownloadEngineState.COMPLETED.name,
                verificationStatus = finalVerification.name,
                bytesCommitted = finalTotal,
                totalBytes = finalTotal,
                activeConnections = 0,
                lastCheckpointAt = now,
                updatedAt = now,
                errorMessage = null,
                publishError = null,
                isPendingPublish = false
            )
            persistence.checkpoint(doneMeta, segments)
            persistence.updateSummary(meta.downloadId, DownloadEntity.STATUS_COMPLETED, finalTotal, finalTotal, null)
            publishSnapshot(buildSnapshot(doneMeta, segments, 0L, 0))
            return
        }

        // Flush and close handle so the verified temp file can be safely read/published
        storage?.flush()
        storage?.close()

        val resolvedName = DownloadFileCategorizer.extractSafeFileName(
            url = sourceUrl,
            contentDisposition = contentDisposition,
            mimeType = meta.mimeType
        ).let { candidate ->
            // Prefer Content-Disposition filename when available; otherwise keep meta.fileName
            if (!DownloadFileCategorizer.extractDispositionFileName(contentDisposition).isNullOrBlank()) {
                candidate
            } else {
                meta.fileName
            }
        }

        val result = publisher.invoke(
            tempFile,
            resolvedName,
            meta.mimeType,
            contentDisposition,
            sourceUrl,
            finalTotal
        )
        val now = System.currentTimeMillis()
        when (result) {
            is PublishResult.Success -> {
                val doneMeta = meta.copy(
                    destinationPath = result.finalUri,
                    fileName = result.fileName,
                    category = result.category.id,
                    storageMode = result.storageMode.id,
                    engineState = DownloadEngineState.COMPLETED.name,
                    verificationStatus = finalVerification.name,
                    bytesCommitted = result.sizeBytes,
                    totalBytes = result.sizeBytes,
                    activeConnections = 0,
                    lastCheckpointAt = now,
                    updatedAt = now,
                    errorMessage = null,
                    publishError = null,
                    isPendingPublish = false
                )
                persistence.checkpoint(doneMeta, segments)
                persistence.updateLocation(
                    id = meta.downloadId,
                    fileName = result.fileName,
                    localPath = result.finalUri,
                    category = result.category.id,
                    storageMode = result.storageMode.id,
                    displayPath = result.displayPath
                )
                persistence.updateSummary(meta.downloadId, DownloadEntity.STATUS_COMPLETED, result.sizeBytes, result.sizeBytes, null)
                publishSnapshot(buildSnapshot(doneMeta, segments, 0L, 0))
            }
            is PublishResult.Failure -> {
                // Keep verified temp file intact and flag task for zero-redownload Retry Save
                val pendingMeta = meta.copy(
                    engineState = DownloadEngineState.FAILED.name,
                    verificationStatus = finalVerification.name,
                    bytesCommitted = finalTotal,
                    totalBytes = finalTotal,
                    activeConnections = 0,
                    lastCheckpointAt = now,
                    updatedAt = now,
                    errorMessage = result.reason,
                    publishError = result.reason,
                    isPendingPublish = true
                )
                persistence.checkpoint(pendingMeta, segments)
                persistence.updateSummary(meta.downloadId, DownloadEntity.STATUS_FAILED, finalTotal, finalTotal, result.reason)
                publishSnapshot(buildSnapshot(pendingMeta, segments, 0L, 0, errorOverride = result.reason))
            }
        }
    }

    private suspend fun failTask(
        meta: DownloadTaskMetaEntity,
        segments: List<SegmentState>,
        error: String,
        verification: VerificationStatus
    ) {
        val now = System.currentTimeMillis()
        val failedMeta = meta.copy(
            engineState = DownloadEngineState.FAILED.name,
            verificationStatus = verification.name,
            activeConnections = 0,
            errorMessage = error,
            lastCheckpointAt = now,
            updatedAt = now
        )
        persistence.checkpoint(failedMeta, segments)
        persistence.updateSummary(
            id = meta.downloadId,
            status = DownloadEntity.STATUS_FAILED,
            bytesDownloaded = meta.bytesCommitted,
            totalBytes = meta.totalBytes,
            error = error
        )
        publishSnapshot(buildSnapshot(failedMeta, segments, 0L, 0, errorOverride = error))
    }

    private fun buildSnapshot(
        meta: DownloadTaskMetaEntity,
        segments: List<SegmentState>,
        speedBytesPerSec: Long,
        activeConnections: Int,
        etaOverride: Long? = null,
        errorOverride: String? = null
    ): DownloadLiveSnapshot {
        val eta = etaOverride ?: if (speedBytesPerSec > 0L && meta.totalBytes > meta.bytesCommitted) {
            (meta.totalBytes - meta.bytesCommitted) / speedBytesPerSec
        } else null
        return DownloadLiveSnapshot(
            downloadId = meta.downloadId,
            engineState = DownloadEngineState.fromName(meta.engineState),
            bytesCommitted = meta.bytesCommitted,
            totalBytes = meta.totalBytes,
            speedBytesPerSec = speedBytesPerSec,
            etaSeconds = eta,
            activeConnections = activeConnections,
            preferredConnections = meta.preferredConnections,
            supportsRanges = meta.supportsRanges,
            segments = segments,
            recoveringCount = segments.count { it.status == SegmentStatus.RECOVERING || it.status == SegmentStatus.INVALID },
            verificationStatus = VerificationStatus.fromName(meta.verificationStatus),
            errorMessage = errorOverride ?: meta.errorMessage,
            etag = meta.etag,
            lastModified = meta.lastModified,
            lastCheckpointAt = meta.lastCheckpointAt,
            category = meta.category,
            storageMode = meta.storageMode,
            isPendingPublish = meta.isPendingPublish
        )
    }

    private fun publishSnapshot(snapshot: DownloadLiveSnapshot) {
        _liveSnapshots.update { current -> current + (snapshot.downloadId to snapshot) }
    }

    private fun notifyService() {
        val cb = onActiveStateChanged ?: return
        val active = _liveSnapshots.value.values.filter { it.engineState.isActive }
        if (active.isEmpty()) {
            cb(0, "", 0)
        } else {
            val totalB = active.filter { it.totalBytes > 0L }.sumOf { it.totalBytes }
            val doneB = active.filter { it.totalBytes > 0L }.sumOf { it.bytesCommitted }
            val pct = if (totalB > 0L) ((doneB * 100L) / totalB).toInt().coerceIn(0, 100) else 0
            val label = if (active.size == 1) {
                active.first().engineState.label
            } else {
                "${active.size} active downloads"
            }
            cb(active.size, label, pct)
        }
    }

    private fun ensureUniqueFile(target: File): File {
        if (!target.exists() && !RandomAccessTempStorage.tempFileFor(target).exists()) return target
        val dot = target.name.lastIndexOf('.')
        val base = if (dot > 0) target.name.substring(0, dot) else target.name
        val ext = if (dot > 0) target.name.substring(dot) else ""
        var counter = 1
        while (true) {
            val candidate = File(target.parentFile, "${base}_$counter$ext")
            if (!candidate.exists() && !RandomAccessTempStorage.tempFileFor(candidate).exists()) {
                return candidate
            }
            counter++
        }
    }

    private class SpeedTracker {
        private var lastBytes = 0L
        private var lastTimeMs = System.currentTimeMillis()
        private var smoothedBps = 0L

        @Synchronized
        fun sample(currentBytes: Long): Long {
            val now = System.currentTimeMillis()
            val dt = (now - lastTimeMs).coerceAtLeast(1L)
            if (dt < 200L) return smoothedBps
            val db = (currentBytes - lastBytes).coerceAtLeast(0L)
            val instant = (db * 1000L) / dt
            smoothedBps = if (smoothedBps == 0L) instant else ((smoothedBps * 3L + instant) / 4L)
            lastBytes = currentBytes
            lastTimeMs = now
            return smoothedBps
        }
    }
}
