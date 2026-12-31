package com.example.localfile

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Safely validates and resolves local file:// and content:// URIs while preventing
 * path traversal, null-byte injection, and unauthorized reads of Growzer's private
 * internal data directories (except Growzer's own Downloads and saved_pages folders).
 */
class LocalFileResolver(private val context: Context) {

    fun resolve(rawUriString: String, sourceHint: LocalFileSourceType? = null): LocalFileAccessResult {
        val trimmed = rawUriString.trim()
        if (trimmed.isEmpty()) {
            return LocalFileAccessResult.NotFound(rawUriString, "Empty file URI")
        }

        // Reject raw or percent-encoded null bytes early
        if (trimmed.contains('\u0000') || trimmed.contains("%00", ignoreCase = true)) {
            return LocalFileAccessResult.Denied(rawUriString, "Invalid characters in path")
        }

        return when {
            trimmed.startsWith("content://", ignoreCase = true) ->
                resolveContentUri(trimmed, sourceHint ?: LocalFileSourceType.CONTENT_URI)
            trimmed.startsWith("file://", ignoreCase = true) || trimmed.startsWith("file:/", ignoreCase = true) ->
                resolveFileUri(trimmed)
            else -> LocalFileAccessResult.Unsupported(trimmed, "application/octet-stream", "Unsupported URI scheme")
        }
    }

    private fun resolveFileUri(uriString: String): LocalFileAccessResult {
        val parsed = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return LocalFileAccessResult.NotFound(uriString, "Malformed file URI")
        val rawPath = parsed.encodedPath ?: parsed.path
            ?: return LocalFileAccessResult.NotFound(uriString, "Missing file path")

        // Decode safely (preserve '+' literally as RFC 3986 path character, not space)
        val decodedPath = try {
            URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            parsed.path ?: rawPath
        }

        if (hasPathTraversal(rawPath) || hasPathTraversal(decodedPath)) {
            return LocalFileAccessResult.Denied(uriString, "Path traversal sequences are not allowed")
        }

        val file = File(decodedPath)
        val canonical = try {
            file.canonicalFile
        } catch (_: Exception) {
            return LocalFileAccessResult.Denied(uriString, "Could not resolve canonical file path")
        }

        // Block private app data directories (databases, shared_prefs, userscripts, datastore, etc.)
        val isAppAllowed = isInsideAllowedAppDir(canonical)
        if (isInsidePrivateAppRoot(canonical) && !isAppAllowed) {
            return LocalFileAccessResult.Denied(uriString, "Access to private application storage is blocked")
        }

        if (isKernelPseudoFs(canonical)) {
            return LocalFileAccessResult.Denied(uriString, "Access to system pseudo-filesystems is blocked")
        }

        if (!canonical.exists()) {
            return LocalFileAccessResult.NotFound(uriString, "File does not exist or was moved: ${canonical.name}")
        }
        if (canonical.isDirectory) {
            return LocalFileAccessResult.Unsupported(uriString, "inode/directory", "Directory listing is not supported; open a specific file")
        }
        if (!canonical.canRead()) {
            return LocalFileAccessResult.Denied(
                uriString,
                "Growzer does not currently have permission to access this file. Select the file again to authorize access."
            )
        }

        val mime = MimeTypeResolver.resolveMimeType(canonical.name)
        val category = MimeTypeResolver.resolveCategory(mime, canonical.name)
        if (category == LocalFileCategory.UNSUPPORTED) {
            return LocalFileAccessResult.Unsupported(
                uriString = uriString,
                mimeType = mime,
                reason = "Unsupported format ($mime). You can open it with an external app."
            )
        }

        return LocalFileAccessResult.Ready(
            LocalFileEntry(
                uriString = canonical.toURI().toString(),
                displayName = canonical.name,
                mimeType = mime,
                category = category,
                sizeBytes = canonical.length(),
                sourceType = LocalFileSourceType.FILE_URI,
                canonicalPath = canonical.absolutePath,
                lastModified = canonical.lastModified(),
                isAppOwnedSafeFile = isAppAllowed
            )
        )
    }

    private fun resolveContentUri(uriString: String, sourceType: LocalFileSourceType): LocalFileAccessResult {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return LocalFileAccessResult.NotFound(uriString, "Malformed content URI")
        return try {
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "local_file"
            var sizeBytes = -1L
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx) ?: displayName
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
            val resolverMime = context.contentResolver.getType(uri)
            val mime = MimeTypeResolver.resolveMimeType(displayName, resolverMime)
            val category = MimeTypeResolver.resolveCategory(mime, displayName)
            if (category == LocalFileCategory.UNSUPPORTED) {
                return LocalFileAccessResult.Unsupported(
                    uriString = uriString,
                    mimeType = mime,
                    reason = "Unsupported format ($mime). You can open it with an external app."
                )
            }
            // Verify read access safely; some virtual/cloud document providers lack seekable PFDs
            val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (pfd != null) {
                pfd.use {
                    if (sizeBytes < 0L && it.statSize >= 0L) {
                        sizeBytes = it.statSize
                    }
                }
            } else {
                val streamOk = context.contentResolver.openInputStream(uri)?.use { true } ?: false
                if (!streamOk) {
                    return LocalFileAccessResult.NotFound(uriString, "Could not open selected document. It may have been moved or deleted.")
                }
            }
            LocalFileAccessResult.Ready(
                LocalFileEntry(
                    uriString = uriString,
                    displayName = displayName,
                    mimeType = mime,
                    category = category,
                    sizeBytes = sizeBytes.coerceAtLeast(0L),
                    sourceType = sourceType,
                    canonicalPath = null,
                    lastModified = 0L,
                    isAppOwnedSafeFile = false
                )
            )
        } catch (_: SecurityException) {
            LocalFileAccessResult.Denied(
                uriString,
                "Growzer does not currently have permission to access this file. Select the file again to authorize access."
            )
        } catch (_: java.io.FileNotFoundException) {
            LocalFileAccessResult.NotFound(uriString, "This file could not be found. It may have been deleted or moved.")
        } catch (e: Exception) {
            LocalFileAccessResult.Denied(
                uriString,
                e.message ?: "Growzer does not currently have permission to access this file. Select the file again to authorize access."
            )
        }
    }

    private fun isInsidePrivateAppRoot(canonicalFile: File): Boolean {
        val dataDir = runCatching { context.applicationInfo.dataDir?.let { File(it).canonicalPath } }.getOrNull()
        val filesDir = runCatching { context.filesDir.canonicalPath }.getOrNull()
        val cacheDir = runCatching { context.cacheDir.canonicalPath }.getOrNull()
        return isUnder(canonicalFile, dataDir) || isUnder(canonicalFile, filesDir) || isUnder(canonicalFile, cacheDir)
    }

    private fun isInsideAllowedAppDir(canonicalFile: File): Boolean {
        val downloadsDir = runCatching {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.canonicalPath
        }.getOrNull()
        val internalDownloadsDir = runCatching {
            File(context.filesDir, "downloads").canonicalPath
        }.getOrNull()
        val savedPagesDir = runCatching {
            File(context.filesDir, "saved_pages").canonicalPath
        }.getOrNull()
        return isUnder(canonicalFile, downloadsDir) ||
            isUnder(canonicalFile, internalDownloadsDir) ||
            isUnder(canonicalFile, savedPagesDir)
    }

    private fun isKernelPseudoFs(canonicalFile: File): Boolean {
        val path = canonicalFile.path
        return path == "/proc" || path.startsWith("/proc/") ||
            path == "/sys" || path.startsWith("/sys/") ||
            path == "/dev" || path.startsWith("/dev/")
    }

    private fun isUnder(target: File, baseDirPath: String?): Boolean {
        if (baseDirPath.isNullOrBlank()) return false
        val targetPath = target.path
        val normalizedBase = baseDirPath.trimEnd(File.separatorChar)
        return targetPath == normalizedBase || targetPath.startsWith(normalizedBase + File.separatorChar)
    }

    companion object {
        fun hasPathTraversal(path: String): Boolean {
            if (path.contains("\\")) return true
            val normalized = path.lowercase()
            if (normalized.contains("%2e%2e") ||
                normalized.contains("%252e") ||
                normalized.contains("%2e.") ||
                normalized.contains(".%2e")
            ) return true
            if (path.contains("..")) {
                val segments = path.replace('\\', '/').split('/')
                if (segments.any { it == ".." }) return true
            }
            return false
        }
    }
}
