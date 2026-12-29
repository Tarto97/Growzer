package com.example.privacy.adblock

import com.example.core.UrlUtils
import com.example.data.AdBlockRuleEntity
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Independent, modular Ad Blocking & Tracking Protection engine.
 *
 * Components:
 * - [WhitelistManager] (permanent & temporary site exceptions)
 * - [DomainBlockingManager] (O(labels) indexed domain & exception lookup)
 * - [UrlRequestInterceptor] (wildcard/separator URL rules with third-party & domain scope)
 * - [CosmeticFilteringEngine] (host-scoped, sanitized CSS hiding script generator)
 * - [FilteringStatisticsManager] (lock-free atomic per-category and per-host counters)
 *
 * Predictable evaluation priority:
 * 1. Master switch & user-defined whitelist / exceptions (`@@`)
 * 2. Domain-level blocking (indexed lookup)
 * 3. URL pattern filtering rules
 * 4. Cosmetic filtering (separate call on page finished)
 * 5. Allow request
 */
class AdBlockEngine {

    val whitelistManager = WhitelistManager()
    val domainManager = DomainBlockingManager()
    val urlInterceptor = UrlRequestInterceptor()
    val cosmeticEngine = CosmeticFilteringEngine()
    val statsManager = FilteringStatisticsManager()

    @Volatile
    private var config: AdBlockConfig = AdBlockConfig()

    @Volatile
    private var customNetworkRules: List<NetworkRule> = emptyList()

    @Volatile
    private var customCosmeticRules: List<CosmeticRule> = emptyList()

    @Volatile
    private var subscriptionNetworkRules: List<NetworkRule> = emptyList()

    @Volatile
    private var subscriptionCosmeticRules: List<CosmeticRule> = emptyList()

    @Volatile
    private var activeSubscriptionCount: Int = 0

    @Volatile
    private var lastFilterUpdateMs: Long = 0L

