package com.example

import com.example.data.AdBlockRuleEntity
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.AdBlockEngine
import com.example.privacy.adblock.FilterCategory
import com.example.privacy.adblock.FilterDecisionStage
import com.example.privacy.adblock.FilterRuleParser
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsMode
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsProviderPreset
import com.example.privacy.dns.DnsValidator
import com.example.privacy.dns.DnsWireCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress

class PrivacyAndAdBlockTest {

    // ---- Private DNS validation & config tests ----

    @Test
    fun dnsValidator_validatesDohUrlsStrictly() {
        assertTrue(DnsValidator.validateDohUrl("https://cloudflare-dns.com/dns-query").isValid)
        assertTrue(DnsValidator.validateDohUrl("https://dns.example.org:8443/query").isValid)

        assertFalse(DnsValidator.validateDohUrl("").isValid)
        assertFalse(DnsValidator.validateDohUrl("http://dns.example.org/dns-query").isValid)
        assertFalse(DnsValidator.validateDohUrl("https://user:pass@dns.example.org/dns-query").isValid)
        assertFalse(DnsValidator.validateDohUrl("https://dns.example.org/dns-query#frag").isValid)
        assertFalse(DnsValidator.validateDohUrl("https://dns example.org/dns-query").isValid)
    }

    @Test
    fun dnsValidator_validatesDotHostnamesStrictly() {
        assertTrue(DnsValidator.validateDotHostname("one.one.one.one").isValid)
        assertTrue(DnsValidator.validateDotHostname("dns.quad9.net").isValid)

        assertFalse(DnsValidator.validateDotHostname("").isValid)
        assertFalse(DnsValidator.validateDotHostname("tls://dns.quad9.net").isValid)
        assertFalse(DnsValidator.validateDotHostname("dns.quad9.net:853").isValid)
        assertFalse(DnsValidator.validateDotHostname("dns.quad9.net/path").isValid)
        assertFalse(DnsValidator.validateDotHostname("not a host").isValid)
    }

    @Test
    fun dnsConfig_resolvesLabelsAndEndpointsPerMode() {
        val disabled = DnsConfig(enabled = false)
        assertEquals("Disabled (System DNS)", disabled.activeProviderLabel)
        assertEquals("OS Default Resolver", disabled.activeEndpointDisplay)

        val providerDot = DnsConfig(
            enabled = true,
            mode = DnsMode.PROVIDER,
            protocol = DnsProtocol.DOT,
            providerPreset = DnsProviderPreset.QUAD9
        )
        assertEquals("Quad9", providerDot.activeProviderLabel)
        assertEquals("tls://dns.quad9.net:853", providerDot.activeEndpointDisplay)

        val customDoh = DnsConfig(
            enabled = true,
            mode = DnsMode.CUSTOM,
            protocol = DnsProtocol.DOH,
            customDohUrl = " https://resolver.myhome.example/dns-query "
        )
        assertEquals("Custom (DoH)", customDoh.activeProviderLabel)
        assertEquals("https://resolver.myhome.example/dns-query", customDoh.activeEndpointDisplay)
    }

    // ---- RFC 1035 DNS wire codec tests ----

    @Test
    fun dnsWireCodec_encodesValidQueryHeaderAndQuestion() {
        val query = DnsWireCodec.encodeQuery("example.com", DnsWireCodec.TYPE_A, transactionId = 0x1234)
        assertEquals(0x12, query[0].toInt() and 0xFF)
        assertEquals(0x34, query[1].toInt() and 0xFF)
        // Recursion Desired flag
        assertEquals(0x01, query[2].toInt() and 0xFF)
        // QDCOUNT = 1
        assertEquals(1, query[5].toInt() and 0xFF)
        // Ends with QTYPE=1 (A), QCLASS=1 (IN)
        assertEquals(DnsWireCodec.TYPE_A, query[query.size - 3].toInt() and 0xFF)
        assertEquals(1, query[query.size - 1].toInt() and 0xFF)
    }

    @Test
    fun dnsWireCodec_decodesIpv4AndIpv6AnswersWithTtlClamping() {
        val ipv4Bytes = InetAddress.getByName("93.184.216.34").address
        val ipv6Bytes = InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946").address
        val packet = buildSyntheticDnsResponse(
            questionHost = "example.com",
            records = listOf(
                Triple(DnsWireCodec.TYPE_A, 10L, ipv4Bytes),
                Triple(DnsWireCodec.TYPE_AAAA, 120L, ipv6Bytes)
            )
        )

        val decoded = DnsWireCodec.decodeResponse(packet)
        assertEquals(0, decoded.rcode)
        assertEquals(2, decoded.addresses.size)
        assertEquals("93.184.216.34", decoded.addresses[0].hostAddress)
        assertEquals("2606:2800:220:1:248:1893:25c8:1946", decoded.addresses[1].hostAddress)
        // TTL of 10s should clamp up to minimum 30s
        assertEquals(30L, decoded.minTtlSeconds)
    }

