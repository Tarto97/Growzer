package com.example.localfile

import android.webkit.MimeTypeMap
import java.util.Locale

/**
 * Resolves MIME types and Growzer LocalFileCategory mappings for all requested
 * video, audio, and document formats without claiming unsupported codecs work.
 */
object MimeTypeResolver {

    private val EXTENSION_MIME_MAP = mapOf(
        // Video
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "webm" to "video/webm",
        "3gp" to "video/3gpp",
        "3gpp" to "video/3gpp",
        "mkv" to "video/x-matroska",
        "mov" to "video/quicktime",
        // Audio
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "oga" to "audio/ogg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "flac" to "audio/flac",
        "opus" to "audio/opus",
        // Documents
        "pdf" to "application/pdf",
        "txt" to "text/plain",
        "log" to "text/plain",
        "md" to "text/plain",
        "html" to "text/html",
        "htm" to "text/html",
        "xml" to "application/xml",
        "csv" to "text/csv",
        "json" to "application/json"
    )

    fun extractExtension(nameOrPath: String): String {
        val clean = nameOrPath.substringBefore('?').substringBefore('#')
        val lastSeg = clean.substringAfterLast('/')
        val dot = lastSeg.lastIndexOf('.')
        if (dot <= 0 || dot == lastSeg.length - 1) return ""
        return lastSeg.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun resolveMimeType(displayName: String, contentResolverMime: String? = null): String {
        val ext = extractExtension(displayName)
        if (!contentResolverMime.isNullOrBlank() &&
            contentResolverMime != "application/octet-stream" &&
            contentResolverMime != "*/*"
        ) {
            // Normalize common alternate MIME values
            return when (contentResolverMime.lowercase(Locale.ROOT)) {
                "text/comma-separated-values", "application/csv" -> "text/csv"
                "text/xml" -> "application/xml"
                "text/json" -> "application/json"
                "audio/x-flac" -> "audio/flac"
                "audio/x-wav" -> "audio/wav"
                "audio/x-m4a" -> "audio/mp4"
                "video/x-m4v" -> "video/mp4"
                else -> contentResolverMime.lowercase(Locale.ROOT)
            }
        }
        EXTENSION_MIME_MAP[ext]?.let { return it }
        val systemMime = if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } else null
        return systemMime?.lowercase(Locale.ROOT) ?: "application/octet-stream"
    }

    fun resolveCategory(mimeType: String, displayName: String): LocalFileCategory {
        val mime = mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
        val ext = extractExtension(displayName)
        return when {
            mime in setOf("video/mp4", "video/webm", "video/3gpp", "video/x-matroska", "video/quicktime") ||
                ext in setOf("mp4", "webm", "3gp", "3gpp", "mkv", "mov") -> LocalFileCategory.VIDEO

            mime in setOf(
                "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/ogg",
                "audio/mp4", "audio/x-m4a", "audio/aac", "audio/flac", "audio/x-flac", "audio/opus"
            ) || ext in setOf("mp3", "wav", "ogg", "oga", "m4a", "aac", "flac", "opus") -> LocalFileCategory.AUDIO

            mime == "application/pdf" || ext == "pdf" -> LocalFileCategory.PDF
            mime == "text/html" || ext in setOf("html", "htm") -> LocalFileCategory.HTML
            mime == "text/csv" || ext == "csv" -> LocalFileCategory.CSV
            mime == "application/json" || mime == "text/json" || ext == "json" -> LocalFileCategory.JSON
            mime == "application/xml" || mime == "text/xml" || ext == "xml" -> LocalFileCategory.XML
            mime == "text/plain" || ext in setOf("txt", "log", "md") -> LocalFileCategory.TEXT
            else -> LocalFileCategory.UNSUPPORTED
        }
    }

    fun isMediaCodecBestEffort(extension: String): Boolean =
        extension.lowercase(Locale.ROOT) in setOf("mkv", "mov")
}
