package com.example.userscripts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches userscripts from direct URLs or checks installed scripts for updates
 * using Growzer's controlled HTTP client (honoring configured Private DNS).
 * Preserves user storage, enabled state, and host exceptions on update.
 */
class UserscriptUpdateManager(
    private val httpClientProvider: () -> OkHttpClient
) {

    suspend fun fetchScriptCode(url: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) {
            return@withContext Result.failure(IllegalArgumentException("Only HTTP/HTTPS userscript URLs are supported"))
        }
        runCatching {
            val req = Request.Builder()
                .url(clean)
                .header("Accept", "application/javascript, text/javascript, text/plain, */*")
                .build()
            httpClientProvider().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: failed to download script")
                }
                val bytes = resp.body?.bytes() ?: error("Empty response body")
                if (bytes.size > MAX_SCRIPT_BYTES) {
                    error("Script exceeds 1 MB safety limit")
                }
                String(bytes, Charsets.UTF_8)
            }
        }
    }

    suspend fun checkForUpdate(script: UserscriptRecord): UserscriptUpdateResult {
        val updateUrl = script.metadata.updateUrl ?: script.metadata.downloadUrl ?: script.sourceUrl
            ?: return UserscriptUpdateResult(
                scriptId = script.id,
                scriptName = script.metadata.name,
                currentVersion = script.metadata.version,
                latestVersion = null,
                updated = false,
                message = "No update URL configured"
            )
        val code = fetchScriptCode(updateUrl).getOrElse { err ->
            return UserscriptUpdateResult(
                scriptId = script.id,
                scriptName = script.metadata.name,
                currentVersion = script.metadata.version,
                latestVersion = null,
                updated = false,
                message = err.message ?: "Update check failed"
            )
        }
        val remoteMeta = UserscriptParser.parseMetadata(code)
        val hasUpdate = UserscriptParser.isNewerVersion(remoteMeta.version, script.metadata.version)
        return UserscriptUpdateResult(
            scriptId = script.id,
            scriptName = script.metadata.name,
            currentVersion = script.metadata.version,
            latestVersion = remoteMeta.version,
            updated = hasUpdate,
            message = if (hasUpdate) "Update available: v${remoteMeta.version}" else "Up to date (v${script.metadata.version})"
        )
    }

    suspend fun downloadUpdate(script: UserscriptRecord): Result<PendingUserscriptInstall> {
        val downloadUrl = script.metadata.downloadUrl ?: script.metadata.updateUrl ?: script.sourceUrl
            ?: return Result.failure(IllegalArgumentException("No download URL configured"))
        return fetchScriptCode(downloadUrl).map { code ->
            val meta = UserscriptParser.parseMetadata(code)
            PendingUserscriptInstall(
                metadata = meta,
                code = code,
                sourceType = script.sourceType,
                sourceUrl = downloadUrl,
                isUpdateForScriptId = script.id
            )
        }
    }

    companion object {
        private const val MAX_SCRIPT_BYTES = 1024 * 1024
    }
}
