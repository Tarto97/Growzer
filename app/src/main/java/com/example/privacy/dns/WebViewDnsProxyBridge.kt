package com.example.privacy.dns

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor

/**
 * Bridges Growzer's loopback [LocalDnsProxyServer] to Android System WebView
 * via the official process-scoped `androidx.webkit.ProxyController` API.
 *
 * Isolation guarantee:
 * - Affects ONLY WebView instances inside the Growzer app process.
 * - Never changes Android system-wide Private DNS or other apps.
 * - Never marks WebView DNS as VERIFIED_ACTIVE until ProxyController confirms
 *   the override AND real requests pass through the local proxy.
 */
class WebViewDnsProxyBridge(
    private val proxyServer: LocalDnsProxyServer
) {
    private val directExecutor = Executor { it.run() }

    private val _coverageState = MutableStateFlow(WebViewDnsCoverageState.DISABLED)
    val coverageState: StateFlow<WebViewDnsCoverageState> = _coverageState.asStateFlow()

    @Volatile
    private var proxyOverrideApplied: Boolean = false

    fun applyForConfig(config: DnsConfig) {
        val shouldEnable = config.enabled &&
            config.webViewProxyEnabled &&
            config.protocol != DnsProtocol.SYSTEM

        if (!shouldEnable) {
            clear()
            return
        }

        val supported = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        }.getOrDefault(false)

        if (!supported) {
            proxyServer.stop()
            proxyOverrideApplied = false
            _coverageState.value = WebViewDnsCoverageState.UNSUPPORTED
            return
        }

        _coverageState.value = WebViewDnsCoverageState.CONFIGURING
        val started = proxyServer.start()
        val port = started.getOrNull()
        if (port == null || port <= 0) {
            proxyOverrideApplied = false
            _coverageState.value = WebViewDnsCoverageState.ERROR
            return
        }

        val proxyConfig = ProxyConfig.Builder()
            .addProxyRule("127.0.0.1:$port")
            .build()

        runCatching {
            ProxyController.getInstance().setProxyOverride(proxyConfig, directExecutor) {
                proxyOverrideApplied = true
                _coverageState.value = if (proxyServer.snapshot().requestsServed > 0L) {
                    WebViewDnsCoverageState.VERIFIED_ACTIVE
                } else {
                    WebViewDnsCoverageState.CONFIGURED_AWAITING_TRAFFIC
                }
            }
        }.onFailure {
            proxyOverrideApplied = false
            proxyServer.stop()
            _coverageState.value = WebViewDnsCoverageState.ERROR
        }
    }

    fun clear() {
        val supported = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        }.getOrDefault(false)

        if (supported && proxyOverrideApplied) {
            val cleared = runCatching {
                ProxyController.getInstance().clearProxyOverride(directExecutor) {
                    proxyOverrideApplied = false
                    proxyServer.stop()
                }
            }
            if (cleared.isFailure) {
                proxyOverrideApplied = false
                proxyServer.stop()
            }
        } else {
            proxyOverrideApplied = false
            proxyServer.stop()
        }
        _coverageState.value = WebViewDnsCoverageState.DISABLED
    }

    fun currentCoverageState(): WebViewDnsCoverageState {
        val snap = proxyServer.snapshot()
        return when {
            _coverageState.value == WebViewDnsCoverageState.UNSUPPORTED -> WebViewDnsCoverageState.UNSUPPORTED
            _coverageState.value == WebViewDnsCoverageState.ERROR -> WebViewDnsCoverageState.ERROR
            !snap.isRunning || !proxyOverrideApplied -> _coverageState.value
            snap.requestsServed > 0L -> WebViewDnsCoverageState.VERIFIED_ACTIVE
            else -> WebViewDnsCoverageState.CONFIGURED_AWAITING_TRAFFIC
        }
    }
}
