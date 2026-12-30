package com.example.privacy.popup

import com.example.core.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight, deterministic, offline Popup Ads Blocking Agent.
 * Evaluates popup windows, pop-unders, automatic redirects, and rapid burst attempts
 * without cloud AI dependencies while preserving legitimate auth/payment/user links.
 */
class PopupProtectionEngine {

    @Volatile
    private var config: PopupConfig = PopupConfig()

    // Sliding-window popup attempt timestamps per origin host (burst detection)
    private val recentAttemptsByOrigin = ConcurrentHashMap<String, MutableList<Long>>()
    // Temporary "Allow Once" entries keyed by "$originHost->$destHost"
    private val allowOnceTokens = ConcurrentHashMap<String, Long>()
    private val blockedSessionCount = AtomicInteger(0)

    private val _recentEvents = MutableStateFlow<List<PopupEventRecord>>(emptyList())
    val recentEvents: StateFlow<List<PopupEventRecord>> = _recentEvents.asStateFlow()

    private val trustedAuthPaymentDomains = setOf(
        "accounts.google.com",
        "appleid.apple.com",
        "login.microsoftonline.com",
        "github.com",
        "checkout.stripe.com",
        "paypal.com",
        "www.paypal.com"
    )

    private val suspiciousHostKeywords = listOf(
        "popads", "popcash", "propellerads", "adsterra", "clickadu", "exoclick",
        "trafficjunky", "hilltopads", "monetag", "ad-maven", "juicyads", "doubleclick",
        "googlesyndication", "outbrain", "taboola", "mgid", "revcontent", "onclickalgo"
    )

    private val suspiciousUrlTokens = listOf(
        "/popunder", "/pop.php", "/pop.js", "/click.php?", "/redirect.php?",
        "utm_source=pop", "zoneid=", "popunder=1", "ad_type=pop", "aff_id="
    )

    fun updateConfig(newConfig: PopupConfig) {
        config = newConfig
    }

    fun getConfig(): PopupConfig = config

    fun blockedCount(): Int = blockedSessionCount.get()

    fun grantAllowOnce(originHost: String, destinationHost: String) {
        val key = "${normalize(originHost)}->${normalize(destinationHost)}"
        allowOnceTokens[key] = System.currentTimeMillis() + ALLOW_ONCE_TTL_MS
    }

    fun evaluate(
        originUrl: String,
        destinationUrl: String,
        isUserGesture: Boolean,
        isDialog: Boolean = false,
        eventTypeOverride: PopupEventType? = null,
        nowMs: Long = System.currentTimeMillis()
    ): PopupDecision {
        val cfg = config
        val originHost = normalize(UrlUtils.extractHost(originUrl))
        val destHost = normalize(UrlUtils.extractHost(destinationUrl))
        val eventType = eventTypeOverride ?: inferEventType(originHost, destHost, isUserGesture, isDialog)

        if (!cfg.enabled) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Popup protection disabled", 0, eventType)
        }

        // Check Allow-Once token first
        val allowOnceKey = "$originHost->$destHost"
        val expiry = allowOnceTokens[allowOnceKey]
        if (expiry != null) {
            if (expiry > nowMs) {
                allowOnceTokens.remove(allowOnceKey)
                return record(originHost, destHost, destinationUrl, PopupDecisionAction.ALLOW, "Allowed once by user", 0, eventType, nowMs)
            } else {
                allowOnceTokens.remove(allowOnceKey)
            }
        }

        // Priority 1: Domain Allowlist (origin or destination trusted)
        if (matchesDomainSet(originHost, cfg.allowlist) || matchesDomainSet(destHost, cfg.allowlist)) {
            return record(originHost, destHost, destinationUrl, PopupDecisionAction.ALLOW, "Trusted domain allowlist", 0, eventType, nowMs)
        }

        // Priority 2: Domain Blocklist (origin or destination explicitly blocked)
        if (matchesDomainSet(originHost, cfg.blocklist) || matchesDomainSet(destHost, cfg.blocklist)) {
            return record(originHost, destHost, destinationUrl, PopupDecisionAction.BLOCK, "Blocked domain rule", 100, eventType, nowMs)
        }

