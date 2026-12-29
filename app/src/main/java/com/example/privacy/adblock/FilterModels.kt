package com.example.privacy.adblock

enum class FilterCategory(val id: String, val label: String, val description: String) {
    GENERAL_ADS("general_ads", "General Ads", "Display banners, ad networks, and sponsored slots"),
    MOBILE_ADS("mobile_ads", "Mobile Ads", "Mobile-specific ad SDKs and interstitial networks"),
    TRACKING("tracking", "Tracking Protection", "Cross-site tracking pixels and fingerprinting hosts"),
    ANALYTICS("analytics", "Analytics Blocking", "Telemetry, session replay, and analytics beacons"),
    MALICIOUS("malicious", "Malicious Domains", "Known phishing, scam, and cryptojacking endpoints"),
    SOCIAL("social", "Social Trackers", "Embedded social widgets and tracking pixels"),
    ANNOYANCES("annoyances", "Annoyances & Popups", "Popunders, push prompts, and intrusive overlays"),
    COOKIE_NOTICES("cookie_notices", "Cookie Notices", "Cosmetic hiding rules for consent banners"),
    CUSTOM_LISTS("custom_lists", "Custom Filter Lists", "User-added subscription lists and custom rules");

    companion object {
        fun fromId(id: String): FilterCategory = entries.firstOrNull { it.id == id } ?: GENERAL_ADS
        fun allEnabled(): Set<FilterCategory> = entries.toSet()
    }
}

enum class PrivacyPreset(val id: String, val label: String, val description: String) {
    DNS_ONLY("dns_only", "Private DNS Only", "Encrypted DNS enabled, ad blocking disabled"),
    ADBLOCK_ONLY("adblock_only", "Ad Blocking Only", "Full filter engine enabled, system DNS"),
    DNS_AND_ADBLOCK("dns_and_adblock", "DNS + Ad Blocking", "Encrypted DNS with ad & tracker filtering"),
    TRACKING_ONLY("tracking_only", "Tracking Only", "Block trackers, analytics, and social beacons"),
    ALL_PROTECTIONS("all_protections", "All Protections", "Encrypted DNS + all 9 filtering categories"),
    CUSTOM("custom", "Custom", "Individually tailored DNS & filtering setup");

    companion object {
        fun fromId(id: String): PrivacyPreset = entries.firstOrNull { it.id == id } ?: ALL_PROTECTIONS
    }
}

data class AdBlockConfig(
    val masterEnabled: Boolean = true,
    val trackingProtectionEnabled: Boolean = true,
    val annoyanceBlockingEnabled: Boolean = true,
    val autoUpdateEnabled: Boolean = true,
    val enabledCategories: Set<FilterCategory> = FilterCategory.allEnabled(),
    val activePreset: PrivacyPreset = PrivacyPreset.ADBLOCK_ONLY
) {
    fun isCategoryActive(category: FilterCategory): Boolean {
        if (!masterEnabled) return false
        if (category !in enabledCategories) return false
        if (!trackingProtectionEnabled && (category == FilterCategory.TRACKING || category == FilterCategory.ANALYTICS || category == FilterCategory.SOCIAL)) {
            return false
        }
        if (!annoyanceBlockingEnabled && (category == FilterCategory.ANNOYANCES || category == FilterCategory.COOKIE_NOTICES)) {
            return false
        }
        return true
    }
}

enum class FilterDecisionStage {
    DISABLED,
    WHITELIST,
    EXCEPTION_RULE,
    DOMAIN_BLOCK,
    URL_RULE,
    ALLOW
}

data class BlockDecision(
    val shouldBlock: Boolean,
    val reason: String? = null,
    val category: FilterCategory? = null,
    val matchedRule: String? = null,
    val stage: FilterDecisionStage = FilterDecisionStage.ALLOW
)