    @Test(expected = IllegalArgumentException::class)
    fun dnsWireCodec_rejectsTruncatedPacket() {
        DnsWireCodec.decodeResponse(ByteArray(4))
    }

    @Test(expected = IllegalArgumentException::class)
    fun dnsWireCodec_rejectsTruncatedRdata() {
        val bad = buildSyntheticDnsResponse(
            questionHost = "example.com",
            records = listOf(Triple(DnsWireCodec.TYPE_A, 60L, ByteArray(4)))
        ).copyOfRange(0, 38)
        DnsWireCodec.decodeResponse(bad)
    }

    // ---- FilterRuleParser tests ----

    @Test
    fun filterRuleParser_parsesAbpHostsCosmeticAndDeduplicates() {
        val raw = """
            [Adblock Plus 2.0]
            ! Comment line
            ||ads.example.com^
            ||ads.example.com^
            @@||allow.example.com^
            ||tracker.net/pixel.gif${'$'}third-party,domain=news.com|~bypass.news.com
            0.0.0.0 badhost.example
            127.0.0.1 localhost
            example.com##.promo-banner
            example.com#@#.keep-banner
        """.trimIndent()

        val result = FilterRuleParser.parseList(raw, FilterCategory.GENERAL_ADS, "test_list")
        assertEquals(4, result.networkRules.size)
        assertEquals(2, result.cosmeticRules.size)
        assertEquals(1, result.duplicateCount)
        assertEquals(0, result.unsafeSkippedCount)

        val exception = result.networkRules.first { it.isException }
        assertEquals("allow.example.com", exception.domain)

        val scoped = result.networkRules.first { it.urlPattern != null }
        assertTrue(scoped.thirdPartyOnly)
        assertTrue("news.com" in scoped.includeDomains)
        assertTrue("bypass.news.com" in scoped.excludeDomains)

        assertTrue(result.cosmeticRules.any { it.isException && it.selector == ".keep-banner" })
    }

    @Test
    fun filterRuleParser_rejectsScriptletsAndUnsafeCssPayloads() {
        val hostile = """
            example.com#%#//scriptlet('abort-on-property-read', 'ads')
            example.com##+js(set, foo, bar)
            example.com##.ad { background: url(javascript:alert(1)); }
            example.com##<script>alert(1)</script>
            ||safe-ad.example^
        """.trimIndent()

        val result = FilterRuleParser.parseList(hostile, FilterCategory.CUSTOM_LISTS, "hostile")
        assertEquals(1, result.networkRules.size)
        assertEquals(0, result.cosmeticRules.size)
        assertEquals(4, result.unsafeSkippedCount)

        assertFalse(FilterRuleParser.validateCustomRule("example.com##+js(foo)").isValid)
        assertFalse(FilterRuleParser.validateCustomRule("javascript:alert(1)").isValid)
        assertTrue(FilterRuleParser.validateCustomRule("||ads.example.org^").isValid)
    }

    // ---- AdBlockEngine priority, categories, cosmetic filtering & stats tests ----

    @Test
    fun adBlockEngine_enforcesPriorityOrderAndWhitelist() {
        val engine = AdBlockEngine()
        engine.updateCustomRules(
            listOf(
                AdBlockRuleEntity(id = 1, pattern = "@@||doubleclick.net^", ruleType = AdBlockRuleEntity.TYPE_DOMAIN, enabled = true),
                AdBlockRuleEntity(id = 2, pattern = "||custom-ad.example^", ruleType = AdBlockRuleEntity.TYPE_DOMAIN, enabled = true)
            )
        )

        // Exception overrides built-in domain block
        val excepted = engine.evaluateRequest("https://doubleclick.net/ad.js", "news.example")
        assertFalse(excepted.shouldBlock)
        assertEquals(FilterDecisionStage.EXCEPTION_RULE, excepted.stage)

        // Custom domain rule blocks
        val blocked = engine.evaluateRequest("https://sub.custom-ad.example/banner.png", "news.example")
        assertTrue(blocked.shouldBlock)
        assertEquals(FilterDecisionStage.DOMAIN_BLOCK, blocked.stage)

        // Permanent whitelist overrides custom block
        engine.updateWhitelist(permanentDomains = setOf("news.example"), temporaryDomains = emptySet())
        val whitelisted = engine.evaluateRequest("https://sub.custom-ad.example/banner.png", "sub.news.example")
        assertFalse(whitelisted.shouldBlock)
        assertEquals(FilterDecisionStage.WHITELIST, whitelisted.stage)
    }

