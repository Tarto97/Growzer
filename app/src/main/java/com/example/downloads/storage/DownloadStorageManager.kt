package com.example.downloads.storage

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.example.data.DownloadEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Central manager for Growzer's configurable download destinations, automatic category
 * directory management, staging isolation, verification-before-publish, and user-initiated
 * migration of legacy app-scoped downloads.
 */
class DownloadStorageManager(
    private val context: Context,
    private val customBackendOverride: DownloadStorageBackend? = null
) {

    @Volatile
    var currentConfig: DownloadStorageConfig = DownloadStorageConfig()
        private set

    fun updateConfig(config: DownloadStorageConfig) {
        currentConfig = config
    }

    /**
     * Staging directory is strictly app-scoped and isolated from final categorized folders
     * so incomplete `.growzerpart` files are never exposed as finished downloads.
     */
    fun stagingDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        val staging = File(base, ".growzer_staging")
        if (!staging.exists()) staging.mkdirs()
        return staging
    }

    /**
     * Returns legacy app-scoped download folders that may contain previously completed files
     * eligible for user-authorized migration.
     */
    fun legacyAppDownloadDirs(): List<File> = buildList {
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { add(it) }
        add(File(context.filesDir, "downloads"))
    }

    fun isLegacyAppPath(path: String): Boolean {
        if (path.startsWith("content://", ignoreCase = true)) return false
        val file = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        val stagingCanonical = runCatching { stagingDir().canonicalPath }.getOrNull()
        if (stagingCanonical != null && isUnder(file, stagingCanonical)) return false
        return legacyAppDownloadDirs().any { dir ->
            val dirPath = runCatching { dir.canonicalPath }.getOrNull()
            isUnder(file, dirPath)
        }
    }

    fun countMigratableDownloads(downloads: List<DownloadEntity>): Int {
        return downloads.count { dl ->
            dl.status == DownloadEntity.STATUS_COMPLETED &&
                isLegacyAppPath(dl.localPath) &&
                runCatching { File(dl.localPath).exists() }.getOrDefault(false)
        }
    }

    /**
     * Resolves the backend matching the active storage mode without requiring
     * MANAGE_EXTERNAL_STORAGE.
     */
    fun resolveBackend(config: DownloadStorageConfig = currentConfig): DownloadStorageBackend {
        customBackendOverride?.let { return it }

        return when (config.mode) {
            DownloadStorageMode.CUSTOM_SAF -> SafTreeStorageBackend(context)
            DownloadStorageMode.PUBLIC_DOWNLOADS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStoreDownloadsBackend(context)
                } else {
                    legacyDirectOrFallbackBackend(config.mode)
                }
            }
            DownloadStorageMode.GROWZER_DEFAULT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStoreDownloadsBackend(context)
                } else {
                    legacyDirectOrFallbackBackend(config.mode)
                }
            }
        }
    }

    private fun legacyDirectOrFallbackBackend(mode: DownloadStorageMode): DownloadStorageBackend {
        val hasLegacyWrite = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        val mounted = Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED
        if (mounted && hasLegacyWrite) {
            val targetRoot = when (mode) {
                DownloadStorageMode.GROWZER_DEFAULT -> File(
                    Environment.getExternalStorageDirectory(),
                    "Growzer/Downloads"
                )
                DownloadStorageMode.PUBLIC_DOWNLOADS -> Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
                DownloadStorageMode.CUSTOM_SAF -> File(
                    Environment.getExternalStorageDirectory(),
                    "Growzer/Downloads"
                )
            }
            val display = when (mode) {
                DownloadStorageMode.GROWZER_DEFAULT -> StorageDestinationInfo.DEFAULT_LEGACY_DISPLAY_PATH
                DownloadStorageMode.PUBLIC_DOWNLOADS -> StorageDestinationInfo.PUBLIC_DOWNLOADS_DISPLAY_PATH
                DownloadStorageMode.CUSTOM_SAF -> StorageDestinationInfo.DEFAULT_LEGACY_DISPLAY_PATH
            }
            if (targetRoot.exists() || targetRoot.mkdirs()) {
                return DirectFileStorageBackend(
                    rootDirProvider = { targetRoot },
                    displayPathProvider = { display }
                )
            }
        }
        // Safe app-scoped fallback when legacy storage permission is unavailable on API 24–28
        val fallbackRoot = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "downloads"),
            "Growzer/Downloads"
        )
        return DirectFileStorageBackend(
            rootDirProvider = { fallbackRoot },
            displayPathProvider = { "App Storage/Growzer/Downloads/" },
            isFallback = true,
            fallbackWarning = "Using app storage because public storage permission is not granted. Select a Custom Directory (SAF) to save elsewhere."
        )
    }

    /**
     * Classifies and publishes a verified temporary file into the selected storage destination's
     * category subfolder. Never deletes [sourceTempFile] unless publish & size verification succeed.
     */
    suspend fun publishCompletedDownload(
        sourceTempFile: File,
        fileName: String,
        mimeType: String?,
        contentDisposition: String?,
        sourceUrl: String,
        expectedSizeBytes: Long,
        configOverride: DownloadStorageConfig? = null,
        deleteTempOnSuccess: Boolean = true
    ): PublishResult = withContext(Dispatchers.IO) {
        val activeConfig = configOverride ?: currentConfig
        val resolvedName = DownloadFileCategorizer.safeDecodeAndSanitize(fileName)
        val category = DownloadFileCategorizer.classify(
            fileName = resolvedName,
            mimeType = mimeType,
            contentDisposition = contentDisposition,
            url = sourceUrl
        )
        val effectiveMime = DownloadFileCategorizer.normalizeMime(mimeType)
            ?: "application/octet-stream"

        val backend = resolveBackend(activeConfig)
        val result = backend.publishFile(
            sourceTempFile = sourceTempFile,
            desiredFileName = resolvedName,
            mimeType = effectiveMime,
            category = category,
            expectedSizeBytes = expectedSizeBytes,
            config = activeConfig
        )
        if (result is PublishResult.Success && deleteTempOnSuccess) {
            runCatching { sourceTempFile.delete() }
        }
        result
    }

    suspend fun inspectDestination(
        downloads: List<DownloadEntity> = emptyList(),
        configOverride: DownloadStorageConfig? = null
    ): StorageDestinationInfo = withContext(Dispatchers.IO) {
        val cfg = configOverride ?: currentConfig
        val base = resolveBackend(cfg).inspectDestination(cfg)
        base.copy(legacyMigratableCount = countMigratableDownloads(downloads))
    }

    /**
     * Persists read/write permissions for a user-selected SAF tree URI.
     */
    fun takePersistableTreePermission(treeUri: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun formatTreeLabel(treeUri: Uri): String = SafTreeStorageBackend.formatTreeLabel(treeUri)

    fun deleteStoredFile(uriOrPath: String): Boolean {
        if (uriOrPath.isBlank()) return false
        return if (uriOrPath.startsWith("content://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(uriOrPath) }.getOrNull() ?: return false
            val isMediaStore = uri.authority == "media"
            if (isMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStoreDownloadsBackend(context).deletePublished(uriOrPath)
            } else {
                SafTreeStorageBackend(context).deletePublished(uriOrPath)
            }
        } else {
            runCatching { File(uriOrPath).delete() }.getOrDefault(false)
        }
    }

    fun storedFileExists(uriOrPath: String): Boolean {
        if (uriOrPath.isBlank()) return false
        return if (uriOrPath.startsWith("content://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(uriOrPath) }.getOrNull() ?: return false
            val isMediaStore = uri.authority == "media"
            if (isMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStoreDownloadsBackend(context).exists(uriOrPath)
            } else {
                SafTreeStorageBackend(context).exists(uriOrPath)
            }
        } else {
            runCatching { File(uriOrPath).exists() }.getOrDefault(false)
        }
    }

    /**
     * Creates an intent to open the currently selected download folder in Android File Manager.
     */
    fun openDownloadDirectory(): Boolean {
        val cfg = currentConfig
        if (cfg.mode == DownloadStorageMode.CUSTOM_SAF && !cfg.customTreeUri.isNullOrBlank()) {
            val treeUri = runCatching { Uri.parse(cfg.customTreeUri) }.getOrNull()
            if (treeUri != null) {
                val docUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri)
                    )
                }.getOrDefault(treeUri)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(intent) }.isSuccess) return true
            }
        }
        val downloadsIntent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(downloadsIntent) }.isSuccess
    }

    /**
     * Optional, user-authorized migration of completed downloads from Growzer's old
     * app-specific directories into the currently configured storage destination.
     *
     * Safety guarantees:
     * - Never deletes original file until destination copy & size verification succeed AND DB callback succeeds.
     * - Never silently overwrites an existing file (auto-renames duplicate with `_1`, `_2`, ...).
     * - Reports per-item outcomes and failures accurately.
     */
    suspend fun migrateCompletedDownloads(
        downloads: List<DownloadEntity>,
        targetConfig: DownloadStorageConfig = currentConfig,
        onMigratedItem: suspend (entity: DownloadEntity, result: PublishResult.Success) -> Boolean
    ): MigrationSummary = withContext(Dispatchers.IO) {
        val candidates = downloads.filter {
            it.status == DownloadEntity.STATUS_COMPLETED && isLegacyAppPath(it.localPath)
        }
        var moved = 0
        var skipped = 0
        var failed = 0
        var renamed = 0
        val errors = mutableListOf<String>()
        val items = mutableListOf<MigrationItemResult>()

        for (dl in candidates) {
            val source = File(dl.localPath)
            if (!source.exists() || !source.canRead()) {
                skipped++
                items.add(
                    MigrationItemResult(
                        downloadId = dl.id,
                        fileName = dl.fileName,
                        status = MigrationItemResult.Status.SKIPPED_MISSING,
                        error = "Original file not found"
                    )
                )
                continue
            }

            val result = publishCompletedDownload(
                sourceTempFile = source,
                fileName = dl.fileName,
                mimeType = dl.mimeType,
                contentDisposition = null,
                sourceUrl = dl.url,
                expectedSizeBytes = source.length(),
                configOverride = targetConfig,
                deleteTempOnSuccess = false // keep original until DB update confirms!
            )
            when (result) {
                is PublishResult.Success -> {
                    val dbOk = runCatching { onMigratedItem(dl, result) }.getOrDefault(false)
                    if (dbOk) {
                        runCatching { source.delete() }
                        moved++
                        if (!result.fileName.equals(dl.fileName, ignoreCase = false)) {
                            renamed++
                        }
                        items.add(
                            MigrationItemResult(
                                downloadId = dl.id,
                                fileName = result.fileName,
                                status = MigrationItemResult.Status.MOVED,
                                newPath = result.finalUri,
                                displayPath = result.displayPath,
                                category = result.category
                            )
                        )
                    } else {
                        // Roll back new copy so we don't leave duplicates if DB update failed
                        deleteStoredFile(result.finalUri)
                        failed++
                        val msg = "Database update failed for ${dl.fileName}; original preserved."
                        errors.add(msg)
                        items.add(
                            MigrationItemResult(
                                downloadId = dl.id,
                                fileName = dl.fileName,
                                status = MigrationItemResult.Status.FAILED,
                                error = msg
                            )
                        )
                    }
                }
                is PublishResult.Failure -> {
                    failed++
                    val msg = "${dl.fileName}: ${result.reason}"
                    errors.add(msg)
                    items.add(
                        MigrationItemResult(
                            downloadId = dl.id,
                            fileName = dl.fileName,
                            status = MigrationItemResult.Status.FAILED,
                            error = result.reason
                        )
                    )
                }
            }
        }

        MigrationSummary(
            totalCandidates = candidates.size,
            movedCount = moved,
            skippedCount = skipped,
            failedCount = failed,
            renamedCount = renamed,
            errors = errors,
            items = items
        )
    }

    private fun isUnder(target: File, baseDirPath: String?): Boolean {
        if (baseDirPath.isNullOrBlank()) return false
        val targetPath = runCatching { target.canonicalPath }.getOrDefault(target.path)
        val normalizedBase = baseDirPath.trimEnd(File.separatorChar)
        return targetPath == normalizedBase || targetPath.startsWith(normalizedBase + File.separatorChar)
    }
}
