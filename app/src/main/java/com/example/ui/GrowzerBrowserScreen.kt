package com.example.ui

import android.app.Activity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.ActiveSheet
import com.example.core.AddressBarPosition
import com.example.core.NavLayoutStyle
import com.example.menu.MenuRegistry
import com.example.ui.components.BottomBrowserBar
import com.example.ui.components.DesktopTabStrip
import com.example.ui.components.ElementInfoDialog
import com.example.ui.components.FloatingActionMenuOverlay
import com.example.ui.components.GrowzerAddressBar
import com.example.ui.components.GrowzerStartPage
import com.example.ui.components.WebContextMenuOverlay
import com.example.ui.components.WebViewContainer
import com.example.ui.sheets.AdBlockSettingsSheet
import com.example.ui.sheets.BlockRulesSheet
import com.example.ui.sheets.BookmarksSheet
import com.example.ui.sheets.BrowserLayoutSheet
import com.example.ui.sheets.ClearDataSheet
import com.example.ui.sheets.CustomizeMenuSheet
import com.example.ui.sheets.DnsDiagnosticsSheet
import com.example.ui.sheets.DownloadsSheet
import com.example.ui.sheets.FilterListsSheet
import com.example.ui.sheets.HistorySheet
import com.example.ui.sheets.HomepageCustomizeSheet
import com.example.ui.sheets.LocalFileViewerSheet
import com.example.ui.sheets.LocalOverlayBackState
import com.example.ui.sheets.MarkedAdsSheet
import com.example.ui.sheets.NetworkLogSheet
import com.example.ui.sheets.OverlayBackState
import com.example.ui.sheets.PopupProtectionSheet
import com.example.ui.sheets.PrivacyDashboardSheet
import com.example.ui.sheets.PrivateDnsSheet
import com.example.ui.sheets.QrScannerSheet
import com.example.ui.sheets.ResourceInspectorSheet
import com.example.ui.sheets.RuntimeInfoSheet
import com.example.ui.sheets.SavedPagesSheet
import com.example.ui.sheets.SettingsSheet
import com.example.ui.sheets.TabsSheet
import com.example.ui.sheets.ToolsHubSheet
import com.example.ui.sheets.UserAgentSheet
import com.example.ui.sheets.UserscriptInstallDialog
import com.example.ui.sheets.UserscriptsSheet
import com.example.ui.sheets.ViewSourceSheet
import com.example.ui.sheets.WhitelistSheet
import com.example.ui.sheets.ZoomSheet
import com.example.ui.theme.GrowzerThemeTokens
import com.example.userscripts.UserscriptSourceType
import com.example.viewmodel.BrowserViewModel
import kotlinx.coroutines.launch

