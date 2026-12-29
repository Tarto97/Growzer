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
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Browser-level Private DNS resolver implementing OkHttp's Dns interface.
 *
 * Supports:
 * - DNS-over-HTTPS (RFC 8484 wire format over HTTPS POST with strict TLS verification)
 * - DNS-over-TLS (RFC 7858 port 853 with strict endpoint hostname verification)
 * - TTL-bounded in-memory DNS cache (no DNS query history logged by default)
 * - Strict (fail-closed) vs Encrypted->System fallback policies
 * - IPv4 (A) and IPv6 (AAAA) resolution
 *
 * Scope note: Android WebView uses Chromium's internal network stack and does not expose
 * a public per-WebView DNS resolver hook. This manager governs Growzer's controlled OkHttp
 * stack (filter subscription downloads, download manager, and DNS diagnostics) without
 * requiring VPN permissions or HTTPS MITM interception.
 */
class PrivateDnsManager : Dns {

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val dnsMessageMediaType = "application/dns-message".toMediaType()
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val txIdGen = AtomicInteger(1)

    @Volatile
    private var currentConfig: DnsConfig = DnsConfig()

    private val _status = MutableStateFlow(DnsStatusSnapshot())
    val status: StateFlow<DnsStatusSnapshot> = _status.asStateFlow()

    // Dedicated bootstrap HTTP client so DoH endpoints never recurse through themselves
    private val bootstrapDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val preset = currentConfig.providerPreset
            if (currentConfig.mode != DnsMode.CUSTOM &&
                (hostname.equals(URI(preset.dohUrl.ifBlank { "https://invalid" }).host, ignoreCase = true) ||
                    hostname.equals(preset.dotHostname, ignoreCase = true))
            ) {
                val ips = preset.bootstrapIps.mapNotNull { ip ->
                    runCatching { InetAddress.getByName(ip) }.getOrNull()
                }
                if (ips.isNotEmpty()) return ips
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
     * Controlled OkHttp client for Growzer subsystems (filter updates, downloads, probes).
     * Routes all DNS lookups through this PrivateDnsManager with standard TLS verification.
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
            config.customDohUrl != currentConfig.customDohUrl ||
            config.customDotHostname != currentConfig.customDotHostname ||
            config.supportIpv6 != currentConfig.supportIpv6

        currentConfig = config
        if (changedEndpoint) {
            clearCache()
        }

        val state = when {
            !config.enabled -> DnsConnectionState.DISABLED
            config.protocol == DnsProtocol.SYSTEM -> DnsConnectionState.SYSTEM_DEFAULT
            else -> _status.value.state.takeIf {
                it == DnsConnectionState.CONNECTED || it == DnsConnectionState.DEGRADED_FALLBACK
            } ?: DnsConnectionState.CONNECTING
        }
        _status.value = _status.value.copy(
            state = state,
            activeProviderLabel = config.activeProviderLabel,
            activeProtocol = if (config.enabled) config.protocol else DnsProtocol.SYSTEM,
            activeEndpoint = config.activeEndpointDisplay,
            cacheEntryCount = cache.size,
            lastError = if (!config.enabled) null else _status.value.lastError
        )
    }

