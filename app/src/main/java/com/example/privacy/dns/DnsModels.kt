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
    AUTOMATIC("automatic", "Automatic", "Use browser default DNS or best available encrypted resolver"),
    PROVIDER("provider", "Provider", "Select a predefined encrypted DNS provider"),
    CUSTOM("custom", "Custom", "Configure your own DoH endpoint URL or DoT hostname");

    companion object {
        fun fromId(id: String): DnsMode = entries.firstOrNull { it.id == id } ?: AUTOMATIC
    }
}

enum class DnsFallbackPolicy(val id: String, val label: String, val description: String) {
    STRICT("strict", "Strict (No Fallback)", "Fail closed if encrypted DNS is unreachable; prevents unencrypted leaks"),
    ENCRYPTED_THEN_SYSTEM("encrypted_then_system", "Encrypted → System", "Try encrypted DNS first; fall back to system DNS only on failure"),
    AUTO_BEST("auto_best", "Automatic Best", "Prefer encrypted DNS when healthy and seamlessly adapt to network state");

    companion object {
        fun fromId(id: String): DnsFallbackPolicy = entries.firstOrNull { it.id == id } ?: ENCRYPTED_THEN_SYSTEM
    }
}

enum class DnsProviderPreset(
    val id: String,
    val label: String,
    val description: String,
    val dohUrl: String,
    val dotHostname: String,
    val bootstrapIps: List<String>,
    val supportsFiltering: Boolean = false
) {
    CLOUDFLARE(
        id = "cloudflare",
        label = "Cloudflare DNS",
        description = "Fast, no-logs resolver (1.1.1.1)",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        dotHostname = "one.one.one.one",
        bootstrapIps = listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111")
    ),
    GOOGLE(
        id = "google",
        label = "Google Public DNS",
        description = "Global anycast resolver (8.8.8.8)",
        dohUrl = "https://dns.google/dns-query",
        dotHostname = "dns.google",
        bootstrapIps = listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888")
    ),
    QUAD9(
        id = "quad9",
        label = "Quad9",
        description = "Security-focused with malware blocking",
        dohUrl = "https://dns.quad9.net/dns-query",
        dotHostname = "dns.quad9.net",
        bootstrapIps = listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe"),
        supportsFiltering = true
    ),
    ADGUARD(
        id = "adguard",
        label = "AdGuard DNS",
        description = "Blocks ads, trackers, and phishing domains",
        dohUrl = "https://dns.adguard-dns.com/dns-query",
        dotHostname = "dns.adguard-dns.com",
        bootstrapIps = listOf("94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff"),
        supportsFiltering = true
    ),
    NEXTDNS(
        id = "nextdns",
        label = "NextDNS",
        description = "Configurable cloud DNS firewall",
        dohUrl = "https://dns.nextdns.io",
        dotHostname = "dns.nextdns.io",
        bootstrapIps = listOf("45.90.28.0", "45.90.30.0", "2a07:a8c0::"),
        supportsFiltering = true
    ),
    CUSTOM(
        id = "custom",
        label = "Custom Provider",
        description = "User-specified DoH URL or DoT hostname",
        dohUrl = "",
        dotHostname = "",
        bootstrapIps = emptyList()
    );

    companion object {
        fun fromId(id: String): DnsProviderPreset = entries.firstOrNull { it.id == id } ?: CLOUDFLARE
    }
}

data class DnsConfig(
    val enabled: Boolean = false,
    val mode: DnsMode = DnsMode.AUTOMATIC,
    val protocol: DnsProtocol = DnsProtocol.DOH,
    val providerPreset: DnsProviderPreset = DnsProviderPreset.CLOUDFLARE,
    val customDohUrl: String = "",
    val customDotHostname: String = "",
    val fallbackPolicy: DnsFallbackPolicy = DnsFallbackPolicy.ENCRYPTED_THEN_SYSTEM,
    val supportIpv6: Boolean = true,
    val cacheEnabled: Boolean = true
) {
    val activeProviderLabel: String
        get() = when {
            !enabled -> "Disabled (System DNS)"
            mode == DnsMode.AUTOMATIC -> "Automatic (${providerPreset.label})"
            mode == DnsMode.CUSTOM -> "Custom (${protocol.shortLabel})"
            else -> providerPreset.label
        }

    val activeDohUrl: String
        get() = when (mode) {
            DnsMode.CUSTOM -> customDohUrl.trim()
            else -> providerPreset.dohUrl
        }

    val activeDotHostname: String
        get() = when (mode) {
            DnsMode.CUSTOM -> customDotHostname.trim()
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

    val activeBootstrapIps: List<String>
        get() = if (mode == DnsMode.CUSTOM) emptyList() else providerPreset.bootstrapIps
}

enum class DnsConnectionState(val label: String) {
    DISABLED("Disabled"),
    SYSTEM_DEFAULT("System Default"),
    CONNECTING("Testing…"),
    CONNECTED("Connected"),
    DEGRADED_FALLBACK("Fallback Active"),
    FAILED("Connection Failed")
}

data class DnsStatusSnapshot(
    val state: DnsConnectionState = DnsConnectionState.DISABLED,
    val activeProviderLabel: String = "Disabled (System DNS)",
    val activeProtocol: DnsProtocol = DnsProtocol.SYSTEM,
    val activeEndpoint: String = "OS Default Resolver",
    val lastLatencyMs: Long? = null,
    val lastCheckedAtMs: Long? = null,
    val lastError: String? = null,
    val cacheEntryCount: Int = 0,
    val lastIpv4Count: Int = 0,
    val lastIpv6Count: Int = 0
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
            return DnsValidationResult(false, "Enter a DNS-over-HTTPS URL (e.g. https://dns.example/dns-query).")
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
            return DnsValidationResult(false, "Enter a DNS-over-TLS hostname (e.g. dns.quad9.net).")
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

    fun validateConfig(config: DnsConfig): DnsValidationResult {
        if (!config.enabled || config.mode == DnsMode.AUTOMATIC || config.protocol == DnsProtocol.SYSTEM) {
            return DnsValidationResult(true)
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