    private val builtInDomainMap: Map<String, FilterCategory> = mapOf(
        // GENERAL_ADS
        "doubleclick.net" to FilterCategory.GENERAL_ADS,
        "googlesyndication.com" to FilterCategory.GENERAL_ADS,
        "googleadservices.com" to FilterCategory.GENERAL_ADS,
        "adservice.google.com" to FilterCategory.GENERAL_ADS,
        "pagead2.googlesyndication.com" to FilterCategory.GENERAL_ADS,
        "ads.pubmatic.com" to FilterCategory.GENERAL_ADS,
        "adnxs.com" to FilterCategory.GENERAL_ADS,
        "criteo.com" to FilterCategory.GENERAL_ADS,
        "criteo.net" to FilterCategory.GENERAL_ADS,
        "taboola.com" to FilterCategory.GENERAL_ADS,
        "outbrain.com" to FilterCategory.GENERAL_ADS,
        "rubiconproject.com" to FilterCategory.GENERAL_ADS,
        "openx.net" to FilterCategory.GENERAL_ADS,
        "casalemedia.com" to FilterCategory.GENERAL_ADS,
        "amazon-adsystem.com" to FilterCategory.GENERAL_ADS,
        "advertising.com" to FilterCategory.GENERAL_ADS,
        "yieldmo.com" to FilterCategory.GENERAL_ADS,
        "adroll.com" to FilterCategory.GENERAL_ADS,
        "revcontent.com" to FilterCategory.GENERAL_ADS,
        "mgid.com" to FilterCategory.GENERAL_ADS,
        "moatads.com" to FilterCategory.GENERAL_ADS,
        "media.net" to FilterCategory.GENERAL_ADS,
        "adsrvr.org" to FilterCategory.GENERAL_ADS,
        // MOBILE_ADS
        "applovin.com" to FilterCategory.MOBILE_ADS,
        "unityads.unity3d.com" to FilterCategory.MOBILE_ADS,
        "vungle.com" to FilterCategory.MOBILE_ADS,
        "inmobi.com" to FilterCategory.MOBILE_ADS,
        "chartboost.com" to FilterCategory.MOBILE_ADS,
        "ironsrc.com" to FilterCategory.MOBILE_ADS,
        "mopub.com" to FilterCategory.MOBILE_ADS,
        "adcolony.com" to FilterCategory.MOBILE_ADS,
        "tapjoy.com" to FilterCategory.MOBILE_ADS,
        "smaato.net" to FilterCategory.MOBILE_ADS,
        // TRACKING
        "scorecardresearch.com" to FilterCategory.TRACKING,
        "quantserve.com" to FilterCategory.TRACKING,
        "branch.io" to FilterCategory.TRACKING,
        "adjust.com" to FilterCategory.TRACKING,
        "appsflyer.com" to FilterCategory.TRACKING,
        "bat.bing.com" to FilterCategory.TRACKING,
        "demdex.net" to FilterCategory.TRACKING,
        "bluekai.com" to FilterCategory.TRACKING,
        "rlcdn.com" to FilterCategory.TRACKING,
        // ANALYTICS
        "google-analytics.com" to FilterCategory.ANALYTICS,
        "googletagmanager.com" to FilterCategory.ANALYTICS,
        "hotjar.com" to FilterCategory.ANALYTICS,
        "mixpanel.com" to FilterCategory.ANALYTICS,
        "segment.io" to FilterCategory.ANALYTICS,
        "segment.com" to FilterCategory.ANALYTICS,
        "app-measurement.com" to FilterCategory.ANALYTICS,
        "amplitude.com" to FilterCategory.ANALYTICS,
        "chartbeat.net" to FilterCategory.ANALYTICS,
        "newrelic.com" to FilterCategory.ANALYTICS,
        "nr-data.net" to FilterCategory.ANALYTICS,
        "fullstory.com" to FilterCategory.ANALYTICS,
        // SOCIAL
        "ads-twitter.com" to FilterCategory.SOCIAL,
        "analytics.tiktok.com" to FilterCategory.SOCIAL,
        "connect.facebook.net" to FilterCategory.SOCIAL,
        "pixel.facebook.com" to FilterCategory.SOCIAL,
        "px.ads.linkedin.com" to FilterCategory.SOCIAL,
        "ads.reddit.com" to FilterCategory.SOCIAL,
        "ct.pinterest.com" to FilterCategory.SOCIAL,
        // ANNOYANCES
        "popads.net" to FilterCategory.ANNOYANCES,
        "popcash.net" to FilterCategory.ANNOYANCES,
        "propellerads.com" to FilterCategory.ANNOYANCES,
        "pushcrew.com" to FilterCategory.ANNOYANCES,
        "onesignal.com" to FilterCategory.ANNOYANCES,
        // MALICIOUS
        "coinhive.com" to FilterCategory.MALICIOUS,
        "coin-hive.com" to FilterCategory.MALICIOUS,
        "cryptoloot.pro" to FilterCategory.MALICIOUS,
        "jsecoin.com" to FilterCategory.MALICIOUS,
        "minero.cc" to FilterCategory.MALICIOUS
    )

    private val builtInCosmeticRules: List<CosmeticRule> = listOf(
        CosmeticRule("##.adsbygoogle", ".adsbygoogle", category = FilterCategory.GENERAL_ADS, sourceId = "builtin"),
        CosmeticRule("##ins.adsbygoogle", "ins.adsbygoogle", category = FilterCategory.GENERAL_ADS, sourceId = "builtin"),
        CosmeticRule("##[id^=\"google_ads_iframe_\"]", "[id^=\"google_ads_iframe_\"]", category = FilterCategory.GENERAL_ADS, sourceId = "builtin"),
        CosmeticRule("##.taboola-widget", ".taboola-widget", category = FilterCategory.GENERAL_ADS, sourceId = "builtin"),
        CosmeticRule("##.outbrain-widget", ".outbrain-widget", category = FilterCategory.GENERAL_ADS, sourceId = "builtin"),
        CosmeticRule("##.onetrust-consent-sdk", ".onetrust-consent-sdk", category = FilterCategory.COOKIE_NOTICES, sourceId = "builtin"),
        CosmeticRule("##.qc-cmp2-container", ".qc-cmp2-container", category = FilterCategory.COOKIE_NOTICES, sourceId = "builtin"),
        CosmeticRule("##.cookie-consent-banner", ".cookie-consent-banner", category = FilterCategory.COOKIE_NOTICES, sourceId = "builtin"),
        CosmeticRule("##.fc-consent-root", ".fc-consent-root", category = FilterCategory.COOKIE_NOTICES, sourceId = "builtin")
    )

