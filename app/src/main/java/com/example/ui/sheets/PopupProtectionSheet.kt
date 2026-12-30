package com.example.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdsClick
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ActiveSheet
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.popup.DomainProtectionProfile
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupDecisionAction
import com.example.privacy.popup.PopupEventRecord
import com.example.privacy.popup.PopupMode
import com.example.privacy.popup.ProtectionStats
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun PopupProtectionSheet(
    config: PopupConfig,
    events: List<PopupEventRecord>,
    stats: ProtectionStats,
    adBlockConfig: AdBlockConfig,
    activeHost: String,
    canNavigateBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    onUpdateConfig: ((PopupConfig) -> PopupConfig) -> Unit,
    onUpdateAdBlockConfig: ((AdBlockConfig) -> AdBlockConfig) -> Unit,
    onAddAllowlist: (String) -> Unit,
    onRemoveAllowlist: (String) -> Unit,
    onAddBlocklist: (String) -> Unit,
    onRemoveBlocklist: (String) -> Unit,
    onUpdateDomainProfile: (String, DomainProtectionProfile) -> Unit,
    onResetDomainProfile: (String) -> Unit,
    onStartElementInspection: () -> Unit,
    onRestoreRemovedElements: () -> Unit,
    onOpenSheet: (ActiveSheet) -> Unit,
    onClearHistory: () -> Unit,
    onResetRules: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var allowInput by rememberSaveable { mutableStateOf("") }
    var blockInput by rememberSaveable { mutableStateOf("") }
    val normalizedActiveHost = activeHost.lowercase().removePrefix("www.").takeIf {
        it.isNotBlank() && !it.startsWith("growzer://")
    }

    GrowzerOverlayScreen(
        title = "Ad & Popup Protection",
        subtitle = if (config.enabled) "${config.mode.label} • ${stats.totalActions} actions completed" else "Disabled",
        canNavigateBack = canNavigateBack,
        onBack = onBack,
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Real Completed-Action Statistics Overview
            item {
                GrowzerCard(isHighlighted = config.enabled) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("Protection Activity (Completed Actions)", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StatTile("Popups", stats.blockedPopups, Modifier.weight(1f))
                            StatTile("Pop-unders", stats.blockedPopUnders, Modifier.weight(1f))
                            StatTile("Redirects", stats.blockedRedirects, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StatTile("Network Ads", stats.blockedNetworkAds, Modifier.weight(1f))
                            StatTile("In-page Ads", stats.removedInPageAds, Modifier.weight(1f))
                            StatTile("Overlays", stats.dismissedOverlays, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StatTile("Banners", stats.removedBanners, Modifier.weight(1f))
                            StatTile("Click Layers", stats.neutralizedClickLayers, Modifier.weight(1f))
                            StatTile("Video Ads", stats.blockedVideoAds, Modifier.weight(1f))
                        }
                        if (stats.suppressedRepeatedAds > 0) {
                            Text(
                                "Repeated ads suppressed: ${stats.suppressedRepeatedAds}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }

            // 2. General Protection
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("General Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        PopupToggleRow(
                            title = "Master Protection Switch",
                            subtitle = "Enable layered popup, redirect, in-page, and overlay protection",
                            checked = config.enabled,
                            onCheckedChange = { en -> onUpdateConfig { it.copy(enabled = en) } },
                            tag = "popup_master_switch"
                        )
                        Text("Adaptive Mode", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(PopupMode.entries) { mode ->
                                FilterChip(
                                    selected = config.mode == mode,
                                    onClick = { onUpdateConfig { it.copy(mode = mode) } },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("popup_mode_${mode.id}")
                                )
                            }
                        }
                        Text(config.mode.description, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        PopupToggleRow(
                            title = "Protection Notifications",
                            subtitle = "Show non-blocking action banners with Allow Once / Always Allow",
                            checked = config.notificationsEnabled,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(notificationsEnabled = v) } }
                        )
                        PopupToggleRow(
                            title = "Local Smart Learning",
                            subtitle = "Remember your allow/block choices on-device (no cloud AI)",
                            checked = config.localLearningEnabled,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(localLearningEnabled = v) } }
                        )
                    }
                }
            }

            // 3. Browser Popup Protection
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Browser Popup Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        PopupToggleRow("Block New Windows", "Stop unwanted window.open() and unrequested tabs", config.blockNewWindows) { v ->
                            onUpdateConfig { it.copy(blockNewWindows = v) }
                        }
                        PopupToggleRow("Block Pop-under Windows", "Prevent cross-domain background ad windows", config.blockPopUnder) { v ->
                            onUpdateConfig { it.copy(blockPopUnder = v) }
                        }
                        PopupToggleRow("User Gesture Validation", "Preserve direct user clicks, login, and payment windows", config.userGestureValidation) { v ->
                            onUpdateConfig { it.copy(userGestureValidation = v) }
                        }
                    }
                }
            }

            // 4. Redirect Protection
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Redirect Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        PopupToggleRow("Block Suspicious Redirects", "Stop forced JS, meta-refresh, and ad landing redirects", config.blockAutoRedirects) { v ->
                            onUpdateConfig { it.copy(blockAutoRedirects = v) }
                        }
                        PopupToggleRow("Redirect Chain Detection", "Track and break multi-hop redirect loops per tab", config.detectRedirectChains) { v ->
                            onUpdateConfig { it.copy(detectRedirectChains = v) }
                        }
                        PopupToggleRow("Automatic Redirect Notifications", "Offer Go Back and Allow Once when a redirect is caught", config.redirectNotifications) { v ->
                            onUpdateConfig { it.copy(redirectNotifications = v) }
                        }
                    }
                }
            }

            // 5. In-page Advertisement Protection
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("In-page Advertisement Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        PopupToggleRow("Block In-page Advertisements", "Multi-signal DOM, origin, and behavioral detection", config.blockInPageAds) { v ->
                            onUpdateConfig { it.copy(blockInPageAds = v) }
                        }
                        PopupToggleRow("Detect Full-Screen Overlays", "Dismiss or hide confirmed full-screen ad layers", config.detectFullScreenOverlays) { v ->
                            onUpdateConfig { it.copy(detectFullScreenOverlays = v) }
                        }
                        PopupToggleRow("Detect Modal Advertisements", "Target promotional popups while protecting login/forms", config.detectModalAds) { v ->
                            onUpdateConfig { it.copy(detectModalAds = v) }
                        }
                        PopupToggleRow("Block Sticky Advertisements", "Hide sticky bars paired with advertising signals", config.blockStickyAds) { v ->
                            onUpdateConfig { it.copy(blockStickyAds = v) }
                        }
                        PopupToggleRow("Block Floating Banners", "Suppress floating ad containers and repeat banners", config.blockFloatingBanners) { v ->
                            onUpdateConfig { it.copy(blockFloatingBanners = v) }
                        }
                        PopupToggleRow("Detect Suspicious Click Layers", "Neutralize transparent overlays blocking page clicks", config.detectSuspiciousClickLayers) { v ->
                            onUpdateConfig { it.copy(detectSuspiciousClickLayers = v) }
                        }
                        PopupToggleRow("Detect Third-Party Ad Widgets", "Combine third-party origin with DOM/visual signals", config.detectThirdPartyWidgets) { v ->
                            onUpdateConfig { it.copy(detectThirdPartyWidgets = v) }
                        }
                        PopupToggleRow("Smart Close Button Detection", "Use verified ad close controls before cosmetic hiding", config.smartCloseButtonDetection) { v ->
                            onUpdateConfig { it.copy(smartCloseButtonDetection = v) }
                        }
                        PopupToggleRow("Protect Video Player Overlays", "Remove ad layers covering video without touching controls", config.protectVideoAds) { v ->
                            onUpdateConfig { it.copy(protectVideoAds = v) }
                        }
                    }
                }
            }

            // 6. Network Protection
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Network Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        PopupToggleRow("Advertising Domain Filtering", "Intercept ad requests via WebView when supported", adBlockConfig.masterEnabled) { v ->
                            onUpdateAdBlockConfig { it.copy(masterEnabled = v) }
                        }
                        PopupToggleRow("Tracking Protection", "Block trackers, analytics, and social beacons", adBlockConfig.trackingProtectionEnabled) { v ->
                            onUpdateAdBlockConfig { it.copy(trackingProtectionEnabled = v) }
                        }
                        PopupToggleRow("Automatic Filter Updates", "Periodically refresh enabled EasyList / AdGuard lists", adBlockConfig.autoUpdateEnabled) { v ->
                            onUpdateAdBlockConfig { it.copy(autoUpdateEnabled = v) }
                        }
                        Text(
                            "Note: Android WebView request interception applies only to requests routed through shouldInterceptRequest().",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onOpenSheet(ActiveSheet.FILTER_LISTS) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.FilterList, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Filter Lists")
                            }
                            OutlinedButton(onClick = { onOpenSheet(ActiveSheet.AD_BLOCK_SETTINGS) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Security, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Ad Settings")
                            }
                        }
                    }
                }
            }

            // 7. Advanced Management: Element Inspection, Restore, Custom Rules
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Advanced Management", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onStartElementInspection,
                                enabled = normalizedActiveHost != null,
                                modifier = Modifier.weight(1f).testTag("popup_inspect_element_button")
                            ) {
                                Icon(Icons.Outlined.TouchApp, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Inspect Element")
                            }
                            OutlinedButton(
                                onClick = onRestoreRemovedElements,
                                enabled = normalizedActiveHost != null,
                                modifier = Modifier.weight(1f).testTag("popup_restore_elements_button")
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Restore Hidden")
                            }
                        }
                        OutlinedButton(onClick = { onOpenSheet(ActiveSheet.BLOCK_RULES) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.AdsClick, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Manage Custom Cosmetic & Domain Rules")
                        }
                    }
                }
            }

            // 8. Per-Site Protection Profile for Active Host
            if (normalizedActiveHost != null) {
                val profile = config.domainProfiles[normalizedActiveHost] ?: DomainProtectionProfile()
                item {
                    GrowzerCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Site Profile: $normalizedActiveHost", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                    Text("Override individual protection layers for this site only", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                }
                                if (config.domainProfiles.containsKey(normalizedActiveHost)) {
                                    TextButton(onClick = { onResetDomainProfile(normalizedActiveHost) }) {
                                        Text("Reset")
                                    }
                                }
                            }
                            PopupToggleRow("Allow Popups on This Site", "Useful for login or payment popups", profile.allowPopups) { v ->
                                onUpdateDomainProfile(normalizedActiveHost, profile.copy(allowPopups = v))
                            }
                            PopupToggleRow("Allow Redirects on This Site", "Disable redirect blocking on this host", profile.allowRedirects) { v ->
                                onUpdateDomainProfile(normalizedActiveHost, profile.copy(allowRedirects = v))
                            }
                            PopupToggleRow("Allow In-page Ads / Widgets", "Keep embedded widgets or iframes intact", profile.allowInPageAds) { v ->
                                onUpdateDomainProfile(normalizedActiveHost, profile.copy(allowInPageAds = v))
                            }
                            PopupToggleRow("Allow Overlays & Modals", "Preserve custom modals on this site", profile.allowOverlays) { v ->
                                onUpdateDomainProfile(normalizedActiveHost, profile.copy(allowOverlays = v))
                            }
                            PopupToggleRow("Allow Sticky / Floating Bars", "Keep floating controls visible", profile.allowBanners) { v ->
                                onUpdateDomainProfile(normalizedActiveHost, profile.copy(allowBanners = v))
                            }
                            PopupToggleRow("Keep Video Player Unfiltered", "Disable video overlay protection here", profile.allowVideoAds) { v ->
                                onUpdateDomainProfile(normalizedActiveHost, profile.copy(allowVideoAds = v))
                            }
                        }
                    }
                }
            }

            // 9. Allowlist & Blocklist
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Trusted Domain Allowlist", style = MaterialTheme.typography.titleSmall, color = colors.accent, modifier = Modifier.weight(1f))
                            if (normalizedActiveHost != null) {
                                TextButton(onClick = { onAddAllowlist(normalizedActiveHost) }) { Text("Add Current") }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = allowInput,
                                onValueChange = { allowInput = it },
                                label = { Text("example.com") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (allowInput.isNotBlank()) {
                                        onAddAllowlist(allowInput)
                                        allowInput = ""
                                    }
                                },
                                modifier = Modifier.testTag("popup_add_allow_button")
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Add trusted domain")
                            }
                        }
                        config.allowlist.sorted().forEach { domain ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.accent)
                                Spacer(Modifier.width(8.dp))
                                Text(domain, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono), modifier = Modifier.weight(1f))
                                IconButton(onClick = { onRemoveAllowlist(domain) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove $domain")
                                }
                            }
                        }
                    }
                }
            }

            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Custom Blocked Domains", style = MaterialTheme.typography.titleSmall, color = colors.warning)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = blockInput,
                                onValueChange = { blockInput = it },
                                label = { Text("ads.example.com") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (blockInput.isNotBlank()) {
                                        onAddBlocklist(blockInput)
                                        blockInput = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.warning),
                                modifier = Modifier.testTag("popup_add_block_button")
                            ) {
                                Icon(Icons.Outlined.Block, contentDescription = "Block domain")
                            }
                        }
                        config.blocklist.sorted().forEach { domain ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Outlined.Block, contentDescription = null, tint = colors.danger)
                                Spacer(Modifier.width(8.dp))
                                Text(domain, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono), modifier = Modifier.weight(1f))
                                IconButton(onClick = { onRemoveBlocklist(domain) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove $domain")
                                }
                            }
                        }
                    }
                }
            }

            // 10. Event History
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Protection Event History (${events.size})", style = MaterialTheme.typography.titleSmall, color = colors.accent, modifier = Modifier.weight(1f))
                            if (events.isNotEmpty()) {
                                TextButton(onClick = onClearHistory) { Text("Clear") }
                            }
                        }
                        if (events.isEmpty()) {
                            Text("No protection actions recorded in this session.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        } else {
                            events.take(30).forEach { ev ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Icon(
                                        imageVector = when (ev.action) {
                                            PopupDecisionAction.BLOCK -> Icons.Outlined.Block
                                            PopupDecisionAction.ALLOW -> Icons.Outlined.CheckCircle
                                            PopupDecisionAction.ASK_USER -> Icons.Outlined.NotificationsActive
                                        },
                                        contentDescription = null,
                                        tint = when (ev.action) {
                                            PopupDecisionAction.BLOCK -> colors.danger
                                            PopupDecisionAction.ALLOW -> colors.accent
                                            PopupDecisionAction.ASK_USER -> colors.warning
                                        }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${ev.category.label} · ${ev.result} (${ev.destinationHost})",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${ev.classification.label} • ${ev.reason}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (ev.action != PopupDecisionAction.ALLOW && ev.destinationHost != "unknown") {
                                        TextButton(onClick = { onAddAllowlist(ev.destinationHost) }) { Text("Allow") }
                                    }
                                }
                                HorizontalDivider(color = colors.border.copy(alpha = 0.35f))
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onResetRules,
                    modifier = Modifier.fillMaxWidth().testTag("popup_reset_button")
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Reset All Protection Rules & Learned Data")
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: Long, modifier: Modifier = Modifier) {
    val colors = GrowzerThemeTokens.colors
    Surface(
        color = colors.surfaceSecondary,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                color = if (value > 0) colors.accent else colors.textPrimary
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun PopupToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier
        )
    }
}
