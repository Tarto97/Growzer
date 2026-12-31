package com.example.core

import com.example.data.AdBlockRuleEntity
import com.example.data.BookmarkEntity
import com.example.data.DownloadEntity
import com.example.data.HistoryEntity
import com.example.data.HomepageShortcutEntity
import com.example.data.MarkedAdEntity
import com.example.data.MenuConfigEntity
import com.example.data.SavedPageEntity
import com.example.data.SitePolicyEntity
import com.example.data.FilterSubscriptionEntity
import com.example.data.WhitelistedDomainEntity
import com.example.downloads.DownloadEngineConfig
import com.example.downloads.DownloadLiveSnapshot
import com.example.downloads.storage.DownloadStorageConfig
import com.example.downloads.storage.MigrationSummary
import com.example.downloads.storage.StorageDestinationInfo
import com.example.localfile.LocalViewerState
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.PrivacyStatsSnapshot
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsDiagnosticsSnapshot
import com.example.privacy.dns.DnsStatusSnapshot
import com.example.privacy.dns.DnsTestResult
import com.example.privacy.popup.ElementInspectionCandidate
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupEventRecord
import com.example.privacy.popup.PopupPromptState
import com.example.privacy.popup.ProtectionStats
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.ThemeMode
import com.example.userscripts.PendingUserscriptInstall
import com.example.userscripts.UserscriptMenuCommand
import com.example.userscripts.UserscriptRecord
import com.example.userscripts.UserscriptSettings
import com.example.vendor.RuntimeEnvironmentReport
import com.example.video.PipVideoState
import java.util.UUID

const val GROWZER_HOME_URL = "growzer://home"

enum class SearchEngine(val id: String, val label: String, val searchTemplate: String, val host: String) {
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s", "duckduckgo.com"),
    GOOGLE("google", "Google", "https://www.google.com/search?q=%s", "google.com"),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q=%s", "search.brave.com"),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/sp/search?query=%s", "startpage.com"),
    BING("bing", "Bing", "https://www.bing.com/search?q=%s", "bing.com");

    companion object {
        fun fromId(id: String): SearchEngine = entries.firstOrNull { it.id == id } ?: DUCKDUCKGO
    }
}

enum class UserAgentPreset(val id: String, val label: String, val userAgent: String?) {
    NATIVE("native", "System Default", null),
    DESKTOP_LINUX("desktop_linux", "Linux Desktop", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"),
    DESKTOP_MAC("desktop_mac", "macOS Safari", "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15"),
    DESKTOP_WINDOWS("desktop_win", "Windows Edge", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"),
    MOBILE_COMPACT("mobile_chrome", "Android Mobile", "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");

    companion object {
        fun fromId(id: String): UserAgentPreset = entries.firstOrNull { it.id == id } ?: NATIVE
    }
}

enum class OrientationMode(val id: String, val label: String) {
    SYSTEM("system", "Auto Rotate"),
    PORTRAIT("portrait", "Portrait"),
    LANDSCAPE("landscape", "Landscape")
}

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = GROWZER_HOME_URL,
    val title: String = "New Tab",
    val isPrivate: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val showImages: Boolean = true,
    val blockingDisabledForSite: Boolean = false,
    val blockedCount: Int = 0,
    val zoomPercent: Int = 100,
    val customUserAgent: String? = null,
    val isSslError: Boolean = false,
    val hasActiveVideo: Boolean = false,
    val isPlayingVideo: Boolean = false,
    val parentTabId: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isHome: Boolean get() = url == GROWZER_HOME_URL || url.isBlank()
    val displayTitle: String get() = when {
        isHome -> if (isPrivate) "Incognito Tab" else "New Tab"
        title.isNotBlank() && title != "about:blank" -> title
        else -> UrlUtils.extractHost(url).ifBlank { url }
    }
    val domain: String get() = if (isHome) "growzer://home" else UrlUtils.extractHost(url)
}

enum class NetworkRequestStatus(val label: String) {
    ALLOWED("ALLOWED"),
    BLOCKED("BLOCKED"),
    FAILED("FAILED"),
    REDIRECTED("REDIRECTED"),
    PENDING("PENDING")
}

enum class NetworkErrorCategory(val label: String) {
    DNS_FAILURE("DNS resolution failure"),
    PROXY_FAILURE("Proxy connection failure"),
    TLS_FAILURE("TLS handshake failure"),
    CONNECTION_RESET("Connection reset"),
    CONNECTION_CLOSED("Connection closed"),
    TIMEOUT("Network timeout"),
    SERVER_REJECTION("Remote server rejection"),
    UNKNOWN("Network error")
}

object NetworkErrorClassifier {
    /**
     * Classifies WebView / transport errors without falsely treating
     * generic connection closures as DNS or ad-blocking events.
     */
    fun classify(errorCode: Int, description: String?): NetworkErrorCategory {
        val msg = description.orEmpty().uppercase()
        return when {
            "ERR_NAME_NOT_RESOLVED" in msg || "ERR_DNS" in msg || errorCode == -2 -> NetworkErrorCategory.DNS_FAILURE
            "ERR_PROXY" in msg || "ERR_TUNNEL_CONNECTION_FAILED" in msg || errorCode == -5 -> NetworkErrorCategory.PROXY_FAILURE
            "ERR_SSL" in msg || "ERR_CERT" in msg || errorCode == -11 -> NetworkErrorCategory.TLS_FAILURE
            "ERR_CONNECTION_RESET" in msg || "ERR_ABORTED" in msg -> NetworkErrorCategory.CONNECTION_RESET
            "ERR_CONNECTION_CLOSED" in msg || "ERR_EMPTY_RESPONSE" in msg -> NetworkErrorCategory.CONNECTION_CLOSED
            "ERR_TIMED_OUT" in msg || "ERR_CONNECTION_TIMED_OUT" in msg || errorCode == -8 -> NetworkErrorCategory.TIMEOUT
            "ERR_CONNECTION_REFUSED" in msg || errorCode == -6 -> NetworkErrorCategory.SERVER_REJECTION
            else -> NetworkErrorCategory.UNKNOWN
        }
    }