    init {
        rebuildIndexes()
    }

    fun updateConfig(newConfig: AdBlockConfig) {
        config = newConfig
    }

    fun getConfig(): AdBlockConfig = config

    fun updateWhitelist(permanentDomains: Set<String>, temporaryDomains: Set<String>) {
        whitelistManager.replaceAll(permanentDomains, temporaryDomains)
    }

    fun updateCustomRules(entities: List<AdBlockRuleEntity>) {
        val net = mutableListOf<NetworkRule>()
        val cos = mutableListOf<CosmeticRule>()

        entities.filter { it.enabled }.forEach { entity ->
            val scope = entity.hostScope.trim().lowercase().removePrefix("www.")
            val includes = if (scope.isNotBlank()) setOf(scope) else emptySet()
            when (entity.ruleType) {
                AdBlockRuleEntity.TYPE_CSS_SELECTOR -> {
                    val cleanSel = entity.pattern.trim()
                    if (cleanSel.isNotEmpty() && !cleanSel.contains('<') && !cleanSel.contains(';') && !cleanSel.contains('{')) {
                        cos.add(
                            CosmeticRule(
                                rawRule = if (scope.isNotBlank()) "$scope##$cleanSel" else "##$cleanSel",
                                selector = cleanSel,
                                includeDomains = includes,
                                category = FilterCategory.CUSTOM_LISTS,
                                sourceId = "custom_${entity.id}"
                            )
                        )
                    }
                }
                AdBlockRuleEntity.TYPE_DOMAIN -> {
                    val parsed = FilterRuleParser.parseSingleRule(entity.pattern, FilterCategory.CUSTOM_LISTS, "custom_${entity.id}")
                    parsed.networkRules.forEach { rule ->
                        net.add(
                            if (includes.isNotEmpty() && rule.includeDomains.isEmpty()) {
                                rule.copy(includeDomains = includes)
                            } else rule
                        )
                    }
                    cos.addAll(parsed.cosmeticRules)
                }
                else -> {
                    val parsed = FilterRuleParser.parseSingleRule(entity.pattern, FilterCategory.CUSTOM_LISTS, "custom_${entity.id}")
                    net.addAll(parsed.networkRules)
                    cos.addAll(parsed.cosmeticRules)
                }
            }
        }
        customNetworkRules = net
        customCosmeticRules = cos
        rebuildIndexes()
    }

    fun updateSubscriptionRules(
        networkRules: List<NetworkRule>,
        cosmeticRules: List<CosmeticRule>,
        activeCount: Int,
        lastUpdatedMs: Long
    ) {
        subscriptionNetworkRules = networkRules
        subscriptionCosmeticRules = cosmeticRules
        activeSubscriptionCount = activeCount
        lastFilterUpdateMs = lastUpdatedMs
        rebuildIndexes()
    }

    fun clearSubscriptionRules() {
        subscriptionNetworkRules = emptyList()
        subscriptionCosmeticRules = emptyList()
        activeSubscriptionCount = 0
        rebuildIndexes()
    }