data class NetworkRule(
    val rawRule: String,
    val domain: String? = null,
    val urlPattern: String? = null,
    val domainAnchored: Boolean = false,
    val category: FilterCategory = FilterCategory.GENERAL_ADS,
    val thirdPartyOnly: Boolean = false,
    val firstPartyOnly: Boolean = false,
    val includeDomains: Set<String> = emptySet(),
    val excludeDomains: Set<String> = emptySet(),
    val isException: Boolean = false,
    val sourceId: String = "builtin"
) {
    val isPureDomainRule: Boolean
        get() = domain != null && urlPattern == null && includeDomains.isEmpty() && excludeDomains.isEmpty()
}

data class CosmeticRule(
    val rawRule: String,
    val selector: String,
    val includeDomains: Set<String> = emptySet(),
    val excludeDomains: Set<String> = emptySet(),
    val isException: Boolean = false,
    val category: FilterCategory = FilterCategory.GENERAL_ADS,
    val sourceId: String = "builtin"
)

data class ParseResult(
    val networkRules: List<NetworkRule>,
    val cosmeticRules: List<CosmeticRule>,
    val skippedCount: Int,
    val duplicateCount: Int,
    val unsafeSkippedCount: Int
)

data class RuleValidationResult(
    val isValid: Boolean,
    val ruleSummary: String = "",
    val errorMessage: String? = null
)

data class FilterSubscriptionPreset(
    val id: String,
    val name: String,
    val url: String,
    val category: FilterCategory,
    val description: String,
    val defaultEnabled: Boolean
)

data class PrivacyStatsSnapshot(
    val totalBlocked: Long = 0L,
    val adsBlocked: Long = 0L,
    val trackersBlocked: Long = 0L,
    val analyticsBlocked: Long = 0L,
    val maliciousBlocked: Long = 0L,
    val socialBlocked: Long = 0L,
    val annoyancesBlocked: Long = 0L,
    val cookieNoticesBlocked: Long = 0L,
    val activeListsCount: Int = 0,
    val loadedRuleCount: Int = 0,
    val lastFilterUpdateMs: Long = 0L
)

object FilterListCatalog {
    val builtInSubscriptions: List<FilterSubscriptionPreset> = listOf(
        FilterSubscriptionPreset(
            id = "easylist",
            name = "EasyList",
            url = "https://easylist.to/easylist/easylist.txt",
            category = FilterCategory.GENERAL_ADS,
            description = "Primary community ad-blocking list (ABP format)",
            defaultEnabled = true
        ),
        FilterSubscriptionPreset(
            id = "easyprivacy",
            name = "EasyPrivacy",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            category = FilterCategory.TRACKING,
            description = "Blocks tracking pixels, beacons, and telemetry",
            defaultEnabled = true
        ),
        FilterSubscriptionPreset(
            id = "adguard_base",
            name = "AdGuard Base Filter",
            url = "https://filters.adtidy.org/extension/chromium/filters/2.txt",
            category = FilterCategory.GENERAL_ADS,
            description = "Comprehensive AdGuard advertisement filter",
            defaultEnabled = false
        ),
        FilterSubscriptionPreset(
            id = "adguard_tracking",
            name = "AdGuard Tracking Protection",
            url = "https://filters.adtidy.org/extension/chromium/filters/3.txt",
            category = FilterCategory.TRACKING,
            description = "Blocks counters, analytics, and cross-site trackers",
            defaultEnabled = false
        ),
        FilterSubscriptionPreset(
            id = "adguard_mobile",
            name = "AdGuard Mobile Ads Filter",
            url = "https://filters.adtidy.org/extension/chromium/filters/11.txt",
            category = FilterCategory.MOBILE_ADS,
            description = "Targeted mobile web advertising networks",
            defaultEnabled = true
        ),
        FilterSubscriptionPreset(
            id = "peter_lowe",
            name = "Peter Lowe's Ad & Tracking List",
            url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
            category = FilterCategory.ANALYTICS,
            description = "Lightweight hosts-format ad and tracking domains",
            defaultEnabled = true
        )
    )
}
