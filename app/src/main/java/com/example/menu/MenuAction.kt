package com.example.menu

import androidx.compose.ui.graphics.vector.ImageVector
import com.example.vendor.VendorCapability

enum class MenuCategory(val label: String) {
    BASIC("Basic Browsing"),
    WEBPAGE("Webpage Tools"),
    ADVANCED("Advanced Tools")
}

object MenuActionIds {
    // Page 1 — Basic Browsing
    const val DAY_MODE = "day_mode"
    const val BOOKMARK = "bookmark"
    const val HISTORY = "history"
    const val DOWNLOADS = "downloads"
    const val INCOGNITO = "incognito"
    const val SHARE = "share"
    const val ADD_BOOKMARK = "add_bookmark"
    const val DESKTOP_MODE = "desktop_mode"
    const val TOOLS = "tools"
    const val SETTINGS = "settings"

    // Page 2 — Webpage Tools
    const val FIND_IN_PAGE = "find_in_page"
    const val SAVE_PAGE = "save_page"
    const val SAVED_PAGES = "saved_pages"
    const val TRANSLATE = "translate"
    const val VIEW_SOURCE = "view_source"
    const val FULL_SCREEN = "full_screen"
    const val SHOW_IMAGES = "show_images"
    const val RESOURCE_INSPECTOR = "resource_inspector"
    const val USER_AGENT = "user_agent"
    const val NETWORK_LOG = "network_log"

    // Page 3 — Advanced Tools
    const val SCAN_QR = "scan_qr"
    const val ADD_TO_HOME = "add_to_home"
    const val READ_ALOUD = "read_aloud"
    const val PRINT_PDF = "print_pdf"
    const val ORIENTATION = "orientation"
    const val DISABLE_BLOCKING = "disable_blocking"
    const val MARK_AS_AD = "mark_as_ad"
    const val ZOOM = "zoom"
    const val CLEAR_DATA = "clear_data"
    const val CUSTOMIZE_MENU = "customize_menu"
}

data class MenuActionDefinition(
    val id: String,
    val displayName: String,
    val icon: ImageVector,
    val description: String,
    val category: MenuCategory,
    val defaultPage: Int,
    val defaultPosition: Int,
    val requiredCapabilities: Set<VendorCapability> = emptySet(),
    val requiredPermission: String? = null,
    val requiresActiveWebpage: Boolean = false
)

data class ResolvedMenuAction(
    val definition: MenuActionDefinition,
    val pageIndex: Int,
    val positionIndex: Int,
    val isVisible: Boolean,
    val isActive: Boolean,
    val isEnabled: Boolean,
    val badgeText: String? = null,
    val disabledReason: String? = null
)
