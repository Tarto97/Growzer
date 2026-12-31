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
            trimmed.startsWith("file:/", ignoreCase = true) ||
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

    fun isLocalFileUri(url: String): Boolean =
        url.startsWith("file://", ignoreCase = true) ||
            url.startsWith("file:/", ignoreCase = true) ||
            url.startsWith("content://", ignoreCase = true)

    fun isInternalUrl(url: String): Boolean = url == GROWZER_HOME_URL || url.startsWith("growzer://")

    enum class InputScheme { HTTP, HTTPS, FILE, CONTENT, INTERNAL, SEARCH }

    fun classifyInput(rawInput: String): InputScheme {
        val trimmed = rawInput.trim()
        return when {
            trimmed.isEmpty() || trimmed.equals("growzer://home", true) || trimmed.equals("about:blank", true) -> InputScheme.INTERNAL
            trimmed.startsWith("https://", ignoreCase = true) -> InputScheme.HTTPS
            trimmed.startsWith("http://", ignoreCase = true) -> InputScheme.HTTP
            trimmed.startsWith("file://", ignoreCase = true) || trimmed.startsWith("file:/", ignoreCase = true) -> InputScheme.FILE
            trimmed.startsWith("content://", ignoreCase = true) -> InputScheme.CONTENT
            else -> InputScheme.SEARCH
        }
    }

    fun decodeLocalDisplayName(url: String): String {
        return try {
            val raw = url.substringAfterLast('/').substringBefore('?').substringBefore('#')
            java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8").ifBlank { url }
        } catch (_: Exception) {
            url.substringAfterLast('/').ifBlank { url }
        }
    }

    fun formatDisplayUrl(url: String): String {
        if (isInternalUrl(url)) return ""
        if (isLocalFileUri(url)) return decodeLocalDisplayName(url)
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
        val cleaned = name
            .replace(Regex("""[\u0000-\u001F\u007F\\/:*?"<>|]"""), "_")
            .replace("..", "_")
            .trim()
            .trimStart('.')
        return cleaned.take(120).ifBlank { "download.bin" }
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
