package com.example.downloads.storage

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Deterministic multi-signal download classifier and filename sanitizer.
 *
 * Classification priority:
 * 1. Explicit non-generic MIME type (header / server content type)
 * 2. File extension from decoded Content-Disposition filename or final filename / URL
 * 3. Ambiguity check: conflicting strong MIME vs strong extension falls back to OTHER
 * 4. Safe fallback to OTHER for unknown or extensionless binary files
 */
object DownloadFileCategorizer {

    private val GENERIC_MIME_TYPES = setOf(
        "application/octet-stream",
        "binary/octet-stream",
        "application/force-download",
        "application/download",
        "application/x-download",
        "application/unknown",
        "unknown/unknown",
        "*/*"
    )

    private val ARCHIVE_EXTENSIONS = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "odt", "ods", "odp", "txt", "rtf", "csv", "md", "log",
        "json", "xml", "yaml", "yml", "epub", "mobi", "azw3",
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst",
        "cab", "iso", "dmg"
    )

    private val MEDIA_EXTENSIONS = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "3gp", "3g2", "flv", "wmv",
        "m4v", "ts", "mpg", "mpeg", "ogv",
        "mp3", "aac", "flac", "wav", "ogg", "oga", "opus", "m4a", "wma",
        "alac", "aiff", "amr", "mid", "midi"
    )

    private val PICTURE_EXTENSIONS = setOf(
        "jpg", "jpeg", "jpe", "png", "webp", "gif", "bmp", "svg",
        "tiff", "tif", "ico", "avif", "heic", "heif", "jxl", "raw", "dng"
    )

    private val ARCHIVE_MIME_EXACT = setOf(
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.oasis.opendocument.text",
        "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation",
        "application/rtf",
        "application/epub+zip",
        "application/zip",
        "application/x-zip-compressed",
        "application/x-rar-compressed",
        "application/vnd.rar",
        "application/x-7z-compressed",
        "application/x-tar",
        "application/gzip",
        "application/x-gzip",
        "application/x-bzip2",
        "application/x-xz",
        "application/zstd",
        "application/x-zstd",
        "application/x-iso9660-image",
        "application/x-apple-diskimage",
        "application/json",
        "application/xml",
        "application/csv"
    )

    private val NON_ARCHIVE_TEXT_MIMES = setOf(
        "text/html",
        "text/css",
        "text/javascript",
        "application/javascript"
    )

    /**
     * Classifies a downloaded file using MIME type, Content-Disposition filename,
     * resolved filename/extension, and server-provided Content-Type.
     */
    fun classify(
        fileName: String? = null,
        mimeType: String? = null,
        contentDisposition: String? = null,
        serverContentType: String? = null,
        url: String? = null
    ): DownloadCategory {
        val dispositionName = extractDispositionFileName(contentDisposition)
        val urlName = url?.let { extractPathSegment(it) }

        val effectiveName = listOfNotNull(dispositionName, fileName, urlName)
            .firstOrNull { it.isNotBlank() }
            ?.let { safeDecodeAndSanitize(it) }
            .orEmpty()

        val extCategory = classifyByExtension(extractExtension(effectiveName))
            ?: if (dispositionName != null && fileName != null) {
                classifyByExtension(extractExtension(safeDecodeAndSanitize(fileName)))
            } else null

        val mimeCategory = classifyByMime(mimeType)
            ?: classifyByMime(serverContentType)

        return when {
            mimeCategory != null && extCategory != null -> {
                if (mimeCategory == extCategory) mimeCategory else DownloadCategory.OTHER
            }
            mimeCategory != null -> mimeCategory
            extCategory != null -> extCategory
            else -> DownloadCategory.OTHER
        }
    }

    fun classifyByMime(rawMime: String?): DownloadCategory? {
        val clean = normalizeMime(rawMime) ?: return null
        if (clean in GENERIC_MIME_TYPES) return null
        if (clean in NON_ARCHIVE_TEXT_MIMES) return DownloadCategory.OTHER

        return when {
            clean.startsWith("video/") || clean.startsWith("audio/") -> DownloadCategory.MEDIA
            clean.startsWith("image/") -> DownloadCategory.PICTURE
            clean in ARCHIVE_MIME_EXACT -> DownloadCategory.ARCHIVE
            clean.startsWith("text/") -> DownloadCategory.ARCHIVE
            clean.contains("zip") ||
                clean.contains("rar") ||
                clean.contains("7z") ||
                clean.contains("tar") ||
                clean.contains("gzip") ||
                clean.contains("bzip2") ||
                clean.contains("compress") ||
                clean.contains("pdf") ||
                clean.contains("epub") ||
                clean.contains("wordprocessingml") ||
                clean.contains("spreadsheetml") ||
                clean.contains("presentationml") -> DownloadCategory.ARCHIVE
            else -> null
        }
    }

    fun classifyByExtension(extension: String?): DownloadCategory? {
        val ext = extension?.trim()?.lowercase(Locale.US)?.trimStart('.') ?: return null
        if (ext.isEmpty()) return null
        return when {
            ext in ARCHIVE_EXTENSIONS -> DownloadCategory.ARCHIVE
            ext in MEDIA_EXTENSIONS -> DownloadCategory.MEDIA
            ext in PICTURE_EXTENSIONS -> DownloadCategory.PICTURE
            else -> null
        }
    }

    fun normalizeMime(rawMime: String?): String? {
        val clean = rawMime
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.US)
            ?.takeIf { it.isNotBlank() }
        return clean
    }

    fun extractExtension(fileName: String?): String {
        val name = fileName?.trim().orEmpty()
        if (name.isEmpty()) return ""
        val lastDot = name.lastIndexOf('.')
        if (lastDot <= 0 || lastDot == name.length - 1) return ""
        val ext = name.substring(lastDot + 1).lowercase(Locale.US)
        return if (ext.length in 1..12 && ext.all { it.isLetterOrDigit() }) ext else ""
    }

    /**
     * Resolves a safe, human-readable filename from Content-Disposition, URL, and MIME type.
     * Handles RFC 5987 UTF-8 encoding, URL percent-encoding, spaces, Unicode, and missing extensions.
     */
    fun extractSafeFileName(
        url: String,
        contentDisposition: String? = null,
        mimeType: String? = null,
        fallbackPrefix: String = "growzer_download"
    ): String {
        extractDispositionFileName(contentDisposition)?.let { raw ->
            val sanitized = safeDecodeAndSanitize(raw)
            if (sanitized.isNotBlank() && sanitized != "download.bin") {
                return appendMissingExtensionIfKnown(sanitized, mimeType)
            }
        }

        val segment = extractPathSegment(url)
        if (!segment.isNullOrBlank()) {
            val sanitized = safeDecodeAndSanitize(segment)
            if (sanitized.isNotBlank() && sanitized != "download.bin") {
                return appendMissingExtensionIfKnown(sanitized, mimeType)
            }
        }

        val ext = extensionForMime(mimeType)
        return "${fallbackPrefix}_${System.currentTimeMillis()}$ext"
    }

    fun extractDispositionFileName(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null

        // Prefer RFC 5987 extended filename*=UTF-8''...
        val rfc5987 = Regex("""filename\*\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(contentDisposition)?.groupValues?.getOrNull(1)?.trim()
        if (!rfc5987.isNullOrBlank()) {
            val stripped = rfc5987.trim('"', '\'')
            val encodedPart = if (stripped.contains("''")) stripped.substringAfter("''") else stripped
            val decoded = percentDecodeUtf8(encodedPart)
            if (decoded.isNotBlank()) return decoded
        }

        val standard = Regex("""filename\s*=\s*(?:"([^"]*)"|'([^']*)'|([^;\r\n]+))""", RegexOption.IGNORE_CASE)
            .find(contentDisposition)
        val raw = standard?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
        return raw?.takeIf { it.isNotBlank() }?.let { percentDecodeUtf8(it) }
    }

    fun safeDecodeAndSanitize(rawName: String): String {
        val decoded = percentDecodeUtf8(rawName)
        // Extract only the leaf filename if any path separators sneaked in
        val leaf = decoded
            .replace('\\', '/')
            .substringAfterLast('/')
        val cleaned = leaf
            .replace(Regex("""[\u0000-\u001F\u007F\\/:*?"<>|]"""), "_")
            .replace("..", "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimStart('.')
            .trimEnd('.', ' ')
        return if (cleaned.isBlank()) {
            "download.bin"
        } else if (cleaned.length > 140) {
            val ext = extractExtension(cleaned)
            if (ext.isNotEmpty()) {
                val maxBase = (140 - ext.length - 1).coerceAtLeast(1)
                "${cleaned.substringBeforeLast('.').take(maxBase)}.$ext"
            } else {
                cleaned.take(140)
            }
        } else {
            cleaned
        }
    }

    fun makeUniqueFileName(desiredName: String, exists: (String) -> Boolean): String {
        val safe = safeDecodeAndSanitize(desiredName)
        if (!exists(safe)) return safe
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var index = 1
        while (index < 10_000) {
            val candidate = "${base}_$index$ext"
            if (!exists(candidate)) return candidate
            index++
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    fun extensionForMime(rawMime: String?): String {
        val clean = normalizeMime(rawMime) ?: return ".bin"
        return when (clean) {
            "application/pdf" -> ".pdf"
            "application/zip", "application/x-zip-compressed" -> ".zip"
            "application/x-rar-compressed", "application/vnd.rar" -> ".rar"
            "application/x-7z-compressed" -> ".7z"
            "application/x-tar" -> ".tar"
            "application/gzip", "application/x-gzip" -> ".gz"
            "application/epub+zip" -> ".epub"
            "application/rtf" -> ".rtf"
            "application/json" -> ".json"
            "application/xml", "text/xml" -> ".xml"
            "text/plain" -> ".txt"
            "text/csv", "application/csv" -> ".csv"
            "video/mp4" -> ".mp4"
            "video/x-matroska" -> ".mkv"
            "video/webm" -> ".webm"
            "video/quicktime" -> ".mov"
            "video/x-msvideo" -> ".avi"
            "video/3gpp" -> ".3gp"
            "audio/mpeg" -> ".mp3"
            "audio/mp4", "audio/x-m4a" -> ".m4a"
            "audio/aac" -> ".aac"
            "audio/flac" -> ".flac"
            "audio/wav", "audio/x-wav" -> ".wav"
            "audio/ogg" -> ".ogg"
            "audio/opus" -> ".opus"
            "image/jpeg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "image/bmp" -> ".bmp"
            "image/svg+xml" -> ".svg"
            "image/tiff" -> ".tiff"
            "image/x-icon", "image/vnd.microsoft.icon" -> ".ico"
            "image/avif" -> ".avif"
            else -> ".bin"
        }
    }

    private fun appendMissingExtensionIfKnown(sanitized: String, mimeType: String?): String {
        if (extractExtension(sanitized).isNotEmpty()) return sanitized
        val ext = extensionForMime(mimeType)
        return if (ext != ".bin") "$sanitized$ext" else sanitized
    }

    private fun extractPathSegment(url: String): String? {
        return try {
            val noQuery = url.substringBefore('?').substringBefore('#')
            val lastSlash = noQuery.lastIndexOf('/')
            if (lastSlash < 0 || lastSlash == noQuery.length - 1) return null
            val seg = noQuery.substring(lastSlash + 1)
            // Ignore scheme-only strings like https://example.com
            if (!noQuery.substringBefore("://").equals(noQuery, true) && noQuery.count { it == '/' } <= 2) {
                return null
            }
            seg.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun percentDecodeUtf8(input: String): String {
        return try {
            URLDecoder.decode(input.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            input
        }
    }
}
