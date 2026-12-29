package com.example.viewmodel

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.http.SslError
import android.print.PrintAttributes
import android.print.PrintManager
import android.speech.tts.TextToSpeech
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MainActivity
import com.example.R
import com.example.core.ActiveSheet
import com.example.core.BrowserTab
import com.example.core.BrowserUiState
import com.example.core.ContentBlocker
import com.example.core.DownloadCoordinator
import com.example.core.FindInPageState
import com.example.core.GROWZER_HOME_URL
import com.example.core.NetworkLogEntry
import com.example.core.OrientationMode
import com.example.core.PageResourceInfo
import com.example.core.SearchEngine
import com.example.core.SslPromptState
import com.example.core.UrlUtils
import com.example.core.UserAgentPreset
import com.example.data.AdBlockRuleEntity
import com.example.data.BookmarkEntity
import com.example.data.DownloadEntity
import com.example.data.GrowzerDatabase
import com.example.data.GrowzerRepository
import com.example.data.MenuConfigEntity
import com.example.data.SavedPageEntity
import com.example.data.SettingsStore
import com.example.data.SitePolicyEntity
import com.example.menu.MenuActionIds
import com.example.menu.MenuRegistry
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.ThemeMode
import com.example.vendor.AndroidWebViewVendor
import com.example.vendor.GrowzerRuntimeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val db = GrowzerDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    val repository = GrowzerRepository(db, settingsStore)
    val vendor = AndroidWebViewVendor()
    val contentBlocker = ContentBlocker()
    private val downloadCoordinator = DownloadCoordinator(application, repository, viewModelScope)

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    // Real live WebView pool keyed by tab ID so tabs preserve state without reloading
    private val webViews = ConcurrentHashMap<String, WebView>()
    private val pendingSslHandlers = ConcurrentHashMap<String, SslErrorHandler>()
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val emptyResponseBytes = ByteArray(0)

    init {
        val report = GrowzerRuntimeManager.inspectRuntime(application)
        vendor.initialize(application)
        _uiState.update { it.copy(runtimeReport = report) }

        observeRepository()
        restoreSessionOrCreateInitialTab()
    }

    private fun observeRepository() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedDefaultBookmarksIfEmpty()
        }
        viewModelScope.launch {
            repository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
                // Apply dark mode / policy changes to live WebViews
                webViews.values.forEach { wv ->
                    vendor.applyAlgorithmicDarkening(
                        wv,
                        settings.themeMode == ThemeMode.DARK
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.bookmarks.collect { items ->
                _uiState.update { it.copy(bookmarks = items) }
            }
        }
        viewModelScope.launch {
            repository.history.collect { items ->
                _uiState.update { it.copy(history = items) }
            }
        }
        viewModelScope.launch {
            repository.downloads.collect { items ->
                _uiState.update { it.copy(downloads = items) }
            }
        }
        viewModelScope.launch {
            repository.savedPages.collect { items ->
                _uiState.update { it.copy(savedPages = items) }
            }
        }
        viewModelScope.launch {
            repository.menuConfigs.collect { items ->
                _uiState.update { it.copy(menuConfigs = items) }
            }
        }
        viewModelScope.launch {
            repository.sitePolicies.collect { items ->
                _uiState.update { it.copy(sitePolicies = items) }
            }
        }
        viewModelScope.launch {
            repository.adBlockRules.collect { rules ->
                contentBlocker.updateCustomRules(rules)
                _uiState.update { it.copy(adBlockRules = rules) }
            }
        }
    }

    private fun restoreSessionOrCreateInitialTab() {
        viewModelScope.launch {
            val saved = repository.loadSavedTabs()
            if (saved.isNotEmpty()) {
                val restoredTabs = saved.map {
                    BrowserTab(
                        id = it.id,
                        url = it.url,
                        title = it.title,
                        isPrivate = false,
                        isDesktopMode = it.isDesktopMode,
                        showImages = it.showImages,
                        zoomPercent = it.zoomPercent,
                        updatedAt = it.updatedAt
                    )
                }
                val activeId = saved.firstOrNull { it.isActive }?.id ?: restoredTabs.first().id
                _uiState.update {
                    it.copy(tabs = restoredTabs, activeTabId = activeId)
                }
            } else {
                createNewTab(url = GROWZER_HOME_URL, isPrivate = false)
            }
        }
    }

    private fun persistTabs() {
        val state = _uiState.value
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveNonPrivateTabs(state.tabs, state.activeTabId)
        }
    }

    fun getOrCreateWebView(context: Context, tab: BrowserTab): WebView? {
        webViews[tab.id]?.let { return it }
        val wv = vendor.createView(context, tab.isPrivate) ?: return null
        val settings = _uiState.value.settings
        vendor.managePermissions(
            wv,
            allowJavaScript = settings.javaScriptEnabled,
            loadImages = tab.showImages,
            blockPopups = settings.blockPopups
        )
        vendor.applyAlgorithmicDarkening(wv, settings.themeMode == ThemeMode.DARK)
        wv.settings.textZoom = tab.zoomPercent
        if (tab.isDesktopMode) {
            vendor.setUserAgent(wv, UserAgentPreset.DESKTOP_LINUX.userAgent)
        } else if (!tab.customUserAgent.isNullOrBlank()) {
            vendor.setUserAgent(wv, tab.customUserAgent)
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, settings.allowThirdPartyCookies && !tab.isPrivate)

        wv.webViewClient = createWebViewClient(tab.id)
        wv.webChromeClient = createWebChromeClient(tab.id)
        wv.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            _uiState.update { state ->
                if (state.activeTabId == tab.id) {
                    state.copy(
                        findInPage = state.findInPage.copy(
                            activeMatchOrdinal = activeMatchOrdinal,
                            totalMatches = numberOfMatches
                        )
                    )
                } else state
            }
        }
        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            downloadCoordinator.startDownload(
                url = url,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                userAgent = userAgent
            ) { msg -> showStatus(msg) }
        }

        webViews[tab.id] = wv
        if (!tab.isHome) {
            wv.loadUrl(tab.url)
        }
        return wv
    }

    private fun createWebViewClient(tabId: String): WebViewClient {
        return object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null
                if (!reqUrl.startsWith("http://", true) && !reqUrl.startsWith("https://", true)) {
                    return null
                }
                val tab = _uiState.value.tabs.firstOrNull { it.id == tabId }
                val globalBlocking = _uiState.value.settings.adBlockingEnabled
                val siteBlocking = !(tab?.blockingDisabledForSite ?: false)
                val pageHost = UrlUtils.extractHost(tab?.url ?: reqUrl)
                val decision = contentBlocker.evaluateRequest(
                    requestUrl = reqUrl,
                    pageHost = pageHost,
                    blockingEnabled = globalBlocking && siteBlocking
                )
                val resType = inferResourceType(reqUrl, request.isForMainFrame)
                val logEntry = NetworkLogEntry(
                    url = reqUrl,
                    host = UrlUtils.extractHost(reqUrl),
                    method = request.method ?: "GET",
                    resourceType = resType,
                    isBlocked = decision.shouldBlock,
                    reason = decision.reason
                )
                _uiState.update { state ->
                    val nextLog = (listOf(logEntry) + state.networkLog).take(120)
                    val nextTabs = if (decision.shouldBlock) {
                        state.tabs.map { if (it.id == tabId) it.copy(blockedCount = it.blockedCount + 1) else it }
                    } else state.tabs
                    state.copy(
                        networkLog = nextLog,
                        tabs = nextTabs,
                        totalBlockedRequests = state.totalBlockedRequests + if (decision.shouldBlock) 1 else 0
                    )
                }

                return if (decision.shouldBlock) {
                    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(emptyResponseBytes))
                } else {
                    null
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://", true) || url.startsWith("https://", true) || url.startsWith("file://", true)) {
                    return false
                }
                // Handle external schemes (mailto, tel, intent) safely
                return try {
                    val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    getApplication<Application>().startActivity(intent)
                    true
                } catch (_: Exception) {
                    showStatus("Cannot open external link")
                    true
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val safeUrl = url ?: return
                if (safeUrl == "about:blank") return
                updateTab(tabId) {
                    it.copy(
                        url = safeUrl,
                        isLoading = true,
                        progress = 10,
                        isSslError = false,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false,
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val safeUrl = url ?: return
                if (safeUrl == "about:blank") return
                val pageTitle = view?.title?.takeIf { it.isNotBlank() } ?: UrlUtils.extractHost(safeUrl)
                val tab = _uiState.value.tabs.firstOrNull { it.id == tabId }
                updateTab(tabId) {
                    it.copy(
                        url = safeUrl,
                        title = pageTitle,
                        isLoading = false,
                        progress = 100,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false,
                        updatedAt = System.currentTimeMillis()
                    )
                }
                if (tab?.isPrivate == false) {
                    viewModelScope.launch(Dispatchers.IO) {
                        repository.recordHistory(pageTitle, safeUrl)
                    }
                }
                persistTabs()
                // Inject cosmetic CSS rules if blocking is enabled
                if (view != null && _uiState.value.settings.adBlockingEnabled && tab?.blockingDisabledForSite != true) {
                    val host = UrlUtils.extractHost(safeUrl)
                    contentBlocker.buildCssHidingScript(host)?.let { cssScript ->
                        vendor.executeScript(view, cssScript)
                    }
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                // Never silently proceed on SSL certificate errors
                val errUrl = error?.url ?: view?.url ?: "Unknown site"
                val reason = when (error?.primaryError) {
                    SslError.SSL_EXPIRED -> "Certificate has expired."
                    SslError.SSL_IDMISMATCH -> "Hostname does not match the certificate."
                    SslError.SSL_NOTYETVALID -> "Certificate is not yet valid."
                    SslError.SSL_UNTRUSTED -> "Certificate authority is not trusted."
                    else -> "Invalid TLS/SSL security certificate."
                }
                if (handler != null) {
                    pendingSslHandlers[tabId] = handler
                }
                updateTab(tabId) { it.copy(isSslError = true, isLoading = false) }
                _uiState.update {
                    it.copy(sslPrompt = SslPromptState(url = errUrl, errorDescription = reason))
                }
            }
        }
    }

    private fun createWebChromeClient(tabId: String): WebChromeClient {
        return object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                updateTab(tabId) {
                    it.copy(
                        progress = newProgress,
                        isLoading = newProgress < 100
                    )
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank() && title != "about:blank") {
                    updateTab(tabId) { it.copy(title = title) }
                }
            }

            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                val msg = consoleMessage?.message() ?: return false
                if (msg.startsWith("GROWZER_PICK_AD:")) {
                    val selector = msg.removePrefix("GROWZER_PICK_AD:").trim()
                    if (selector.isNotBlank()) {
                        onAdElementPicked(selector)
                    }
                    return true
                }
                return super.onConsoleMessage(consoleMessage)
            }
        }
    }

    private fun inferResourceType(url: String, isMainFrame: Boolean): String {
        if (isMainFrame) return "DOC"
        val clean = url.substringBefore('?').lowercase()
        return when {
            clean.endsWith(".js") || clean.endsWith(".mjs") -> "JS"
            clean.endsWith(".css") -> "CSS"
            clean.endsWith(".png") || clean.endsWith(".jpg") || clean.endsWith(".jpeg") ||
                clean.endsWith(".webp") || clean.endsWith(".svg") || clean.endsWith(".gif") -> "IMG"
            clean.endsWith(".woff") || clean.endsWith(".woff2") || clean.endsWith(".ttf") -> "FONT"
            clean.endsWith(".json") || clean.contains("/api/") -> "XHR"
            else -> "RES"
        }
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _uiState.update { state ->
            state.copy(tabs = state.tabs.map { if (it.id == tabId) transform(it) else it })
        }
    }

    // ---------------- Navigation & Tabs ----------------

    fun navigateToInput(rawInput: String) {
        val state = _uiState.value
        val activeTab = state.activeTab ?: return
        val targetUrl = UrlUtils.normalizeInput(rawInput, state.settings.searchEngine, state.settings.httpsFirst)
        navigateTabToUrl(activeTab.id, targetUrl)
        _uiState.update { it.copy(isAddressBarFocused = false, addressBarDraft = "") }
    }

    fun navigateTabToUrl(tabId: String, url: String) {
        val host = UrlUtils.extractHost(url)
        val policy = _uiState.value.sitePolicies.firstOrNull { it.host.equals(host, ignoreCase = true) }
        updateTab(tabId) {
            it.copy(
                url = url,
                title = if (url == GROWZER_HOME_URL) "New Tab" else UrlUtils.extractHost(url),
                isLoading = url != GROWZER_HOME_URL,
                progress = if (url == GROWZER_HOME_URL) 0 else 5,
                blockedCount = 0,
                blockingDisabledForSite = policy?.let { p -> !p.blockingEnabled } ?: it.blockingDisabledForSite,
                updatedAt = System.currentTimeMillis()
            )
        }
        val wv = webViews[tabId]
        if (url != GROWZER_HOME_URL && wv != null) {
            vendor.navigate(wv, url)
        }
        persistTabs()
    }

    fun createNewTab(url: String = GROWZER_HOME_URL, isPrivate: Boolean = false) {
        val settings = _uiState.value.settings
        val newTab = BrowserTab(
            url = url,
            title = if (isPrivate) "Incognito Tab" else "New Tab",
            isPrivate = isPrivate,
            isDesktopMode = settings.defaultDesktopMode,
            showImages = settings.showImagesDefault,
            zoomPercent = settings.defaultZoomPercent
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + newTab,
                activeTabId = newTab.id,
                isFloatingMenuOpen = false,
                activeSheet = ActiveSheet.NONE,
                isAddressBarFocused = false,
                findInPage = FindInPageState()
            )
        }
        persistTabs()
    }

    fun selectTab(tabId: String) {
        _uiState.update {
            it.copy(
                activeTabId = tabId,
                activeSheet = ActiveSheet.NONE,
                isFloatingMenuOpen = false,
                isAddressBarFocused = false,
                findInPage = FindInPageState(),
                isElementPickerActive = false
            )
        }
        persistTabs()
    }

    fun duplicateTab(tab: BrowserTab) {
        val copy = tab.copy(
            id = java.util.UUID.randomUUID().toString(),
            updatedAt = System.currentTimeMillis()
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + copy,
                activeTabId = copy.id,
                activeSheet = ActiveSheet.NONE
            )
        }
        persistTabs()
    }

    fun closeTab(tabId: String) {
        val state = _uiState.value
        val tabToClose = state.tabs.firstOrNull { it.id == tabId } ?: return
        webViews.remove(tabId)?.let { vendor.destroyView(it) }
        pendingSslHandlers.remove(tabId)?.cancel()

        val remaining = state.tabs.filterNot { it.id == tabId }
        val nextClosed = if (!tabToClose.isPrivate) {
            (listOf(tabToClose) + state.closedTabsStack).take(15)
        } else {
            // Wipe cookies/cache when last private tab closes
            if (remaining.none { it.isPrivate }) {
                vendor.clearCookies()
                vendor.clearCache(null, includeDiskFiles = false)
            }
            state.closedTabsStack
        }

        if (remaining.isEmpty()) {
            val fresh = BrowserTab(url = GROWZER_HOME_URL)
            _uiState.update {
                it.copy(
                    tabs = listOf(fresh),
                    activeTabId = fresh.id,
                    closedTabsStack = nextClosed
                )
            }
        } else {
            val nextActive = if (state.activeTabId == tabId) remaining.last().id else state.activeTabId
            _uiState.update {
                it.copy(
                    tabs = remaining,
                    activeTabId = nextActive,
                    closedTabsStack = nextClosed
                )
            }
        }
        persistTabs()
    }

    fun restoreLastClosedTab() {
        val state = _uiState.value
        val toRestore = state.closedTabsStack.firstOrNull() ?: return
        val restored = toRestore.copy(id = java.util.UUID.randomUUID().toString())
        _uiState.update {
            it.copy(
                tabs = it.tabs + restored,
                activeTabId = restored.id,
                closedTabsStack = it.closedTabsStack.drop(1),
                activeSheet = ActiveSheet.NONE
            )
        }
        showStatus("Restored ${restored.displayTitle}")
        persistTabs()
    }

    fun closeAllPrivateTabs() {
        val state = _uiState.value
        state.tabs.filter { it.isPrivate }.forEach { tab ->
            webViews.remove(tab.id)?.let { vendor.destroyView(it) }
        }
        vendor.clearCookies()
        val remaining = state.tabs.filterNot { it.isPrivate }
        if (remaining.isEmpty()) {
            val fresh = BrowserTab(url = GROWZER_HOME_URL)
            _uiState.update { it.copy(tabs = listOf(fresh), activeTabId = fresh.id) }
        } else {
            val nextActive = if (remaining.any { it.id == state.activeTabId }) state.activeTabId else remaining.last().id
            _uiState.update { it.copy(tabs = remaining, activeTabId = nextActive) }
        }
        showStatus("Private session closed and cleared")
        persistTabs()
    }

    fun goBack(): Boolean {
        val tab = _uiState.value.activeTab ?: return false
        val wv = webViews[tab.id] ?: return false
        return if (wv.canGoBack()) {
            vendor.goBack(wv)
            true
        } else if (!tab.isHome) {
            navigateTabToUrl(tab.id, GROWZER_HOME_URL)
            true
        } else false
    }

    fun goForward() {
        val tab = _uiState.value.activeTab ?: return
        webViews[tab.id]?.let { vendor.goForward(it) }
    }

    fun reloadOrStop() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (tab.isLoading) vendor.stopLoading(wv) else vendor.reload(wv)
    }

    fun goHome() {
        val tab = _uiState.value.activeTab ?: return
        navigateTabToUrl(tab.id, _uiState.value.settings.homepageUrl)
    }

    fun respondToSslPrompt(proceed: Boolean) {
        val tabId = _uiState.value.activeTabId
        val handler = pendingSslHandlers.remove(tabId)
        if (proceed) {
            handler?.proceed()
        } else {
            handler?.cancel()
        }
        _uiState.update { it.copy(sslPrompt = null) }
    }

    // ---------------- Floating Menu & Address Bar ----------------

    fun toggleFloatingMenu() {
        _uiState.update {
            it.copy(
                isFloatingMenuOpen = !it.isFloatingMenuOpen,
                isAddressBarFocused = false
            )
        }
    }

    fun dismissFloatingMenu() {
        _uiState.update { it.copy(isFloatingMenuOpen = false) }
    }

    fun setFloatingMenuPage(page: Int) {
        _uiState.update { it.copy(floatingMenuPage = page.coerceIn(0, 2)) }
    }

    fun setAddressBarFocus(focused: Boolean, draft: String = "") {
        _uiState.update {
            it.copy(
                isAddressBarFocused = focused,
                addressBarDraft = if (focused) draft else "",
                isFloatingMenuOpen = if (focused) false else it.isFloatingMenuOpen
            )
        }
    }

    fun updateAddressBarDraft(draft: String) {
        _uiState.update { it.copy(addressBarDraft = draft) }
    }

    fun openSheet(sheet: ActiveSheet) {
        _uiState.update { it.copy(activeSheet = sheet, isFloatingMenuOpen = false) }
    }

    fun closeSheet() {
        _uiState.update { it.copy(activeSheet = ActiveSheet.NONE) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    // ---------------- Menu Action Dispatcher (All 30 Actions) ----------------

    fun executeMenuAction(actionId: String, activity: Activity) {
        val state = _uiState.value
        val activeTab = state.activeTab
        val activeWv = activeTab?.let { webViews[it.id] }

        when (actionId) {
            MenuActionIds.DAY_MODE -> {
                val nextMode = when (state.settings.themeMode) {
                    ThemeMode.DARK -> ThemeMode.LIGHT
                    ThemeMode.LIGHT -> ThemeMode.SYSTEM
                    ThemeMode.SYSTEM -> ThemeMode.DARK
                }
                setThemeMode(nextMode)
                showStatus("Theme: ${nextMode.label}")
            }

            MenuActionIds.BOOKMARK -> openSheet(ActiveSheet.BOOKMARKS)
            MenuActionIds.HISTORY -> openSheet(ActiveSheet.HISTORY)
            MenuActionIds.DOWNLOADS -> openSheet(ActiveSheet.DOWNLOADS)

            MenuActionIds.INCOGNITO -> {
                createNewTab(url = GROWZER_HOME_URL, isPrivate = true)
                showStatus("Incognito tab opened")
            }

            MenuActionIds.SHARE -> {
                dismissFloatingMenu()
                if (activeTab != null && !activeTab.isHome) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, activeTab.displayTitle)
                        putExtra(Intent.EXTRA_TEXT, activeTab.url)
                    }
                    activity.startActivity(Intent.createChooser(intent, "Share link via"))
                } else showStatus("Open a webpage to share")
            }

            MenuActionIds.ADD_BOOKMARK -> {
                dismissFloatingMenu()
                toggleCurrentBookmark()
            }

            MenuActionIds.DESKTOP_MODE -> {
                dismissFloatingMenu()
                if (activeTab != null) {
                    val next = !activeTab.isDesktopMode
                    updateTab(activeTab.id) { it.copy(isDesktopMode = next) }
                    activeWv?.let { wv ->
                        vendor.setUserAgent(
                            wv,
                            if (next) UserAgentPreset.DESKTOP_LINUX.userAgent else null
                        )
                        wv.settings.useWideViewPort = true
                        wv.settings.loadWithOverviewMode = true
                        vendor.reload(wv)
                    }
                    showStatus(if (next) "Desktop mode enabled" else "Mobile mode enabled")
                    persistTabs()
                }
            }

            MenuActionIds.TOOLS -> openSheet(ActiveSheet.TOOLS)
            MenuActionIds.SETTINGS -> openSheet(ActiveSheet.SETTINGS)

            MenuActionIds.FIND_IN_PAGE -> {
                dismissFloatingMenu()
                if (activeTab != null && !activeTab.isHome) {
                    _uiState.update { it.copy(findInPage = FindInPageState(isActive = true)) }
                } else showStatus("Open a webpage to search")
            }

            MenuActionIds.SAVE_PAGE -> {
                dismissFloatingMenu()
                saveCurrentPageOffline()
            }

            MenuActionIds.SAVED_PAGES -> openSheet(ActiveSheet.SAVED_PAGES)

            MenuActionIds.TRANSLATE -> {
                dismissFloatingMenu()
                if (activeTab != null && !activeTab.isHome) {
                    val encoded = URLEncoder.encode(activeTab.url, "UTF-8")
                    val translateUrl = "https://translate.google.com/translate?sl=auto&tl=en&u=$encoded"
                    navigateTabToUrl(activeTab.id, translateUrl)
                    showStatus("Translating webpage…")
                } else showStatus("Open a webpage to translate")
            }

            MenuActionIds.VIEW_SOURCE -> {
                dismissFloatingMenu()
                loadPageSource()
            }

            MenuActionIds.FULL_SCREEN -> {
                _uiState.update {
                    it.copy(
                        isFullScreen = !it.isFullScreen,
                        isFloatingMenuOpen = false
                    )
                }
            }

            MenuActionIds.SHOW_IMAGES -> {
                dismissFloatingMenu()
                if (activeTab != null) {
                    val next = !activeTab.showImages
                    updateTab(activeTab.id) { it.copy(showImages = next) }
                    activeWv?.let { wv ->
                        vendor.managePermissions(
                            wv,
                            allowJavaScript = state.settings.javaScriptEnabled,
                            loadImages = next,
                            blockPopups = state.settings.blockPopups
                        )
                        vendor.reload(wv)
                    }
                    showStatus(if (next) "Images enabled" else "Images hidden (data saver)")
                    persistTabs()
                }
            }

            MenuActionIds.RESOURCE_INSPECTOR -> {
                dismissFloatingMenu()
                inspectPageResources()
            }

            MenuActionIds.USER_AGENT -> openSheet(ActiveSheet.USER_AGENT)
            MenuActionIds.NETWORK_LOG -> openSheet(ActiveSheet.NETWORK_LOG)
            MenuActionIds.SCAN_QR -> openSheet(ActiveSheet.QR_SCANNER)

            MenuActionIds.ADD_TO_HOME -> {
                dismissFloatingMenu()
                pinCurrentPageToHomeScreen(activity)
            }

            MenuActionIds.READ_ALOUD -> {
                dismissFloatingMenu()
                toggleReadAloud()
            }

            MenuActionIds.PRINT_PDF -> {
                dismissFloatingMenu()
                printCurrentPage(activity)
            }

            MenuActionIds.ORIENTATION -> {
                dismissFloatingMenu()
                cycleOrientation(activity)
            }

            MenuActionIds.DISABLE_BLOCKING -> {
                dismissFloatingMenu()
                if (activeTab != null) {
                    val nextDisabled = !activeTab.blockingDisabledForSite
                    updateTab(activeTab.id) { it.copy(blockingDisabledForSite = nextDisabled) }
                    val host = activeTab.domain
                    if (host.isNotBlank() && host != "growzer://home") {
                        viewModelScope.launch(Dispatchers.IO) {
                            repository.upsertSitePolicy(
                                SitePolicyEntity(
                                    host = host,
                                    blockingEnabled = !nextDisabled
                                )
                            )
                        }
                    }
                    activeWv?.let { vendor.reload(it) }
                    showStatus(
                        if (nextDisabled) "Blocking paused for $host"
                        else "Blocking enabled for $host"
                    )
                }
            }

            MenuActionIds.MARK_AS_AD -> {
                dismissFloatingMenu()
                toggleAdElementPicker()
            }

            MenuActionIds.ZOOM -> openSheet(ActiveSheet.ZOOM)
            MenuActionIds.CLEAR_DATA -> openSheet(ActiveSheet.CLEAR_DATA)
            MenuActionIds.CUSTOMIZE_MENU -> openSheet(ActiveSheet.CUSTOMIZE_MENU)
        }
    }

    // ---------------- Feature Implementations ----------------

    fun toggleCurrentBookmark() {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome) {
            showStatus("Open a website to bookmark")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (_uiState.value.bookmarks.any { it.url == tab.url }) {
                repository.deleteBookmarkByUrl(tab.url)
                showStatus("Bookmark removed")
            } else {
                repository.addOrUpdateBookmark(
                    BookmarkEntity(title = tab.displayTitle, url = tab.url, folder = "General")
                )
                showStatus("Saved to Bookmarks")
            }
        }
    }

    fun addOrUpdateBookmark(bookmark: BookmarkEntity) {
        viewModelScope.launch(Dispatchers.IO) { repository.addOrUpdateBookmark(bookmark) }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.deleteBookmarkById(id) }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.deleteHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearHistory()
            showStatus("Browsing history cleared")
        }
    }

    fun findInPage(query: String) {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        _uiState.update { it.copy(findInPage = it.findInPage.copy(query = query)) }
        if (query.isBlank()) {
            wv.clearMatches()
            _uiState.update { it.copy(findInPage = it.findInPage.copy(totalMatches = 0, activeMatchOrdinal = 0)) }
        } else {
            wv.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        val tab = _uiState.value.activeTab ?: return
        webViews[tab.id]?.findNext(forward)
    }

    fun closeFindInPage() {
        val tab = _uiState.value.activeTab
        if (tab != null) webViews[tab.id]?.clearMatches()
        _uiState.update { it.copy(findInPage = FindInPageState()) }
    }

    private fun saveCurrentPageOffline() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (tab.isHome) {
            showStatus("Open a webpage to save offline")
            return
        }
        val dir = File(getApplication<Application>().filesDir, "saved_pages").apply { mkdirs() }
        val fileName = "${UrlUtils.sanitizeFileName(tab.displayTitle).take(40)}_${System.currentTimeMillis()}.mht"
        val dest = File(dir, fileName)
        wv.saveWebArchive(dest.absolutePath, false) { savedPath ->
            if (savedPath != null) {
                val size = File(savedPath).length()
                viewModelScope.launch(Dispatchers.IO) {
                    repository.addSavedPage(
                        SavedPageEntity(
                            title = tab.displayTitle,
                            url = tab.url,
                            filePath = savedPath,
                            sizeBytes = size
                        )
                    )
                }
                showStatus("Saved offline (${UrlUtils.formatBytes(size)})")
            } else {
                showStatus("Could not save offline archive")
            }
        }
    }

    fun openSavedPage(page: SavedPageEntity) {
        val tab = _uiState.value.activeTab ?: return
        val file = File(page.filePath)
        if (!file.exists()) {
            showStatus("Saved file missing")
            return
        }
        navigateTabToUrl(tab.id, "file://${file.absolutePath}")
        closeSheet()
    }

    fun deleteSavedPage(page: SavedPageEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            File(page.filePath).delete()
            repository.deleteSavedPage(page.id)
        }
    }

    private fun loadPageSource() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (tab.isHome) {
            showStatus("Open a webpage to inspect source")
            return
        }
        _uiState.update { it.copy(activeSheet = ActiveSheet.VIEW_SOURCE, isLoadingSource = true, pageSource = "") }
        vendor.executeScript(wv, "document.documentElement.outerHTML") { raw ->
            val unescaped = try {
                if (raw.isNullOrBlank() || raw == "null") "(No HTML source available)"
                else JSONArray("[$raw]").getString(0)
            } catch (_: Exception) {
                raw ?: ""
            }
            _uiState.update { it.copy(pageSource = unescaped.take(120_000), isLoadingSource = false) }
        }
    }

    private fun inspectPageResources() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (tab.isHome) {
            showStatus("Open a webpage to inspect resources")
            return
        }
        _uiState.update { it.copy(activeSheet = ActiveSheet.RESOURCE_INSPECTOR, isLoadingResources = true, resourceInfo = null) }
        val script = """
            (function(){
                var nav = performance.getEntriesByType ? performance.getEntriesByType('navigation')[0] : null;
                var res = performance.getEntriesByType ? performance.getEntriesByType('resource') : [];
                var transfer = 0;
                var list = [];
                for (var i = 0; i < Math.min(res.length, 40); i++) {
                    transfer += (res[i].transferSize || 0);
                    list.push(res[i].initiatorType + ' · ' + res[i].name);
                }
                return JSON.stringify({
                    url: location.href,
                    title: document.title,
                    protocol: location.protocol,
                    readyState: document.readyState,
                    domElements: document.getElementsByTagName('*').length,
                    scriptCount: document.scripts.length,
                    stylesheetCount: document.styleSheets.length,
                    imageCount: document.images.length,
                    linkCount: document.links.length,
                    iframeCount: document.getElementsByTagName('iframe').length,
                    estimatedTransferKb: Math.round(transfer / 1024),
                    loadTimeMs: nav ? Math.round(nav.loadEventEnd || nav.domInteractive || 0) : 0,
                    userAgent: navigator.userAgent,
                    resources: list
                });
            })();
        """.trimIndent()

        vendor.executeScript(wv, script) { raw ->
            val info = try {
                val jsonStr = JSONArray("[$raw]").getString(0)
                val obj = JSONObject(jsonStr)
                val arr = obj.optJSONArray("resources")
                val resList = mutableListOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) resList.add(arr.optString(i))
                }
                PageResourceInfo(
                    url = obj.optString("url"),
                    title = obj.optString("title"),
                    protocol = obj.optString("protocol"),
                    readyState = obj.optString("readyState"),
                    domElements = obj.optInt("domElements"),
                    scriptCount = obj.optInt("scriptCount"),
                    stylesheetCount = obj.optInt("stylesheetCount"),
                    imageCount = obj.optInt("imageCount"),
                    linkCount = obj.optInt("linkCount"),
                    iframeCount = obj.optInt("iframeCount"),
                    estimatedTransferKb = obj.optInt("estimatedTransferKb"),
                    loadTimeMs = obj.optLong("loadTimeMs"),
                    userAgent = obj.optString("userAgent"),
                    resources = resList
                )
            } catch (_: Exception) {
                PageResourceInfo(url = tab.url, title = tab.displayTitle)
            }
            _uiState.update { it.copy(resourceInfo = info, isLoadingResources = false) }
        }
    }

    private fun toggleAdElementPicker() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (tab.isHome) return
        val activate = !_uiState.value.isElementPickerActive
        _uiState.update { it.copy(isElementPickerActive = activate) }
        if (activate) {
            val pickerJs = """
                (function(){
                    if (window.__growzerPickerHandler) return;
                    window.__growzerPickerHandler = function(e) {
                        e.preventDefault();
                        e.stopPropagation();
                        var el = e.target;
                        if (!el) return;
                        var sel = el.tagName.toLowerCase();
                        if (el.id) {
                            sel = '#' + el.id;
                        } else if (el.className && typeof el.className === 'string') {
                            var cls = el.className.trim().split(/\s+/).filter(Boolean).slice(0, 2).join('.');
                            if (cls) sel += '.' + cls;
                        }
                        el.style.display = 'none';
                        console.log('GROWZER_PICK_AD:' + sel);
                        document.removeEventListener('click', window.__growzerPickerHandler, true);
                        window.__growzerPickerHandler = null;
                    };
                    document.addEventListener('click', window.__growzerPickerHandler, true);
                })();
            """.trimIndent()
            vendor.executeScript(wv, pickerJs)
            showStatus("Tap any ad or element on the page to hide it")
        } else {
            vendor.executeScript(
                wv,
                "(function(){ if(window.__growzerPickerHandler){ document.removeEventListener('click', window.__growzerPickerHandler, true); window.__growzerPickerHandler=null; } })();"
            )
            showStatus("Element picker cancelled")
        }
    }

    private fun onAdElementPicked(selector: String) {
        val tab = _uiState.value.activeTab ?: return
        val host = tab.domain
        _uiState.update { it.copy(isElementPickerActive = false) }
        viewModelScope.launch(Dispatchers.IO) {
            repository.addAdBlockRule(
                AdBlockRuleEntity(
                    pattern = selector,
                    hostScope = host,
                    ruleType = AdBlockRuleEntity.TYPE_CSS_SELECTOR,
                    enabled = true
                )
            )
        }
        showStatus("Hidden & saved rule: $selector")
    }

    fun addCustomBlockRule(pattern: String, hostScope: String, ruleType: String) {
        val clean = pattern.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.addAdBlockRule(
                AdBlockRuleEntity(pattern = clean, hostScope = hostScope.trim(), ruleType = ruleType)
            )
        }
    }

    fun setBlockRuleEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { repository.setAdBlockRuleEnabled(id, enabled) }
    }

    fun deleteBlockRule(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.deleteAdBlockRule(id) }
    }

    private fun toggleReadAloud() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (_uiState.value.isReadingAloud) {
            tts?.stop()
            _uiState.update { it.copy(isReadingAloud = false) }
            showStatus("Read aloud stopped")
            return
        }
        vendor.executeScript(wv, "(document.body ? document.body.innerText : '').slice(0, 3500)") { raw ->
            val text = try {
                JSONArray("[$raw]").getString(0).trim()
            } catch (_: Exception) {
                ""
            }
            if (text.isBlank()) {
                showStatus("No readable text found")
                return@executeScript
            }
            val app = getApplication<Application>()
            if (tts == null) {
                tts = TextToSpeech(app) { status ->
                    ttsReady = status == TextToSpeech.SUCCESS
                    if (ttsReady) {
                        tts?.language = Locale.getDefault()
                        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "growzer_tts")
                        _uiState.update { it.copy(isReadingAloud = true) }
                        showStatus("Reading page aloud…")
                    } else {
                        showStatus("Text-to-Speech unavailable on device")
                    }
                }
            } else {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "growzer_tts")
                _uiState.update { it.copy(isReadingAloud = true) }
                showStatus("Reading page aloud…")
            }
        }
    }

    private fun printCurrentPage(activity: Activity) {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        if (tab.isHome) {
            showStatus("Open a webpage to print or export PDF")
            return
        }
        val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            showStatus("Print service unavailable")
            return
        }
        val jobName = "Growzer - ${tab.displayTitle}"
        val adapter = wv.createPrintDocumentAdapter(jobName)
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    private fun pinCurrentPageToHomeScreen(activity: Activity) {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome) {
            showStatus("Open a website first")
            return
        }
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(activity)) {
            showStatus("Home screen shortcuts unsupported by this launcher")
            return
        }
        val launchIntent = Intent(activity, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse(tab.url)
        }
        val shortcut = ShortcutInfoCompat.Builder(activity, "growzer_${tab.domain}_${tab.url.hashCode()}")
            .setShortLabel(tab.displayTitle.take(24))
            .setLongLabel(tab.displayTitle)
            .setIcon(IconCompat.createWithResource(activity, R.mipmap.ic_launcher))
            .setIntent(launchIntent)
            .build()
        ShortcutManagerCompat.requestPinShortcut(activity, shortcut, null)
        showStatus("Shortcut requested for ${tab.displayTitle}")
    }

    private fun cycleOrientation(activity: Activity) {
        val next = when (_uiState.value.settings.orientationMode) {
            OrientationMode.SYSTEM -> OrientationMode.PORTRAIT
            OrientationMode.PORTRAIT -> OrientationMode.LANDSCAPE
            OrientationMode.LANDSCAPE -> OrientationMode.SYSTEM
        }
        activity.requestedOrientation = when (next) {
            OrientationMode.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        viewModelScope.launch { repository.updateSettings { it.copy(orientationMode = next) } }
        showStatus("Orientation: ${next.label}")
    }

    // ---------------- Settings, Zoom, UA, Data Clearing, Menu Customization ----------------

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.updateSettings { it.copy(themeMode = mode) } }
    }

    fun setAccentPreset(preset: AccentPreset) {
        viewModelScope.launch { repository.updateSettings { it.copy(accentPreset = preset) } }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { repository.updateSettings { it.copy(searchEngine = engine) } }
    }

    fun updateSettings(transform: (com.example.core.BrowserSettings) -> com.example.core.BrowserSettings) {
        viewModelScope.launch { repository.updateSettings(transform) }
    }

    fun applyUserAgent(customUa: String?) {
        val tab = _uiState.value.activeTab ?: return
        updateTab(tab.id) { it.copy(customUserAgent = customUa, isDesktopMode = customUa != null && customUa.contains("X11")) }
        webViews[tab.id]?.let { wv ->
            vendor.setUserAgent(wv, customUa)
            vendor.reload(wv)
        }
        closeSheet()
        showStatus(if (customUa.isNullOrBlank()) "Using native User-Agent" else "User-Agent updated")
    }

    fun setZoomPercent(percent: Int) {
        val clamped = percent.coerceIn(50, 200)
        val tab = _uiState.value.activeTab ?: return
        updateTab(tab.id) { it.copy(zoomPercent = clamped) }
        webViews[tab.id]?.settings?.textZoom = clamped
    }

    fun clearSelectedData(history: Boolean, cookies: Boolean, cache: Boolean, sitePolicies: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (history) repository.clearHistory()
            if (sitePolicies) repository.clearSitePolicies()
        }
        if (cookies) vendor.clearCookies()
        if (cache) {
            webViews.values.forEach { vendor.clearCache(it, true) }
            if (webViews.isEmpty()) vendor.clearCache(null, true)
        }
        closeSheet()
        showStatus("Selected browsing data cleared")
    }

    fun saveMenuCustomization(configs: List<MenuConfigEntity>) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveMenuConfigs(configs)
        }
        showStatus("Menu layout saved")
    }

    fun resetMenuCustomization() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.resetMenuConfigs()
        }
        showStatus("Menu reset to default")
    }

    fun pauseDownload(id: String) = downloadCoordinator.pauseDownload(id)
    fun resumeDownload(entity: DownloadEntity) = downloadCoordinator.resumeDownload(entity)
    fun cancelDownload(entity: DownloadEntity) = downloadCoordinator.cancelDownload(entity)
    fun openDownload(entity: DownloadEntity) {
        if (!downloadCoordinator.openDownload(entity)) {
            showStatus("No app available to open ${entity.fileName}")
        }
    }
    fun deleteDownload(entity: DownloadEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            File(entity.localPath).delete()
            repository.deleteDownload(entity.id)
        }
    }
    fun clearNetworkLog() {
        _uiState.update { it.copy(networkLog = emptyList()) }
    }

    override fun onCleared() {
        super.onCleared()
        tts?.shutdown()
        webViews.values.forEach { vendor.destroyView(it) }
        webViews.clear()
    }
}
