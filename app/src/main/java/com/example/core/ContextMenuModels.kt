package com.example.core

enum class ContextMenuType {
    LINK,
    IMAGE,
    TEXT,
    EMPTY_PAGE
}

data class ContextMenuTarget(
    val type: ContextMenuType,
    val touchX: Float,
    val touchY: Float,
    val pageUrl: String,
    val pageTitle: String = "",
    val linkUrl: String? = null,
    val linkText: String? = null,
    val imageUrl: String? = null,
    val imageAlt: String? = null,
    val selectedText: String? = null,
    val mimeType: String? = null,
    val isMarkedAsAd: Boolean = false,
    val showMoreOptions: Boolean = false
)

enum class ContextMenuActionId {
    // Link
    OPEN_IN_BACKGROUND,
    OPEN_IN_NEW_TAB,
    PAGE_INFO,
    MARK_AS_AD,
    UNMARK_AS_AD,
    SELECT_TEXT,
    COPY_LINK,
    SHARE_LINK,
    MORE_OPTIONS,
    // Link -> More Options
    DOWNLOAD_LINK,
    BOOKMARK_LINK,
    ADD_LINK_TO_SHORTCUTS,
    MANAGE_MARKED_ADS,
    BACK_TO_MAIN_MENU,
    // Image
    OPEN_IMAGE_NEW_TAB,
    OPEN_IMAGE,
    DOWNLOAD_IMAGE,
    COPY_IMAGE_URL,
    SHARE_IMAGE,
    SAVE_IMAGE,
    IMAGE_INFO,
    // Text
    COPY_TEXT,
    SELECT_ALL_TEXT,
    SEARCH_SELECTED_TEXT,
    TRANSLATE_SELECTED_TEXT,
    SHARE_SELECTED_TEXT,
    WEB_SEARCH_TEXT,
    // Empty Page
    RELOAD_PAGE,
    GO_BACK,
    GO_FORWARD,
    ADD_PAGE_BOOKMARK,
    SHARE_PAGE,
    TOGGLE_DESKTOP_SITE
}

data class ElementInfoDialogState(
    val title: String,
    val url: String,
    val elementType: String,
    val secondaryLabel: String? = null,
    val secondaryValue: String? = null,
    val mimeType: String? = null,
    val isSecure: Boolean = false,
    val isMarkedAsAd: Boolean = false
)

object ContextMenuHelpers {
    fun inferMimeTypeFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".png") -> "image/png"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            path.endsWith(".webp") -> "image/webp"
            path.endsWith(".gif") -> "image/gif"
            path.endsWith(".svg") -> "image/svg+xml"
            path.endsWith(".avif") -> "image/avif"
            path.endsWith(".bmp") -> "image/bmp"
            path.endsWith(".pdf") -> "application/pdf"
            path.endsWith(".zip") -> "application/zip"
            path.endsWith(".mp4") -> "video/mp4"
            path.endsWith(".mp3") -> "audio/mpeg"
            else -> null
        }
    }

    fun shouldPreventDuplicateBackgroundTab(
        lastUrl: String?,
        lastTimestampMs: Long,
        newUrl: String,
        nowMs: Long,
        debounceWindowMs: Long = 1500L
    ): Boolean {
        return lastUrl != null && lastUrl == newUrl && (nowMs - lastTimestampMs) in 0..debounceWindowMs
    }
}
