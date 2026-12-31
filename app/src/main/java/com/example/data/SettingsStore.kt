package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.AddressBarAlignment
import com.example.core.AddressBarPosition
import com.example.core.BrowserLayoutConfig
import com.example.core.BrowserSettings
import com.example.core.GROWZER_HOME_URL
import com.example.core.HomepageBgPreset
import com.example.core.HomepageConfig
import com.example.core.NavLayoutStyle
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
import com.example.privacy.popup.DomainProtectionProfile
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupMode
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.ThemeMode
import com.example.userscripts.UserscriptSettings
import com.example.downloads.storage.DownloadStorageConfig
import com.example.downloads.storage.DownloadStorageMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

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

        // Intelligent Popup Ads Blocking Agent Keys
        val POPUP_ENABLED = booleanPreferencesKey("popup_enabled")
        val POPUP_MODE = stringPreferencesKey("popup_mode")
        val POPUP_BLOCK_NEW_WINDOWS = booleanPreferencesKey("popup_block_new_windows")
        val POPUP_BLOCK_POPUNDER = booleanPreferencesKey("popup_block_popunder")
        val POPUP_USER_GESTURE = booleanPreferencesKey("popup_user_gesture")
        val POPUP_BLOCK_AUTO_REDIRECTS = booleanPreferencesKey("popup_block_auto_redirects")
        val POPUP_DETECT_CHAINS = booleanPreferencesKey("popup_detect_chains")
        val POPUP_REDIRECT_NOTIFICATIONS = booleanPreferencesKey("popup_redirect_notifications")
        val POPUP_BLOCK_INPAGE = booleanPreferencesKey("popup_block_inpage")
        val POPUP_DETECT_FULLSCREEN = booleanPreferencesKey("popup_detect_fullscreen")
        val POPUP_DETECT_MODALS = booleanPreferencesKey("popup_detect_modals")
        val POPUP_BLOCK_STICKY = booleanPreferencesKey("popup_block_sticky")
        val POPUP_BLOCK_FLOATING = booleanPreferencesKey("popup_block_floating")
        val POPUP_DETECT_CLICK_LAYERS = booleanPreferencesKey("popup_detect_click_layers")
        val POPUP_DETECT_WIDGETS = booleanPreferencesKey("popup_detect_widgets")
        val POPUP_SMART_CLOSE = booleanPreferencesKey("popup_smart_close")
        val POPUP_PROTECT_VIDEO = booleanPreferencesKey("popup_protect_video")
        val POPUP_LOCAL_LEARNING = booleanPreferencesKey("popup_local_learning")
        val POPUP_SUSPICIOUS_DETECTION = booleanPreferencesKey("popup_suspicious_detection")
        val POPUP_NOTIFICATIONS = booleanPreferencesKey("popup_notifications")
        val POPUP_ALLOWLIST = stringPreferencesKey("popup_allowlist")
        val POPUP_BLOCKLIST = stringPreferencesKey("popup_blocklist")
        val POPUP_DOMAIN_PROFILES = stringPreferencesKey("popup_domain_profiles")
        val POPUP_LEARNED_BLOCKED = stringPreferencesKey("popup_learned_blocked")
        val POPUP_LEARNED_ALLOWED = stringPreferencesKey("popup_learned_allowed")

        // Browser Layout & Address Bar Customization Keys
        val LAYOUT_ADDRESS_BAR_POS = stringPreferencesKey("layout_address_bar_pos")
        val LAYOUT_NAV_STYLE = stringPreferencesKey("layout_nav_style")
        val LAYOUT_BAR_ALIGNMENT = stringPreferencesKey("layout_bar_alignment")
        val LAYOUT_BAR_WIDTH_PCT = intPreferencesKey("layout_bar_width_pct")
        val LAYOUT_BAR_VISIBLE = booleanPreferencesKey("layout_bar_visible")
        val LAYOUT_NAV_VISIBLE = booleanPreferencesKey("layout_nav_visible")
        val LAYOUT_SHOW_HOME = booleanPreferencesKey("layout_show_home")
        val LAYOUT_SHOW_BACK = booleanPreferencesKey("layout_show_back")
        val LAYOUT_SHOW_FORWARD = booleanPreferencesKey("layout_show_forward")
        val LAYOUT_SHOW_RELOAD = booleanPreferencesKey("layout_show_reload")
        val LAYOUT_SHOW_TABS = booleanPreferencesKey("layout_show_tabs")
        val LAYOUT_SHOW_BOOKMARKS = booleanPreferencesKey("layout_show_bookmarks")
        val LAYOUT_SHOW_MENU = booleanPreferencesKey("layout_show_menu")

        // Userscript Global Settings Keys
        val US_GLOBAL_ENABLED = booleanPreferencesKey("us_global_enabled")
        val US_AUTO_UPDATE = booleanPreferencesKey("us_auto_update")
        val US_ALLOW_INTERNAL = booleanPreferencesKey("us_allow_internal")
        val US_STRICT_PERMS = booleanPreferencesKey("us_strict_perms")
        val US_DISABLED_HOSTS = stringPreferencesKey("us_disabled_hosts")

        // Download Storage Manager Keys
        val DL_STORAGE_MODE = stringPreferencesKey("dl_storage_mode")
        val DL_CUSTOM_TREE_URI = stringPreferencesKey("dl_custom_tree_uri")
        val DL_CUSTOM_TREE_LABEL = stringPreferencesKey("dl_custom_tree_label")
    }

    val settingsFlow: Flow<BrowserSettings> = context.growzerPrefs.data.map(::readBrowserSettings)
    val homepageConfigFlow: Flow<HomepageConfig> = context.growzerPrefs.data.map(::readHomepageConfig)
    val dnsConfigFlow: Flow<DnsConfig> = context.growzerPrefs.data.map(::readDnsConfig)
    val adBlockConfigFlow: Flow<AdBlockConfig> = context.growzerPrefs.data.map(::readAdBlockConfig)
    val popupConfigFlow: Flow<PopupConfig> = context.growzerPrefs.data.map(::readPopupConfig)
    val browserLayoutFlow: Flow<BrowserLayoutConfig> = context.growzerPrefs.data.map(::readBrowserLayoutConfig)
    val userscriptSettingsFlow: Flow<UserscriptSettings> = context.growzerPrefs.data.map(::readUserscriptSettings)
    val downloadStorageConfigFlow: Flow<DownloadStorageConfig> = context.growzerPrefs.data.map(::readDownloadStorageConfig)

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

    private fun readPopupConfig(prefs: Preferences): PopupConfig {
        fun parseSet(raw: String?): Set<String> =
            if (raw.isNullOrBlank()) emptySet()
            else raw.split('\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

        fun parseCommaSet(raw: String?): Set<String> =
            if (raw.isNullOrBlank()) emptySet()
            else raw.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

        val profiles = runCatching {
            val raw = prefs[Keys.POPUP_DOMAIN_PROFILES] ?: return@runCatching emptyMap()
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { host ->
                    val p = obj.optJSONObject(host) ?: return@forEach
                    put(
                        host.lowercase(),
                        DomainProtectionProfile(
                            allowPopups = p.optBoolean("allowPopups", false),
                            allowRedirects = p.optBoolean("allowRedirects", false),
                            allowInPageAds = p.optBoolean("allowInPageAds", false),
                            allowOverlays = p.optBoolean("allowOverlays", false),
                            allowBanners = p.optBoolean("allowBanners", false),
                            allowNetworkAds = p.optBoolean("allowNetworkAds", false),
                            allowClickProtectionDisabled = p.optBoolean("allowClickProtectionDisabled", false),
                            allowVideoAds = p.optBoolean("allowVideoAds", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyMap())

        return PopupConfig(
            enabled = prefs[Keys.POPUP_ENABLED] ?: true,
            mode = PopupMode.fromId(prefs[Keys.POPUP_MODE] ?: PopupMode.SMART.id),
            notificationsEnabled = prefs[Keys.POPUP_NOTIFICATIONS] ?: true,
            blockNewWindows = prefs[Keys.POPUP_BLOCK_NEW_WINDOWS] ?: true,
            blockPopUnder = prefs[Keys.POPUP_BLOCK_POPUNDER] ?: true,
            userGestureValidation = prefs[Keys.POPUP_USER_GESTURE] ?: true,
            blockAutoRedirects = prefs[Keys.POPUP_BLOCK_AUTO_REDIRECTS] ?: true,
            detectRedirectChains = prefs[Keys.POPUP_DETECT_CHAINS] ?: true,
            redirectNotifications = prefs[Keys.POPUP_REDIRECT_NOTIFICATIONS] ?: true,
            blockInPageAds = prefs[Keys.POPUP_BLOCK_INPAGE] ?: true,
            detectFullScreenOverlays = prefs[Keys.POPUP_DETECT_FULLSCREEN] ?: true,
            detectModalAds = prefs[Keys.POPUP_DETECT_MODALS] ?: true,
            blockStickyAds = prefs[Keys.POPUP_BLOCK_STICKY] ?: true,
            blockFloatingBanners = prefs[Keys.POPUP_BLOCK_FLOATING] ?: true,
            detectSuspiciousClickLayers = prefs[Keys.POPUP_DETECT_CLICK_LAYERS] ?: true,
            detectThirdPartyWidgets = prefs[Keys.POPUP_DETECT_WIDGETS] ?: true,
            smartCloseButtonDetection = prefs[Keys.POPUP_SMART_CLOSE] ?: true,
            protectVideoAds = prefs[Keys.POPUP_PROTECT_VIDEO] ?: true,
            suspiciousDetection = prefs[Keys.POPUP_SUSPICIOUS_DETECTION] ?: true,
            localLearningEnabled = prefs[Keys.POPUP_LOCAL_LEARNING] ?: true,
            allowlist = parseCommaSet(prefs[Keys.POPUP_ALLOWLIST]),
            blocklist = parseCommaSet(prefs[Keys.POPUP_BLOCKLIST]),
            domainProfiles = profiles,
            learnedBlockedSignatures = parseSet(prefs[Keys.POPUP_LEARNED_BLOCKED]),
            learnedAllowedSignatures = parseSet(prefs[Keys.POPUP_LEARNED_ALLOWED])
        )
    }

    suspend fun updatePopupConfig(transform: (PopupConfig) -> PopupConfig) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readPopupConfig(prefs))
            prefs[Keys.POPUP_ENABLED] = next.enabled
            prefs[Keys.POPUP_MODE] = next.mode.id
            prefs[Keys.POPUP_NOTIFICATIONS] = next.notificationsEnabled
            prefs[Keys.POPUP_BLOCK_NEW_WINDOWS] = next.blockNewWindows
            prefs[Keys.POPUP_BLOCK_POPUNDER] = next.blockPopUnder
            prefs[Keys.POPUP_USER_GESTURE] = next.userGestureValidation
            prefs[Keys.POPUP_BLOCK_AUTO_REDIRECTS] = next.blockAutoRedirects
            prefs[Keys.POPUP_DETECT_CHAINS] = next.detectRedirectChains
            prefs[Keys.POPUP_REDIRECT_NOTIFICATIONS] = next.redirectNotifications
            prefs[Keys.POPUP_BLOCK_INPAGE] = next.blockInPageAds
            prefs[Keys.POPUP_DETECT_FULLSCREEN] = next.detectFullScreenOverlays
            prefs[Keys.POPUP_DETECT_MODALS] = next.detectModalAds
            prefs[Keys.POPUP_BLOCK_STICKY] = next.blockStickyAds
            prefs[Keys.POPUP_BLOCK_FLOATING] = next.blockFloatingBanners
            prefs[Keys.POPUP_DETECT_CLICK_LAYERS] = next.detectSuspiciousClickLayers
            prefs[Keys.POPUP_DETECT_WIDGETS] = next.detectThirdPartyWidgets
            prefs[Keys.POPUP_SMART_CLOSE] = next.smartCloseButtonDetection
            prefs[Keys.POPUP_PROTECT_VIDEO] = next.protectVideoAds
            prefs[Keys.POPUP_LOCAL_LEARNING] = next.localLearningEnabled
            prefs[Keys.POPUP_SUSPICIOUS_DETECTION] = next.suspiciousDetection
            prefs[Keys.POPUP_ALLOWLIST] = next.allowlist.joinToString(",")
            prefs[Keys.POPUP_BLOCKLIST] = next.blocklist.joinToString(",")
            val profilesObj = JSONObject()
            next.domainProfiles.forEach { (host, p) ->
                profilesObj.put(
                    host.lowercase(),
                    JSONObject().apply {
                        put("allowPopups", p.allowPopups)
                        put("allowRedirects", p.allowRedirects)
                        put("allowInPageAds", p.allowInPageAds)
                        put("allowOverlays", p.allowOverlays)
                        put("allowBanners", p.allowBanners)
                        put("allowNetworkAds", p.allowNetworkAds)
                        put("allowClickProtectionDisabled", p.allowClickProtectionDisabled)
                        put("allowVideoAds", p.allowVideoAds)
                    }
                )
            }
            prefs[Keys.POPUP_DOMAIN_PROFILES] = profilesObj.toString()
            prefs[Keys.POPUP_LEARNED_BLOCKED] = next.learnedBlockedSignatures.take(200).joinToString("\n")
            prefs[Keys.POPUP_LEARNED_ALLOWED] = next.learnedAllowedSignatures.take(200).joinToString("\n")
            prefs[Keys.BLOCK_POPUPS] = next.enabled
        }
    }

    private fun readBrowserLayoutConfig(prefs: Preferences): BrowserLayoutConfig = BrowserLayoutConfig(
        addressBarPosition = AddressBarPosition.fromId(
            prefs[Keys.LAYOUT_ADDRESS_BAR_POS] ?: AddressBarPosition.TOP.id
        ),
        navLayoutStyle = NavLayoutStyle.fromId(
            prefs[Keys.LAYOUT_NAV_STYLE] ?: NavLayoutStyle.STANDARD.id
        ),
        addressBarAlignment = AddressBarAlignment.fromId(
            prefs[Keys.LAYOUT_BAR_ALIGNMENT] ?: AddressBarAlignment.CENTER.id
        ),
        addressBarWidthPercent = (prefs[Keys.LAYOUT_BAR_WIDTH_PCT] ?: 100).coerceIn(70, 100),
        addressBarVisible = prefs[Keys.LAYOUT_BAR_VISIBLE] ?: true,
        navToolbarVisible = prefs[Keys.LAYOUT_NAV_VISIBLE] ?: true,
        showHomeButton = prefs[Keys.LAYOUT_SHOW_HOME] ?: true,
        showBackButton = prefs[Keys.LAYOUT_SHOW_BACK] ?: true,
        showForwardButton = prefs[Keys.LAYOUT_SHOW_FORWARD] ?: true,
        showReloadButton = prefs[Keys.LAYOUT_SHOW_RELOAD] ?: true,
        showTabsButton = prefs[Keys.LAYOUT_SHOW_TABS] ?: true,
        showBookmarksButton = prefs[Keys.LAYOUT_SHOW_BOOKMARKS] ?: false,
        showMenuButton = prefs[Keys.LAYOUT_SHOW_MENU] ?: true
    )

    suspend fun updateBrowserLayoutConfig(transform: (BrowserLayoutConfig) -> BrowserLayoutConfig) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readBrowserLayoutConfig(prefs))
            prefs[Keys.LAYOUT_ADDRESS_BAR_POS] = next.addressBarPosition.id
            prefs[Keys.LAYOUT_NAV_STYLE] = next.navLayoutStyle.id
            prefs[Keys.LAYOUT_BAR_ALIGNMENT] = next.addressBarAlignment.id
            prefs[Keys.LAYOUT_BAR_WIDTH_PCT] = next.addressBarWidthPercent.coerceIn(70, 100)
            prefs[Keys.LAYOUT_BAR_VISIBLE] = next.addressBarVisible
            prefs[Keys.LAYOUT_NAV_VISIBLE] = next.navToolbarVisible
            prefs[Keys.LAYOUT_SHOW_HOME] = next.showHomeButton
            prefs[Keys.LAYOUT_SHOW_BACK] = next.showBackButton
            prefs[Keys.LAYOUT_SHOW_FORWARD] = next.showForwardButton
            prefs[Keys.LAYOUT_SHOW_RELOAD] = next.showReloadButton
            prefs[Keys.LAYOUT_SHOW_TABS] = next.showTabsButton
            prefs[Keys.LAYOUT_SHOW_BOOKMARKS] = next.showBookmarksButton
            prefs[Keys.LAYOUT_SHOW_MENU] = next.showMenuButton
        }
    }

    private fun readUserscriptSettings(prefs: Preferences): UserscriptSettings {
        val rawHosts = prefs[Keys.US_DISABLED_HOSTS]
        val disabled = if (rawHosts.isNullOrBlank()) emptySet()
        else rawHosts.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        return UserscriptSettings(
            globalEnabled = prefs[Keys.US_GLOBAL_ENABLED] ?: true,
            autoCheckUpdates = prefs[Keys.US_AUTO_UPDATE] ?: false,
            allowOnInternalPages = prefs[Keys.US_ALLOW_INTERNAL] ?: false,
            strictPermissionChecks = prefs[Keys.US_STRICT_PERMS] ?: true,
            disabledHosts = disabled
        )
    }

    suspend fun updateUserscriptSettings(transform: (UserscriptSettings) -> UserscriptSettings) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readUserscriptSettings(prefs))
            prefs[Keys.US_GLOBAL_ENABLED] = next.globalEnabled
            prefs[Keys.US_AUTO_UPDATE] = next.autoCheckUpdates
            prefs[Keys.US_ALLOW_INTERNAL] = next.allowOnInternalPages
            prefs[Keys.US_STRICT_PERMS] = next.strictPermissionChecks
            prefs[Keys.US_DISABLED_HOSTS] = next.disabledHosts.joinToString(",")
        }
    }

    private fun readDownloadStorageConfig(prefs: Preferences): DownloadStorageConfig = DownloadStorageConfig(
        mode = DownloadStorageMode.fromId(prefs[Keys.DL_STORAGE_MODE]),
        customTreeUri = prefs[Keys.DL_CUSTOM_TREE_URI]?.takeIf { it.isNotBlank() },
        customTreeLabel = prefs[Keys.DL_CUSTOM_TREE_LABEL]?.takeIf { it.isNotBlank() }
    )

    suspend fun updateDownloadStorageConfig(transform: (DownloadStorageConfig) -> DownloadStorageConfig) {
        context.growzerPrefs.edit { prefs ->
            val next = transform(readDownloadStorageConfig(prefs))
            prefs[Keys.DL_STORAGE_MODE] = next.mode.id
            if (next.customTreeUri.isNullOrBlank()) {
                prefs.remove(Keys.DL_CUSTOM_TREE_URI)
            } else {
                prefs[Keys.DL_CUSTOM_TREE_URI] = next.customTreeUri
            }
            if (next.customTreeLabel.isNullOrBlank()) {
                prefs.remove(Keys.DL_CUSTOM_TREE_LABEL)
            } else {
                prefs[Keys.DL_CUSTOM_TREE_LABEL] = next.customTreeLabel
            }
        }
    }
}
