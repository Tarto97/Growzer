package com.example.privacy.adblock

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.FilterSubscriptionEntity
import com.example.data.GrowzerRepository
import com.example.privacy.dns.PrivateDnsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.net.URI

/**
 * Downloads, validates, caches, and parses remote filter subscriptions using Growzer's
 * controlled OkHttp stack (so downloads respect Private DNS configuration).
 *
 * Safety & battery rules:
 * - HTTPS-only URLs with strict TLS verification (rejects http://, file://, embedded credentials).
 * - Hard 8 MB download cap per subscription list.
 * - Treats all downloaded content as untrusted data (no scripts executed).
 * - Never wipes a valid cached file if an update fails offline.
 * - Staleness-aware background refresh (24 h window) with no wake locks.
 */
class FilterSubscriptionManager(
    private val context: Context,
    private val repository: GrowzerRepository,
    private val dnsManager: PrivateDnsManager,
    private val adBlockEngine: AdBlockEngine
) {
    private val cacheDir = File(context.filesDir, "filters").apply { mkdirs() }
    private val maxBytes = 8 * 1024 * 1024L // 8 MB cap
    private val refreshIntervalMs = 24L * 60L * 60L * 1000L // 24 hours

    fun validateSubscriptionUrl(rawUrl: String): String? {
        val clean = rawUrl.trim()
        if (clean.isEmpty()) return "Enter a subscription URL."
        return try {
            val uri = URI(clean)
            if (!"https".equals(uri.scheme, ignoreCase = true)) {
                "Only HTTPS filter subscription URLs are allowed."
            } else if (uri.host.isNullOrBlank()) {
                "Subscription URL is missing a hostname."
            } else if (!uri.userInfo.isNullOrBlank()) {
                "Subscription URL must not include credentials."
            } else {
                null
            }
        } catch (_: Exception) {
            "Malformed subscription URL."
        }
    }

    suspend fun loadCachedSubscriptionsIntoEngine(subscriptions: List<FilterSubscriptionEntity>) = withContext(Dispatchers.IO) {
        val active = subscriptions.filter { it.enabled }
        val networkRules = mutableListOf<NetworkRule>()
        val cosmeticRules = mutableListOf<CosmeticRule>()
        var latestUpdate = 0L

        for (sub in active) {
            if (sub.lastUpdatedAt > latestUpdate) latestUpdate = sub.lastUpdatedAt
            val file = sub.filePath?.let { File(it) } ?: continue
            if (!file.exists() || !file.canRead()) continue
            val content = runCatching { file.readText() }.getOrNull() ?: continue
            val parsed = FilterRuleParser.parseList(
                rawText = content,
                category = FilterCategory.fromId(sub.category),
                sourceId = sub.id,
                maxRules = 20_000
            )
            networkRules.addAll(parsed.networkRules)
            cosmeticRules.addAll(parsed.cosmeticRules)
        }

        adBlockEngine.updateSubscriptionRules(
            networkRules = networkRules,
            cosmeticRules = cosmeticRules,
            activeCount = active.size,
            lastUpdatedMs = latestUpdate
        )
    }

    suspend fun updateSubscription(sub: FilterSubscriptionEntity): Boolean = withContext(Dispatchers.IO) {
        val urlError = validateSubscriptionUrl(sub.url)
        if (urlError != null) {
            repository.upsertFilterSubscription(
                sub.copy(lastStatus = FilterSubscriptionEntity.STATUS_ERROR, lastError = urlError)
            )
            return@withContext false
        }

        repository.upsertFilterSubscription(
            sub.copy(lastStatus = FilterSubscriptionEntity.STATUS_UPDATING, lastError = null)
        )

        return@withContext try {
            val request = Request.Builder()
                .url(sub.url)
                .header("User-Agent", "GrowzerBrowser/1.0 FilterUpdater")
                .build()

            val content = dnsManager.controlledHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
                val contentLength = resp.body?.contentLength() ?: -1L
                if (contentLength > maxBytes) {
                    throw IllegalStateException("Filter list exceeds 8 MB safety limit")
                }
                val stream = resp.body?.byteStream() ?: throw IllegalStateException("Empty response")
                val out = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = stream.read(chunk)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalStateException("Filter list exceeds 8 MB safety limit")
                    }
                    out.write(chunk, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }

            val parsed = FilterRuleParser.parseList(
                rawText = content,
                category = FilterCategory.fromId(sub.category),
                sourceId = sub.id,
                maxRules = 20_000
            )
            val totalRules = parsed.networkRules.size + parsed.cosmeticRules.size
            if (totalRules == 0) {
                throw IllegalStateException("No valid filtering rules found in list")
            }

            cacheDir.mkdirs()
            val targetFile = File(cacheDir, "${sub.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.txt")
            targetFile.writeText(content)

            repository.upsertFilterSubscription(
                sub.copy(
                    filePath = targetFile.absolutePath,
                    ruleCount = totalRules,
                    duplicateCount = parsed.duplicateCount,
                    lastUpdatedAt = System.currentTimeMillis(),
                    lastStatus = FilterSubscriptionEntity.STATUS_OK,
                    lastError = null
                )
            )
            true
        } catch (e: Exception) {
            repository.upsertFilterSubscription(
                sub.copy(
                    lastStatus = FilterSubscriptionEntity.STATUS_ERROR,
                    lastError = e.message ?: "Download failed"
                )
            )
            false
        }
    }

    suspend fun updateAllEnabled(subscriptions: List<FilterSubscriptionEntity>): Pair<Int, Int> {
        var succeeded = 0
        var failed = 0
        for (sub in subscriptions.filter { it.enabled }) {
            if (updateSubscription(sub)) succeeded++ else failed++
        }
        return succeeded to failed
    }

    suspend fun refreshStaleSubscriptionsIfOnline(subscriptions: List<FilterSubscriptionEntity>) {
        if (!hasInternetConnection()) return
        val now = System.currentTimeMillis()
        val stale = subscriptions.filter {
            it.enabled && (it.lastUpdatedAt == 0L || (now - it.lastUpdatedAt) >= refreshIntervalMs)
        }
        for (sub in stale) {
            updateSubscription(sub)
        }
    }

    suspend fun clearCache(subscriptions: List<FilterSubscriptionEntity>) = withContext(Dispatchers.IO) {
        cacheDir.listFiles()?.forEach { it.delete() }
        subscriptions.forEach { sub ->
            repository.upsertFilterSubscription(
                sub.copy(
                    filePath = null,
                    ruleCount = 0,
                    duplicateCount = 0,
                    lastUpdatedAt = 0L,
                    lastStatus = FilterSubscriptionEntity.STATUS_IDLE,
                    lastError = null
                )
            )
        }
        adBlockEngine.clearSubscriptionRules()
    }

    private fun hasInternetConnection(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
