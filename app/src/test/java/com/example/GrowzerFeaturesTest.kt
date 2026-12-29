package com.example

import com.example.core.ContextMenuHelpers
import com.example.core.HomepageBgPreset
import com.example.core.HomepageDefaults
import com.example.core.ShortcutLayout
import com.example.data.HomepageShortcutEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowzerFeaturesTest {

    private fun sampleShortcuts(): List<HomepageShortcutEntity> = listOf(
        HomepageShortcutEntity(id = 1L, title = "Alpha", url = "https://alpha.example", sortOrder = 0),
        HomepageShortcutEntity(id = 2L, title = "Beta", url = "https://beta.example", sortOrder = 1),
        HomepageShortcutEntity(id = 3L, title = "Gamma", url = "https://gamma.example", sortOrder = 2),
        HomepageShortcutEntity(id = 4L, title = "Delta", url = "https://delta.example", sortOrder = 3)
    )

    @Test
    fun reorderShortcuts_movesItemForwardAndNormalizesSortOrder() {
        val result = HomepageDefaults.reorderShortcuts(sampleShortcuts(), fromIndex = 0, toIndex = 2)
        assertEquals(listOf(2L, 3L, 1L, 4L), result.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), result.map { it.sortOrder })
    }

    @Test
    fun reorderShortcuts_movesItemBackwardAndNormalizesSortOrder() {
        val result = HomepageDefaults.reorderShortcuts(sampleShortcuts(), fromIndex = 3, toIndex = 1)
        assertEquals(listOf(1L, 4L, 2L, 3L), result.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), result.map { it.sortOrder })
    }

    @Test
    fun reorderShortcuts_ignoresOutOfBoundsOrSameIndex() {
        val original = sampleShortcuts()
        assertEquals(original, HomepageDefaults.reorderShortcuts(original, fromIndex = 1, toIndex = 1))
        assertEquals(original, HomepageDefaults.reorderShortcuts(original, fromIndex = -1, toIndex = 2))
        assertEquals(original, HomepageDefaults.reorderShortcuts(original, fromIndex = 1, toIndex = 99))
    }

    @Test
    fun faviconFor_buildsDuckDuckGoIconUrl() {
        assertEquals(
            "https://icons.duckduckgo.com/ip3/github.com.ico",
            HomepageDefaults.faviconFor("https://github.com/Tarto97/Growzer?tab=repositories")
        )
        assertNull(HomepageDefaults.faviconFor(""))
    }

    @Test
    fun homepageEnumLookups_fallbackSafely() {
        assertEquals(ShortcutLayout.LIST, ShortcutLayout.fromId("list"))
        assertEquals(ShortcutLayout.GRID, ShortcutLayout.fromId("unknown"))
        assertEquals(HomepageBgPreset.OCEAN, HomepageBgPreset.fromId("ocean"))
        assertEquals(HomepageBgPreset.DEFAULT, HomepageBgPreset.fromId("missing"))
    }

    @Test
    fun inferMimeTypeFromUrl_detectsCommonMediaAndDocs() {
        assertEquals("image/png", ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/a.PNG?size=large"))
        assertEquals("image/jpeg", ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/photo.jpg#top"))
        assertEquals("image/webp", ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/hero.webp"))
        assertEquals("image/svg+xml", ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/logo.svg"))
        assertEquals("application/pdf", ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/spec.pdf"))
        assertEquals("video/mp4", ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/clip.mp4"))
        assertNull(ContextMenuHelpers.inferMimeTypeFromUrl("https://example.com/article"))
        assertNull(ContextMenuHelpers.inferMimeTypeFromUrl(null))
    }

    @Test
    fun shouldPreventDuplicateBackgroundTab_debouncesRepeatedLongPress() {
        assertTrue(
            ContextMenuHelpers.shouldPreventDuplicateBackgroundTab(
                lastUrl = "https://example.com/post",
                lastTimestampMs = 10_000L,
                newUrl = "https://example.com/post",
                nowMs = 10_800L
            )
        )
        assertFalse(
            ContextMenuHelpers.shouldPreventDuplicateBackgroundTab(
                lastUrl = "https://example.com/post",
                lastTimestampMs = 10_000L,
                newUrl = "https://example.com/post",
                nowMs = 12_000L
            )
        )
        assertFalse(
            ContextMenuHelpers.shouldPreventDuplicateBackgroundTab(
                lastUrl = "https://example.com/one",
                lastTimestampMs = 10_000L,
                newUrl = "https://example.com/two",
                nowMs = 10_200L
            )
        )
        assertFalse(
            ContextMenuHelpers.shouldPreventDuplicateBackgroundTab(
                lastUrl = null,
                lastTimestampMs = 0L,
                newUrl = "https://example.com/post",
                nowMs = 100L
            )
        )
    }
}
