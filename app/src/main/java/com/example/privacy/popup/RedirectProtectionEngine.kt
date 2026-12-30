package com.example.privacy.popup

import com.example.core.UrlUtils
import java.util.concurrent.ConcurrentHashMap

/**
 * Dedicated Forced Redirect & Redirect-Chain Protection Engine.
 * Tracks per-tab navigation origin/destination sequences, detects suspicious
 * cross-domain chains and loops, preserves login/auth/payment redirects,
 * and avoids relying exclusively on URL keyword matching.
 */
class RedirectProtectionEngine {

    private data class NavHop(
        val url: String,
        val host: String,
        val hasGesture: Boolean,
        val timestampMs: Long
    )

    private val chainsByTab = ConcurrentHashMap<String, MutableList<NavHop>>()

    private val trustedAuthPaymentHosts = setOf(
        "accounts.google.com",
        "appleid.apple.com",
        "login.microsoftonline.com",
        "login.live.com",
        "github.com",
        "gitlab.com",
        "auth0.com",
        "okta.com",
        "checkout.stripe.com",
        "js.stripe.com",
        "paypal.com",
        "www.paypal.com",
        "payments.google.com",
        "shop.app"
    )

    private val authPathHints = listOf(
        "/oauth", "/auth", "/login", "/signin", "/sign-in", "/sso", "/saml", "/checkout", "/payment", "/callback"
    )

    private val suspiciousHostTokens = listOf(
        "popads", "popcash", "propellerads", "adsterra", "clickadu", "exoclick",
        "trafficjunky", "hilltopads", "monetag", "ad-maven", "juicyads", "doubleclick",
        "googlesyndication", "onclickalgo", "adserver", "redirect", "track"
    )

    private val suspiciousRedirectParams = listOf(
        "zoneid=", "popunder=", "clickid=", "aff_id=", "offer_id=", "/click.php", "/go.php", "/out.php", "/afu.php"
    )

