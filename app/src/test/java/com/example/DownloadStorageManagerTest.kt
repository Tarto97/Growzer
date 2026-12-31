package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.example.data.DownloadEntity
import com.example.data.DownloadTaskMetaEntity
import com.example.data.GrowzerDatabase
import com.example.data.SettingsStore
import com.example.downloads.AdvancedDownloadEngine
import com.example.downloads.DownloadEngineConfig
import com.example.downloads.DownloadEngineState
import com.example.downloads.DownloadPersistenceAdapter
import com.example.downloads.DownloadRequestOptions
import com.example.downloads.SegmentState
import com.example.downloads.storage.DirectFileStorageBackend
import com.example.downloads.storage.DownloadCategory
import com.example.downloads.storage.DownloadFileCategorizer
import com.example.downloads.storage.DownloadStorageConfig
import com.example.downloads.storage.DownloadStorageManager
import com.example.downloads.storage.DownloadStorageMode
import com.example.downloads.storage.PublishResult
import com.example.downloads.storage.StorageErrorCode
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadStorageManagerTest {

    private lateinit var context: Context
    private lateinit var tempRoot: File
    private lateinit var stagingDir: File
    private lateinit var publicRoot: File
    private lateinit var legacyAppDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempRoot = Files.createTempDirectory("growzer_storage_test").toFile()
        stagingDir = File(tempRoot, "staging").apply { mkdirs() }
        publicRoot = File(tempRoot, "Growzer/Downloads").apply { mkdirs() }
        legacyAppDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        legacyAppDir.mkdirs()
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
        legacyAppDir.listFiles()?.filter { it.name.startsWith("mig_test_") }?.forEach { it.delete() }
    }

    @Test
    fun categorizer_classifiesAllDocumentAndArchiveFormats() {
        val archiveExts = listOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "rtf", "epub", "zip", "rar", "7z", "tar", "gz"
        )
        archiveExts.forEach { ext ->
            val cat = DownloadFileCategorizer.classify(fileName = "sample.$ext")
            assertEquals("Expected ARCHIVE for .$ext", DownloadCategory.ARCHIVE, cat)
        }
    }

    @Test
    fun categorizer_classifiesMediaAndPictureAndFallback() {
        val mediaExts = listOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "mp3", "aac", "flac", "wav", "ogg", "opus", "m4a")
        mediaExts.forEach { ext ->
            assertEquals(
                "Expected MEDIA for .$ext",
                DownloadCategory.MEDIA,
                DownloadFileCategorizer.classify(fileName = "clip.$ext")
            )
        }
        val pictureExts = listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "tiff", "ico", "avif")
        pictureExts.forEach { ext ->
            assertEquals(
                "Expected PICTURE for .$ext",
                DownloadCategory.PICTURE,
                DownloadFileCategorizer.classify(fileName = "img.$ext")
            )
        }
        assertEquals(DownloadCategory.OTHER, DownloadFileCategorizer.classify(fileName = "unknown.bin"))
        assertEquals(DownloadCategory.OTHER, DownloadFileCategorizer.classify(fileName = "mystery.xyz"))
        assertEquals(DownloadCategory.OTHER, DownloadFileCategorizer.classify(fileName = "noextension", mimeType = "application/octet-stream"))
    }

    @Test
    fun categorizer_usesMimeContentDispositionUnicodeAndAmbiguityFallback() {
        // RFC 5987 UTF-8 filename with spaces and Unicode
        val disp = "attachment; filename*=UTF-8''R%C3%A9sum%C3%A9%202026.pdf"
        val name = DownloadFileCategorizer.extractSafeFileName(
            url = "https://example.com/download?id=99",
            contentDisposition = disp,
            mimeType = "application/octet-stream"
        )
        assertEquals("Résumé 2026.pdf", name)
        assertEquals(
            DownloadCategory.ARCHIVE,
            DownloadFileCategorizer.classify(
                fileName = "id_99",
                contentDisposition = disp,
                mimeType = "application/octet-stream"
            )
        )

        // URL-encoded spaces and literal '+'
        val decodedUrlName = DownloadFileCategorizer.extractSafeFileName(
            url = "https://example.com/files/my%20report%2B1.zip"
        )
        assertEquals("my report+1.zip", decodedUrlName)

        // Traversal injection is neutralized
        val safeLeaf = DownloadFileCategorizer.safeDecodeAndSanitize("../../etc/secret.txt")
        assertEquals("secret.txt", safeLeaf)
        assertFalse(safeLeaf.contains(".."))
        assertFalse(safeLeaf.contains('/'))

        // Extensionless with explicit MIME
        assertEquals(
            DownloadCategory.ARCHIVE,
            DownloadFileCategorizer.classify(fileName = "download", mimeType = "application/pdf")
        )
        assertEquals(
            DownloadCategory.MEDIA,
            DownloadFileCategorizer.classify(fileName = "stream", serverContentType = "video/mp4; charset=utf-8")
        )

        // Ambiguous conflict: MIME says image/png, extension says .zip -> safe OTHER fallback
        assertEquals(
            DownloadCategory.OTHER,
            DownloadFileCategorizer.classify(fileName = "bundle.zip", mimeType = "image/png")
        )
    }

    @Test
    fun directFileBackend_createsCategoryFoldersPublishesVerifiesAndAvoidsOverwrite() {
        val backend = DirectFileStorageBackend(
            rootDirProvider = { mode ->
                if (mode == DownloadStorageMode.PUBLIC_DOWNLOADS) File(tempRoot, "Download") else publicRoot
            },
            displayPathProvider = { mode ->
                if (mode == DownloadStorageMode.PUBLIC_DOWNLOADS) "Internal Storage/Download/" else "Internal Storage/Growzer/Downloads/"
            }
        )
        val manager = DownloadStorageManager(context, customBackendOverride = backend)

        runBlocking {
            val pdfBytes = "PDF-1.7 test document content".toByteArray()
            val pdfTemp1 = File(stagingDir, "report.pdf.growzerpart").apply { writeBytes(pdfBytes) }
            val r1 = manager.publishCompletedDownload(
                sourceTempFile = pdfTemp1,
                fileName = "report.pdf",
                mimeType = "application/pdf",
                contentDisposition = null,
                sourceUrl = "https://example.com/report.pdf",
                expectedSizeBytes = pdfBytes.size.toLong()
            )
            assertTrue(r1 is PublishResult.Success)
            r1 as PublishResult.Success
            assertEquals(DownloadCategory.ARCHIVE, r1.category)
            assertEquals("report.pdf", r1.fileName)
            assertFalse(pdfTemp1.exists())
            assertArrayEquals(pdfBytes, File(r1.finalUri).readBytes())
            assertTrue(File(publicRoot, "Archive/report.pdf").exists())

            // Publish duplicate filename -> must NOT overwrite original
            val pdfBytes2 = "Second PDF payload!".toByteArray()
            val pdfTemp2 = File(stagingDir, "report2.pdf.growzerpart").apply { writeBytes(pdfBytes2) }
            val r2 = manager.publishCompletedDownload(
                sourceTempFile = pdfTemp2,
                fileName = "report.pdf",
                mimeType = "application/pdf",
                contentDisposition = null,
                sourceUrl = "https://example.com/report.pdf",
                expectedSizeBytes = pdfBytes2.size.toLong()
            )
            assertTrue(r2 is PublishResult.Success)
            r2 as PublishResult.Success
            assertEquals("report_1.pdf", r2.fileName)
            assertArrayEquals(pdfBytes, File(r1.finalUri).readBytes())
            assertArrayEquals(pdfBytes2, File(r2.finalUri).readBytes())

            // Media -> Media/, Picture -> Picture/, Unknown -> Other/
            val mp4Temp = File(stagingDir, "video.mp4.growzerpart").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val mp4Res = manager.publishCompletedDownload(mp4Temp, "video.mp4", "video/mp4", null, "https://example.com/video.mp4", 4L)
            assertTrue(mp4Res is PublishResult.Success)
            assertEquals(DownloadCategory.MEDIA, (mp4Res as PublishResult.Success).category)
            assertTrue(File(publicRoot, "Media/video.mp4").exists())

            val pngTemp = File(stagingDir, "photo.png.growzerpart").apply { writeBytes(byteArrayOf(5, 6, 7)) }
            val pngRes = manager.publishCompletedDownload(pngTemp, "photo.png", "image/png", null, "https://example.com/photo.png", 3L)
            assertTrue(pngRes is PublishResult.Success)
            assertEquals(DownloadCategory.PICTURE, (pngRes as PublishResult.Success).category)
            assertTrue(File(publicRoot, "Picture/photo.png").exists())

            val binTemp = File(stagingDir, "data.bin.growzerpart").apply { writeBytes(byteArrayOf(9, 9)) }
            val binRes = manager.publishCompletedDownload(binTemp, "data.bin", "application/octet-stream", null, "https://example.com/data.bin", 2L)
            assertTrue(binRes is PublishResult.Success)
            assertEquals(DownloadCategory.OTHER, (binRes as PublishResult.Success).category)
            assertTrue(File(publicRoot, "Other/data.bin").exists())

            // Missing temp file returns structured Failure
            val missingRes = manager.publishCompletedDownload(
                File(stagingDir, "missing.growzerpart"),
                "missing.zip",
                "application/zip",
                null,
                "https://example.com/missing.zip",
                10L
            )
            assertTrue(missingRes is PublishResult.Failure)
            assertEquals(StorageErrorCode.TEMP_FILE_MISSING, (missingRes as PublishResult.Failure).errorCode)
        }
    }

    @Test
    fun engineIntegration_stagesSeparatelyPublishesAndRecoversOnPublishFailure() = runBlocking {
        val payload = ByteArray(256 * 1024) { i -> ((i * 19 + 5) % 256).toByte() }
        val requestCount = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/archive.zip") { ex ->
            requestCount.incrementAndGet()
            ex.responseHeaders.add("Content-Type", "application/zip")
            ex.responseHeaders.add("Accept-Ranges", "bytes")
            if (ex.requestMethod.equals("HEAD", true)) {
                ex.responseHeaders.add("Content-Length", payload.size.toString())
                ex.sendResponseHeaders(200, -1)
                ex.close()
                return@createContext
            }
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                val spec = range.removePrefix("bytes=")
                val s = spec.substringBefore('-').toInt()
                val e = spec.substringAfter('-').toInt().coerceAtMost(payload.size - 1)
                val slice = payload.copyOfRange(s, e + 1)
                ex.responseHeaders.add("Content-Range", "bytes $s-$e/${payload.size}")
                ex.sendResponseHeaders(206, slice.size.toLong())
                ex.responseBody.write(slice)
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.write(payload)
            }
            ex.close()
        }
        server.start()

        val failPublish = AtomicBoolean(true)
        val backend = DirectFileStorageBackend(
            rootDirProvider = { publicRoot },
            displayPathProvider = { "Internal Storage/Growzer/Downloads/" }
        )
        val manager = DownloadStorageManager(context, customBackendOverride = backend)
        val persistence = SimpleInMemoryPersistence()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

        val engine = AdvancedDownloadEngine(
            downloadDirProvider = { stagingDir },
            persistence = persistence,
            scope = scope,
            clientProvider = { client },
            config = DownloadEngineConfig(minSegmentSizeBytes = 64 * 1024L, minSplitSizeBytes = 64 * 1024L),
            filePublisher = { tempFile, fileName, mime, disp, url, expected ->
                if (failPublish.get()) {
                    PublishResult.Failure(
                        reason = "Destination temporarily unavailable",
                        errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                        preservedTempPath = tempFile.absolutePath
                    )
                } else {
                    manager.publishCompletedDownload(tempFile, fileName, mime, disp, url, expected)
                }
            }
        )

        try {
            val url = "http://127.0.0.1:${server.address.port}/archive.zip"
            val id = engine.startDownload(
                DownloadRequestOptions(url = url, mimeType = "application/zip", preferredConnections = 4)
            )!!
            engine.awaitJobForTesting(id)?.join()

            // Publish failed -> temp file MUST be preserved and flagged isPendingPublish
            val failedMeta = persistence.getTaskMeta(id)!!
            assertEquals(DownloadEngineState.FAILED.name, failedMeta.engineState)
            assertTrue(failedMeta.isPendingPublish)
            assertTrue(File(failedMeta.tempFilePath).exists())
            assertFalse(File(publicRoot, "Archive/archive.zip").exists())

            val requestsBeforeRetry = requestCount.get()

            // Retry Save now succeeds WITHOUT hitting HTTP server again
            failPublish.set(false)
            val entity = persistence.summaries[id]!!
            engine.retryDownload(entity)

            var attempts = 0
            while (attempts < 50 && persistence.getTaskMeta(id)?.engineState != DownloadEngineState.COMPLETED.name) {
                kotlinx.coroutines.delay(50)
                attempts++
            }

            val doneMeta = persistence.getTaskMeta(id)!!
            assertEquals(DownloadEngineState.COMPLETED.name, doneMeta.engineState)
            assertFalse(doneMeta.isPendingPublish)
            assertEquals(DownloadCategory.ARCHIVE.id, doneMeta.category)
            assertEquals(requestsBeforeRetry, requestCount.get())
            assertArrayEquals(payload, File(doneMeta.destinationPath).readBytes())
            assertTrue(File(publicRoot, "Archive/archive.zip").exists())
            assertFalse(File(failedMeta.tempFilePath).exists())
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun migration_movesLegacyFilesSafelyHandlesDuplicatesAndRollsBackOnDbError() = runBlocking {
        val backend = DirectFileStorageBackend(
            rootDirProvider = { publicRoot },
            displayPathProvider = { "Internal Storage/Growzer/Downloads/" }
        )
        val manager = DownloadStorageManager(context, customBackendOverride = backend)

        val srcPdf = File(legacyAppDir, "mig_test_doc.pdf").apply { writeBytes("pdf-data".toByteArray()) }
        val srcMp3 = File(legacyAppDir, "mig_test_song.mp3").apply { writeBytes("mp3-data".toByteArray()) }
        val srcRollback = File(legacyAppDir, "mig_test_keep.jpg").apply { writeBytes("jpg-data".toByteArray()) }
        // Pre-create duplicate in Archive/
        File(publicRoot, "Archive").mkdirs()
        File(publicRoot, "Archive/mig_test_doc.pdf").writeBytes("existing-pdf".toByteArray())

        val downloads = listOf(
            DownloadEntity("d1", srcPdf.name, "https://e.com/doc.pdf", srcPdf.absolutePath, "application/pdf", srcPdf.length(), srcPdf.length(), DownloadEntity.STATUS_COMPLETED),
            DownloadEntity("d2", srcMp3.name, "https://e.com/song.mp3", srcMp3.absolutePath, "audio/mpeg", srcMp3.length(), srcMp3.length(), DownloadEntity.STATUS_COMPLETED),
            DownloadEntity("d3", srcRollback.name, "https://e.com/keep.jpg", srcRollback.absolutePath, "image/jpeg", srcRollback.length(), srcRollback.length(), DownloadEntity.STATUS_COMPLETED)
        )

        assertEquals(3, manager.countMigratableDownloads(downloads))

        val summary = manager.migrateCompletedDownloads(downloads) { entity, _ ->
            // Simulate DB update failure on d3 -> must roll back destination copy & preserve original
            entity.id != "d3"
        }

        assertEquals(3, summary.totalCandidates)
        assertEquals(2, summary.movedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(1, summary.renamedCount)

        // Originals deleted only for moved items
        assertFalse(srcPdf.exists())
        assertFalse(srcMp3.exists())
        assertTrue(srcRollback.exists())

        // Duplicate preserved, new file renamed
        assertEquals("existing-pdf", File(publicRoot, "Archive/mig_test_doc.pdf").readText())
        assertEquals("pdf-data", File(publicRoot, "Archive/mig_test_doc_1.pdf").readText())
        assertEquals("mp3-data", File(publicRoot, "Media/mig_test_song.mp3").readText())
        // Rollback removed copied file
        assertFalse(File(publicRoot, "Picture/mig_test_keep.jpg").exists())
    }

    @Test
    fun settingsStore_persistsDownloadStorageConfigAcrossUpdates() = runBlocking {
        val store = SettingsStore(context)
        val initial = store.downloadStorageConfigFlow.first()
        assertEquals(DownloadStorageMode.GROWZER_DEFAULT, initial.mode)

        store.updateDownloadStorageConfig {
            DownloadStorageConfig(
                mode = DownloadStorageMode.CUSTOM_SAF,
                customTreeUri = "content://com.android.externalstorage.documents/tree/primary%3AGrowzer",
                customTreeLabel = "Internal Storage/Growzer/"
            )
        }
        val savedCustom = store.downloadStorageConfigFlow.first()
        assertEquals(DownloadStorageMode.CUSTOM_SAF, savedCustom.mode)
        assertEquals("Internal Storage/Growzer/", savedCustom.customTreeLabel)
        assertNotNull(savedCustom.customTreeUri)

        store.updateDownloadStorageConfig { it.copy(mode = DownloadStorageMode.PUBLIC_DOWNLOADS) }
        assertEquals(DownloadStorageMode.PUBLIC_DOWNLOADS, store.downloadStorageConfigFlow.first().mode)

        // Restore default
        store.updateDownloadStorageConfig { DownloadStorageConfig(mode = DownloadStorageMode.GROWZER_DEFAULT) }
        assertEquals(DownloadStorageMode.GROWZER_DEFAULT, store.downloadStorageConfigFlow.first().mode)
    }

    @Test
    fun roomMigration4To5_preservesExistingDownloadsAndAddsColumns() {
        val dbFile = File(tempRoot, "migration_test.db")
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `downloads` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `fileName` TEXT NOT NULL,
                            `url` TEXT NOT NULL,
                            `localPath` TEXT NOT NULL,
                            `mimeType` TEXT NOT NULL,
                            `bytesDownloaded` INTEGER NOT NULL,
                            `totalBytes` INTEGER NOT NULL,
                            `status` TEXT NOT NULL,
                            `errorMessage` TEXT,
                            `createdAt` INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    GrowzerDatabase.MIGRATION_3_4.migrate(db)
                    db.execSQL(
                        "INSERT INTO `downloads` VALUES ('old1','legacy.pdf','https://example.com/legacy.pdf','/old/legacy.pdf','application/pdf',100,100,'COMPLETED',NULL,1000)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        GrowzerDatabase.MIGRATION_4_5.migrate(db)

        db.query("SELECT id, fileName, category, storageMode, displayPath FROM downloads WHERE id = 'old1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("old1", cursor.getString(0))
            assertEquals("legacy.pdf", cursor.getString(1))
            assertEquals("other", cursor.getString(2))
            assertEquals("APP_INTERNAL", cursor.getString(3))
            assertTrue(cursor.isNull(4))
        }
        db.query("PRAGMA table_info(download_tasks)").use { cursor ->
            val cols = mutableSetOf<String>()
            while (cursor.moveToNext()) cols.add(cursor.getString(1))
            assertTrue(cols.containsAll(listOf("category", "storageMode", "targetTreeUri", "publishError", "isPendingPublish")))
        }
        helper.close()
    }

    private class SimpleInMemoryPersistence : DownloadPersistenceAdapter {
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

        override suspend fun updateLocation(
            id: String,
            fileName: String,
            localPath: String,
            category: String,
            storageMode: String,
            displayPath: String?
        ) {
            summaries[id]?.let {
                summaries[id] = it.copy(
                    fileName = fileName,
                    localPath = localPath,
                    category = category,
                    storageMode = storageMode,
                    displayPath = displayPath,
                    errorMessage = null
                )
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
            this.segments[meta.downloadId] = segments
        }

        override suspend fun deleteMetadata(downloadId: String) {
            metas.remove(downloadId)
            segments.remove(downloadId)
        }
    }
}