    @Test
    fun adBlockEngine_respectsFirstPartyBuiltInSkipAndCategoryToggles() {
        val engine = AdBlockEngine()

        // Built-in rule should not block first-party asset on same domain
        val firstParty = engine.evaluateRequest("https://cdn.doubleclick.net/app.js", "doubleclick.net")
        assertFalse(firstParty.shouldBlock)

        // Disabling trackingProtectionEnabled stops TRACKING, ANALYTICS, and SOCIAL
        engine.updateConfig(
            AdBlockConfig(
                masterEnabled = true,
                trackingProtectionEnabled = false,
                annoyanceBlockingEnabled = true
            )
        )
        assertFalse(engine.evaluateRequest("https://google-analytics.com/collect", "blog.example").shouldBlock)
        assertFalse(engine.evaluateRequest("https://connect.facebook.net/fbevents.js", "blog.example").shouldBlock)
        assertTrue(engine.evaluateRequest("https://googlesyndication.com/pagead.js", "blog.example").shouldBlock)
        assertTrue(engine.evaluateRequest("https://coinhive.com/lib.js", "blog.example").shouldBlock)
    }

    @Test
    fun adBlockEngine_cosmeticScriptHonorsExceptionsAndWhitelist() {
        val engine = AdBlockEngine()
        val parsed = FilterRuleParser.parseList(
            """
            news.example##.site-banner
            news.example#@#.adsbygoogle
            """.trimIndent(),
            FilterCategory.CUSTOM_LISTS,
            "custom"
        )
        engine.updateSubscriptionRules(parsed.networkRules, parsed.cosmeticRules, activeCount = 1, lastUpdatedMs = 1000L)

        val script = engine.buildCssHidingScript("news.example")
        assertNotNull(script)
        val cssMatch = Regex("existing\\.textContent = '([^']+) \\{ display: none").find(script!!)
        assertNotNull(cssMatch)
        val selectors = cssMatch!!.groupValues[1].split(", ").map { it.trim() }.toSet()
        assertTrue(".site-banner" in selectors)
        assertFalse(".adsbygoogle" in selectors)

        engine.updateWhitelist(permanentDomains = emptySet(), temporaryDomains = setOf("news.example"))
        assertNull(engine.buildCssHidingScript("news.example"))
    }

    @Test
    fun adBlockEngine_tracksStatisticsAndPerformsFastIndexedLookup() {
        val engine = AdBlockEngine()
        val generatedRules = (1..5_000).joinToString("\n") { "||ad-host-$it.example^" }
        val parsed = FilterRuleParser.parseList(generatedRules, FilterCategory.GENERAL_ADS, "bench")
        engine.updateSubscriptionRules(parsed.networkRules, parsed.cosmeticRules, activeCount = 1, lastUpdatedMs = 2000L)

        val startNanos = System.nanoTime()
        var blockedHits = 0
        for (i in 1..1_000) {
            val host = if (i % 2 == 0) "sub.ad-host-${i}.example" else "clean-$i.example"
            if (engine.evaluateRequest("https://$host/res.js", "reader.example").shouldBlock) {
                blockedHits++
            }
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertEquals(500, blockedHits)
        val stats = engine.snapshotStats()
        assertEquals(500L, stats.totalBlocked)
        assertEquals(500L, stats.adsBlocked)
        assertTrue("Expected fast indexed lookup, took ${elapsedMs}ms", elapsedMs < 1_000L)
    }

    private fun buildSyntheticDnsResponse(
        questionHost: String,
        records: List<Triple<Int, Long, ByteArray>>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // Header
        out.write(byteArrayOf(0x00, 0x01)) // ID
        out.write(byteArrayOf(0x81.toByte(), 0x80.toByte())) // Standard response, NOERROR
        out.write(byteArrayOf(0x00, 0x01)) // QDCOUNT = 1
        out.write(byteArrayOf(0x00, records.size.toByte())) // ANCOUNT
        out.write(byteArrayOf(0x00, 0x00, 0x00, 0x00)) // NSCOUNT, ARCOUNT

        // Question
        questionHost.split('.').forEach { label ->
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size)
            out.write(b)
        }
        out.write(0)
        out.write(byteArrayOf(0x00, 0x01, 0x00, 0x01)) // QTYPE=A, QCLASS=IN

        // Answers using compression pointer 0xC00C
        records.forEach { (type, ttl, data) ->
            out.write(byteArrayOf(0xC0.toByte(), 0x0C))
            out.write(byteArrayOf(((type ushr 8) and 0xFF).toByte(), (type and 0xFF).toByte()))
            out.write(byteArrayOf(0x00, 0x01)) // CLASS IN
            out.write(
                byteArrayOf(
                    ((ttl ushr 24) and 0xFF).toByte(),
                    ((ttl ushr 16) and 0xFF).toByte(),
                    ((ttl ushr 8) and 0xFF).toByte(),
                    (ttl and 0xFF).toByte()
                )
            )
            out.write(byteArrayOf(((data.size ushr 8) and 0xFF).toByte(), (data.size and 0xFF).toByte()))
            out.write(data)
        }
        return out.toByteArray()
    }
}
