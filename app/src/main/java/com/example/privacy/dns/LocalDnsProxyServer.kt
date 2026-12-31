package com.example.privacy.dns

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Browser-scoped local loopback HTTP/HTTPS forward proxy (Option A).
 *
 * Security guarantees:
 * - Binds strictly to 127.0.0.1 on an ephemeral port (never exposed externally).
 * - Rejects non-loopback client connections and blocks destinations targeting loopback.
 * - Uses pure TCP CONNECT tunneling for HTTPS and WSS (zero TLS decryption, zero MITM).
 * - Resolves destination hostnames strictly through [PrivateDnsManager.lookup].
 * - Fails closed (502 Bad Gateway) when encrypted DNS fails in Strict Mode.
 * - Never logs visited hostnames or DNS query history (aggregate counters only).
 */
class LocalDnsProxyServer(
    private val dnsManager: PrivateDnsManager,
    private val localFilter: LocalDnsFilterModule,
    private val isWhitelisted: (String) -> Boolean
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workers = Executors.newFixedThreadPool(MAX_WORKERS)
    private var relayWorkers = Executors.newFixedThreadPool(MAX_WORKERS)

    @Volatile
    var boundPort: Int = 0
        private set

    @Volatile
    private var lastError: String? = null

    private val requestsServed = AtomicLong(0L)
    private val connectTunnels = AtomicLong(0L)
    private val dnsFailures = AtomicLong(0L)
    private val localFilterBlocks = AtomicLong(0L)
    private val upstreamFilterBlocks = AtomicLong(0L)
    private val rejectedLoopback = AtomicLong(0L)

    fun start(): Result<Int> {
        if (running.get() && boundPort > 0) {
            return Result.success(boundPort)
        }
        return runCatching {
            val loopback = InetAddress.getByName("127.0.0.1")
            val server = ServerSocket(0, 64, loopback)
            serverSocket = server
            boundPort = server.localPort
            lastError = null
            running.set(true)
            if (workers.isShutdown) {
                workers = Executors.newFixedThreadPool(MAX_WORKERS)
            }
            if (relayWorkers.isShutdown) {
                relayWorkers = Executors.newFixedThreadPool(MAX_WORKERS)
            }
            val thread = Thread(::acceptLoop, "GrowzerDnsProxy-$boundPort").apply {
                isDaemon = true
                start()
            }
            acceptThread = thread
            boundPort
        }.onFailure { err ->
            lastError = DnsSanitizer.redactMessage(err.message ?: "Failed to start local proxy")
            stop()
        }
    }

    fun stop() {
        running.set(false)
        boundPort = 0
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        workers.shutdownNow()
        relayWorkers.shutdownNow()
    }

    fun snapshot(): ProxyStatsSnapshot = ProxyStatsSnapshot(
        isRunning = running.get() && boundPort > 0,
        boundPort = boundPort,
        requestsServed = requestsServed.get(),
        connectTunnels = connectTunnels.get(),
        dnsFailures = dnsFailures.get(),
        localFilterBlocks = localFilterBlocks.get(),
        upstreamFilterBlocks = upstreamFilterBlocks.get(),
        rejectedLoopback = rejectedLoopback.get(),
        lastError = lastError
    )

    fun resetCounters() {
        requestsServed.set(0L)
        connectTunnels.set(0L)
        dnsFailures.set(0L)
        localFilterBlocks.set(0L)
        upstreamFilterBlocks.set(0L)
        rejectedLoopback.set(0L)
    }

    private fun acceptLoop() {
        val server = serverSocket ?: return
        while (running.get() && !server.isClosed) {
            try {
                val client = server.accept()
                val remoteAddr = client.inetAddress
                if (remoteAddr == null || !remoteAddr.isLoopbackAddress) {
                    rejectedLoopback.incrementAndGet()
                    runCatching { client.close() }
                    continue
                }
                client.soTimeout = CLIENT_TIMEOUT_MS
                runCatching { client.tcpNoDelay = true }
                try {
                    workers.execute { handleClient(client) }
                } catch (_: Exception) {
                    runCatching { client.close() }
                }
            } catch (_: Exception) {
                if (running.get()) {
                    break
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            try {
                val input = BufferedInputStream(socket.getInputStream())
                val output = socket.getOutputStream()

                val requestLine = readLineLimited(input, MAX_LINE_BYTES) ?: return
                if (requestLine.isBlank()) return
                val parts = requestLine.split(' ', limit = 3)
                if (parts.size < 3) {
                    sendStatus(output, "400 Bad Request", "Malformed proxy request")
                    return
                }
                val method = parts[0].uppercase()
                val target = parts[1]
                val httpVersion = parts[2]

                val headers = readHeaders(input) ?: run {
                    sendStatus(output, "431 Request Header Fields Too Large", "Headers exceeded limit")
                    return
                }

                if (method == "CONNECT") {
                    handleConnect(target, output, input, socket)
                } else {
                    handlePlainHttp(method, target, httpVersion, headers, input, output)
                }
            } catch (_: Exception) {
                // Connection closed or timed out normally
            }
        }
    }

    private fun handleConnect(
        authority: String,
        clientOut: OutputStream,
        clientIn: InputStream,
        clientSocket: Socket
    ) {
        val parsed = parseAuthority(authority, defaultPort = 443)
        if (parsed == null) {
            sendStatus(clientOut, "400 Bad Request", "Invalid CONNECT target")
            return
        }
        val (host, port) = parsed
        if (isDisallowedTargetHost(host)) {
            rejectedLoopback.incrementAndGet()
            sendStatus(clientOut, "403 Forbidden", "Localhost targets are blocked")
            return
        }

        // Priority 1: Check user whitelist before local DNS-level filtering
        val whitelisted = isWhitelisted(host)
        val filterDecision = localFilter.evaluate(
            hostname = host,
            isWhitelisted = whitelisted,
            upstreamCategories = dnsManager.currentUpstreamCategories()
        )
        if (filterDecision.blocked) {
            localFilterBlocks.incrementAndGet()
            sendStatus(clientOut, "403 Forbidden", "Blocked by Growzer DNS Filter")
            return
        }

        val resolved = resolveOrReject(host, clientOut) ?: return
        val upstream = connectFirstReachable(resolved, port) ?: run {
            sendStatus(clientOut, "502 Bad Gateway", "Unable to connect to destination")
            return
        }

        upstream.use { remote ->
            requestsServed.incrementAndGet()
            connectTunnels.incrementAndGet()
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.US_ASCII))
            clientOut.flush()

            // Pure TCP bidirectional relay (end-to-end TLS stays untouched)
            remote.soTimeout = TUNNEL_TIMEOUT_MS
            clientSocket.soTimeout = TUNNEL_TIMEOUT_MS
            runCatching { remote.tcpNoDelay = true }
            val upstreamIn = remote.getInputStream()
            val upstreamOut = remote.getOutputStream()

            val toRemoteFuture = try {
                relayWorkers.submit {
                    relayStream(clientIn, upstreamOut)
                    runCatching { remote.shutdownOutput() }
                }
            } catch (_: Exception) {
                null
            }

            relayStream(upstreamIn, clientOut)
            runCatching { clientSocket.shutdownOutput() }
            runCatching { toRemoteFuture?.get(1000L, java.util.concurrent.TimeUnit.MILLISECONDS) }
        }
    }

    private fun handlePlainHttp(
        method: String,
        rawTarget: String,
        httpVersion: String,
        headers: List<Pair<String, String>>,
        clientIn: InputStream,
        clientOut: OutputStream
    ) {
        val uri = runCatching { URI(rawTarget) }.getOrNull()
        val hostHeader = headers.firstOrNull { it.first.equals("Host", ignoreCase = true) }?.second
        val host = uri?.host ?: hostHeader?.substringBefore(':')
        val port = when {
            uri != null && uri.port > 0 -> uri.port
            hostHeader != null && hostHeader.contains(':') -> hostHeader.substringAfterLast(':').toIntOrNull() ?: 80
            else -> 80
        }

        if (host.isNullOrBlank() || port !in 1..65535) {
            sendStatus(clientOut, "400 Bad Request", "Missing or invalid HTTP host")
            return
        }
        if (isDisallowedTargetHost(host)) {
            rejectedLoopback.incrementAndGet()
            sendStatus(clientOut, "403 Forbidden", "Localhost targets are blocked")
            return
        }

        val whitelisted = isWhitelisted(host)
        val filterDecision = localFilter.evaluate(
            hostname = host,
            isWhitelisted = whitelisted,
            upstreamCategories = dnsManager.currentUpstreamCategories()
        )
        if (filterDecision.blocked) {
            localFilterBlocks.incrementAndGet()
            sendStatus(clientOut, "403 Forbidden", "Blocked by Growzer DNS Filter")
            return
        }

        val resolved = resolveOrReject(host, clientOut) ?: return
        val upstream = connectFirstReachable(resolved, port) ?: run {
            sendStatus(clientOut, "502 Bad Gateway", "Unable to connect to destination")
            return
        }

        upstream.use { remote ->
            requestsServed.incrementAndGet()
            remote.soTimeout = CLIENT_TIMEOUT_MS
            val remoteOut = remote.getOutputStream()

            val path = buildString {
                val p = uri?.rawPath
                append(if (p.isNullOrEmpty()) "/" else p)
                if (!uri?.rawQuery.isNullOrEmpty()) {
                    append('?').append(uri?.rawQuery)
                }
            }
            val headBuilder = StringBuilder()
            headBuilder.append("$method $path $httpVersion\r\n")
            var hasConnection = false
            headers.forEach { (name, value) ->
                // Strip proxy-only headers and prevent CRLF injection
                if (name.equals("Proxy-Connection", ignoreCase = true) ||
                    name.equals("Proxy-Authorization", ignoreCase = true)
                ) return@forEach
                val safeName = name.replace("\r", "").replace("\n", "")
                val safeValue = value.replace("\r", "").replace("\n", "")
                if (safeName.equals("Connection", ignoreCase = true)) {
                    hasConnection = true
                    headBuilder.append("Connection: close\r\n")
                } else {
                    headBuilder.append("$safeName: $safeValue\r\n")
                }
            }
            if (!hasConnection) headBuilder.append("Connection: close\r\n")
            headBuilder.append("\r\n")
            remoteOut.write(headBuilder.toString().toByteArray(Charsets.US_ASCII))

            val contentLength = headers.firstOrNull { it.first.equals("Content-Length", ignoreCase = true) }
                ?.second?.trim()?.toLongOrNull() ?: 0L
            if (contentLength > 0L) {
                copyExact(clientIn, remoteOut, contentLength)
            }
            remoteOut.flush()

            relayStream(remote.getInputStream(), clientOut)
        }
    }

    private fun resolveOrReject(host: String, clientOut: OutputStream): List<InetAddress>? {
        return try {
            val raw = dnsManager.lookup(host)
            val allSinkhole = raw.isNotEmpty() && raw.all { it.isAnyLocalAddress || it.isLoopbackAddress }
            if (allSinkhole) {
                upstreamFilterBlocks.incrementAndGet()
                sendStatus(clientOut, "403 Forbidden", "Blocked by upstream Private DNS filter")
                return null
            }
            val addrs = raw.filterNot { it.isLoopbackAddress || it.isAnyLocalAddress }
            if (addrs.isEmpty()) {
                dnsFailures.incrementAndGet()
                sendStatus(clientOut, "502 Bad Gateway", "DNS returned no routable addresses")
                null
            } else {
                addrs
            }
        } catch (e: Exception) {
            dnsFailures.incrementAndGet()
            val isNxDomain = e.message?.contains("NXDOMAIN", ignoreCase = true) == true
            val msg = if (isNxDomain) "Domain does not exist (NXDOMAIN)" else "Growzer Private DNS resolution failed"
            sendStatus(clientOut, "502 Bad Gateway", msg)
            null
        }
    }

    private fun connectFirstReachable(addresses: List<InetAddress>, port: Int): Socket? {
        for (addr in addresses) {
            val sock = Socket()
            try {
                sock.connect(InetSocketAddress(addr, port), CONNECT_TIMEOUT_MS)
                runCatching { sock.tcpNoDelay = true }
                return sock
            } catch (_: Exception) {
                runCatching { sock.close() }
            }
        }
        return null
    }

    private fun parseAuthority(raw: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        return if (trimmed.startsWith("[")) {
            val closeIdx = trimmed.indexOf(']')
            if (closeIdx <= 1) return null
            val host = trimmed.substring(1, closeIdx)
            val port = if (closeIdx + 1 < trimmed.length && trimmed[closeIdx + 1] == ':') {
                trimmed.substring(closeIdx + 2).toIntOrNull() ?: return null
            } else defaultPort
            if (port !in 1..65535) null else host to port
        } else {
            val colonIdx = trimmed.lastIndexOf(':')
            if (colonIdx == -1) {
                trimmed to defaultPort
            } else {
                val host = trimmed.substring(0, colonIdx)
                val port = trimmed.substring(colonIdx + 1).toIntOrNull() ?: return null
                if (host.isBlank() || port !in 1..65535) null else host to port
            }
        }
    }

    private fun isDisallowedTargetHost(host: String): Boolean {
        val clean = host.trim().lowercase().trimEnd('.')
        return clean == "localhost" ||
            clean == "127.0.0.1" ||
            clean == "::1" ||
            clean == "0.0.0.0" ||
            clean.startsWith("127.") ||
            clean.endsWith(".localhost")
    }

    private fun readHeaders(input: InputStream): List<Pair<String, String>>? {
        val headers = mutableListOf<Pair<String, String>>()
        var totalBytes = 0
        while (true) {
            val line = readLineLimited(input, MAX_LINE_BYTES) ?: return null
            if (line.isEmpty()) break
            totalBytes += line.length + 2
            if (totalBytes > MAX_HEADER_BYTES) return null
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers.add(line.substring(0, colon).trim() to line.substring(colon + 1).trim())
            }
        }
        return headers
    }

    private fun readLineLimited(input: InputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream(128)
        var prev = -1
        while (out.size() < maxBytes) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString(Charsets.US_ASCII.name())
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.US_ASCII)
            }
            out.write(b)
            prev = b
        }
        return null
    }

    private fun copyExact(input: InputStream, output: OutputStream, bytes: Long) {
        val buf = ByteArray(8192)
        var remaining = bytes
        while (remaining > 0L) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (read == -1) break
            output.write(buf, 0, read)
            remaining -= read
        }
    }

    private fun relayStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                output.write(buf, 0, read)
                output.flush()
            }
        } catch (_: Exception) {
            // Stream closed cleanly
        }
    }

    private fun sendStatus(output: OutputStream, status: String, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val resp = "HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        runCatching {
            output.write(resp)
            output.write(body)
            output.flush()
        }
    }

    companion object {
        private const val MAX_WORKERS = 48
        private const val MAX_LINE_BYTES = 4096
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val CLIENT_TIMEOUT_MS = 25_000
        private const val TUNNEL_TIMEOUT_MS = 120_000
    }
}
