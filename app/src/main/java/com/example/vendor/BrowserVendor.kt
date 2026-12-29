package com.example.vendor

import android.content.Context
import android.webkit.WebView

/**
 * Capability flags advertised truthfully by each native rendering runtime provider.
 * Unsupported capabilities must be reported explicitly rather than simulated.
 */
enum class VendorCapability(val label: String, val description: String) {
    NAVIGATE("Navigation", "Load HTTP/HTTPS URLs and local archives"),
    JAVASCRIPT("JavaScript Execution", "Evaluate scripts within the page sandbox"),
    SAFE_BROWSING("Safe Browsing", "OS WebView threat protection API"),
    REQUEST_INTERCEPTION("Request Interception", "Intercept subresource requests for ad/tracker blocking"),
    FIND_IN_PAGE("Find in Page", "Native text search with match navigation"),
    SAVE_ARCHIVE("Offline Archive", "Save webpage as single-file .mht archive"),
    PRINT_PDF("Print / PDF Export", "Generate printable documents via OS print adapter"),
    USER_AGENT_OVERRIDE("User-Agent Control", "Switch between mobile, desktop, and custom User-Agent"),
    IMAGE_TOGGLE("Image Loading Control", "Toggle network image loading per tab"),
    ZOOM_CONTROL("Text & Page Zoom", "Adjust webpage text/viewport scale"),
    PRIVATE_COOKIES("Private Context", "Clear cookies/cache and isolate session history"),
    MULTI_PROCESS_SANDBOX("Renderer Sandbox", "OS-managed isolated WebView renderer process"),
    FORCE_DARK("Force Dark", "Algorithmic dark mode on web content")
}

sealed class RuntimeAvailability {
    data class Available(val version: String, val packageName: String) : RuntimeAvailability()
    data class Unavailable(val reason: String, val installHint: String) : RuntimeAvailability()
}

data class VendorDescriptor(
    val id: String,
    val displayName: String,
    val platform: String,
    val availability: RuntimeAvailability,
    val capabilities: Set<VendorCapability>,
    val isActive: Boolean
)

data class RuntimeEnvironmentReport(
    val operatingSystem: String,
    val androidVersion: String,
    val apiLevel: Int,
    val deviceModel: String,
    val activeVendorId: String,
    val activeRuntimeName: String,
    val activeRuntimeVersion: String,
    val activePackageName: String,
    val isRuntimeAvailable: Boolean,
    val safeBrowsingSupported: Boolean,
    val multiProcessEnabled: Boolean,
    val vendors: List<VendorDescriptor>,
    val missingDependencyMessage: String? = null
)

sealed class VendorResult<out T> {
    data class Success<T>(val value: T) : VendorResult<T>()
    data class Unsupported(val capability: VendorCapability, val message: String) : VendorResult<Nothing>()
    data class Error(val message: String) : VendorResult<Nothing>()
}

/**
 * Standardized capability-based BrowserVendor API matching Growzer's cross-platform specification.
 */
interface BrowserVendor {
    val vendorId: String
    val displayName: String
    val supportedCapabilities: Set<VendorCapability>

    fun initialize(context: Context): VendorResult<Unit>
    fun createView(context: Context, isPrivate: Boolean): WebView?
    fun navigate(view: WebView, url: String): VendorResult<Unit>
    fun reload(view: WebView): VendorResult<Unit>
    fun stopLoading(view: WebView): VendorResult<Unit>
    fun goBack(view: WebView): VendorResult<Boolean>
    fun goForward(view: WebView): VendorResult<Boolean>
    fun executeScript(view: WebView, script: String, onResult: ((String?) -> Unit)? = null): VendorResult<Unit>
    fun getCurrentUrl(view: WebView): String?
    fun getTitle(view: WebView): String?
    fun getUserAgent(view: WebView): String
    fun setUserAgent(view: WebView, userAgent: String?): VendorResult<Unit>
    fun clearCache(view: WebView?, includeDiskFiles: Boolean): VendorResult<Unit>
    fun clearCookies(onComplete: (() -> Unit)? = null): VendorResult<Unit>
    fun managePermissions(view: WebView, allowJavaScript: Boolean, loadImages: Boolean, blockPopups: Boolean): VendorResult<Unit>
    fun destroyView(view: WebView): VendorResult<Unit>
}