    fun evaluateRedirect(
        tabId: String,
        originUrl: String,
        destinationUrl: String,
        isRedirect: Boolean,
        hasGesture: Boolean,
        config: PopupConfig,
        isMetaRefresh: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): PopupDecision {
        val originHost = normalize(UrlUtils.extractHost(originUrl))
        val destHost = normalize(UrlUtils.extractHost(destinationUrl))
        val eventType = when {
            isMetaRefresh -> PopupEventType.META_REFRESH
            else -> PopupEventType.AUTO_REDIRECT
        }

        if (!config.enabled || !config.blockAutoRedirects) {
            recordHop(tabId, destinationUrl, destHost, hasGesture, nowMs)
            return PopupDecision(PopupDecisionAction.ALLOW, "Redirect protection disabled", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        val profile = findProfile(originHost, config.domainProfiles)
        if (profile?.allowRedirects == true || matchesDomainSet(originHost, config.allowlist) || matchesDomainSet(destHost, config.allowlist)) {
            recordHop(tabId, destinationUrl, destHost, hasGesture, nowMs)
            return PopupDecision(PopupDecisionAction.ALLOW, "Allowed by domain rule", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        if (matchesDomainSet(destHost, config.blocklist)) {
            return PopupDecision(PopupDecisionAction.BLOCK, "Destination on blocklist", 100, eventType, AdClassification.CONFIRMED_AD)
        }

        // Same-root navigation (normal routing, SPA redirects, canonicalization)
        val sameRoot = originHost.isNotEmpty() && destHost.isNotEmpty() && isSameRoot(originHost, destHost)
        if (sameRoot && !isMetaRefresh) {
            recordHop(tabId, destinationUrl, destHost, hasGesture, nowMs)
            return PopupDecision(PopupDecisionAction.ALLOW, "Same-site redirect", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        // Preserve trusted authentication, SSO, and payment checkout flows
        val lowerPath = destinationUrl.lowercase()
        val isAuthOrPayment = matchesDomainSet(destHost, trustedAuthPaymentHosts) ||
            (hasGesture && authPathHints.any { lowerPath.contains(it) })
        if (isAuthOrPayment) {
            recordHop(tabId, destinationUrl, destHost, hasGesture, nowMs)
            return PopupDecision(PopupDecisionAction.ALLOW, "Trusted login or payment redirect", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        val hops = recordHop(tabId, destinationUrl, destHost, hasGesture, nowMs)
        val recentAutoCrossDomainHops = hops.count { !it.hasGesture && nowMs - it.timestampMs <= CHAIN_WINDOW_MS }
        val sameDestCount = hops.count { it.host == destHost && nowMs - it.timestampMs <= CHAIN_WINDOW_MS }

        var score = 0
        val reasons = mutableListOf<String>()

        if ((isRedirect || isMetaRefresh) && !hasGesture && !sameRoot) {
            score += 40
            reasons.add(if (isMetaRefresh) "Automatic meta-refresh redirect" else "Automatic cross-domain redirect")
        }
        if (config.detectRedirectChains && recentAutoCrossDomainHops >= 2 && !sameRoot) {
            score += 35
            reasons.add("Redirect chain detected ($recentAutoCrossDomainHops hops)")
        }
        if (sameDestCount >= 3 && !hasGesture) {
            score += 40
            reasons.add("Repeated redirect loop to $destHost")
        }
        if (config.suspiciousDetection) {
            if (suspiciousHostTokens.any { destHost.contains(it) }) {
                score += 45
                reasons.add("Suspicious redirect network")
            }
            if (suspiciousRedirectParams.any { lowerPath.contains(it) }) {
                score += 30
                reasons.add("Ad/affiliate redirect parameters")
            }
        }

        val finalType = if (config.detectRedirectChains && recentAutoCrossDomainHops >= 2) {
            PopupEventType.REDIRECT_CHAIN
        } else eventType

        val confidence = score.coerceIn(0, 100)
        val classification = when {
            confidence >= 85 -> AdClassification.CONFIRMED_AD
            confidence >= 65 -> AdClassification.HIGH_CONFIDENCE_AD
            confidence >= 35 -> AdClassification.SUSPICIOUS_AD
            else -> AdClassification.UNKNOWN
        }

        // Preserve legitimate uncertain user-clicked navigation
        if (hasGesture && confidence < 65) {
            return PopupDecision(PopupDecisionAction.ALLOW, "User-initiated navigation", confidence, finalType, AdClassification.LEGITIMATE_UI)
        }

        val action = when (config.mode) {
            PopupMode.AUTOMATIC -> if (confidence >= 40) PopupDecisionAction.BLOCK else PopupDecisionAction.ALLOW
            PopupMode.MANUAL -> if (confidence >= 30) PopupDecisionAction.ASK_USER else PopupDecisionAction.ALLOW
            PopupMode.SMART -> when {
                confidence >= 70 -> PopupDecisionAction.BLOCK
                confidence >= 35 -> PopupDecisionAction.ASK_USER
                else -> PopupDecisionAction.ALLOW
            }
        }
        val reasonText = reasons.distinct().joinToString(" • ").ifBlank { "Unexpected redirect" }
        return PopupDecision(action, reasonText, confidence, finalType, classification)
    }

    fun clearTab(tabId: String) {
        chainsByTab.remove(tabId)
    }

    fun clearAll() {
        chainsByTab.clear()
    }

    private fun recordHop(
        tabId: String,
        url: String,
        host: String,
        hasGesture: Boolean,
        nowMs: Long
    ): List<NavHop> {
        val list = chainsByTab.computeIfAbsent(tabId) { mutableListOf() }
        synchronized(list) {
            list.removeAll { nowMs - it.timestampMs > CHAIN_WINDOW_MS }
            list.add(NavHop(url, host, hasGesture, nowMs))
            while (list.size > MAX_CHAIN_LENGTH) {
                list.removeAt(0)
            }
            return list.toList()
        }
    }

    private fun matchesDomainSet(host: String, domains: Set<String>): Boolean {
        if (host.isBlank() || domains.isEmpty()) return false
        var current = host
        while (true) {
            if (current in domains) return true
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return false
    }

    private fun findProfile(host: String, profiles: Map<String, DomainProtectionProfile>): DomainProtectionProfile? {
        if (host.isBlank() || profiles.isEmpty()) return null
        var current = host
        while (true) {
            profiles[current]?.let { return it }
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return null
    }

    private fun isSameRoot(a: String, b: String): Boolean {
        if (a == b) return true
        val rootA = a.split('.').takeLast(2).joinToString(".")
        val rootB = b.split('.').takeLast(2).joinToString(".")
        return rootA.isNotEmpty() && rootA == rootB
    }

    private fun normalize(raw: String): String =
        raw.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore(':').removePrefix("www.")

    companion object {
        private const val CHAIN_WINDOW_MS = 8_000L
        private const val MAX_CHAIN_LENGTH = 12
    }
}