    private fun rebuildIndexes() {
        val allNetwork = buildList {
            addAll(subscriptionNetworkRules)
            addAll(customNetworkRules)
        }
        val allCosmetic = buildList {
            addAll(builtInCosmeticRules)
            addAll(subscriptionCosmeticRules)
            addAll(customCosmeticRules)
        }
        domainManager.rebuild(builtInDomainMap, allNetwork)
        urlInterceptor.rebuild(allNetwork)
        cosmeticEngine.rebuild(allCosmetic)
    }

    fun evaluateRequest(
        requestUrl: String,
        pageHost: String,
        blockingEnabledForTab: Boolean = true
    ): BlockDecision {
        val cfg = config
        if (!cfg.masterEnabled || !blockingEnabledForTab) {
            return BlockDecision(false, stage = FilterDecisionStage.DISABLED)
        }

        val cleanPageHost = pageHost.lowercase().removePrefix("www.")
        val requestHost = UrlUtils.extractHost(requestUrl).lowercase().removePrefix("www.")
        if (requestHost.isEmpty()) return BlockDecision(false)

        // Priority 1a: Website whitelist (permanent or temporary)
        if (cleanPageHost.isNotEmpty() && whitelistManager.isWhitelisted(cleanPageHost)) {
            return BlockDecision(false, reason = "Whitelisted site", stage = FilterDecisionStage.WHITELIST)
        }

        val isThirdParty = cleanPageHost.isNotEmpty() &&
            requestHost != cleanPageHost &&
            !requestHost.endsWith(".$cleanPageHost")
        val lowerUrl = requestUrl.lowercase()

        // Priority 1b: Explicit exception rules (`@@`)
        domainManager.matchException(requestHost)?.let { ex ->
            return BlockDecision(false, reason = "Exception: ${ex.rawRule}", matchedRule = ex.rawRule, stage = FilterDecisionStage.EXCEPTION_RULE)
        }
        urlInterceptor.matchException(lowerUrl, requestHost, cleanPageHost, isThirdParty)?.let { ex ->
            return BlockDecision(false, reason = "Exception: ${ex.rawRule}", matchedRule = ex.rawRule, stage = FilterDecisionStage.EXCEPTION_RULE)
        }

        // Priority 2: Indexed domain-level blocking
        // Skip first-party built-in rules so websites don't break on self-hosted assets
        val domainDecision = domainManager.matchBlock(requestHost, isThirdParty, cfg)
        if (domainDecision != null) {
            statsManager.recordBlock(domainDecision.category ?: FilterCategory.GENERAL_ADS, cleanPageHost)
            return domainDecision
        }

        // Priority 3: URL pattern filtering rules
        val urlDecision = urlInterceptor.matchBlock(lowerUrl, requestHost, cleanPageHost, isThirdParty, cfg)
        if (urlDecision != null) {
            statsManager.recordBlock(urlDecision.category ?: FilterCategory.GENERAL_ADS, cleanPageHost)
            return urlDecision
        }

        // Priority 5: Allow
        return BlockDecision(false, stage = FilterDecisionStage.ALLOW)
    }

    /**
     * Priority 4: Build sanitized CSS cosmetic hiding script scoped strictly to the page host.
     */
    fun buildCssHidingScript(pageHost: String, blockingEnabledForTab: Boolean = true): String? {
        val cfg = config
        if (!cfg.masterEnabled || !blockingEnabledForTab) return null
        val cleanHost = pageHost.lowercase().removePrefix("www.")
        if (cleanHost.isEmpty() || whitelistManager.isWhitelisted(cleanHost)) return null
        return cosmeticEngine.buildScript(cleanHost, cfg)
    }

    fun ruleCount(): Int =
        domainManager.totalEntries() + urlInterceptor.totalRules() + cosmeticEngine.totalRules()

    fun isSiteWhitelisted(host: String): Boolean = whitelistManager.isWhitelisted(host)

