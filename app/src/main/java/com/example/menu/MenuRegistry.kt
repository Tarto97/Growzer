package com.example.menu

import android.Manifest
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.ZoomIn
import com.example.core.BrowserUiState
import com.example.data.MenuConfigEntity
import com.example.ui.theme.ThemeMode
import com.example.vendor.VendorCapability

/**
 * Modular Menu Action Registry holding all 30 Growzer Floating Action Menu items
 * across 3 pages × 5 columns × 2 rows.
 * Separates declarative metadata & capability checks from UI and execution handlers.
 */
object MenuRegistry {

    val allActions: List<MenuActionDefinition> = listOf(
        // ---------------- PAGE 1 — BASIC BROWSING ----------------
        MenuActionDefinition(
            id = MenuActionIds.DAY_MODE,
            displayName = "Day Mode",
            icon = Icons.Outlined.LightMode,
            description = "Cycle Dark, Light, and System themes",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 0
        ),
        MenuActionDefinition(
            id = MenuActionIds.BOOKMARK,
            displayName = "Bookmark",
            icon = Icons.Outlined.Bookmarks,
            description = "Open bookmark manager and folders",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 1
        ),
        MenuActionDefinition(
            id = MenuActionIds.HISTORY,
            displayName = "History",
            icon = Icons.Outlined.History,
            description = "View and search browsing history",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 2
        ),
        MenuActionDefinition(
            id = MenuActionIds.DOWNLOADS,
            displayName = "Downloads",
            icon = Icons.Outlined.Download,
            description = "Manage active and completed downloads",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 3
        ),
        MenuActionDefinition(
            id = MenuActionIds.INCOGNITO,
            displayName = "Incognito",
            icon = Icons.Outlined.VisibilityOff,
            description = "Open a private isolated browsing tab",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 4,
            requiredCapabilities = setOf(VendorCapability.PRIVATE_COOKIES)
        ),
        MenuActionDefinition(
            id = MenuActionIds.SHARE,
            displayName = "Share",
            icon = Icons.Outlined.Share,
            description = "Share current webpage URL via Android share sheet",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 5,
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.ADD_BOOKMARK,
            displayName = "Add Mark",
            icon = Icons.Outlined.BookmarkAdd,
            description = "Save or remove current site in Bookmarks",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 6,
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.DESKTOP_MODE,
            displayName = "Desktop",
            icon = Icons.Outlined.DesktopWindows,
            description = "Request desktop viewport and User-Agent",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 7,
            requiredCapabilities = setOf(VendorCapability.USER_AGENT_OVERRIDE),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.TOOLS,
            displayName = "Tools",
            icon = Icons.Outlined.Build,
            description = "Open browser utilities and runtime diagnostics",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 8
        ),
        MenuActionDefinition(
            id = MenuActionIds.SETTINGS,
            displayName = "Settings",
            icon = Icons.Outlined.Settings,
            description = "Configure Growzer theme, search, privacy, and runtime",
            category = MenuCategory.BASIC,
            defaultPage = 0,
            defaultPosition = 9
        ),

        // ---------------- PAGE 2 — WEBPAGE TOOLS ----------------
        MenuActionDefinition(
            id = MenuActionIds.FIND_IN_PAGE,
            displayName = "Find",
            icon = Icons.Outlined.FindInPage,
            description = "Search text inside the current webpage",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 0,
            requiredCapabilities = setOf(VendorCapability.FIND_IN_PAGE),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.SAVE_PAGE,
            displayName = "Save Page",
            icon = Icons.Outlined.SaveAlt,
            description = "Save current webpage offline as WebArchive",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 1,
            requiredCapabilities = setOf(VendorCapability.SAVE_ARCHIVE),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.SAVED_PAGES,
            displayName = "Saved",
            icon = Icons.Outlined.FolderSpecial,
            description = "Browse offline saved webpages",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 2
        ),
        MenuActionDefinition(
            id = MenuActionIds.TRANSLATE,
            displayName = "Translate",
            icon = Icons.Outlined.Translate,
            description = "Open current webpage in web translator",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 3,
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.VIEW_SOURCE,
            displayName = "Source",
            icon = Icons.Outlined.Code,
            description = "Inspect rendered HTML source of current page",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 4,
            requiredCapabilities = setOf(VendorCapability.JAVASCRIPT),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.FULL_SCREEN,
            displayName = "Full Screen",
            icon = Icons.Outlined.Fullscreen,
            description = "Toggle immersive full-screen browsing",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 5
        ),
        MenuActionDefinition(
            id = MenuActionIds.SHOW_IMAGES,
            displayName = "Images",
            icon = Icons.Outlined.Image,
            description = "Toggle image loading to save data",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 6,
            requiredCapabilities = setOf(VendorCapability.IMAGE_TOGGLE),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.RESOURCE_INSPECTOR,
            displayName = "Resources",
            icon = Icons.Outlined.Memory,
            description = "Inspect page DOM, scripts, stylesheets, and load timing",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 7,
            requiredCapabilities = setOf(VendorCapability.JAVASCRIPT),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.USER_AGENT,
            displayName = "User-Agent",
            icon = Icons.Outlined.PersonOutline,
            description = "Switch or customize browser User-Agent string",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 8,
            requiredCapabilities = setOf(VendorCapability.USER_AGENT_OVERRIDE)
        ),
        MenuActionDefinition(
            id = MenuActionIds.NETWORK_LOG,
            displayName = "Net Log",
            icon = Icons.Outlined.NetworkCheck,
            description = "Inspect intercepted, loaded, and blocked requests",
            category = MenuCategory.WEBPAGE,
            defaultPage = 1,
            defaultPosition = 9
        ),

        // ---------------- PAGE 3 — ADVANCED TOOLS ----------------
        MenuActionDefinition(
            id = MenuActionIds.SCAN_QR,
            displayName = "Scan QR",
            icon = Icons.Outlined.QrCodeScanner,
            description = "Scan URLs with the native camera",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 0,
            requiredPermission = Manifest.permission.CAMERA
        ),
        MenuActionDefinition(
            id = MenuActionIds.ADD_TO_HOME,
            displayName = "Shortcut",
            icon = Icons.Outlined.AddToHomeScreen,
            description = "Pin current website to Android home screen",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 1,
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.READ_ALOUD,
            displayName = "Read Aloud",
            icon = Icons.Outlined.RecordVoiceOver,
            description = "Speak webpage text using OS Text-to-Speech",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 2,
            requiredCapabilities = setOf(VendorCapability.JAVASCRIPT),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.PRINT_PDF,
            displayName = "Print/PDF",
            icon = Icons.Outlined.Print,
            description = "Print or export webpage to PDF via Android PrintManager",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 3,
            requiredCapabilities = setOf(VendorCapability.PRINT_PDF),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.ORIENTATION,
            displayName = "Rotate",
            icon = Icons.Outlined.ScreenRotation,
            description = "Cycle Auto, Portrait, and Landscape orientation",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 4
        ),
        MenuActionDefinition(
            id = MenuActionIds.DISABLE_BLOCKING,
            displayName = "Blocking",
            icon = Icons.Outlined.Shield,
            description = "Toggle ad and tracker blocking for the current site",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 5,
            requiredCapabilities = setOf(VendorCapability.REQUEST_INTERCEPTION),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.MARK_AS_AD,
            displayName = "Mark Ad",
            icon = Icons.Outlined.ReportProblem,
            description = "Tap any webpage element to hide and save a block rule",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 6,
            requiredCapabilities = setOf(VendorCapability.JAVASCRIPT),
            requiresActiveWebpage = true
        ),
        MenuActionDefinition(
            id = MenuActionIds.ZOOM,
            displayName = "Zoom",
            icon = Icons.Outlined.ZoomIn,
            description = "Adjust webpage zoom scale",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 7,
            requiredCapabilities = setOf(VendorCapability.ZOOM_CONTROL)
        ),
        MenuActionDefinition(
            id = MenuActionIds.CLEAR_DATA,
            displayName = "Clear Data",
            icon = Icons.Outlined.CleaningServices,
            description = "Clear cookies, cache, history, or site storage",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 8
        ),
        MenuActionDefinition(
            id = MenuActionIds.CUSTOMIZE_MENU,
            displayName = "Customize",
            icon = Icons.Outlined.Tune,
            description = "Rearrange, hide, and organize floating menu actions",
            category = MenuCategory.ADVANCED,
            defaultPage = 2,
            defaultPosition = 9
        )
    )

