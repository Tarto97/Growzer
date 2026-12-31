package com.example.localfile

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages persistable SAF URI permissions and issues short-lived, token-gated
 * virtual HTTPS sessions for streaming authorized local media inside WebView
 * without relaxing global allowFileAccess or universal file access settings.
 */
class StorageAccessManager(private val context: Context) {

    private val mediaSessions = ConcurrentHashMap<String, LocalMediaSession>()

    fun takePersistableReadPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    fun registerMediaSession(entry: LocalFileEntry): LocalMediaSession {
        // Keep session map bounded
        if (mediaSessions.size > 24) {
            val oldest = mediaSessions.entries.minByOrNull { it.value.createdAt }?.key
            if (oldest != null) mediaSessions.remove(oldest)
        }
        val token = UUID.randomUUID().toString().replace("-", "")
        val encodedName = URLEncoder.encode(entry.displayName, StandardCharsets.UTF_8.name()).replace("+", "%20")
        val baseUrl = "https://$VIRTUAL_MEDIA_HOST/$token"
        val session = LocalMediaSession(
            token = token,
            entry = entry,
            playerUrl = "$baseUrl/player.html",
            mediaStreamUrl = "$baseUrl/$encodedName"
        )
        mediaSessions[token] = session
        return session
    }

    fun getSession(token: String): LocalMediaSession? = mediaSessions[token]

    fun clearSession(token: String) {
        mediaSessions.remove(token)
    }

    fun clearAllSessions() {
        mediaSessions.clear()
    }

    companion object {
        const val VIRTUAL_MEDIA_HOST = "local-media.growzer.invalid"
    }
}
