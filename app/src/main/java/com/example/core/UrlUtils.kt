package com.example.core

import android.net.Uri
import android.util.Patterns
import java.net.URLEncoder

object UrlUtils {

    fun normalizeInput(
        rawInput: String,
        searchEngine: SearchEngine,
        httpsFirst: Boolean
    ): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return GROWZER_HOME_URL
        if (trimmed.equals("growzer://home", ignoreCase = true) || trimmed.equals("about:blank", ignoreCase = true)) {
            return GROWZER_HOME_URL
        }
        if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true) ||
            trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true)
        ) {
            return trimmed
        }

        val hasNoSpaces = !trimmed.contains(' ')
        val looksLikeDomain = hasNoSpaces && (
            trimmed.startsWith("localhost", ignoreCase = true) ||
                Patterns.WEB_URL.matcher(trimmed).matches() ||
                (trimmed.contains('.') && !trimmed.endsWith('.') && Regex("^[a-zA-Z0-9.-]+(:[0-9]+)?(/.*)?$").matches(trimmed))
            )

        return if (looksLikeDomain) {
            val isLocalhost = trimmed.startsWith("localhost", ignoreCase = true) ||
                trimmed.startsWith("127.0.0.1") ||
                trimmed.startsWith("10.") ||
                trimmed.startsWith("192.168.")
            val scheme = if (httpsFirst && !isLocalhost) "https://" else "http://"
            "$scheme$trimmed"
        } else {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            searchEngine.searchTemplate.replace("%s", encoded)
        }
    }

    fun extractHost(url: String): String {
        if (url.isBlank() || url == GROWZER_HOME_URL) return ""
        return try {
            val host = java.net.URI(url).host
                ?: Uri.parse(url)?.host
                ?: ""
            host.removePrefix("www.")
        } catch (_: Exception) {
            try {
                Uri.parse(url)?.host?.removePrefix("www.") ?: ""
            } catch (_: Exception) {
                ""
            }
        }
    }

    fun isSecureUrl(url: String): Boolean = url.startsWith("https://", ignoreCase = true)

    fun isInternalUrl(url: String): Boolean = url == GROWZER_HOME_URL || url.startsWith("growzer://")

    fun formatDisplayUrl(url: String): String {
        if (isInternalUrl(url)) return ""
        return url.removePrefix("https://").removePrefix("http://").removeSuffix("/")
    }

    fun extractFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        if (!contentDisposition.isNullOrBlank()) {
            val regex = Regex("""filename\*?=['"]?(?:UTF-\d['"]*)?([^;\r\n"']+)['"]?""", RegexOption.IGNORE_CASE)
            val match = regex.find(contentDisposition)?.groupValues?.getOrNull(1)
            if (!match.isNullOrBlank()) {
                return sanitizeFileName(match.trim())
            }
        }
        val pathSegment = try {
            Uri.parse(url).lastPathSegment
        } catch (_: Exception) {
            null
        }
        if (!pathSegment.isNullOrBlank() && pathSegment.contains('.')) {
            return sanitizeFileName(pathSegment)
        }
        val ext = when {
            mimeType?.contains("pdf") == true -> ".pdf"
            mimeType?.contains("png") == true -> ".png"
            mimeType?.contains("jpeg") == true || mimeType?.contains("jpg") == true -> ".jpg"
            mimeType?.contains("zip") == true -> ".zip"
            mimeType?.contains("mp4") == true -> ".mp4"
            mimeType?.contains("json") == true -> ".json"
            mimeType?.contains("text") == true -> ".txt"
            else -> ".bin"
        }
        return "growzer_download_${System.currentTimeMillis()}$ext"
    }

    fun sanitizeFileName(name: String): String {
        return name.replace(Regex("""[\\/:*?"<>|]"""), "_").take(120).ifBlank { "download.bin" }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format("%.1f MB", mb)
        return String.format("%.2f GB", mb / 1024.0)
    }
}
