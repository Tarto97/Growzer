package com.example

import com.example.core.NetworkErrorCategory
import com.example.core.NetworkErrorClassifier
import com.example.core.NetworkLogEntry
import com.example.core.NetworkRequestStatus
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsConnectionState
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsProviderPreset
import com.example.privacy.dns.LocalDnsFilterModule
import com.example.privacy.dns.LocalDnsProxyServer
import com.example.privacy.dns.PrivateDnsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket

class AuditRegressionTest {

    @Test
    fun networkErrorClassifier_differentiatesConnectionClosedFromDnsAndProxy() {
        assertEquals(
            NetworkErrorCategory.CONNECTION_CLOSED,
            NetworkErrorClassifier.classify(-1, "net::ERR_CONNECTION_CLOSED")
        )
        assertEquals(
            NetworkErrorCategory.DNS_FAILURE,
            NetworkErrorClassifier.classify(-2, "net::ERR_NAME_NOT_RESOLVED")
        )
        assertEquals(
            NetworkErrorCategory.PROXY_FAILURE,
            NetworkErrorClassifier.classify(-5, "net::ERR_TUNNEL_CONNECTION_FAILED")
        )
        assertEquals(
            NetworkErrorCategory.TLS_FAILURE,
            NetworkErrorClassifier.classify(-11, "net::ERR_SSL_PROTOCOL_ERROR")
        )
        assertEquals(
            NetworkErrorCategory.CONNECTION_RESET,
            NetworkErrorClassifier.classify(-1, "net::ERR_CONNECTION_RESET")
        )
        assertEquals(
            NetworkErrorCategory.TIMEOUT,
            NetworkErrorClassifier.classify(-8, "net::ERR_CONNECTION_TIMED_OUT")
        )
        assertEquals(
            NetworkErrorCategory.SERVER_REJECTION,
            NetworkErrorClassifier.classify(-6, "net::ERR_CONNECTION_REFUSED")
        )
    }

    @Test
    fun networkErrorClassifier_classifiesHttpStatusesAccurately() {
        assertEquals(NetworkErrorCategory.PROXY_FAILURE, NetworkErrorClassifier.classifyHttpStatus(407))
        assertEquals(NetworkErrorCategory.PROXY_FAILURE, NetworkErrorClassifier.classifyHttpStatus(502))
        assertEquals(NetworkErrorCategory.PROXY_FAILURE, NetworkErrorClassifier.classifyHttpStatus(504))
        assertEquals(NetworkErrorCategory.SERVER_REJECTION, NetworkErrorClassifier.classifyHttpStatus(500))
        assertEquals(NetworkErrorCategory.SERVER_REJECTION, NetworkErrorClassifier.classifyHttpStatus(404))
    }

    @Test
    fun networkLogEntry_preservesStatusDefaultsAndMetadata() {
        val allowed = NetworkLogEntry(
            url = "https://example.com/app.js",
            host = "example.com",
            method = "GET",
            resourceType = "JS",
            isBlocked = false,
            reason = null
        )
        assertEquals(NetworkRequestStatus.ALLOWED, allowed.status)

        val blocked = NetworkLogEntry(
            url = "https://ads.example.com/tag.js",
            host = "ads.example.com",
            method = "GET",
            resourceType = "JS",
            isBlocked = true,
            reason = "GENERAL_ADS: ads.example.com"
        )
        assertEquals(NetworkRequestStatus.BLOCKED, blocked.status)

        val failed = NetworkLogEntry(
            url = "https://broken.example.com/",
            host = "broken.example.com",
            method = "GET",
            resourceType = "DOC",
            isBlocked = false,
            reason = "net::ERR_CONNECTION_CLOSED",
            status = NetworkRequestStatus.FAILED,
            failureCategory = NetworkErrorCategory.CONNECTION_CLOSED.label
        )
        assertEquals(NetworkRequestStatus.FAILED, failed.status)
        assertEquals("Connection closed", failed.failureCategory)
    }

    @Test
    fun privateDnsManager_clearsStaleErrorWhenEndpointChanges() {
        val manager = PrivateDnsManager()
        manager.updateConfig(
            DnsConfig(
                enabled = true,
                protocol = DnsProtocol.DOH,
                providerPreset = DnsProviderPreset.CONTROLD
            )
        )
        assertEquals(DnsConnectionState.CONNECTING, manager.status.value.state)

        // Switching to Cloudflare clears any stale override/error and stays CONNECTING
        manager.updateConfig(
            DnsConfig(
                enabled = true,
                protocol = DnsProtocol.DOH,
                providerPreset = DnsProviderPreset.CLOUDFLARE
            )
        )
        assertEquals(DnsConnectionState.CONNECTING, manager.status.value.state)
        assertNull(manager.status.value.lastError)
        assertNull(manager.status.value.resolvedProviderOverride)
    }

    @Test
    fun localDnsProxy_rejectsLoopbackTargetWith403WithoutCountingDnsFailure() {
        val dns = PrivateDnsManager()
        val filter = LocalDnsFilterModule()
        val proxy = LocalDnsProxyServer(dns, filter) { false }
        val port = proxy.start().getOrThrow()
        try {
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write("CONNECT 127.0.0.1:443 HTTP/1.1\r\nHost: 127.0.0.1:443\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                val statusLine = BufferedReader(InputStreamReader(sock.getInputStream())).readLine()
                assertEquals("HTTP/1.1 403 Forbidden", statusLine)
            }
            val stats = proxy.snapshot()
            assertEquals(0L, stats.dnsFailures)
            assertEquals(1L, stats.rejectedLoopback)
        } finally {
            proxy.stop()
        }
    }
}
