package com.example.privacy.dns

import java.net.URI

enum class DnsProtocol(val id: String, val label: String, val shortLabel: String) {
    DOH("doh", "DNS-over-HTTPS (DoH)", "DoH"),
    DOT("dot", "DNS-over-TLS (DoT)", "DoT"),
    SYSTEM("system", "Standard System DNS", "System");

    companion object {
        fun fromId(id: String): DnsProtocol = entries.firstOrNull { it.id == id } ?: DOH
    }
}

enum class DnsMode(val id: String, val label: String, val description: String) {
    AUTOMATIC("automatic", "Automatic", "Select a healthy encrypted DNS resolver and monitor availability"),
    PROVIDER("provider", "Provider", "Select a predefined encrypted DNS provider from the catalog"),
    CUSTOM("custom", "Custom", "Configure your own DoH endpoint URL or DoT hostname");

    companion object {
        fun fromId(id: String): DnsMode = entries.firstOrNull { it.id == id } ?: AUTOMATIC
    }
}

enum class DnsFallbackPolicy(val id: String, val label: String, val description: String) {
    STRICT("strict", "Strict Mode (Fail Closed)", "Never fall back to unencrypted DNS; return error if encrypted DNS fails"),
    ENCRYPTED_THEN_SYSTEM("encrypted_then_system", "Encrypted First", "Try encrypted DNS first; allow system DNS fallback only if unreachable"),
    AUTO_BEST("auto_best", "Automatic", "Prefer healthy encrypted DNS providers and transparently report any fallback");

    companion object {
        fun fromId(id: String): DnsFallbackPolicy = entries.firstOrNull { it.id == id } ?: ENCRYPTED_THEN_SYSTEM
    }
}

/**
 * Officially documented Control D Free DNS resolver profiles.
 * Source: https://controld.com/free-dns
 */
enum class ControlDProfile(
    val id: String,
    val label: String,
    val description: String,
    val dohUrl: String,
    val dotHostname: String,
    val ipv4Addresses: List<String>,
    val ipv6Addresses: List<String>,
    val upstreamBlockedCategories: Set<DnsFilterCategory>
) {
    UNFILTERED(
        id = "p0",
        label = "Unfiltered (p0)",
        description = "Pure encrypted DNS resolution with no provider filtering",
        dohUrl = "https://freedns.controld.com/p0",
        dotHostname = "p0.freedns.controld.com",
        ipv4Addresses = listOf("76.76.2.0", "76.76.10.0"),
        ipv6Addresses = listOf("2606:1a40::0", "2606:1a40:1::0"),
        upstreamBlockedCategories = emptySet()
    ),
    MALWARE(
        id = "p1",
        label = "Malware (p1)",
        description = "Blocks known malware and dangerous phishing sites",
        dohUrl = "https://freedns.controld.com/p1",
        dotHostname = "p1.freedns.controld.com",
        ipv4Addresses = listOf("76.76.2.1", "76.76.10.1"),
        ipv6Addresses = listOf("2606:1a40::1", "2606:1a40:1::1"),
        upstreamBlockedCategories = setOf(DnsFilterCategory.MALWARE, DnsFilterCategory.PHISHING)
    ),
    ADS_AND_TRACKING(
        id = "p2",
        label = "Ads & Tracking (p2)",
        description = "Blocks malware, advertisements, and cross-site trackers",
        dohUrl = "https://freedns.controld.com/p2",
        dotHostname = "p2.freedns.controld.com",
        ipv4Addresses = listOf("76.76.2.2", "76.76.10.2"),
        ipv6Addresses = listOf("2606:1a40::2", "2606:1a40:1::2"),
        upstreamBlockedCategories = setOf(
            DnsFilterCategory.MALWARE,
            DnsFilterCategory.PHISHING,
            DnsFilterCategory.ADVERTISEMENTS,
            DnsFilterCategory.TRACKING
        )
    ),
    SOCIAL(
        id = "p3",
        label = "Social (p3)",
        description = "Blocks major social media platforms and apps",
        dohUrl = "https://freedns.controld.com/p3",
        dotHostname = "p3.freedns.controld.com",
        ipv4Addresses = listOf("76.76.2.3", "76.76.10.3"),
        ipv6Addresses = listOf("2606:1a40::3", "2606:1a40:1::3"),
        upstreamBlockedCategories = setOf(DnsFilterCategory.SOCIAL_NETWORKS)
    ),
    FAMILY(
        id = "family",
        label = "Family Friendly",
        description = "Blocks malware, ads, trackers, adult content, and drugs",
        dohUrl = "https://freedns.controld.com/family",
        dotHostname = "family.freedns.controld.com",
        ipv4Addresses = listOf("76.76.2.4", "76.76.10.4"),
        ipv6Addresses = listOf("2606:1a40::4", "2606:1a40:1::4"),
        upstreamBlockedCategories = setOf(
            DnsFilterCategory.MALWARE,
            DnsFilterCategory.PHISHING,
            DnsFilterCategory.ADVERTISEMENTS,
            DnsFilterCategory.TRACKING,
            DnsFilterCategory.ADULT_CONTENT
        )
    ),
    UNCENSORED(
        id = "uncensored",
        label = "Uncensored",
        description = "Unfiltered resolver designed to bypass DNS censorship",
        dohUrl = "https://freedns.controld.com/uncensored",
        dotHostname = "uncensored.freedns.controld.com",
        ipv4Addresses = listOf("76.76.2.5", "76.76.10.5"),
        ipv6Addresses = listOf("2606:1a40::5", "2606:1a40:1::5"),
        upstreamBlockedCategories = emptySet()
    );

    companion object {
        val bootstrapIps: List<String> = listOf("76.76.2.11", "76.76.10.11", "2606:1a40::11", "2606:1a40:1::11")
        fun fromId(id: String): ControlDProfile = entries.firstOrNull { it.id == id } ?: ADS_AND_TRACKING
    }
}

