package com.example.privacy.popup

import com.example.core.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Centralized Universal Advertisement, Popup & Intrusive Content Protection Engine.
 * Coordinates browser popups, pop-unders, forced redirects, network ad counts,
 * multi-signal classification, per-domain profiles, local Smart-Mode learning,
 * and nonce-verified native bridge callbacks without cloud AI dependencies.
 */
class PopupProtectionEngine {

    val redirectEngine = RedirectProtectionEngine()

    @Volatile
    private var config: PopupConfig = PopupConfig()

    private val secureRandom = SecureRandom()
    private val sessionNonce: String = run {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        bytes.joinToString("") { "%02x".format(it) }
    }

    // Sliding-window popup attempt timestamps per origin host (burst detection)
    private val recentAttemptsByOrigin = ConcurrentHashMap<String, MutableList<Long>>()
    // Temporary "Allow Once" entries keyed by "$originHost->$destHost"
    private val allowOnceTokens = ConcurrentHashMap<String, Long>()
    private val blockedSessionCount = AtomicInteger(0)

    private val _recentEvents = MutableStateFlow<List<PopupEventRecord>>(emptyList())
    val recentEvents: StateFlow<List<PopupEventRecord>> = _recentEvents.asStateFlow()

    private val _stats = MutableStateFlow(ProtectionStats())
    val stats: StateFlow<ProtectionStats> = _stats.asStateFlow()