    fun snapshotStats(): PrivacyStatsSnapshot = statsManager.snapshot(
        activeListsCount = activeSubscriptionCount,
        loadedRuleCount = ruleCount(),
        lastFilterUpdateMs = lastFilterUpdateMs
    )
}

class WhitelistManager {
    @Volatile
    private var permanentDomains: Set<String> = emptySet()

    @Volatile
    private var temporaryDomains: Set<String> = emptySet()

    fun replaceAll(permanent: Set<String>, temporary: Set<String>) {
        permanentDomains = permanent.map { normalize(it) }.filter { it.isNotBlank() }.toSet()
        temporaryDomains = temporary.map { normalize(it) }.filter { it.isNotBlank() }.toSet()
    }

    fun isWhitelisted(host: String): Boolean {
        val clean = normalize(host)
        if (clean.isEmpty()) return false
        return matchesSet(clean, permanentDomains) || matchesSet(clean, temporaryDomains)
    }

    private fun matchesSet(host: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var current = host
        while (true) {
            if (current in set) return true
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return false
    }

    private fun normalize(raw: String): String =
        raw.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("www.")
}

/**
 * O(labels) indexed domain lookup engine using HashMaps keyed by normalized domain.
 */
class DomainBlockingManager {
    private data class DomainEntry(
        val category: FilterCategory,
        val rawRule: String,
        val isBuiltIn: Boolean,
        val thirdPartyOnly: Boolean,
        val firstPartyOnly: Boolean
    )

    @Volatile
    private var blockedDomains: Map<String, DomainEntry> = emptyMap()

    @Volatile
    private var exceptionDomains: Map<String, NetworkRule> = emptyMap()

    fun rebuild(builtIn: Map<String, FilterCategory>, rules: List<NetworkRule>) {
        val blocks = HashMap<String, DomainEntry>(builtIn.size + rules.size)
        val exceptions = HashMap<String, NetworkRule>()

        builtIn.forEach { (domain, cat) ->
            blocks[domain.lowercase()] = DomainEntry(
                category = cat,
                rawRule = "||$domain^",
                isBuiltIn = true,
                thirdPartyOnly = true,
                firstPartyOnly = false
            )
        }
        for (rule in rules) {
            val d = rule.domain?.lowercase() ?: continue
            if (!rule.isPureDomainRule) continue
            if (rule.isException) {
                exceptions[d] = rule
            } else {
                blocks[d] = DomainEntry(
                    category = rule.category,
                    rawRule = rule.rawRule,
                    isBuiltIn = false,
                    thirdPartyOnly = rule.thirdPartyOnly,
                    firstPartyOnly = rule.firstPartyOnly
                )
            }
        }
        blockedDomains = blocks
        exceptionDomains = exceptions
    }

    fun matchException(requestHost: String): NetworkRule? {
        val exMap = exceptionDomains
        if (exMap.isEmpty()) return null
        var current = requestHost
        while (true) {
            exMap[current]?.let { return it }
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return null
    }

    fun matchBlock(
        requestHost: String,
        isThirdParty: Boolean,
        config: AdBlockConfig
    ): BlockDecision? {
        val map = blockedDomains
        var current = requestHost
        while (true) {
            val entry = map[current]
            if (entry != null && config.isCategoryActive(entry.category)) {
                val scopeOk = when {
                    entry.isBuiltIn && !isThirdParty -> false
                    entry.thirdPartyOnly && !isThirdParty -> false
                    entry.firstPartyOnly && isThirdParty -> false
                    else -> true
                }
                if (scopeOk) {
                    return BlockDecision(
                        shouldBlock = true,
                        reason = "${entry.category.label}: $current",
                        category = entry.category,
                        matchedRule = entry.rawRule,
                        stage = FilterDecisionStage.DOMAIN_BLOCK
                    )
                }
            }
            val dot = current.indexOf('.')
            if (dot == -1) break
            current = current.substring(dot + 1)
        }
        return null
    }

    fun totalEntries(): Int = blockedDomains.size + exceptionDomains.size
}

class UrlRequestInterceptor {
    @Volatile
    private var blockRules: List<NetworkRule> = emptyList()

