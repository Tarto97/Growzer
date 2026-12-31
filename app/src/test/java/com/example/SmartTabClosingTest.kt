package com.example

import com.example.core.BrowserTab
import com.example.core.GROWZER_HOME_URL
import com.example.core.TabOrganization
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
class SmartTabClosingTest {

    private fun fourTabs(isPrivate: Boolean = false): List<BrowserTab> = listOf(
        BrowserTab(id = "a", url = "https://a.example", title = "Tab A", isPrivate = isPrivate),
        BrowserTab(id = "b", url = "https://b.example", title = "Tab B", isPrivate = isPrivate),
        BrowserTab(id = "c", url = "https://c.example", title = "Tab C", isPrivate = isPrivate),
        BrowserTab(id = "d", url = "https://d.example", title = "Tab D", isPrivate = isPrivate)
    )

    private fun mixedTabs(): List<BrowserTab> = listOf(
        BrowserTab(id = "std-1", url = "https://s1.example", title = "Std 1", isPrivate = false),
        BrowserTab(id = "inc-1", url = "https://i1.example", title = "Inc 1", isPrivate = true),
        BrowserTab(id = "std-2", url = "https://s2.example", title = "Std 2", isPrivate = false),
        BrowserTab(id = "std-3", url = "https://s3.example", title = "Std 3", isPrivate = false),
        BrowserTab(id = "inc-2", url = "https://i2.example", title = "Inc 2", isPrivate = true),
        BrowserTab(id = "inc-3", url = "https://i3.example", title = "Inc 3", isPrivate = true)
    )

    @Test
    fun closeMiddleActiveTab_selectsNextTabInOrder_standardAndIncognito() {
        for (isPrivate in listOf(false, true)) {
            val result = TabOrganization.closeTabWithSmartSelection(
                allTabs = fourTabs(isPrivate),
                activeTabId = "b",
                closingTabId = "b"
            )
            assertEquals(listOf("a", "c", "d"), result.tabs.map { it.id })
            assertEquals("c", result.activeTabId)
            assertEquals("c", result.destinationTab?.id)
            assertTrue(result.activeTabChanged)
            assertFalse(result.clearedLastPrivateTab)
        }
    }

    @Test
    fun closeLastActiveTab_selectsPreviousTabInOrder_standardAndIncognito() {
        for (isPrivate in listOf(false, true)) {
            val result = TabOrganization.closeTabWithSmartSelection(
                allTabs = fourTabs(isPrivate),
                activeTabId = "d",
                closingTabId = "d"
            )
            assertEquals(listOf("a", "b", "c"), result.tabs.map { it.id })
            assertEquals("c", result.activeTabId)
            assertEquals("c", result.destinationTab?.id)
            assertTrue(result.activeTabChanged)
            assertFalse(result.clearedLastPrivateTab)
        }
    }

    @Test
    fun closeFirstActiveTab_selectsNextTabInOrder_standardAndIncognito() {
        for (isPrivate in listOf(false, true)) {
            val result = TabOrganization.closeTabWithSmartSelection(
                allTabs = fourTabs(isPrivate),
                activeTabId = "a",
                closingTabId = "a"
            )
            assertEquals(listOf("b", "c", "d"), result.tabs.map { it.id })
            assertEquals("b", result.activeTabId)
            assertEquals("b", result.destinationTab?.id)
            assertTrue(result.activeTabChanged)
        }
    }

    @Test
    fun closeInactiveTab_keepsCurrentActiveTabUnchanged() {
        val tabs = fourTabs(false)
        val result = TabOrganization.closeTabWithSmartSelection(
            allTabs = tabs,
            activeTabId = "b",
            closingTabId = "d"
        )
        assertEquals(listOf("a", "b", "c"), result.tabs.map { it.id })
        assertEquals("b", result.activeTabId)
        assertEquals("b", result.destinationTab?.id)
        assertFalse(result.activeTabChanged)
    }