    fun classifyHttpStatus(statusCode: Int): NetworkErrorCategory = when {
        statusCode == 407 || statusCode == 502 || statusCode == 504 -> NetworkErrorCategory.PROXY_FAILURE
        statusCode in 500..599 -> NetworkErrorCategory.SERVER_REJECTION
        statusCode in 400..499 -> NetworkErrorCategory.SERVER_REJECTION
        else -> NetworkErrorCategory.UNKNOWN
    }
}

data class NetworkLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val host: String,
    val method: String,
    val resourceType: String,
    val isBlocked: Boolean,
    val reason: String?,
    val timestamp: Long = System.currentTimeMillis(),
    val status: NetworkRequestStatus = if (isBlocked) NetworkRequestStatus.BLOCKED else NetworkRequestStatus.ALLOWED,
    val httpStatusCode: Int? = null,
    val dnsInfo: String? = null,
    val failureCategory: String? = null
)

data class PageResourceInfo(
    val url: String = "",
    val title: String = "",
    val protocol: String = "",
    val readyState: String = "",
    val domElements: Int = 0,
    val scriptCount: Int = 0,
    val stylesheetCount: Int = 0,
    val imageCount: Int = 0,
    val linkCount: Int = 0,
    val iframeCount: Int = 0,
    val estimatedTransferKb: Int = 0,
    val loadTimeMs: Long = 0L,
    val userAgent: String = "",
    val resources: List<String> = emptyList()
)

data class BrowserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPreset: AccentPreset = AccentPreset.SAGE,
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val httpsFirst: Boolean = true,
    val adBlockingEnabled: Boolean = true,
    val javaScriptEnabled: Boolean = true,
    val showImagesDefault: Boolean = true,
    val blockPopups: Boolean = true,
    val allowThirdPartyCookies: Boolean = false,
    val defaultDesktopMode: Boolean = false,
    val defaultZoomPercent: Int = 100,
    val homepageUrl: String = GROWZER_HOME_URL,
    val orientationMode: OrientationMode = OrientationMode.SYSTEM
)

enum class AddressBarPosition(val id: String, val label: String) {
    TOP("top", "Top"),
    BOTTOM("bottom", "Bottom");

    companion object {
        fun fromId(id: String): AddressBarPosition = entries.firstOrNull { it.id == id } ?: TOP
    }
}

enum class NavLayoutStyle(val id: String, val label: String) {
    STANDARD("standard", "Standard"),
    COMPACT("compact", "Compact");

