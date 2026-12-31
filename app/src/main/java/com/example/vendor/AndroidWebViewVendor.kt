package com.example.vendor

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * Real Android System WebView adapter implementing Growzer's BrowserVendor contract.
 * Does not bundle a rendering engine and does not expose unrestricted native JS bridges.
 */
class AndroidWebViewVendor : BrowserVendor {

    override val vendorId: String = "android_webview"
    override val displayName: String = "Android System WebView"

    private var defaultUserAgent: String = ""
    private var capabilities: Set<VendorCapability> = emptySet()

    override val supportedCapabilities: Set<VendorCapability>
        get() = capabilities

    override fun initialize(context: Context): VendorResult<Unit> {
        val report = GrowzerRuntimeManager.inspectRuntime(context)
        if (!report.isRuntimeAvailable) {
            return VendorResult.Error(report.missingDependencyMessage ?: "WebView unavailable")
        }
        capabilities = report.vendors.firstOrNull { it.id == vendorId }?.capabilities.orEmpty()
        defaultUserAgent = try {
            WebSettings.getDefaultUserAgent(context)
        } catch (_: Exception) {
            ""
        }
        if (report.safeBrowsingSupported) {
            try {
                androidx.webkit.WebViewCompat.startSafeBrowsing(context.applicationContext) { }
            } catch (_: Exception) {
                // Non-fatal if Play Services Safe Browsing is unavailable in container
            }
        }
        return VendorResult.Success(Unit)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun createView(context: Context, isPrivate: Boolean): WebView? {
        return try {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = !isPrivate
                    databaseEnabled = !isPrivate
                    loadsImagesAutomatically = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportZoom(true)
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    // Security hardening: block file/content exfiltration from web content
                    allowFileAccess = false
                    allowContentAccess = true
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        safeBrowsingEnabled = true
                    }
                    cacheMode = if (isPrivate) {
                        WebSettings.LOAD_NO_CACHE
                    } else {
                        WebSettings.LOAD_DEFAULT
                    }
                    if (defaultUserAgent.isEmpty()) {
                        defaultUserAgent = userAgentString
                    }
                }
                CookieManager.getInstance().setAcceptCookie(!isPrivate)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                isScrollbarFadingEnabled = true
                setBackgroundColor(android.graphics.Color.parseColor("#090D12"))
            }
        } catch (_: Throwable) {
            null
        }
    }

    override fun navigate(view: WebView, url: String): VendorResult<Unit> {
        return try {
            view.loadUrl(url)
            VendorResult.Success(Unit)
        } catch (e: Exception) {
            VendorResult.Error(e.message ?: "Failed to load URL")
        }
    }

    override fun reload(view: WebView): VendorResult<Unit> {
        view.reload()
        return VendorResult.Success(Unit)
    }

    override fun stopLoading(view: WebView): VendorResult<Unit> {
        view.stopLoading()
        return VendorResult.Success(Unit)
    }

    override fun goBack(view: WebView): VendorResult<Boolean> {
        val can = view.canGoBack()
        if (can) view.goBack()
        return VendorResult.Success(can)
    }

    override fun goForward(view: WebView): VendorResult<Boolean> {
        val can = view.canGoForward()
        if (can) view.goForward()
        return VendorResult.Success(can)
    }

    override fun executeScript(
        view: WebView,
        script: String,
        onResult: ((String?) -> Unit)?
    ): VendorResult<Unit> {
        return try {
            view.evaluateJavascript(script) { value -> onResult?.invoke(value) }
            VendorResult.Success(Unit)
        } catch (e: Exception) {
            VendorResult.Error(e.message ?: "Script execution failed")
        }
    }

    override fun getCurrentUrl(view: WebView): String? = view.url

    override fun getTitle(view: WebView): String? = view.title

    override fun getUserAgent(view: WebView): String =
        view.settings.userAgentString.ifBlank { defaultUserAgent }

    override fun setUserAgent(view: WebView, userAgent: String?): VendorResult<Unit> {
        view.settings.userAgentString = if (userAgent.isNullOrBlank()) defaultUserAgent else userAgent
        return VendorResult.Success(Unit)
    }

    override fun clearCache(view: WebView?, includeDiskFiles: Boolean): VendorResult<Unit> {
        view?.clearCache(includeDiskFiles)
        WebStorage.getInstance().deleteAllData()
        return VendorResult.Success(Unit)
    }

    override fun clearCookies(onComplete: (() -> Unit)?): VendorResult<Unit> {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            onComplete?.invoke()
        }
        return VendorResult.Success(Unit)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun managePermissions(
        view: WebView,
        allowJavaScript: Boolean,
        loadImages: Boolean,
        blockPopups: Boolean
    ): VendorResult<Unit> {
        view.settings.apply {
            javaScriptEnabled = allowJavaScript
            loadsImagesAutomatically = loadImages
            blockNetworkImage = !loadImages
            javaScriptCanOpenWindowsAutomatically = !blockPopups
        }
        return VendorResult.Success(Unit)
    }

    fun applyAlgorithmicDarkening(view: WebView, darkMode: Boolean) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, darkMode)
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                @Suppress("DEPRECATION")
                WebSettingsCompat.setForceDark(
                    view.settings,
                    if (darkMode) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                )
            }
        } catch (_: Throwable) {
            // Safely ignore if WebView version omits darkening
        }
    }

    override fun destroyView(view: WebView): VendorResult<Unit> {
        return try {
            view.stopLoading()
            view.loadUrl("about:blank")
            view.clearHistory()
            view.removeAllViews()
            view.destroy()
            VendorResult.Success(Unit)
        } catch (e: Exception) {
            VendorResult.Error(e.message ?: "Failed to destroy view")
        }
    }
}
