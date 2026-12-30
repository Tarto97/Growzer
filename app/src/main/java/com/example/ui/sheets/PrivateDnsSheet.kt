package com.example.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MonitorHeart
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
import com.example.privacy.dns.ControlDProfile
import com.example.privacy.dns.DnsConfig
import com.example.privacy.dns.DnsConnectionState
import com.example.privacy.dns.DnsDiagnosticsSnapshot
import com.example.privacy.dns.DnsFallbackPolicy
import com.example.privacy.dns.DnsFilterCategory
import com.example.privacy.dns.DnsMode
import com.example.privacy.dns.DnsProtocol
import com.example.privacy.dns.DnsProviderPreset
import com.example.privacy.dns.DnsStatusSnapshot
import com.example.privacy.dns.DnsTestResult
import com.example.privacy.dns.DnsValidator
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivateDnsSheet(
    config: DnsConfig,
    status: DnsStatusSnapshot,
    diagnostics: DnsDiagnosticsSnapshot,
    testResult: DnsTestResult?,
    isTesting: Boolean,
    onUpdateConfig: ((DnsConfig) -> DnsConfig) -> Unit,
    onToggleDnsFilterCategory: (DnsFilterCategory, Boolean) -> Unit,
    onAddCustomBlockedDomain: (String) -> Unit,
    onRemoveCustomBlockedDomain: (String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onTestConnection: () -> Unit,
    onClearCache: () -> Unit,
    onResetConfig: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var dohDraft by remember(config.customDohUrl) { mutableStateOf(config.customDohUrl) }
    var dotDraft by remember(config.customDotHostname) { mutableStateOf(config.customDotHostname) }
    var customDomainDraft by remember { mutableStateOf("") }
    val dohCheck = remember(dohDraft) { DnsValidator.validateDohUrl(dohDraft) }
    val dotCheck = remember(dotDraft) { DnsValidator.validateDotHostname(dotDraft) }
    val domainCheck = remember(customDomainDraft) { DnsValidator.validateDomainEntry(customDomainDraft) }

    val stateColor = when (status.state) {
        DnsConnectionState.CONNECTED -> colors.accent
        DnsConnectionState.DEGRADED_FALLBACK -> colors.warning
        DnsConnectionState.FAILED -> colors.danger
        DnsConnectionState.CONNECTING -> colors.accentSecondary
        else -> colors.textSecondary
    }

    GrowzerOverlayScreen(
        title = "Private DNS",
        subtitle = "Browser-isolated DoH / DoT with Control D integration",
        onClose = onClose,
        headerActions = {
            IconButton(onClick = onOpenDiagnostics, modifier = Modifier.testTag("dns_open_diagnostics_button")) {
                Icon(Icons.Outlined.MonitorHeart, contentDescription = "Open DNS diagnostics", tint = colors.accentSecondary)
            }
            IconButton(onClick = onResetConfig, modifier = Modifier.testTag("dns_reset_button")) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset DNS configuration", tint = colors.warning)
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Connection Status & Master Toggle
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
                            text = config.maskedEndpointDisplay,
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
                                text = "Cache: ${status.cacheEntryCount} (H:${status.cacheHits}/M:${status.cacheMisses})",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = "WebView: ${diagnostics.webViewCoverage.label} • OkHttp: ${if (diagnostics.okHttpCovered) "Protected" else "System"} • Downloads: ${if (diagnostics.downloadManagerCovered) "Protected" else "System"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentSecondary
                        )
                        if (!status.lastError.isNullOrBlank()) {
                            Text(status.lastError, style = MaterialTheme.typography.labelSmall, color = colors.danger)
                        }
                    }
                }
            }

            // Configuration Mode
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Configuration Mode", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            DnsMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = config.mode == mode,
                                    onClick = {
                                        onUpdateConfig {
                                            it.copy(
                                                mode = mode,
                                                providerPreset = if (mode == DnsMode.CUSTOM) DnsProviderPreset.CUSTOM
                                                else if (it.providerPreset == DnsProviderPreset.CUSTOM) DnsProviderPreset.CONTROLD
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
                                DnsProtocol.SYSTEM -> "Restores default OS DNS resolution without modifying Android system settings."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            // Provider Catalog
            if (config.mode != DnsMode.CUSTOM) {
                item {
                    GrowzerCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Verified DNS Provider Catalog", style = MaterialTheme.typography.titleSmall, color = colors.accent)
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
                                                it.copy(mode = DnsMode.PROVIDER, providerPreset = preset)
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

            // Control D Free DNS Profiles (shown when Control D selected)
            if (config.mode != DnsMode.CUSTOM && config.providerPreset == DnsProviderPreset.CONTROLD) {
                item {
                    GrowzerCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Control D Free DNS Profiles", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            Text(
                                text = "Officially documented freedns.controld.com profiles. For personalized account profiles, switch to Custom mode and enter your DoH URL or DoT hostname (tokens are masked in diagnostics).",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ControlDProfile.entries.forEach { profile ->
                                    FilterChip(
                                        selected = config.controlDProfile == profile,
                                        onClick = { onUpdateConfig { it.copy(controlDProfile = profile) } },
                                        label = { Text(profile.label) }
                                    )
                                }
                            }
                            Text(
                                text = "${config.controlDProfile.description}\nIPv4: ${config.controlDProfile.ipv4Addresses.joinToString(", ")}\nIPv6: ${config.controlDProfile.ipv6Addresses.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }

            // Custom Provider Configuration
            if (config.mode == DnsMode.CUSTOM) {
                item {
                    GrowzerCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Custom DNS Endpoint", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            if (config.protocol == DnsProtocol.DOH) {
                                OutlinedTextField(
                                    value = dohDraft,
                                    onValueChange = { dohDraft = it },
                                    label = { Text("DoH Endpoint URL") },
                                    placeholder = { Text("https://freedns.controld.com/p2") },
                                    isError = dohDraft.isNotBlank() && !dohCheck.isValid,
                                    supportingText = {
                                        if (dohDraft.isNotBlank() && !dohCheck.isValid) {
                                            Text(dohCheck.errorMessage ?: "Invalid URL", color = colors.danger)
                                        } else {
                                            Text("Custom resolver IDs are masked in logs and diagnostics.", color = colors.textSecondary)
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
                                    placeholder = { Text("p2.freedns.controld.com") },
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

            // Fallback Policy, Proxy & Address Family Options
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Fallback Policy & Transport Options", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        DnsFallbackPolicy.entries.forEach { policy ->
                            val selected = config.fallbackPolicy == policy
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onUpdateConfig { it.copy(fallbackPolicy = policy) } }
                                    .padding(vertical = 8.dp, horizontal = 4.dp)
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
                        ToggleRow(
                            title = "WebView Loopback Proxy (Option A)",
                            subtitle = "Route WebView via local 127.0.0.1 CONNECT tunnel (no MITM)",
                            checked = config.webViewProxyEnabled,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(webViewProxyEnabled = checked) } }
                        )
                        ToggleRow(
                            title = "IPv4 Resolution (A)",
                            subtitle = "Query standard IPv4 host records",
                            checked = config.supportIpv4,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(supportIpv4 = checked) } }
                        )
                        ToggleRow(
                            title = "IPv6 Resolution (AAAA)",
                            subtitle = "Query IPv6 host records when supported",
                            checked = config.supportIpv6,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(supportIpv6 = checked) } }
                        )
                        ToggleRow(
                            title = "TTL DNS Cache",
                            subtitle = "Cache records in memory (no query history logged)",
                            checked = config.cacheEnabled,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(cacheEnabled = checked) } }
                        )
                    }
                }
            }

            // Control D-Inspired Local DNS Filtering Module
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToggleRow(
                            title = "Local DNS Filtering Module",
                            subtitle = "Independent from AdBlock & upstream provider; respects site whitelist first",
                            checked = config.localDnsFilterEnabled,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(localDnsFilterEnabled = checked) } }
                        )
                        if (config.localDnsFilterEnabled) {
                            val upstream = config.activeUpstreamCategories
                            DnsFilterCategory.entries.forEach { cat ->
                                val handledUpstream = cat in upstream
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (handledUpstream) "${cat.label} (Provider + Local)" else cat.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = if (handledUpstream) "Also filtered upstream by ${config.providerPreset.label}" else cat.description,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                    Switch(
                                        checked = cat in config.dnsFilterCategories,
                                        onCheckedChange = { onToggleDnsFilterCategory(cat, it) }
                                    )
                                }
                            }
                            HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = customDomainDraft,
                                    onValueChange = { customDomainDraft = it },
                                    label = { Text("Block domain") },
                                    placeholder = { Text("tracker.example.com") },
                                    isError = customDomainDraft.isNotBlank() && !domainCheck.isValid,
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        if (domainCheck.isValid) {
                                            onAddCustomBlockedDomain(customDomainDraft)
                                            customDomainDraft = ""
                                        }
                                    },
                                    enabled = domainCheck.isValid
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = "Add blocked DNS domain", tint = colors.accent)
                                }
                            }
                            if (config.dnsCustomBlockedDomains.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    config.dnsCustomBlockedDomains.sorted().forEach { domain ->
                                        FilterChip(
                                            selected = true,
                                            onClick = { onRemoveCustomBlockedDomain(domain) },
                                            label = { Text(domain) },
                                            trailingIcon = {
                                                Icon(Icons.Outlined.Close, contentDescription = "Remove $domain", modifier = Modifier.size(16.dp))
                                            }
                                        )
                                    }
                                }
                            }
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
                        onClick = onOpenDiagnostics,
                        modifier = Modifier.weight(1f).testTag("dns_diagnostics_button")
                    ) {
                        Icon(Icons.Outlined.MonitorHeart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Diagnostics")
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onClearCache,
                    modifier = Modifier.fillMaxWidth().testTag("dns_clear_cache_button")
                ) {
                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear DNS Cache")
                }
            }

            // Test Result Card
            if (testResult != null) {
                item {
                    GrowzerCard(isHighlighted = testResult.success && !testResult.usedFallback) {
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

            // Isolation & Scope Note
            item {
                Surface(
                    color = colors.surfaceSecondary,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.accentSecondary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Isolation: Growzer DNS never changes Android system Private DNS or other apps. When WebView Loopback Proxy is active, Growzer binds a local 127.0.0.1 HTTP/HTTPS CONNECT tunnel via AndroidX ProxyController without decrypting TLS traffic. Open Diagnostics to verify live coverage.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
