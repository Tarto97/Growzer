package com.example.privacy.dns

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Browser-level Private DNS resolver implementing OkHttp's Dns interface.
 *
 * Covers:
 * - OkHttp controlled HTTP stack (filter subscription updates, probes)
 * - DownloadCoordinator (inherits [controlledHttpClient])
 * - LocalDnsProxyServer (bridges Android WebView via androidx.webkit.ProxyController)
 *
 * Security & privacy guarantees:
 * - DoH (RFC 8484 POST application/dns-message) & DoT (RFC 7858 port 853) with strict TLS checks
 * - TTL-bounded in-memory DNS cache (zero query history logging by default)
 * - Redacts potential custom resolver IDs/tokens from errors & diagnostic summaries
 * - Strict Mode fails closed without falling back to unencrypted system DNS
 * - Never modifies Android system-wide Private DNS or other applications
 */
class PrivateDnsManager : Dns {

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val dnsMessageMediaType = "application/dns-message".toMediaType()
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val txIdGen = AtomicInteger(1)
    private val cacheHits = AtomicLong(0L)
    private val cacheMisses = AtomicLong(0L)
    private val fallbackEvents = AtomicLong(0L)

    @Volatile
    private var currentConfig: DnsConfig = DnsConfig()

    private val _status = MutableStateFlow(DnsStatusSnapshot())
    val status: StateFlow<DnsStatusSnapshot> = _status.asStateFlow()

