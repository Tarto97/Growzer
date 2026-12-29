package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.BrowserSettings
import com.example.core.GROWZER_HOME_URL
import com.example.core.HomepageBgPreset
import com.example.core.HomepageConfig
import com.example.core.OrientationMode
import com.example.core.SearchEngine
import com.example.core.ShortcutLayout
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.growzerPrefs by preferencesDataStore(name = "growzer_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_ID = stringPreferencesKey("accent_id")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val HTTPS_FIRST = booleanPreferencesKey("https_first")
        val AD_BLOCKING = booleanPreferencesKey("ad_blocking")
        val JAVASCRIPT = booleanPreferencesKey("javascript_enabled")
        val SHOW_IMAGES = booleanPreferencesKey("show_images")
        val BLOCK_POPUPS = booleanPreferencesKey("block_popups")
        val THIRD_PARTY_COOKIES = booleanPreferencesKey("third_party_cookies")
        val DEFAULT_DESKTOP = booleanPreferencesKey("default_desktop")
        val DEFAULT_ZOOM = intPreferencesKey("default_zoom")
        val HOMEPAGE_URL = stringPreferencesKey("homepage_url")
        val ORIENTATION_MODE = stringPreferencesKey("orientation_mode")

        // Customizable Homepage Config Keys
        val HP_SHOW_BANNER = booleanPreferencesKey("hp_show_banner")
        val HP_SHOW_SEARCH = booleanPreferencesKey("hp_show_search")
        val HP_SHOW_SHORTCUTS = booleanPreferencesKey("hp_show_shortcuts")
        val HP_SHOW_FREQUENT = booleanPreferencesKey("hp_show_frequent")
        val HP_SHOW_BOOKMARKS = booleanPreferencesKey("hp_show_bookmarks")
        val HP_SHOW_RECENT = booleanPreferencesKey("hp_show_recent")
        val HP_SHOW_RECOMMENDED = booleanPreferencesKey("hp_show_recommended")
        val HP_SHOW_WIDGETS = booleanPreferencesKey("hp_show_widgets")
        val HP_SHORTCUT_LAYOUT = stringPreferencesKey("hp_shortcut_layout")
        val HP_GRID_COLUMNS = intPreferencesKey("hp_grid_columns")
        val HP_ICON_SIZE_DP = intPreferencesKey("hp_icon_size_dp")
        val HP_BG_PRESET = stringPreferencesKey("hp_bg_preset")
        val HP_WALLPAPER_PATH = stringPreferencesKey("hp_wallpaper_path")
        val HP_WALLPAPER_DIM = intPreferencesKey("hp_wallpaper_dim")
    }

    val settingsFlow: Flow<BrowserSettings> = context.growzerPrefs.data.map(::readBrowserSettings)
    val homepageConfigFlow: Flow<HomepageConfig> = context.growzerPrefs.data.map(::readHomepageConfig)

    private fun readBrowserSettings(prefs: Preferences): BrowserSettings = BrowserSettings(
        themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.id),
        accentPreset = AccentPreset.fromId(prefs[Keys.ACCENT_ID] ?: AccentPreset.SAGE.id),
        searchEngine = SearchEngine.fromId(prefs[Keys.SEARCH_ENGINE] ?: SearchEngine.DUCKDUCKGO.id),
        httpsFirst = prefs[Keys.HTTPS_FIRST] ?: true,
        adBlockingEnabled = prefs[Keys.AD_BLOCKING] ?: true,
        javaScriptEnabled = prefs[Keys.JAVASCRIPT] ?: true,
        showImagesDefault = prefs[Keys.SHOW_IMAGES] ?: true,
        blockPopups = prefs[Keys.BLOCK_POPUPS] ?: true,
        allowThirdPartyCookies = prefs[Keys.THIRD_PARTY_COOKIES] ?: false,
        defaultDesktopMode = prefs[Keys.DEFAULT_DESKTOP] ?: false,
        defaultZoomPercent = prefs[Keys.DEFAULT_ZOOM] ?: 100,
        homepageUrl = prefs[Keys.HOMEPAGE_URL] ?: GROWZER_HOME_URL,
        orientationMode = OrientationMode.entries.firstOrNull {
            it.id == prefs[Keys.ORIENTATION_MODE]
        } ?: OrientationMode.SYSTEM
    )

    private fun readHomepageConfig(prefs: Preferences): HomepageConfig = HomepageConfig(
        showHeroBanner = prefs[Keys.HP_SHOW_BANNER] ?: true,
        showSearchBar = prefs[Keys.HP_SHOW_SEARCH] ?: true,
        showShortcuts = prefs[Keys.HP_SHOW_SHORTCUTS] ?: true,
        showFrequentlyVisited = prefs[Keys.HP_SHOW_FREQUENT] ?: true,
        showBookmarks = prefs[Keys.HP_SHOW_BOOKMARKS] ?: true,
        showRecentlyVisited = prefs[Keys.HP_SHOW_RECENT] ?: true,
        showRecommended = prefs[Keys.HP_SHOW_RECOMMENDED] ?: true,
        showWidgets = prefs[Keys.HP_SHOW_WIDGETS] ?: true,
        shortcutLayout = ShortcutLayout.fromId(prefs[Keys.HP_SHORTCUT_LAYOUT] ?: ShortcutLayout.GRID.id),
        gridColumns = (prefs[Keys.HP_GRID_COLUMNS] ?: 4).coerceIn(3, 5),
        iconSizeDp = (prefs[Keys.HP_ICON_SIZE_DP] ?: 52).coerceIn(40, 64),
        bgPreset = HomepageBgPreset.fromId(prefs[Keys.HP_BG_PRESET] ?: HomepageBgPreset.DEFAULT.id),
        customWallpaperPath = prefs[Keys.HP_WALLPAPER_PATH]?.takeIf { it.isNotBlank() },
        wallpaperDimPercent = (prefs[Keys.HP_WALLPAPER_DIM] ?: 55).coerceIn(0, 85)
    )

    suspend fun update(transform: (BrowserSettings) -> BrowserSettings) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readBrowserSettings(prefs))
            prefs[Keys.THEME_MODE] = next.themeMode.id
            prefs[Keys.ACCENT_ID] = next.accentPreset.id
            prefs[Keys.SEARCH_ENGINE] = next.searchEngine.id
            prefs[Keys.HTTPS_FIRST] = next.httpsFirst
            prefs[Keys.AD_BLOCKING] = next.adBlockingEnabled
            prefs[Keys.JAVASCRIPT] = next.javaScriptEnabled
            prefs[Keys.SHOW_IMAGES] = next.showImagesDefault
            prefs[Keys.BLOCK_POPUPS] = next.blockPopups
            prefs[Keys.THIRD_PARTY_COOKIES] = next.allowThirdPartyCookies
            prefs[Keys.DEFAULT_DESKTOP] = next.defaultDesktopMode
            prefs[Keys.DEFAULT_ZOOM] = next.defaultZoomPercent
            prefs[Keys.HOMEPAGE_URL] = next.homepageUrl
            prefs[Keys.ORIENTATION_MODE] = next.orientationMode.id
        }
    }

    suspend fun updateHomepageConfig(transform: (HomepageConfig) -> HomepageConfig) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readHomepageConfig(prefs))
            prefs[Keys.HP_SHOW_BANNER] = next.showHeroBanner
            prefs[Keys.HP_SHOW_SEARCH] = next.showSearchBar
            prefs[Keys.HP_SHOW_SHORTCUTS] = next.showShortcuts
            prefs[Keys.HP_SHOW_FREQUENT] = next.showFrequentlyVisited
            prefs[Keys.HP_SHOW_BOOKMARKS] = next.showBookmarks
            prefs[Keys.HP_SHOW_RECENT] = next.showRecentlyVisited
            prefs[Keys.HP_SHOW_RECOMMENDED] = next.showRecommended
            prefs[Keys.HP_SHOW_WIDGETS] = next.showWidgets
            prefs[Keys.HP_SHORTCUT_LAYOUT] = next.shortcutLayout.id
            prefs[Keys.HP_GRID_COLUMNS] = next.gridColumns.coerceIn(3, 5)
            prefs[Keys.HP_ICON_SIZE_DP] = next.iconSizeDp.coerceIn(40, 64)
            prefs[Keys.HP_BG_PRESET] = next.bgPreset.id
            if (next.customWallpaperPath.isNullOrBlank()) {
                prefs.remove(Keys.HP_WALLPAPER_PATH)
            } else {
                prefs[Keys.HP_WALLPAPER_PATH] = next.customWallpaperPath
            }
            prefs[Keys.HP_WALLPAPER_DIM] = next.wallpaperDimPercent.coerceIn(0, 85)
        }
    }
}