@Composable
fun GrowzerBrowserScreen(
    viewModel: BrowserViewModel,
    onEnterPipRequest: () -> Boolean = { false }
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val customVideoView by viewModel.customVideoView.collectAsStateWithLifecycle()
    val colors = GrowzerThemeTokens.colors
    val context = LocalContext.current
    val activity = context as Activity
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val activeTab = state.activeTab
    val isPrivate = activeTab?.isPrivate == true
    val menuPages = remember(state) { MenuRegistry.resolvePages(state) }
    val sheetStateHolder = rememberSaveableStateHolder()
    val layoutConfig = state.layoutConfig
    val isBottomAddressBar = layoutConfig.addressBarPosition == AddressBarPosition.BOTTOM
    val openDocumentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.openLocalFileFromSaf(uri)
        }
    }
    val openDocumentTreeLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.setCustomDownloadTree(uri)
        }
    }

    val addressBarContent: @Composable () -> Unit = {
        GrowzerAddressBar(
            tab = activeTab,
            isFocused = state.isAddressBarFocused,
            draft = state.addressBarDraft,
            isPrivate = isPrivate,
            bookmarks = state.bookmarks,
            history = state.history,
            searchEngineName = state.settings.searchEngine.label,
            onFocusRequested = {
                val currentUrl = if (activeTab?.isHome != false) "" else activeTab.url
                viewModel.setAddressBarFocus(true, currentUrl)
            },
            onDraftChange = { viewModel.updateAddressBarDraft(it) },
            onSubmit = { viewModel.navigateToInput(it) },
            onCancelFocus = { viewModel.setAddressBarFocus(false) },
            onReloadOrStop = { viewModel.reloadOrStop() },
            onOpenNetworkLog = { viewModel.openSheet(ActiveSheet.NETWORK_LOG) },
            showReloadButton = layoutConfig.showReloadButton,
            addressBarWidthPercent = layoutConfig.addressBarWidthPercent,
            addressBarAlignment = layoutConfig.addressBarAlignment,
            compactMode = layoutConfig.navLayoutStyle == NavLayoutStyle.COMPACT,
            isBottomPlacement = isBottomAddressBar
        )
    }

    LaunchedEffect(state.statusMessage, state.statusActionLabel, state.statusActionTabId) {
        val msg = state.statusMessage
        if (!msg.isNullOrBlank()) {
            val actionLabel = state.statusActionLabel
            val actionTabId = state.statusActionTabId
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = actionLabel,
                duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && !actionTabId.isNullOrBlank()) {
                viewModel.selectTab(actionTabId)
            }
            viewModel.clearStatusMessage()
        }
    }

    // True Picture-in-Picture presentation: show only the isolated video surface with zero browser chrome
    if (state.pipState.isInPipMode) {
        val pipTab = state.tabs.firstOrNull { it.id == state.pipState.tabId }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("pip_presentation_root")
        ) {
            val videoView = customVideoView
            if (videoView != null) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { container ->
                        val current = if (container.childCount > 0) container.getChildAt(0) else null
                        if (current !== videoView) {
                            container.removeAllViews()
                            (videoView.parent as? ViewGroup)?.removeView(videoView)
                            container.addView(
                                videoView,
                                FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (pipTab != null && !pipTab.isHome) {
                WebViewContainer(
                    tab = pipTab,
                    viewModel = viewModel
                )
            }
        }
        return
    }

    // Proper Back Navigation across overlays, context menu, menus, fullscreen video, find-in-page, and WebView history
    BackHandler(enabled = true) {
        when {
            customVideoView != null -> viewModel.exitCustomVideoFullscreen()
            state.pendingUserscriptInstall != null -> viewModel.cancelUserscriptInstall()
            state.elementInspectionCandidate != null -> viewModel.cancelElementInspection()
            state.elementInfoDialog != null -> viewModel.dismissElementInfo()
            state.contextMenuTarget != null -> viewModel.dismissContextMenu()
            state.activeSheet != ActiveSheet.NONE -> viewModel.closeSheet()
            state.isFloatingMenuOpen -> viewModel.dismissFloatingMenu()
            state.isAddressBarFocused -> viewModel.setAddressBarFocus(false)
            state.findInPage.isActive -> viewModel.closeFindInPage()
            state.isFullScreen -> viewModel.executeMenuAction("full_screen", activity)
            viewModel.goBack() -> Unit
            else -> activity.finish()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isPrivate) colors.incognitoBg else colors.bg)
    ) {
        val isExpanded = maxWidth >= 600.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Chrome (hidden in immersive full screen)
            AnimatedVisibility(visible = !state.isFullScreen) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    if (isExpanded && state.tabs.isNotEmpty()) {
                        DesktopTabStrip(
                            tabs = state.tabs,
                            activeTabId = state.activeTabId,
                            onSelectTab = { viewModel.selectTab(it) },
                            onCloseTab = { viewModel.closeTab(it) },
                            onNewTab = { viewModel.createNewTab(isPrivate = false) }
                        )
                    }

                    if (!isBottomAddressBar && layoutConfig.addressBarVisible) {
                        addressBarContent()
                    }

                    // Find in page bar
                    AnimatedVisibility(visible = state.findInPage.isActive) {
                        Surface(
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                OutlinedTextField(
                                    value = state.findInPage.query,
                                    onValueChange = { viewModel.findInPage(it) },
                                    placeholder = { Text("Find in page") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (state.findInPage.totalMatches > 0) {
                                        "${state.findInPage.activeMatchOrdinal + 1}/${state.findInPage.totalMatches}"
                                    } else "0/0",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
                                )
                                IconButton(onClick = { viewModel.findNext(false) }) {
                                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous match")
                                }
                                IconButton(onClick = { viewModel.findNext(true) }) {
                                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next match")
                                }
                                IconButton(onClick = { viewModel.closeFindInPage() }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Close find")
                                }
                            }
                        }
                    }

                    // Active Element Picker banner
                    AnimatedVisibility(visible = state.isElementPickerActive) {
                        Surface(
                            color = colors.warning.copy(alpha = 0.2f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Tap any webpage element to hide & save a block rule.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.warning,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { viewModel.executeMenuAction("mark_as_ad", activity) }) {
                                    Text("Cancel", color = colors.warning)
                                }
                            }
                        }
                    }
                }
            }

            // Main Viewport — Runtime Check or Start Page or Native Android System WebView
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (state.runtimeReport?.isRuntimeAvailable == false && activeTab?.isHome == false) {
                    RuntimeUnavailableView(
                        message = state.runtimeReport?.missingDependencyMessage
                            ?: "Android System WebView is unavailable on this device."
                    )
                } else if (activeTab == null || activeTab.isHome) {
                    GrowzerStartPage(
                        isPrivate = isPrivate,
                        searchEngine = state.settings.searchEngine,
                        config = state.homepageConfig,
                        shortcuts = state.shortcuts,
                        bookmarks = state.bookmarks,
                        history = state.history,
                        totalBlocked = state.totalBlockedRequests,
                        markedAdsCount = state.markedAds.size,
                        runtimeReport = state.runtimeReport,
                        onSearchTap = { viewModel.setAddressBarFocus(true, "") },
                        onOpenUrl = { viewModel.navigateToInput(it) },
                        onScanQr = { viewModel.openSheet(ActiveSheet.QR_SCANNER) },
                        onOpenRuntimeInfo = { viewModel.openSheet(ActiveSheet.RUNTIME_INFO) },
                        onOpenCustomize = { viewModel.openSheet(ActiveSheet.HOMEPAGE_CUSTOMIZE) },
                        onOpenMarkedAds = { viewModel.openSheet(ActiveSheet.MARKED_ADS) },
                        onUpsertShortcut = { viewModel.upsertShortcut(it) },
                        onDeleteShortcut = { viewModel.deleteShortcut(it) },
                        onReorderShortcuts = { from, to -> viewModel.reorderShortcuts(from, to) }
                    )
                } else {
                    WebViewContainer(
                        tab = activeTab,
                        viewModel = viewModel
                    )
                }

                // Contextual, dismissible PiP action chip when a compatible HTML5 video is actively playing
                androidx.compose.animation.AnimatedVisibility(
                    visible = customVideoView == null &&
                        state.pipState.shouldShowFloatingChip &&
                        activeTab != null &&
                        !activeTab.isHome &&
                        state.pipState.tabId == activeTab.id &&
                        state.activeSheet == ActiveSheet.NONE &&
                        !state.isFloatingMenuOpen,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                ) {
                    Surface(
                        color = colors.surface.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("video_pip_action_chip")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onEnterPipRequest() }) {
                                Icon(
                                    imageVector = Icons.Outlined.PictureInPictureAlt,
                                    contentDescription = stringResource(R.string.cd_enter_pip),
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("PiP", color = colors.accent)
                            }
                            IconButton(onClick = { viewModel.dismissPipChipForCurrentTab() }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_dismiss_pip),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Exit Full Screen Floating Chip
                if (state.isFullScreen && customVideoView == null) {
                    Surface(
                        color = colors.surface.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(16.dp)
                    ) {
                        IconButton(onClick = { viewModel.executeMenuAction("full_screen", activity) }) {
                            Icon(
                                imageVector = Icons.Outlined.FullscreenExit,
                                contentDescription = "Exit full screen",
                                tint = colors.accent
                            )
                        }
                    }
                }
            }

            // Minimal Bottom Navigation Bar (hidden in full screen) — shifts above keyboard via imePadding()
            AnimatedVisibility(visible = !state.isFullScreen) {
                BottomBrowserBar(
                    canGoBack = activeTab?.canGoBack == true || activeTab?.isHome == false,
                    canGoForward = activeTab?.canGoForward == true,
                    tabCount = state.tabs.size,
                    backgroundTabPulseCount = state.backgroundTabPulseCount,
                    isPrivate = isPrivate,
                    isMenuOpen = state.isFloatingMenuOpen,
                    layoutConfig = layoutConfig,
                    onBack = { viewModel.goBack() },
                    onForward = { viewModel.goForward() },
                    onMenuToggle = { viewModel.toggleFloatingMenu() },
                    onTabsClick = { viewModel.openSheet(ActiveSheet.TABS) },
                    onHome = { viewModel.goHome() },
                    onBookmarksClick = { viewModel.openSheet(ActiveSheet.BOOKMARKS) },
                    addressBarSlot = if (isBottomAddressBar && layoutConfig.addressBarVisible) addressBarContent else null,
                    modifier = Modifier.imePadding()
                )
            }
        }

        // Signature Floating 3-Page × 5×2 Action Menu Overlay
        FloatingActionMenuOverlay(
            visible = state.isFloatingMenuOpen,
            pages = menuPages,
            currentPage = state.floatingMenuPage,
            isPrivate = isPrivate,
            onPageChange = { viewModel.setFloatingMenuPage(it) },
            onActionClick = { action ->
                if (action.isEnabled) {
                    viewModel.executeMenuAction(action.definition.id, activity)
                } else {
                    viewModel.dismissFloatingMenu()
                    viewModel.showStatus(action.disabledReason ?: "Action unavailable")
                }
            },
            onDismiss = { viewModel.dismissFloatingMenu() }
        )

        // Adaptive Dark Long-Press Web Context Menu Overlay
        WebContextMenuOverlay(
            target = state.contextMenuTarget,
            canGoBack = activeTab?.canGoBack == true || activeTab?.isHome == false,
            canGoForward = activeTab?.canGoForward == true,
            isDesktopMode = activeTab?.isDesktopMode == true,
            onAction = { actionId -> viewModel.handleContextMenuAction(actionId, activity) },
            onDismiss = { viewModel.dismissContextMenu() }
        )

        // Overlay Screens / Sheets with real back-stack & SaveableStateHolder restoration
        val overlayBackState = remember(state.sheetBackStack.size) {
            OverlayBackState(
                canNavigateBack = state.sheetBackStack.isNotEmpty(),
                onBack = { viewModel.closeSheet() },
                onDismissAll = { viewModel.dismissAllSheets() }
            )
        }
        CompositionLocalProvider(LocalOverlayBackState provides overlayBackState) {
            if (state.activeSheet != ActiveSheet.NONE) {
                sheetStateHolder.SaveableStateProvider(key = state.activeSheet.name) {
                    when (state.activeSheet) {
                        ActiveSheet.TABS -> TabsSheet(
                            tabs = state.tabs,
                            activeTabId = state.activeTabId,
                            closedCount = state.closedTabsStack.size,
                            onSelectTab = { viewModel.selectTab(it) },
                            onCloseTab = { viewModel.closeTab(it) },
                            onDuplicateTab = { viewModel.duplicateTab(it) },
                            onReorderTab = { isPriv, from, to -> viewModel.reorderTab(isPriv, from, to) },
                            onMoveTabToStart = { viewModel.moveTabToBeginning(it) },
                            onMoveTabToEnd = { viewModel.moveTabToEnd(it) },
                            onOpenUrlInOtherMode = { viewModel.openUrlInOtherMode(it) },
                            onNewTab = { priv -> viewModel.createNewTab(isPrivate = priv) },
                            onRestoreClosed = { viewModel.restoreLastClosedTab() },
                            onCloseAllPrivate = { viewModel.closeAllPrivateTabs() },
                            onClose = { viewModel.closeSheet() }
                        )

                        ActiveSheet.BOOKMARKS -> BookmarksSheet(
                            bookmarks = state.bookmarks,
                            onOpenUrl = { url ->
                                viewModel.navigateToInput(url)
                                viewModel.dismissAllSheets()
                            },
                            onAddOrUpdate = { viewModel.addOrUpdateBookmark(it) },
                            onDelete = { viewModel.deleteBookmark(it) },
                            onExportJson = {
                                scope.launch {
                                    val json = viewModel.repository.exportBookmarksJson(state.bookmarks)
                                    clipboard.setText(AnnotatedString(json))
                                    viewModel.showStatus("Bookmarks JSON copied to clipboard")
                                }
                            },
                            onImportJson = { raw ->
                                scope.launch {
                                    try {
                                        val count = viewModel.repository.importBookmarksJson(raw)
                                        viewModel.showStatus("Imported $count bookmarks")
                                    } catch (_: Exception) {
                                        viewModel.showStatus("Invalid bookmarks JSON format")
                                    }
                                }
                            },
                            onClose = { viewModel.closeSheet() }
                        )

                        ActiveSheet.HISTORY -> HistorySheet(
                            history = state.history,
                            onOpenUrl = { url ->
                                viewModel.navigateToInput(url)
                                viewModel.dismissAllSheets()
                            },
                            onDeleteItem = { viewModel.deleteHistoryItem(it) },
                            onClearAll = { viewModel.clearHistory() },
                            onClose = { viewModel.closeSheet() }
                        )

            ActiveSheet.DOWNLOADS -> DownloadsSheet(
                downloads = state.downloads,
                liveSnapshots = state.downloadLiveSnapshots,
                preferredConnections = state.preferredDownloadConnections,
                storageConfig = state.downloadStorageConfig,
                storageInfo = state.downloadStorageInfo,
                isMigrating = state.isMigratingDownloads,
                migrationSummary = state.lastMigrationSummary,
                onPreferredConnectionsChange = { viewModel.setPreferredDownloadConnections(it) },
                onSelectStorageMode = { viewModel.setDownloadStorageMode(it) },
                onPickCustomDirectory = { openDocumentTreeLauncher.launch(null) },
                onRestoreDefaultStorage = { viewModel.restoreDefaultDownloadStorage() },
                onOpenDownloadDirectory = { viewModel.openDownloadDirectory() },
                onRefreshStorageInfo = { viewModel.refreshDownloadStorageInfo() },
                onMigrateLegacyDownloads = { viewModel.migrateLegacyDownloads() },
                onDismissMigrationSummary = { viewModel.dismissMigrationSummary() },
                onPause = { viewModel.pauseDownload(it) },
                onResume = { viewModel.resumeDownload(it) },
                onRetry = { viewModel.retryDownload(it) },
                onCancel = { viewModel.cancelDownload(it) },
                onOpen = { viewModel.openDownload(it) },
                onShare = { viewModel.shareDownload(it) },
                onDelete = { viewModel.deleteDownload(it) },
                onPickLocalFile = { openDocumentLauncher.launch(arrayOf("*/*")) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.SAVED_PAGES -> SavedPagesSheet(
                pages = state.savedPages,
                onOpen = { viewModel.openSavedPage(it) },
                onDelete = { viewModel.deleteSavedPage(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.SETTINGS -> SettingsSheet(
                settings = state.settings,
                runtimeReport = state.runtimeReport,
                onThemeChange = { viewModel.setThemeMode(it) },
                onAccentChange = { viewModel.setAccentPreset(it) },
                onSearchEngineChange = { viewModel.setSearchEngine(it) },
                onUpdateSettings = { viewModel.updateSettings(it) },
                onOpenSheet = { viewModel.openSheet(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.TOOLS -> ToolsHubSheet(
                totalBlocked = state.privacyStats.totalBlocked.toInt(),
                builtInRules = viewModel.adBlockEngine.ruleCount(),
                onOpenSheet = { viewModel.openSheet(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.VIEW_SOURCE -> ViewSourceSheet(
                url = activeTab?.url ?: "",
                source = state.pageSource,
                isLoading = state.isLoadingSource,
                onCopied = { viewModel.showStatus("HTML source copied") },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.RESOURCE_INSPECTOR -> ResourceInspectorSheet(
                info = state.resourceInfo,
                isLoading = state.isLoadingResources,
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.NETWORK_LOG -> NetworkLogSheet(
                entries = state.networkLog,
                totalBlocked = state.totalBlockedRequests,
                onClear = { viewModel.clearNetworkLog() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.USER_AGENT -> UserAgentSheet(
                currentCustomUa = activeTab?.customUserAgent,
                onApply = { viewModel.applyUserAgent(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.ZOOM -> ZoomSheet(
                currentZoomPercent = activeTab?.zoomPercent ?: 100,
                onZoomChange = { viewModel.setZoomPercent(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.CLEAR_DATA -> ClearDataSheet(
                onClear = { h, c, ca, p -> viewModel.clearSelectedData(h, c, ca, p) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.CUSTOMIZE_MENU -> CustomizeMenuSheet(
                savedConfigs = state.menuConfigs,
                onSave = { viewModel.saveMenuCustomization(it) },
                onReset = { viewModel.resetMenuCustomization() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.QR_SCANNER -> QrScannerSheet(
                onResult = { decoded ->
                    viewModel.closeSheet()
                    viewModel.navigateToInput(decoded)
                    viewModel.showStatus("QR scanned")
                },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.BLOCK_RULES -> BlockRulesSheet(
                rules = state.adBlockRules,
                builtInCount = viewModel.adBlockEngine.ruleCount(),
                onAddRule = { pattern, scope, type -> viewModel.addCustomBlockRule(pattern, scope, type) },
                onToggleRule = { id, en -> viewModel.setBlockRuleEnabled(id, en) },
                onDeleteRule = { viewModel.deleteBlockRule(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.RUNTIME_INFO -> RuntimeInfoSheet(
                report = state.runtimeReport,
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.HOMEPAGE_CUSTOMIZE -> HomepageCustomizeSheet(
                config = state.homepageConfig,
                settings = state.settings,
                onUpdateConfig = { viewModel.updateHomepageConfig(it) },
                onPickWallpaper = { viewModel.saveWallpaperFromUri(it) },
                onRemoveWallpaper = { viewModel.removeWallpaper() },
                onThemeChange = { viewModel.setThemeMode(it) },
                onSearchEngineChange = { viewModel.setSearchEngine(it) },
                onResetDefaults = { viewModel.resetHomepageDefaults() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.MARKED_ADS -> MarkedAdsSheet(
                markedAds = state.markedAds,
                onOpenUrl = { url ->
                    viewModel.navigateToInput(url)
                    viewModel.closeSheet()
                },
                onRemove = { viewModel.removeMarkedAd(it) },
                onClearAll = { viewModel.clearMarkedAds() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.PRIVACY_DASHBOARD -> PrivacyDashboardSheet(
                dnsConfig = state.dnsConfig,
                dnsStatus = state.dnsStatus,
                adBlockConfig = state.adBlockConfig,
                stats = state.privacyStats,
                activeHost = activeTab?.domain.orEmpty(),
                isCurrentSiteProtected = activeTab?.blockingDisabledForSite != true,
                isCurrentSiteWhitelisted = activeTab?.domain?.let { viewModel.adBlockEngine.isSiteWhitelisted(it) } == true,
                currentSiteBlockedCount = activeTab?.blockedCount ?: 0,
                totalRequestsObserved = state.totalRequestsObserved,
                localDnsFilterBlocks = state.dnsDiagnostics.localFilterBlocks,
                upstreamDnsFilterBlocks = state.dnsDiagnostics.upstreamFilterBlocks,
                webViewCoverage = state.dnsDiagnostics.webViewCoverage,
                onApplyPreset = { viewModel.applyPrivacyPreset(it) },
                onToggleCurrentSiteProtection = { viewModel.toggleCurrentSiteAdBlocking(temporary = false) },
                onOpenSheet = { viewModel.openSheet(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.PRIVATE_DNS -> PrivateDnsSheet(
                config = state.dnsConfig,
                status = state.dnsStatus,
                diagnostics = state.dnsDiagnostics,
                testResult = state.dnsTestResult,
                isTesting = state.isTestingDns,
                onUpdateConfig = { viewModel.updateDnsConfig(it) },
                onToggleDnsFilterCategory = { cat, en -> viewModel.toggleDnsFilterCategory(cat, en) },
                onAddCustomBlockedDomain = { viewModel.addDnsCustomBlockedDomain(it) },
                onRemoveCustomBlockedDomain = { viewModel.removeDnsCustomBlockedDomain(it) },
                onOpenDiagnostics = {
                    viewModel.refreshDnsDiagnostics()
                    viewModel.openSheet(ActiveSheet.DNS_DIAGNOSTICS)
                },
                onTestConnection = { viewModel.testDnsConnection() },
                onClearCache = { viewModel.clearDnsCache() },
                onResetConfig = { viewModel.resetDnsConfig() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.DNS_DIAGNOSTICS -> DnsDiagnosticsSheet(
                diagnostics = state.dnsDiagnostics,
                testResult = state.dnsTestResult,
                isTesting = state.isTestingDns,
                onRunProbe = { viewModel.testDnsConnection() },
                onRefresh = { viewModel.refreshDnsDiagnostics() },
                onClearCache = { viewModel.clearDnsCache() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.AD_BLOCK_SETTINGS -> AdBlockSettingsSheet(
                config = state.adBlockConfig,
                stats = state.privacyStats,
                onUpdateConfig = { viewModel.updateAdBlockConfig(it) },
                onToggleCategory = { cat, en -> viewModel.toggleFilterCategory(cat, en) },
                onUpdateAllFilters = { viewModel.updateAllFilterSubscriptions() },
                onClearFilterCache = { viewModel.clearFilterCache() },
                onResetSettings = { viewModel.resetAdBlockSettings() },
                onOpenSheet = { viewModel.openSheet(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.FILTER_LISTS -> FilterListsSheet(
                subscriptions = state.filterSubscriptions,
                isUpdating = state.isUpdatingFilters,
                onToggleSubscription = { id, en -> viewModel.toggleFilterSubscription(id, en) },
                onUpdateSingle = { viewModel.updateSingleFilterSubscription(it) },
                onUpdateAll = { viewModel.updateAllFilterSubscriptions() },
                onAddCustom = { name, url, cat -> viewModel.addCustomFilterSubscription(name, url, cat) },
                onDeleteCustom = { viewModel.deleteFilterSubscription(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.WHITELIST -> WhitelistSheet(
                whitelisted = state.whitelistedDomains,
                activeHost = activeTab?.domain.orEmpty(),
                onAddDomain = { domain, temp -> viewModel.addWhitelistedDomain(domain, temp) },
                onRemoveDomain = { viewModel.removeWhitelistedDomain(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.POPUP_PROTECTION -> PopupProtectionSheet(
                config = state.popupConfig,
                events = state.popupEvents,
                stats = state.protectionStats,
                adBlockConfig = state.adBlockConfig,
                activeHost = activeTab?.domain.orEmpty(),
                onUpdateConfig = { viewModel.updatePopupConfig(it) },
                onUpdateAdBlockConfig = { viewModel.updateAdBlockConfig(it) },
                onAddAllowlist = { viewModel.addPopupAllowlist(it) },
                onRemoveAllowlist = { viewModel.removePopupAllowlist(it) },
                onAddBlocklist = { viewModel.addPopupBlocklist(it) },
                onRemoveBlocklist = { viewModel.removePopupBlocklist(it) },
                onUpdateDomainProfile = { host, profile -> viewModel.updateDomainProtectionProfile(host, profile) },
                onResetDomainProfile = { viewModel.resetDomainProtectionProfile(it) },
                onStartElementInspection = { viewModel.startElementInspectionFromSheet() },
                onRestoreRemovedElements = { viewModel.restoreHiddenElementsOnCurrentPage() },
                onOpenSheet = { viewModel.openSheet(it) },
                onClearHistory = { viewModel.clearPopupHistory() },
                onResetRules = { viewModel.resetPopupRules() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.BROWSER_LAYOUT -> BrowserLayoutSheet(
                config = state.layoutConfig,
                onUpdateConfig = { viewModel.updateBrowserLayout(it) },
                onResetDefaults = { viewModel.resetBrowserLayout() },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.USERSCRIPTS -> UserscriptsSheet(
                scripts = state.userscripts,
                settings = state.userscriptSettings,
                menuCommands = state.userscriptMenuCommands,
                isCheckingUpdates = state.isCheckingScriptUpdates,
                onToggleScript = { id, en -> viewModel.toggleUserscript(id, en) },
                onDeleteScript = { viewModel.deleteUserscript(it) },
                onClearScriptStorage = { viewModel.clearUserscriptStorage(it) },
                onExportScript = { script ->
                    clipboard.setText(AnnotatedString(viewModel.userscriptStore.exportScript(script)))
                    viewModel.showStatus("Script copied to clipboard")
                },
                onSaveEditorScript = { editId, code ->
                    viewModel.stageRawUserscriptForReview(code, UserscriptSourceType.MANUAL, null, editId)
                },
                onImportFromUrl = { url -> viewModel.fetchUserscriptForReview(url, UserscriptSourceType.DIRECT_URL) },
                onImportRawCode = { raw, type, src -> viewModel.stageRawUserscriptForReview(raw, type, src) },
                onOpenRepoUrl = { url ->
                    viewModel.navigateToInput(url)
                    viewModel.dismissAllSheets()
                },
                onTogglePermission = { id, perm, granted -> viewModel.toggleUserscriptPermission(id, perm, granted) },
                onUpdateSettings = { viewModel.updateUserscriptSettings(it) },
                onAddGlobalDisabledHost = { viewModel.addGlobalUserscriptDisabledHost(it) },
                onRemoveGlobalDisabledHost = { viewModel.removeGlobalUserscriptDisabledHost(it) },
                onCheckAllUpdates = { viewModel.checkAllUserscriptUpdates() },
                onDownloadScriptUpdate = { viewModel.downloadUserscriptUpdate(it) },
                onRunMenuCommand = { viewModel.runUserscriptMenuCommand(it) },
                onClose = { viewModel.closeSheet() }
            )

            ActiveSheet.LOCAL_FILE_VIEWER -> {
                val viewerState = state.localViewerState
                if (viewerState != null) {
                    LocalFileViewerSheet(
                        viewerState = viewerState,
                        onOpenExternal = { uri, mime -> viewModel.openLocalExternally(uri, mime) },
                        onPickWithSaf = { openDocumentLauncher.launch(arrayOf("*/*")) },
                        onToggleHtmlJs = { enabled -> viewModel.toggleLocalHtmlJs(enabled) },
                        onSwitchMediaRenderer = { target -> viewModel.switchLocalMediaRenderer(target) },
                        onClose = { viewModel.closeSheet() }
                    )
                }
            }

            ActiveSheet.NONE -> Unit
                    }
                }
            }
        }

        // Element / Page / Image Information Dialog triggered from context menu
        state.elementInfoDialog?.let { info ->
            ElementInfoDialog(
                info = info,
                onCopyUrl = { url ->
                    clipboard.setText(AnnotatedString(url))
                    viewModel.showStatus("URL copied to clipboard")
                },
                onDismiss = { viewModel.dismissElementInfo() }
            )
        }

        // SSL Certificate Error Security Prompt
        state.sslPrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { viewModel.respondToSslPrompt(false) },
                icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = colors.danger) },
                title = { Text("Security Warning") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "This connection is not private.",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.danger
                        )
                        Text(prompt.errorDescription, style = MaterialTheme.typography.bodySmall)
                        Text(prompt.url, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.respondToSslPrompt(false) }) {
                        Text("Back to Safety", color = colors.accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.respondToSslPrompt(true) }) {
                        Text("Proceed Anyway", color = colors.danger)
                    }
                }
            )
        }

        // Element Inspection Preview & Domain-Scoped Rule Confirmation Dialog
        state.elementInspectionCandidate?.let { candidate ->
            AlertDialog(
                onDismissRequest = { viewModel.cancelElementInspection() },
                icon = { Icon(Icons.Outlined.TouchApp, contentDescription = null, tint = colors.accent) },
                title = { Text("Inspect Element") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Previewing hide rule for ${candidate.host.ifBlank { "this page" }} only (never global).",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Text("CSS Selector: ${candidate.selector}", style = MaterialTheme.typography.bodySmall)
                        Text("Tag: <${candidate.tagName}>", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                        Text("Origin: ${candidate.origin.ifBlank { candidate.host }}", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                        if (candidate.attributesSummary.isNotBlank()) {
                            Text(
                                "Attributes: ${candidate.attributesSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.confirmElementInspectionRule() },
                        modifier = Modifier.testTag("element_inspect_confirm_button")
                    ) {
                        Text("Block on Domain", color = colors.warning)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.cancelElementInspection() },
                        modifier = Modifier.testTag("element_inspect_cancel_button")
                    ) {
                        Text("Cancel", color = colors.textSecondary)
                    }
                }
            )
        }

        // Non-blocking Popup / Redirect / In-page Protection notification banner respecting Top/Bottom bar placement
        state.popupPrompt?.let { prompt ->
            Surface(
                color = colors.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(if (isBottomAddressBar) Alignment.TopCenter else Alignment.BottomCenter)
                    .then(
                        if (isBottomAddressBar) Modifier.statusBarsPadding().padding(top = 66.dp)
                        else Modifier.navigationBarsPadding().imePadding().padding(bottom = 72.dp)
                    )
                    .padding(horizontal = 14.dp)
                    .fillMaxWidth()
                    .testTag("popup_notification_banner")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (prompt.isInPageCandidate) {
                            "Uncertain ${prompt.eventType.label} on ${prompt.originHost}"
                        } else {
                            "${prompt.eventType.label} intercepted on ${prompt.originHost}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.warning
                    )
                    Text(
                        text = if (prompt.isInPageCandidate) {
                            "${prompt.selector.orEmpty()} • ${prompt.reason}"
                        } else {
                            "Destination: ${prompt.destinationHost} • ${prompt.reason}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        if (prompt.isInPageCandidate) {
                            TextButton(onClick = { viewModel.allowInPageCandidateAndLearn(prompt) }) {
                                Text("Allow", color = colors.accent)
                            }
                            TextButton(onClick = { viewModel.blockInPageCandidateAndLearn(prompt) }) {
                                Text("Hide & Remember", color = colors.warning)
                            }
                        } else {
                            if (prompt.canGoBack) {
                                TextButton(onClick = { viewModel.goBackFromRedirectPrompt() }) {
                                    Text("Go Back", color = colors.warning)
                                }
                            }
                            TextButton(onClick = { viewModel.dismissPopupPrompt() }) {
                                Text("Keep Blocked", color = colors.textSecondary)
                            }
                            TextButton(onClick = { viewModel.allowPopupOnce(prompt) }) {
                                Text("Allow Once", color = colors.accent)
                            }
                            TextButton(onClick = { viewModel.alwaysAllowPopupDomain(prompt) }) {
                                Text("Always Allow", color = colors.accent)
                            }
                        }
                    }
                }
            }
        }

        // Explicit Userscript Installation / Update Permission Review Dialog
        state.pendingUserscriptInstall?.let { pending ->
            UserscriptInstallDialog(
                pending = pending,
                onConfirm = { approved -> viewModel.confirmUserscriptInstall(approved) },
                onDismiss = { viewModel.cancelUserscriptInstall() }
            )
        }

        // WebView HTML5 Fullscreen Custom Video Overlay with native PiP toolbar
        customVideoView?.let { videoView ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .testTag("fullscreen_video_overlay")
            ) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { container ->
                        val current = if (container.childCount > 0) container.getChildAt(0) else null
                        if (current !== videoView) {
                            container.removeAllViews()
                            (videoView.parent as? ViewGroup)?.removeView(videoView)
                            container.addView(
                                videoView,
                                FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.pipState.isSupportedOnDevice) {
                            IconButton(
                                onClick = { onEnterPipRequest() },
                                modifier = Modifier.testTag("fullscreen_video_pip_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PictureInPictureAlt,
                                    contentDescription = stringResource(R.string.cd_enter_pip),
                                    tint = colors.accent
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.exitCustomVideoFullscreen() },
                            modifier = Modifier.testTag("fullscreen_video_exit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FullscreenExit,
                                contentDescription = stringResource(R.string.cd_exit_video_fullscreen),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = if (isBottomAddressBar) 128.dp else 68.dp, start = 16.dp, end = 16.dp)
        )
    }
}

@Composable
private fun RuntimeUnavailableView(message: String) {
    val colors = GrowzerThemeTokens.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = colors.warning, modifier = Modifier.size(48.dp))
            Text("Android System WebView Unavailable", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, textAlign = TextAlign.Center)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, textAlign = TextAlign.Center)
        }
    }
}