    private val byId = allActions.associateBy { it.id }

    fun getDefaultConfigs(): List<MenuConfigEntity> = allActions.map {
        MenuConfigEntity(
            actionId = it.id,
            pageIndex = it.defaultPage,
            positionIndex = it.defaultPosition,
            isVisible = true
        )
    }

    fun resolvePages(state: BrowserUiState): List<List<ResolvedMenuAction>> {
        val activeTab = state.activeTab
        val onWebpage = activeTab != null && !activeTab.isHome
        val capabilities = state.runtimeReport?.vendors
            ?.firstOrNull { it.isActive }
            ?.capabilities
            ?: VendorCapability.entries.toSet()

        val configMap = state.menuConfigs.associateBy { it.actionId }

        val resolved = allActions.map { def ->
            val cfg = configMap[def.id]
            val page = (cfg?.pageIndex ?: def.defaultPage).coerceIn(0, 2)
            val pos = cfg?.positionIndex ?: def.defaultPosition
            val visible = cfg?.isVisible ?: true

            val missingCap = def.requiredCapabilities.firstOrNull { it !in capabilities }
            val disabledReason = when {
                missingCap != null -> "${missingCap.label} unsupported by current runtime"
                def.requiresActiveWebpage && !onWebpage -> "Open a webpage first"
                else -> null
            }

            val isActive = when (def.id) {
                MenuActionIds.DAY_MODE -> state.settings.themeMode == ThemeMode.LIGHT
                MenuActionIds.INCOGNITO -> state.isPrivateSessionActive
                MenuActionIds.ADD_BOOKMARK -> state.isActiveUrlBookmarked
                MenuActionIds.DESKTOP_MODE -> activeTab?.isDesktopMode == true
                MenuActionIds.FULL_SCREEN -> state.isFullScreen
                MenuActionIds.SHOW_IMAGES -> activeTab?.showImages != false
                MenuActionIds.READ_ALOUD -> state.isReadingAloud
                MenuActionIds.DISABLE_BLOCKING -> activeTab?.blockingDisabledForSite == true
                MenuActionIds.MARK_AS_AD -> state.isElementPickerActive
                else -> false
            }

            val badgeText = when (def.id) {
                MenuActionIds.DAY_MODE -> when (state.settings.themeMode) {
                    ThemeMode.DARK -> "Dark"
                    ThemeMode.LIGHT -> "Light"
                    ThemeMode.SYSTEM -> "Auto"
                }
                MenuActionIds.ZOOM -> if ((activeTab?.zoomPercent ?: 100) != 100) "${activeTab?.zoomPercent}%" else null
                MenuActionIds.DISABLE_BLOCKING -> if (activeTab?.blockingDisabledForSite == true) "OFF" else if ((activeTab?.blockedCount ?: 0) > 0) "${activeTab?.blockedCount}" else null
                MenuActionIds.NETWORK_LOG -> if (state.networkLog.isNotEmpty()) "${state.networkLog.size.coerceAtMost(99)}" else null
                MenuActionIds.DOWNLOADS -> {
                    val activeCount = state.downloads.count { it.status == "DOWNLOADING" || it.status == "QUEUED" }
                    if (activeCount > 0) "$activeCount" else null
                }
                else -> null
            }

            val adjustedDef = when (def.id) {
                MenuActionIds.DAY_MODE -> def.copy(
                    icon = if (state.settings.themeMode == ThemeMode.LIGHT) Icons.Outlined.DarkMode else Icons.Outlined.LightMode,
                    displayName = when (state.settings.themeMode) {
                        ThemeMode.DARK -> "Day Mode"
                        ThemeMode.LIGHT -> "Dark Mode"
                        ThemeMode.SYSTEM -> "Auto Theme"
                    }
                )
                MenuActionIds.ADD_BOOKMARK -> if (state.isActiveUrlBookmarked) {
                    def.copy(icon = Icons.Outlined.BookmarkAdded, displayName = "Saved Mark")
                } else def
                MenuActionIds.DISABLE_BLOCKING -> if (activeTab?.blockingDisabledForSite == true) {
                    def.copy(displayName = "Paused")
                } else def.copy(displayName = "Ad Block")
                else -> def
            }

            ResolvedMenuAction(
                definition = adjustedDef,
                pageIndex = page,
                positionIndex = pos,
                isVisible = visible,
                isActive = isActive,
                isEnabled = disabledReason == null,
                badgeText = badgeText,
                disabledReason = disabledReason
            )
        }

        return (0..2).map { pageIdx ->
            resolved.filter { it.isVisible && it.pageIndex == pageIdx }
                .sortedBy { it.positionIndex }
        }
    }

    fun findById(id: String): MenuActionDefinition? = byId[id]
}