/**
 * Control D-inspired DNS filtering categories for optional local DNS-level domain filtering.
 * Clearly distinguished from upstream provider filtering and AdBlock URL/cosmetic filtering.
 */
enum class DnsFilterCategory(val id: String, val label: String, val description: String) {
    ADVERTISEMENTS("ads", "Advertisements", "Ad-serving and sponsored network domains"),
    TRACKING("tracking", "Tracking", "Cross-site tracking pixels and telemetry hosts"),
    MALWARE("malware", "Malware", "Known malicious payload and botnet domains"),
    PHISHING("phishing", "Phishing", "Known credential phishing and scam endpoints"),
    CRYPTOMINING("cryptomining", "Cryptomining", "In-browser cryptocurrency mining scripts"),
    SOCIAL_NETWORKS("social", "Social Networks", "Major social media platforms and widgets"),
    GAMBLING("gambling", "Gambling", "Online betting and casino domains"),
    ADULT_CONTENT("adult", "Adult Content", "Explicit adult content domains"),
    CUSTOM_DOMAINS("custom", "Custom Domain Blocking", "User-specified DNS-level blocked domains");

    companion object {
        fun fromId(id: String): DnsFilterCategory? = entries.firstOrNull { it.id == id }
        fun defaultEnabled(): Set<DnsFilterCategory> = setOf(MALWARE, PHISHING, CRYPTOMINING)
    }
}

