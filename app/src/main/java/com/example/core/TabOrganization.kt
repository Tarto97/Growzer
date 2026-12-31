package com.example.core

/**
 * Pure, non-destructive tab ordering helpers preserving strict Standard/Incognito isolation
 * and stable tab identity across drag-and-drop moves and contextual actions.
 */
object TabOrganization {

    /**
     * Reorders tabs exclusively within the specified browsing mode slice (Standard or Incognito).
     * Never moves a tab across modes and never alters tab IDs or active tab selection.
     */
    fun reorderTabsWithinMode(
        allTabs: List<BrowserTab>,
        isPrivateMode: Boolean,
        fromIndexInMode: Int,
        toIndexInMode: Int
    ): List<BrowserTab> {
        val modeIndices = allTabs.indices.filter { allTabs[it].isPrivate == isPrivateMode }
        if (fromIndexInMode == toIndexInMode ||
            fromIndexInMode !in modeIndices.indices ||
            toIndexInMode !in modeIndices.indices
        ) {
            return allTabs
        }

        val modeTabs = modeIndices.map { allTabs[it] }.toMutableList()
        val moved = modeTabs.removeAt(fromIndexInMode)
        modeTabs.add(toIndexInMode, moved)

        val result = allTabs.toMutableList()
        modeIndices.forEachIndexed { slicePos, originalIdx ->
            result[originalIdx] = modeTabs[slicePos]
        }
        return result
    }

    /**
     * Moves a tab to the beginning or end of its own browsing mode slice.
     */
    fun moveTabToEdge(
        allTabs: List<BrowserTab>,
        tabId: String,
        toStart: Boolean
    ): List<BrowserTab> {
        val tab = allTabs.firstOrNull { it.id == tabId } ?: return allTabs
        val modeTabs = allTabs.filter { it.isPrivate == tab.isPrivate }
        val fromIdx = modeTabs.indexOfFirst { it.id == tabId }
        if (fromIdx == -1 || modeTabs.size <= 1) return allTabs
        val targetIdx = if (toStart) 0 else modeTabs.lastIndex
        return reorderTabsWithinMode(allTabs, tab.isPrivate, fromIdx, targetIdx)
    }

    /**
     * Creates a safe URL-only copy for cross-mode opening without copying any session,
     * cookie, or private state metadata.
     */
    fun createIsolatedCrossModeTab(source: BrowserTab, targetPrivate: Boolean): BrowserTab {
        return BrowserTab(
            url = if (source.isHome) GROWZER_HOME_URL else source.url,
            title = if (source.isHome) {
                if (targetPrivate) "Incognito Tab" else "New Tab"
            } else {
                source.domain.ifBlank { source.displayTitle }
            },
            isPrivate = targetPrivate,
            isDesktopMode = source.isDesktopMode,
            showImages = source.showImages,
            zoomPercent = source.zoomPercent
        )
    }

    /**
     * Result of a unified, mode-isolated tab close operation.
     */
    data class TabCloseResult(
        val tabs: List<BrowserTab>,
        val activeTabId: String,
        val closedTab: BrowserTab?,
        val activeTabChanged: Boolean,
        val clearedLastPrivateTab: Boolean,
        val destinationTab: BrowserTab?
    )

