package com.example.privacy.dns

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Control D-inspired local DNS-level domain filtering module.
 *
 * Distinct from:
 * 1. Upstream provider filtering (performed by Control D p1/p2/p3/family, Quad9, AdGuard DNS).
 * 2. Browser AdBlock URL pattern & cosmetic filtering (performed by AdBlockEngine).
 *
 * Evaluation strictly checks user-defined whitelist/exceptions FIRST so browser
 * exceptions are never overridden by local DNS filtering.
 */
class LocalDnsFilterModule {

    data class DnsFilterDecision(
        val blocked: Boolean,
        val category: DnsFilterCategory? = null,
        val matchedDomain: String? = null
    )

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var enabledCategories: Set<DnsFilterCategory> = DnsFilterCategory.defaultEnabled()

    @Volatile
    private var customBlockedDomains: Set<String> = emptySet()

    private val totalBlocked = AtomicLong(0L)
    private val perCategoryCounts = ConcurrentHashMap<DnsFilterCategory, AtomicLong>()

    private val categorizedDomains: Map<String, DnsFilterCategory> = mapOf(
        // ADVERTISEMENTS
        "doubleclick.net" to DnsFilterCategory.ADVERTISEMENTS,
        "googlesyndication.com" to DnsFilterCategory.ADVERTISEMENTS,
        "googleadservices.com" to DnsFilterCategory.ADVERTISEMENTS,
        "adnxs.com" to DnsFilterCategory.ADVERTISEMENTS,
        "taboola.com" to DnsFilterCategory.ADVERTISEMENTS,
        "outbrain.com" to DnsFilterCategory.ADVERTISEMENTS,
        "criteo.com" to DnsFilterCategory.ADVERTISEMENTS,
        "pubmatic.com" to DnsFilterCategory.ADVERTISEMENTS,
        // TRACKING
        "scorecardresearch.com" to DnsFilterCategory.TRACKING,
        "quantserve.com" to DnsFilterCategory.TRACKING,
        "google-analytics.com" to DnsFilterCategory.TRACKING,
        "hotjar.com" to DnsFilterCategory.TRACKING,
        "mixpanel.com" to DnsFilterCategory.TRACKING,
        "segment.io" to DnsFilterCategory.TRACKING,
        "demdex.net" to DnsFilterCategory.TRACKING,
        "bluekai.com" to DnsFilterCategory.TRACKING,
        // MALWARE
        "malware-test.controld.com" to DnsFilterCategory.MALWARE,
        "eicar.org" to DnsFilterCategory.MALWARE,
        "testsafebrowsing.appspot.com" to DnsFilterCategory.MALWARE,
        // PHISHING
        "phishing.testcategory.com" to DnsFilterCategory.PHISHING,
        "amtso.org" to DnsFilterCategory.PHISHING,
        // CRYPTOMINING
        "coinhive.com" to DnsFilterCategory.CRYPTOMINING,
        "coin-hive.com" to DnsFilterCategory.CRYPTOMINING,
        "cryptoloot.pro" to DnsFilterCategory.CRYPTOMINING,
        "jsecoin.com" to DnsFilterCategory.CRYPTOMINING,
        "minero.cc" to DnsFilterCategory.CRYPTOMINING,
        // SOCIAL_NETWORKS
        "facebook.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        "instagram.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        "tiktok.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        "twitter.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        "x.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        "snapchat.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        "reddit.com" to DnsFilterCategory.SOCIAL_NETWORKS,
        // GAMBLING
        "bet365.com" to DnsFilterCategory.GAMBLING,
        "pokerstars.com" to DnsFilterCategory.GAMBLING,
        "draftkings.com" to DnsFilterCategory.GAMBLING,
        "fanduel.com" to DnsFilterCategory.GAMBLING,
        // ADULT_CONTENT
        "pornhub.com" to DnsFilterCategory.ADULT_CONTENT,
        "xvideos.com" to DnsFilterCategory.ADULT_CONTENT,
        "xnxx.com" to DnsFilterCategory.ADULT_CONTENT
    )

    fun updateConfig(config: DnsConfig) {
        enabled = config.localDnsFilterEnabled
        enabledCategories = config.dnsFilterCategories
        customBlockedDomains = config.dnsCustomBlockedDomains
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /**
     * Evaluate a hostname against local DNS filtering categories.
     * @param isWhitelisted must be checked via Growzer's WhitelistManager before blocking.
     * @param upstreamAlreadyHandlesCategory skips duplicate filtering when upstream provider
     *        already filters that category (pass null/empty to evaluate locally).
     */
    fun evaluate(
        hostname: String,
        isWhitelisted: Boolean,
        upstreamCategories: Set<DnsFilterCategory> = emptySet()
    ): DnsFilterDecision {
        if (!enabled || isWhitelisted) return DnsFilterDecision(blocked = false)
        val clean = normalize(hostname)
        if (clean.isEmpty()) return DnsFilterDecision(blocked = false)

        // Check custom user-blocked DNS domains first (if category enabled)
        if (DnsFilterCategory.CUSTOM_DOMAINS in enabledCategories) {
            matchInSet(clean, customBlockedDomains)?.let { matched ->
                recordBlock(DnsFilterCategory.CUSTOM_DOMAINS)
                return DnsFilterDecision(true, DnsFilterCategory.CUSTOM_DOMAINS, matched)
            }
        }

        // Check categorized built-in DNS block entries, walking parent labels
        var current = clean
        while (true) {
            val cat = categorizedDomains[current]
            if (cat != null && cat in enabledCategories && cat !in upstreamCategories) {
                recordBlock(cat)
                return DnsFilterDecision(true, cat, current)
            }
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return DnsFilterDecision(blocked = false)
    }

    fun totalBlockedCount(): Long = totalBlocked.get()

    fun blockedCountFor(category: DnsFilterCategory): Long = perCategoryCounts[category]?.get() ?: 0L

    fun resetCounters() {
        totalBlocked.set(0L)
        perCategoryCounts.clear()
    }

    private fun recordBlock(category: DnsFilterCategory) {
        totalBlocked.incrementAndGet()
        perCategoryCounts.computeIfAbsent(category) { AtomicLong(0L) }.incrementAndGet()
    }

    private fun matchInSet(host: String, domains: Set<String>): String? {
        if (domains.isEmpty()) return null
        var current = host
        while (true) {
            if (current in domains) return current
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return null
    }

    private fun normalize(raw: String): String =
        raw.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore(':').removePrefix("www.")
}