enum class DnsProviderPreset(
    val id: String,
    val label: String,
    val description: String,
    val dohUrl: String,
    val dotHostname: String,
    val bootstrapIps: List<String>,
    val docsUrl: String,
    val supportsFiltering: Boolean = false,
    val upstreamCategories: Set<DnsFilterCategory> = emptySet()
) {
    CONTROLD(
        id = "controld",
        label = "Control D",
        description = "Featured resolver with verified Free DNS profiles (p0–p3, Family, Uncensored)",
        dohUrl = "https://freedns.controld.com/p2",
        dotHostname = "p2.freedns.controld.com",
        bootstrapIps = ControlDProfile.bootstrapIps,
        docsUrl = "https://controld.com/free-dns",
        supportsFiltering = true,
        upstreamCategories = ControlDProfile.ADS_AND_TRACKING.upstreamBlockedCategories
    ),
    CLOUDFLARE(
        id = "cloudflare",
        label = "Cloudflare DNS",
        description = "Fast, privacy-first anycast resolver (1.1.1.1)",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        dotHostname = "one.one.one.one",
        bootstrapIps = listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001"),
        docsUrl = "https://developers.cloudflare.com/1.1.1.1/"
    ),
    GOOGLE(
        id = "google",
        label = "Google Public DNS",
        description = "Global anycast resolver (8.8.8.8)",
        dohUrl = "https://dns.google/dns-query",
        dotHostname = "dns.google",
        bootstrapIps = listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888", "2001:4860:4860::8844"),
        docsUrl = "https://developers.google.com/speed/public-dns/docs/doh"
    ),
    QUAD9(
        id = "quad9",
        label = "Quad9",
        description = "Malware-blocking resolver with DNSSEC (9.9.9.9)",
        dohUrl = "https://dns.quad9.net/dns-query",
        dotHostname = "dns.quad9.net",
        bootstrapIps = listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe"),
        docsUrl = "https://www.quad9.net/service/service-addresses-and-features/",
        supportsFiltering = true,
        upstreamCategories = setOf(DnsFilterCategory.MALWARE, DnsFilterCategory.PHISHING)
    ),
    ADGUARD(
        id = "adguard",
        label = "AdGuard DNS",
        description = "Default resolver blocking ads, trackers, and phishing",
        dohUrl = "https://dns.adguard-dns.com/dns-query",
        dotHostname = "dns.adguard-dns.com",
        bootstrapIps = listOf("94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff"),
        docsUrl = "https://adguard-dns.io/en/public-dns.html",
        supportsFiltering = true,
        upstreamCategories = setOf(
            DnsFilterCategory.ADVERTISEMENTS,
            DnsFilterCategory.TRACKING,
            DnsFilterCategory.MALWARE,
            DnsFilterCategory.PHISHING
        )
    ),
    NEXTDNS(
        id = "nextdns",
        label = "NextDNS",
        description = "Cloud DNS firewall (use Custom mode for your profile ID)",
        dohUrl = "https://dns.nextdns.io",
        dotHostname = "dns.nextdns.io",
        bootstrapIps = listOf("45.90.28.0", "45.90.30.0", "2a07:a8c0::"),
        docsUrl = "https://nextdns.io/",
        supportsFiltering = true,
        upstreamCategories = emptySet()
    ),
    CUSTOM(
        id = "custom",
        label = "Custom Provider",
        description = "User-specified DoH URL (incl. Control D custom ID) or DoT hostname",
        dohUrl = "",
        dotHostname = "",
        bootstrapIps = emptyList(),
        docsUrl = "https://controld.com/"
    );

    companion object {
        fun fromId(id: String): DnsProviderPreset = entries.firstOrNull { it.id == id } ?: CONTROLD
    }
}