    // Dedicated bootstrap resolver so DoH/DoT endpoints never recurse through themselves
    private val bootstrapDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val cfg = currentConfig
            if (cfg.mode != DnsMode.CUSTOM) {
                val activeDohHost = runCatching { URI(cfg.activeDohUrl.ifBlank { "https://invalid" }).host }.getOrNull()
                if (hostname.equals(activeDohHost, ignoreCase = true) ||
                    hostname.equals(cfg.activeDotHostname, ignoreCase = true)
                ) {
                    val ips = cfg.activeBootstrapIps.mapNotNull { ip ->
                        runCatching { InetAddress.getByName(ip) }.getOrNull()
                    }
                    if (ips.isNotEmpty()) return ips
                }
                // Check fallback catalog presets too (for AUTO_BEST health failover)
                DnsProviderPreset.entries.forEach { preset ->
                    if (preset != DnsProviderPreset.CUSTOM) {
                        val pHost = runCatching { URI(preset.dohUrl).host }.getOrNull()
                        if (hostname.equals(pHost, ignoreCase = true) ||
                            hostname.equals(preset.dotHostname, ignoreCase = true)
                        ) {
                            val ips = preset.bootstrapIps.mapNotNull { ip ->
                                runCatching { InetAddress.getByName(ip) }.getOrNull()
                            }
                            if (ips.isNotEmpty()) return ips
                        }
                    }
                }
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val dohHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(bootstrapDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * Controlled OkHttp client for Growzer subsystems (filter updates, downloads, diagnostics).
     * Routes DNS lookups through this PrivateDnsManager while preserving standard TLS validation.
     */
    val controlledHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(this)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun updateConfig(config: DnsConfig) {
        val changedEndpoint = config.enabled != currentConfig.enabled ||
            config.mode != currentConfig.mode ||
            config.protocol != currentConfig.protocol ||
            config.providerPreset != currentConfig.providerPreset ||
            config.controlDProfile != currentConfig.controlDProfile ||
            config.customDohUrl != currentConfig.customDohUrl ||
            config.customDotHostname != currentConfig.customDotHostname ||
            config.supportIpv4 != currentConfig.supportIpv4 ||
            config.supportIpv6 != currentConfig.supportIpv6

        currentConfig = config
        if (changedEndpoint) {
            clearCache()
        }

        val state = when {
            !config.enabled -> DnsConnectionState.DISABLED
            config.protocol == DnsProtocol.SYSTEM -> DnsConnectionState.SYSTEM_DEFAULT
            changedEndpoint -> DnsConnectionState.CONNECTING
            else -> _status.value.state.takeIf {
                it == DnsConnectionState.CONNECTED || it == DnsConnectionState.DEGRADED_FALLBACK
            } ?: DnsConnectionState.CONNECTING
        }
        _status.value = _status.value.copy(
            state = state,
            activeProviderLabel = config.activeProviderLabel,
            activeProtocol = if (config.enabled) config.protocol else DnsProtocol.SYSTEM,
            activeEndpoint = config.maskedEndpointDisplay,
            cacheEntryCount = cache.size,
            cacheHits = cacheHits.get(),
            cacheMisses = cacheMisses.get(),
            fallbackEvents = fallbackEvents.get(),
            lastError = if (!config.enabled || changedEndpoint) null else _status.value.lastError,
            resolvedProviderOverride = if (changedEndpoint) null else _status.value.resolvedProviderOverride
        )
    }

    fun currentUpstreamCategories(): Set<DnsFilterCategory> = currentConfig.activeUpstreamCategories

    fun clearCache() {
        cache.clear()
        cacheHits.set(0L)
        cacheMisses.set(0L)
        _status.value = _status.value.copy(
            cacheEntryCount = 0,
            cacheHits = 0L,
            cacheMisses = 0L
        )
    }

    fun buildDiagnostics(
        webViewCoverage: WebViewDnsCoverageState,
        proxyStats: ProxyStatsSnapshot,
        downloadManagerCovered: Boolean = true,
        filterUpdatesCovered: Boolean = true
    ): DnsDiagnosticsSnapshot {
        val cfg = currentConfig
        val snap = _status.value
        val encryptedActive = cfg.enabled && cfg.protocol != DnsProtocol.SYSTEM
        return DnsDiagnosticsSnapshot(
            providerLabel = cfg.activeProviderLabel,
            protocolLabel = if (cfg.enabled) cfg.protocol.label else "System Default",
            maskedEndpoint = cfg.maskedEndpointDisplay,
            connectionState = snap.state,
            webViewCoverage = webViewCoverage,
            okHttpCovered = encryptedActive,
            downloadManagerCovered = encryptedActive && downloadManagerCovered,
            filterUpdatesCovered = encryptedActive && filterUpdatesCovered,
            proxyPort = proxyStats.boundPort,
            proxyRequestsServed = proxyStats.requestsServed,
            proxyConnectTunnels = proxyStats.connectTunnels,
            proxyDnsFailures = proxyStats.dnsFailures,
            localFilterBlocks = proxyStats.localFilterBlocks,
            upstreamFilterBlocks = proxyStats.upstreamFilterBlocks,
            ipv4Enabled = cfg.supportIpv4,
            ipv6Enabled = cfg.supportIpv6,
            lastIpv4Count = snap.lastIpv4Count,
            lastIpv6Count = snap.lastIpv6Count,
            lastLatencyMs = snap.lastLatencyMs,
            cacheEnabled = cfg.cacheEnabled,
            cacheEntryCount = cache.size,
            cacheHits = cacheHits.get(),
            cacheMisses = cacheMisses.get(),
            fallbackEvents = fallbackEvents.get(),
            queryLoggingEnabled = false,
            systemDnsModified = false,
            lastError = snap.lastError ?: proxyStats.lastError
        )
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim()
        if (cleanHost.isEmpty()) throw UnknownHostException("Empty hostname")

        if (isIpLiteral(cleanHost)) {
            return listOf(InetAddress.getByName(cleanHost))
        }

        val cfg = currentConfig
        if (!cfg.enabled || cfg.protocol == DnsProtocol.SYSTEM) {
            return Dns.SYSTEM.lookup(cleanHost)
        }

        val cacheKey = "${cleanHost.lowercase()}|v4=${cfg.supportIpv4}|v6=${cfg.supportIpv6}"
        if (cfg.cacheEnabled) {
            val cached = cache[cacheKey]
            if (cached != null && cached.expiresAtMs > System.currentTimeMillis() && cached.addresses.isNotEmpty()) {
                cacheHits.incrementAndGet()
                return cached.addresses
            }
            cacheMisses.incrementAndGet()
        }

        val started = System.nanoTime()
        return try {
            val (addresses, ttlSec, usedProviderLabel) = resolveWithPolicy(cleanHost, cfg)
            if (addresses.isEmpty()) {
                throw UnknownHostException("Encrypted DNS returned no records for $cleanHost")
            }
            if (cfg.cacheEnabled) {
                putCache(cacheKey, addresses, ttlSec)
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            recordSuccess(cfg, elapsedMs, addresses, usedProviderLabel)
            addresses
        } catch (e: Exception) {
            val safeError = DnsSanitizer.redactMessage(e.message) ?: "Encrypted DNS lookup failed"
            val isAuthoritativeNegative = e is UnknownHostException &&
                (safeError.contains("NXDOMAIN", ignoreCase = true) || safeError.contains("no records", ignoreCase = true))
            if (isAuthoritativeNegative || cfg.fallbackPolicy == DnsFallbackPolicy.STRICT) {
                if (!isAuthoritativeNegative) {
                    recordFailure(cfg, "$safeError (strict mode — no fallback)")
                }
                throw UnknownHostException(
                    if (isAuthoritativeNegative) safeError else "Strict Private DNS failed: $safeError"
                )
            }
            try {
                val fallback = filterAddressFamilies(Dns.SYSTEM.lookup(cleanHost), cfg)
                    .ifEmpty { Dns.SYSTEM.lookup(cleanHost) }
                fallbackEvents.incrementAndGet()
                val elapsedMs = (System.nanoTime() - started) / 1_000_000L
                _status.value = _status.value.copy(
                    state = DnsConnectionState.DEGRADED_FALLBACK,
                    activeProviderLabel = cfg.activeProviderLabel,
                    activeProtocol = cfg.protocol,
                    activeEndpoint = cfg.maskedEndpointDisplay,
                    lastLatencyMs = elapsedMs,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = "Fell back to system DNS: $safeError",
                    cacheEntryCount = cache.size,
                    cacheHits = cacheHits.get(),
                    cacheMisses = cacheMisses.get(),
                    fallbackEvents = fallbackEvents.get()
                )
                fallback
            } catch (fallbackErr: Exception) {
                recordFailure(cfg, DnsSanitizer.redactMessage(fallbackErr.message) ?: safeError)
                throw UnknownHostException("DNS resolution failed for $cleanHost")
            }
        }
    }

    suspend fun testConnection(sampleHost: String = "example.com"): DnsTestResult = withContext(Dispatchers.IO) {
        val cfg = currentConfig
        _status.value = _status.value.copy(
            state = DnsConnectionState.CONNECTING,
            activeProviderLabel = cfg.activeProviderLabel,
            activeEndpoint = cfg.maskedEndpointDisplay,
            lastError = null
        )

        val validation = DnsValidator.validateConfig(cfg)
        if (!validation.isValid) {
            val err = validation.errorMessage ?: "Invalid DNS configuration"
            recordFailure(cfg, err)
            return@withContext DnsTestResult(
                success = false,
                providerLabel = cfg.activeProviderLabel,
                protocol = cfg.protocol,
                sampleHost = sampleHost,
                latencyMs = 0L,
                errorMessage = err
            )
        }

        val started = System.nanoTime()
        return@withContext try {
            val (resolved, _, usedProvider) = if (!cfg.enabled || cfg.protocol == DnsProtocol.SYSTEM) {
                Triple(filterAddressFamilies(Dns.SYSTEM.lookup(sampleHost), cfg), 60L, "System DNS")
            } else {
                resolveWithPolicy(sampleHost, cfg)
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            val ipv4 = resolved.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
            val ipv6 = resolved.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress }

            if (!cfg.enabled) {
                _status.value = _status.value.copy(
                    state = DnsConnectionState.DISABLED,
                    lastLatencyMs = elapsedMs,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastIpv4Count = ipv4.size,
                    lastIpv6Count = ipv6.size,
                    lastError = null,
                    cacheEntryCount = cache.size,
                    cacheHits = cacheHits.get(),
                    cacheMisses = cacheMisses.get(),
                    fallbackEvents = fallbackEvents.get()
                )
            } else {
                recordSuccess(cfg, elapsedMs, resolved, usedProvider)
            }

            DnsTestResult(
                success = resolved.isNotEmpty(),
                providerLabel = usedProvider,
                protocol = if (cfg.enabled) cfg.protocol else DnsProtocol.SYSTEM,
                sampleHost = sampleHost,
                latencyMs = elapsedMs,
                ipv4Addresses = ipv4,
                ipv6Addresses = ipv6
            )
        } catch (e: Exception) {
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            val safeError = DnsSanitizer.redactMessage(e.message) ?: "Encrypted DNS unreachable"
            val allowFallback = cfg.enabled && cfg.fallbackPolicy != DnsFallbackPolicy.STRICT
            if (allowFallback) {
                val fallback = runCatching {
                    filterAddressFamilies(Dns.SYSTEM.lookup(sampleHost), cfg)
                }.getOrNull().orEmpty()
                if (fallback.isNotEmpty()) fallbackEvents.incrementAndGet()
                _status.value = _status.value.copy(
                    state = if (fallback.isNotEmpty()) DnsConnectionState.DEGRADED_FALLBACK else DnsConnectionState.FAILED,
                    lastLatencyMs = elapsedMs,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = safeError,
                    fallbackEvents = fallbackEvents.get()
                )
                DnsTestResult(
                    success = fallback.isNotEmpty(),
                    providerLabel = cfg.activeProviderLabel,
                    protocol = cfg.protocol,
                    sampleHost = sampleHost,
                    latencyMs = elapsedMs,
                    ipv4Addresses = fallback.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress },
                    ipv6Addresses = fallback.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress },
                    usedFallback = true,
                    errorMessage = "Encrypted resolver failed ($safeError); used system DNS fallback."
                )
            } else {
                recordFailure(cfg, safeError)
                DnsTestResult(
                    success = false,
                    providerLabel = cfg.activeProviderLabel,
                    protocol = cfg.protocol,
                    sampleHost = sampleHost,
                    latencyMs = elapsedMs,
                    errorMessage = safeError
                )
            }
        }
    }

    private fun resolveWithPolicy(hostname: String, cfg: DnsConfig): Triple<List<InetAddress>, Long, String> {
        val primaryResult = try {
            val (addrs, ttl) = when (cfg.protocol) {
                DnsProtocol.DOH -> resolveViaDoh(hostname, cfg.activeDohUrl, cfg)
                DnsProtocol.DOT -> resolveViaDot(hostname, cfg.activeDotHostname, cfg)
                DnsProtocol.SYSTEM -> filterAddressFamilies(Dns.SYSTEM.lookup(hostname), cfg) to 60L
            }
            return Triple(addrs, ttl, cfg.activeProviderLabel)
        } catch (e: Exception) {
            if (cfg.fallbackPolicy != DnsFallbackPolicy.AUTO_BEST || cfg.mode == DnsMode.CUSTOM) {
                throw e
            }
            e
        }

        // AUTO_BEST mode tries healthy backup encrypted providers before system DNS
        val backups = listOf(DnsProviderPreset.CONTROLD, DnsProviderPreset.CLOUDFLARE, DnsProviderPreset.QUAD9)
            .filter { it != cfg.providerPreset }

        var lastError: Exception = primaryResult
        for (backup in backups) {
            try {
                val (addrs, ttl) = when (cfg.protocol) {
                    DnsProtocol.DOH -> resolveViaDoh(hostname, backup.dohUrl, cfg)
                    DnsProtocol.DOT -> resolveViaDot(hostname, backup.dotHostname, cfg)
                    DnsProtocol.SYSTEM -> break
                }
                if (addrs.isNotEmpty()) {
                    fallbackEvents.incrementAndGet()
                    return Triple(addrs, ttl, "${backup.label} (Encrypted Backup)")
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError
    }

    private fun resolveViaDoh(hostname: String, dohUrl: String, cfg: DnsConfig): Pair<List<InetAddress>, Long> {
        val check = DnsValidator.validateDohUrl(dohUrl)
        if (!check.isValid) throw IllegalArgumentException(check.errorMessage ?: "Invalid DoH URL")

        val results = mutableListOf<InetAddress>()
        var minTtl = Long.MAX_VALUE
        val types = buildQueryTypes(cfg)
        var firstError: Exception? = null

        for (type in types) {
            try {
                val queryBytes = DnsWireCodec.encodeQuery(hostname, type, txIdGen.incrementAndGet() and 0xFFFF)
                val request = Request.Builder()
                    .url(dohUrl)
                    .header("Accept", "application/dns-message")
                    .post(queryBytes.toRequestBody(dnsMessageMediaType))
                    .build()

                dohHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("DoH HTTP ${response.code}")
                    }
                    val bodyBytes = response.body?.bytes()
                        ?: throw IllegalStateException("Empty DoH response")
                    val decoded = DnsWireCodec.decodeResponse(bodyBytes)
                    if (decoded.rcode == 0 && decoded.addresses.isNotEmpty()) {
                        results.addAll(decoded.addresses)
                        minTtl = minOf(minTtl, decoded.minTtlSeconds)
                    } else if (decoded.rcode == 3 && type == types.first()) {
                        throw UnknownHostException("NXDOMAIN for $hostname")
                    }
                }
            } catch (e: UnknownHostException) {
                throw e
            } catch (e: Exception) {
                if (firstError == null) firstError = e
            }
        }

        if (results.isEmpty() && firstError != null) throw firstError
        return results to (if (minTtl == Long.MAX_VALUE) 60L else minTtl)
    }

    private fun resolveViaDot(hostname: String, dotHost: String, cfg: DnsConfig): Pair<List<InetAddress>, Long> {
        val check = DnsValidator.validateDotHostname(dotHost)
        if (!check.isValid) throw IllegalArgumentException(check.errorMessage ?: "Invalid DoT hostname")

        val resolvedAddr = bootstrapDns.lookup(dotHost).firstOrNull()
            ?: InetAddress.getByName(dotHost)
        val results = mutableListOf<InetAddress>()
        var minTtl = Long.MAX_VALUE
        val types = buildQueryTypes(cfg)

        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val rawSocket = factory.createSocket() as SSLSocket
        rawSocket.use { socket ->
            val params = socket.sslParameters
            params.serverNames = listOf(SNIHostName(dotHost))
            socket.sslParameters = params
            socket.soTimeout = 5000
            socket.connect(InetSocketAddress(resolvedAddr, 853), 5000)
            socket.startHandshake()

            val verified = HttpsURLConnection.getDefaultHostnameVerifier()
                .verify(dotHost, socket.session)
            if (!verified) {
                throw SSLPeerUnverifiedException("DoT TLS certificate mismatch for $dotHost")
            }

            val output = DataOutputStream(socket.outputStream)
            val input = DataInputStream(socket.inputStream)

            for (type in types) {
                val query = DnsWireCodec.encodeQuery(hostname, type, txIdGen.incrementAndGet() and 0xFFFF)
                output.writeShort(query.size)
                output.write(query)
                output.flush()

                val respLen = input.readUnsignedShort()
                if (respLen <= 0 || respLen > 4096) throw IllegalStateException("Invalid DoT frame size")
                val resp = ByteArray(respLen)
                input.readFully(resp)
                val decoded = DnsWireCodec.decodeResponse(resp)
                if (decoded.rcode == 0 && decoded.addresses.isNotEmpty()) {
                    results.addAll(decoded.addresses)
                    minTtl = minOf(minTtl, decoded.minTtlSeconds)
                }
            }
        }

        return results to (if (minTtl == Long.MAX_VALUE) 60L else minTtl)
    }

    private fun buildQueryTypes(cfg: DnsConfig): List<Int> = buildList {
        if (cfg.supportIpv4) add(DnsWireCodec.TYPE_A)
        if (cfg.supportIpv6) add(DnsWireCodec.TYPE_AAAA)
        if (isEmpty()) add(DnsWireCodec.TYPE_A)
    }

    private fun filterAddressFamilies(addresses: List<InetAddress>, cfg: DnsConfig): List<InetAddress> =
        addresses.filter { addr ->
            (cfg.supportIpv4 && addr is Inet4Address) || (cfg.supportIpv6 && addr is Inet6Address)
        }

    private fun putCache(key: String, addresses: List<InetAddress>, ttlSeconds: Long) {
        if (cache.size >= 256) {
            val now = System.currentTimeMillis()
            cache.entries.removeIf { it.value.expiresAtMs <= now }
            if (cache.size >= 256) {
                cache.clear()
            }
        }
        cache[key] = CacheEntry(
            addresses = addresses,
            expiresAtMs = System.currentTimeMillis() + ttlSeconds * 1000L
        )
    }

    private fun recordSuccess(
        cfg: DnsConfig,
        elapsedMs: Long,
        addresses: List<InetAddress>,
        usedProviderLabel: String
    ) {
        val v4 = addresses.count { it is Inet4Address }
        val v6 = addresses.count { it is Inet6Address }
        _status.value = DnsStatusSnapshot(
            state = DnsConnectionState.CONNECTED,
            activeProviderLabel = usedProviderLabel,
            activeProtocol = cfg.protocol,
            activeEndpoint = cfg.maskedEndpointDisplay,
            lastLatencyMs = elapsedMs,
            lastCheckedAtMs = System.currentTimeMillis(),
            lastError = null,
            cacheEntryCount = cache.size,
            cacheHits = cacheHits.get(),
            cacheMisses = cacheMisses.get(),
            fallbackEvents = fallbackEvents.get(),
            lastIpv4Count = v4,
            lastIpv6Count = v6,
            resolvedProviderOverride = if (usedProviderLabel != cfg.activeProviderLabel) usedProviderLabel else null
        )
    }

    private fun recordFailure(cfg: DnsConfig, error: String) {
        _status.value = DnsStatusSnapshot(
            state = DnsConnectionState.FAILED,
            activeProviderLabel = cfg.activeProviderLabel,
            activeProtocol = cfg.protocol,
            activeEndpoint = cfg.maskedEndpointDisplay,
            lastLatencyMs = null,
            lastCheckedAtMs = System.currentTimeMillis(),
            lastError = DnsSanitizer.redactMessage(error),
            cacheEntryCount = cache.size,
            cacheHits = cacheHits.get(),
            cacheMisses = cacheMisses.get(),
            fallbackEvents = fallbackEvents.get()
        )
    }

    private fun isIpLiteral(value: String): Boolean {
        return value.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || value.contains(':')
    }
}
