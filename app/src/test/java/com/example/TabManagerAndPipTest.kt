package com.example

import com.example.core.BrowserTab
import com.example.core.TabOrganization
import com.example.video.PipParamsHelper
import com.example.video.PipVideoState
import com.example.video.VideoPipScriptBuilder
import com.example.video.VideoPipTokenGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TabManagerAndPipTest {

    private fun sampleMixedTabs(): List<BrowserTab> = listOf(
        BrowserTab(id = "std-1", url = "https://one.example", title = "One", isPrivate = false),
        BrowserTab(id = "inc-1", url = "https://p1.example", title = "Private One", isPrivate = true),
        BrowserTab(id = "std-2", url = "https://two.example", title = "Two", isPrivate = false),
        BrowserTab(id = "std-3", url = "https://three.example", title = "Three", isPrivate = false),
        BrowserTab(id = "inc-2", url = "https://p2.example", title = "Private Two", isPrivate = true)
    )

    @Test
    fun reorderTabsWithinMode_preservesModeIsolationAndIdentity() {
        val original = sampleMixedTabs()
        // Move Standard tab at mode index 0 ("std-1") to mode index 2 ("std-3")
        val afterStdMove = TabOrganization.reorderTabsWithinMode(
            allTabs = original,
            isPrivateMode = false,
            fromIndexInMode = 0,
            toIndexInMode = 2
        )
        assertEquals(listOf("std-2", "std-3", "std-1"), afterStdMove.filter { !it.isPrivate }.map { it.id })
        // Incognito tabs MUST remain untouched in exact order and positions
        assertEquals(listOf("inc-1", "inc-2"), afterStdMove.filter { it.isPrivate }.map { it.id })
        assertEquals("inc-1", afterStdMove[1].id)
        assertEquals("inc-2", afterStdMove[4].id)

        // Move Incognito tab at mode index 1 ("inc-2") to mode index 0
        val afterIncMove = TabOrganization.reorderTabsWithinMode(
            allTabs = afterStdMove,
            isPrivateMode = true,
            fromIndexInMode = 1,
            toIndexInMode = 0
        )
        assertEquals(listOf("inc-2", "inc-1"), afterIncMove.filter { it.isPrivate }.map { it.id })
        assertEquals(listOf("std-2", "std-3", "std-1"), afterIncMove.filter { !it.isPrivate }.map { it.id })
    }

    @Test
    fun reorderTabsWithinMode_ignoresOutOfBoundsOrNoOp() {
        val original = sampleMixedTabs()
        assertTrue(original === TabOrganization.reorderTabsWithinMode(original, false, 1, 1))
        assertTrue(original === TabOrganization.reorderTabsWithinMode(original, false, -1, 1))
        assertTrue(original === TabOrganization.reorderTabsWithinMode(original, true, 0, 5))
    }

    @Test
    fun moveTabToEdge_movesOnlyWithinSameMode() {
        val original = sampleMixedTabs()
        val toEnd = TabOrganization.moveTabToEdge(original, tabId = "std-1", toStart = false)
        assertEquals(listOf("std-2", "std-3", "std-1"), toEnd.filter { !it.isPrivate }.map { it.id })
        assertEquals(listOf("inc-1", "inc-2"), toEnd.filter { it.isPrivate }.map { it.id })

        val toStart = TabOrganization.moveTabToEdge(toEnd, tabId = "std-1", toStart = true)
        assertEquals(listOf("std-1", "std-2", "std-3"), toStart.filter { !it.isPrivate }.map { it.id })
    }

    @Test
    fun createIsolatedCrossModeTab_copiesOnlyUrlAndCreatesFreshId() {
        val privateSource = BrowserTab(
            id = "inc-99",
            url = "https://video.example/watch?v=1",
            title = "Secret Session",
            isPrivate = true,
            hasActiveVideo = true,
            isPlayingVideo = true,
            blockedCount = 12
        )
        val freshStd = TabOrganization.createIsolatedCrossModeTab(privateSource, targetPrivate = false)
        assertNotEquals(privateSource.id, freshStd.id)
        assertFalse(freshStd.isPrivate)
        assertEquals(privateSource.url, freshStd.url)
        assertEquals("video.example", freshStd.title)
        assertFalse(freshStd.hasActiveVideo)
        assertFalse(freshStd.isPlayingVideo)
        assertEquals(0, freshStd.blockedCount)
    }

    @Test
    fun pipParamsHelper_clampsAspectRatiosSafely() {
        assertEquals(1920 to 1080, PipParamsHelper.computeAspectRatio(1920, 1080))
        assertEquals(1080 to 1920, PipParamsHelper.computeAspectRatio(1080, 1920))
        assertEquals(16 to 9, PipParamsHelper.computeAspectRatio(0, 0))
        assertEquals(16 to 9, PipParamsHelper.computeAspectRatio(-100, 500))
        // Ultra-wide (4:1) clamped to 2.39:1
        assertEquals(239 to 100, PipParamsHelper.computeAspectRatio(4000, 1000))
        // Ultra-tall (1:4) clamped to 1:2.39
        assertEquals(100 to 239, PipParamsHelper.computeAspectRatio(1000, 4000))
    }

    @Test
    fun pipVideoState_enforcesEligibilityAndChipVisibility() {
        val unsupported = PipVideoState(
            tabId = "t1",
            hasActiveVideo = true,
            isPlaying = true,
            isSupportedOnDevice = false
        )
        assertFalse(unsupported.canEnterPip)
        assertFalse(unsupported.shouldAutoEnterOnLeave)
        assertFalse(unsupported.shouldShowFloatingChip)

        val playing = unsupported.copy(isSupportedOnDevice = true)
        assertTrue(playing.canEnterPip)
        assertTrue(playing.shouldAutoEnterOnLeave)
        assertTrue(playing.shouldShowFloatingChip)

        val dismissed = playing.copy(isChipDismissedForTab = true)
        assertTrue(dismissed.canEnterPip)
        assertTrue(dismissed.shouldAutoEnterOnLeave)
        assertFalse(dismissed.shouldShowFloatingChip)

        val inPip = playing.copy(isInPipMode = true)
        assertFalse(inPip.shouldAutoEnterOnLeave)
        assertFalse(inPip.shouldShowFloatingChip)

        val paused = playing.copy(isPlaying = false)
        assertFalse(paused.canEnterPip)
        assertFalse(paused.shouldAutoEnterOnLeave)
        assertFalse(paused.shouldShowFloatingChip)

        val fullscreenOnly = paused.copy(isCustomFullscreen = true)
        assertTrue(fullscreenOnly.canEnterPip)
        assertTrue(fullscreenOnly.shouldAutoEnterOnLeave)
        assertFalse(fullscreenOnly.shouldShowFloatingChip)
    }

    @Test
    fun videoPipScriptBuilder_isEventDrivenWithoutPollingAndNonceGated() {
        val guard = VideoPipTokenGuard()
        val token = guard.token()
        assertTrue(guard.isValid(token))
        assertFalse(guard.isValid("wrong-token"))
        assertFalse(guard.isValid(""))

        val script = VideoPipScriptBuilder.buildObserverScript(token)
        assertTrue(script.contains(VideoPipScriptBuilder.BRIDGE_NAME))
        assertTrue(script.contains(token))
        assertTrue(script.contains("loadedmetadata"))
        assertTrue(script.contains("hasCrossOriginVideoIframe"))
        assertTrue(script.contains("fullscreenchange"))
        assertTrue(script.contains("yt-navigate-finish"))
        assertTrue(script.contains("reportVideoStateV2"))
        assertTrue(script.contains("mediaKeys"))
        assertFalse("Observer script must not poll with setInterval", script.contains("setInterval"))
    }

    @Test
    fun pipVideoState_rejectsCrossOriginUnobservableIframe() {
        val crossOrigin = PipVideoState(
            tabId = "t1",
            hasActiveVideo = true,
            isPlaying = true,
            isSupportedOnDevice = true,
            isCrossOriginUnobservable = true
        )
        assertFalse(crossOrigin.canEnterPip)
        assertFalse(crossOrigin.shouldAutoEnterOnLeave)
        assertFalse(crossOrigin.shouldShowFloatingChip)
    }

    @Test
    fun pipParamsHelper_computesClampedSourceRectHint() {
        val rect = com.example.video.PipVideoRect(
            left = 0f,
            top = 56f,
            right = 360f,
            bottom = 258f,
            viewportWidth = 360f,
            viewportHeight = 720f
        )
        val result = PipParamsHelper.computeSourceRectHint(
            videoRect = rect,
            webViewLeftPx = 0,
            webViewTopPx = 120,
            webViewWidthPx = 1080,
            webViewHeightPx = 2160
        )
        val rectPx = requireNotNull(result)
        assertEquals(0, rectPx.left)
        assertEquals(288, rectPx.top)
        assertEquals(1080, rectPx.right)
        assertEquals(894, rectPx.bottom)

        // Invalid viewport returns null
        val invalid = rect.copy(viewportWidth = 0f)
        assertEquals(
            null,
            PipParamsHelper.computeSourceRectHint(invalid, 0, 0, 1080, 2160)
        )
    }

    @Test
    fun videoPipIsolationAndRestoreScripts_isolateWithoutMovingVideoOrPolling() {
        val isolate = VideoPipScriptBuilder.buildIsolateVideoScript()
        assertTrue(isolate.contains(VideoPipScriptBuilder.ISOLATION_STYLE_ID))
        assertTrue(isolate.contains(VideoPipScriptBuilder.PIP_MODE_ATTR))
        assertTrue(isolate.contains("object-fit: contain !important"))
        assertTrue(isolate.contains("transform: none !important"))
        assertTrue(isolate.contains("visibility: hidden !important"))
        assertTrue(isolate.contains("ytp-chrome-top"))
        assertTrue(isolate.contains("z-index: 2147483647 !important"))
        assertFalse("Must never poll with setInterval", isolate.contains("setInterval"))
        assertFalse("Must never detach/reparent video node", isolate.contains("appendChild(v)"))

        val restore = VideoPipScriptBuilder.buildRestorePageScript()
        assertTrue(restore.contains("removeAttribute('${VideoPipScriptBuilder.PIP_MODE_ATTR}')"))
        assertTrue(restore.contains("removeChild(style)"))
        assertTrue(restore.contains("__growzerPipSavedScroll"))

        val toggle = VideoPipScriptBuilder.buildTogglePlaybackScript()
        assertTrue(toggle.contains("v.play()"))
        assertTrue(toggle.contains("v.pause()"))

        val pause = VideoPipScriptBuilder.buildPausePlaybackScript()
        assertTrue(pause.contains(".pause()"))
    }
}