data class DnsConfig(
    val enabled: Boolean = false,
    val mode: DnsMode = DnsMode.AUTOMATIC,
    val protocol: DnsProtocol = DnsProtocol.DOH,
    val providerPreset: DnsProviderPreset = DnsProviderPreset.CONTROLD,
    val controlDProfile: ControlDProfile = ControlDProfile.ADS_AND_TRACKING,
    val customDohUrl: String = "",
    val customDotHostname: String = "",
    val fallbackPolicy: DnsFallbackPolicy = DnsFallbackPolicy.ENCRYPTED_THEN_SYSTEM,
    val supportIpv4: Boolean = true,
    val supportIpv6: Boolean = true,
    val cacheEnabled: Boolean = true,
    val webViewProxyEnabled: Boolean = true,
    val localDnsFilterEnabled: Boolean = false,
    val dnsFilterCategories: Set<DnsFilterCategory> = DnsFilterCategory.defaultEnabled(),
    val dnsCustomBlockedDomains: Set<String> = emptySet()
) {
    val activeProviderLabel: String
        get() = when {
            !enabled -> "Disabled (System DNS)"
            mode == DnsMode.AUTOMATIC -> "Automatic (${providerPreset.label}${controlDSuffix()})"
            mode == DnsMode.CUSTOM -> "Custom (${protocol.shortLabel})"
            else -> "${providerPreset.label}${controlDSuffix()}"
        }

    private fun controlDSuffix(): String =
        if (providerPreset == DnsProviderPreset.CONTROLD && mode != DnsMode.CUSTOM) {
            " • ${controlDProfile.id}"
        } else ""

    val activeDohUrl: String
        get() = when {
            mode == DnsMode.CUSTOM -> customDohUrl.trim()
            providerPreset == DnsProviderPreset.CONTROLD -> controlDProfile.dohUrl
            else -> providerPreset.dohUrl
        }

    val activeDotHostname: String
        get() = when {
            mode == DnsMode.CUSTOM -> customDotHostname.trim()
            providerPreset == DnsProviderPreset.CONTROLD -> controlDProfile.dotHostname
            else -> providerPreset.dotHostname
        }

    val activeEndpointDisplay: String
        get() = when {
            !enabled || protocol == DnsProtocol.SYSTEM -> "OS Default Resolver"
            protocol == DnsProtocol.DOH -> activeDohUrl.ifBlank { "Not configured" }
            protocol == DnsProtocol.DOT -> activeDotHostname.ifBlank { "Not configured" }.let {
                if (it == "Not configured") it else "tls://$it:853"
            }
            else -> "OS Default Resolver"
        }

    /**
     * Masks potential private resolver tokens/IDs (e.g., Control D custom URLs or NextDNS IDs)
     * so credentials never leak into logs or diagnostic summaries.
     */
    val maskedEndpointDisplay: String
        get() = DnsSanitizer.maskEndpoint(activeEndpointDisplay)

    val activeBootstrapIps: List<String>
        get() = when {
            mode == DnsMode.CUSTOM -> emptyList()
            providerPreset == DnsProviderPreset.CONTROLD ->
                controlDProfile.ipv4Addresses + controlDProfile.ipv6Addresses + ControlDProfile.bootstrapIps
            else -> providerPreset.bootstrapIps
        }

    val activeUpstreamCategories: Set<DnsFilterCategory>
        get() = when {
            !enabled || mode == DnsMode.CUSTOM || protocol == DnsProtocol.SYSTEM -> emptySet()
            providerPreset == DnsProviderPreset.CONTROLD -> controlDProfile.upstreamBlockedCategories
            else -> providerPreset.upstreamCategories
        }
}

object DnsSanitizer {
    private val knownPublicPaths = setOf("dns-query", "resolve", "p0", "p1", "p2", "p3", "family", "uncensored")

    fun maskEndpoint(raw: String): String {
        if (raw.isBlank() || raw == "OS Default Resolver" || raw == "Not configured") return raw
        return if (raw.startsWith("https://", ignoreCase = true)) {
            runCatching {
                val uri = URI(raw)
                val host = uri.host ?: return "https://***"
                val port = if (uri.port != -1) ":${uri.port}" else ""
                val pathSegments = (uri.path ?: "").split('/').filter { it.isNotEmpty() }
                val maskedPath = if (pathSegments.isEmpty()) {
                    ""
                } else {
                    "/" + pathSegments.joinToString("/") { seg ->
                        if (seg.lowercase() in knownPublicPaths) seg else "***"
                    }
                }
                val maskedQuery = if (!uri.query.isNullOrBlank()) "?***" else ""
                "https://$host$port$maskedPath$maskedQuery"
            }.getOrDefault("https://***")
        } else if (raw.startsWith("tls://", ignoreCase = true)) {
            val hostPart = raw.removePrefix("tls://").substringBefore(':')
            val labels = hostPart.split('.')
            if (labels.size >= 4 && hostPart.endsWith(".dns.nextdns.io", ignoreCase = true)) {
                "tls://***.dns.nextdns.io:853"
            } else if (labels.size >= 4 && hostPart.endsWith(".dns.controld.com", ignoreCase = true)) {
                "tls://***.dns.controld.com:853"
            } else {
                raw
            }
        } else {
            raw
        }
    }