    @Test
    fun closeOnlyRemainingStandardTab_createsFreshHomepageTab() {
        val onlyTab = BrowserTab(id = "only", url = "https://only.example", title = "Only", isPrivate = false)
        val result = TabOrganization.closeTabWithSmartSelection(
            allTabs = listOf(onlyTab),
            activeTabId = "only",
            closingTabId = "only"
        )
        assertEquals(1, result.tabs.size)
        assertEquals(GROWZER_HOME_URL, result.tabs.first().url)
        assertFalse(result.tabs.first().isPrivate)
        assertEquals(result.tabs.first().id, result.activeTabId)
        assertTrue(result.activeTabChanged)
        assertFalse(result.clearedLastPrivateTab)
    }

    @Test
    fun closeMultipleTabsSequentially_followsUpdatedOrderAndAvoidsHomepageUntilEmpty() {
        // Start with [A, B(active), C, D]
        var tabs = fourTabs(false)
        var activeId = "b"

        // Close B -> C active, remaining [A, C, D]
        var r = TabOrganization.closeTabWithSmartSelection(tabs, activeId, "b")
        tabs = r.tabs
        activeId = r.activeTabId
        assertEquals(listOf("a", "c", "d"), tabs.map { it.id })
        assertEquals("c", activeId)

        // Close C -> D active, remaining [A, D]
        r = TabOrganization.closeTabWithSmartSelection(tabs, activeId, "c")
        tabs = r.tabs
        activeId = r.activeTabId
        assertEquals(listOf("a", "d"), tabs.map { it.id })
        assertEquals("d", activeId)

        // Close D (now last) -> A active (previous), remaining [A]
        r = TabOrganization.closeTabWithSmartSelection(tabs, activeId, "d")
        tabs = r.tabs
        activeId = r.activeTabId
        assertEquals(listOf("a"), tabs.map { it.id })
        assertEquals("a", activeId)

        // Close A (only remaining) -> fresh Home tab
        r = TabOrganization.closeTabWithSmartSelection(tabs, activeId, "a")
        assertEquals(1, r.tabs.size)
        assertEquals(GROWZER_HOME_URL, r.tabs.first().url)
        assertEquals(r.tabs.first().id, r.activeTabId)
    }

    @Test
    fun standardAndIncognitoIsolation_neverSwitchesModesWhileSameModeTabsExist() {
        val tabs = mixedTabs()
        // Close active Standard tab "std-2" -> must pick "std-3", NOT "inc-3" (remaining.last())
        val stdClose = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "std-2", closingTabId = "std-2")
        assertEquals("std-3", stdClose.activeTabId)
        assertFalse(stdClose.destinationTab!!.isPrivate)
        assertEquals(listOf("inc-1", "inc-2", "inc-3"), stdClose.tabs.filter { it.isPrivate }.map { it.id })