        // Priority 3: Preserve legitimate user-initiated auth & payment flows
        if (isUserGesture && matchesDomainSet(destHost, trustedAuthPaymentDomains)) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Trusted authentication or payment flow", 0, eventType)
        }

        // Auto-redirect toggle check
        if (eventType == PopupEventType.AUTO_REDIRECT && !cfg.blockAutoRedirects) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Auto-redirect blocking disabled", 0, eventType)
        }

        // Compute deterministic risk/confidence score (0..100)
        var score = 0
        val reasons = mutableListOf<String>()

        if (!isUserGesture) {
            score += 48
            reasons.add("No user interaction")
        }

        val burstCount = recordAndCountBurst(originHost, nowMs)
        if (burstCount >= 3) {
            score += 45
            reasons.add("Repeated popup burst ($burstCount attempts)")
        } else if (burstCount == 2 && !isUserGesture) {
            score += 20
            reasons.add("Multiple rapid attempts")
        }

        if (cfg.suspiciousDetection) {
            val lowerUrl = destinationUrl.lowercase()
            if (suspiciousHostKeywords.any { destHost.contains(it) }) {
                score += 65
                reasons.add("Known advertising popup network")
            }
            if (suspiciousUrlTokens.any { lowerUrl.contains(it) }) {
                score += 45
                reasons.add("Suspicious redirect/popup URL pattern")
            }
            if (isUserGesture && destHost.isNotEmpty() && originHost.isNotEmpty() &&
                !isSameRoot(originHost, destHost) && eventType == PopupEventType.POP_UNDER
            ) {
                score += 35
                reasons.add("Cross-domain pop-under pattern")
            }
        }

        if (eventType == PopupEventType.POP_UNDER && cfg.blockPopUnder) {
            score += 25
            reasons.add("Pop-under window behavior")
        }

        val confidence = score.coerceIn(0, 100)
        val reasonText = reasons.distinct().joinToString(" • ").ifBlank { "Unverified new window request" }

        // If user clicked a normal same-site or non-suspicious link with zero risk, allow silently
        if (isUserGesture && confidence < 25 && eventType != PopupEventType.AUTO_REDIRECT) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Legitimate user-initiated navigation", confidence, eventType)
        }

        val action = when (cfg.mode) {
            PopupMode.AUTOMATIC -> when {
                confidence >= 40 || !isUserGesture -> PopupDecisionAction.BLOCK
                else -> PopupDecisionAction.ALLOW
            }
            PopupMode.MANUAL -> PopupDecisionAction.ASK_USER
            PopupMode.SMART -> when {
                confidence >= 70 -> PopupDecisionAction.BLOCK
                confidence in 30..69 || !isUserGesture -> PopupDecisionAction.ASK_USER
                else -> PopupDecisionAction.ALLOW
            }
        }

        return record(originHost, destHost, destinationUrl, action, reasonText, confidence, eventType, nowMs)
    }

    fun clearHistory() {
        _recentEvents.value = emptyList()
        recentAttemptsByOrigin.clear()
        allowOnceTokens.clear()
        blockedSessionCount.set(0)
    }

    private fun record(
        originHost: String,
        destHost: String,
        destUrl: String,
        action: PopupDecisionAction,
        reason: String,
        confidence: Int,
        eventType: PopupEventType,
        nowMs: Long
    ): PopupDecision {
        if (action == PopupDecisionAction.BLOCK) {
            blockedSessionCount.incrementAndGet()
        }
        val entry = PopupEventRecord(
            id = UUID.randomUUID().toString(),
            originHost = originHost.ifBlank { "unknown" },
            destinationHost = destHost.ifBlank { "unknown" },
            destinationUrl = sanitizeForStorage(destUrl),
            reason = reason,
            action = action,
            eventType = eventType,
            confidence = confidence,
            timestampMs = nowMs
        )
        _recentEvents.value = (listOf(entry) + _recentEvents.value).take(MAX_EVENTS)
        return PopupDecision(action, reason, confidence, eventType)
    }

    private fun recordAndCountBurst(originHost: String, nowMs: Long): Int {
        if (originHost.isBlank()) return 1
        val list = recentAttemptsByOrigin.computeIfAbsent(originHost) { mutableListOf() }
        synchronized(list) {
            list.removeAll { nowMs - it > BURST_WINDOW_MS }
            list.add(nowMs)
            return list.size
        }
    }

    private fun inferEventType(
        originHost: String,
        destHost: String,
        isUserGesture: Boolean,
        isDialog: Boolean
    ): PopupEventType = when {
        !isUserGesture && !isDialog && originHost.isNotEmpty() && destHost.isNotEmpty() && !isSameRoot(originHost, destHost) ->
            PopupEventType.POP_UNDER
        !isUserGesture -> PopupEventType.JS_POPUP
        isDialog -> PopupEventType.NEW_WINDOW
        else -> PopupEventType.NEW_WINDOW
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

    private fun isSameRoot(a: String, b: String): Boolean {
        if (a == b) return true
        val rootA = a.split('.').takeLast(2).joinToString(".")
        val rootB = b.split('.').takeLast(2).joinToString(".")
        return rootA.isNotEmpty() && rootA == rootB
    }

    // Strip query string parameters that may contain sensitive tokens when saving locally
    private fun sanitizeForStorage(url: String): String =
        url.substringBefore('#').substringBefore('?').take(220)

    private fun normalize(raw: String): String =
        raw.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore(':').removePrefix("www.")

    companion object {
        private const val BURST_WINDOW_MS = 10_000L
        private const val ALLOW_ONCE_TTL_MS = 30_000L
        private const val MAX_EVENTS = 100
    }
}
