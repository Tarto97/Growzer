package com.example.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.privacy.dns.DnsConnectionState
import com.example.privacy.dns.DnsDiagnosticsSnapshot
import com.example.privacy.dns.DnsTestResult
import com.example.privacy.dns.WebViewDnsCoverageState
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun DnsDiagnosticsSheet(
    diagnostics: DnsDiagnosticsSnapshot,
    testResult: DnsTestResult?,
    isTesting: Boolean,
    onRunProbe: () -> Unit,
    onRefresh: () -> Unit,
    onClearCache: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors

    GrowzerOverlayScreen(
        title = "DNS Diagnostics",
        subtitle = "Verified per-component DNS isolation & coverage",
        onClose = onClose,
        headerActions = {
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("dns_diag_refresh_button")
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh diagnostics", tint = colors.textPrimary)
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Resolver Summary Card
            item {
                val stateColor = when (diagnostics.connectionState) {
                    DnsConnectionState.CONNECTED -> colors.accent
                    DnsConnectionState.DEGRADED_FALLBACK -> colors.warning
                    DnsConnectionState.FAILED -> colors.danger
                    DnsConnectionState.CONNECTING -> colors.accentSecondary
                    else -> colors.textSecondary
                }
                GrowzerCard(isHighlighted = diagnostics.connectionState == DnsConnectionState.CONNECTED) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(stateColor)
                                )
                                Text(
                                    text = diagnostics.connectionState.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = stateColor
                                )
                            }
                            Text(
                                text = diagnostics.lastLatencyMs?.let { "${it} ms" } ?: "—",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                color = colors.textPrimary
                            )
                        }
                        Text(diagnostics.providerLabel, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                        Text(diagnostics.protocolLabel, style = MaterialTheme.typography.labelSmall, color = colors.accentSecondary)
                        Text(
                            text = diagnostics.maskedEndpoint,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = colors.textSecondary
                        )
                    }
                }
            }

            // Action Buttons
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onRunProbe,
                        enabled = !isTesting,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        modifier = Modifier.weight(1f).testTag("dns_diag_probe_button")
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.bg)
                        } else {
                            Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (isTesting) "Probing…" else "Run DNS Probe")
                    }
                    OutlinedButton(
                        onClick = onClearCache,
                        modifier = Modifier.weight(1f).testTag("dns_diag_clear_cache_button")
                    ) {
                        Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Cache")
                    }
                }
            }

            // Component Coverage Matrix
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Networking Component Coverage", style = MaterialTheme.typography.titleSmall, color = colors.accent)

                        val webViewColor = when (diagnostics.webViewCoverage) {
                            WebViewDnsCoverageState.VERIFIED_ACTIVE -> colors.accent
                            WebViewDnsCoverageState.CONFIGURED_AWAITING_TRAFFIC,
                            WebViewDnsCoverageState.CONFIGURING -> colors.accentSecondary
                            WebViewDnsCoverageState.UNSUPPORTED,
                            WebViewDnsCoverageState.ERROR -> colors.warning
                            WebViewDnsCoverageState.DISABLED -> colors.textSecondary
                        }
                        DiagnosticRow(
                            label = "WebView Navigation",
                            statusText = diagnostics.webViewCoverage.label,
                            detail = buildString {
                                append(diagnostics.webViewCoverage.detail)
                                if (diagnostics.proxyPort > 0) {
                                    append(" (127.0.0.1:${diagnostics.proxyPort})")
                                }
                            },
                            accentColor = webViewColor
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        DiagnosticRow(
                            label = "OkHttp Networking",
                            statusText = if (diagnostics.okHttpCovered) "Protected" else "System DNS",
                            detail = "Diagnostics & controlled HTTP requests use PrivateDnsManager",
                            accentColor = if (diagnostics.okHttpCovered) colors.accent else colors.textSecondary
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        DiagnosticRow(
                            label = "Download Manager",
                            statusText = if (diagnostics.downloadManagerCovered) "Protected" else "System DNS",
                            detail = "File downloads share Growzer's DNS-controlled OkHttp client",
                            accentColor = if (diagnostics.downloadManagerCovered) colors.accent else colors.textSecondary
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        DiagnosticRow(
                            label = "Filter List Updates",
                            statusText = if (diagnostics.filterUpdatesCovered) "Protected" else "System DNS",
                            detail = "HTTPS subscription updates resolve through PrivateDnsManager",
                            accentColor = if (diagnostics.filterUpdatesCovered) colors.accent else colors.textSecondary
                        )
                    }
                }
            }

            // Loopback Proxy & Transport Telemetry (aggregate counts only, no query log)
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Loopback Proxy & Cache Metrics", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        MetricPair("Proxy Requests Served", "${diagnostics.proxyRequestsServed}")
                        MetricPair("HTTPS CONNECT Tunnels", "${diagnostics.proxyConnectTunnels}")
                        MetricPair("Proxy DNS Failures", "${diagnostics.proxyDnsFailures}")
                        MetricPair("Local DNS Filter Blocks", "${diagnostics.localFilterBlocks}")
                        MetricPair("Upstream DNS Filter Blocks", "${diagnostics.upstreamFilterBlocks}")
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        MetricPair("DNS Cache", if (diagnostics.cacheEnabled) "Enabled (${diagnostics.cacheEntryCount} entries)" else "Disabled")
                        MetricPair("Cache Hits / Misses", "${diagnostics.cacheHits} / ${diagnostics.cacheMisses}")
                        MetricPair("Fallback Events", "${diagnostics.fallbackEvents}")
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        MetricPair(
                            "IPv4 (A) Resolution",
                            if (diagnostics.ipv4Enabled) "Enabled (${diagnostics.lastIpv4Count} last)" else "Disabled"
                        )
                        MetricPair(
                            "IPv6 (AAAA) Resolution",
                            if (diagnostics.ipv6Enabled) "Enabled (${diagnostics.lastIpv6Count} last)" else "Disabled"
                        )
                    }
                }
            }

            // Probe Result Card
            if (testResult != null) {
                item {
                    GrowzerCard(isHighlighted = testResult.success && !testResult.usedFallback) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = when {
                                        !testResult.success -> Icons.Outlined.ErrorOutline
                                        testResult.usedFallback -> Icons.Outlined.WarningAmber
                                        else -> Icons.Outlined.CheckCircle
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        !testResult.success -> colors.danger
                                        testResult.usedFallback -> colors.warning
                                        else -> colors.accent
                                    }
                                )
                                Text(
                                    text = if (testResult.success) "Probe OK: ${testResult.sampleHost} (${testResult.latencyMs} ms)" else "Probe Failed",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                            Text("Resolved by: ${testResult.providerLabel}", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            if (testResult.ipv4Addresses.isNotEmpty()) {
                                Text("IPv4: ${testResult.ipv4Addresses.joinToString(", ")}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.textSecondary)
                            }
                            if (testResult.ipv6Addresses.isNotEmpty()) {
                                Text("IPv6: ${testResult.ipv6Addresses.take(2).joinToString(", ")}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.textSecondary)
                            }
                            testResult.errorMessage?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = colors.warning)
                            }
                        }
                    }
                }
            }

            // Isolation Guarantees Card
            item {
                Surface(
                    color = colors.surfaceSecondary,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                            Text("Browser-Level Isolation Guarantees", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
                        }
                        Text(
                            text = "• Android System Private DNS modified: No\n• Query history logged: No (aggregate counters only)\n• HTTPS decryption / MITM proxy: No (pure TCP CONNECT tunnel)\n• External VPN or root access required: No\n• Loopback proxy bound strictly to 127.0.0.1",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            // Last Error Banner
            if (!diagnostics.lastError.isNullOrBlank()) {
                item {
                    Surface(
                        color = colors.danger.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp))
                            Text(diagnostics.lastError, style = MaterialTheme.typography.labelSmall, color = colors.danger)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    statusText: String,
    detail: String,
    accentColor: Color
) {
    val colors = GrowzerThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Surface(
                color = accentColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
    }
}

@Composable
private fun MetricPair(label: String, value: String) {
    val colors = GrowzerThemeTokens.colors
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Text(value, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.textPrimary)
    }
}
