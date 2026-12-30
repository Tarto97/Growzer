package com.example

import com.example.core.AddressBarAlignment
import com.example.core.AddressBarPosition
import com.example.core.BrowserLayoutConfig
import com.example.core.NavLayoutStyle
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupDecisionAction
import com.example.privacy.popup.PopupEventType
import com.example.privacy.popup.PopupMode
import com.example.privacy.popup.PopupProtectionEngine
import com.example.userscripts.UserscriptParser
import com.example.userscripts.UserscriptPermission
import com.example.userscripts.UserscriptRecord
import com.example.userscripts.UserscriptRunAt
import com.example.userscripts.UserscriptSourceType
import com.example.userscripts.UserscriptStorageStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UxEnhancementsTest {

    // ---- Feature A: Popup Ads Blocking Agent ----

    @Test
    fun popupEngine_disabledAllowsEverything() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(PopupConfig(enabled = false, mode = PopupMode.AUTOMATIC))
        val decision = engine.evaluate(
            originUrl = "https://news.example.com/article",
            destinationUrl = "https://popads.net/popunder?zoneid=123",
            isUserGesture = false
        )
        assertEquals(PopupDecisionAction.ALLOW, decision.action)
    }

    @Test
    fun popupEngine_automaticBlocksSuspiciousAndNonGesture() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(PopupConfig(enabled = true, mode = PopupMode.AUTOMATIC))
        val decision = engine.evaluate(
            originUrl = "https://site.example.com",
            destinationUrl = "https://popcash.net/click.php?zoneid=99&token=secret",
            isUserGesture = false
        )
        assertEquals(PopupDecisionAction.BLOCK, decision.action)
        assertTrue(decision.confidence >= 70)
        // Verify sensitive query token is stripped from recorded history
        val saved = engine.recentEvents.value.firstOrNull()
        assertNotNull(saved)
        assertFalse(saved!!.destinationUrl.contains("token=secret"))
    }

    @Test
    fun popupEngine_manualAlwaysPromptsForUncertainEvent() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(PopupConfig(enabled = true, mode = PopupMode.MANUAL))
        val decision = engine.evaluate(
            originUrl = "https://site.example.com",
            destinationUrl = "https://other.example.org/promo",
            isUserGesture = false
        )
        assertEquals(PopupDecisionAction.ASK_USER, decision.action)
    }

    @Test
    fun popupEngine_smartPreservesTrustedAuthAndPaymentFlows() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(PopupConfig(enabled = true, mode = PopupMode.SMART))
        val authDecision = engine.evaluate(
            originUrl = "https://myapp.example.com",
            destinationUrl = "https://accounts.google.com/o/oauth2/auth",
            isUserGesture = true
        )
        assertEquals(PopupDecisionAction.ALLOW, authDecision.action)

        val paymentDecision = engine.evaluate(
            originUrl = "https://shop.example.com",
            destinationUrl = "https://checkout.stripe.com/c/pay/cs_test",
            isUserGesture = true
        )
        assertEquals(PopupDecisionAction.ALLOW, paymentDecision.action)
    }

    @Test
    fun popupEngine_allowlistOverridesHeuristicsAndBlocklistForcesBlock() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(
            PopupConfig(
                enabled = true,
                mode = PopupMode.AUTOMATIC,
                allowlist = setOf("trusted.example.com"),
                blocklist = setOf("blocked.example.com")
            )
        )
        assertEquals(
            PopupDecisionAction.ALLOW,
            engine.evaluate("https://trusted.example.com", "https://popads.net/pop", isUserGesture = false).action
        )
        assertEquals(
            PopupDecisionAction.BLOCK,
            engine.evaluate("https://normal.example.com", "https://blocked.example.com/offer", isUserGesture = true).action
        )
    }

    @Test
    fun popupEngine_allowOnceConsumedAfterSingleUse() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(PopupConfig(enabled = true, mode = PopupMode.AUTOMATIC))
        val now = System.currentTimeMillis()
        engine.grantAllowOnce("site.example.com", "partner.example.org")
        val first = engine.evaluate("https://site.example.com", "https://partner.example.org", isUserGesture = false, nowMs = now + 500)
        val second = engine.evaluate("https://site.example.com", "https://partner.example.org", isUserGesture = false, nowMs = now + 600)
        assertEquals(PopupDecisionAction.ALLOW, first.action)
        assertEquals(PopupDecisionAction.BLOCK, second.action)
    }

    @Test
    fun popupEngine_burstDetectionEscalatesSmartModeToBlock() {
        val engine = PopupProtectionEngine()
        engine.updateConfig(PopupConfig(enabled = true, mode = PopupMode.SMART))
        val t0 = 1_000_000L
        engine.evaluate("https://burst.example.com", "https://dest1.example.org", isUserGesture = false, eventTypeOverride = PopupEventType.JS_POPUP, nowMs = t0)
        engine.evaluate("https://burst.example.com", "https://dest2.example.org", isUserGesture = false, eventTypeOverride = PopupEventType.JS_POPUP, nowMs = t0 + 1000)
        val third = engine.evaluate("https://burst.example.com", "https://dest3.example.org", isUserGesture = false, eventTypeOverride = PopupEventType.JS_POPUP, nowMs = t0 + 2000)
        assertEquals(PopupDecisionAction.BLOCK, third.action)
        assertTrue(third.reason.contains("burst", ignoreCase = true))
    }

    // ---- Feature C: Userscript Parser & Storage ----

    @Test
    fun userscriptParser_parsesFullMetadataBlock() {
        val code = """
            // ==UserScript==
            // @name         Reader Enhancer
            // @namespace    https://growzer.example/scripts
            // @version      2.1.4
            // @description  Improves article readability
            // @author       Growzer Contributor
            // @match        https://*.example.com/articles/*
            // @include      https://blog.example.org/*
            // @exclude      https://admin.example.com/*
            // @run-at       document-idle
            // @grant        GM_getValue
            // @grant        GM_setValue
            // @grant        GM_xmlhttpRequest
            // @grant        GM_addStyle
            // @require      https://cdn.example.com/helper.js
            // @resource     themeCss https://cdn.example.com/theme.css
            // @updateURL    https://greasyfork.org/scripts/123/code.meta.js
            // @downloadURL  https://greasyfork.org/scripts/123/code.user.js
            // @noframes
            // ==/UserScript==
            console.log('ok');
        """.trimIndent()

        val meta = UserscriptParser.parseMetadata(code)
        assertEquals("Reader Enhancer", meta.name)
        assertEquals("https://growzer.example/scripts", meta.namespace)
        assertEquals("2.1.4", meta.version)
        assertEquals("Improves article readability", meta.description)
        assertEquals("Growzer Contributor", meta.author)
        assertEquals(listOf("https://*.example.com/articles/*"), meta.matches)
        assertEquals(listOf("https://blog.example.org/*"), meta.includes)
        assertEquals(listOf("https://admin.example.com/*"), meta.excludes)
        assertEquals(UserscriptRunAt.DOCUMENT_IDLE, meta.runAt)
        assertEquals(listOf("https://cdn.example.com/helper.js"), meta.requires)
        assertEquals("https://cdn.example.com/theme.css", meta.resources["themeCss"])
        assertEquals("https://greasyfork.org/scripts/123/code.meta.js", meta.updateUrl)
        assertEquals("https://greasyfork.org/scripts/123/code.user.js", meta.downloadUrl)
        assertTrue(meta.noFrames)
        assertEquals(
            setOf(
                UserscriptPermission.STORAGE,
                UserscriptPermission.NETWORK,
                UserscriptPermission.STYLE
            ),
            meta.permissions
        )
    }

    @Test
    fun userscriptParser_matchesUrlsHonorsExcludeAndBlocksInternalPages() {
        val code = """
            // ==UserScript==
            // @name Test
            // @match https://*.example.com/*
            // @exclude https://private.example.com/*
            // ==/UserScript==
        """.trimIndent()
        val meta = UserscriptParser.parseMetadata(code)
        assertTrue(UserscriptParser.matchesUrl(meta, "https://docs.example.com/page"))
        assertFalse(UserscriptParser.matchesUrl(meta, "https://private.example.com/secret"))
        assertFalse(UserscriptParser.matchesUrl(meta, "growzer://home"))
        assertFalse(UserscriptParser.matchesUrl(meta, "https://unrelated.org/"))
    }

    @Test
    fun userscriptParser_comparesVersionsAndDetectsUserJsUrls() {
        assertTrue(UserscriptParser.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(UserscriptParser.isNewerVersion("v1.2.1", "1.2.0"))
        assertFalse(UserscriptParser.isNewerVersion("1.2.0", "1.2.0"))
        assertFalse(UserscriptParser.isNewerVersion("1.1.9", "1.2.0"))
        assertTrue(UserscriptParser.isUserscriptUrl("https://greasyfork.org/scripts/1/test.user.js?v=2"))
        assertFalse(UserscriptParser.isUserscriptUrl("https://example.com/app.js"))
    }

    @Test
    fun userscriptStorageStore_isolatesPerScriptDataAndPersistsRecords() {
        val tempDir = Files.createTempDirectory("growzer_us_test").toFile()
        try {
            val store = UserscriptStorageStore(tempDir)
            val meta = UserscriptParser.parseMetadata(UserscriptParser.formatMetadataTemplate("Demo"))
            val record = UserscriptRecord(
                id = "script-1",
                metadata = meta,
                code = UserscriptParser.formatMetadataTemplate("Demo"),
                sourceType = UserscriptSourceType.MANUAL,
                grantedPermissions = setOf(UserscriptPermission.STORAGE)
            )
            store.saveScripts(listOf(record))
            store.setValue("script-1", "count", "42")
            store.setValue("script-2", "count", "7")

            assertEquals("42", store.getValue("script-1", "count", "0"))
            assertEquals("7", store.getValue("script-2", "count", "0"))

            val reloaded = UserscriptStorageStore(tempDir)
            assertEquals(1, reloaded.loadScripts().size)
            assertEquals("Demo", reloaded.loadScripts().first().metadata.name)
            assertEquals("42", reloaded.getValue("script-1", "count", "0"))

            reloaded.clearScriptStorage("script-1")
            assertEquals("0", reloaded.getValue("script-1", "count", "0"))
            assertEquals("7", reloaded.getValue("script-2", "count", "0"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ---- Feature D: Browser Layout Config ----

    @Test
    fun browserLayoutConfig_defaultsAndEnumFallbacks() {
        val defaults = BrowserLayoutConfig()
        assertEquals(AddressBarPosition.TOP, defaults.addressBarPosition)
        assertEquals(NavLayoutStyle.STANDARD, defaults.navLayoutStyle)
        assertEquals(AddressBarAlignment.CENTER, defaults.addressBarAlignment)
        assertEquals(100, defaults.addressBarWidthPercent)
        assertTrue(defaults.addressBarVisible)
        assertTrue(defaults.navToolbarVisible)

        assertEquals(AddressBarPosition.BOTTOM, AddressBarPosition.fromId("bottom"))
        assertEquals(AddressBarPosition.TOP, AddressBarPosition.fromId("unknown"))
        assertEquals(NavLayoutStyle.COMPACT, NavLayoutStyle.fromId("compact"))
        assertEquals(NavLayoutStyle.STANDARD, NavLayoutStyle.fromId("invalid"))
        assertEquals(AddressBarAlignment.START, AddressBarAlignment.fromId("start"))
        assertEquals(AddressBarAlignment.CENTER, AddressBarAlignment.fromId("invalid"))
    }
}