    fun redactMessage(message: String?): String? {
        if (message.isNullOrBlank()) return message
        return message.replace(Regex("https://[^\\s]+")) { match -> maskEndpoint(match.value) }
    }
}

enum class DnsConnectionState(val label: String) {
    DISABLED("Disabled"),
    SYSTEM_DEFAULT("System Default"),
    CONNECTING("Testing…"),
    CONNECTED("Connected"),
    DEGRADED_FALLBACK("Fallback Active"),
    FAILED("Connection Failed")
}

enum class WebViewDnsCoverageState(val label: String, val detail: String) {
    DISABLED("Disabled", "WebView uses default OS DNS resolution"),
    UNSUPPORTED("Unsupported", "WebView ProxyController API unavailable on this device"),
    CONFIGURING("Configuring…", "Binding local loopback proxy to WebView"),
    CONFIGURED_AWAITING_TRAFFIC("Proxy Ready", "Loopback proxy bound; load a page to verify traffic"),
    VERIFIED_ACTIVE("Verified Active", "WebView navigation routed through Growzer loopback proxy"),
    ERROR("Proxy Error", "Local loopback proxy failed to bind or apply")
}

data class ProxyStatsSnapshot(
    val isRunning: Boolean = false,
    val boundPort: Int = 0,
    val requestsServed: Long = 0L,
    val connectTunnels: Long = 0L,
    val dnsFailures: Long = 0L,
    val localFilterBlocks: Long = 0L,
    val upstreamFilterBlocks: Long = 0L,
    val rejectedLoopback: Long = 0L,
    val lastError: String? = null
)

data class DnsDiagnosticsSnapshot(
    val providerLabel: String = "Disabled (System DNS)",
    val protocolLabel: String = "System",
    val maskedEndpoint: String = "OS Default Resolver",
    val connectionState: DnsConnectionState = DnsConnectionState.DISABLED,
    val webViewCoverage: WebViewDnsCoverageState = WebViewDnsCoverageState.DISABLED,
    val okHttpCovered: Boolean = false,
    val downloadManagerCovered: Boolean = false,
    val filterUpdatesCovered: Boolean = false,
    val proxyPort: Int = 0,
    val proxyRequestsServed: Long = 0L,
    val proxyConnectTunnels: Long = 0L,
    val proxyDnsFailures: Long = 0L,
    val localFilterBlocks: Long = 0L,
    val upstreamFilterBlocks: Long = 0L,
    val ipv4Enabled: Boolean = true,
    val ipv6Enabled: Boolean = true,
    val lastIpv4Count: Int = 0,
    val lastIpv6Count: Int = 0,
    val lastLatencyMs: Long? = null,
    val cacheEnabled: Boolean = true,
    val cacheEntryCount: Int = 0,
    val cacheHits: Long = 0L,
    val cacheMisses: Long = 0L,
    val fallbackEvents: Long = 0L,
    val queryLoggingEnabled: Boolean = false,
    val systemDnsModified: Boolean = false,
    val lastError: String? = null
)

data class DnsStatusSnapshot(
    val state: DnsConnectionState = DnsConnectionState.DISABLED,
    val activeProviderLabel: String = "Disabled (System DNS)",
    val activeProtocol: DnsProtocol = DnsProtocol.SYSTEM,
    val activeEndpoint: String = "OS Default Resolver",
    val lastLatencyMs: Long? = null,
    val lastCheckedAtMs: Long? = null,
    val lastError: String? = null,
    val cacheEntryCount: Int = 0,
    val cacheHits: Long = 0L,
    val cacheMisses: Long = 0L,
    val fallbackEvents: Long = 0L,
    val lastIpv4Count: Int = 0,
    val lastIpv6Count: Int = 0,
    val resolvedProviderOverride: String? = null
)

