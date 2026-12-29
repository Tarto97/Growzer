package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.BrowserSettings
import com.example.core.GROWZER_HOME_URL
import com.example.core.OrientationMode
import com.example.core.SearchEngine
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
    }

    val settingsFlow: Flow<BrowserSettings> = context.growzerPrefs.data.map { prefs ->
        BrowserSettings(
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
    }

    suspend fun update(transform: (BrowserSettings) -> BrowserSettings) {
        context.growzerPrefs.edit { prefs ->
            val current = BrowserSettings(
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
            val next = transform(current)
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
}
