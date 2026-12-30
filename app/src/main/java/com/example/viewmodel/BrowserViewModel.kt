package com.example.viewmodel

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.speech.tts.TextToSpeech
import android.view.MotionEvent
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
import com.example.core.ContextMenuActionId
import com.example.core.ContextMenuHelpers
import com.example.core.ContextMenuTarget
import com.example.core.ContextMenuType
import com.example.core.DownloadCoordinator
import com.example.core.ElementInfoDialogState
import com.example.core.FindInPageState
import com.example.core.GROWZER_HOME_URL
import com.example.core.HomepageConfig
import com.example.core.HomepageDefaults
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
import com.example.data.HomepageShortcutEntity
import com.example.data.MarkedAdEntity
import com.example.data.FilterSubscriptionEntity
import com.example.data.MenuConfigEntity
import com.example.data.SavedPageEntity
import com.example.data.SettingsStore
import com.example.data.SitePolicyEntity
import com.example.menu.MenuActionIds
import com.example.menu.MenuRegistry
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.AdBlockEngine
import com.example.privacy.adblock.FilterCategory
import com.example.privacy.adblock.FilterRuleParser
import com.example.privacy.adblock.FilterSubscriptionManager
import com.example.privacy.adblock.PrivacyPreset
import com.example.privacy.dns.ControlDProfile
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsFallbackPolicy
import com.example.privacy.dns.DnsFilterCategory
import com.example.privacy.dns.DnsMode
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsValidator
import com.example.privacy.dns.LocalDnsFilterModule
import com.example.privacy.dns.LocalDnsProxyServer
import com.example.privacy.dns.PrivateDnsManager
import com.example.privacy.dns.WebViewDnsProxyBridge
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
import java.util.concurrent.atomic.AtomicInteger

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val db = GrowzerDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    val repository = GrowzerRepository(db, settingsStore)
    val vendor = AndroidWebViewVendor()
    val contentBlocker = ContentBlocker()
    val dnsManager = PrivateDnsManager()
    val localDnsFilter = LocalDnsFilterModule()
    val adBlockEngine = AdBlockEngine()
    val localDnsProxy = LocalDnsProxyServer(
        dnsManager = dnsManager,
        localFilter = localDnsFilter,
        isWhitelisted = { host -> adBlockEngine.isSiteWhitelisted(host) }
    )
    val webViewDnsBridge = WebViewDnsProxyBridge(localDnsProxy)
    val subscriptionManager = FilterSubscriptionManager(application, repository, dnsManager, adBlockEngine)
    private val downloadCoordinator = DownloadCoordinator(application, repository, viewModelScope, dnsManager)
    private val pendingStatsFlushCount = AtomicInteger(0)
    @Volatile
    private var autoRefreshChecked = false

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    // Real live WebView pool keyed by tab ID so tabs preserve state without reloading
    private val webViews = ConcurrentHashMap<String, WebView>()
    private val pendingSslHandlers = ConcurrentHashMap<String, SslErrorHandler>()
    private val lastTouchCoords = ConcurrentHashMap<String, FloatArray>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastBackgroundTabUrl: String? = null
    @Volatile
    private var lastBackgroundTabTimeMs: Long = 0L
    @Volatile
    private var webViewWindowOffsetX: Float = 0f
    @Volatile
    private var webViewWindowOffsetY: Float = 0f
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
            repository.seedDefaultShortcutsIfEmpty()
            repository.seedBuiltInFilterListsIfEmpty()
            val persistedStats = repository.loadPrivacyStats()
            adBlockEngine.statsManager.seedFromPersisted(persistedStats)
            _uiState.update { it.copy(privacyStats = adBlockEngine.snapshotStats()) }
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
            repository.dnsConfig.collect { cfg ->
                dnsManager.updateConfig(cfg)
                localDnsFilter.updateConfig(cfg)
                webViewDnsBridge.applyForConfig(cfg)
                _uiState.update { it.copy(dnsConfig = cfg) }
                refreshDnsDiagnostics()
            }
        }
        viewModelScope.launch {
            dnsManager.status.collect { status ->
                _uiState.update { it.copy(dnsStatus = status) }
                refreshDnsDiagnostics()
            }
        }
        viewModelScope.launch {
            webViewDnsBridge.coverageState.collect {
                refreshDnsDiagnostics()
            }
        }
        viewModelScope.launch {
            repository.adBlockConfig.collect { cfg ->
                adBlockEngine.updateConfig(cfg)
                _uiState.update { it.copy(adBlockConfig = cfg) }
            }
        }
        viewModelScope.launch {
            repository.filterSubscriptions.collect { subs ->
                _uiState.update { it.copy(filterSubscriptions = subs) }
                subscriptionManager.loadCachedSubscriptionsIntoEngine(subs)
                _uiState.update { it.copy(privacyStats = adBlockEngine.snapshotStats()) }
                if (!autoRefreshChecked && subs.isNotEmpty() && _uiState.value.adBlockConfig.autoUpdateEnabled) {
                    autoRefreshChecked = true
                    viewModelScope.launch(Dispatchers.IO) {
                        subscriptionManager.refreshStaleSubscriptionsIfOnline(subs)
                    }
                }
            }
        }
        viewModelScope.launch {
            repository.whitelistedDomains.collect { list ->
                val permanent = list.filterNot { it.isTemporary }.map { it.domain }.toSet()
                val temporary = list.filter { it.isTemporary }.map { it.domain }.toSet()
                adBlockEngine.updateWhitelist(permanent, temporary)
                _uiState.update { it.copy(whitelistedDomains = list) }
            }
        }
        viewModelScope.launch {
            repository.homepageConfig.collect { cfg ->
                _uiState.update { it.copy(homepageConfig = cfg) }
            }
        }
        viewModelScope.launch {
            repository.shortcuts.collect { items ->
                _uiState.update { it.copy(shortcuts = items) }
            }
        }
        viewModelScope.launch {
            repository.markedAds.collect { items ->
                _uiState.update { it.copy(markedAds = items) }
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
                adBlockEngine.updateCustomRules(rules)
                _uiState.update {
                    it.copy(
                        adBlockRules = rules,
                        privacyStats = adBlockEngine.snapshotStats()
                    )
                }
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
        attachContextMenuHandlers(tab.id, wv)

        webViews[tab.id] = wv
        if (!tab.isHome) {
            wv.loadUrl(tab.url)
        }
        return wv
    }

    fun updateWebViewOffsetInRoot(offsetX: Float, offsetY: Float) {
        webViewWindowOffsetX = offsetX
        webViewWindowOffsetY = offsetY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachContextMenuHandlers(tabId: String, wv: WebView) {
        // Track last touch point without intercepting scrolling, zooming, or clicks
        wv.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                lastTouchCoords[tabId] = floatArrayOf(event.x, event.y)
            }
            false
        }

        wv.setOnLongClickListener { view ->
            val webView = view as? WebView ?: return@setOnLongClickListener false
            if (_uiState.value.isElementPickerActive) return@setOnLongClickListener false

            val hit = webView.hitTestResult
            val coords = lastTouchCoords[tabId] ?: floatArrayOf(webView.width / 2f, webView.height / 2f)
            val viewX = coords[0]
            val viewY = coords[1]
            val overlayX = viewX + webViewWindowOffsetX
            val overlayY = viewY + webViewWindowOffsetY
            val pageUrl = webView.url ?: _uiState.value.tabs.firstOrNull { it.id == tabId }?.url ?: ""
            val pageTitle = webView.title ?: _uiState.value.tabs.firstOrNull { it.id == tabId }?.displayTitle ?: ""

            when (hit.type) {
                WebView.HitTestResult.EDIT_TEXT_TYPE -> false

                WebView.HitTestResult.SRC_ANCHOR_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    resolveHrefAndOpenContextMenu(
                        webView = webView,
                        hitType = hit.type,
                        fallbackExtra = hit.extra,
                        viewX = viewX,
                        viewY = viewY,
                        overlayX = overlayX,
                        overlayY = overlayY,
                        pageUrl = pageUrl,
                        pageTitle = pageTitle
                    )
                    true
                }

                WebView.HitTestResult.IMAGE_TYPE -> {
                    val imgUrl = hit.extra?.takeIf { it.isNotBlank() } ?: return@setOnLongClickListener false
                    enrichAndShowContextMenu(
                        webView = webView,
                        baseTarget = ContextMenuTarget(
                            type = ContextMenuType.IMAGE,
                            touchX = overlayX,
                            touchY = overlayY,
                            pageUrl = pageUrl,
                            pageTitle = pageTitle,
                            imageUrl = imgUrl,
                            mimeType = ContextMenuHelpers.inferMimeTypeFromUrl(imgUrl),
                            isMarkedAsAd = isUrlOrDomainMarkedAsAd(imgUrl)
                        ),
                        viewX = viewX,
                        viewY = viewY
                    )
                    true
                }

                WebView.HitTestResult.UNKNOWN_TYPE -> {
                    inspectUnknownLongPress(
                        webView = webView,
                        viewX = viewX,
                        viewY = viewY,
                        overlayX = overlayX,
                        overlayY = overlayY,
                        pageUrl = pageUrl,
                        pageTitle = pageTitle
                    )
                    // Allow native Android text selection handles to function undisturbed
                    false
                }

                else -> false
            }
        }
    }

    private fun resolveHrefAndOpenContextMenu(
        webView: WebView,
        hitType: Int,
        fallbackExtra: String?,
        viewX: Float,
        viewY: Float,
        overlayX: Float,
        overlayY: Float,
        pageUrl: String,
        pageTitle: String
    ) {
        val msg = Message.obtain(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(m: Message) {
                val bundle = m.data
                val hrefUrl = bundle?.getString("url")?.takeIf { it.isNotBlank() } ?: fallbackExtra
                val srcUrl = bundle?.getString("src")?.takeIf { it.isNotBlank() }
                val titleAttr = bundle?.getString("title")?.takeIf { it.isNotBlank() }

                val finalLinkUrl = hrefUrl ?: if (hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE) fallbackExtra else null
                val finalImageUrl = srcUrl ?: if (hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) fallbackExtra else null

                val targetUrl = finalLinkUrl ?: finalImageUrl ?: return
                val baseTarget = ContextMenuTarget(
                    type = if (!finalLinkUrl.isNullOrBlank()) ContextMenuType.LINK else ContextMenuType.IMAGE,
                    touchX = overlayX,
                    touchY = overlayY,
                    pageUrl = pageUrl,
                    pageTitle = pageTitle,
                    linkUrl = finalLinkUrl,
                    linkText = titleAttr,
                    imageUrl = finalImageUrl,
                    mimeType = ContextMenuHelpers.inferMimeTypeFromUrl(targetUrl),
                    isMarkedAsAd = isUrlOrDomainMarkedAsAd(targetUrl)
                )
                enrichAndShowContextMenu(webView, baseTarget, viewX, viewY)
            }
        })
        webView.requestFocusNodeHref(msg)
    }

    private fun enrichAndShowContextMenu(
        webView: WebView,
        baseTarget: ContextMenuTarget,
        viewX: Float,
        viewY: Float
    ) {
        val dpr = webView.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val cssX = (viewX / dpr).toInt()
        val cssY = (viewY / dpr).toInt()
        val js = """
            (function(){
                var el = document.elementFromPoint($cssX, $cssY);
                var linkEl = el && el.closest ? el.closest('a') : null;
                var imgEl = (el && el.tagName && el.tagName.toLowerCase() === 'img') ? el : (el && el.querySelector ? el.querySelector('img') : null);
                var sel = '';
                try { sel = (window.getSelection() || '').toString().trim(); } catch(e){}
                return JSON.stringify({
                    linkText: linkEl ? (linkEl.innerText || linkEl.getAttribute('aria-label') || linkEl.title || '').trim().slice(0, 140) : '',
                    linkHref: linkEl ? (linkEl.href || '') : '',
                    imageAlt: imgEl ? (imgEl.alt || imgEl.title || '').trim().slice(0, 140) : '',
                    imageSrc: imgEl ? (imgEl.currentSrc || imgEl.src || '') : '',
                    selectedText: sel.slice(0, 500)
                });
            })();
        """.trimIndent()

        vendor.executeScript(webView, js) { raw ->
            val updated = try {
                val jsonStr = JSONArray("[$raw]").getString(0)
                val obj = JSONObject(jsonStr)
                val linkText = obj.optString("linkText").takeIf { it.isNotBlank() } ?: baseTarget.linkText
                val linkUrl = baseTarget.linkUrl ?: obj.optString("linkHref").takeIf { it.isNotBlank() }
                val imageAlt = obj.optString("imageAlt").takeIf { it.isNotBlank() } ?: baseTarget.imageAlt
                val imageUrl = baseTarget.imageUrl ?: obj.optString("imageSrc").takeIf { it.isNotBlank() }
                val selectedText = obj.optString("selectedText").takeIf { it.isNotBlank() }
                val primaryUrl = linkUrl ?: imageUrl ?: baseTarget.pageUrl
                baseTarget.copy(
                    linkUrl = linkUrl,
                    linkText = linkText,
                    imageUrl = imageUrl,
                    imageAlt = imageAlt,
                    selectedText = selectedText,
                    mimeType = baseTarget.mimeType ?: ContextMenuHelpers.inferMimeTypeFromUrl(primaryUrl),
                    isMarkedAsAd = isUrlOrDomainMarkedAsAd(primaryUrl)
                )
            } catch (_: Exception) {
                baseTarget
            }
            mainHandler.post {
                _uiState.update { it.copy(contextMenuTarget = updated, isFloatingMenuOpen = false) }
            }
        }
    }

    private fun inspectUnknownLongPress(
        webView: WebView,
        viewX: Float,
        viewY: Float,
        overlayX: Float,
        overlayY: Float,
        pageUrl: String,
        pageTitle: String
    ) {
        val dpr = webView.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val cssX = (viewX / dpr).toInt()
        val cssY = (viewY / dpr).toInt()
        val js = """
            (function(){
                var el = document.elementFromPoint($cssX, $cssY);
                var sel = '';
                try { sel = (window.getSelection() || '').toString().trim(); } catch(e){}
                var tag = el && el.tagName ? el.tagName.toLowerCase() : '';
                var interactive = el && el.closest ? !!el.closest('input, textarea, select, button, video, audio, [contenteditable="true"], a, img') : false;
                var directText = '';
                if (el && el.childNodes) {
                    for (var i = 0; i < el.childNodes.length; i++) {
                        if (el.childNodes[i].nodeType === 3) {
                            directText += el.childNodes[i].nodeValue.trim();
                        }
                    }
                }
                return JSON.stringify({
                    selectedText: sel.slice(0, 600),
                    tag: tag,
                    interactive: interactive,
                    hasDirectText: directText.length > 0
                });
            })();
        """.trimIndent()

        vendor.executeScript(webView, js) { raw ->
            try {
                val jsonStr = JSONArray("[$raw]").getString(0)
                val obj = JSONObject(jsonStr)
                val sel = obj.optString("selectedText").trim()
                val tag = obj.optString("tag")
                val interactive = obj.optBoolean("interactive", false)
                val hasDirectText = obj.optBoolean("hasDirectText", false)

                val menuTarget = when {
                    sel.isNotEmpty() -> ContextMenuTarget(
                        type = ContextMenuType.TEXT,
                        touchX = overlayX,
                        touchY = overlayY,
                        pageUrl = pageUrl,
                        pageTitle = pageTitle,
                        selectedText = sel
                    )
                    !interactive && !hasDirectText && tag != "svg" && tag != "canvas" -> ContextMenuTarget(
                        type = ContextMenuType.EMPTY_PAGE,
                        touchX = overlayX,
                        touchY = overlayY,
                        pageUrl = pageUrl,
                        pageTitle = pageTitle,
                        isMarkedAsAd = isUrlOrDomainMarkedAsAd(pageUrl)
                    )
                    else -> null
                }

                if (menuTarget != null) {
                    mainHandler.post {
                        _uiState.update { it.copy(contextMenuTarget = menuTarget, isFloatingMenuOpen = false) }
                    }
                }
            } catch (_: Exception) {
                // Keep native gesture untouched on parse failures
            }
        }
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
                val siteBlocking = !(tab?.blockingDisabledForSite ?: false)
                val pageHost = UrlUtils.extractHost(tab?.url ?: reqUrl)
                val decision = adBlockEngine.evaluateRequest(
                    requestUrl = reqUrl,
                    pageHost = pageHost,
                    blockingEnabledForTab = siteBlocking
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
                val snapshot = if (decision.shouldBlock) adBlockEngine.snapshotStats() else null
                if (decision.shouldBlock && pendingStatsFlushCount.incrementAndGet() >= 5) {
                    pendingStatsFlushCount.set(0)
                    snapshot?.let { snap ->
                        viewModelScope.launch(Dispatchers.IO) { repository.savePrivacyStats(snap) }
                    }
                }
                _uiState.update { state ->
                    val nextLog = (listOf(logEntry) + state.networkLog).take(120)
                    val nextTabs = if (decision.shouldBlock) {
                        state.tabs.map { if (it.id == tabId) it.copy(blockedCount = it.blockedCount + 1) else it }
                    } else state.tabs
                    state.copy(
                        networkLog = nextLog,
                        tabs = nextTabs,
                        totalBlockedRequests = state.totalBlockedRequests + if (decision.shouldBlock) 1 else 0,
                        privacyStats = snapshot ?: state.privacyStats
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
                // Inject cosmetic CSS rules via the modular AdBlockEngine (respects whitelist & exceptions)
                if (view != null && _uiState.value.adBlockConfig.masterEnabled && tab?.blockingDisabledForSite != true) {
                    val host = UrlUtils.extractHost(safeUrl)
                    adBlockEngine.buildCssHidingScript(host, blockingEnabledForTab = true)?.let { cssScript ->
                        vendor.executeScript(view, cssScript)
                    }
                }
                // Apply non-destructive dashed amber outlines to user-marked ads (separate from ad blocker)
                if (view != null) {
                    injectMarkedAdIndicators(view)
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
        _uiState.update {
            it.copy(
                statusMessage = null,
                statusActionLabel = null,
                statusActionTabId = null
            )
        }
    }

    fun showStatus(message: String, actionLabel: String? = null, actionTabId: String? = null) {
        _uiState.update {
            it.copy(
                statusMessage = message,
                statusActionLabel = actionLabel,
                statusActionTabId = actionTabId
            )
        }
    }

    // ---------------- Background Tabs, Context Menu & Marked Ads ----------------

    fun openUrlInBackgroundTab(url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val now = System.currentTimeMillis()
        if (ContextMenuHelpers.shouldPreventDuplicateBackgroundTab(
                lastUrl = lastBackgroundTabUrl,
                lastTimestampMs = lastBackgroundTabTimeMs,
                newUrl = cleanUrl,
                nowMs = now
            )
        ) {
            showStatus("Link already queued in background tab")
            return
        }
        lastBackgroundTabUrl = cleanUrl
        lastBackgroundTabTimeMs = now

        val settings = _uiState.value.settings
        val currentIsPrivate = _uiState.value.activeTab?.isPrivate == true
        val newTab = BrowserTab(
            url = cleanUrl,
            title = UrlUtils.extractHost(cleanUrl).ifBlank { "New Tab" },
            isPrivate = currentIsPrivate,
            isDesktopMode = settings.defaultDesktopMode,
            showImages = settings.showImagesDefault,
            zoomPercent = settings.defaultZoomPercent,
            isLoading = true
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + newTab,
                backgroundTabPulseCount = it.backgroundTabPulseCount + 1
            )
        }
        // Pre-warm WebView in background so the page loads without switching tabs
        getOrCreateWebView(getApplication(), newTab)
        persistTabs()
        showStatus("Opened in background tab", actionLabel = "Switch", actionTabId = newTab.id)
    }

    fun dismissContextMenu() {
        _uiState.update { it.copy(contextMenuTarget = null) }
    }

    fun dismissElementInfo() {
        _uiState.update { it.copy(elementInfoDialog = null) }
    }

    fun handleContextMenuAction(actionId: ContextMenuActionId, activity: Activity) {
        val target = _uiState.value.contextMenuTarget ?: return
        val activeTab = _uiState.value.activeTab
        val activeWv = activeTab?.let { webViews[it.id] }

        when (actionId) {
            ContextMenuActionId.MORE_OPTIONS -> {
                _uiState.update { it.copy(contextMenuTarget = target.copy(showMoreOptions = true)) }
                return
            }
            ContextMenuActionId.BACK_TO_MAIN_MENU -> {
                _uiState.update { it.copy(contextMenuTarget = target.copy(showMoreOptions = false)) }
                return
            }
            else -> dismissContextMenu()
        }

        when (actionId) {
            ContextMenuActionId.OPEN_IN_BACKGROUND -> {
                target.linkUrl?.let { openUrlInBackgroundTab(it) }
            }
            ContextMenuActionId.OPEN_IN_NEW_TAB -> {
                val url = target.linkUrl ?: target.imageUrl ?: return
                createNewTab(url = url, isPrivate = activeTab?.isPrivate == true)
            }
            ContextMenuActionId.PAGE_INFO -> {
                val url = target.linkUrl ?: target.pageUrl
                val title = if (target.type == ContextMenuType.LINK) "Link & Page Information" else "Page Information"
                _uiState.update {
                    it.copy(
                        elementInfoDialog = ElementInfoDialogState(
                            title = title,
                            url = url,
                            elementType = if (target.type == ContextMenuType.LINK) "Hyperlink (<a>)" else "Webpage",
                            secondaryLabel = if (target.type == ContextMenuType.LINK) "Link Text" else "Page Title",
                            secondaryValue = (if (target.type == ContextMenuType.LINK) target.linkText else target.pageTitle)
                                ?.takeIf { s -> s.isNotBlank() },
                            mimeType = target.mimeType ?: ContextMenuHelpers.inferMimeTypeFromUrl(url),
                            isSecure = url.startsWith("https://", ignoreCase = true),
                            isMarkedAsAd = isUrlOrDomainMarkedAsAd(url)
                        )
                    )
                }
            }
            ContextMenuActionId.MARK_AS_AD -> {
                val url = target.linkUrl ?: target.imageUrl ?: target.pageUrl
                val isImg = target.type == ContextMenuType.IMAGE && target.linkUrl.isNullOrBlank()
                markAsAdvertisement(url, target.linkText ?: target.imageAlt, isImg)
            }
            ContextMenuActionId.UNMARK_AS_AD -> {
                val url = target.linkUrl ?: target.imageUrl ?: target.pageUrl
                unmarkAdvertisementByUrl(url)
            }
            ContextMenuActionId.SELECT_TEXT -> {
                if (activeWv != null) {
                    val escapedHref = JSONObject.quote(target.linkUrl ?: "")
                    val js = """
                        (function(){
                            var href = $escapedHref;
                            var links = document.getElementsByTagName('a');
                            for (var i = 0; i < links.length; i++) {
                                if (links[i].href === href) {
                                    var range = document.createRange();
                                    range.selectNodeContents(links[i]);
                                    var sel = window.getSelection();
                                    sel.removeAllRanges();
                                    sel.addRange(range);
                                    return sel.toString();
                                }
                            }
                            return '';
                        })();
                    """.trimIndent()
                    vendor.executeScript(activeWv, js) { raw ->
                        val selected = try { JSONArray("[$raw]").getString(0) } catch (_: Exception) { "" }
                        if (selected.isNotBlank()) {
                            copyToClipboard("Selected text", selected)
                            showStatus("Text selected & copied")
                        } else {
                            showStatus("Long-press plain text to use selection handles")
                        }
                    }
                }
            }
            ContextMenuActionId.COPY_LINK -> {
                val url = target.linkUrl ?: return
                copyToClipboard("Link URL", url)
                showStatus("Link copied to clipboard")
            }
            ContextMenuActionId.SHARE_LINK -> {
                val url = target.linkUrl ?: return
                shareText(activity, target.linkText ?: "Share link", url)
            }
            ContextMenuActionId.DOWNLOAD_LINK -> {
                val url = target.linkUrl ?: return
                downloadCoordinator.startDownload(
                    url = url,
                    contentDisposition = null,
                    mimeType = target.mimeType,
                    userAgent = activeWv?.settings?.userAgentString
                ) { msg -> showStatus(msg) }
            }
            ContextMenuActionId.BOOKMARK_LINK -> {
                val url = target.linkUrl ?: return
                val title = target.linkText?.takeIf { it.isNotBlank() } ?: UrlUtils.extractHost(url)
                addOrUpdateBookmark(BookmarkEntity(title = title, url = url, folder = "Links"))
                showStatus("Bookmarked $title")
            }
            ContextMenuActionId.ADD_LINK_TO_SHORTCUTS -> {
                val url = target.linkUrl ?: return
                val title = target.linkText?.takeIf { it.isNotBlank() } ?: UrlUtils.extractHost(url)
                val nextOrder = (_uiState.value.shortcuts.maxOfOrNull { it.sortOrder } ?: -1) + 1
                upsertShortcut(
                    HomepageShortcutEntity(
                        title = title.take(24),
                        url = url,
                        faviconUrl = HomepageDefaults.faviconFor(url),
                        sortOrder = nextOrder
                    )
                )
                showStatus("Added to Homepage shortcuts")
            }
            ContextMenuActionId.MANAGE_MARKED_ADS -> {
                openSheet(ActiveSheet.MARKED_ADS)
            }

            // Image actions
            ContextMenuActionId.OPEN_IMAGE_NEW_TAB -> {
                target.imageUrl?.let { createNewTab(url = it, isPrivate = activeTab?.isPrivate == true) }
            }
            ContextMenuActionId.OPEN_IMAGE -> {
                val imgUrl = target.imageUrl ?: return
                activeTab?.let { navigateTabToUrl(it.id, imgUrl) }
            }
            ContextMenuActionId.DOWNLOAD_IMAGE,
            ContextMenuActionId.SAVE_IMAGE -> {
                val imgUrl = target.imageUrl ?: return
                downloadCoordinator.startDownload(
                    url = imgUrl,
                    contentDisposition = null,
                    mimeType = target.mimeType ?: "image/jpeg",
                    userAgent = activeWv?.settings?.userAgentString
                ) { msg -> showStatus(msg) }
            }
            ContextMenuActionId.COPY_IMAGE_URL -> {
                target.imageUrl?.let {
                    copyToClipboard("Image URL", it)
                    showStatus("Image URL copied")
                }
            }
            ContextMenuActionId.SHARE_IMAGE -> {
                target.imageUrl?.let { shareText(activity, target.imageAlt ?: "Share image", it) }
            }
            ContextMenuActionId.IMAGE_INFO -> {
                val imgUrl = target.imageUrl ?: return
                _uiState.update {
                    it.copy(
                        elementInfoDialog = ElementInfoDialogState(
                            title = "Image Information",
                            url = imgUrl,
                            elementType = "Image (<img>)",
                            secondaryLabel = "Alt Text",
                            secondaryValue = target.imageAlt?.takeIf { s -> s.isNotBlank() },
                            mimeType = target.mimeType ?: ContextMenuHelpers.inferMimeTypeFromUrl(imgUrl),
                            isSecure = imgUrl.startsWith("https://", ignoreCase = true),
                            isMarkedAsAd = isUrlOrDomainMarkedAsAd(imgUrl)
                        )
                    )
                }
            }

            // Text actions
            ContextMenuActionId.COPY_TEXT -> {
                val txt = target.selectedText?.takeIf { it.isNotBlank() } ?: return
                copyToClipboard("Selected text", txt)
                showStatus("Copied selection")
            }
            ContextMenuActionId.SELECT_ALL_TEXT -> {
                if (activeWv != null) {
                    vendor.executeScript(
                        activeWv,
                        "(function(){ try{ document.execCommand('selectAll', false, null); } catch(e){ var r = document.createRange(); r.selectNodeContents(document.body); var s = window.getSelection(); s.removeAllRanges(); s.addRange(r); } })();"
                    )
                    showStatus("All page text selected")
                }
            }
            ContextMenuActionId.SEARCH_SELECTED_TEXT,
            ContextMenuActionId.WEB_SEARCH_TEXT -> {
                val query = target.selectedText?.trim()?.takeIf { it.isNotBlank() } ?: return
                val searchUrl = UrlUtils.normalizeInput(query, _uiState.value.settings.searchEngine, _uiState.value.settings.httpsFirst)
                createNewTab(url = searchUrl, isPrivate = activeTab?.isPrivate == true)
            }
            ContextMenuActionId.TRANSLATE_SELECTED_TEXT -> {
                val txt = target.selectedText?.trim()?.takeIf { it.isNotBlank() } ?: return
                val encoded = URLEncoder.encode(txt.take(500), "UTF-8")
                createNewTab(
                    url = "https://translate.google.com/?sl=auto&tl=en&text=$encoded&op=translate",
                    isPrivate = activeTab?.isPrivate == true
                )
            }
            ContextMenuActionId.SHARE_SELECTED_TEXT -> {
                val txt = target.selectedText?.takeIf { it.isNotBlank() } ?: return
                shareText(activity, "Shared text from Growzer", txt)
            }

            // Empty page actions
            ContextMenuActionId.RELOAD_PAGE -> activeWv?.let { vendor.reload(it) }
            ContextMenuActionId.GO_BACK -> goBack()
            ContextMenuActionId.GO_FORWARD -> goForward()
            ContextMenuActionId.ADD_PAGE_BOOKMARK -> toggleCurrentBookmark()
            ContextMenuActionId.SHARE_PAGE -> shareText(activity, target.pageTitle.ifBlank { "Growzer" }, target.pageUrl)
            ContextMenuActionId.TOGGLE_DESKTOP_SITE -> executeMenuAction(MenuActionIds.DESKTOP_MODE, activity)

            ContextMenuActionId.MORE_OPTIONS,
            ContextMenuActionId.BACK_TO_MAIN_MENU -> Unit
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun shareText(activity: Activity, subject: String, text: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, text)
            }
            activity.startActivity(Intent.createChooser(intent, "Share via"))
        } catch (_: Exception) {
            showStatus("No app available to share")
        }
    }

    private fun isUrlOrDomainMarkedAsAd(url: String): Boolean {
        val host = UrlUtils.extractHost(url)
        return _uiState.value.markedAds.any { ad ->
            ad.url.equals(url, ignoreCase = true) ||
                (host.isNotBlank() && ad.domain.equals(host, ignoreCase = true))
        }
    }

    fun markAsAdvertisement(url: String, label: String?, isImage: Boolean) {
        val host = UrlUtils.extractHost(url)
        val note = label?.trim()?.take(80) ?: ""
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertMarkedAd(
                MarkedAdEntity(
                    url = url,
                    domain = host,
                    label = note,
                    elementType = if (isImage) "IMAGE" else "LINK"
                )
            )
            mainHandler.post {
                webViews.values.forEach { injectMarkedAdIndicators(it) }
                showStatus("Marked as advertisement (visual indicator only)")
            }
        }
    }

    private fun unmarkAdvertisementByUrl(url: String) {
        val host = UrlUtils.extractHost(url)
        val matches = _uiState.value.markedAds.filter {
            it.url.equals(url, ignoreCase = true) ||
                (host.isNotBlank() && it.domain.equals(host, ignoreCase = true))
        }
        viewModelScope.launch(Dispatchers.IO) {
            matches.forEach { repository.deleteMarkedAdById(it.id) }
            mainHandler.post {
                webViews.values.forEach { injectMarkedAdIndicators(it) }
                showStatus("Removed advertisement mark")
            }
        }
    }

    fun removeMarkedAd(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteMarkedAdById(id)
            mainHandler.post {
                webViews.values.forEach { injectMarkedAdIndicators(it) }
            }
        }
    }

    fun clearMarkedAds() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearMarkedAds()
            mainHandler.post {
                webViews.values.forEach { injectMarkedAdIndicators(it) }
                showStatus("Cleared all marked advertisements")
            }
        }
    }

    /**
     * Non-destructive visual indicator for user-marked advertisement links/images.
     * Never hides, blocks, or deletes webpage content automatically.
     */
    private fun injectMarkedAdIndicators(webView: WebView) {
        val marked = _uiState.value.markedAds
        val urlsJson = JSONArray().apply { marked.forEach { put(it.url) } }.toString()
        val domainsJson = JSONArray().apply {
            marked.mapNotNull { it.domain.takeIf(String::isNotBlank) }.distinct().forEach { put(it) }
        }.toString()
        val script = """
            (function(){
                var styleId = 'growzer-marked-ad-style';
                var existing = document.getElementById(styleId);
                if (!existing) {
                    existing = document.createElement('style');
                    existing.id = styleId;
                    existing.textContent = '[data-growzer-marked-ad="true"] { outline: 1.5px dashed #E7B46C !important; outline-offset: 2px !important; }';
                    (document.head || document.documentElement).appendChild(existing);
                }
                var urls = new Set($urlsJson);
                var domains = $domainsJson;
                var els = document.querySelectorAll('a[href], img[src]');
                for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    var val = el.href || el.currentSrc || el.src || '';
                    var matched = urls.has(val);
                    if (!matched && val) {
                        for (var d = 0; d < domains.length; d++) {
                            if (val.indexOf(domains[d]) !== -1) { matched = true; break; }
                        }
                    }
                    if (matched) {
                        el.setAttribute('data-growzer-marked-ad', 'true');
                    } else {
                        el.removeAttribute('data-growzer-marked-ad');
                    }
                }
            })();
        """.trimIndent()
        vendor.executeScript(webView, script)
    }

    // ---------------- Homepage Customization & Shortcuts ----------------

    fun updateHomepageConfig(transform: (HomepageConfig) -> HomepageConfig) {
        viewModelScope.launch { repository.updateHomepageConfig(transform) }
    }

    fun saveWallpaperFromUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val dir = File(app.filesDir, "wallpapers").apply { mkdirs() }
                // Clean old wallpapers so storage stays tidy and Coil always reloads fresh file
                dir.listFiles()?.forEach { it.delete() }
                val dest = File(dir, "homepage_wallpaper_${System.currentTimeMillis()}.jpg")
                app.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Could not open selected image")
                repository.updateHomepageConfig { it.copy(customWallpaperPath = dest.absolutePath) }
                showStatus("Homepage wallpaper updated")
            } catch (_: Exception) {
                showStatus("Could not load selected wallpaper")
            }
        }
    }

    fun removeWallpaper() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            File(app.filesDir, "wallpapers").listFiles()?.forEach { it.delete() }
            repository.updateHomepageConfig { it.copy(customWallpaperPath = null) }
            showStatus("Wallpaper removed")
        }
    }

    fun resetHomepageDefaults() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            File(app.filesDir, "wallpapers").listFiles()?.forEach { it.delete() }
            repository.updateHomepageConfig { HomepageConfig() }
            repository.resetShortcutsToDefault()
            showStatus("Homepage reset to defaults")
        }
    }

    fun upsertShortcut(shortcut: HomepageShortcutEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val normalizedUrl = if (shortcut.url.startsWith("http://", true) || shortcut.url.startsWith("https://", true)) {
                shortcut.url
            } else {
                "https://${shortcut.url.trim()}"
            }
            val order = if (shortcut.id == 0L && shortcut.sortOrder == 0 && _uiState.value.shortcuts.isNotEmpty()) {
                (_uiState.value.shortcuts.maxOfOrNull { it.sortOrder } ?: -1) + 1
            } else shortcut.sortOrder
            repository.upsertShortcut(
                shortcut.copy(
                    title = shortcut.title.trim().ifBlank { UrlUtils.extractHost(normalizedUrl) },
                    url = normalizedUrl,
                    faviconUrl = shortcut.faviconUrl ?: HomepageDefaults.faviconFor(normalizedUrl),
                    sortOrder = order
                )
            )
        }
    }

    fun deleteShortcut(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteShortcut(id)
        }
    }

    fun reorderShortcuts(fromIndex: Int, toIndex: Int) {
        val current = _uiState.value.shortcuts
        val reordered = HomepageDefaults.reorderShortcuts(current, fromIndex, toIndex)
        if (reordered === current) return
        _uiState.update { it.copy(shortcuts = reordered) }
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateShortcutsOrder(reordered)
        }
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
                toggleCurrentSiteAdBlocking(temporary = false)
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
        val check = FilterRuleParser.validateCustomRule(clean)
        if (!check.isValid && ruleType != AdBlockRuleEntity.TYPE_CSS_SELECTOR) {
            showStatus(check.errorMessage ?: "Invalid filter rule")
            return
        }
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

    // ---------------- Private DNS, Ad Blocking & Unified Privacy Controls ----------------

    fun updateDnsConfig(transform: (DnsConfig) -> DnsConfig) {
        viewModelScope.launch {
            val next = transform(_uiState.value.dnsConfig)
            val validation = DnsValidator.validateConfig(next)
            if (!validation.isValid && next.enabled) {
                showStatus(validation.errorMessage ?: "Invalid DNS configuration")
                return@launch
            }
            repository.updateDnsConfig { next }
        }
    }

    fun testDnsConnection() {
        if (_uiState.value.isTestingDns) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingDns = true, dnsTestResult = null) }
            val result = dnsManager.testConnection("example.com")
            _uiState.update { it.copy(isTestingDns = false, dnsTestResult = result) }
            refreshDnsDiagnostics()
        }
    }

    fun refreshDnsDiagnostics() {
        val snapshot = dnsManager.buildDiagnostics(
            webViewCoverage = webViewDnsBridge.currentCoverageState(),
            proxyStats = localDnsProxy.snapshot(),
            downloadManagerCovered = true,
            filterUpdatesCovered = true
        )
        _uiState.update { it.copy(dnsDiagnostics = snapshot) }
    }

    fun toggleDnsFilterCategory(category: DnsFilterCategory, enabled: Boolean) {
        updateDnsConfig { current ->
            val next = if (enabled) current.dnsFilterCategories + category else current.dnsFilterCategories - category
            current.copy(dnsFilterCategories = next)
        }
    }

    fun addDnsCustomBlockedDomain(rawDomain: String) {
        val check = DnsValidator.validateDomainEntry(rawDomain)
        if (!check.isValid) {
            showStatus(check.errorMessage ?: "Invalid domain")
            return
        }
        val clean = rawDomain.trim().lowercase()
            .removePrefix("https://").removePrefix("http://")
            .substringBefore('/').removePrefix("www.")
        updateDnsConfig { current ->
            current.copy(
                dnsCustomBlockedDomains = current.dnsCustomBlockedDomains + clean,
                dnsFilterCategories = current.dnsFilterCategories + DnsFilterCategory.CUSTOM_DOMAINS
            )
        }
        showStatus("Added DNS block: $clean")
    }

    fun removeDnsCustomBlockedDomain(domain: String) {
        updateDnsConfig { current ->
            current.copy(dnsCustomBlockedDomains = current.dnsCustomBlockedDomains - domain)
        }
    }

    fun clearDnsCache() {
        dnsManager.clearCache()
        refreshDnsDiagnostics()
        showStatus("DNS cache cleared")
    }

    fun resetDnsConfig() {
        dnsManager.clearCache()
        localDnsFilter.resetCounters()
        localDnsProxy.resetCounters()
        webViewDnsBridge.clear()
        viewModelScope.launch {
            repository.updateDnsConfig { DnsConfig() }
            _uiState.update { it.copy(dnsTestResult = null) }
            refreshDnsDiagnostics()
            showStatus("Private DNS reset to defaults")
        }
    }

    fun updateAdBlockConfig(transform: (AdBlockConfig) -> AdBlockConfig) {
        viewModelScope.launch {
            repository.updateAdBlockConfig { current ->
                transform(current).copy(activePreset = PrivacyPreset.CUSTOM)
            }
        }
    }

    fun toggleFilterCategory(category: FilterCategory, enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAdBlockConfig { current ->
                val nextCats = if (enabled) current.enabledCategories + category else current.enabledCategories - category
                current.copy(enabledCategories = nextCats, activePreset = PrivacyPreset.CUSTOM)
            }
        }
    }

    fun applyPrivacyPreset(preset: PrivacyPreset) {
        viewModelScope.launch {
            when (preset) {
                PrivacyPreset.DNS_ONLY -> {
                    repository.updateDnsConfig {
                        it.copy(enabled = true, mode = DnsMode.PROVIDER, protocol = DnsProtocol.DOH)
                    }
                    repository.updateAdBlockConfig {
                        it.copy(masterEnabled = false, activePreset = preset)
                    }
                }
                PrivacyPreset.ADBLOCK_ONLY -> {
                    repository.updateDnsConfig { it.copy(enabled = false) }
                    repository.updateAdBlockConfig {
                        it.copy(
                            masterEnabled = true,
                            trackingProtectionEnabled = true,
                            annoyanceBlockingEnabled = true,
                            enabledCategories = FilterCategory.allEnabled(),
                            activePreset = preset
                        )
                    }
                }
                PrivacyPreset.DNS_AND_ADBLOCK -> {
                    repository.updateDnsConfig {
                        it.copy(enabled = true, mode = DnsMode.PROVIDER, protocol = DnsProtocol.DOH)
                    }
                    repository.updateAdBlockConfig {
                        it.copy(
                            masterEnabled = true,
                            trackingProtectionEnabled = true,
                            annoyanceBlockingEnabled = false,
                            enabledCategories = setOf(
                                FilterCategory.GENERAL_ADS,
                                FilterCategory.MOBILE_ADS,
                                FilterCategory.TRACKING,
                                FilterCategory.ANALYTICS,
                                FilterCategory.MALICIOUS,
                                FilterCategory.CUSTOM_LISTS
                            ),
                            activePreset = preset
                        )
                    }
                }
                PrivacyPreset.TRACKING_ONLY -> {
                    repository.updateAdBlockConfig {
                        it.copy(
                            masterEnabled = true,
                            trackingProtectionEnabled = true,
                            annoyanceBlockingEnabled = false,
                            enabledCategories = setOf(
                                FilterCategory.TRACKING,
                                FilterCategory.ANALYTICS,
                                FilterCategory.SOCIAL,
                                FilterCategory.MALICIOUS
                            ),
                            activePreset = preset
                        )
                    }
                }
                PrivacyPreset.ALL_PROTECTIONS -> {
                    repository.updateDnsConfig {
                        it.copy(
                            enabled = true,
                            mode = DnsMode.PROVIDER,
                            protocol = DnsProtocol.DOH,
                            fallbackPolicy = DnsFallbackPolicy.STRICT
                        )
                    }
                    repository.updateAdBlockConfig {
                        it.copy(
                            masterEnabled = true,
                            trackingProtectionEnabled = true,
                            annoyanceBlockingEnabled = true,
                            enabledCategories = FilterCategory.allEnabled(),
                            activePreset = preset
                        )
                    }
                }
                PrivacyPreset.CUSTOM -> {
                    repository.updateAdBlockConfig { it.copy(activePreset = PrivacyPreset.CUSTOM) }
                }
            }
            showStatus("Applied preset: ${preset.label}")
        }
    }

    fun toggleCurrentSiteAdBlocking(temporary: Boolean = false) {
        val activeTab = _uiState.value.activeTab ?: return
        val host = activeTab.domain
        if (host.isBlank() || host == "growzer://home") {
            showStatus("Open a website to change its protection status")
            return
        }
        val cleanHost = host.lowercase().removePrefix("www.")
        val currentlyWhitelisted = adBlockEngine.isSiteWhitelisted(cleanHost) || activeTab.blockingDisabledForSite
        val nextEnabled = currentlyWhitelisted

        updateTab(activeTab.id) { it.copy(blockingDisabledForSite = !nextEnabled) }
        viewModelScope.launch(Dispatchers.IO) {
            if (nextEnabled) {
                repository.removeWhitelistedDomain(cleanHost)
                repository.upsertSitePolicy(SitePolicyEntity(host = host, blockingEnabled = true))
            } else {
                repository.upsertWhitelistedDomain(cleanHost, isTemporary = temporary, note = "Paused from browser menu")
                repository.upsertSitePolicy(SitePolicyEntity(host = host, blockingEnabled = false))
            }
        }
        webViews[activeTab.id]?.let { vendor.reload(it) }
        showStatus(
            if (nextEnabled) "Ad blocking enabled for $cleanHost"
            else if (temporary) "Temporarily paused ad blocking on $cleanHost"
            else "Whitelisted $cleanHost"
        )
    }

    fun addWhitelistedDomain(rawDomain: String, isTemporary: Boolean, note: String = "") {
        val clean = rawDomain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("www.")
        if (clean.isBlank() || !clean.contains('.')) {
            showStatus("Enter a valid domain (e.g. example.com)")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertWhitelistedDomain(clean, isTemporary, note)
            showStatus("Added $clean to whitelist")
        }
    }

    fun removeWhitelistedDomain(domain: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.removeWhitelistedDomain(domain)
            showStatus("Removed $domain from whitelist")
        }
    }

    fun addCustomFilterSubscription(name: String, url: String, category: FilterCategory) {
        val validationError = subscriptionManager.validateSubscriptionUrl(url)
        if (validationError != null) {
            showStatus(validationError)
            return
        }
        val cleanName = name.trim().ifBlank { UrlUtils.extractHost(url).ifBlank { "Custom Filter" } }
        val id = "custom_${System.currentTimeMillis()}"
        val entity = FilterSubscriptionEntity(
            id = id,
            name = cleanName,
            url = url.trim(),
            category = category.id,
            description = "User-added subscription list",
            enabled = true,
            isBuiltIn = false
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertFilterSubscription(entity)
            _uiState.update { it.copy(isUpdatingFilters = true) }
            val ok = subscriptionManager.updateSubscription(entity)
            _uiState.update { it.copy(isUpdatingFilters = false) }
            showStatus(if (ok) "Added & loaded $cleanName" else "Saved $cleanName (download failed)")
        }
    }

    fun toggleFilterSubscription(id: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setFilterSubscriptionEnabled(id, enabled)
        }
    }

    fun updateSingleFilterSubscription(sub: FilterSubscriptionEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isUpdatingFilters = true) }
            val ok = subscriptionManager.updateSubscription(sub)
            _uiState.update { it.copy(isUpdatingFilters = false) }
            showStatus(if (ok) "Updated ${sub.name}" else "Failed to update ${sub.name}")
        }
    }

    fun updateAllFilterSubscriptions() {
        val subs = _uiState.value.filterSubscriptions
        if (subs.none { it.enabled }) {
            showStatus("Enable at least one filter list first")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isUpdatingFilters = true) }
            val (ok, fail) = subscriptionManager.updateAllEnabled(subs)
            _uiState.update { it.copy(isUpdatingFilters = false) }
            showStatus("Updated $ok filter list(s)" + if (fail > 0) " · $fail failed" else "")
        }
    }

    fun deleteFilterSubscription(sub: FilterSubscriptionEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            sub.filePath?.let { runCatching { File(it).delete() } }
            repository.deleteFilterSubscription(sub.id)
            showStatus("Removed ${sub.name}")
        }
    }

    fun clearFilterCache() {
        viewModelScope.launch(Dispatchers.IO) {
            subscriptionManager.clearCache(_uiState.value.filterSubscriptions)
            _uiState.update { it.copy(privacyStats = adBlockEngine.snapshotStats()) }
            showStatus("Filter cache cleared")
        }
    }

    fun resetAdBlockSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            subscriptionManager.clearCache(_uiState.value.filterSubscriptions)
            repository.deleteCustomFilterSubscriptions()
            repository.clearAllWhitelist()
            repository.clearPrivacyStats()
            adBlockEngine.statsManager.reset()
            repository.updateAdBlockConfig { AdBlockConfig() }
            _uiState.update { it.copy(privacyStats = adBlockEngine.snapshotStats()) }
            showStatus("Ad Blocking settings reset to defaults")
        }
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
        webViewDnsBridge.clear()
        tts?.shutdown()
        webViews.values.forEach { vendor.destroyView(it) }
        webViews.clear()
    }
}