    @Volatile
    private var exceptionRules: List<NetworkRule> = emptyList()

    fun rebuild(rules: List<NetworkRule>) {
        val scopedOrPattern = rules.filter { !it.isPureDomainRule }
        blockRules = scopedOrPattern.filterNot { it.isException }
        exceptionRules = scopedOrPattern.filter { it.isException }
    }

    fun matchException(
        lowerUrl: String,
        requestHost: String,
        pageHost: String,
        isThirdParty: Boolean
    ): NetworkRule? = exceptionRules.firstOrNull { matches(it, lowerUrl, requestHost, pageHost, isThirdParty) }

    fun matchBlock(
        lowerUrl: String,
        requestHost: String,
        pageHost: String,
        isThirdParty: Boolean,
        config: AdBlockConfig
    ): BlockDecision? {
        for (rule in blockRules) {
            if (!config.isCategoryActive(rule.category)) continue
            if (matches(rule, lowerUrl, requestHost, pageHost, isThirdParty)) {
                return BlockDecision(
                    shouldBlock = true,
                    reason = "${rule.category.label}: ${rule.rawRule}",
                    category = rule.category,
                    matchedRule = rule.rawRule,
                    stage = FilterDecisionStage.URL_RULE
                )
            }
        }
        return null
    }

    private fun matches(
        rule: NetworkRule,
        lowerUrl: String,
        requestHost: String,
        pageHost: String,
        isThirdParty: Boolean
    ): Boolean {
        if (rule.thirdPartyOnly && !isThirdParty) return false
        if (rule.firstPartyOnly && isThirdParty) return false
        if (rule.excludeDomains.any { hostMatches(pageHost, it) }) return false
        if (rule.includeDomains.isNotEmpty() && rule.includeDomains.none { hostMatches(pageHost, it) }) return false

        if (rule.domain != null && !(requestHost == rule.domain || requestHost.endsWith(".${rule.domain}"))) {
            return false
        }
        val pattern = rule.urlPattern ?: return rule.domain != null
        return if (pattern.contains('*')) {
            val parts = pattern.split('*').filter { it.isNotEmpty() }
            var idx = 0
            for (part in parts) {
                val found = lowerUrl.indexOf(part, idx)
                if (found == -1) return false
                idx = found + part.length
            }
            true
        } else {
            lowerUrl.contains(pattern)
        }
    }

    private fun hostMatches(host: String, ruleDomain: String): Boolean =
        host == ruleDomain || host.endsWith(".$ruleDomain")

    fun totalRules(): Int = blockRules.size + exceptionRules.size
}

class CosmeticFilteringEngine {
    @Volatile
    private var rules: List<CosmeticRule> = emptyList()

    fun rebuild(allRules: List<CosmeticRule>) {
        rules = allRules
    }

    fun buildScript(pageHost: String, config: AdBlockConfig): String? {
        val activeRules = rules.filter { config.isCategoryActive(it.category) }
        val excludedSelectors = activeRules
            .filter { it.isException && appliesToHost(it, pageHost) }
            .map { it.selector }
            .toSet()

        val selectors = activeRules
            .filter { !it.isException && appliesToHost(it, pageHost) && it.selector !in excludedSelectors }
            .map { it.selector }
            .distinct()
            .take(180)

        if (selectors.isEmpty()) return null
        val cssRule = selectors.joinToString(", ") { it.replace("\\", "").replace("'", "") }
        return """
            (function(){
                var id = 'growzer-cosmetic-filter';
                var existing = document.getElementById(id);
                if (!existing) {
                    existing = document.createElement('style');
                    existing.id = id;
                    (document.head || document.documentElement).appendChild(existing);
                }
                existing.textContent = '$cssRule { display: none !important; visibility: hidden !important; }';
            })();
        """.trimIndent()
    }

