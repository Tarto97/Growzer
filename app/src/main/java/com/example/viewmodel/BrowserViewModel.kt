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
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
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
import com.example.core.NetworkErrorClassifier
import com.example.core.NetworkLogEntry
import com.example.core.NetworkRequestStatus
import com.example.core.OrientationMode
import com.example.core.PageResourceInfo
import com.example.core.SearchEngine
import com.example.core.SslPromptState
import com.example.core.TabOrganization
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
import com.example.core.AddressBarPosition
import com.example.core.BrowserLayoutConfig
import com.example.localfile.LocalFileAccessResult
import com.example.localfile.LocalFileCategory
import com.example.localfile.LocalFileResolver
import com.example.localfile.LocalFileSourceType
import com.example.localfile.LocalMediaServerBridge
import com.example.localfile.LocalViewerState
import com.example.localfile.StorageAccessManager
import com.example.privacy.dns.PrivateDnsManager
import com.example.privacy.dns.WebViewDnsProxyBridge
import com.example.privacy.popup.AdClassification
import com.example.privacy.popup.DomainProtectionProfile
import com.example.privacy.popup.ElementInspectionCandidate
import com.example.privacy.popup.InPageProtectionScriptBuilder
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupDecisionAction
import com.example.privacy.popup.PopupEventType
import com.example.privacy.popup.PopupPromptState
import com.example.privacy.popup.PopupProtectionEngine
import com.example.privacy.popup.ProtectionCategory
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.ThemeMode
import com.example.userscripts.PendingUserscriptInstall
import com.example.userscripts.UserscriptExecutionEngine
import com.example.userscripts.UserscriptMenuCommand
import com.example.userscripts.UserscriptParser
import com.example.userscripts.UserscriptPermission
import com.example.userscripts.UserscriptRecord
import com.example.userscripts.UserscriptRunAt
import com.example.userscripts.UserscriptSettings
import com.example.userscripts.UserscriptSourceType
import com.example.userscripts.UserscriptStorageStore
import com.example.userscripts.UserscriptUpdateManager
import com.example.vendor.AndroidWebViewVendor
import com.example.vendor.GrowzerRuntimeManager
import com.example.video.PipVideoRect
import com.example.video.VideoPipScriptBuilder
import com.example.video.VideoPipTokenGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val popupEngine = PopupProtectionEngine()
    val userscriptStore = UserscriptStorageStore(File(application.filesDir, "userscripts"))
    val userscriptUpdater = UserscriptUpdateManager(httpClientProvider = { dnsManager.controlledHttpClient })
    private val downloadCoordinator = DownloadCoordinator(application, repository, viewModelScope, dnsManager)
    val localFileResolver = LocalFileResolver(application)
    val storageAccessManager = StorageAccessManager(application)
    val localMediaBridge = LocalMediaServerBridge(application, storageAccessManager)
    val userscriptEngine: UserscriptExecutionEngine = UserscriptExecutionEngine(
        storageStore = userscriptStore,
        scope = viewModelScope,
        httpClientProvider = { dnsManager.controlledHttpClient },
        onRequestOpenTab = { originUrl, targetUrl, active ->
            handlePopupRequest(
                originUrl = originUrl,
                destinationUrl = targetUrl,
                isUserGesture = false,
                eventTypeOverride = PopupEventType.USERSCRIPT_TAB,
                openInForeground = active
            )
        },
        onRequestDownload = { url, fileName ->
            downloadCoordinator.startDownload(
                url = url,
                contentDisposition = fileName?.let { "attachment; filename=\"$it\"" },
                mimeType = null,
                userAgent = null
            ) { msg -> showStatus(msg) }
        },
        onCopyClipboard = { text ->
            val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Userscript", text))
            showStatus("Copied by userscript")
        },
        onNotify = { title, message ->
            showStatus("$title: $message")
        },
        onMenuCommandRegistered = { cmd ->
            _uiState.update { s ->
                val filtered = s.userscriptMenuCommands.filterNot {
                    it.scriptId == cmd.scriptId && it.caption == cmd.caption
                }
                s.copy(userscriptMenuCommands = (filtered + cmd).takeLast(20))
            }
        },
        onScriptError = { scriptId, err ->
            updateUserscriptRecord(scriptId) { it.copy(lastError = err) }
        },
        onScriptExecuted = { scriptId ->
            updateUserscriptRecord(scriptId) { it.copy(executionCount = it.executionCount + 1, lastError = null) }
        }
    )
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
    private val persistTabsMutex = Mutex()
    private val pipTokenGuard = VideoPipTokenGuard()
    private val _customVideoView = MutableStateFlow<View?>(null)
    val customVideoView: StateFlow<View?> = _customVideoView.asStateFlow()
    private var customVideoCallback: WebChromeClient.CustomViewCallback? = null
    private var customVideoTabId: String? = null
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
        downloadCoordinator.restoreUnfinished()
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
            settingsStore.popupConfigFlow.collect { cfg ->
                popupEngine.updateConfig(cfg)
                _uiState.update { it.copy(popupConfig = cfg) }
            }
        }
        viewModelScope.launch {
            popupEngine.recentEvents.collect { evs ->
                _uiState.update { it.copy(popupEvents = evs) }
            }
        }
        viewModelScope.launch {
            popupEngine.stats.collect { stats ->
                _uiState.update { it.copy(protectionStats = stats) }
            }
        }
        viewModelScope.launch {
            settingsStore.browserLayoutFlow.collect { layout ->
                _uiState.update { it.copy(layoutConfig = layout) }
            }
        }
        viewModelScope.launch {
            settingsStore.userscriptSettingsFlow.collect { us ->
                _uiState.update { it.copy(userscriptSettings = us) }
                userscriptEngine.updateState(_uiState.value.userscripts, us)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = userscriptStore.loadScripts()
            userscriptEngine.updateState(loaded, _uiState.value.userscriptSettings)
            _uiState.update { it.copy(userscripts = loaded) }
        }
        viewModelScope.launch {
            repository.history.collect { items ->
                _uiState.update { it.copy(history = items) }
            }
        }
        viewModelScope.launch {
            repository.downloads.collect { items ->
                _uiState.update { it.copy(downloads = items) }
                refreshDownloadStorageInfo(items)
            }
        }
        viewModelScope.launch {
            repository.downloadStorageConfig.collect { cfg ->
                downloadCoordinator.applyStorageConfig(cfg)
                _uiState.update { it.copy(downloadStorageConfig = cfg) }
                refreshDownloadStorageInfo(_uiState.value.downloads, cfg)
            }
        }
        viewModelScope.launch {
            downloadCoordinator.liveSnapshots.collect { snaps ->
                _uiState.update { it.copy(downloadLiveSnapshots = snaps) }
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
                _uiState.update { state ->
                    if (state.tabs.isEmpty()) {
                        state.copy(tabs = restoredTabs, activeTabId = activeId)
                    } else {
                        val existingIds = state.tabs.map { it.id }.toSet()
                        val merged = restoredTabs.filterNot { it.id in existingIds } + state.tabs
                        val resolvedActive = state.activeTabId.takeIf { id -> merged.any { it.id == id } } ?: activeId
                        state.copy(tabs = merged, activeTabId = resolvedActive)
                    }
                }
            } else if (_uiState.value.tabs.isEmpty()) {
                createNewTab(url = GROWZER_HOME_URL, isPrivate = false)
            }
        }
    }

    private fun persistTabs() {
        viewModelScope.launch(Dispatchers.IO) {
            persistTabsMutex.withLock {
                // Always snapshot the latest committed UI state inside the lock so older saves cannot resurrect closed tabs
                val snapshot = _uiState.value
                repository.saveNonPrivateTabs(snapshot.tabs, snapshot.activeTabId)
            }
        }
    }

    private fun releaseTabRuntime(tabId: String) {
        if (customVideoTabId == tabId) {
            exitCustomVideoFullscreenInternal(invokeCallback = true)
        }
        val hadIsolation = _uiState.value.pipState.tabId == tabId && _uiState.value.pipState.isVideoIsolated
        if (_uiState.value.pipState.tabId == tabId) {
            clearPipVideoState()
        }
        webViews.remove(tabId)?.let { wv ->
            if (hadIsolation) {
                runCatching { wv.evaluateJavascript(VideoPipScriptBuilder.buildRestorePageScript(), null) }
            }
            (wv.parent as? ViewGroup)?.removeView(wv)
            vendor.destroyView(wv)
        }
        userscriptEngine.removeTab(tabId)
        popupEngine.clearTab(tabId)
        pendingSslHandlers.remove(tabId)?.cancel()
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

        wv.settings.setSupportMultipleWindows(true)
        wv.settings.javaScriptCanOpenWindowsAutomatically = true
        wv.addJavascriptInterface(
            userscriptEngine.createBridge(tab.id, wv),
            UserscriptExecutionEngine.BRIDGE_NAME
        )
        wv.addJavascriptInterface(
            GrowzerAdGuardBridge(tab.id, wv),
            InPageProtectionScriptBuilder.BRIDGE_NAME
        )
        wv.addJavascriptInterface(
            GrowzerVideoPipBridge(tab.id),
            VideoPipScriptBuilder.BRIDGE_NAME
        )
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
            if (UserscriptParser.isUserscriptUrl(url)) {
                fetchUserscriptForReview(url, UserscriptSourceType.DIRECT_URL)
            } else {
                downloadCoordinator.startDownload(
                    url = url,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    userAgent = userAgent,
                    referer = wv.url
                ) { msg -> showStatus(msg) }
            }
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
                if (view != null && webViews[tabId] !== view) return null
                val reqUrl = request?.url?.toString() ?: return null
                // Serve Growzer's token-gated virtual local media origin BEFORE DNS/AdBlock interception
                if (localMediaBridge.isVirtualMediaUrl(reqUrl)) {
                    return localMediaBridge.intercept(request)
                }
                if (!reqUrl.startsWith("http://", true) && !reqUrl.startsWith("https://", true)) {
                    return null
                }
                val tab = _uiState.value.tabs.firstOrNull { it.id == tabId }
                // For main-frame navigations, evaluate against the destination host rather than the previous page's host
                val pageHost = if (request.isForMainFrame) {
                    UrlUtils.extractHost(reqUrl)
                } else {
                    UrlUtils.extractHost(tab?.url ?: reqUrl)
                }
                val profileAllowsNetwork = popupEngine.profileForHost(pageHost)?.allowNetworkAds == true
                val siteBlocking = !(tab?.blockingDisabledForSite ?: false) && !profileAllowsNetwork
                val decision = adBlockEngine.evaluateRequest(
                    requestUrl = reqUrl,
                    pageHost = pageHost,
                    blockingEnabledForTab = siteBlocking
                )
                val resType = inferResourceType(reqUrl, request.isForMainFrame)
                val dnsCfg = _uiState.value.dnsConfig
                val dnsInfoLabel = if (dnsCfg.enabled && dnsCfg.protocol != DnsProtocol.SYSTEM) {
                    "${dnsCfg.protocol.shortLabel} (${_uiState.value.dnsStatus.state.label})"
                } else {
                    "System DNS"
                }
                val logEntry = NetworkLogEntry(
                    url = reqUrl,
                    host = UrlUtils.extractHost(reqUrl),
                    method = request.method ?: "GET",
                    resourceType = resType,
                    isBlocked = decision.shouldBlock,
                    reason = decision.reason,
                    status = if (decision.shouldBlock) NetworkRequestStatus.BLOCKED else NetworkRequestStatus.ALLOWED,
                    dnsInfo = dnsInfoLabel
                )
                val snapshot = if (decision.shouldBlock) adBlockEngine.snapshotStats() else null
                if (decision.shouldBlock) {
                    popupEngine.recordNetworkAdBlocked(
                        pageHost = pageHost,
                        requestUrl = reqUrl,
                        reason = decision.reason ?: "Ad filter rule"
                    )
                }
                if (decision.shouldBlock && pendingStatsFlushCount.incrementAndGet() >= 5) {
                    pendingStatsFlushCount.set(0)
                    snapshot?.let { snap ->
                        viewModelScope.launch(Dispatchers.IO) { repository.savePrivacyStats(snap) }
                    }
                }
                _uiState.update { state ->
                    val nextLog = (listOf(logEntry) + state.networkLog).take(150)
                    val nextTabs = if (decision.shouldBlock) {
                        state.tabs.map { if (it.id == tabId) it.copy(blockedCount = it.blockedCount + 1) else it }
                    } else state.tabs
                    state.copy(
                        networkLog = nextLog,
                        tabs = nextTabs,
                        totalRequestsObserved = state.totalRequestsObserved + 1,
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
                // Always prompt before installing .user.js files (never auto-install)
                if (UserscriptParser.isUserscriptUrl(url) &&
                    (url.startsWith("http://", true) || url.startsWith("https://", true))
                ) {
                    fetchUserscriptForReview(url, detectRepoSourceType(url))
                    return true
                }
                // Allow Growzer's isolated local HTML5 media player to switch to Native Media3 or external player
                if (url.startsWith("growzer-player://", ignoreCase = true)) {
                    val currentUrl = view?.url.orEmpty()
                    if (localMediaBridge.isVirtualMediaUrl(currentUrl)) {
                        val uri = runCatching { Uri.parse(url) }.getOrNull()
                        val action = uri?.host.orEmpty()
                        val token = uri?.path?.trimStart('/').orEmpty()
                        val session = storageAccessManager.getSession(token)
                        if (session != null) {
                            when (action) {
                                "native" -> openLocalUri(
                                    tabId = tabId,
                                    rawUri = session.entry.uriString,
                                    sourceHint = session.entry.sourceType,
                                    forceRenderer = com.example.localfile.MediaRendererTarget.NATIVE_MEDIA3
                                )
                                "external" -> openLocalExternally(session.entry.uriString, session.entry.mimeType)
                            }
                        }
                    }
                    return true
                }
                // Security: never allow remote websites to navigate or redirect into local file/content/virtual origins
                val currentPageUrl = view?.url.orEmpty()
                val isFromRemotePage = currentPageUrl.startsWith("http://", true) || currentPageUrl.startsWith("https://", true)
                if (isFromRemotePage && !localMediaBridge.isVirtualMediaUrl(currentPageUrl)) {
                    if (UrlUtils.isLocalFileUri(url) || localMediaBridge.isVirtualMediaUrl(url)) {
                        showStatus("Blocked website attempt to access local storage")
                        return true
                    }
                }
                if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                    val isRedirect = request.isForMainFrame && request.isRedirect
                    val hasGesture = request.hasGesture()
                    val originUrl = view?.url.orEmpty()
                    if (isRedirect && !hasGesture && originUrl.isNotBlank() && originUrl != url &&
                        url.startsWith("http", true) && _uiState.value.popupConfig.enabled
                    ) {
                        val decision = popupEngine.evaluateRedirect(
                            tabId = tabId,
                            originUrl = originUrl,
                            destinationUrl = url,
                            isRedirect = true,
                            hasGesture = false
                        )
                        if (decision.action == PopupDecisionAction.BLOCK || decision.action == PopupDecisionAction.ASK_USER) {
                            recordNetworkLogEvent(
                                NetworkLogEntry(
                                    url = url,
                                    host = UrlUtils.extractHost(url),
                                    method = "GET",
                                    resourceType = "DOC",
                                    isBlocked = decision.action == PopupDecisionAction.BLOCK,
                                    reason = decision.reason,
                                    status = if (decision.action == PopupDecisionAction.BLOCK) {
                                        NetworkRequestStatus.BLOCKED
                                    } else {
                                        NetworkRequestStatus.REDIRECTED
                                    }
                                )
                            )
                            val popupCfg = _uiState.value.popupConfig
                            if (popupCfg.notificationsEnabled && popupCfg.redirectNotifications) {
                                _uiState.update {
                                    it.copy(
                                        popupPrompt = PopupPromptState(
                                            id = java.util.UUID.randomUUID().toString(),
                                            originHost = UrlUtils.extractHost(originUrl).ifBlank { originUrl },
                                            destinationUrl = url,
                                            destinationHost = UrlUtils.extractHost(url).ifBlank { url },
                                            reason = decision.reason,
                                            eventType = decision.eventType,
                                            actionTaken = decision.action,
                                            canGoBack = view?.canGoBack() == true
                                        )
                                    )
                                }
                            }
                            return true
                        }
                    } else if (request.isForMainFrame && request.isRedirect && url.startsWith("http", true)) {
                        recordNetworkLogEvent(
                            NetworkLogEntry(
                                url = url,
                                host = UrlUtils.extractHost(url),
                                method = "GET",
                                resourceType = "DOC",
                                isBlocked = false,
                                reason = "Redirected",
                                status = NetworkRequestStatus.REDIRECTED
                            )
                        )
                    }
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
                if (view != null && webViews[tabId] !== view) return
                val safeUrl = url ?: return
                if (safeUrl == "about:blank") return
                userscriptEngine.updateTabUrl(tabId, safeUrl)
                if (tabId == _uiState.value.activeTabId) {
                    _uiState.update { it.copy(userscriptMenuCommands = it.userscriptMenuCommands.filterNot { c -> c.scriptId.isNotEmpty() }) }
                }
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
                if (view != null && _uiState.value.settings.javaScriptEnabled) {
                    userscriptEngine.injectForStage(view, tabId, safeUrl, UserscriptRunAt.DOCUMENT_START)
                }
                // Reset video indicator when navigating a tab to a fresh document
                updateTab(tabId) { it.copy(hasActiveVideo = false, isPlayingVideo = false) }
                if (_uiState.value.pipState.tabId == tabId && !_uiState.value.pipState.isInPipMode) {
                    _uiState.update { state ->
                        state.copy(
                            pipState = state.pipState.copy(
                                tabId = "",
                                hasActiveVideo = false,
                                isPlaying = false,
                                isCustomFullscreen = false,
                                isCrossOriginUnobservable = false,
                                isChipDismissedForTab = false,
                                isVideoIsolated = false,
                                isDrmProtected = false,
                                videoRect = PipVideoRect()
                            )
                        )
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view != null && webViews[tabId] !== view) return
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
                // Inject Universal In-Page Advertisement, Overlay & Click-Layer Protection Agent
                if (view != null && _uiState.value.settings.javaScriptEnabled && _uiState.value.popupConfig.enabled &&
                    tab?.blockingDisabledForSite != true
                ) {
                    val host = UrlUtils.extractHost(safeUrl)
                    val agentJs = InPageProtectionScriptBuilder.buildAgentScript(
                        token = popupEngine.sessionToken(),
                        host = host,
                        config = _uiState.value.popupConfig,
                        profile = popupEngine.profileForHost(host)
                    )
                    vendor.executeScript(view, agentJs)
                }
                // Inject event-driven HTML5 video observer for native PiP detection
                if (view != null && _uiState.value.settings.javaScriptEnabled) {
                    vendor.executeScript(view, VideoPipScriptBuilder.buildObserverScript(pipTokenGuard.token()))
                }
                // Inject matching userscripts (document-end & document-idle)
                if (view != null && _uiState.value.settings.javaScriptEnabled) {
                    userscriptEngine.injectForStage(view, tabId, safeUrl, UserscriptRunAt.DOCUMENT_END)
                    mainHandler.postDelayed({
                        webViews[tabId]?.let { liveWv ->
                            if (liveWv.url == safeUrl) {
                                userscriptEngine.injectForStage(liveWv, tabId, safeUrl, UserscriptRunAt.DOCUMENT_IDLE)
                            }
                        }
                    }, 220L)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (view != null && webViews[tabId] !== view) return
                val reqUrl = request?.url?.toString().orEmpty()
                if (reqUrl.isBlank() || reqUrl == "about:blank") return
                val code = error?.errorCode ?: ERROR_UNKNOWN
                val desc = error?.description?.toString().orEmpty()
                val category = NetworkErrorClassifier.classify(code, desc)
                val dnsCfg = _uiState.value.dnsConfig
                val dnsInfoLabel = if (dnsCfg.enabled && dnsCfg.protocol != DnsProtocol.SYSTEM) {
                    "${dnsCfg.protocol.shortLabel} (${_uiState.value.dnsStatus.state.label})"
                } else {
                    "System DNS"
                }
                // Record failure accurately without ever counting it as a blocked advertisement
                recordNetworkLogEvent(
                    NetworkLogEntry(
                        url = reqUrl,
                        host = UrlUtils.extractHost(reqUrl),
                        method = request?.method ?: "GET",
                        resourceType = inferResourceType(reqUrl, request?.isForMainFrame == true),
                        isBlocked = false,
                        reason = desc.ifBlank { category.label },
                        status = NetworkRequestStatus.FAILED,
                        dnsInfo = dnsInfoLabel,
                        failureCategory = category.label
                    )
                )
                if (request?.isForMainFrame == true) {
                    updateTab(tabId) { it.copy(isLoading = false, progress = 0) }
                    if (tabId == _uiState.value.activeTabId) {
                        showStatus("Page failed: ${category.label}")
                    }
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (view != null && webViews[tabId] !== view) return
                val reqUrl = request?.url?.toString().orEmpty()
                val statusCode = errorResponse?.statusCode ?: return
                if (reqUrl.isBlank() || statusCode < 400) return
                val category = NetworkErrorClassifier.classifyHttpStatus(statusCode)
                val isDnsBlock = statusCode == 403 &&
                    errorResponse.reasonPhrase?.contains("DNS", ignoreCase = true) == true
                recordNetworkLogEvent(
                    NetworkLogEntry(
                        url = reqUrl,
                        host = UrlUtils.extractHost(reqUrl),
                        method = request?.method ?: "GET",
                        resourceType = inferResourceType(reqUrl, request?.isForMainFrame == true),
                        isBlocked = isDnsBlock,
                        reason = errorResponse.reasonPhrase?.takeIf { it.isNotBlank() } ?: "HTTP $statusCode",
                        status = if (isDnsBlock) NetworkRequestStatus.BLOCKED else NetworkRequestStatus.FAILED,
                        httpStatusCode = statusCode,
                        failureCategory = if (isDnsBlock) "DNS filter block" else category.label
                    )
                )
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
                if (view != null && webViews[tabId] !== view) return
                updateTab(tabId) {
                    it.copy(
                        progress = newProgress,
                        isLoading = newProgress < 100
                    )
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (view != null && webViews[tabId] !== view) return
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

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val ctx = view?.context ?: getApplication()
                val originUrl = view?.url.orEmpty()
                val tempWv = WebView(ctx).apply {
                    settings.javaScriptEnabled = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            w: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val targetUrl = request?.url?.toString().orEmpty()
                            w?.destroy()
                            if (targetUrl.isNotBlank()) {
                                handlePopupRequest(
                                    originUrl = originUrl,
                                    destinationUrl = targetUrl,
                                    isUserGesture = isUserGesture,
                                    isDialog = isDialog
                                )
                            }
                            return true
                        }
                    }
                }
                transport.webView = tempWv
                resultMsg.sendToTarget()
                // Clean up temp transport if no navigation occurs promptly
                mainHandler.postDelayed({ runCatching { tempWv.destroy() } }, 4000L)
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                val tabToClose = _uiState.value.tabs.firstOrNull { webViews[it.id] === window } ?: return
                val sameModeCount = _uiState.value.tabs.count { it.isPrivate == tabToClose.isPrivate }
                if (sameModeCount > 1) {
                    closeTab(tabToClose.id)
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                val safeView = view ?: return
                mainHandler.post {
                    if (_customVideoView.value != null) {
                        // Prevent duplicate fullscreen views
                        runCatching { callback?.onCustomViewHidden() }
                        return@post
                    }
                    customVideoCallback = callback
                    customVideoTabId = tabId
                    _customVideoView.value = safeView
                    _uiState.update { state ->
                        state.copy(
                            pipState = state.pipState.copy(
                                tabId = tabId,
                                hasActiveVideo = true,
                                isPlaying = true,
                                isCustomFullscreen = true
                            )
                        )
                    }
                    updateTab(tabId) { it.copy(hasActiveVideo = true, isPlayingVideo = true) }
                }
            }

            override fun onHideCustomView() {
                mainHandler.post { exitCustomVideoFullscreenInternal(invokeCallback = true) }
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
        val isHomeTarget = url == GROWZER_HOME_URL || url.isBlank()
        val resolvedUrl = if (isHomeTarget) GROWZER_HOME_URL else url

        // Intercept file:// and content:// local URIs through Growzer's secure local file layer
        if (!isHomeTarget && UrlUtils.isLocalFileUri(resolvedUrl)) {
            openLocalUri(tabId, resolvedUrl, sourceHint = null)
            return
        }

        val host = UrlUtils.extractHost(resolvedUrl)
        val policy = _uiState.value.sitePolicies.firstOrNull { it.host.equals(host, ignoreCase = true) }
        updateTab(tabId) {
            it.copy(
                url = resolvedUrl,
                title = if (isHomeTarget) {
                    if (it.isPrivate) "Incognito Tab" else "New Tab"
                } else {
                    host
                },
                isLoading = !isHomeTarget,
                progress = if (isHomeTarget) 0 else 5,
                canGoBack = if (isHomeTarget) false else it.canGoBack,
                canGoForward = if (isHomeTarget) false else it.canGoForward,
                hasActiveVideo = if (isHomeTarget) false else it.hasActiveVideo,
                isPlayingVideo = if (isHomeTarget) false else it.isPlayingVideo,
                blockedCount = 0,
                blockingDisabledForSite = policy?.let { p -> !p.blockingEnabled } ?: it.blockingDisabledForSite,
                updatedAt = System.currentTimeMillis()
            )
        }
        if (isHomeTarget) {
            // Release any live WebView behind the Dashboard/Homepage so stale callbacks cannot overwrite tab state
            releaseTabRuntime(tabId)
        } else {
            val wv = webViews[tabId]
            if (wv != null) {
                vendor.navigate(wv, resolvedUrl)
            }
        }
        persistTabs()
    }

    fun openLocalUri(
        tabId: String? = null,
        rawUri: String,
        sourceHint: LocalFileSourceType? = null,
        forceRenderer: com.example.localfile.MediaRendererTarget? = null
    ) {
        val targetTabId = tabId ?: _uiState.value.activeTab?.id ?: return
        val result = localFileResolver.resolve(rawUri, sourceHint)
        when (result) {
            is LocalFileAccessResult.Ready -> {
                val entry = result.entry
                if (entry.category == LocalFileCategory.VIDEO || entry.category == LocalFileCategory.AUDIO) {
                    val capability = com.example.localfile.MediaCapabilityDetector.evaluate(entry)
                    val targetRenderer = forceRenderer ?: capability.recommendedRenderer
                    if (targetRenderer == com.example.localfile.MediaRendererTarget.NATIVE_MEDIA3) {
                        _uiState.update {
                            it.copy(
                                localViewerState = LocalViewerState(
                                    uriString = entry.uriString,
                                    accessResult = result,
                                    allowLocalHtmlJs = false,
                                    activeMediaRenderer = com.example.localfile.MediaRendererTarget.NATIVE_MEDIA3,
                                    mediaNote = capability.reason
                                )
                            )
                        }
                        openSheet(ActiveSheet.LOCAL_FILE_VIEWER)
                        showStatus("Playing in Growzer Native Player: ${entry.displayName}")
                    } else {
                        // Stream via token-gated virtual HTTPS origin so global allowFileAccess stays false
                        val session = storageAccessManager.registerMediaSession(entry)
                        _uiState.update {
                            it.copy(
                                localViewerState = LocalViewerState(
                                    uriString = entry.uriString,
                                    accessResult = result,
                                    allowLocalHtmlJs = false,
                                    activeMediaRenderer = com.example.localfile.MediaRendererTarget.WEBVIEW_HTML5,
                                    mediaNote = capability.reason
                                )
                            )
                        }
                        updateTab(targetTabId) {
                            it.copy(
                                url = session.playerUrl,
                                title = entry.displayName,
                                isLoading = true,
                                progress = 10,
                                isSslError = false,
                                hasActiveVideo = entry.category == LocalFileCategory.VIDEO,
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                        webViews[targetTabId]?.let { wv ->
                            vendor.navigate(wv, session.playerUrl)
                        }
                        if (_uiState.value.activeSheet == ActiveSheet.LOCAL_FILE_VIEWER) {
                            closeSheet()
                        }
                        showStatus("Playing local ${entry.category.label.lowercase()}: ${entry.displayName}")
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            localViewerState = LocalViewerState(
                                uriString = entry.uriString,
                                accessResult = result,
                                allowLocalHtmlJs = false
                            )
                        )
                    }
                    openSheet(ActiveSheet.LOCAL_FILE_VIEWER)
                }
            }
            else -> {
                _uiState.update {
                    it.copy(
                        localViewerState = LocalViewerState(
                            uriString = rawUri,
                            accessResult = result,
                            allowLocalHtmlJs = false
                        )
                    )
                }
                openSheet(ActiveSheet.LOCAL_FILE_VIEWER)
            }
        }
    }

    fun switchLocalMediaRenderer(target: com.example.localfile.MediaRendererTarget) {
        val current = _uiState.value.localViewerState ?: return
        val ready = current.accessResult as? LocalFileAccessResult.Ready ?: return
        openLocalUri(
            tabId = _uiState.value.activeTab?.id,
            rawUri = ready.entry.uriString,
            sourceHint = ready.entry.sourceType,
            forceRenderer = target
        )
    }

    fun openLocalFileFromSaf(uri: Uri) {
        storageAccessManager.takePersistableReadPermission(uri)
        openLocalUri(
            tabId = _uiState.value.activeTab?.id,
            rawUri = uri.toString(),
            sourceHint = LocalFileSourceType.SAF_PICKER
        )
    }

    fun toggleLocalHtmlJs(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(localViewerState = state.localViewerState?.copy(allowLocalHtmlJs = enabled))
        }
    }

    fun openLocalExternally(uriString: String, mimeType: String) {
        val ctx = getApplication<Application>()
        try {
            val parsed = Uri.parse(uriString)
            val finalUri = if (parsed.scheme.equals("file", ignoreCase = true)) {
                val rawPath = parsed.encodedPath ?: parsed.path.orEmpty()
                val decoded = runCatching {
                    java.net.URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
                }.getOrDefault(parsed.path.orEmpty())
                val file = File(decoded).canonicalFile
                try {
                    androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                } catch (_: IllegalArgumentException) {
                    showStatus("Re-select this file with SAF to share it with external apps")
                    return
                }
            } else {
                parsed
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(finalUri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            showStatus("No external app available for this file")
        }
    }

    fun createNewTab(
        url: String = GROWZER_HOME_URL,
        isPrivate: Boolean = false,
        parentTabId: String? = null
    ) {
        val settings = _uiState.value.settings
        val newTab = BrowserTab(
            url = url,
            title = if (url == GROWZER_HOME_URL) {
                if (isPrivate) "Incognito Tab" else "New Tab"
            } else {
                UrlUtils.extractHost(url).ifBlank { if (isPrivate) "Incognito Tab" else "New Tab" }
            },
            isPrivate = isPrivate,
            isDesktopMode = settings.defaultDesktopMode,
            showImages = settings.showImagesDefault,
            zoomPercent = settings.defaultZoomPercent,
            parentTabId = parentTabId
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
                sheetBackStack = emptyList(),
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
            parentTabId = tab.id,
            hasActiveVideo = false,
            isPlayingVideo = false,
            updatedAt = System.currentTimeMillis()
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + copy,
                activeTabId = copy.id,
                activeSheet = ActiveSheet.NONE,
                sheetBackStack = emptyList()
            )
        }
        persistTabs()
    }

    fun reorderTab(isPrivateMode: Boolean, fromIndexInMode: Int, toIndexInMode: Int) {
        val current = _uiState.value.tabs
        val reordered = TabOrganization.reorderTabsWithinMode(
            allTabs = current,
            isPrivateMode = isPrivateMode,
            fromIndexInMode = fromIndexInMode,
            toIndexInMode = toIndexInMode
        )
        if (reordered === current) return
        _uiState.update { it.copy(tabs = reordered) }
        persistTabs()
    }

    fun moveTabToBeginning(tabId: String) {
        val current = _uiState.value.tabs
        val moved = TabOrganization.moveTabToEdge(current, tabId, toStart = true)
        if (moved === current) return
        _uiState.update { it.copy(tabs = moved) }
        persistTabs()
    }

    fun moveTabToEnd(tabId: String) {
        val current = _uiState.value.tabs
        val moved = TabOrganization.moveTabToEdge(current, tabId, toStart = false)
        if (moved === current) return
        _uiState.update { it.copy(tabs = moved) }
        persistTabs()
    }

    /**
     * Opens ONLY the destination URL in a fresh, isolated tab of the opposite browsing mode.
     * Never transfers cookies, storage, authentication tokens, or private session data.
     */
    fun openUrlInOtherMode(sourceTab: BrowserTab) {
        val targetPrivate = !sourceTab.isPrivate
        val isolated = TabOrganization.createIsolatedCrossModeTab(sourceTab, targetPrivate)
        _uiState.update {
            it.copy(
                tabs = it.tabs + isolated,
                activeTabId = isolated.id,
                activeSheet = ActiveSheet.NONE,
                sheetBackStack = emptyList(),
                isFloatingMenuOpen = false
            )
        }
        persistTabs()
        showStatus(
            if (targetPrivate) "Opened URL in new Incognito tab (isolated session)"
            else "Opened URL in new Standard tab (fresh session)"
        )
    }

    fun closeTab(tabId: String) {
        var closeResult: TabOrganization.TabCloseResult? = null
        _uiState.update { state ->
            val result = TabOrganization.closeTabWithSmartSelection(
                allTabs = state.tabs,
                activeTabId = state.activeTabId,
                closingTabId = tabId,
                createFallbackHomeTab = { isPrivate ->
                    BrowserTab(url = GROWZER_HOME_URL, isPrivate = isPrivate)
                }
            )
            closeResult = result
            val closed = result.closedTab ?: return@update state
            val nextClosed = if (!closed.isPrivate) {
                (listOf(closed.copy(hasActiveVideo = false, isPlayingVideo = false)) + state.closedTabsStack).take(15)
            } else {
                state.closedTabsStack
            }
            state.copy(
                tabs = result.tabs,
                activeTabId = result.activeTabId,
                closedTabsStack = nextClosed,
                findInPage = if (result.activeTabChanged) FindInPageState() else state.findInPage,
                isElementPickerActive = if (result.activeTabChanged) false else state.isElementPickerActive,
                sslPrompt = if (result.activeTabChanged) null else state.sslPrompt,
                isAddressBarFocused = if (result.activeTabChanged) false else state.isAddressBarFocused
            )
        }

        val result = closeResult ?: return
        if (result.closedTab == null) return

        // Detach, destroy, and clear runtime state AFTER activeTabId has moved off the closed tab
        releaseTabRuntime(tabId)

        // Wipe cookies/cache when the last Incognito tab closes
        if (result.clearedLastPrivateTab) {
            vendor.clearCookies()
            vendor.clearCache(null, includeDiskFiles = false)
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
        var closedPrivateIds: List<String> = emptyList()
        var activeTabChanged = false
        _uiState.update { state ->
            closedPrivateIds = state.tabs.filter { it.isPrivate }.map { it.id }
            val (nextTabs, nextActive) = TabOrganization.closeAllPrivateTabsWithSmartSelection(
                allTabs = state.tabs,
                activeTabId = state.activeTabId
            )
            activeTabChanged = nextActive != state.activeTabId
            state.copy(
                tabs = nextTabs,
                activeTabId = nextActive,
                findInPage = if (activeTabChanged) FindInPageState() else state.findInPage,
                isElementPickerActive = if (activeTabChanged) false else state.isElementPickerActive,
                sslPrompt = if (activeTabChanged) null else state.sslPrompt,
                isAddressBarFocused = if (activeTabChanged) false else state.isAddressBarFocused
            )
        }

        closedPrivateIds.forEach { tabId ->
            releaseTabRuntime(tabId)
        }
        vendor.clearCookies()
        vendor.clearCache(null, includeDiskFiles = false)
        showStatus("Private session closed and cleared")
        persistTabs()
    }

    fun goBack(): Boolean {
        val state = _uiState.value
        val tab = state.activeTab ?: return false
        val wv = webViews[tab.id]
        if (wv != null && wv.canGoBack()) {
            vendor.goBack(wv)
            return true
        }
        return when (val action = TabOrganization.resolveBackNavigation(state.tabs, tab.id)) {
            is TabOrganization.BackNavigationAction.SwitchToTab -> {
                selectTab(action.tabId)
                true
            }
            TabOrganization.BackNavigationAction.NavigateHome -> {
                navigateTabToUrl(tab.id, GROWZER_HOME_URL)
                true
            }
            TabOrganization.BackNavigationAction.Exit -> false
        }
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
        _uiState.update { state ->
            if (sheet == ActiveSheet.NONE) {
                return@update state.copy(
                    activeSheet = ActiveSheet.NONE,
                    sheetBackStack = emptyList(),
                    isFloatingMenuOpen = false
                )
            }
            if (state.activeSheet == sheet) {
                return@update state.copy(isFloatingMenuOpen = false)
            }
            val nextStack = if (state.activeSheet != ActiveSheet.NONE) {
                state.sheetBackStack + state.activeSheet
            } else {
                state.sheetBackStack
            }
            state.copy(
                activeSheet = sheet,
                sheetBackStack = nextStack,
                isFloatingMenuOpen = false
            )
        }
        if (sheet == ActiveSheet.RESOURCE_INSPECTOR) {
            inspectPageResources(pushSheet = false)
        } else if (sheet == ActiveSheet.VIEW_SOURCE) {
            loadPageSource(pushSheet = false)
        }
    }

    fun closeSheet() {
        _uiState.update { state ->
            if (state.sheetBackStack.isNotEmpty()) {
                val previous = state.sheetBackStack.last()
                state.copy(
                    activeSheet = previous,
                    sheetBackStack = state.sheetBackStack.dropLast(1)
                )
            } else {
                state.copy(
                    activeSheet = ActiveSheet.NONE,
                    sheetBackStack = emptyList()
                )
            }
        }
    }

    fun dismissAllSheets() {
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.NONE,
                sheetBackStack = emptyList()
            )
        }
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
        val activeParent = _uiState.value.activeTab
        val currentIsPrivate = activeParent?.isPrivate == true
        val newTab = BrowserTab(
            url = cleanUrl,
            title = UrlUtils.extractHost(cleanUrl).ifBlank { "New Tab" },
            isPrivate = currentIsPrivate,
            isDesktopMode = settings.defaultDesktopMode,
            showImages = settings.showImagesDefault,
            zoomPercent = settings.defaultZoomPercent,
            isLoading = true,
            parentTabId = activeParent?.id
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
                createNewTab(
                    url = url,
                    isPrivate = activeTab?.isPrivate == true,
                    parentTabId = activeTab?.id
                )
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
                target.imageUrl?.let {
                    createNewTab(
                        url = it,
                        isPrivate = activeTab?.isPrivate == true,
                        parentTabId = activeTab?.id
                    )
                }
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
                createNewTab(
                    url = searchUrl,
                    isPrivate = activeTab?.isPrivate == true,
                    parentTabId = activeTab?.id
                )
            }
            ContextMenuActionId.TRANSLATE_SELECTED_TEXT -> {
                val txt = target.selectedText?.trim()?.takeIf { it.isNotBlank() } ?: return
                val encoded = URLEncoder.encode(txt.take(500), "UTF-8")
                createNewTab(
                    url = "https://translate.google.com/?sl=auto&tl=en&text=$encoded&op=translate",
                    isPrivate = activeTab?.isPrivate == true,
                    parentTabId = activeTab?.id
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

    private fun loadPageSource(pushSheet: Boolean = true) {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome) {
            showStatus("Open a webpage to inspect source")
            return
        }
        val wv = webViews[tab.id]
        if (wv == null) {
            showStatus("Webpage is not loaded yet — reload to view source")
            return
        }
        if (pushSheet) {
            _uiState.update { state ->
                val stack = if (state.activeSheet != ActiveSheet.NONE && state.activeSheet != ActiveSheet.VIEW_SOURCE) {
                    state.sheetBackStack + state.activeSheet
                } else state.sheetBackStack
                state.copy(
                    activeSheet = ActiveSheet.VIEW_SOURCE,
                    sheetBackStack = stack,
                    isLoadingSource = true,
                    pageSource = ""
                )
            }
        } else {
            _uiState.update { it.copy(isLoadingSource = true, pageSource = "") }
        }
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

    private fun inspectPageResources(pushSheet: Boolean = true) {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome) {
            showStatus("Open a webpage to inspect resources")
            return
        }
        val wv = webViews[tab.id]
        if (wv == null) {
            showStatus("Webpage is not loaded yet — reload to inspect")
            return
        }
        if (pushSheet) {
            _uiState.update { state ->
                val stack = if (state.activeSheet != ActiveSheet.NONE && state.activeSheet != ActiveSheet.RESOURCE_INSPECTOR) {
                    state.sheetBackStack + state.activeSheet
                } else state.sheetBackStack
                state.copy(
                    activeSheet = ActiveSheet.RESOURCE_INSPECTOR,
                    sheetBackStack = stack,
                    isLoadingResources = true,
                    resourceInfo = null
                )
            }
        } else {
            _uiState.update { it.copy(isLoadingResources = true, resourceInfo = null) }
        }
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
        _uiState.update { it.copy(isElementPickerActive = activate, elementInspectionCandidate = null) }
        if (activate) {
            vendor.executeScript(wv, InPageProtectionScriptBuilder.buildEnhancedPickerScript(popupEngine.sessionToken()))
            showStatus("Tap any ad or element on the page to inspect & preview hiding")
        } else {
            vendor.executeScript(wv, InPageProtectionScriptBuilder.buildCancelPreviewScript())
            showStatus("Element inspection cancelled")
        }
    }

    private fun onAdElementPicked(selector: String) {
        val tab = _uiState.value.activeTab ?: return
        val clean = selector.trim()
        if (clean.isBlank() || clean == "*" || clean == "html" || clean == "body") {
            showStatus("Refusing unrestricted global selector")
            _uiState.update { it.copy(isElementPickerActive = false) }
            return
        }
        val host = tab.domain
        _uiState.update {
            it.copy(
                isElementPickerActive = false,
                elementInspectionCandidate = ElementInspectionCandidate(
                    host = host,
                    selector = clean,
                    tagName = clean.substringBefore('#').substringBefore('.').ifBlank { "element" },
                    origin = host,
                    attributesSummary = "selector=$clean"
                )
            )
        }
    }

    fun startElementInspectionFromSheet() {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome) {
            showStatus("Open a webpage first to inspect elements")
            return
        }
        dismissAllSheets()
        val wv = webViews[tab.id] ?: return
        _uiState.update { it.copy(isElementPickerActive = true, elementInspectionCandidate = null) }
        vendor.executeScript(wv, InPageProtectionScriptBuilder.buildEnhancedPickerScript(popupEngine.sessionToken()))
        showStatus("Tap an element to preview hiding & create a site rule")
    }

    fun confirmElementInspectionRule() {
        val candidate = _uiState.value.elementInspectionCandidate ?: return
        val host = candidate.host.trim().lowercase().removePrefix("www.")
        val selector = candidate.selector.trim()
        if (host.isBlank() || selector.isBlank() || selector == "*" || selector == "html" || selector == "body") {
            cancelElementInspection()
            showStatus("Only domain-scoped selectors can be saved")
            return
        }
        _uiState.value.activeTab?.id?.let { activeId ->
            webViews[activeId]?.let { vendor.executeScript(it, InPageProtectionScriptBuilder.buildConfirmPreviewHideScript()) }
        }
        _uiState.update { it.copy(elementInspectionCandidate = null) }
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
        popupEngine.recordActionCompleted(
            category = ProtectionCategory.IN_PAGE_AD,
            originHost = host,
            destinationHost = candidate.origin.ifBlank { host },
            destinationUrl = "https://$host/",
            reason = "Manual element inspection rule ($selector)",
            classification = AdClassification.CONFIRMED_AD,
            result = "Hidden & Saved"
        )
        showStatus("Hidden on $host: $selector")
    }

    fun cancelElementInspection() {
        _uiState.value.activeTab?.id?.let { activeId ->
            webViews[activeId]?.let { vendor.executeScript(it, InPageProtectionScriptBuilder.buildCancelPreviewScript()) }
        }
        _uiState.update { it.copy(elementInspectionCandidate = null, isElementPickerActive = false) }
    }

    fun restoreHiddenElementsOnCurrentPage() {
        val tab = _uiState.value.activeTab ?: return
        val wv = webViews[tab.id] ?: return
        wv.evaluateJavascript(InPageProtectionScriptBuilder.buildRestoreScript()) { raw ->
            val restored = raw?.trim()?.toIntOrNull() ?: 0
            showStatus(
                if (restored > 0) "Restored $restored hidden element${if (restored == 1) "" else "s"} on this page"
                else "No hidden elements to restore on this page"
            )
        }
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
    fun retryDownload(entity: DownloadEntity) = downloadCoordinator.retryDownload(entity)
    fun cancelDownload(entity: DownloadEntity) = downloadCoordinator.cancelDownload(entity)
    fun setPreferredDownloadConnections(count: Int) {
        val clamped = count.coerceIn(1, com.example.downloads.DownloadEngineConfig.MAX_CONNECTIONS)
        downloadCoordinator.preferredConnections = clamped
        _uiState.update { it.copy(preferredDownloadConnections = clamped) }
        showStatus("Default download segments: $clamped")
    }
    fun setDownloadStorageMode(mode: com.example.downloads.storage.DownloadStorageMode) {
        viewModelScope.launch {
            repository.updateDownloadStorageConfig { it.copy(mode = mode) }
            showStatus("Download location set to ${mode.label}")
        }
    }

    fun setCustomDownloadTree(treeUri: Uri) {
        val persisted = downloadCoordinator.takePersistableTreePermission(treeUri)
        if (!persisted) {
            showStatus("Could not persist permission for selected folder. Please choose another directory.")
            return
        }
        val label = downloadCoordinator.formatTreeLabel(treeUri)
        viewModelScope.launch {
            repository.updateDownloadStorageConfig {
                com.example.downloads.storage.DownloadStorageConfig(
                    mode = com.example.downloads.storage.DownloadStorageMode.CUSTOM_SAF,
                    customTreeUri = treeUri.toString(),
                    customTreeLabel = label
                )
            }
            showStatus("Custom download folder saved: $label")
        }
    }

    fun restoreDefaultDownloadStorage() {
        viewModelScope.launch {
            repository.updateDownloadStorageConfig {
                it.copy(mode = com.example.downloads.storage.DownloadStorageMode.GROWZER_DEFAULT)
            }
            showStatus("Restored Default Growzer Storage")
        }
    }

    fun refreshDownloadStorageInfo(
        downloadsOverride: List<DownloadEntity>? = null,
        configOverride: com.example.downloads.storage.DownloadStorageConfig? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetDownloads = downloadsOverride ?: _uiState.value.downloads
            val info = if (configOverride != null) {
                downloadCoordinator.storageManager.inspectDestination(targetDownloads, configOverride)
            } else {
                downloadCoordinator.inspectStorage(targetDownloads)
            }
            _uiState.update { it.copy(downloadStorageInfo = info) }
        }
    }

    fun openDownloadDirectory() {
        if (!downloadCoordinator.openDownloadDirectory()) {
            showStatus("No File Manager available to open download directory")
        }
    }

    fun migrateLegacyDownloads() {
        if (_uiState.value.isMigratingDownloads) return
        val snapshotDownloads = _uiState.value.downloads
        _uiState.update { it.copy(isMigratingDownloads = true, lastMigrationSummary = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val summary = downloadCoordinator.migrateCompletedDownloads(snapshotDownloads)
            _uiState.update {
                it.copy(
                    isMigratingDownloads = false,
                    lastMigrationSummary = summary
                )
            }
            refreshDownloadStorageInfo()
            val msg = when {
                summary.totalCandidates == 0 -> "No legacy downloads to move"
                summary.failedCount == 0 -> "Moved ${summary.movedCount} file(s) successfully"
                else -> "Moved ${summary.movedCount}, failed ${summary.failedCount} (originals preserved)"
            }
            showStatus(msg)
        }
    }

    fun dismissMigrationSummary() {
        _uiState.update { it.copy(lastMigrationSummary = null) }
    }

    fun shareDownload(entity: DownloadEntity) {
        if (!downloadCoordinator.shareDownload(entity)) {
            showStatus("Cannot share ${entity.fileName}")
        }
    }
    fun openDownload(entity: DownloadEntity) {
        if (entity.localPath.startsWith("content://", ignoreCase = true)) {
            openLocalUri(rawUri = entity.localPath, sourceHint = LocalFileSourceType.SAF_PICKER)
            return
        }
        val file = File(entity.localPath)
        if (!file.exists()) {
            showStatus("File missing: ${entity.fileName}")
            return
        }
        val localResult = localFileResolver.resolve(file.toURI().toString())
        if (localResult is LocalFileAccessResult.Ready) {
            openLocalUri(rawUri = file.toURI().toString(), sourceHint = LocalFileSourceType.FILE_URI)
            return
        }
        if (!downloadCoordinator.openDownload(entity)) {
            showStatus("No app available to open ${entity.fileName}")
        }
    }
    fun deleteDownload(entity: DownloadEntity) {
        downloadCoordinator.removeFromHistory(entity, deleteFile = true)
    }
    private fun recordNetworkLogEvent(entry: NetworkLogEntry) {
        _uiState.update { state ->
            state.copy(networkLog = (listOf(entry) + state.networkLog).take(150))
        }
    }

    fun clearNetworkLog() {
        _uiState.update { it.copy(networkLog = emptyList(), totalRequestsObserved = 0) }
    }

    // ---------------- Intelligent Popup Ads Blocking Agent ----------------

    fun handlePopupRequest(
        originUrl: String,
        destinationUrl: String,
        isUserGesture: Boolean,
        isDialog: Boolean = false,
        eventTypeOverride: PopupEventType? = null,
        openInForeground: Boolean = true
    ) {
        if (UserscriptParser.isUserscriptUrl(destinationUrl)) {
            fetchUserscriptForReview(destinationUrl, detectRepoSourceType(destinationUrl))
            return
        }
        val decision = popupEngine.evaluate(
            originUrl = originUrl,
            destinationUrl = destinationUrl,
            isUserGesture = isUserGesture,
            isDialog = isDialog,
            eventTypeOverride = eventTypeOverride
        )
        when (decision.action) {
            PopupDecisionAction.ALLOW -> {
                if (openInForeground) {
                    val active = _uiState.value.activeTab
                    createNewTab(
                        url = destinationUrl,
                        isPrivate = active?.isPrivate == true,
                        parentTabId = active?.id
                    )
                } else {
                    openUrlInBackgroundTab(destinationUrl)
                }
            }
            PopupDecisionAction.BLOCK, PopupDecisionAction.ASK_USER -> {
                if (_uiState.value.popupConfig.notificationsEnabled) {
                    _uiState.update {
                        it.copy(
                            popupPrompt = PopupPromptState(
                                id = java.util.UUID.randomUUID().toString(),
                                originHost = UrlUtils.extractHost(originUrl).ifBlank { originUrl },
                                destinationUrl = destinationUrl,
                                destinationHost = UrlUtils.extractHost(destinationUrl).ifBlank { destinationUrl },
                                reason = decision.reason,
                                eventType = decision.eventType,
                                actionTaken = decision.action
                            )
                        )
                    }
                }
            }
        }
    }

    fun allowPopupOnce(prompt: PopupPromptState) {
        popupEngine.grantAllowOnce(prompt.originHost, prompt.destinationHost)
        _uiState.update { it.copy(popupPrompt = null) }
        val isRedirect = prompt.eventType == PopupEventType.AUTO_REDIRECT ||
            prompt.eventType == PopupEventType.REDIRECT_CHAIN ||
            prompt.eventType == PopupEventType.META_REFRESH
        if (isRedirect) {
            _uiState.value.activeTab?.id?.let { activeId ->
                webViews[activeId]?.loadUrl(prompt.destinationUrl)
            }
        } else {
            val active = _uiState.value.activeTab
            createNewTab(
                url = prompt.destinationUrl,
                isPrivate = active?.isPrivate == true,
                parentTabId = active?.id
            )
        }
    }

    fun alwaysAllowPopupDomain(prompt: PopupPromptState) {
        addPopupAllowlist(prompt.destinationHost)
        _uiState.update { it.copy(popupPrompt = null) }
        val isRedirect = prompt.eventType == PopupEventType.AUTO_REDIRECT ||
            prompt.eventType == PopupEventType.REDIRECT_CHAIN ||
            prompt.eventType == PopupEventType.META_REFRESH
        if (isRedirect) {
            _uiState.value.activeTab?.id?.let { activeId ->
                webViews[activeId]?.loadUrl(prompt.destinationUrl)
            }
        } else {
            val active = _uiState.value.activeTab
            createNewTab(
                url = prompt.destinationUrl,
                isPrivate = active?.isPrivate == true,
                parentTabId = active?.id
            )
        }
    }

    fun goBackFromRedirectPrompt() {
        _uiState.update { it.copy(popupPrompt = null) }
        goBack()
    }

    fun allowInPageCandidateAndLearn(prompt: PopupPromptState) {
        val sig = prompt.signature
        if (!sig.isNullOrBlank() && _uiState.value.popupConfig.localLearningEnabled) {
            updatePopupConfig { cfg ->
                cfg.copy(
                    learnedAllowedSignatures = (cfg.learnedAllowedSignatures + sig).take(200).toSet(),
                    learnedBlockedSignatures = cfg.learnedBlockedSignatures - sig
                )
            }
        }
        _uiState.update { it.copy(popupPrompt = null) }
        showStatus("Allowed on ${prompt.originHost}")
    }

    fun blockInPageCandidateAndLearn(prompt: PopupPromptState) {
        val sig = prompt.signature
        val host = prompt.originHost.trim().lowercase().removePrefix("www.")
        val selector = prompt.selector?.trim().orEmpty()
        if (!sig.isNullOrBlank() && _uiState.value.popupConfig.localLearningEnabled) {
            updatePopupConfig { cfg ->
                cfg.copy(
                    learnedBlockedSignatures = (cfg.learnedBlockedSignatures + sig).take(200).toSet(),
                    learnedAllowedSignatures = cfg.learnedAllowedSignatures - sig
                )
            }
        }
        if (selector.isNotBlank() && host.isNotBlank() && selector != "*" && selector != "html" && selector != "body") {
            _uiState.value.activeTab?.id?.let { activeId ->
                webViews[activeId]?.let { wv ->
                    val quoted = JSONObject.quote(selector)
                    vendor.executeScript(
                        wv,
                        "(function(){try{document.querySelectorAll($quoted).forEach(function(e){e.style.setProperty('display','none','important');});}catch(err){}})();"
                    )
                }
            }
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
            popupEngine.recordActionCompleted(
                category = ProtectionCategory.IN_PAGE_AD,
                originHost = host,
                destinationHost = prompt.destinationHost,
                destinationUrl = prompt.destinationUrl,
                reason = "Hidden & remembered locally ($selector)",
                classification = AdClassification.CONFIRMED_AD,
                result = "Removed"
            )
        }
        _uiState.update { it.copy(popupPrompt = null) }
        showStatus("Hidden & remembered for $host")
    }

    fun dismissPopupPrompt() {
        _uiState.update { it.copy(popupPrompt = null) }
    }

    fun updatePopupConfig(transform: (PopupConfig) -> PopupConfig) {
        viewModelScope.launch { settingsStore.updatePopupConfig(transform) }
    }

    fun updateDomainProtectionProfile(rawHost: String, profile: DomainProtectionProfile) {
        val clean = UrlUtils.extractHost(rawHost).ifBlank { rawHost }.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        updatePopupConfig { cfg ->
            cfg.copy(domainProfiles = cfg.domainProfiles + (clean to profile))
        }
    }

    fun resetDomainProtectionProfile(rawHost: String) {
        val clean = UrlUtils.extractHost(rawHost).ifBlank { rawHost }.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        updatePopupConfig { cfg ->
            cfg.copy(domainProfiles = cfg.domainProfiles - clean)
        }
        showStatus("Site profile reset for $clean")
    }

    fun addPopupAllowlist(rawDomain: String) {
        val clean = UrlUtils.extractHost(rawDomain).ifBlank { rawDomain }.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        updatePopupConfig { cfg ->
            cfg.copy(allowlist = cfg.allowlist + clean, blocklist = cfg.blocklist - clean)
        }
        showStatus("Allowed popups for $clean")
    }

    fun removePopupAllowlist(domain: String) {
        updatePopupConfig { it.copy(allowlist = it.allowlist - domain) }
    }

    fun addPopupBlocklist(rawDomain: String) {
        val clean = UrlUtils.extractHost(rawDomain).ifBlank { rawDomain }.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        updatePopupConfig { cfg ->
            cfg.copy(blocklist = cfg.blocklist + clean, allowlist = cfg.allowlist - clean)
        }
        showStatus("Blocked popups for $clean")
    }

    fun removePopupBlocklist(domain: String) {
        updatePopupConfig { it.copy(blocklist = it.blocklist - domain) }
    }

    fun clearPopupHistory() {
        popupEngine.clearHistory()
    }

    fun resetPopupRules() {
        viewModelScope.launch { settingsStore.updatePopupConfig { PopupConfig() } }
        popupEngine.clearHistory()
        showStatus("Protection rules & learned data reset")
    }

    private inner class GrowzerAdGuardBridge(
        private val tabId: String,
        private val webView: WebView
    ) {
        @JavascriptInterface
        fun reportAction(
            token: String,
            categoryId: String,
            classificationName: String,
            originHost: String,
            reason: String,
            result: String
        ) {
            if (!popupEngine.isValidToken(token)) return
            val category = ProtectionCategory.entries.firstOrNull { it.id == categoryId }
                ?: ProtectionCategory.IN_PAGE_AD
            val classification = runCatching { AdClassification.valueOf(classificationName) }
                .getOrDefault(AdClassification.HIGH_CONFIDENCE_AD)
            val safeHost = originHost.take(120).ifBlank { "unknown" }
            val safeReason = reason.take(220).ifBlank { "Multi-signal ad protection" }
            val safeResult = result.take(40).ifBlank { "Removed" }
            popupEngine.recordActionCompleted(
                category = category,
                originHost = safeHost,
                destinationHost = safeHost,
                destinationUrl = "https://$safeHost/",
                reason = safeReason,
                classification = classification,
                result = safeResult
            )
        }

        @JavascriptInterface
        fun promptUncertain(
            token: String,
            categoryId: String,
            selector: String,
            originHost: String,
            reason: String,
            signature: String
        ) {
            if (!popupEngine.isValidToken(token)) return
            val cfg = _uiState.value.popupConfig
            if (!cfg.notificationsEnabled) return
            val safeHost = originHost.take(120).ifBlank { "unknown" }
            val safeSelector = selector.take(120)
            val safeSig = signature.take(200)
            val eventType = when (categoryId) {
                "overlay" -> PopupEventType.OVERLAY
                "banner" -> PopupEventType.BANNER
                "click_layer" -> PopupEventType.CLICK_LAYER
                "video_ad" -> PopupEventType.VIDEO_AD
                else -> PopupEventType.IN_PAGE_AD
            }
            mainHandler.post {
                _uiState.update { state ->
                    if (state.activeTabId != tabId || state.popupPrompt != null) state
                    else state.copy(
                        popupPrompt = PopupPromptState(
                            id = java.util.UUID.randomUUID().toString(),
                            originHost = safeHost,
                            destinationUrl = "https://$safeHost/",
                            destinationHost = safeHost,
                            reason = reason.take(220),
                            eventType = eventType,
                            actionTaken = PopupDecisionAction.ASK_USER,
                            isInPageCandidate = true,
                            selector = safeSelector,
                            signature = safeSig
                        )
                    )
                }
            }
        }

        @JavascriptInterface
        fun reportMetaRefresh(token: String, originUrl: String, targetUrl: String) {
            if (!popupEngine.isValidToken(token)) return
            if (!targetUrl.startsWith("http://", true) && !targetUrl.startsWith("https://", true)) return
            val decision = popupEngine.evaluateRedirect(
                tabId = tabId,
                originUrl = originUrl,
                destinationUrl = targetUrl,
                isRedirect = true,
                hasGesture = false,
                isMetaRefresh = true
            )
            if (decision.action == PopupDecisionAction.BLOCK || decision.action == PopupDecisionAction.ASK_USER) {
                mainHandler.post {
                    webView.stopLoading()
                    val cfg = _uiState.value.popupConfig
                    if (cfg.notificationsEnabled && cfg.redirectNotifications) {
                        _uiState.update {
                            it.copy(
                                popupPrompt = PopupPromptState(
                                    id = java.util.UUID.randomUUID().toString(),
                                    originHost = UrlUtils.extractHost(originUrl).ifBlank { originUrl.take(80) },
                                    destinationUrl = targetUrl.take(500),
                                    destinationHost = UrlUtils.extractHost(targetUrl).ifBlank { targetUrl.take(80) },
                                    reason = decision.reason,
                                    eventType = PopupEventType.META_REFRESH,
                                    actionTaken = decision.action,
                                    canGoBack = webView.canGoBack()
                                )
                            )
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun onElementInspected(
            token: String,
            host: String,
            selector: String,
            tagName: String,
            origin: String,
            attrs: String
        ) {
            if (!popupEngine.isValidToken(token)) return
            val safeSelector = selector.trim().take(160)
            if (safeSelector.isBlank() || safeSelector == "*" || safeSelector == "html" || safeSelector == "body") {
                mainHandler.post {
                    _uiState.update { it.copy(isElementPickerActive = false) }
                    showStatus("Cannot create unrestricted global selector")
                }
                return
            }
            mainHandler.post {
                _uiState.update {
                    it.copy(
                        isElementPickerActive = false,
                        elementInspectionCandidate = ElementInspectionCandidate(
                            host = host.trim().lowercase().removePrefix("www.").take(120),
                            selector = safeSelector,
                            tagName = tagName.trim().take(32),
                            origin = origin.trim().take(120),
                            attributesSummary = attrs.trim().take(240),
                            previewHidden = true
                        )
                    )
                }
            }
        }
    }

    // ---------------- Customizable Browser Layout ----------------

    fun updateBrowserLayout(transform: (BrowserLayoutConfig) -> BrowserLayoutConfig) {
        viewModelScope.launch { settingsStore.updateBrowserLayoutConfig(transform) }
    }

    fun resetBrowserLayout() {
        viewModelScope.launch { settingsStore.updateBrowserLayoutConfig { BrowserLayoutConfig() } }
        showStatus("Browser layout reset to default")
    }

    // ---------------- Native Userscript Manager ----------------

    private fun detectRepoSourceType(url: String): UserscriptSourceType {
        val lower = url.lowercase()
        return when {
            lower.contains("greasyfork.org") -> UserscriptSourceType.GREASY_FORK
            lower.contains("openuserjs.org") -> UserscriptSourceType.OPEN_USER_JS
            lower.contains("scriptcat.org") -> UserscriptSourceType.SCRIPT_CAT
            else -> UserscriptSourceType.DIRECT_URL
        }
    }

    fun fetchUserscriptForReview(url: String, sourceType: UserscriptSourceType) {
        showStatus("Fetching userscript for review...")
        viewModelScope.launch {
            userscriptUpdater.fetchScriptCode(url).onSuccess { code ->
                val meta = UserscriptParser.parseMetadata(code)
                val existing = _uiState.value.userscripts.firstOrNull {
                    it.sourceUrl == url ||
                        (it.metadata.namespace == meta.namespace && it.metadata.name == meta.name)
                }
                _uiState.update {
                    it.copy(
                        pendingUserscriptInstall = PendingUserscriptInstall(
                            metadata = meta,
                            code = code,
                            sourceType = sourceType,
                            sourceUrl = url,
                            isUpdateForScriptId = existing?.id
                        )
                    )
                }
            }.onFailure { err ->
                showStatus("Failed to load script: ${err.message ?: "network error"}")
            }
        }
    }

    fun stageRawUserscriptForReview(rawCode: String, sourceType: UserscriptSourceType, sourceUrl: String?, editingId: String? = null) {
        val meta = UserscriptParser.parseMetadata(rawCode)
        _uiState.update {
            it.copy(
                pendingUserscriptInstall = PendingUserscriptInstall(
                    metadata = meta,
                    code = rawCode,
                    sourceType = sourceType,
                    sourceUrl = sourceUrl,
                    isUpdateForScriptId = editingId
                )
            )
        }
    }

    fun confirmUserscriptInstall(approvedPermissions: Set<UserscriptPermission>) {
        val pending = _uiState.value.pendingUserscriptInstall ?: return
        val existingId = pending.isUpdateForScriptId
        val nextList = if (existingId != null && _uiState.value.userscripts.any { it.id == existingId }) {
            _uiState.value.userscripts.map { existing ->
                if (existing.id == existingId) {
                    existing.copy(
                        metadata = pending.metadata,
                        code = pending.code,
                        sourceUrl = pending.sourceUrl ?: existing.sourceUrl,
                        grantedPermissions = approvedPermissions,
                        updatedAtMs = System.currentTimeMillis(),
                        availableVersion = null,
                        lastError = null
                    )
                } else existing
            }
        } else {
            val newRecord = UserscriptRecord(
                metadata = pending.metadata,
                code = pending.code,
                enabled = true,
                sourceType = pending.sourceType,
                sourceUrl = pending.sourceUrl,
                grantedPermissions = approvedPermissions
            )
            listOf(newRecord) + _uiState.value.userscripts
        }
        persistUserscripts(nextList)
        _uiState.update { it.copy(pendingUserscriptInstall = null) }
        showStatus("Saved userscript: ${pending.metadata.name}")
    }

    fun cancelUserscriptInstall() {
        _uiState.update { it.copy(pendingUserscriptInstall = null) }
    }

    fun toggleUserscript(scriptId: String, enabled: Boolean) {
        updateUserscriptRecord(scriptId) { it.copy(enabled = enabled) }
    }

    fun deleteUserscript(scriptId: String) {
        val next = _uiState.value.userscripts.filterNot { it.id == scriptId }
        userscriptStore.clearScriptStorage(scriptId)
        persistUserscripts(next)
        showStatus("Userscript removed")
    }

    fun clearUserscriptStorage(scriptId: String) {
        userscriptStore.clearScriptStorage(scriptId)
        showStatus("Script storage cleared")
    }

    fun toggleUserscriptPermission(scriptId: String, permission: UserscriptPermission, granted: Boolean) {
        updateUserscriptRecord(scriptId) { rec ->
            val perms = if (granted) rec.grantedPermissions + permission else rec.grantedPermissions - permission
            rec.copy(grantedPermissions = perms)
        }
    }

    fun updateUserscriptSettings(transform: (UserscriptSettings) -> UserscriptSettings) {
        viewModelScope.launch { settingsStore.updateUserscriptSettings(transform) }
    }

    fun addGlobalUserscriptDisabledHost(rawHost: String) {
        val clean = UrlUtils.extractHost(rawHost).ifBlank { rawHost }.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        updateUserscriptSettings { it.copy(disabledHosts = it.disabledHosts + clean) }
    }

    fun removeGlobalUserscriptDisabledHost(host: String) {
        updateUserscriptSettings { it.copy(disabledHosts = it.disabledHosts - host) }
    }

    fun checkAllUserscriptUpdates() {
        val list = _uiState.value.userscripts
        if (list.isEmpty()) return
        _uiState.update { it.copy(isCheckingScriptUpdates = true) }
        viewModelScope.launch {
            var updatesFound = 0
            val updatedList = list.map { script ->
                val result = userscriptUpdater.checkForUpdate(script)
                if (result.updated) updatesFound++
                script.copy(
                    lastUpdateCheckMs = System.currentTimeMillis(),
                    availableVersion = if (result.updated) result.latestVersion else null
                )
            }
            persistUserscripts(updatedList)
            _uiState.update { it.copy(isCheckingScriptUpdates = false) }
            showStatus(if (updatesFound > 0) "$updatesFound script update(s) available" else "All userscripts are up to date")
        }
    }

    fun downloadUserscriptUpdate(script: UserscriptRecord) {
        viewModelScope.launch {
            userscriptUpdater.downloadUpdate(script).onSuccess { pending ->
                _uiState.update { it.copy(pendingUserscriptInstall = pending) }
            }.onFailure { err ->
                showStatus("Update failed: ${err.message ?: "network error"}")
            }
        }
    }

    fun runUserscriptMenuCommand(cmd: UserscriptMenuCommand) {
        val activeWv = _uiState.value.activeTab?.let { webViews[it.id] } ?: return
        userscriptEngine.invokeMenuCommand(activeWv, cmd.scriptId, cmd.commandId)
        dismissAllSheets()
    }

    private fun updateUserscriptRecord(scriptId: String, transform: (UserscriptRecord) -> UserscriptRecord) {
        val next = _uiState.value.userscripts.map { if (it.id == scriptId) transform(it) else it }
        persistUserscripts(next)
    }

    private fun persistUserscripts(list: List<UserscriptRecord>) {
        userscriptEngine.updateState(list, _uiState.value.userscriptSettings)
        _uiState.update { it.copy(userscripts = list) }
        viewModelScope.launch(Dispatchers.IO) { userscriptStore.saveScripts(list) }
    }

    // ---------------- Native Picture-in-Picture & Fullscreen Video ----------------

    fun setPipSupported(supported: Boolean) {
        _uiState.update { it.copy(pipState = it.pipState.copy(isSupportedOnDevice = supported)) }
    }

    /**
     * Computes a screen-relative sourceRectHint for the active inline HTML5 video inside its WebView
     * so Android's PiP transition animates directly from the video frame itself.
     */
    fun computePipSourceRectHint(): android.graphics.Rect? {
        val pipState = _uiState.value.pipState
        if (pipState.isInPipMode || pipState.isCustomFullscreen) return null
        val wv = webViews[pipState.tabId] ?: return null
        if (wv.width <= 0 || wv.height <= 0 || !pipState.videoRect.isValid) return null
        val loc = IntArray(2)
        wv.getLocationOnScreen(loc)
        return com.example.video.PipParamsHelper.computeSourceRectHint(
            videoRect = pipState.videoRect,
            webViewLeftPx = loc[0],
            webViewTopPx = loc[1],
            webViewWidthPx = wv.width,
            webViewHeightPx = wv.height
        )
    }

    /**
     * Isolates only the actual playing HTML5 <video> element BEFORE entering native PiP
     * so Android's PiP window captures pure video (never the YouTube/browser UI).
     * Never moves, clones, reloads, or extracts streams from the video element.
     */
    fun prepareVideoForPipEntry(onResult: (Boolean) -> Unit) {
        val pipState = _uiState.value.pipState
        if (pipState.tabId.isBlank()) {
            onResult(false)
            return
        }
        if (_customVideoView.value != null || pipState.isCustomFullscreen) {
            enterVideoPipIsolation()
            onResult(true)
            return
        }
        val wv = webViews[pipState.tabId]
        if (wv == null) {
            onResult(false)
            return
        }
        vendor.executeScript(wv, VideoPipScriptBuilder.buildIsolateVideoScript()) { raw ->
            val ok = raw?.contains("ok") == true
            if (ok) {
                _uiState.update { s -> s.copy(pipState = s.pipState.copy(isVideoIsolated = true)) }
                // Wait briefly for WebView GPU compositor to paint the isolated video-only frame
                mainHandler.postDelayed({ onResult(true) }, 90L)
            } else {
                onResult(false)
            }
        }
    }

    /**
     * Idempotently applies pure-video CSS isolation on the active PiP tab's WebView.
     * Safe to invoke from onUserLeaveHint and onPictureInPictureModeChanged(true).
     */
    fun enterVideoPipIsolation() {
        val pipState = _uiState.value.pipState
        val wv = webViews[pipState.tabId] ?: return
        vendor.executeScript(wv, VideoPipScriptBuilder.buildIsolateVideoScript()) { raw ->
            if (raw?.contains("ok") == true) {
                _uiState.update { s -> s.copy(pipState = s.pipState.copy(isVideoIsolated = true)) }
            }
        }
    }

    /**
     * Removes pure-video CSS isolation and restores the exact original webpage layout and scroll position.
     */
    fun exitVideoPipIsolation() {
        val pipState = _uiState.value.pipState
        val wv = webViews[pipState.tabId]
        if (wv != null) {
            vendor.executeScript(wv, VideoPipScriptBuilder.buildRestorePageScript())
        }
        _uiState.update { s ->
            if (s.pipState.isVideoIsolated) {
                s.copy(pipState = s.pipState.copy(isVideoIsolated = false))
            } else s
        }
    }

    /**
     * Toggles playback on the actual playing <video> element from native Android PiP controls.
     */
    fun togglePipVideoPlayback() {
        val pipState = _uiState.value.pipState
        val wv = webViews[pipState.tabId] ?: return
        vendor.executeScript(wv, VideoPipScriptBuilder.buildTogglePlaybackScript()) { raw ->
            val nowPlaying = when {
                raw?.contains("playing") == true -> true
                raw?.contains("paused") == true -> false
                else -> pipState.isPlaying
            }
            _uiState.update { s ->
                if (s.pipState.tabId == pipState.tabId) {
                    s.copy(pipState = s.pipState.copy(isPlaying = nowPlaying))
                } else s
            }
        }
    }

    /**
     * Pauses the PiP video when the user explicitly dismisses the floating PiP window via Close (X).
     */
    fun pausePipVideo() {
        val pipState = _uiState.value.pipState
        val wv = webViews[pipState.tabId] ?: return
        vendor.executeScript(wv, VideoPipScriptBuilder.buildPausePlaybackScript())
        _uiState.update { s ->
            if (s.pipState.tabId == pipState.tabId) {
                s.copy(pipState = s.pipState.copy(isPlaying = false))
            } else s
        }
    }

    fun onPictureInPictureModeChanged(inPipMode: Boolean, shouldPauseOnExit: Boolean = false) {
        _uiState.update { state ->
            state.copy(
                isFloatingMenuOpen = if (inPipMode) false else state.isFloatingMenuOpen,
                activeSheet = if (inPipMode) ActiveSheet.NONE else state.activeSheet,
                pipState = state.pipState.copy(isInPipMode = inPipMode)
            )
        }
        if (inPipMode) {
            enterVideoPipIsolation()
        } else {
            exitVideoPipIsolation()
            if (shouldPauseOnExit) {
                pausePipVideo()
            }
        }
    }

    fun dismissPipChipForCurrentTab() {
        _uiState.update { it.copy(pipState = it.pipState.copy(isChipDismissedForTab = true)) }
    }

    fun exitCustomVideoFullscreen() {
        exitCustomVideoFullscreenInternal(invokeCallback = true)
    }

    private fun exitCustomVideoFullscreenInternal(invokeCallback: Boolean) {
        val cb = customVideoCallback
        val prevTabId = customVideoTabId
        customVideoCallback = null
        customVideoTabId = null
        _customVideoView.value = null
        if (invokeCallback) {
            runCatching { cb?.onCustomViewHidden() }
        }
        _uiState.update { state ->
            if (state.pipState.tabId == prevTabId || prevTabId == null) {
                state.copy(
                    pipState = state.pipState.copy(isCustomFullscreen = false)
                )
            } else {
                state
            }
        }
    }

    private fun clearPipVideoState() {
        _uiState.update { state ->
            state.copy(
                pipState = state.pipState.copy(
                    tabId = "",
                    hasActiveVideo = false,
                    isPlaying = false,
                    isCustomFullscreen = false,
                    isVideoIsolated = false,
                    isCrossOriginUnobservable = false,
                    isDrmProtected = false,
                    videoRect = PipVideoRect(),
                    isChipDismissedForTab = false
                )
            )
        }
    }

    private inner class GrowzerVideoPipBridge(
        private val tabId: String
    ) {
        @JavascriptInterface
        fun reportVideoState(
            token: String,
            hasVideo: Boolean,
            isPlaying: Boolean,
            videoWidth: Int,
            videoHeight: Int,
            isCrossOrigin: Boolean
        ) {
            reportVideoStateV2(
                token = token,
                hasVideo = hasVideo,
                isPlaying = isPlaying,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                isCrossOrigin = isCrossOrigin,
                isDrm = false,
                rectLeft = 0,
                rectTop = 0,
                rectRight = 0,
                rectBottom = 0,
                viewportWidth = 0,
                viewportHeight = 0
            )
        }

        @JavascriptInterface
        fun reportVideoStateV2(
            token: String,
            hasVideo: Boolean,
            isPlaying: Boolean,
            videoWidth: Int,
            videoHeight: Int,
            isCrossOrigin: Boolean,
            isDrm: Boolean,
            rectLeft: Int,
            rectTop: Int,
            rectRight: Int,
            rectBottom: Int,
            viewportWidth: Int,
            viewportHeight: Int
        ) {
            if (!pipTokenGuard.isValid(token)) return
            val safeW = if (videoWidth in 1..7680) videoWidth else 16
            val safeH = if (videoHeight in 1..7680) videoHeight else 9
            val rect = if (viewportWidth > 0 && viewportHeight > 0 && rectRight > rectLeft && rectBottom > rectTop) {
                PipVideoRect(
                    left = rectLeft.toFloat(),
                    top = rectTop.toFloat(),
                    right = rectRight.toFloat(),
                    bottom = rectBottom.toFloat(),
                    viewportWidth = viewportWidth.toFloat(),
                    viewportHeight = viewportHeight.toFloat()
                )
            } else {
                PipVideoRect()
            }
            mainHandler.post {
                if (webViews[tabId] == null) return@post
                updateTab(tabId) { it.copy(hasActiveVideo = hasVideo, isPlayingVideo = isPlaying) }
                _uiState.update { state ->
                    val current = state.pipState
                    // Don't overwrite an active PiP or custom fullscreen video session from an inactive background tab
                    val isOtherTabLocked = (current.isInPipMode || current.isCustomFullscreen) &&
                        current.tabId.isNotBlank() && current.tabId != tabId
                    if (isOtherTabLocked) {
                        state
                    } else if (state.activeTabId == tabId || current.tabId == tabId) {
                        val shouldResetDismiss = current.tabId != tabId || (!hasVideo && current.hasActiveVideo)
                        state.copy(
                            pipState = current.copy(
                                tabId = if (hasVideo || current.isCustomFullscreen) tabId else if (current.tabId == tabId) "" else current.tabId,
                                hasActiveVideo = hasVideo || (current.isCustomFullscreen && current.tabId == tabId),
                                isPlaying = isPlaying,
                                videoWidth = if (hasVideo && videoWidth > 0 && videoHeight > 0) safeW else current.videoWidth,
                                videoHeight = if (hasVideo && videoWidth > 0 && videoHeight > 0) safeH else current.videoHeight,
                                videoRect = if (!current.isInPipMode && rect.isValid) rect else current.videoRect,
                                isCrossOriginUnobservable = isCrossOrigin,
                                isDrmProtected = isDrm,
                                isChipDismissedForTab = if (shouldResetDismiss) false else current.isChipDismissedForTab
                            )
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (pendingStatsFlushCount.getAndSet(0) > 0) {
            val snap = adBlockEngine.snapshotStats()
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                runCatching { repository.savePrivacyStats(snap) }
            }
        }
        exitCustomVideoFullscreenInternal(invokeCallback = true)
        storageAccessManager.clearAllSessions()
        webViewDnsBridge.clear()
        tts?.shutdown()
        webViews.values.forEach { wv ->
            runCatching { wv.evaluateJavascript(VideoPipScriptBuilder.buildRestorePageScript(), null) }
            vendor.destroyView(wv)
        }
        webViews.clear()
    }
}
