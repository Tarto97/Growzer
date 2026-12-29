package com.example.core

import com.example.data.HomepageShortcutEntity

enum class ShortcutLayout(val id: String, val label: String) {
    GRID("grid", "Grid"),
    LIST("list", "List");

    companion object {
        fun fromId(id: String): ShortcutLayout = entries.firstOrNull { it.id == id } ?: GRID
    }
}

enum class HomepageBgPreset(
    val id: String,
    val label: String,
    val topHex: Long,
    val bottomHex: Long
) {
    DEFAULT("default", "Obsidian", 0xFF090D12, 0xFF0E151E),
    FOREST("forest", "Deep Moss", 0xFF0A1410, 0xFF10241A),
    OCEAN("ocean", "Nordic Sea", 0xFF09131C, 0xFF0E2230),
    SLATE("slate", "Cool Slate", 0xFF11161D, 0xFF1A222E),
    WARM("warm", "Dusk Clay", 0xFF181210, 0xFF261A16),
    PLUM("plum", "Night Plum", 0xFF130E1A, 0xFF211630);

    companion object {
        fun fromId(id: String): HomepageBgPreset = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

data class HomepageConfig(
    val showHeroBanner: Boolean = true,
    val showSearchBar: Boolean = true,
    val showShortcuts: Boolean = true,
    val showFrequentlyVisited: Boolean = true,
    val showBookmarks: Boolean = true,
    val showRecentlyVisited: Boolean = true,
    val showRecommended: Boolean = true,
    val showWidgets: Boolean = true,
    val shortcutLayout: ShortcutLayout = ShortcutLayout.GRID,
    val gridColumns: Int = 4,
    val iconSizeDp: Int = 52,
    val bgPreset: HomepageBgPreset = HomepageBgPreset.DEFAULT,
    val customWallpaperPath: String? = null,
    val wallpaperDimPercent: Int = 55
)

data class RecommendedSite(
    val title: String,
    val url: String,
    val category: String
)

data class FrequentSite(
    val title: String,
    val url: String,
    val host: String,
    val visitCount: Int
)

object HomepageDefaults {
    val recommendedSites: List<RecommendedSite> = listOf(
        RecommendedSite("Wikipedia", "https://www.wikipedia.org", "Knowledge"),
        RecommendedSite("Mozilla MDN", "https://developer.mozilla.org", "Developer"),
        RecommendedSite("Internet Archive", "https://archive.org", "Library"),
        RecommendedSite("OpenStreetMap", "https://www.openstreetmap.org", "Maps"),
        RecommendedSite("EFF Privacy", "https://www.eff.org", "Privacy"),
        RecommendedSite("Rust Language", "https://www.rust-lang.org", "Tech")
    )

    val shortcutAccentHexes: List<String> = listOf(
        "#8CCB72",
        "#61B8A0",
        "#67B7F7",
        "#E7B46C",
        "#E68572",
        "#A78BFA"
    )

    fun defaultShortcuts(): List<HomepageShortcutEntity> = listOf(
        HomepageShortcutEntity(title = "DuckDuckGo", url = "https://duckduckgo.com", faviconUrl = faviconFor("https://duckduckgo.com"), sortOrder = 0),
        HomepageShortcutEntity(title = "Wikipedia", url = "https://www.wikipedia.org", faviconUrl = faviconFor("https://www.wikipedia.org"), sortOrder = 1),
        HomepageShortcutEntity(title = "GitHub", url = "https://github.com", faviconUrl = faviconFor("https://github.com"), sortOrder = 2),
        HomepageShortcutEntity(title = "MDN Docs", url = "https://developer.mozilla.org", faviconUrl = faviconFor("https://developer.mozilla.org"), sortOrder = 3),
        HomepageShortcutEntity(title = "Rust Lang", url = "https://www.rust-lang.org", faviconUrl = faviconFor("https://www.rust-lang.org"), sortOrder = 4),
        HomepageShortcutEntity(title = "Hacker News", url = "https://news.ycombinator.com", faviconUrl = faviconFor("https://news.ycombinator.com"), sortOrder = 5)
    )

    fun faviconFor(url: String): String? {
        val host = UrlUtils.extractHost(url)
        return if (host.isNotBlank()) "https://icons.duckduckgo.com/ip3/$host.ico" else null
    }

    /**
     * Pure helper for reordering shortcuts cleanly across drag-and-drop moves.
     */
    fun reorderShortcuts(
        list: List<HomepageShortcutEntity>,
        fromIndex: Int,
        toIndex: Int
    ): List<HomepageShortcutEntity> {
        if (fromIndex == toIndex || fromIndex !in list.indices || toIndex !in list.indices) return list
        val mutable = list.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable.mapIndexed { index, entity -> entity.copy(sortOrder = index) }
    }
}