        // Close active Standard last tab "std-3" -> must pick "std-2" (previous Standard), NOT "inc-2"
        val stdLast = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "std-3", closingTabId = "std-3")
        assertEquals("std-2", stdLast.activeTabId)
        assertFalse(stdLast.destinationTab!!.isPrivate)

        // Close active Incognito tab "inc-2" -> must pick "inc-3"
        val incMid = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "inc-2", closingTabId = "inc-2")
        assertEquals("inc-3", incMid.activeTabId)
        assertTrue(incMid.destinationTab!!.isPrivate)

        // Close active Incognito last tab "inc-3" -> must pick "inc-2"
        val incLast = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "inc-3", closingTabId = "inc-3")
        assertEquals("inc-2", incLast.activeTabId)
        assertTrue(incLast.destinationTab!!.isPrivate)
    }

    @Test
    fun closeLastStandardTabWhenIncognitoExists_opensStandardHomeWithoutEnteringIncognito() {
        val tabs = listOf(
            BrowserTab(id = "std-only", url = "https://std.example", title = "Std", isPrivate = false),
            BrowserTab(id = "inc-1", url = "https://inc.example", title = "Inc", isPrivate = true)
        )
        val result = TabOrganization.closeTabWithSmartSelection(
            allTabs = tabs,
            activeTabId = "std-only",
            closingTabId = "std-only"
        )
        val dest = requireNotNull(result.destinationTab)
        assertFalse(dest.isPrivate)
        assertEquals(GROWZER_HOME_URL, dest.url)
        assertEquals(dest.id, result.activeTabId)
        // Existing Incognito tab preserved untouched
        assertEquals(listOf("inc-1"), result.tabs.filter { it.isPrivate }.map { it.id })
        assertFalse(result.clearedLastPrivateTab)
    }

    @Test
    fun closeLastIncognitoTab_preservesEmptyIncognitoStateAndMarksCleared() {
        // With Standard tabs present
        val mixed = listOf(
            BrowserTab(id = "std-1", url = "https://s1.example", title = "Std 1", isPrivate = false),
            BrowserTab(id = "std-2", url = "https://s2.example", title = "Std 2", isPrivate = false),
            BrowserTab(id = "inc-only", url = "https://inc.example", title = "Inc", isPrivate = true)
        )
        val resMixed = TabOrganization.closeTabWithSmartSelection(
            allTabs = mixed,
            activeTabId = "inc-only",
            closingTabId = "inc-only"
        )
        assertTrue(resMixed.clearedLastPrivateTab)
        assertTrue(resMixed.tabs.none { it.isPrivate })
        assertEquals(listOf("std-1", "std-2"), resMixed.tabs.map { it.id })
        assertFalse(resMixed.destinationTab!!.isPrivate)

        // When Incognito tab is the ONLY tab left at all
        val onlyInc = listOf(
            BrowserTab(id = "inc-only", url = "https://inc.example", title = "Inc", isPrivate = true)
        )
        val resOnly = TabOrganization.closeTabWithSmartSelection(
            allTabs = onlyInc,
            activeTabId = "inc-only",
            closingTabId = "inc-only"
        )
        assertTrue(resOnly.clearedLastPrivateTab)
        assertEquals(1, resOnly.tabs.size)
        assertEquals(GROWZER_HOME_URL, resOnly.tabs.first().url)
        assertFalse(resOnly.tabs.first().isPrivate)
    }

    @Test
    fun closeAfterDragAndDropReorder_usesUpdatedTabOrder() {
        // Original order: [a, b, c, d]
        // Drag "d" to index 1 -> [a, d, b, c]
        val reordered = TabOrganization.reorderTabsWithinMode(
            allTabs = fourTabs(false),
            isPrivateMode = false,
            fromIndexInMode = 3,
            toIndexInMode = 1
        )
        assertEquals(listOf("a", "d", "b", "c"), reordered.map { it.id })

        // Close active "d" -> next in NEW order is "b" (NOT homepage or "c")
        val closeD = TabOrganization.closeTabWithSmartSelection(reordered, activeTabId = "d", closingTabId = "d")
        assertEquals(listOf("a", "b", "c"), closeD.tabs.map { it.id })
        assertEquals("b", closeD.activeTabId)

        // Drag "a" to end -> [b, c, a], close active "a" -> previous is "c"
        val reordered2 = TabOrganization.moveTabToEdge(closeD.tabs, tabId = "a", toStart = false)
        assertEquals(listOf("b", "c", "a"), reordered2.map { it.id })
        val closeA = TabOrganization.closeTabWithSmartSelection(reordered2, activeTabId = "a", closingTabId = "a")
        assertEquals(listOf("b", "c"), closeA.tabs.map { it.id })
        assertEquals("c", closeA.activeTabId)
    }

    @Test
    fun closeNonExistentTab_isSafeNoOp() {
        val tabs = fourTabs(false)
        val result = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "b", closingTabId = "missing")
        assertEquals(tabs, result.tabs)
        assertEquals("b", result.activeTabId)
        assertNull(result.closedTab)
        assertFalse(result.activeTabChanged)
        assertFalse(result.clearedLastPrivateTab)
    }

    @Test
    fun closeAllPrivateTabs_keepsStandardActiveTabOrFallsBackCleanly() {
        val mixed = mixedTabs()
        // Active is Standard -> keep it unchanged
        val (tabsKept, activeKept) = TabOrganization.closeAllPrivateTabsWithSmartSelection(mixed, activeTabId = "std-2")
        assertEquals(listOf("std-1", "std-2", "std-3"), tabsKept.map { it.id })
        assertEquals("std-2", activeKept)

        // Active is Incognito -> select valid Standard tab
        val (tabsFallback, activeFallback) = TabOrganization.closeAllPrivateTabsWithSmartSelection(mixed, activeTabId = "inc-2")
        assertEquals(listOf("std-1", "std-2", "std-3"), tabsFallback.map { it.id })
        assertTrue(tabsFallback.any { it.id == activeFallback })

        // Only Incognito tabs existed -> fresh Standard Homepage tab
        val (tabsEmpty, activeEmpty) = TabOrganization.closeAllPrivateTabsWithSmartSelection(fourTabs(true), activeTabId = "b")
        assertEquals(1, tabsEmpty.size)
        assertEquals(GROWZER_HOME_URL, tabsEmpty.first().url)
        assertEquals(tabsEmpty.first().id, activeEmpty)
    }

    @Test
    fun pipTabUnaffectedByClosingOtherTabs_destinationTabPreservesVideoFlag() {
        val tabs = listOf(
            BrowserTab(id = "a", url = "https://video.example", title = "Video", hasActiveVideo = true, isPlayingVideo = true),
            BrowserTab(id = "b", url = "https://b.example", title = "Tab B"),
            BrowserTab(id = "c", url = "https://c.example", title = "Tab C")
        )
        // Close active Tab B while Tab A holds active video/PiP state
        val result = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "b", closingTabId = "b")
        assertEquals("c", result.activeTabId)
        val pipTabAfter = result.tabs.first { it.id == "a" }
        assertTrue(pipTabAfter.hasActiveVideo)
        assertTrue(pipTabAfter.isPlayingVideo)
        assertFalse(result.tabs.any { it.id == "b" })
    }

    @Test
    fun backNavigation_switchesToParentTabBeforeNeighbor_evenAfterReorder() {
        val tabs = listOf(
            BrowserTab(id = "child", url = "https://child.example", title = "Child", parentTabId = "parent"),
            BrowserTab(id = "other", url = "https://other.example", title = "Other"),
            BrowserTab(id = "parent", url = "https://parent.example", title = "Parent")
        )
        val action = TabOrganization.resolveBackNavigation(tabs, activeTabId = "child")
        assertEquals(TabOrganization.BackNavigationAction.SwitchToTab("parent"), action)
    }

    @Test
    fun backNavigation_switchesToPreviousTabInSameModeWhenNoParent() {
        val tabs = listOf(
            BrowserTab(id = "std-1", url = "https://s1.example", title = "S1", isPrivate = false),
            BrowserTab(id = "inc-1", url = "https://i1.example", title = "I1", isPrivate = true),
            BrowserTab(id = "std-2", url = "https://s2.example", title = "S2", isPrivate = false)
        )
        // Standard tab goes back to previous Standard tab, never Incognito
        assertEquals(
            TabOrganization.BackNavigationAction.SwitchToTab("std-1"),
            TabOrganization.resolveBackNavigation(tabs, activeTabId = "std-2")
        )
        // Incognito tab at index 0 of Incognito mode navigates Home cleanly, never to std-1
        assertEquals(
            TabOrganization.BackNavigationAction.NavigateHome,
            TabOrganization.resolveBackNavigation(tabs, activeTabId = "inc-1")
        )
    }

    @Test
    fun backNavigation_firstTabNavigatesHome_andHomeTabExits() {
        val singleWeb = listOf(
            BrowserTab(id = "a", url = "https://a.example", title = "A")
        )
        assertEquals(
            TabOrganization.BackNavigationAction.NavigateHome,
            TabOrganization.resolveBackNavigation(singleWeb, activeTabId = "a")
        )

        val singleHome = listOf(
            BrowserTab(id = "a", url = GROWZER_HOME_URL, title = "New Tab")
        )
        assertEquals(
            TabOrganization.BackNavigationAction.Exit,
            TabOrganization.resolveBackNavigation(singleHome, activeTabId = "a")
        )
    }

    @Test
    fun closeParentTab_clearsChildParentTabIdAndBackFallsBackCleanly() {
        val tabs = listOf(
            BrowserTab(id = "parent", url = "https://parent.example", title = "Parent"),
            BrowserTab(id = "child", url = "https://child.example", title = "Child", parentTabId = "parent")
        )
        val afterClose = TabOrganization.closeTabWithSmartSelection(tabs, activeTabId = "parent", closingTabId = "parent")
        assertEquals("child", afterClose.activeTabId)
        assertNull(afterClose.tabs.first { it.id == "child" }.parentTabId)
        assertEquals(
            TabOrganization.BackNavigationAction.NavigateHome,
            TabOrganization.resolveBackNavigation(afterClose.tabs, activeTabId = "child")
        )
    }
}