    private fun appliesToHost(rule: CosmeticRule, pageHost: String): Boolean {
        if (rule.excludeDomains.any { pageHost == it || pageHost.endsWith(".$it") }) return false
        return rule.includeDomains.isEmpty() ||
            rule.includeDomains.any { pageHost == it || pageHost.endsWith(".$it") }
    }

    fun totalRules(): Int = rules.size
}

class FilteringStatisticsManager {
    private val totalBlocked = AtomicLong(0L)
    private val adsBlocked = AtomicLong(0L)
    private val trackersBlocked = AtomicLong(0L)
    private val analyticsBlocked = AtomicLong(0L)
    private val maliciousBlocked = AtomicLong(0L)
    private val socialBlocked = AtomicLong(0L)
    private val annoyancesBlocked = AtomicLong(0L)
    private val cookieNoticesBlocked = AtomicLong(0L)
    private val perHostCounts = ConcurrentHashMap<String, AtomicLong>()

    fun seedFromPersisted(snapshot: PrivacyStatsSnapshot) {
        totalBlocked.set(snapshot.totalBlocked)
        adsBlocked.set(snapshot.adsBlocked)
        trackersBlocked.set(snapshot.trackersBlocked)
        analyticsBlocked.set(snapshot.analyticsBlocked)
        maliciousBlocked.set(snapshot.maliciousBlocked)
        socialBlocked.set(snapshot.socialBlocked)
        annoyancesBlocked.set(snapshot.annoyancesBlocked)
        cookieNoticesBlocked.set(snapshot.cookieNoticesBlocked)
    }

    fun recordBlock(category: FilterCategory, pageHost: String) {
        totalBlocked.incrementAndGet()
        when (category) {
            FilterCategory.GENERAL_ADS, FilterCategory.MOBILE_ADS, FilterCategory.CUSTOM_LISTS -> adsBlocked.incrementAndGet()
            FilterCategory.TRACKING -> trackersBlocked.incrementAndGet()
            FilterCategory.ANALYTICS -> analyticsBlocked.incrementAndGet()
            FilterCategory.MALICIOUS -> maliciousBlocked.incrementAndGet()
            FilterCategory.SOCIAL -> socialBlocked.incrementAndGet()
            FilterCategory.ANNOYANCES -> annoyancesBlocked.incrementAndGet()
            FilterCategory.COOKIE_NOTICES -> cookieNoticesBlocked.incrementAndGet()
        }
        if (pageHost.isNotBlank()) {
            perHostCounts.computeIfAbsent(pageHost) { AtomicLong(0L) }.incrementAndGet()
        }
    }

    fun reset() {
        totalBlocked.set(0L)
        adsBlocked.set(0L)
        trackersBlocked.set(0L)
        analyticsBlocked.set(0L)
        maliciousBlocked.set(0L)
        socialBlocked.set(0L)
        annoyancesBlocked.set(0L)
        cookieNoticesBlocked.set(0L)
        perHostCounts.clear()
    }

    fun blockedForHost(host: String): Long = perHostCounts[host]?.get() ?: 0L

    fun snapshot(
        activeListsCount: Int,
        loadedRuleCount: Int,
        lastFilterUpdateMs: Long
    ): PrivacyStatsSnapshot = PrivacyStatsSnapshot(
        totalBlocked = totalBlocked.get(),
        adsBlocked = adsBlocked.get(),
        trackersBlocked = trackersBlocked.get(),
        analyticsBlocked = analyticsBlocked.get(),
        maliciousBlocked = maliciousBlocked.get(),
        socialBlocked = socialBlocked.get(),
        annoyancesBlocked = annoyancesBlocked.get(),
        cookieNoticesBlocked = cookieNoticesBlocked.get(),
        activeListsCount = activeListsCount,
        loadedRuleCount = loadedRuleCount,
        lastFilterUpdateMs = lastFilterUpdateMs
    )
}