data class DnsTestResult(
    val success: Boolean,
    val providerLabel: String,
    val protocol: DnsProtocol,
    val sampleHost: String,
    val latencyMs: Long,
    val ipv4Addresses: List<String> = emptyList(),
    val ipv6Addresses: List<String> = emptyList(),
    val usedFallback: Boolean = false,
    val errorMessage: String? = null
)

data class DnsValidationResult(
    val isValid: Boolean,
    val errorMessage: String? = null
)

object DnsValidator {
    private val hostnameRegex = Regex(
        "^(?=.{1,253}$)(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}$"
    )

    fun validateDohUrl(rawUrl: String): DnsValidationResult {
        val url = rawUrl.trim()
        if (url.isEmpty()) {
            return DnsValidationResult(false, "Enter a DNS-over-HTTPS URL (e.g. https://freedns.controld.com/p2).")
        }
        if (url.any { it.isWhitespace() }) {
            return DnsValidationResult(false, "DoH URL must not contain spaces.")
        }
        return try {
            val uri = URI(url)
            if (!"https".equals(uri.scheme, ignoreCase = true)) {
                return DnsValidationResult(false, "DoH endpoint must use HTTPS.")
            }
            val host = uri.host
            if (host.isNullOrBlank()) {
                return DnsValidationResult(false, "DoH URL is missing a valid hostname.")
            }
            if (!uri.userInfo.isNullOrBlank()) {
                return DnsValidationResult(false, "DoH URL must not embed credentials.")
            }
            if (!uri.fragment.isNullOrBlank()) {
                return DnsValidationResult(false, "DoH URL must not contain a fragment (#...).")
            }
            DnsValidationResult(true)
        } catch (_: Exception) {
            DnsValidationResult(false, "Malformed DoH URL.")
        }
    }

    fun validateDotHostname(rawHost: String): DnsValidationResult {
        val host = rawHost.trim()
        if (host.isEmpty()) {
            return DnsValidationResult(false, "Enter a DNS-over-TLS hostname (e.g. p2.freedns.controld.com).")
        }
        if (host.contains("://") || host.contains('/') || host.contains(':') || host.any { it.isWhitespace() }) {
            return DnsValidationResult(false, "Enter only the TLS hostname without scheme, port, or path.")
        }
        return if (hostnameRegex.matches(host)) {
            DnsValidationResult(true)
        } else {
            DnsValidationResult(false, "Enter a valid fully-qualified hostname.")
        }
    }

    fun validateDomainEntry(rawDomain: String): DnsValidationResult {
        val host = rawDomain.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').removePrefix("www.")
        if (host.isEmpty()) {
            return DnsValidationResult(false, "Enter a domain name (e.g. ads.example.com).")
        }
        return if (hostnameRegex.matches(host)) {
            DnsValidationResult(true)
        } else {
            DnsValidationResult(false, "Enter a valid domain name.")
        }
    }

    fun validateConfig(config: DnsConfig): DnsValidationResult {
        if (!config.enabled || config.protocol == DnsProtocol.SYSTEM) {
            return DnsValidationResult(true)
        }
        if (!config.supportIpv4 && !config.supportIpv6) {
            return DnsValidationResult(false, "Enable at least one address family (IPv4 or IPv6).")
        }
        if (config.mode == DnsMode.CUSTOM) {
            return when (config.protocol) {
                DnsProtocol.DOH -> validateDohUrl(config.customDohUrl)
                DnsProtocol.DOT -> validateDotHostname(config.customDotHostname)
                DnsProtocol.SYSTEM -> DnsValidationResult(true)
            }
        }
        return DnsValidationResult(true)
    }
}
