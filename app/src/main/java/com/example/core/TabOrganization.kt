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
}
