package com.example.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ActiveSheet
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.PrivacyPreset
import com.example.privacy.adblock.PrivacyStatsSnapshot
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsConnectionState
import com.example.privacy.dns.DnsStatusSnapshot
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrivacyDashboardSheet(
    dnsConfig: DnsConfig,
    dnsStatus: DnsStatusSnapshot,
    adBlockConfig: AdBlockConfig,
    stats: PrivacyStatsSnapshot,
    activeHost: String,
    isCurrentSiteProtected: Boolean,
    isCurrentSiteWhitelisted: Boolean,
    currentSiteBlockedCount: Int,
    totalRequestsObserved: Int = 0,
    localDnsFilterBlocks: Long = 0L,
    upstreamDnsFilterBlocks: Long = 0L,
    webViewCoverage: com.example.privacy.dns.WebViewDnsCoverageState = com.example.privacy.dns.WebViewDnsCoverageState.DISABLED,
    onApplyPreset: (PrivacyPreset) -> Unit,
    onToggleCurrentSiteProtection: () -> Unit,
    onOpenSheet: (ActiveSheet) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    GrowzerOverlayScreen(
        title = "Privacy Dashboard",
        subtitle = "Unified Private DNS & Ad Blocking protection",
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Current Website Protection Card
            if (activeHost.isNotBlank() && activeHost != "growzer://home") {
                item {
                    GrowzerCard(isHighlighted = isCurrentSiteProtected && adBlockConfig.masterEnabled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            Surface(
                                color = (if (isCurrentSiteProtected && adBlockConfig.masterEnabled) colors.accent else colors.warning).copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isCurrentSiteProtected && adBlockConfig.masterEnabled) Icons.Outlined.VerifiedUser else Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = if (isCurrentSiteProtected && adBlockConfig.masterEnabled) colors.accent else colors.warning
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeHost,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        !adBlockConfig.masterEnabled -> "Ad Blocking globally disabled"
                                        isCurrentSiteWhitelisted -> "Whitelisted · Protection paused"
                                        else -> "Protected · $currentSiteBlockedCount blocked on this tab"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
                                )
                            }
                            Switch(
                                checked = isCurrentSiteProtected && !isCurrentSiteWhitelisted,
                                onCheckedChange = { onToggleCurrentSiteProtection() },
                                enabled = adBlockConfig.masterEnabled,
                                modifier = Modifier.testTag("privacy_site_toggle")
                            )
                        }
                    }
                }
            }

            // Combined Protection Presets
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Protection Mode", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(PrivacyPreset.entries) { preset ->
                                FilterChip(
                                    selected = adBlockConfig.activePreset == preset,
                                    onClick = { onApplyPreset(preset) },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        Text(
                            text = adBlockConfig.activePreset.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            // Live Status Overview Grid
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusTile(
                        title = "Private DNS",
                        value = when {
                            !dnsConfig.enabled -> "Off"
                            dnsConfig.protocol == com.example.privacy.dns.DnsProtocol.SYSTEM -> "System"
                            webViewCoverage == com.example.privacy.dns.WebViewDnsCoverageState.ERROR -> "Proxy Error"
                            webViewCoverage == com.example.privacy.dns.WebViewDnsCoverageState.UNSUPPORTED -> "Limited"
                            else -> dnsStatus.state.label
                        },
                        subtitle = if (dnsConfig.enabled) "${dnsConfig.activeProviderLabel} · ${webViewCoverage.label}" else dnsConfig.activeProviderLabel,
                        accent = when {
                            !dnsConfig.enabled -> colors.textSecondary
                            webViewCoverage == com.example.privacy.dns.WebViewDnsCoverageState.ERROR -> colors.danger
                            webViewCoverage == com.example.privacy.dns.WebViewDnsCoverageState.UNSUPPORTED -> colors.warning
                            dnsStatus.state == DnsConnectionState.CONNECTED -> colors.accent
                            dnsStatus.state == DnsConnectionState.DEGRADED_FALLBACK -> colors.warning
                            dnsStatus.state == DnsConnectionState.FAILED -> colors.danger
                            else -> colors.textSecondary
                        },
                        onClick = { onOpenSheet(ActiveSheet.PRIVATE_DNS) },
                        modifier = Modifier.weight(1f)
                    )
                    StatusTile(
                        title = "Ad Blocking",
                        value = if (adBlockConfig.masterEnabled) "Active" else "Paused",
                        subtitle = "${stats.loadedRuleCount} indexed rules",
                        accent = if (adBlockConfig.masterEnabled) colors.accent else colors.textSecondary,
                        onClick = { onOpenSheet(ActiveSheet.AD_BLOCK_SETTINGS) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Blocking Statistics Card
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Blocking Statistics", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            Surface(
                                color = colors.accent.copy(alpha = 0.14f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "${stats.totalBlocked} total",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                    color = colors.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatPill("Ads", stats.adsBlocked, colors.accent)
                            StatPill("Trackers", stats.trackersBlocked, Color(0xFF67B7F7))
                            StatPill("Analytics", stats.analyticsBlocked, Color(0xFFA78BFA))
                            StatPill("Malicious", stats.maliciousBlocked, colors.danger)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Session Requests: $totalRequestsObserved · DNS Blocks: ${localDnsFilterBlocks + upstreamDnsFilterBlocks}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                            Text(
                                text = "Active Lists: ${stats.activeListsCount}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = "Tracking Protection: ${if (adBlockConfig.trackingProtectionEnabled && adBlockConfig.masterEnabled) "On" else "Off"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                        Text(
                            text = "Last filter update: ${if (stats.lastFilterUpdateMs > 0L) dateFmt.format(Date(stats.lastFilterUpdateMs)) else "Built-in rules active (not yet fetched)"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            // Quick Access Controls
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        PrivacyNavRow(Icons.Outlined.Dns, "Private DNS", dnsConfig.maskedEndpointDisplay, colors.accentSecondary) {
                            onOpenSheet(ActiveSheet.PRIVATE_DNS)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        PrivacyNavRow(Icons.Outlined.NetworkCheck, "DNS Diagnostics & Isolation", "Verify WebView proxy, OkHttp & Downloads coverage", colors.accentSecondary) {
                            onOpenSheet(ActiveSheet.DNS_DIAGNOSTICS)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        PrivacyNavRow(Icons.Outlined.Shield, "Ad Blocking Engine", "9 independent categories & filters", colors.accent) {
                            onOpenSheet(ActiveSheet.AD_BLOCK_SETTINGS)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        PrivacyNavRow(Icons.Outlined.FormatListBulleted, "Filter Subscriptions", "EasyList, EasyPrivacy, AdGuard & custom", Color(0xFF67B7F7)) {
                            onOpenSheet(ActiveSheet.FILTER_LISTS)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        PrivacyNavRow(Icons.Outlined.Rule, "Custom Filtering Rules", "ABP syntax, exceptions & element hiding", Color(0xFFA78BFA)) {
                            onOpenSheet(ActiveSheet.BLOCK_RULES)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        PrivacyNavRow(Icons.Outlined.Security, "Website Whitelist", "Manage permanent & temporary exceptions", colors.warning) {
                            onOpenSheet(ActiveSheet.WHITELIST)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        PrivacyNavRow(Icons.Outlined.NetworkCheck, "Filtering Report & Network Log", "Inspect live intercepted requests", colors.accentSecondary) {
                            onOpenSheet(ActiveSheet.NETWORK_LOG)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusTile(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerCard(modifier = modifier.clickable { onClick() }) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatPill(label: String, count: Long, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$count",
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = GrowzerThemeTokens.colors.textSecondary
        )
    }
}

@Composable
private fun PrivacyNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
    }
}
