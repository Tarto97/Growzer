package com.example.vendor

import android.content.Context
import android.os.Build
import android.webkit.WebSettings
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Growzer Runtime Manager performs real OS and WebView provider detection.
 * It never fakes availability for engines that are not installed on the host device.
 */
object GrowzerRuntimeManager {

    fun inspectRuntime(context: Context): RuntimeEnvironmentReport {
        val webViewPackage = try {
            WebViewCompat.getCurrentWebViewPackage(context)
        } catch (_: Exception) {
            null
        }

        val versionName = webViewPackage?.versionName
        val packageName = webViewPackage?.packageName
        val isAvailable = webViewPackage != null

        val safeBrowsingSupported = safeCheck {
            WebViewFeature.isFeatureSupported(WebViewFeature.START_SAFE_BROWSING)
        }
        val rendererImportanceSupported = safeCheck {
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE)
        }
        val forceDarkSupported = safeCheck {
            WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) ||
                WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)
        }
        val userAgentProbeAvailable = safeCheck {
            WebSettings.getDefaultUserAgent(context).isNotBlank()
        }

        val androidCapabilities = buildSet {
            if (isAvailable) {
                add(VendorCapability.NAVIGATE)
                add(VendorCapability.JAVASCRIPT)
                add(VendorCapability.REQUEST_INTERCEPTION)
                add(VendorCapability.FIND_IN_PAGE)
                add(VendorCapability.SAVE_ARCHIVE)
                add(VendorCapability.PRINT_PDF)
                add(VendorCapability.USER_AGENT_OVERRIDE)
                add(VendorCapability.IMAGE_TOGGLE)
                add(VendorCapability.ZOOM_CONTROL)
                add(VendorCapability.PRIVATE_COOKIES)
                if (safeBrowsingSupported) add(VendorCapability.SAFE_BROWSING)
                if (rendererImportanceSupported || Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    add(VendorCapability.MULTI_PROCESS_SANDBOX)
                }
                if (forceDarkSupported) add(VendorCapability.FORCE_DARK)
            }
        }

        val androidVendorDescriptor = VendorDescriptor(
            id = "android_webview",
            displayName = "Android System WebView",
            platform = "Android",
            availability = if (isAvailable && userAgentProbeAvailable) {
                RuntimeAvailability.Available(
                    version = versionName ?: "System",
                    packageName = packageName ?: "com.google.android.webview"
                )
            } else {
                RuntimeAvailability.Unavailable(
                    reason = "Android System WebView package was not detected on this device.",
                    installHint = "Install or enable Android System WebView from Google Play Store."
                )
            },
            capabilities = androidCapabilities,
            isActive = isAvailable
        )

        val geckoDescriptor = VendorDescriptor(
            id = "geckoview",
            displayName = "GeckoView",
            platform = "Android (Planned)",
            availability = RuntimeAvailability.Unavailable(
                reason = "Not bundled by design. Optional external runtime not installed.",
                installHint = "Growzer uses native OS rendering first to stay lightweight."
            ),
            capabilities = emptySet(),
            isActive = false
        )

        return RuntimeEnvironmentReport(
            operatingSystem = "Android",
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            activeVendorId = if (isAvailable) "android_webview" else "none",
            activeRuntimeName = if (isAvailable) "Android System WebView" else "Unavailable",
            activeRuntimeVersion = versionName ?: "Unknown",
            activePackageName = packageName ?: "Not detected",
            isRuntimeAvailable = isAvailable,
            safeBrowsingSupported = safeBrowsingSupported,
            multiProcessEnabled = isAvailable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O,
            vendors = listOf(androidVendorDescriptor, geckoDescriptor),
            missingDependencyMessage = if (!isAvailable) {
                "Android System WebView is unavailable. Please install or enable it from the system app store."
            } else null
        )
    }

    private inline fun safeCheck(block: () -> Boolean): Boolean = try {
        block()
    } catch (_: Throwable) {
        false
    }
}
