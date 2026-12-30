package com.example

import com.example.privacy.popup.AdClassification
import com.example.privacy.popup.DomainProtectionProfile
import com.example.privacy.popup.InPageProtectionScriptBuilder
import com.example.privacy.popup.MultiSignalInput
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupDecisionAction
import com.example.privacy.popup.PopupEventType
import com.example.privacy.popup.PopupMode
import com.example.privacy.popup.PopupProtectionEngine
import com.example.privacy.popup.ProtectionCategory
import com.example.privacy.popup.RedirectProtectionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalAdProtectionTest {

    // ---------------- RedirectProtectionEngine Tests ----------------

    @Test
    fun redirectEngine_allowsSameSiteAndAuthPaymentRedirects() {
        val engine = RedirectProtectionEngine()
        val cfg = PopupConfig(mode = PopupMode.AUTOMATIC)

        val sameSite = engine.evaluateRedirect(
            tabId = "t1",
            originUrl = "https://example.com/start",
            destinationUrl = "https://m.example.com/article",
            isRedirect = true,
            hasGesture = false,
            config = cfg,
            nowMs = 1_000L
        )
        assertEquals(PopupDecisionAction.ALLOW, sameSite.action)
        assertEquals(AdClassification.LEGITIMATE_UI, sameSite.classification)

        val ssoRedirect = engine.evaluateRedirect(
            tabId = "t1",
            originUrl = "https://shop.example.org/login",
            destinationUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            isRedirect = true,
            hasGesture = false,
            config = cfg,
            nowMs = 2_000L
        )
        assertEquals(PopupDecisionAction.ALLOW, ssoRedirect.action)
        assertEquals(AdClassification.LEGITIMATE_UI, ssoRedirect.classification)

        val userCheckout = engine.evaluateRedirect(
            tabId = "t1",
            originUrl = "https://store.example.org/cart",
            destinationUrl = "https://billing.partner.example/checkout",
            isRedirect = true,
            hasGesture = true,
            config = cfg,
            nowMs = 3_000L
        )
        assertEquals(PopupDecisionAction.ALLOW, userCheckout.action)
    }

    @Test
    fun redirectEngine_blocksCrossDomainAutoRedirectAndDetectsChainsAndLoops() {
        val engine = RedirectProtectionEngine()
        val cfg = PopupConfig(mode = PopupMode.AUTOMATIC, detectRedirectChains = true)

        val firstHop = engine.evaluateRedirect(
            tabId = "tab-r",
            originUrl = "https://news.example.com/story",
            destinationUrl = "https://tracker-a.invalid/hop",
            isRedirect = true,
            hasGesture = false,
            config = cfg,
            nowMs = 10_000L
        )
        assertEquals(PopupDecisionAction.BLOCK, firstHop.action)

        val secondHop = engine.evaluateRedirect(
            tabId = "tab-r",
            originUrl = "https://tracker-a.invalid/hop",
            destinationUrl = "https://offer-b.invalid/landing?zoneid=123",
            isRedirect = true,
            hasGesture = false,
            config = cfg,
            nowMs = 11_000L
        )
        assertEquals(PopupDecisionAction.BLOCK, secondHop.action)
        assertEquals(PopupEventType.REDIRECT_CHAIN, secondHop.eventType)

        val thirdLoopHop = engine.evaluateRedirect(
            tabId = "tab-r",
            originUrl = "https://other.invalid/a",
            destinationUrl = "https://offer-b.invalid/landing",
            isRedirect = true,
            hasGesture = false,
            config = cfg,
            nowMs = 12_000L
        )
        assertEquals(PopupDecisionAction.BLOCK, thirdLoopHop.action)
        assertTrue(thirdLoopHop.confidence >= 70)

        engine.clearTab("tab-r")
    }

    @Test
    fun redirectEngine_detectsMetaRefreshAndRespectsSubdomainProfile() {
        val engine = RedirectProtectionEngine()
        val cfg = PopupConfig(mode = PopupMode.SMART)

        val metaDecision = engine.evaluateRedirect(
            tabId = "tab-m",
            originUrl = "https://blog.example.com/post",
            destinationUrl = "https://popads.net/click.php?aff_id=99",
            isRedirect = true,
            hasGesture = false,
            config = cfg,
            isMetaRefresh = true,
            nowMs = 5_000L
        )
        assertEquals(PopupDecisionAction.BLOCK, metaDecision.action)
        assertEquals(PopupEventType.META_REFRESH, metaDecision.eventType)

        val cfgWithProfile = cfg.copy(
            domainProfiles = mapOf("example.com" to DomainProtectionProfile(allowRedirects = true))
        )
        val allowedByParent = engine.evaluateRedirect(
            tabId = "tab-m",
            originUrl = "https://m.example.com/post",
            destinationUrl = "https://external.partner.org/view",
            isRedirect = true,
            hasGesture = false,
            config = cfgWithProfile,
            isMetaRefresh = true,
            nowMs = 6_000L
        )
        assertEquals(PopupDecisionAction.ALLOW, allowedByParent.action)
    }

    // ---------------- PopupProtectionEngine Tests ----------------

    @Test
    fun classifyMultiSignal_neverFlagsVisualOnlyAndHonorsContextAndLearning() {
        val engine = PopupProtectionEngine()

        // Visual-only signal (e.g. large fixed element) MUST remain UNKNOWN
        val visualOnly = engine.classifyMultiSignal(
            MultiSignalInput(visualSignalCount = 2)
        )
        assertEquals(AdClassification.UNKNOWN, visualOnly)

        // Multi-signal (DOM + visual + behavioral) reaches HIGH_CONFIDENCE_AD
        val multiSignal = engine.classifyMultiSignal(
            MultiSignalInput(domSignalCount = 1, visualSignalCount = 1, behavioralSignalCount = 1)
        )
        assertEquals(AdClassification.HIGH_CONFIDENCE_AD, multiSignal)

        // Known ad origin + DOM signal reaches CONFIRMED_AD
        val confirmed = engine.classifyMultiSignal(
            MultiSignalInput(isKnownAdOrigin = true, domSignalCount = 1)
        )
        assertEquals(AdClassification.CONFIRMED_AD, confirmed)

        // Legitimate UI context overrides even suspicious signals
        val legit = engine.classifyMultiSignal(
            MultiSignalInput(isKnownAdOrigin = true, domSignalCount = 2, hasLegitimateContext = true)
        )
        assertEquals(AdClassification.LEGITIMATE_UI, legit)

        // Local learned signatures take precedence when no legitimate context flag blocks them
        engine.updateConfig(
            PopupConfig(
                learnedAllowedSignatures = setOf("example.com|div.promo|"),
                learnedBlockedSignatures = setOf("example.com|div.sticky-ad|ads.net")
            )
        )
        assertEquals(
            AdClassification.LEGITIMATE_UI,
            engine.classifyMultiSignal(MultiSignalInput(isKnownAdOrigin = true, signature = "example.com|div.promo|"))
        )
        assertEquals(
            AdClassification.CONFIRMED_AD,
            engine.classifyMultiSignal(MultiSignalInput(visualSignalCount = 1, signature = "example.com|div.sticky-ad|ads.net"))
        )
    }

    @Test
    fun popupEngine_validatesSessionNonceAndTracksSubdomainProfiles() {
        val engine = PopupProtectionEngine()
        val token = engine.sessionToken()
        assertTrue(token.length >= 32)
        assertTrue(engine.isValidToken(token))
        assertFalse(engine.isValidToken("spoofed-token"))
        assertFalse(engine.isValidToken(""))

        engine.updateConfig(
            PopupConfig(
                domainProfiles = mapOf(
                    "example.com" to DomainProtectionProfile(allowPopups = true, allowVideoAds = true)
                )
            )
        )
        val inherited = engine.profileForHost("https://m.example.com/watch")
        assertNotNull(inherited)
        assertTrue(inherited?.allowPopups == true)
        assertTrue(inherited?.allowVideoAds == true)
        assertNull(engine.profileForHost("https://other.org/"))
    }

    @Test
    fun popupEngine_incrementsStatsOnlyOnCompletedActionsAndResetsOnClear() {
        val engine = PopupProtectionEngine()
        // MANUAL mode emits ASK_USER -> must NOT increment completed-action stats
        engine.updateConfig(PopupConfig(mode = PopupMode.MANUAL))
        val askDecision = engine.evaluate(
            originUrl = "https://site.example/",
            destinationUrl = "https://popads.net/pop.php",
            isUserGesture = false,
            nowMs = 1_000L
        )
        assertEquals(PopupDecisionAction.ASK_USER, askDecision.action)
        assertEquals(0L, engine.stats.value.totalActions)
        assertEquals(0, engine.blockedCount())

        // Completed actions increment exact per-category counters
        engine.recordActionCompleted(
            category = ProtectionCategory.OVERLAY,
            originHost = "site.example",
            destinationHost = "site.example",
            destinationUrl = "https://site.example/",
            reason = "Dismissed via close button",
            classification = AdClassification.HIGH_CONFIDENCE_AD,
            result = "Dismissed"
        )
        engine.recordNetworkAdBlocked("site.example", "https://doubleclick.net/ad.js", "EasyList")
        engine.recordActionCompleted(
            category = ProtectionCategory.CLICK_LAYER,
            originHost = "site.example",
            destinationHost = "site.example",
            destinationUrl = "https://site.example/",
            reason = "Transparent click interceptor",
            classification = AdClassification.HIGH_CONFIDENCE_AD,
            result = "Neutralized"
        )

        val snapshot = engine.stats.value
        assertEquals(1L, snapshot.dismissedOverlays)
        assertEquals(1L, snapshot.blockedNetworkAds)
        assertEquals(1L, snapshot.neutralizedClickLayers)
        assertEquals(3L, snapshot.totalActions)
        assertEquals(3, engine.blockedCount())

        engine.clearHistory()
        assertEquals(0L, engine.stats.value.totalActions)
        assertEquals(0, engine.blockedCount())
        assertTrue(engine.recentEvents.value.isEmpty())
    }

    // ---------------- InPageProtectionScriptBuilder Tests ----------------

    @Test
    fun scriptBuilder_generatesSafeGuardedAgentRestoreAndEnhancedPickerScripts() {
        val token = "test-nonce-123456"
        val cfg = PopupConfig(
            enabled = true,
            mode = PopupMode.SMART,
            smartCloseButtonDetection = true,
            protectVideoAds = true,
            detectSuspiciousClickLayers = true
        )
        val agent = InPageProtectionScriptBuilder.buildAgentScript(
            token = token,
            host = "example.com",
            config = cfg,
            profile = null
        )
        assertTrue(agent.contains(InPageProtectionScriptBuilder.BRIDGE_NAME))
        assertTrue(agent.contains(token))
        assertTrue(agent.contains("MutationObserver"))
        assertTrue(agent.contains("isSafeWebsiteUi"))
        assertTrue(agent.contains("findVerifiedCloseButton"))
        assertTrue(agent.contains("pointer-events"))
        assertTrue(agent.contains("signals >= 2 && score >= 55"))
        assertTrue(agent.contains("scanMetaRefresh"))

        val restore = InPageProtectionScriptBuilder.buildRestoreScript()
        assertTrue(restore.contains("__growzerRemovedElements"))
        assertTrue(restore.contains("data-growzer-ad-hidden"))

        val picker = InPageProtectionScriptBuilder.buildEnhancedPickerScript(token)
        assertTrue(picker.contains("onElementInspected"))
        assertTrue(picker.contains(token))
        assertTrue(picker.contains("data-growzer-preview-hidden"))

        val cancel = InPageProtectionScriptBuilder.buildCancelPreviewScript()
        assertTrue(cancel.contains("__growzerPreviewEl"))

        val confirm = InPageProtectionScriptBuilder.buildConfirmPreviewHideScript()
        assertTrue(confirm.contains("display"))
    }
}
