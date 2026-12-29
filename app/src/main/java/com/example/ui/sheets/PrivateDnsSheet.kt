package com.example.ui.sheets

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsConnectionState
import com.example.privacy.dns.DnsFallbackPolicy
import com.example.privacy.dns.DnsMode
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsProviderPreset
import com.example.privacy.dns.DnsStatusSnapshot
import com.example.privacy.dns.DnsTestResult
import com.example.privacy.dns.DnsValidator
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun PrivateDnsSheet(
    config: DnsConfig,
    status: DnsStatusSnapshot,
    testResult: DnsTestResult?,
    isTesting: Boolean,
    onUpdateConfig: ((DnsConfig) -> DnsConfig) -> Unit,
    onTestConnection: () -> Unit,
    onClearCache: () -> Unit,
    onResetConfig: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var dohDraft by remember(config.customDohUrl) { mutableStateOf(config.customDohUrl) }
    var dotDraft by remember(config.customDotHostname) { mutableStateOf(config.customDotHostname) }
    val dohCheck = remember(dohDraft) { DnsValidator.validateDohUrl(dohDraft) }
    val dotCheck = remember(dotDraft) { DnsValidator.validateDotHostname(dotDraft) }

    val stateColor = when (status.state) {
        DnsConnectionState.CONNECTED -> colors.accent
        DnsConnectionState.DEGRADED_FALLBACK -> colors.warning
        DnsConnectionState.FAILED -> colors.danger
        DnsConnectionState.CONNECTING -> colors.accentSecondary
        else -> colors.textSecondary
    }

    GrowzerOverlayScreen(
        title = "Private DNS",
        subtitle = "Encrypted DNS-over-HTTPS (DoH) & DNS-over-TLS (DoT)",
        onClose = onClose,
        headerActions = {
            IconButton(onClick = onResetConfig, modifier = Modifier.testTag("dns_reset_button")) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset DNS configuration", tint = colors.warning)
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Connection Status Card
            item {
                GrowzerCard(isHighlighted = config.enabled && status.state == DnsConnectionState.CONNECTED) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(stateColor)
                                )
                                Text(
                                    text = status.state.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = stateColor
                                )
                            }
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = { enabled -> onUpdateConfig { it.copy(enabled = enabled) } },
                                modifier = Modifier.testTag("dns_enable_switch")
                            )
                        }
                        Text(config.activeProviderLabel, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                        Text(
                            text = config.activeEndpointDisplay,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = colors.textSecondary
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Latency: ${status.lastLatencyMs?.let { "${it} ms" } ?: "—"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                            Text(
                                text = "Cache: ${status.cacheEntryCount} entries",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                        }
                        if (!status.lastError.isNullOrBlank()) {
                            Text(status.lastError, style = MaterialTheme.typography.labelSmall, color = colors.danger)
                        }
                    }
                }
            }

            // Configuration Mode (Automatic / Provider / Custom)
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Configuration Mode", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DnsMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = config.mode == mode,
                                    onClick = {
                                        onUpdateConfig {
                                            it.copy(
                                                mode = mode,
                                                providerPreset = if (mode == DnsMode.CUSTOM) DnsProviderPreset.CUSTOM
                                                else if (it.providerPreset == DnsProviderPreset.CUSTOM) DnsProviderPreset.CLOUDFLARE
                                                else it.providerPreset
                                            )
                                        }
                                    },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        Text(config.mode.description, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    }
                }
            }

            // Protocol Selector
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("DNS Protocol", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DnsProtocol.entries.forEach { proto ->
                                FilterChip(
                                    selected = config.protocol == proto,
                                    onClick = { onUpdateConfig { it.copy(protocol = proto) } },
                                    label = { Text(proto.shortLabel) }
                                )
                            }
                        }
                        Text(
                            text = when (config.protocol) {
                                DnsProtocol.DOH -> "RFC 8484 wire-format DNS encrypted inside HTTPS POST with strict TLS verification."
                                DnsProtocol.DOT -> "RFC 7858 encrypted DNS over TCP/TLS port 853 with SNI & certificate hostname check."
                                DnsProtocol.SYSTEM -> "Uses the Android device's standard OS DNS resolution."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            // Provider Presets (when not in Custom mode)
            if (config.mode != DnsMode.CUSTOM) {
                item {
                    GrowzerCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("DNS Provider", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            DnsProviderPreset.entries.filterNot { it == DnsProviderPreset.CUSTOM }.forEach { preset ->
                                val selected = config.providerPreset == preset
                                Surface(
                                    color = if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceSecondary,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onUpdateConfig {
                                                it.copy(
                                                    mode = DnsMode.PROVIDER,
                                                    providerPreset = preset
                                                )
                                            }
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Dns,
                                            contentDescription = null,
                                            tint = if (selected) colors.accent else colors.textSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(preset.label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                            Text(preset.description, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                        }
                                        if (preset.supportsFiltering) {
                                            Surface(
                                                color = colors.accentSecondary.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    "Filter",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.accentSecondary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Custom Provider Configuration
            if (config.mode == DnsMode.CUSTOM) {
                item {
                    GrowzerCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Custom DNS Provider", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            if (config.protocol == DnsProtocol.DOH) {
                                OutlinedTextField(
                                    value = dohDraft,
                                    onValueChange = { dohDraft = it },
                                    label = { Text("DoH Endpoint URL") },
                                    placeholder = { Text("https://dns.example.com/dns-query") },
                                    isError = dohDraft.isNotBlank() && !dohCheck.isValid,
                                    supportingText = {
                                        if (dohDraft.isNotBlank() && !dohCheck.isValid) {
                                            Text(dohCheck.errorMessage ?: "Invalid URL", color = colors.danger)
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("dns_custom_doh_input")
                                )
                                Button(
                                    onClick = { onUpdateConfig { it.copy(customDohUrl = dohDraft.trim()) } },
                                    enabled = dohCheck.isValid,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Apply DoH Endpoint")
                                }
                            } else if (config.protocol == DnsProtocol.DOT) {
                                OutlinedTextField(
                                    value = dotDraft,
                                    onValueChange = { dotDraft = it },
                                    label = { Text("DoT Hostname") },
                                    placeholder = { Text("dns.quad9.net") },
                                    isError = dotDraft.isNotBlank() && !dotCheck.isValid,
                                    supportingText = {
                                        if (dotDraft.isNotBlank() && !dotCheck.isValid) {
                                            Text(dotCheck.errorMessage ?: "Invalid hostname", color = colors.danger)
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("dns_custom_dot_input")
                                )
                                Button(
                                    onClick = { onUpdateConfig { it.copy(customDotHostname = dotDraft.trim()) } },
                                    enabled = dotCheck.isValid,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Apply DoT Hostname")
                                }
                            }
                        }
                    }
                }
            }

            // Fallback Policy & IPv6/Cache
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Fallback Policy & Options", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        DnsFallbackPolicy.entries.forEach { policy ->
                            val selected = config.fallbackPolicy == policy
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onUpdateConfig { it.copy(fallbackPolicy = policy) } }
                                    .padding(vertical = 6.dp, horizontal = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) colors.accent else colors.surfaceSecondary)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(policy.label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                    Text(policy.description, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                }
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("IPv6 Resolution (AAAA)", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Query both IPv4 and IPv6 records", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                            Switch(
                                checked = config.supportIpv6,
                                onCheckedChange = { checked -> onUpdateConfig { it.copy(supportIpv6 = checked) } }
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("TTL DNS Cache", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Cache resolved records in memory (no query log)", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                            Switch(
                                checked = config.cacheEnabled,
                                onCheckedChange = { checked -> onUpdateConfig { it.copy(cacheEnabled = checked) } }
                            )
                        }
                    }
                }
            }

            // Diagnostics & Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onTestConnection,
                        enabled = !isTesting,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        modifier = Modifier.weight(1f).testTag("dns_test_button")
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.bg)
                        } else {
                            Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (isTesting) "Testing…" else "Test DNS")
                    }
                    OutlinedButton(
                        onClick = onClearCache,
                        modifier = Modifier.weight(1f).testTag("dns_clear_cache_button")
                    ) {
                        Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Cache")
                    }
                }
            }

            // Test Result Card
            if (testResult != null) {
                item {
                    GrowzerCard(isHighlighted = testResult.success) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (testResult.success && !testResult.usedFallback) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = if (testResult.success && !testResult.usedFallback) colors.accent else colors.warning
                                )
                                Text(
                                    text = if (testResult.success) "Resolved ${testResult.sampleHost} in ${testResult.latencyMs} ms" else "DNS Test Failed",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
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

            // Transparent Android WebView Privacy Note
            item {
                Surface(
                    color = colors.surfaceSecondary,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.accentSecondary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Scope & Privacy: Growzer routes its controlled OkHttp networking (filter updates, download manager, and DNS diagnostics) through this encrypted DNS resolver without logging query history or altering Android system DNS. Android System WebView uses Chromium's internal resolver and does not expose a per-WebView DNS hook without a VPN or MITM proxy.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}
