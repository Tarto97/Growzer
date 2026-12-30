package com.example

import com.example.privacy.dns.ControlDProfile
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsFallbackPolicy
import com.example.privacy.dns.DnsFilterCategory
import com.example.privacy.dns.DnsMode
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsProviderPreset
import com.example.privacy.dns.DnsSanitizer
import com.example.privacy.dns.DnsValidator
import com.example.privacy.dns.LocalDnsFilterModule
import com.example.privacy.dns.LocalDnsProxyServer
import com.example.privacy.dns.PrivateDnsManager
import com.example.privacy.dns.WebViewDnsCoverageState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

class ControlDAndProxyTest {

    @Test
    fun controlDProfiles_matchOfficiallyDocumentedEndpoints() {
        assertEquals("https://freedns.controld.com/p0", ControlDProfile.UNFILTERED.dohUrl)
        assertEquals("p0.freedns.controld.com", ControlDProfile.UNFILTERED.dotHostname)
        assertEquals(listOf("76.76.2.0", "76.76.10.0"), ControlDProfile.UNFILTERED.ipv4Addresses)

        assertEquals("https://freedns.controld.com/p1", ControlDProfile.MALWARE.dohUrl)
        assertEquals("https://freedns.controld.com/p2", ControlDProfile.ADS_AND_TRACKING.dohUrl)
        assertEquals("https://freedns.controld.com/p3", ControlDProfile.SOCIAL.dohUrl)
        assertEquals("https://freedns.controld.com/family", ControlDProfile.FAMILY.dohUrl)
        assertEquals("https://freedns.controld.com/uncensored", ControlDProfile.UNCENSORED.dohUrl)
        assertTrue(ControlDProfile.bootstrapIps.contains("76.76.2.11"))
        assertTrue(ControlDProfile.bootstrapIps.contains("2606:1a40::11"))

        val cfg = DnsConfig(
            enabled = true,
            mode = DnsMode.PROVIDER,
            protocol = DnsProtocol.DOH,
            providerPreset = DnsProviderPreset.CONTROLD,
            controlDProfile = ControlDProfile.FAMILY
        )
        assertEquals("https://freedns.controld.com/family", cfg.activeDohUrl)
        assertEquals("family.freedns.controld.com", cfg.activeDotHostname)
        assertTrue(DnsFilterCategory.ADULT_CONTENT in cfg.activeUpstreamCategories)
    }

    @Test
    fun dnsSanitizer_masksPrivateResolverTokensWithoutHidingPublicProfiles() {
        assertEquals(
            "https://freedns.controld.com/p2",
            DnsSanitizer.maskEndpoint("https://freedns.controld.com/p2")
        )
        assertEquals(
            "https://dns.controld.com/***",
            DnsSanitizer.maskEndpoint("https://dns.controld.com/secretProfile123")
        )
        assertEquals(
            "https://dns.nextdns.io/***",
            DnsSanitizer.maskEndpoint("https://dns.nextdns.io/abc123")
        )
        assertEquals(
            "tls://***.dns.nextdns.io:853",
            DnsSanitizer.maskEndpoint("tls://abc123.dns.nextdns.io:853")
        )
        val redacted = DnsSanitizer.redactMessage("Failed calling https://dns.controld.com/myToken99 timeout")
        assertFalse(redacted!!.contains("myToken99"))
        assertTrue(redacted.contains("https://dns.controld.com/***"))
    }

    @Test
    fun dnsValidator_requiresAtLeastOneAddressFamilyAndValidDomain() {
        val neither = DnsConfig(enabled = true, supportIpv4 = false, supportIpv6 = false)
        assertFalse(DnsValidator.validateConfig(neither).isValid)

        val v4Only = DnsConfig(enabled = true, supportIpv4 = true, supportIpv6 = false)
        assertTrue(DnsValidator.validateConfig(v4Only).isValid)

        assertTrue(DnsValidator.validateDomainEntry("tracker.example.com").isValid)
        assertFalse(DnsValidator.validateDomainEntry("not a domain").isValid)
    }