    companion object {
        fun fromId(id: String): NavLayoutStyle = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

enum class AddressBarAlignment(val id: String, val label: String) {
    START("start", "Start"),
    CENTER("center", "Center");

    companion object {
        fun fromId(id: String): AddressBarAlignment = entries.firstOrNull { it.id == id } ?: CENTER
    }
}

data class BrowserLayoutConfig(
    val addressBarPosition: AddressBarPosition = AddressBarPosition.TOP,
    val navLayoutStyle: NavLayoutStyle = NavLayoutStyle.STANDARD,
    val addressBarAlignment: AddressBarAlignment = AddressBarAlignment.CENTER,
    val addressBarWidthPercent: Int = 100,
    val addressBarVisible: Boolean = true,
    val navToolbarVisible: Boolean = true,
    val showHomeButton: Boolean = true,
    val showBackButton: Boolean = true,
    val showForwardButton: Boolean = true,
    val showReloadButton: Boolean = true,
    val showTabsButton: Boolean = true,
    val showBookmarksButton: Boolean = false,
    val showMenuButton: Boolean = true
)

enum class ActiveSheet {
    NONE,
    TABS,
    BOOKMARKS,
    HISTORY,
    DOWNLOADS,
    SAVED_PAGES,
    SETTINGS,
    TOOLS,
    VIEW_SOURCE,
    RESOURCE_INSPECTOR,
    NETWORK_LOG,
    USER_AGENT,
    ZOOM,
    CLEAR_DATA,
    CUSTOMIZE_MENU,
    QR_SCANNER,
    BLOCK_RULES,
    RUNTIME_INFO,
    HOMEPAGE_CUSTOMIZE,
    MARKED_ADS,
    PRIVACY_DASHBOARD,
    PRIVATE_DNS,
    AD_BLOCK_SETTINGS,
    FILTER_LISTS,
    WHITELIST,
    DNS_DIAGNOSTICS,
    POPUP_PROTECTION,
    USERSCRIPTS,
    BROWSER_LAYOUT,
    LOCAL_FILE_VIEWER
}

data class FindInPageState(
    val isActive: Boolean = false,
    val query: String = "",
    val activeMatchOrdinal: Int = 0,
    val totalMatches: Int = 0
)

data class SslPromptState(
    val url: String,
    val errorDescription: String
)

data class BrowserUiState(
    val tabs: List<BrowserTab> = emptyList(),
    val activeTabId: String = "",
    val closedTabsStack: List<BrowserTab> = emptyList(),
    val settings: BrowserSettings = BrowserSettings(),
    val runtimeReport: RuntimeEnvironmentReport? = null,
    val isFloatingMenuOpen: Boolean = false,
    val floatingMenuPage: Int = 0,
    val isFullScreen: Boolean = false,
    val isAddressBarFocused: Boolean = false,
    val addressBarDraft: String = "",
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val sheetBackStack: List<ActiveSheet> = emptyList(),
    val findInPage: FindInPageState = FindInPageState(),
    val isReadingAloud: Boolean = false,
    val isElementPickerActive: Boolean = false,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val history: List<HistoryEntity> = emptyList(),
    val downloads: List<DownloadEntity> = emptyList(),
    val savedPages: List<SavedPageEntity> = emptyList(),
    val menuConfigs: List<MenuConfigEntity> = emptyList(),
    val sitePolicies: List<SitePolicyEntity> = emptyList(),
    val adBlockRules: List<AdBlockRuleEntity> = emptyList(),
    val networkLog: List<NetworkLogEntry> = emptyList(),
    val totalRequestsObserved: Int = 0,
    val totalBlockedRequests: Int = 0,
    val pageSource: String = "",
    val isLoadingSource: Boolean = false,
    val resourceInfo: PageResourceInfo? = null,
    val isLoadingResources: Boolean = false,
    val sslPrompt: SslPromptState? = null,
    val statusMessage: String? = null,
    val statusActionLabel: String? = null,
    val statusActionTabId: String? = null,
    val homepageConfig: HomepageConfig = HomepageConfig(),
    val shortcuts: List<HomepageShortcutEntity> = emptyList(),
    val markedAds: List<MarkedAdEntity> = emptyList(),
    val contextMenuTarget: ContextMenuTarget? = null,
    val elementInfoDialog: ElementInfoDialogState? = null,
    val backgroundTabPulseCount: Int = 0,
    val dnsConfig: DnsConfig = DnsConfig(),
    val dnsStatus: DnsStatusSnapshot = DnsStatusSnapshot(),
    val dnsDiagnostics: DnsDiagnosticsSnapshot = DnsDiagnosticsSnapshot(),
    val dnsTestResult: DnsTestResult? = null,
    val isTestingDns: Boolean = false,
    val adBlockConfig: AdBlockConfig = AdBlockConfig(),
    val filterSubscriptions: List<FilterSubscriptionEntity> = emptyList(),
    val isUpdatingFilters: Boolean = false,
    val whitelistedDomains: List<WhitelistedDomainEntity> = emptyList(),
    val privacyStats: PrivacyStatsSnapshot = PrivacyStatsSnapshot(),
    val popupConfig: PopupConfig = PopupConfig(),
    val popupPrompt: PopupPromptState? = null,
    val popupEvents: List<PopupEventRecord> = emptyList(),
    val protectionStats: ProtectionStats = ProtectionStats(),
    val elementInspectionCandidate: ElementInspectionCandidate? = null,
    val layoutConfig: BrowserLayoutConfig = BrowserLayoutConfig(),
    val userscripts: List<UserscriptRecord> = emptyList(),
    val userscriptSettings: UserscriptSettings = UserscriptSettings(),
    val userscriptMenuCommands: List<UserscriptMenuCommand> = emptyList(),
    val pendingUserscriptInstall: PendingUserscriptInstall? = null,
    val isCheckingScriptUpdates: Boolean = false,
    val pipState: PipVideoState = PipVideoState(),
    val downloadLiveSnapshots: Map<String, DownloadLiveSnapshot> = emptyMap(),
    val preferredDownloadConnections: Int = DownloadEngineConfig.DEFAULT_CONNECTIONS,
    val downloadStorageConfig: DownloadStorageConfig = DownloadStorageConfig(),
    val downloadStorageInfo: StorageDestinationInfo = StorageDestinationInfo(),
    val isMigratingDownloads: Boolean = false,
    val lastMigrationSummary: MigrationSummary? = null,
    val localViewerState: LocalViewerState? = null
) {
    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    val isActiveUrlBookmarked: Boolean
        get() {
            val url = activeTab?.url ?: return false
            return !activeTab!!.isHome && bookmarks.any { it.url == url }
        }

    val isPrivateSessionActive: Boolean
        get() = activeTab?.isPrivate == true
}