    private val trustedAuthPaymentDomains = setOf(
        "accounts.google.com",
        "appleid.apple.com",
        "login.microsoftonline.com",
        "github.com",
        "gitlab.com",
        "auth0.com",
        "checkout.stripe.com",
        "paypal.com",
        "www.paypal.com",
        "payments.google.com"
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

    fun sessionToken(): String = sessionNonce

    fun isValidToken(candidate: String): Boolean = MessageDigest.isEqual(
        sessionNonce.toByteArray(StandardCharsets.UTF_8),
        candidate.toByteArray(StandardCharsets.UTF_8)
    )

    fun updateConfig(newConfig: PopupConfig) {
        config = newConfig
    }

    fun getConfig(): PopupConfig = config

    fun profileForHost(rawHost: String): DomainProtectionProfile? {
        val clean = normalize(rawHost)
        if (clean.isBlank()) return null
        var current = clean
        while (true) {
            config.domainProfiles[current]?.let { return it }
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return null
    }

    fun blockedCount(): Int = blockedSessionCount.get()

    fun grantAllowOnce(originHost: String, destinationHost: String) {
        val key = "${normalize(originHost)}->${normalize(destinationHost)}"
        allowOnceTokens[key] = System.currentTimeMillis() + ALLOW_ONCE_TTL_MS
    }

    /**
     * Multi-signal classifier that never relies solely on size, z-index, or visual appearance.
     */
    fun classifyMultiSignal(input: MultiSignalInput): AdClassification {
        if (input.hasLegitimateContext) return AdClassification.LEGITIMATE_UI
        input.signature?.let { sig ->
            if (sig in config.learnedAllowedSignatures) return AdClassification.LEGITIMATE_UI
            if (sig in config.learnedBlockedSignatures) return AdClassification.CONFIRMED_AD
        }

        val totalSignals = input.networkSignalCount + input.domSignalCount +
            input.visualSignalCount + input.behavioralSignalCount
        val distinctCategories = listOf(
            input.networkSignalCount > 0,
            input.domSignalCount > 0,
            input.visualSignalCount > 0,
            input.behavioralSignalCount > 0
        ).count { it }

        return when {
            input.isKnownAdOrigin && (input.domSignalCount > 0 || input.visualSignalCount > 0) ->
                AdClassification.CONFIRMED_AD
            input.isKnownAdOrigin -> AdClassification.HIGH_CONFIDENCE_AD
            distinctCategories >= 2 && totalSignals >= 3 -> AdClassification.HIGH_CONFIDENCE_AD
            distinctCategories >= 2 && totalSignals >= 2 -> AdClassification.SUSPICIOUS_AD
            // Single visual-only signal is NEVER treated as an ad
            input.networkSignalCount == 0 && input.domSignalCount == 0 && input.behavioralSignalCount == 0 ->
                AdClassification.UNKNOWN
            totalSignals >= 1 -> AdClassification.UNKNOWN
            else -> AdClassification.UNKNOWN
        }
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
            return PopupDecision(PopupDecisionAction.ALLOW, "Protection disabled", 0, eventType, AdClassification.LEGITIMATE_UI)
        }
        if (eventType == PopupEventType.NEW_WINDOW && !cfg.blockNewWindows && isUserGesture) {
            return PopupDecision(PopupDecisionAction.ALLOW, "New window blocking disabled", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        // Check Allow-Once token first
        val allowOnceKey = "$originHost->$destHost"
        val expiry = allowOnceTokens[allowOnceKey]
        if (expiry != null) {
            allowOnceTokens.remove(allowOnceKey)
            if (expiry > nowMs) {
                return recordDecisionOnly(originHost, destHost, destinationUrl, PopupDecisionAction.ALLOW, "Allowed once by user", 0, eventType, AdClassification.LEGITIMATE_UI, nowMs)
            }
        }

        // Priority 1: Domain Allowlist / Per-Site Profile
        val profile = profileForHost(originHost)
        if (profile?.allowPopups == true || matchesDomainSet(originHost, cfg.allowlist) || matchesDomainSet(destHost, cfg.allowlist)) {
            return recordDecisionOnly(originHost, destHost, destinationUrl, PopupDecisionAction.ALLOW, "Trusted domain rule", 0, eventType, AdClassification.LEGITIMATE_UI, nowMs)
        }

        // Priority 2: Domain Blocklist
        if (matchesDomainSet(originHost, cfg.blocklist) || matchesDomainSet(destHost, cfg.blocklist)) {
            val cat = if (eventType == PopupEventType.POP_UNDER) ProtectionCategory.POP_UNDER else ProtectionCategory.POPUP
            recordActionCompleted(cat, originHost, destHost, destinationUrl, "Blocked domain rule", AdClassification.CONFIRMED_AD, "Blocked", 100, eventType, nowMs)
            return PopupDecision(PopupDecisionAction.BLOCK, "Blocked domain rule", 100, eventType, AdClassification.CONFIRMED_AD)
        }

        // Priority 3: Preserve legitimate user-initiated auth & payment flows
        if (isUserGesture && matchesDomainSet(destHost, trustedAuthPaymentDomains)) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Trusted authentication or payment flow", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        // Auto-redirect toggle check
        if (eventType == PopupEventType.AUTO_REDIRECT && !cfg.blockAutoRedirects) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Auto-redirect blocking disabled", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        // Local signature learning check
        val signature = "popup|$originHost|$destHost".lowercase()
        if (cfg.localLearningEnabled && signature in cfg.learnedAllowedSignatures) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Allowed by learned choice", 0, eventType, AdClassification.LEGITIMATE_UI)
        }

        var score = 0
        val reasons = mutableListOf<String>()

        val effectiveNoGesture = if (cfg.userGestureValidation) !isUserGesture else false
        if (effectiveNoGesture) {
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

        val knownAdHost = suspiciousHostKeywords.any { destHost.contains(it) }
        if (cfg.suspiciousDetection) {
            val lowerUrl = destinationUrl.lowercase()
            if (knownAdHost) {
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
        if (cfg.localLearningEnabled && signature in cfg.learnedBlockedSignatures) {
            score = maxOf(score, 90)
            reasons.add("Learned popup block rule")
        }

        val confidence = score.coerceIn(0, 100)
        val classification = when {
            confidence >= 85 -> AdClassification.CONFIRMED_AD
            confidence >= 65 -> AdClassification.HIGH_CONFIDENCE_AD
            confidence >= 35 -> AdClassification.SUSPICIOUS_AD
            else -> AdClassification.UNKNOWN
        }
        val reasonText = reasons.distinct().joinToString(" • ").ifBlank { "Unverified new window request" }

        // Preserve legitimate user-clicked navigation with low risk
        if (isUserGesture && confidence < 25 && eventType != PopupEventType.AUTO_REDIRECT) {
            return PopupDecision(PopupDecisionAction.ALLOW, "Legitimate user-initiated navigation", confidence, eventType, AdClassification.LEGITIMATE_UI)
        }

        val action = when (cfg.mode) {
            PopupMode.AUTOMATIC -> when {
                confidence >= 40 || effectiveNoGesture -> PopupDecisionAction.BLOCK
                else -> PopupDecisionAction.ALLOW
            }
            PopupMode.MANUAL -> PopupDecisionAction.ASK_USER
            PopupMode.SMART -> when {
                confidence >= 70 -> PopupDecisionAction.BLOCK
                confidence in 30..69 || effectiveNoGesture -> PopupDecisionAction.ASK_USER
                else -> PopupDecisionAction.ALLOW
            }
        }

        val category = when {
            burstCount >= 3 -> ProtectionCategory.REPEATED_AD
            eventType == PopupEventType.POP_UNDER -> ProtectionCategory.POP_UNDER
            else -> ProtectionCategory.POPUP
        }
        if (action == PopupDecisionAction.BLOCK) {
            recordActionCompleted(category, originHost, destHost, destinationUrl, reasonText, classification, "Blocked", confidence, eventType, nowMs)
        } else {
            recordDecisionOnly(originHost, destHost, destinationUrl, action, reasonText, confidence, eventType, classification, nowMs)
        }
        return PopupDecision(action, reasonText, confidence, eventType, classification)
    }

    fun evaluateRedirect(
        tabId: String,
        originUrl: String,
        destinationUrl: String,
        isRedirect: Boolean,
        hasGesture: Boolean,
        isMetaRefresh: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): PopupDecision {
        val decision = redirectEngine.evaluateRedirect(
            tabId = tabId,
            originUrl = originUrl,
            destinationUrl = destinationUrl,
            isRedirect = isRedirect,
            hasGesture = hasGesture,
            config = config,
            isMetaRefresh = isMetaRefresh,
            nowMs = nowMs
        )
        val originHost = normalize(UrlUtils.extractHost(originUrl))
        val destHost = normalize(UrlUtils.extractHost(destinationUrl))
        if (decision.action == PopupDecisionAction.BLOCK) {
            recordActionCompleted(
                category = ProtectionCategory.REDIRECT,
                originHost = originHost,
                destinationHost = destHost,
                destinationUrl = destinationUrl,
                reason = decision.reason,
                classification = decision.classification,
                result = "Blocked",
                confidence = decision.confidence,
                eventType = decision.eventType,
                nowMs = nowMs
            )
        } else if (decision.action == PopupDecisionAction.ASK_USER) {
            recordDecisionOnly(originHost, destHost, destinationUrl, decision.action, decision.reason, decision.confidence, decision.eventType, decision.classification, nowMs)
        }
        return decision
    }

    /**
     * Increments statistics ONLY after an action actually succeeded (blocked, dismissed, removed, neutralized).
     */
    fun recordActionCompleted(
        category: ProtectionCategory,
        originHost: String,
        destinationHost: String,
        destinationUrl: String,
        reason: String,
        classification: AdClassification,
        result: String,
        confidence: Int = 80,
        eventType: PopupEventType = categoryToEventType(category),
        nowMs: Long = System.currentTimeMillis()
    ) {
        blockedSessionCount.incrementAndGet()
        val prev = _stats.value
        _stats.value = when (category) {
            ProtectionCategory.POPUP -> prev.copy(blockedPopups = prev.blockedPopups + 1)
            ProtectionCategory.POP_UNDER -> prev.copy(blockedPopUnders = prev.blockedPopUnders + 1)
            ProtectionCategory.REDIRECT -> prev.copy(blockedRedirects = prev.blockedRedirects + 1)
            ProtectionCategory.NETWORK_AD -> prev.copy(blockedNetworkAds = prev.blockedNetworkAds + 1)
            ProtectionCategory.IN_PAGE_AD -> prev.copy(removedInPageAds = prev.removedInPageAds + 1)
            ProtectionCategory.OVERLAY -> prev.copy(dismissedOverlays = prev.dismissedOverlays + 1)
            ProtectionCategory.BANNER -> prev.copy(removedBanners = prev.removedBanners + 1)
            ProtectionCategory.CLICK_LAYER -> prev.copy(neutralizedClickLayers = prev.neutralizedClickLayers + 1)
            ProtectionCategory.VIDEO_AD -> prev.copy(blockedVideoAds = prev.blockedVideoAds + 1)
            ProtectionCategory.REPEATED_AD -> prev.copy(suppressedRepeatedAds = prev.suppressedRepeatedAds + 1)
        }
        val entry = PopupEventRecord(
            id = UUID.randomUUID().toString(),
            originHost = originHost.ifBlank { "unknown" },
            destinationHost = destinationHost.ifBlank { originHost.ifBlank { "unknown" } },
            destinationUrl = sanitizeForStorage(destinationUrl),
            reason = reason,
            action = PopupDecisionAction.BLOCK,
            eventType = eventType,
            confidence = confidence,
            timestampMs = nowMs,
            category = category,
            classification = classification,
            result = result
        )
        _recentEvents.value = (listOf(entry) + _recentEvents.value).take(MAX_EVENTS)
    }

    fun recordNetworkAdBlocked(pageHost: String, requestUrl: String, reason: String) {
        val reqHost = normalize(UrlUtils.extractHost(requestUrl))
        recordActionCompleted(
            category = ProtectionCategory.NETWORK_AD,
            originHost = normalize(pageHost),
            destinationHost = reqHost,
            destinationUrl = requestUrl,
            reason = reason,
            classification = AdClassification.CONFIRMED_AD,
            result = "Blocked",
            confidence = 95,
            eventType = PopupEventType.IN_PAGE_AD
        )
    }

    fun clearHistory() {
        _recentEvents.value = emptyList()
        _stats.value = ProtectionStats()
        recentAttemptsByOrigin.clear()
        allowOnceTokens.clear()
        redirectEngine.clearAll()
        blockedSessionCount.set(0)
    }

    fun clearTab(tabId: String) {
        redirectEngine.clearTab(tabId)
    }

    private fun recordDecisionOnly(
        originHost: String,
        destHost: String,
        destUrl: String,
        action: PopupDecisionAction,
        reason: String,
        confidence: Int,
        eventType: PopupEventType,
        classification: AdClassification,
        nowMs: Long
    ): PopupDecision {
        val entry = PopupEventRecord(
            id = UUID.randomUUID().toString(),
            originHost = originHost.ifBlank { "unknown" },
            destinationHost = destHost.ifBlank { "unknown" },
            destinationUrl = sanitizeForStorage(destUrl),
            reason = reason,
            action = action,
            eventType = eventType,
            confidence = confidence,
            timestampMs = nowMs,
            category = if (eventType == PopupEventType.POP_UNDER) ProtectionCategory.POP_UNDER else ProtectionCategory.POPUP,
            classification = classification,
            result = if (action == PopupDecisionAction.ALLOW) "Allowed" else "Prompted"
        )
        _recentEvents.value = (listOf(entry) + _recentEvents.value).take(MAX_EVENTS)
        return PopupDecision(action, reason, confidence, eventType, classification)
    }

    private fun categoryToEventType(category: ProtectionCategory): PopupEventType = when (category) {
        ProtectionCategory.POPUP -> PopupEventType.JS_POPUP
        ProtectionCategory.POP_UNDER -> PopupEventType.POP_UNDER
        ProtectionCategory.REDIRECT -> PopupEventType.AUTO_REDIRECT
        ProtectionCategory.NETWORK_AD -> PopupEventType.IN_PAGE_AD
        ProtectionCategory.IN_PAGE_AD -> PopupEventType.IN_PAGE_AD
        ProtectionCategory.OVERLAY -> PopupEventType.OVERLAY
        ProtectionCategory.BANNER -> PopupEventType.BANNER
        ProtectionCategory.CLICK_LAYER -> PopupEventType.CLICK_LAYER
        ProtectionCategory.VIDEO_AD -> PopupEventType.VIDEO_AD
        ProtectionCategory.REPEATED_AD -> PopupEventType.IN_PAGE_AD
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

    private fun sanitizeForStorage(url: String): String =
        url.substringBefore('#').substringBefore('?').take(220)

    private fun normalize(raw: String): String =
        raw.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore(':').removePrefix("www.")

    companion object {
        private const val BURST_WINDOW_MS = 10_000L
        private const val ALLOW_ONCE_TTL_MS = 30_000L
        private const val MAX_EVENTS = 150
    }
}
