package com.example

import com.example.data.DownloadEntity
import com.example.data.DownloadTaskMetaEntity
import com.example.downloads.AdvancedDownloadEngine
import com.example.downloads.DownloadEngineConfig
import com.example.downloads.DownloadEngineState
import com.example.downloads.DownloadPersistenceAdapter
import com.example.downloads.DownloadRequestOptions
import com.example.downloads.DynamicSegmentScheduler
import com.example.downloads.SegmentState
import com.example.downloads.SegmentStatus
import com.example.downloads.SegmentValidator
import com.example.downloads.VerificationStatus
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AdvancedDownloadManagerTest {

    private lateinit var tempDir: File
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var payloadSmall: ByteArray
    private lateinit var payloadLarge: ByteArray
    private lateinit var payloadLargeSha256: String
    private lateinit var payloadAlt: ByteArray
    private lateinit var client: OkHttpClient

    private val supportsRangesRef = AtomicBoolean(true)
    private val etagRef = AtomicReference("\"v1-growzer\"")
    private val payloadRef = AtomicReference<ByteArray>()
    private val requireAuthRef = AtomicBoolean(false)
    private val corruptNextRangeOnce = AtomicBoolean(false)
    private val throttleMsRef = AtomicInteger(0)
    private val rangeHitCount = AtomicInteger(0)
    private val authHeaderSeen = AtomicReference<String?>(null)

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("growzer_dl_test").toFile()
        payloadSmall = ByteArray(128 * 1024) { i -> ((i * 31 + 7) % 256).toByte() }
        payloadLarge = ByteArray(2 * 1024 * 1024) { i -> ((i * 17 + 13) % 256).toByte() }
        payloadAlt = ByteArray(payloadLarge.size) { i -> ((i * 23 + 99) % 256).toByte() }
        payloadLargeSha256 = sha256Hex(payloadLarge)
        payloadRef.set(payloadLarge)

        supportsRangesRef.set(true)
        etagRef.set("\"v1-growzer\"")
        requireAuthRef.set(false)
        corruptNextRangeOnce.set(false)
        throttleMsRef.set(0)
        rangeHitCount.set(0)
        authHeaderSeen.set(null)

        client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/file.bin") { ex -> handleFileRequest(ex, payloadRef.get()) }
        server.createContext("/small.bin") { ex -> handleFileRequest(ex, payloadSmall) }
        server.createContext("/redirect") { ex ->
            ex.responseHeaders.add("Location", "$baseUrl/file.bin")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
        tempDir.deleteRecursively()
    }

    private fun handleFileRequest(exchange: HttpExchange, data: ByteArray) {
        try {
            if (requireAuthRef.get()) {
                val auth = exchange.requestHeaders.getFirst("Authorization")
                authHeaderSeen.set(auth)
                if (auth != "Bearer growzer-secret") {
                    exchange.sendResponseHeaders(401, -1)
                    return
                }
            }
            val etag = etagRef.get()
            val sha = sha256Hex(data)
            exchange.responseHeaders.add("ETag", etag)
            exchange.responseHeaders.add("X-Checksum-Sha256", sha)
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")

            if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                if (supportsRangesRef.get()) {
                    exchange.responseHeaders.add("Accept-Ranges", "bytes")
                } else {
                    exchange.responseHeaders.add("Accept-Ranges", "none")
                }
                exchange.responseHeaders.add("Content-Length", data.size.toString())
                exchange.sendResponseHeaders(200, -1)
                return
            }

            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            if (supportsRangesRef.get() && !rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
                rangeHitCount.incrementAndGet()
                val spec = rangeHeader.removePrefix("bytes=").substringBefore(',')
                val start = spec.substringBefore('-').toInt()
                val endStr = spec.substringAfter('-')
                val end = if (endStr.isEmpty()) data.size - 1 else endStr.toInt().coerceAtMost(data.size - 1)
                if (corruptNextRangeOnce.compareAndSet(true, false)) {
                    // Return mismatched Content-Range to trigger segment damage detection & recovery
                    exchange.responseHeaders.add("Content-Range", "bytes 0-1/${data.size}")
                    exchange.sendResponseHeaders(206, 2)
                    exchange.responseBody.write(byteArrayOf(1, 2))
                    return
                }
                val slice = data.copyOfRange(start, end + 1)
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${data.size}")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                val delayMs = throttleMsRef.get()
                if (delayMs > 0) {
                    var offset = 0
                    val chunk = 16 * 1024
                    while (offset < slice.size) {
                        val len = minOf(chunk, slice.size - offset)
                        exchange.responseBody.write(slice, offset, len)
                        exchange.responseBody.flush()
                        offset += len
                        Thread.sleep(delayMs.toLong())
                    }
                } else {
                    exchange.responseBody.write(slice)
                }
            } else {
                exchange.responseHeaders.add("Accept-Ranges", "none")
                exchange.sendResponseHeaders(200, data.size.toLong())
                exchange.responseBody.write(data)
            }
        } catch (_: Exception) {
            // Expected when client cancels mid-stream during pause tests
        } finally {
            exchange.close()
        }
    }

    @Test
    fun segmentedDownload_8And16Connections_matchesBytesAndSha256() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val persistence = InMemoryDownloadPersistence()
        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client },
            config = DownloadEngineConfig(minSegmentSizeBytes = 64 * 1024L, minSplitSizeBytes = 64 * 1024L)
        )
        try {
            val id8 = engine.startDownload(
                DownloadRequestOptions(url = "$baseUrl/file.bin", preferredConnections = 8)
            )!!
            engine.awaitJobForTesting(id8)?.join()
            val meta8 = persistence.getTaskMeta(id8)!!
            assertEquals(DownloadEngineState.COMPLETED.name, meta8.engineState)
            assertEquals(VerificationStatus.VERIFIED_CHECKSUM.name, meta8.verificationStatus)
            assertArrayEquals(payloadLarge, File(meta8.destinationPath).readBytes())
            assertTrue(persistence.getSegments(id8).size >= 8)

            val id16 = engine.startDownload(
                DownloadRequestOptions(url = "$baseUrl/file.bin", preferredConnections = 16)
            )!!
            engine.awaitJobForTesting(id16)?.join()
            val meta16 = persistence.getTaskMeta(id16)!!
            assertEquals(DownloadEngineState.COMPLETED.name, meta16.engineState)
            assertEquals(VerificationStatus.VERIFIED_CHECKSUM.name, meta16.verificationStatus)
            assertArrayEquals(payloadLarge, File(meta16.destinationPath).readBytes())
            assertTrue(persistence.getSegments(id16).size >= 16)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun singleStreamFallback_whenServerDoesNotSupportRanges() = runBlocking {
        supportsRangesRef.set(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val persistence = InMemoryDownloadPersistence()
        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client }
        )
        try {
            val id = engine.startDownload(
                DownloadRequestOptions(url = "$baseUrl/small.bin", preferredConnections = 8)
            )!!
            engine.awaitJobForTesting(id)?.join()
            val meta = persistence.getTaskMeta(id)!!
            assertEquals(DownloadEngineState.COMPLETED.name, meta.engineState)
            assertFalse(meta.supportsRanges)
            assertArrayEquals(payloadSmall, File(meta.destinationPath).readBytes())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun redirectAndAuthenticatedDownload_preservesHeadersAndCompletes() = runBlocking {
        requireAuthRef.set(true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val persistence = InMemoryDownloadPersistence()
        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client }
        )
        try {
            val failId = engine.startDownload(
                DownloadRequestOptions(url = "$baseUrl/file.bin", preferredConnections = 4)
            )!!
            engine.awaitJobForTesting(failId)?.join()
            assertEquals(DownloadEngineState.FAILED.name, persistence.getTaskMeta(failId)!!.engineState)

            val okId = engine.startDownload(
                DownloadRequestOptions(
                    url = "$baseUrl/redirect",
                    authHeader = "Bearer growzer-secret",
                    preferredConnections = 8
                )
            )!!
            engine.awaitJobForTesting(okId)?.join()
            val meta = persistence.getTaskMeta(okId)!!
            assertEquals(DownloadEngineState.COMPLETED.name, meta.engineState)
            assertEquals("Bearer growzer-secret", authHeaderSeen.get())
            assertArrayEquals(payloadLarge, File(meta.destinationPath).readBytes())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun scenarioA_pauseRestartAndResume_preservesValidBytes() = runBlocking {
        throttleMsRef.set(30)
        val persistence = InMemoryDownloadPersistence()
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val engine1 = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope1,
            clientProvider = { client },
            config = DownloadEngineConfig(checkpointIntervalMs = 50L, minSegmentSizeBytes = 64 * 1024L)
        )
        val id = engine1.startDownload(
            DownloadRequestOptions(url = "$baseUrl/file.bin", preferredConnections = 8)
        )!!
        val waitStart = System.currentTimeMillis()
        while ((engine1.liveSnapshots.value[id]?.bytesCommitted ?: 0L) == 0L &&
            System.currentTimeMillis() - waitStart < 3000L
        ) {
            delay(25)
        }
        engine1.pauseDownload(id)
        engine1.awaitJobForTesting(id)?.join()
        val pausedMeta = persistence.getTaskMeta(id)!!
        assertEquals(DownloadEngineState.PAUSED.name, pausedMeta.engineState)
        assertTrue("Expected partial bytes saved on pause", pausedMeta.bytesCommitted > 0L)
        assertTrue("Temp file must remain intact", File(pausedMeta.tempFilePath).exists())
        val savedBytesBeforeRestart = pausedMeta.bytesCommitted
        scope1.cancel()

        // Simulate app restart with fresh engine instance sharing the persistent store
        throttleMsRef.set(0)
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val engine2 = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope2,
            clientProvider = { client },
            config = DownloadEngineConfig(checkpointIntervalMs = 50L, minSegmentSizeBytes = 64 * 1024L)
        )
        try {
            val restored = engine2.restoreUnfinishedDownloads()
            assertEquals(1, restored.size)
            assertEquals(DownloadEngineState.PAUSED, restored.first().engineState)
            assertTrue(restored.first().bytesCommitted >= 0L)
            assertEquals(savedBytesBeforeRestart, restored.first().bytesCommitted)

            val summary = persistence.summaries[id]!!
            engine2.resumeDownload(summary)
            delay(50)
            engine2.awaitJobForTesting(id)?.join()
            val finalMeta = persistence.getTaskMeta(id)!!
            assertEquals(DownloadEngineState.COMPLETED.name, finalMeta.engineState)
            assertEquals(VerificationStatus.VERIFIED_CHECKSUM.name, finalMeta.verificationStatus)
            assertArrayEquals(payloadLarge, File(finalMeta.destinationPath).readBytes())
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun scenarioB_damagedSegmentIsRecoveredWithoutRestartingValidSegments() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val persistence = InMemoryDownloadPersistence()
        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client },
            config = DownloadEngineConfig(minSegmentSizeBytes = 64 * 1024L, maxRetriesPerSegment = 3)
        )
        try {
            // Seed a paused 4-segment download where 3 segments are complete and segment 1 is marked INVALID
            val dest = File(tempDir, "damaged_test.bin")
            val temp = File(tempDir, "damaged_test.bin.growzerpart")
            temp.writeBytes(payloadLarge.copyOf().also { arr ->
                // Corrupt segment 1 bytes intentionally
                for (i in 512 * 1024 until 1024 * 1024) arr[i] = 0
            })
            val id = "dl-damaged-test"
            val summary = DownloadEntity(
                id = id,
                fileName = dest.name,
                url = "$baseUrl/file.bin",
                localPath = dest.absolutePath,
                mimeType = "application/octet-stream",
                bytesDownloaded = (payloadLarge.size - 512 * 1024).toLong(),
                totalBytes = payloadLarge.size.toLong(),
                status = DownloadEntity.STATUS_PAUSED
            )
            val meta = DownloadTaskMetaEntity(
                downloadId = id,
                originalUrl = "$baseUrl/file.bin",
                finalUrl = "$baseUrl/file.bin",
                destinationPath = dest.absolutePath,
                tempFilePath = temp.absolutePath,
                fileName = dest.name,
                mimeType = "application/octet-stream",
                totalBytes = payloadLarge.size.toLong(),
                supportsRanges = true,
                etag = "\"v1-growzer\"",
                expectedChecksum = payloadLargeSha256,
                expectedChecksumAlgorithm = "SHA-256",
                preferredConnections = 4,
                engineState = DownloadEngineState.PAUSED.name,
                bytesCommitted = (payloadLarge.size - 512 * 1024).toLong()
            )
            val segs = DynamicSegmentScheduler.createInitialSegments(id, payloadLarge.size.toLong(), 4)
                .mapIndexed { idx, seg ->
                    if (idx == 1) seg.copy(status = SegmentStatus.INVALID, committedBytes = 0L)
                    else seg.copy(status = SegmentStatus.COMPLETED, committedBytes = seg.totalLength)
                }
            persistence.upsertSummary(summary)
            persistence.checkpoint(meta, segs)

            // Also inject one bad Content-Range header during recovery to exercise auto-retry
            corruptNextRangeOnce.set(true)
            rangeHitCount.set(0)
            engine.resumeDownload(summary)
            delay(50)
            engine.awaitJobForTesting(id)?.join()

            val finalMeta = persistence.getTaskMeta(id)!!
            assertEquals(DownloadEngineState.COMPLETED.name, finalMeta.engineState)
            assertEquals(VerificationStatus.VERIFIED_CHECKSUM.name, finalMeta.verificationStatus)
            assertArrayEquals(payloadLarge, dest.readBytes())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun scenarioC_crashRecoveryReconstructsInterruptedDownload() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val persistence = InMemoryDownloadPersistence()
        val dest = File(tempDir, "crash_file.bin")
        val temp = File(tempDir, "crash_file.bin.growzerpart")
        // Simulate 1 MB written before sudden crash while DB claimed seg0 complete & seg1 partial
        val firstHalf = payloadLarge.copyOfRange(0, 1024 * 1024)
        temp.writeBytes(firstHalf)

        val id = "dl-crash-1"
        val meta = DownloadTaskMetaEntity(
            downloadId = id,
            originalUrl = "$baseUrl/file.bin",
            finalUrl = "$baseUrl/file.bin",
            destinationPath = dest.absolutePath,
            tempFilePath = temp.absolutePath,
            fileName = dest.name,
            mimeType = "application/octet-stream",
            totalBytes = payloadLarge.size.toLong(),
            supportsRanges = true,
            etag = "\"v1-growzer\"",
            preferredConnections = 4,
            engineState = DownloadEngineState.DOWNLOADING.name, // left active at crash time
            bytesCommitted = 1500 * 1024L // intentionally overstated vs physical 1MB
        )
        val segs = listOf(
            SegmentState("${id}_0", id, 0L, 524287L, 524288L, SegmentStatus.COMPLETED),
            SegmentState("${id}_1", id, 524288L, 1048575L, 524288L, SegmentStatus.DOWNLOADING),
            SegmentState("${id}_2", id, 1048576L, 1572863L, 200000L, SegmentStatus.DOWNLOADING),
            SegmentState("${id}_3", id, 1572864L, payloadLarge.size - 1L, 0L, SegmentStatus.PENDING)
        )
        persistence.upsertSummary(
            DownloadEntity(id, dest.name, meta.originalUrl, dest.absolutePath, meta.mimeType, meta.bytesCommitted, meta.totalBytes, DownloadEntity.STATUS_DOWNLOADING)
        )
        persistence.checkpoint(meta, segs)

        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client }
        )
        try {
            val restored = engine.restoreUnfinishedDownloads()
            assertEquals(1, restored.size)
            assertEquals(DownloadEngineState.PAUSED, restored.first().engineState)
            // Physical file only has 1 MB so reconciliation clamped overstated seg2 bytes safely
            assertEquals(1024 * 1024L, restored.first().bytesCommitted)

            engine.resumeDownload(persistence.summaries[id]!!)
            delay(50)
            engine.awaitJobForTesting(id)?.join()
            assertEquals(DownloadEngineState.COMPLETED.name, persistence.getTaskMeta(id)!!.engineState)
            assertArrayEquals(payloadLarge, dest.readBytes())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun scenarioD_dynamicSegmentSplittingIsDisjointAndCoversEntireFile() {
        val total = 4L * 1024 * 1024
        val initial = DynamicSegmentScheduler.createInitialSegments("d1", total, 8)
        assertEquals(8, initial.size)
        val largest = DynamicSegmentScheduler.findLargestSplittableSegment(initial, minSplitBytes = 128 * 1024L)
        assertNotNull(largest)
        val (first, second) = DynamicSegmentScheduler.splitSegment(largest!!, minSplitBytes = 128 * 1024L)!!
        assertEquals(largest.startOffset, first.startOffset)
        assertEquals(first.endOffset + 1L, second.startOffset)
        assertEquals(largest.endOffset, second.endOffset)
        assertEquals(largest.totalLength, first.totalLength + second.totalLength)

        val completedAll = (initial.filterNot { it.segmentId == largest.segmentId } + listOf(first, second))
            .map { it.copy(status = SegmentStatus.COMPLETED, committedBytes = it.totalLength) }
        assertTrue(DynamicSegmentScheduler.verifyFullCoverage(completedAll, total))
    }

    @Test
    fun scenarioE_remoteResourceChanged_refusesToMergeIncompatibleBytes() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val persistence = InMemoryDownloadPersistence()
        val dest = File(tempDir, "etag_change.bin")
        val temp = File(tempDir, "etag_change.bin.growzerpart")
        temp.writeBytes(payloadLarge.copyOfRange(0, 512 * 1024))
        val id = "dl-etag-change"
        val summary = DownloadEntity(id, dest.name, "$baseUrl/file.bin", dest.absolutePath, "application/octet-stream", 512 * 1024L, payloadLarge.size.toLong(), DownloadEntity.STATUS_PAUSED)
        val meta = DownloadTaskMetaEntity(
            downloadId = id,
            originalUrl = "$baseUrl/file.bin",
            finalUrl = "$baseUrl/file.bin",
            destinationPath = dest.absolutePath,
            tempFilePath = temp.absolutePath,
            fileName = dest.name,
            mimeType = "application/octet-stream",
            totalBytes = payloadLarge.size.toLong(),
            supportsRanges = true,
            etag = "\"v1-growzer\"",
            engineState = DownloadEngineState.PAUSED.name,
            bytesCommitted = 512 * 1024L
        )
        persistence.upsertSummary(summary)
        persistence.checkpoint(meta, DynamicSegmentScheduler.createInitialSegments(id, payloadLarge.size.toLong(), 4))

        // Remote server swaps file & ETag
        etagRef.set("\"v2-different\"")
        payloadRef.set(payloadAlt)

        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { tempDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client }
        )
        try {
            engine.resumeDownload(summary)
            delay(50)
            engine.awaitJobForTesting(id)?.join()
            val after = persistence.getTaskMeta(id)!!
            assertEquals(DownloadEngineState.FAILED.name, after.engineState)
            assertEquals(VerificationStatus.RESOURCE_CHANGED.name, after.verificationStatus)
            assertFalse("Incompatible file must never be published", dest.exists())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun validatorRejectsInvalidContentRangeAndVerifiesChecksums() {
        assertNotNull(SegmentValidator.validateRangeResponse(0, 99, 1000, 200, "bytes 0-99/1000", 100, null, null))
        assertNotNull(SegmentValidator.validateRangeResponse(0, 99, 1000, 206, "bytes 10-99/1000", 90, null, null))
        assertNotNull(SegmentValidator.validateRangeResponse(0, 99, 1000, 206, "invalid", 100, null, null))
        assertNotNull(SegmentValidator.validateRangeResponse(0, 99, 1000, 206, "bytes 0-99/1000", 100, "\"a\"", "\"b\""))
        assertEquals(null, SegmentValidator.validateRangeResponse(0, 99, 1000, 206, "bytes 0-99/1000", 100, "\"a\"", "\"a\""))
    }

    @Test
    fun api24SafeBase64AndFileNameSanitization() {
        // "Growzer" in Base64 -> R3Jvd3plcg== -> hex 47726f777a6572
        assertEquals("47726f777a6572", SegmentValidator.decodeBase64ToHex("R3Jvd3plcg=="))
        assertEquals(null, SegmentValidator.decodeBase64ToHex("not!valid"))

        val f = File(tempDir, "md5check.bin").apply { writeBytes("Growzer".toByteArray()) }
        val md5Bytes = MessageDigest.getInstance("MD5").digest("Growzer".toByteArray())
        val md5B64 = java.util.Base64.getEncoder().encodeToString(md5Bytes)
        assertEquals(
            VerificationStatus.VERIFIED_CHECKSUM,
            SegmentValidator.verifyChecksumIfAvailable(f, md5B64, "MD5")
        )

        val cleanName = com.example.core.UrlUtils.sanitizeFileName("..hidden\u0000/file..name.pdf")
        assertFalse(cleanName.contains(".."))
        assertFalse(cleanName.contains('\u0000'))
        assertFalse(cleanName.startsWith('.'))
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class InMemoryDownloadPersistence : DownloadPersistenceAdapter {
        val summaries = ConcurrentHashMap<String, DownloadEntity>()
        val metas = ConcurrentHashMap<String, DownloadTaskMetaEntity>()
        val segments = ConcurrentHashMap<String, List<SegmentState>>()

        override suspend fun upsertSummary(entity: DownloadEntity) {
            summaries[entity.id] = entity
        }

        override suspend fun updateSummary(id: String, status: String, bytesDownloaded: Long, totalBytes: Long, error: String?) {
            summaries[id]?.let {
                summaries[id] = it.copy(status = status, bytesDownloaded = bytesDownloaded, totalBytes = totalBytes, errorMessage = error)
            }
        }

        override suspend fun deleteSummary(id: String) {
            summaries.remove(id)
        }

        override suspend fun getTaskMeta(downloadId: String): DownloadTaskMetaEntity? = metas[downloadId]

        override suspend fun getUnfinishedTasks(): List<DownloadTaskMetaEntity> =
            metas.values.filter { it.engineState != DownloadEngineState.COMPLETED.name && it.engineState != DownloadEngineState.CANCELLED.name }

        override suspend fun getSegments(downloadId: String): List<SegmentState> = segments[downloadId].orEmpty()

        override suspend fun checkpoint(meta: DownloadTaskMetaEntity, segments: List<SegmentState>) {
            metas[meta.downloadId] = meta
            this.segments[meta.downloadId] = segments.toList()
        }

        override suspend fun deleteMetadata(downloadId: String) {
            metas.remove(downloadId)
            segments.remove(downloadId)
        }
    }
}