    @Test
    fun localDnsFilter_respectsWhitelistFirstAndDeduplicatesUpstreamCategories() {
        val filter = LocalDnsFilterModule()
        filter.updateConfig(
            DnsConfig(
                enabled = true,
                localDnsFilterEnabled = true,
                dnsFilterCategories = setOf(
                    DnsFilterCategory.ADVERTISEMENTS,
                    DnsFilterCategory.MALWARE,
                    DnsFilterCategory.GAMBLING,
                    DnsFilterCategory.CUSTOM_DOMAINS
                ),
                dnsCustomBlockedDomains = setOf("blocked.example")
            )
        )

        // Custom domain blocked
        val customBlocked = filter.evaluate("sub.blocked.example", isWhitelisted = false)
        assertTrue(customBlocked.blocked)
        assertEquals(DnsFilterCategory.CUSTOM_DOMAINS, customBlocked.category)

        // Whitelist overrides local DNS filtering
        assertFalse(filter.evaluate("sub.blocked.example", isWhitelisted = true).blocked)

        // Deduplicates against Control D p2 upstream categories
        val adsDecision = filter.evaluate(
            hostname = "doubleclick.net",
            isWhitelisted = false,
            upstreamCategories = ControlDProfile.ADS_AND_TRACKING.upstreamBlockedCategories
        )
        assertFalse(adsDecision.blocked)

        // Still blocks categories NOT handled upstream by Control D p2
        val gamblingDecision = filter.evaluate(
            hostname = "bet365.com",
            isWhitelisted = false,
            upstreamCategories = ControlDProfile.ADS_AND_TRACKING.upstreamBlockedCategories
        )
        assertTrue(gamblingDecision.blocked)
        assertEquals(DnsFilterCategory.GAMBLING, gamblingDecision.category)
    }

    @Test
    fun localDnsProxy_bindsLoopbackOnlyRejectsLocalhostAndEnforcesLocalFilter() {
        val dnsManager = PrivateDnsManager()
        val filter = LocalDnsFilterModule()
        val whitelisted = mutableSetOf<String>()
        val cfg = DnsConfig(
            enabled = true,
            protocol = DnsProtocol.DOH,
            providerPreset = DnsProviderPreset.CONTROLD,
            controlDProfile = ControlDProfile.UNFILTERED,
            fallbackPolicy = DnsFallbackPolicy.STRICT,
            localDnsFilterEnabled = true,
            dnsFilterCategories = setOf(DnsFilterCategory.CUSTOM_DOMAINS),
            dnsCustomBlockedDomains = setOf("deny.example")
        )
        dnsManager.updateConfig(cfg)
        filter.updateConfig(cfg)

        val proxy = LocalDnsProxyServer(dnsManager, filter) { it.lowercase() in whitelisted }
        val startResult = proxy.start()
        assertTrue("Proxy should bind cleanly on loopback", startResult.isSuccess)
        val port = startResult.getOrThrow()
        assertTrue(port in 1..65535)

        try {
            // 1. Loopback target relay MUST be rejected with 403
            val loopbackResp = sendRawProxyRequest(port, "CONNECT 127.0.0.1:80 HTTP/1.1\r\nHost: 127.0.0.1:80\r\n\r\n")
            assertTrue("Expected 403 for localhost CONNECT, got: $loopbackResp", loopbackResp.startsWith("HTTP/1.1 403"))

            // 2. Local DNS filter MUST block deny.example with 403
            val deniedResp = sendRawProxyRequest(port, "CONNECT deny.example:443 HTTP/1.1\r\nHost: deny.example:443\r\n\r\n")
            assertTrue("Expected 403 for denied domain, got: $deniedResp", deniedResp.startsWith("HTTP/1.1 403"))

            val snap = proxy.snapshot()
            assertTrue(snap.isRunning)
            assertEquals(1L, snap.rejectedLoopback)
            assertEquals(1L, snap.localFilterBlocks)

            // 3. Diagnostics MUST stay honest (never claim WebView verified active with 0 served requests)
            val diag = dnsManager.buildDiagnostics(
                webViewCoverage = WebViewDnsCoverageState.CONFIGURED_AWAITING_TRAFFIC,
                proxyStats = snap
            )
            assertEquals(WebViewDnsCoverageState.CONFIGURED_AWAITING_TRAFFIC, diag.webViewCoverage)
            assertTrue(diag.okHttpCovered)
            assertTrue(diag.downloadManagerCovered)
            assertFalse(diag.queryLoggingEnabled)
            assertFalse(diag.systemDnsModified)
        } finally {
            proxy.stop()
            assertFalse(proxy.snapshot().isRunning)
        }
    }

    private fun sendRawProxyRequest(port: Int, raw: String): String {
        Socket().use { sock ->
            sock.soTimeout = 3000
            sock.connect(InetSocketAddress("127.0.0.1", port), 3000)
            sock.getOutputStream().write(raw.toByteArray(Charsets.US_ASCII))
            sock.getOutputStream().flush()
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.US_ASCII))
            return reader.readLine().orEmpty()
        }
    }
}