    /**
     * Removes [closingTabId] and selects the next active tab according to current Tab Manager order:
     * 1. If closing an inactive tab (and current [activeTabId] still exists), keep [activeTabId] unchanged.
     * 2. If closing the active tab and other tabs remain in the SAME browsing mode:
     *    - Prefer the next tab after the closed tab's position in that mode.
     *    - Otherwise select the previous tab before the closed tab's position in that mode.
     *    - Never switch across Standard and Incognito modes while same-mode tabs exist.
     * 3. If closing the last Standard tab, create a fresh Standard Dashboard/Homepage tab
     *    without jumping into Incognito tabs.
     * 4. If closing the last Incognito tab, mark [TabCloseResult.clearedLastPrivateTab] = true
     *    without spawning a replacement Incognito tab (preserving the Incognito empty state),
     *    creating a fresh Standard Homepage tab only when no tabs remain at all.
     */
    fun closeTabWithSmartSelection(
        allTabs: List<BrowserTab>,
        activeTabId: String,
        closingTabId: String,
        createFallbackHomeTab: (isPrivate: Boolean) -> BrowserTab = { isPrivate ->
            BrowserTab(url = GROWZER_HOME_URL, isPrivate = isPrivate)
        }
    ): TabCloseResult {
        val closedTab = allTabs.firstOrNull { it.id == closingTabId }
            ?: return TabCloseResult(
                tabs = allTabs,
                activeTabId = activeTabId,
                closedTab = null,
                activeTabChanged = false,
                clearedLastPrivateTab = false,
                destinationTab = allTabs.firstOrNull { it.id == activeTabId }
            )

        val modeTabs = allTabs.filter { it.isPrivate == closedTab.isPrivate }
        val closedIndexInMode = modeTabs.indexOfFirst { it.id == closingTabId }

        val remaining = allTabs
            .filterNot { it.id == closingTabId }
            .map { if (it.parentTabId == closingTabId) it.copy(parentTabId = null) else it }
        val remainingInMode = remaining.filter { it.isPrivate == closedTab.isPrivate }
        val clearedLastPrivateTab = closedTab.isPrivate && remainingInMode.isEmpty()

        val isClosingActive = activeTabId == closingTabId
        val currentActiveStillExists = remaining.firstOrNull { it.id == activeTabId }

        // Inactive tab closed: keep current active tab untouched
        if (!isClosingActive && currentActiveStillExists != null) {
            return TabCloseResult(
                tabs = remaining,
                activeTabId = activeTabId,
                closedTab = closedTab,
                activeTabChanged = false,
                clearedLastPrivateTab = clearedLastPrivateTab,
                destinationTab = currentActiveStillExists
            )
        }

        // Same-mode neighbor selection (next first, then previous, then sole remaining tab)
        if (remainingInMode.isNotEmpty()) {
            val candidate = when {
                closedIndexInMode != -1 && closedIndexInMode + 1 < modeTabs.size ->
                    modeTabs[closedIndexInMode + 1]
                closedIndexInMode > 0 ->
                    modeTabs[closedIndexInMode - 1]
                else -> remainingInMode.first()
            }
            val validatedDestination = remainingInMode.firstOrNull { it.id == candidate.id }
                ?: remainingInMode.first()
            return TabCloseResult(
                tabs = remaining,
                activeTabId = validatedDestination.id,
                closedTab = closedTab,
                activeTabChanged = validatedDestination.id != activeTabId,
                clearedLastPrivateTab = false,
                destinationTab = validatedDestination
            )
        }

        // Last tab in Standard mode closed: stay in Standard mode on Dashboard/Homepage
        if (!closedTab.isPrivate) {
            val freshHome = createFallbackHomeTab(false)
            return TabCloseResult(
                tabs = remaining + freshHome,
                activeTabId = freshHome.id,
                closedTab = closedTab,
                activeTabChanged = freshHome.id != activeTabId,
                clearedLastPrivateTab = false,
                destinationTab = freshHome
            )
        }

        // Last tab in Incognito mode closed: leave Incognito list empty (preserves empty state)
        return if (remaining.isEmpty()) {
            val freshHome = createFallbackHomeTab(false)
            TabCloseResult(
                tabs = listOf(freshHome),
                activeTabId = freshHome.id,
                closedTab = closedTab,
                activeTabChanged = freshHome.id != activeTabId,
                clearedLastPrivateTab = true,
                destinationTab = freshHome
            )
        } else {
            val fallbackStandard = remaining.lastOrNull { !it.isPrivate } ?: remaining.first()
            TabCloseResult(
                tabs = remaining,
                activeTabId = fallbackStandard.id,
                closedTab = closedTab,
                activeTabChanged = fallbackStandard.id != activeTabId,
                clearedLastPrivateTab = true,
                destinationTab = fallbackStandard
            )
        }
    }

    /**
     * Unified state transition for closing all Incognito tabs while preserving Standard tab order
     * and active selection whenever the active tab is already a Standard tab.
     */
    fun closeAllPrivateTabsWithSmartSelection(
        allTabs: List<BrowserTab>,
        activeTabId: String,
        createFallbackHomeTab: () -> BrowserTab = { BrowserTab(url = GROWZER_HOME_URL, isPrivate = false) }
    ): Pair<List<BrowserTab>, String> {
        val privateIds = allTabs.filter { it.isPrivate }.map { it.id }.toSet()
        val remaining = allTabs
            .filterNot { it.isPrivate }
            .map { if (it.parentTabId in privateIds) it.copy(parentTabId = null) else it }
        if (remaining.isEmpty()) {
            val fresh = createFallbackHomeTab()
            return listOf(fresh) to fresh.id
        }
        val nextActive = remaining.firstOrNull { it.id == activeTabId }?.id ?: remaining.last().id
        return remaining to nextActive
    }

    /**
     * Result of pressing Back when the active tab's WebView has no in-tab history to step back to.
     */
    sealed class BackNavigationAction {
        /** Switch to another tab in the same browsing mode without closing or wiping the current tab. */
        data class SwitchToTab(val tabId: String) : BackNavigationAction()

        /** Navigate the active tab cleanly to the Dashboard/Homepage (releasing its WebView). */
        data object NavigateHome : BackNavigationAction()

        /** Nothing left to go back to; allow system Back to exit the activity. */
        data object Exit : BackNavigationAction()
    }

    /**
     * Resolves Back navigation when the active tab's WebView cannot go back:
     * 1. Already on Homepage -> [BackNavigationAction.Exit].
     * 2. Active tab has a [BrowserTab.parentTabId] still open in the SAME mode -> switch back to it.
     * 3. Active tab has a preceding tab in the SAME mode's current order -> switch to previous tab
     *    (avoids A <-> B ping-pong while preventing destructive Homepage redirects).
     * 4. Otherwise (first tab in its mode with no opener and no WebView history) -> [BackNavigationAction.NavigateHome].
     */
    fun resolveBackNavigation(
        allTabs: List<BrowserTab>,
        activeTabId: String
    ): BackNavigationAction {
        val activeTab = allTabs.firstOrNull { it.id == activeTabId } ?: return BackNavigationAction.Exit
        if (activeTab.isHome) return BackNavigationAction.Exit

        val modeTabs = allTabs.filter { it.isPrivate == activeTab.isPrivate }
        val parentId = activeTab.parentTabId
        if (!parentId.isNullOrBlank()) {
            val parent = modeTabs.firstOrNull { it.id == parentId && it.id != activeTab.id }
            if (parent != null) {
                return BackNavigationAction.SwitchToTab(parent.id)
            }
        }

        val indexInMode = modeTabs.indexOfFirst { it.id == activeTab.id }
        if (indexInMode > 0) {
            return BackNavigationAction.SwitchToTab(modeTabs[indexInMode - 1].id)
        }

        return BackNavigationAction.NavigateHome
    }
}
