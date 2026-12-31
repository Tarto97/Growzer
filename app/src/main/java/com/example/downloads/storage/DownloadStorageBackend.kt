package com.example.downloads.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException

/**
 * Abstraction over Android storage publishing mechanisms (MediaStore, SAF, direct File).
 * Allows deterministic JVM unit tests without mocking ContentResolver internals.
 */
interface DownloadStorageBackend {
    fun publishFile(
        sourceTempFile: File,
        desiredFileName: String,
        mimeType: String,
        category: DownloadCategory,
        expectedSizeBytes: Long,
        config: DownloadStorageConfig
    ): PublishResult

    fun inspectDestination(config: DownloadStorageConfig): StorageDestinationInfo

    fun deletePublished(uriOrPath: String): Boolean

    fun exists(uriOrPath: String): Boolean
}

/**
 * Direct filesystem backend used for:
 * - API 24–28 legacy external storage (when permitted & writable)
 * - Safe app-scoped fallback storage
 * - Deterministic JVM unit tests
 */
class DirectFileStorageBackend(
    private val rootDirProvider: (DownloadStorageMode) -> File,
    private val displayPathProvider: (DownloadStorageMode) -> String,
    private val isFallback: Boolean = false,
    private val fallbackWarning: String? = null
) : DownloadStorageBackend {

    override fun publishFile(
        sourceTempFile: File,
        desiredFileName: String,
        mimeType: String,
        category: DownloadCategory,
        expectedSizeBytes: Long,
        config: DownloadStorageConfig
    ): PublishResult {
        if (!sourceTempFile.exists()) {
            return PublishResult.Failure(
                reason = StorageErrorCode.TEMP_FILE_MISSING.defaultMessage,
                errorCode = StorageErrorCode.TEMP_FILE_MISSING,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }
        val sourceSize = sourceTempFile.length()
        val verifySize = if (expectedSizeBytes > 0L) expectedSizeBytes else sourceSize
        if (sourceSize != verifySize) {
            return PublishResult.Failure(
                reason = "Temporary file size mismatch ($sourceSize != $verifySize bytes). Download preserved for retry.",
                errorCode = StorageErrorCode.WRITE_FAILED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val rootDir = rootDirProvider(config.mode)
        if (!rootDir.exists() && !rootDir.mkdirs()) {
            return PublishResult.Failure(
                reason = StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage,
                errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val categoryDir = File(rootDir, category.folderName)
        if (!categoryDir.exists() && !categoryDir.mkdirs()) {
            return PublishResult.Failure(
                reason = "Could not create category folder ${category.folderName}.",
                errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val statFree = runCatching { StatFs(categoryDir.absolutePath).availableBytes }.getOrDefault(0L)
        val freeSpace = if (statFree > 0L) statFree else runCatching { categoryDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (freeSpace > 0L && freeSpace < sourceSize) {
            return PublishResult.Failure(
                reason = StorageErrorCode.INSUFFICIENT_STORAGE.defaultMessage,
                errorCode = StorageErrorCode.INSUFFICIENT_STORAGE,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val safeDesired = DownloadFileCategorizer.safeDecodeAndSanitize(desiredFileName)
        val uniqueName = DownloadFileCategorizer.makeUniqueFileName(safeDesired) { candidate ->
            File(categoryDir, candidate).exists()
        }
        val targetFile = File(categoryDir, uniqueName)

        return try {
            sourceTempFile.inputStream().use { input ->
                targetFile.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (!targetFile.exists() || targetFile.length() != sourceSize) {
                runCatching { targetFile.delete() }
                PublishResult.Failure(
                    reason = "Final file verification failed after moving to ${category.folderName}/$uniqueName.",
                    errorCode = StorageErrorCode.WRITE_FAILED,
                    preservedTempPath = sourceTempFile.absolutePath
                )
            } else {
                val displayRoot = displayPathProvider(config.mode).trimEnd('/')
                PublishResult.Success(
                    finalUri = targetFile.absolutePath,
                    displayPath = "$displayRoot/${category.folderName}/$uniqueName",
                    fileName = uniqueName,
                    sizeBytes = targetFile.length(),
                    category = category,
                    storageMode = config.mode
                )
            }
        } catch (se: SecurityException) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            PublishResult.Failure(
                reason = se.message ?: StorageErrorCode.PERMISSION_DENIED.defaultMessage,
                errorCode = StorageErrorCode.PERMISSION_DENIED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        } catch (e: Exception) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            val code = if (e.message?.contains("ENOSPC", true) == true || e.message?.contains("No space", true) == true) {
                StorageErrorCode.INSUFFICIENT_STORAGE
            } else {
                StorageErrorCode.WRITE_FAILED
            }
            PublishResult.Failure(
                reason = e.message ?: code.defaultMessage,
                errorCode = code,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }
    }

    override fun inspectDestination(config: DownloadStorageConfig): StorageDestinationInfo {
        val rootDir = rootDirProvider(config.mode)
        val available = runCatching { rootDir.exists() || rootDir.mkdirs() }.getOrDefault(false) &&
            runCatching { rootDir.canWrite() }.getOrDefault(false)
        val stat = runCatching {
            val probe = if (rootDir.exists()) rootDir else rootDir.parentFile ?: rootDir
            StatFs(probe.absolutePath)
        }.getOrNull()
        val freeBytes = stat?.availableBytes?.takeIf { it > 0L }
            ?: runCatching { rootDir.usableSpace }.getOrNull()?.takeIf { it > 0L }
        val totalBytes = stat?.totalBytes?.takeIf { it > 0L }
            ?: runCatching { rootDir.totalSpace }.getOrNull()?.takeIf { it > 0L }
        return StorageDestinationInfo(
            mode = config.mode,
            displayPath = displayPathProvider(config.mode),
            isAvailable = available,
            isFallbackStorage = isFallback,
            warningMessage = if (!available) StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage else fallbackWarning,
            freeBytes = freeBytes,
            totalBytes = totalBytes
        )
    }

    override fun deletePublished(uriOrPath: String): Boolean =
        runCatching { File(uriOrPath).delete() }.getOrDefault(false)

    override fun exists(uriOrPath: String): Boolean =
        runCatching { File(uriOrPath).exists() }.getOrDefault(false)
}

/**
 * Android 10+ (API 29+) MediaStore.Downloads backend.
 * Publishes files into public shared folders visible in Android File Managers without
 * requiring MANAGE_EXTERNAL_STORAGE or legacy WRITE_EXTERNAL_STORAGE.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class MediaStoreDownloadsBackend(
    private val context: Context
) : DownloadStorageBackend {

    private fun relativeDirFor(mode: DownloadStorageMode, category: DownloadCategory): String {
        val base = when (mode) {
            DownloadStorageMode.GROWZER_DEFAULT -> "Download/Growzer/Downloads"
            DownloadStorageMode.PUBLIC_DOWNLOADS -> "Download"
            DownloadStorageMode.CUSTOM_SAF -> "Download/Growzer/Downloads"
        }
        return "$base/${category.folderName}/"
    }

    private fun displayDirFor(mode: DownloadStorageMode): String = when (mode) {
        DownloadStorageMode.GROWZER_DEFAULT -> StorageDestinationInfo.DEFAULT_SCOPED_DISPLAY_PATH
        DownloadStorageMode.PUBLIC_DOWNLOADS -> StorageDestinationInfo.PUBLIC_DOWNLOADS_DISPLAY_PATH
        DownloadStorageMode.CUSTOM_SAF -> StorageDestinationInfo.DEFAULT_SCOPED_DISPLAY_PATH
    }

    override fun publishFile(
        sourceTempFile: File,
        desiredFileName: String,
        mimeType: String,
        category: DownloadCategory,
        expectedSizeBytes: Long,
        config: DownloadStorageConfig
    ): PublishResult {
        if (!sourceTempFile.exists()) {
            return PublishResult.Failure(
                reason = StorageErrorCode.TEMP_FILE_MISSING.defaultMessage,
                errorCode = StorageErrorCode.TEMP_FILE_MISSING,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }
        val sourceSize = sourceTempFile.length()
        val verifySize = if (expectedSizeBytes > 0L) expectedSizeBytes else sourceSize
        if (sourceSize != verifySize) {
            return PublishResult.Failure(
                reason = "Temporary file size mismatch ($sourceSize != $verifySize bytes). Download preserved for retry.",
                errorCode = StorageErrorCode.WRITE_FAILED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val freeBytes = runCatching {
            StatFs(Environment.getExternalStorageDirectory().absolutePath).availableBytes
        }.getOrNull()
        if (freeBytes != null && freeBytes > 0L && freeBytes < sourceSize) {
            return PublishResult.Failure(
                reason = StorageErrorCode.INSUFFICIENT_STORAGE.defaultMessage,
                errorCode = StorageErrorCode.INSUFFICIENT_STORAGE,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val resolver = context.contentResolver
        val relativePath = relativeDirFor(config.mode, category)
        val safeDesired = DownloadFileCategorizer.safeDecodeAndSanitize(desiredFileName)
        val uniqueName = DownloadFileCategorizer.makeUniqueFileName(safeDesired) { candidate ->
            existsInMediaStore(resolver, relativePath, candidate)
        }
        val safeMime = mimeType.takeIf { it.isNotBlank() && it != "*/*" } ?: "application/octet-stream"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
            put(MediaStore.MediaColumns.MIME_TYPE, safeMime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        var insertedUri: Uri? = null
        return try {
            insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return PublishResult.Failure(
                    reason = StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage,
                    errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                    preservedTempPath = sourceTempFile.absolutePath
                )

            var writtenBytes = 0L
            val out = resolver.openOutputStream(insertedUri, "w")
                ?: throw IOException("Could not open MediaStore output stream")
            out.use { output ->
                sourceTempFile.inputStream().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        writtenBytes += read
                    }
                    output.flush()
                }
            }

            if (writtenBytes != sourceSize) {
                runCatching { resolver.delete(insertedUri, null, null) }
                return PublishResult.Failure(
                    reason = "Size verification failed while publishing ($writtenBytes != $sourceSize bytes).",
                    errorCode = StorageErrorCode.WRITE_FAILED,
                    preservedTempPath = sourceTempFile.absolutePath
                )
            }

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(insertedUri, finalizeValues, null, null)

            val confirmedName = queryDisplayName(resolver, insertedUri) ?: uniqueName
            val rootDisplay = displayDirFor(config.mode).trimEnd('/')
            PublishResult.Success(
                finalUri = insertedUri.toString(),
                displayPath = "$rootDisplay/${category.folderName}/$confirmedName",
                fileName = confirmedName,
                sizeBytes = writtenBytes,
                category = category,
                storageMode = config.mode
            )
        } catch (se: SecurityException) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            PublishResult.Failure(
                reason = se.message ?: StorageErrorCode.PERMISSION_DENIED.defaultMessage,
                errorCode = StorageErrorCode.PERMISSION_DENIED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        } catch (e: Exception) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            val code = if (e.message?.contains("ENOSPC", true) == true || e.message?.contains("No space", true) == true) {
                StorageErrorCode.INSUFFICIENT_STORAGE
            } else {
                StorageErrorCode.WRITE_FAILED
            }
            PublishResult.Failure(
                reason = e.message ?: code.defaultMessage,
                errorCode = code,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }
    }

    override fun inspectDestination(config: DownloadStorageConfig): StorageDestinationInfo {
        val stat = runCatching { StatFs(Environment.getExternalStorageDirectory().absolutePath) }.getOrNull()
        val note = if (config.mode == DownloadStorageMode.GROWZER_DEFAULT) {
            "Saved under public Download/Growzer/Downloads/ so files stay visible in File Manager without broad storage permissions."
        } else null
        return StorageDestinationInfo(
            mode = config.mode,
            displayPath = displayDirFor(config.mode),
            isAvailable = Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED,
            warningMessage = if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) {
                StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage
            } else note,
            freeBytes = stat?.availableBytes,
            totalBytes = stat?.totalBytes
        )
    }

    override fun deletePublished(uriOrPath: String): Boolean = runCatching {
        context.contentResolver.delete(Uri.parse(uriOrPath), null, null) > 0
    }.getOrDefault(false)

    override fun exists(uriOrPath: String): Boolean = runCatching {
        context.contentResolver.query(
            Uri.parse(uriOrPath),
            arrayOf(MediaStore.MediaColumns._ID),
            null,
            null,
            null
        )?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    private fun existsInMediaStore(resolver: ContentResolver, relativePath: String, displayName: String): Boolean {
        return runCatching {
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
            val args = arrayOf(relativePath, displayName)
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                args,
                null
            )?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

/**
 * Storage Access Framework (DocumentsContract) backend for user-selected custom directories,
 * including SD cards and custom folders under internal storage.
 * Never assumes content:// URIs map to filesystem paths.
 */
class SafTreeStorageBackend(
    private val context: Context
) : DownloadStorageBackend {

    override fun publishFile(
        sourceTempFile: File,
        desiredFileName: String,
        mimeType: String,
        category: DownloadCategory,
        expectedSizeBytes: Long,
        config: DownloadStorageConfig
    ): PublishResult {
        if (!sourceTempFile.exists()) {
            return PublishResult.Failure(
                reason = StorageErrorCode.TEMP_FILE_MISSING.defaultMessage,
                errorCode = StorageErrorCode.TEMP_FILE_MISSING,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }
        val sourceSize = sourceTempFile.length()
        val verifySize = if (expectedSizeBytes > 0L) expectedSizeBytes else sourceSize
        if (sourceSize != verifySize) {
            return PublishResult.Failure(
                reason = "Temporary file size mismatch ($sourceSize != $verifySize bytes). Download preserved for retry.",
                errorCode = StorageErrorCode.WRITE_FAILED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val treeUriString = config.customTreeUri
            ?: return PublishResult.Failure(
                reason = StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage,
                errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                preservedTempPath = sourceTempFile.absolutePath
            )
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull()
            ?: return PublishResult.Failure(
                reason = StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage,
                errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                preservedTempPath = sourceTempFile.absolutePath
            )

        if (!hasPersistedWritePermission(treeUri)) {
            return PublishResult.Failure(
                reason = StorageErrorCode.URI_PERMISSION_REVOKED.defaultMessage,
                errorCode = StorageErrorCode.URI_PERMISSION_REVOKED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val resolver = context.contentResolver
        val rootDocUri = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        }.getOrNull() ?: return PublishResult.Failure(
            reason = StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage,
            errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
            preservedTempPath = sourceTempFile.absolutePath
        )

        if (!documentExists(resolver, rootDocUri)) {
            val isRemovable = isLikelyRemovableTree(treeUri)
            val code = if (isRemovable) StorageErrorCode.SD_CARD_DISCONNECTED else StorageErrorCode.DIRECTORY_UNAVAILABLE
            return PublishResult.Failure(
                reason = code.defaultMessage,
                errorCode = code,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }

        val categoryDocUri = findOrCreateSubdirectory(resolver, treeUri, rootDocUri, category.folderName)
            ?: return PublishResult.Failure(
                reason = "Could not create '${category.folderName}' folder inside the selected location.",
                errorCode = StorageErrorCode.DIRECTORY_UNAVAILABLE,
                preservedTempPath = sourceTempFile.absolutePath
            )

        val existingNames = listChildNames(resolver, treeUri, categoryDocUri)
        val safeDesired = DownloadFileCategorizer.safeDecodeAndSanitize(desiredFileName)
        val uniqueName = DownloadFileCategorizer.makeUniqueFileName(safeDesired) { candidate ->
            existingNames.any { it.equals(candidate, ignoreCase = true) }
        }
        val safeMime = mimeType.takeIf { it.isNotBlank() && it != "*/*" } ?: "application/octet-stream"

        var createdDocUri: Uri? = null
        return try {
            createdDocUri = DocumentsContract.createDocument(resolver, categoryDocUri, safeMime, uniqueName)
                ?: return PublishResult.Failure(
                    reason = StorageErrorCode.WRITE_FAILED.defaultMessage,
                    errorCode = StorageErrorCode.WRITE_FAILED,
                    preservedTempPath = sourceTempFile.absolutePath
                )

            var writtenBytes = 0L
            val out = resolver.openOutputStream(createdDocUri, "w")
                ?: throw IOException("Could not open destination stream")
            out.use { output ->
                sourceTempFile.inputStream().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        writtenBytes += read
                    }
                    output.flush()
                }
            }

            if (writtenBytes != sourceSize) {
                runCatching { DocumentsContract.deleteDocument(resolver, createdDocUri) }
                return PublishResult.Failure(
                    reason = "Final file verification failed ($writtenBytes != $sourceSize bytes).",
                    errorCode = StorageErrorCode.WRITE_FAILED,
                    preservedTempPath = sourceTempFile.absolutePath
                )
            }

            val rootLabel = (config.customTreeLabel ?: formatTreeLabel(treeUri)).trimEnd('/')
            val actualName = queryDocDisplayName(resolver, createdDocUri) ?: uniqueName
            PublishResult.Success(
                finalUri = createdDocUri.toString(),
                displayPath = "$rootLabel/${category.folderName}/$actualName",
                fileName = actualName,
                sizeBytes = writtenBytes,
                category = category,
                storageMode = DownloadStorageMode.CUSTOM_SAF
            )
        } catch (se: SecurityException) {
            createdDocUri?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            PublishResult.Failure(
                reason = StorageErrorCode.URI_PERMISSION_REVOKED.defaultMessage,
                errorCode = StorageErrorCode.URI_PERMISSION_REVOKED,
                preservedTempPath = sourceTempFile.absolutePath
            )
        } catch (e: Exception) {
            createdDocUri?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            val code = if (e.message?.contains("ENOSPC", true) == true || e.message?.contains("No space", true) == true) {
                StorageErrorCode.INSUFFICIENT_STORAGE
            } else {
                StorageErrorCode.WRITE_FAILED
            }
            PublishResult.Failure(
                reason = e.message ?: code.defaultMessage,
                errorCode = code,
                preservedTempPath = sourceTempFile.absolutePath
            )
        }
    }

    override fun inspectDestination(config: DownloadStorageConfig): StorageDestinationInfo {
        val treeUriString = config.customTreeUri
        if (treeUriString.isNullOrBlank()) {
            return StorageDestinationInfo(
                mode = DownloadStorageMode.CUSTOM_SAF,
                displayPath = "No custom folder selected",
                isAvailable = false,
                warningMessage = "Select a folder using Change Location."
            )
        }
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull()
            ?: return StorageDestinationInfo(
                mode = DownloadStorageMode.CUSTOM_SAF,
                displayPath = "Invalid custom folder",
                customTreeUri = treeUriString,
                isAvailable = false,
                warningMessage = StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage
            )

        val label = config.customTreeLabel ?: formatTreeLabel(treeUri)
        if (!hasPersistedWritePermission(treeUri)) {
            return StorageDestinationInfo(
                mode = DownloadStorageMode.CUSTOM_SAF,
                displayPath = label,
                customTreeUri = treeUriString,
                customTreeLabel = label,
                isAvailable = false,
                warningMessage = StorageErrorCode.URI_PERMISSION_REVOKED.defaultMessage
            )
        }

        val rootDocUri = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        }.getOrNull()
        val ok = rootDocUri != null && documentExists(context.contentResolver, rootDocUri)
        val removable = isLikelyRemovableTree(treeUri)
        val warn = if (!ok) {
            if (removable) StorageErrorCode.SD_CARD_DISCONNECTED.defaultMessage else StorageErrorCode.DIRECTORY_UNAVAILABLE.defaultMessage
        } else null

        val freeBytes = runCatching {
            val rootUri = DocumentsContract.buildRootsUri(treeUri.authority)
            context.contentResolver.query(
                rootUri,
                arrayOf(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        }.getOrNull()

        return StorageDestinationInfo(
            mode = DownloadStorageMode.CUSTOM_SAF,
            displayPath = label,
            customTreeUri = treeUriString,
            customTreeLabel = label,
            isAvailable = ok,
            warningMessage = warn,
            freeBytes = freeBytes?.takeIf { it >= 0L }
        )
    }

    override fun deletePublished(uriOrPath: String): Boolean = runCatching {
        DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uriOrPath))
    }.getOrDefault(false)

    override fun exists(uriOrPath: String): Boolean = runCatching {
        documentExists(context.contentResolver, Uri.parse(uriOrPath))
    }.getOrDefault(false)

    fun hasPersistedWritePermission(treeUri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isWritePermission && perm.isReadPermission
        }

    private fun findOrCreateSubdirectory(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocUri: Uri,
        folderName: String
    ): Uri? {
        val existing = findChildDirectory(resolver, treeUri, parentDocUri, folderName)
        if (existing != null) return existing
        return runCatching {
            DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName
            )
        }.getOrNull()
    }

    private fun findChildDirectory(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocUri: Uri,
        folderName: String
    ): Uri? = runCatching {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null,
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name.equals(folderName, ignoreCase = true)) {
                    return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                }
            }
            null
        }
    }.getOrNull()

    private fun listChildNames(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocUri: Uri
    ): Set<String> = runCatching {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        buildSet {
            resolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.let { add(it) }
                }
            }
        }
    }.getOrDefault(emptySet())

    private fun documentExists(resolver: ContentResolver, docUri: Uri): Boolean = runCatching {
        resolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null,
            null,
            null
        )?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    private fun queryDocDisplayName(resolver: ContentResolver, uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun isLikelyRemovableTree(treeUri: Uri): Boolean {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrDefault("")
        val volume = docId.substringBefore(':')
        return volume.isNotEmpty() && !volume.equals("primary", ignoreCase = true) && !volume.equals("home", ignoreCase = true)
    }

    companion object {
        fun formatTreeLabel(treeUri: Uri): String {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
            if (docId.isBlank()) return treeUri.lastPathSegment ?: "Custom Folder"
            val parts = docId.split(':', limit = 2)
            val volume = parts.getOrNull(0).orEmpty()
            val subPath = parts.getOrNull(1).orEmpty().trim('/')
            val rootLabel = when {
                volume.equals("primary", ignoreCase = true) -> "Internal Storage"
                volume.equals("home", ignoreCase = true) -> "Documents"
                volume.isNotBlank() -> "SD Card ($volume)"
                else -> "Storage"
            }
            return if (subPath.isBlank()) "$rootLabel/" else "$rootLabel/$subPath/"
        }
    }
}
