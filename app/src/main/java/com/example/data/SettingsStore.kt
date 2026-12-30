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
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.FilterCategory
import com.example.privacy.adblock.PrivacyPreset
import com.example.privacy.dns.ControlDProfile
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsFallbackPolicy
import com.example.privacy.dns.DnsFilterCategory
import com.example.privacy.dns.DnsMode
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsProviderPreset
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

        // Private DNS Config Keys
        val DNS_ENABLED = booleanPreferencesKey("dns_enabled")
        val DNS_MODE = stringPreferencesKey("dns_mode")
        val DNS_PROTOCOL = stringPreferencesKey("dns_protocol")
        val DNS_PROVIDER = stringPreferencesKey("dns_provider")
        val DNS_CUSTOM_DOH_URL = stringPreferencesKey("dns_custom_doh_url")
        val DNS_CUSTOM_DOT_HOST = stringPreferencesKey("dns_custom_dot_host")
        val DNS_FALLBACK_POLICY = stringPreferencesKey("dns_fallback_policy")
        val DNS_SUPPORT_IPV4 = booleanPreferencesKey("dns_support_ipv4")
        val DNS_SUPPORT_IPV6 = booleanPreferencesKey("dns_support_ipv6")
        val DNS_CACHE_ENABLED = booleanPreferencesKey("dns_cache_enabled")
        val DNS_CONTROLD_PROFILE = stringPreferencesKey("dns_controld_profile")
        val DNS_WEBVIEW_PROXY_ENABLED = booleanPreferencesKey("dns_webview_proxy_enabled")
        val DNS_LOCAL_FILTER_ENABLED = booleanPreferencesKey("dns_local_filter_enabled")
        val DNS_FILTER_CATEGORIES = stringPreferencesKey("dns_filter_categories")
        val DNS_CUSTOM_BLOCKED_DOMAINS = stringPreferencesKey("dns_custom_blocked_domains")

        // Ad Blocking Engine Config Keys
        val AB_MASTER_ENABLED = booleanPreferencesKey("ab_master_enabled")
        val AB_TRACKING_ENABLED = booleanPreferencesKey("ab_tracking_enabled")
        val AB_ANNOYANCES_ENABLED = booleanPreferencesKey("ab_annoyances_enabled")
        val AB_AUTO_UPDATE = booleanPreferencesKey("ab_auto_update")
        val AB_ENABLED_CATEGORIES = stringPreferencesKey("ab_enabled_categories")
        val AB_ACTIVE_PRESET = stringPreferencesKey("ab_active_preset")
    }

    val settingsFlow: Flow<BrowserSettings> = context.growzerPrefs.data.map(::readBrowserSettings)
    val homepageConfigFlow: Flow<HomepageConfig> = context.growzerPrefs.data.map(::readHomepageConfig)
    val dnsConfigFlow: Flow<DnsConfig> = context.growzerPrefs.data.map(::readDnsConfig)
    val adBlockConfigFlow: Flow<AdBlockConfig> = context.growzerPrefs.data.map(::readAdBlockConfig)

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

    private fun readDnsConfig(prefs: Preferences): DnsConfig {
        val rawFilterCats = prefs[Keys.DNS_FILTER_CATEGORIES]
        val filterCats = if (rawFilterCats == null) {
            DnsFilterCategory.defaultEnabled()
        } else {
            rawFilterCats.split(',').mapNotNull { DnsFilterCategory.fromId(it.trim()) }.toSet()
        }
        val rawBlocked = prefs[Keys.DNS_CUSTOM_BLOCKED_DOMAINS]
        val blockedDomains = if (rawBlocked.isNullOrBlank()) {
            emptySet()
        } else {
            rawBlocked.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        }
        return DnsConfig(
            enabled = prefs[Keys.DNS_ENABLED] ?: false,
            mode = DnsMode.fromId(prefs[Keys.DNS_MODE] ?: DnsMode.AUTOMATIC.id),
            protocol = DnsProtocol.fromId(prefs[Keys.DNS_PROTOCOL] ?: DnsProtocol.DOH.id),
            providerPreset = DnsProviderPreset.fromId(prefs[Keys.DNS_PROVIDER] ?: DnsProviderPreset.CONTROLD.id),
            controlDProfile = ControlDProfile.fromId(prefs[Keys.DNS_CONTROLD_PROFILE] ?: ControlDProfile.ADS_AND_TRACKING.id),
            customDohUrl = prefs[Keys.DNS_CUSTOM_DOH_URL] ?: "",
            customDotHostname = prefs[Keys.DNS_CUSTOM_DOT_HOST] ?: "",
            fallbackPolicy = DnsFallbackPolicy.fromId(
                prefs[Keys.DNS_FALLBACK_POLICY] ?: DnsFallbackPolicy.ENCRYPTED_THEN_SYSTEM.id
            ),
            supportIpv4 = prefs[Keys.DNS_SUPPORT_IPV4] ?: true,
            supportIpv6 = prefs[Keys.DNS_SUPPORT_IPV6] ?: true,
            cacheEnabled = prefs[Keys.DNS_CACHE_ENABLED] ?: true,
            webViewProxyEnabled = prefs[Keys.DNS_WEBVIEW_PROXY_ENABLED] ?: true,
            localDnsFilterEnabled = prefs[Keys.DNS_LOCAL_FILTER_ENABLED] ?: false,
            dnsFilterCategories = filterCats,
            dnsCustomBlockedDomains = blockedDomains
        )
    }

    suspend fun updateDnsConfig(transform: (DnsConfig) -> DnsConfig) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readDnsConfig(prefs))
            prefs[Keys.DNS_ENABLED] = next.enabled
            prefs[Keys.DNS_MODE] = next.mode.id
            prefs[Keys.DNS_PROTOCOL] = next.protocol.id
            prefs[Keys.DNS_PROVIDER] = next.providerPreset.id
            prefs[Keys.DNS_CONTROLD_PROFILE] = next.controlDProfile.id
            prefs[Keys.DNS_CUSTOM_DOH_URL] = next.customDohUrl.trim()
            prefs[Keys.DNS_CUSTOM_DOT_HOST] = next.customDotHostname.trim()
            prefs[Keys.DNS_FALLBACK_POLICY] = next.fallbackPolicy.id
            prefs[Keys.DNS_SUPPORT_IPV4] = next.supportIpv4
            prefs[Keys.DNS_SUPPORT_IPV6] = next.supportIpv6
            prefs[Keys.DNS_CACHE_ENABLED] = next.cacheEnabled
            prefs[Keys.DNS_WEBVIEW_PROXY_ENABLED] = next.webViewProxyEnabled
            prefs[Keys.DNS_LOCAL_FILTER_ENABLED] = next.localDnsFilterEnabled
            prefs[Keys.DNS_FILTER_CATEGORIES] = next.dnsFilterCategories.joinToString(",") { it.id }
            prefs[Keys.DNS_CUSTOM_BLOCKED_DOMAINS] = next.dnsCustomBlockedDomains.joinToString(",")
        }
    }

    private fun readAdBlockConfig(prefs: Preferences): AdBlockConfig {
        val rawCats = prefs[Keys.AB_ENABLED_CATEGORIES]
        val categories = if (rawCats == null) {
            FilterCategory.allEnabled()
        } else {
            rawCats.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { FilterCategory.fromId(it) }
                .toSet()
        }
        return AdBlockConfig(
            masterEnabled = prefs[Keys.AB_MASTER_ENABLED] ?: prefs[Keys.AD_BLOCKING] ?: true,
            trackingProtectionEnabled = prefs[Keys.AB_TRACKING_ENABLED] ?: true,
            annoyanceBlockingEnabled = prefs[Keys.AB_ANNOYANCES_ENABLED] ?: true,
            autoUpdateEnabled = prefs[Keys.AB_AUTO_UPDATE] ?: true,
            enabledCategories = categories,
            activePreset = PrivacyPreset.fromId(prefs[Keys.AB_ACTIVE_PRESET] ?: PrivacyPreset.ADBLOCK_ONLY.id)
        )
    }

    suspend fun updateAdBlockConfig(transform: (AdBlockConfig) -> AdBlockConfig) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readAdBlockConfig(prefs))
            prefs[Keys.AB_MASTER_ENABLED] = next.masterEnabled
            prefs[Keys.AD_BLOCKING] = next.masterEnabled // keep legacy toggle in sync
            prefs[Keys.AB_TRACKING_ENABLED] = next.trackingProtectionEnabled
            prefs[Keys.AB_ANNOYANCES_ENABLED] = next.annoyanceBlockingEnabled
            prefs[Keys.AB_AUTO_UPDATE] = next.autoUpdateEnabled
            prefs[Keys.AB_ENABLED_CATEGORIES] = next.enabledCategories.joinToString(",") { it.id }
            prefs[Keys.AB_ACTIVE_PRESET] = next.activePreset.id
        }
    }
}
