package com.example.core

import com.example.data.AdBlockRuleEntity

data class BlockDecision(
    val shouldBlock: Boolean,
    val reason: String? = null
)

class ContentBlocker {

    private val defaultBlockedDomains = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "ads.pubmatic.com",
        "adnxs.com",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "scorecardresearch.com",
        "quantserve.com",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "ads-twitter.com",
        "analytics.tiktok.com",
        "connect.facebook.net",
        "pixel.facebook.com",
        "moatads.com",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "amazon-adsystem.com",
        "advertising.com",
        "yieldmo.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "adroll.com",
        "revcontent.com",
        "mgid.com",
        "bing.com/bat",
        "bat.bing.com",
        "app-measurement.com",
        "sentry.io",
        "bugsnag.com",
        "branch.io",
        "adjust.com",
        "appsflyer.com",
        "amplitude.com",
        "chartbeat.net",
        "newrelic.com",
        "nr-data.net"
    )

    @Volatile
    private var customRules: List<AdBlockRuleEntity> = emptyList()

    fun updateCustomRules(rules: List<AdBlockRuleEntity>) {
        customRules = rules.filter { it.enabled }
    }

    fun evaluateRequest(requestUrl: String, pageHost: String, blockingEnabled: Boolean): BlockDecision {
        if (!blockingEnabled) return BlockDecision(false)
        val requestHost = UrlUtils.extractHost(requestUrl).lowercase()
        if (requestHost.isEmpty()) return BlockDecision(false)

        // Allow first-party main document hosts unless explicitly blocked by user rule
        val lowerUrl = requestUrl.lowercase()

        for (rule in customRules) {
            if (rule.ruleType == "DOMAIN") {
                val pattern = rule.pattern.lowercase().trim()
                if (pattern.isNotEmpty() && (
                        requestHost == pattern ||
                            requestHost.endsWith(".$pattern") ||
                            lowerUrl.contains(pattern)
                        )
                ) {
                    if (rule.hostScope.isBlank() || pageHost.equals(rule.hostScope, ignoreCase = true) ||
                        pageHost.endsWith(".${rule.hostScope}", ignoreCase = true)
                    ) {
                        return BlockDecision(true, "Custom rule: ${rule.pattern}")
                    }
                }
            }
        }

        // Skip blocking first-party domain against built-in tracker list
        if (pageHost.isNotEmpty() && (requestHost == pageHost.lowercase() || requestHost.endsWith(".${pageHost.lowercase()}"))) {
            return BlockDecision(false)
        }

        for (blocked in defaultBlockedDomains) {
            if (requestHost == blocked || requestHost.endsWith(".$blocked") || lowerUrl.contains("://$blocked")) {
                return BlockDecision(true, "Tracker/Ad: $blocked")
            }
        }

        return BlockDecision(false)
    }

    fun buildCssHidingScript(pageHost: String): String? {
        val selectors = customRules
            .filter {
                it.ruleType == "CSS_SELECTOR" &&
                    it.pattern.isNotBlank() &&
                    (it.hostScope.isBlank() || pageHost.equals(it.hostScope, ignoreCase = true) ||
                        pageHost.endsWith(".${it.hostScope}", ignoreCase = true))
            }
            .map { it.pattern.replace("'", "").replace("\n", " ").trim() }

        if (selectors.isEmpty()) return null
        val combined = selectors.joinToString(", ")
        return """
            (function(){
                var id = 'growzer-custom-cosmetic-filter';
                var existing = document.getElementById(id);
                if (!existing) {
                    var style = document.createElement('style');
                    style.id = id;
                    style.textContent = '$combined { display: none !important; visibility: hidden !important; }';
                    (document.head || document.documentElement).appendChild(style);
                }
            })();
        """.trimIndent()
    }

    fun ruleCount(): Int = defaultBlockedDomains.size + customRules.size
}