    fun clearCache() {
        cache.clear()
        _status.value = _status.value.copy(cacheEntryCount = 0)
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim()
        if (cleanHost.isEmpty()) throw UnknownHostException("Empty hostname")

        // Skip resolution for literal IP addresses
        if (isIpLiteral(cleanHost)) {
            return listOf(InetAddress.getByName(cleanHost))
        }

        val cfg = currentConfig
        if (!cfg.enabled || cfg.protocol == DnsProtocol.SYSTEM) {
            return Dns.SYSTEM.lookup(cleanHost)
        }

        val cacheKey = "${cleanHost.lowercase()}|${cfg.supportIpv6}"
        if (cfg.cacheEnabled) {
            val cached = cache[cacheKey]
            if (cached != null && cached.expiresAtMs > System.currentTimeMillis() && cached.addresses.isNotEmpty()) {
                return cached.addresses
            }
        }

        val started = System.nanoTime()
        return try {
            val (addresses, ttlSec) = when (cfg.protocol) {
                DnsProtocol.DOH -> resolveViaDoh(cleanHost, cfg)
                DnsProtocol.DOT -> resolveViaDot(cleanHost, cfg)
                DnsProtocol.SYSTEM -> Dns.SYSTEM.lookup(cleanHost) to 60L
            }
            if (addresses.isEmpty()) {
                throw UnknownHostException("Encrypted DNS returned no records for $cleanHost")
            }
            if (cfg.cacheEnabled) {
                putCache(cacheKey, addresses, ttlSec)
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            recordSuccess(cfg, elapsedMs, addresses)
            addresses
        } catch (e: Exception) {
            if (cfg.fallbackPolicy == DnsFallbackPolicy.STRICT) {
                recordFailure(cfg, e.message ?: "Encrypted DNS lookup failed (strict mode)")
                throw UnknownHostException("Strict Private DNS failed for $cleanHost: ${e.message}")
            }
            // Non-strict fallback policy
            try {
                val fallback = Dns.SYSTEM.lookup(cleanHost)
                val elapsedMs = (System.nanoTime() - started) / 1_000_000L
                _status.value = _status.value.copy(
                    state = DnsConnectionState.DEGRADED_FALLBACK,
                    activeProviderLabel = cfg.activeProviderLabel,
                    activeProtocol = cfg.protocol,
                    activeEndpoint = cfg.activeEndpointDisplay,
                    lastLatencyMs = elapsedMs,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = "Fell back to system DNS: ${e.message}",
                    cacheEntryCount = cache.size
                )
                fallback
            } catch (fallbackErr: Exception) {
                recordFailure(cfg, fallbackErr.message ?: e.message ?: "DNS resolution failed")
                throw UnknownHostException("DNS resolution failed for $cleanHost")
            }
        }
    }

    suspend fun testConnection(sampleHost: String = "example.com"): DnsTestResult = withContext(Dispatchers.IO) {
        val cfg = currentConfig
        _status.value = _status.value.copy(
            state = DnsConnectionState.CONNECTING,
            activeProviderLabel = cfg.activeProviderLabel,
            activeEndpoint = cfg.activeEndpointDisplay,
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
            val resolved = if (!cfg.enabled || cfg.protocol == DnsProtocol.SYSTEM) {
                Dns.SYSTEM.lookup(sampleHost)
            } else {
                when (cfg.protocol) {
                    DnsProtocol.DOH -> resolveViaDoh(sampleHost, cfg).first
                    DnsProtocol.DOT -> resolveViaDot(sampleHost, cfg).first
                    DnsProtocol.SYSTEM -> Dns.SYSTEM.lookup(sampleHost)
                }
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            val ipv4 = resolved.filterIsInstance<Inet4Address>().map { it.hostAddress ?: "" }.filter { it.isNotBlank() }
            val ipv6 = resolved.filterIsInstance<Inet6Address>().map { it.hostAddress ?: "" }.filter { it.isNotBlank() }

            if (!cfg.enabled) {
                _status.value = _status.value.copy(
                    state = DnsConnectionState.DISABLED,
                    lastLatencyMs = elapsedMs,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastIpv4Count = ipv4.size,
                    lastIpv6Count = ipv6.size,
                    lastError = null,
                    cacheEntryCount = cache.size
                )
            } else {
                recordSuccess(cfg, elapsedMs, resolved)
            }

            DnsTestResult(
                success = resolved.isNotEmpty(),
                providerLabel = cfg.activeProviderLabel,
                protocol = if (cfg.enabled) cfg.protocol else DnsProtocol.SYSTEM,
                sampleHost = sampleHost,
                latencyMs = elapsedMs,
                ipv4Addresses = ipv4,
                ipv6Addresses = ipv6
            )
        } catch (e: Exception) {
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            val usedFallback = cfg.enabled && cfg.fallbackPolicy != DnsFallbackPolicy.STRICT
            if (usedFallback) {
                val fallback = runCatching { Dns.SYSTEM.lookup(sampleHost) }.getOrNull().orEmpty()
                _status.value = _status.value.copy(
                    state = if (fallback.isNotEmpty()) DnsConnectionState.DEGRADED_FALLBACK else DnsConnectionState.FAILED,
                    lastLatencyMs = elapsedMs,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = e.message ?: "Encrypted DNS unreachable"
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
                    errorMessage = "Encrypted resolver failed (${e.message}); used system DNS fallback."
                )
            } else {
                recordFailure(cfg, e.message ?: "Connection failed")
                DnsTestResult(
                    success = false,
                    providerLabel = cfg.activeProviderLabel,
                    protocol = cfg.protocol,
                    sampleHost = sampleHost,
                    latencyMs = elapsedMs,
                    errorMessage = e.message ?: "Encrypted DNS unreachable"
                )
            }
        }
    }

    private fun resolveViaDoh(hostname: String, cfg: DnsConfig): Pair<List<InetAddress>, Long> {
        val dohUrl = cfg.activeDohUrl
        val check = DnsValidator.validateDohUrl(dohUrl)
        if (!check.isValid) throw IllegalArgumentException(check.errorMessage ?: "Invalid DoH URL")

        val results = mutableListOf<InetAddress>()
        var minTtl = Long.MAX_VALUE

        val types = if (cfg.supportIpv6) listOf(DnsWireCodec.TYPE_A, DnsWireCodec.TYPE_AAAA) else listOf(DnsWireCodec.TYPE_A)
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
                    } else if (decoded.rcode == 3 && type == DnsWireCodec.TYPE_A) {
                        // NXDOMAIN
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

    private fun resolveViaDot(hostname: String, cfg: DnsConfig): Pair<List<InetAddress>, Long> {
        val dotHost = cfg.activeDotHostname
        val check = DnsValidator.validateDotHostname(dotHost)
        if (!check.isValid) throw IllegalArgumentException(check.errorMessage ?: "Invalid DoT hostname")

        val resolvedAddr = bootstrapDns.lookup(dotHost).firstOrNull()
            ?: InetAddress.getByName(dotHost)
        val results = mutableListOf<InetAddress>()
        var minTtl = Long.MAX_VALUE
        val types = if (cfg.supportIpv6) listOf(DnsWireCodec.TYPE_A, DnsWireCodec.TYPE_AAAA) else listOf(DnsWireCodec.TYPE_A)

        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val rawSocket = factory.createSocket() as SSLSocket
        rawSocket.use { socket ->
            val params = socket.sslParameters
            params.serverNames = listOf(javax.net.ssl.SNIHostName(dotHost))
            socket.sslParameters = params
            socket.soTimeout = 5000
            socket.connect(InetSocketAddress(resolvedAddr, 853), 5000)
            socket.startHandshake()

            val verified = javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier()
                .verify(dotHost, socket.session)
            if (!verified) {
                throw javax.net.ssl.SSLPeerUnverifiedException("DoT TLS certificate mismatch for $dotHost")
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

    private fun recordSuccess(cfg: DnsConfig, elapsedMs: Long, addresses: List<InetAddress>) {
        val v4 = addresses.count { it is Inet4Address }
        val v6 = addresses.count { it is Inet6Address }
        _status.value = DnsStatusSnapshot(
            state = DnsConnectionState.CONNECTED,
            activeProviderLabel = cfg.activeProviderLabel,
            activeProtocol = cfg.protocol,
            activeEndpoint = cfg.activeEndpointDisplay,
            lastLatencyMs = elapsedMs,
            lastCheckedAtMs = System.currentTimeMillis(),
            lastError = null,
            cacheEntryCount = cache.size,
            lastIpv4Count = v4,
            lastIpv6Count = v6
        )
    }

    private fun recordFailure(cfg: DnsConfig, error: String) {
        _status.value = DnsStatusSnapshot(
            state = DnsConnectionState.FAILED,
            activeProviderLabel = cfg.activeProviderLabel,
            activeProtocol = cfg.protocol,
            activeEndpoint = cfg.activeEndpointDisplay,
            lastLatencyMs = null,
            lastCheckedAtMs = System.currentTimeMillis(),
            lastError = error,
            cacheEntryCount = cache.size
        )
    }

    private fun isIpLiteral(value: String): Boolean {
        return value.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || value.contains(':')
    }
}
