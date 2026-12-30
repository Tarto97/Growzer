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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.example.privacy.popup.PopupConfig
import com.example.privacy.popup.PopupDecisionAction
import com.example.privacy.popup.PopupEventRecord
import com.example.privacy.popup.PopupMode
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun PopupProtectionSheet(
    config: PopupConfig,
    events: List<PopupEventRecord>,
    activeHost: String,
    canNavigateBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    onUpdateConfig: ((PopupConfig) -> PopupConfig) -> Unit,
    onAddAllowlist: (String) -> Unit,
    onRemoveAllowlist: (String) -> Unit,
    onAddBlocklist: (String) -> Unit,
    onRemoveBlocklist: (String) -> Unit,
    onClearHistory: () -> Unit,
    onResetRules: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var allowInput by rememberSaveable { mutableStateOf("") }
    var blockInput by rememberSaveable { mutableStateOf("") }

    GrowzerOverlayScreen(
        title = "Popup Protection",
        subtitle = if (config.enabled) "${config.mode.label} mode · ${events.count { it.action == PopupDecisionAction.BLOCK }} blocked" else "Disabled",
        canNavigateBack = canNavigateBack,
        onBack = onBack,
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GrowzerCard(isHighlighted = config.enabled) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Intelligent Popup Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                Text(
                                    "On-device protection against popup ads, pop-unders, and forced redirects.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = { en -> onUpdateConfig { it.copy(enabled = en) } },
                                modifier = Modifier.testTag("popup_master_switch")
                            )
                        }
                        Text("Protection Mode", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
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
                        Text(
                            config.mode.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Detection Rules", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        PopupToggleRow(
                            title = "Block Pop-under Windows",
                            subtitle = "Stop background windows opened without direct intent",
                            checked = config.blockPopUnder,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(blockPopUnder = v) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        PopupToggleRow(
                            title = "Block Automatic Redirects",
                            subtitle = "Catch non-gesture redirect chains and ad hops",
                            checked = config.blockAutoRedirects,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(blockAutoRedirects = v) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        PopupToggleRow(
                            title = "Suspicious Network Detection",
                            subtitle = "Identify known popup networks and burst attempts",
                            checked = config.suspiciousDetection,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(suspiciousDetection = v) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        PopupToggleRow(
                            title = "Show Action Notifications",
                            subtitle = "Offer quick Allow Once or Always Allow banners",
                            checked = config.notificationsEnabled,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(notificationsEnabled = v) } }
                        )
                    }
                }
            }

            // Allowlist
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Trusted Domain Allowlist", style = MaterialTheme.typography.titleSmall, color = colors.accent, modifier = Modifier.weight(1f))
                            if (activeHost.isNotBlank() && !activeHost.startsWith("growzer://")) {
                                TextButton(onClick = { onAddAllowlist(activeHost) }) {
                                    Text("Add Current")
                                }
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
                        if (config.allowlist.isEmpty()) {
                            Text("No trusted domains added yet.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        } else {
                            config.allowlist.sorted().forEach { domain ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.accent)
                                    Spacer(Modifier.width(8.dp))
                                    Text(domain, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono), color = colors.textPrimary, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onRemoveAllowlist(domain) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove $domain", tint = colors.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Blocklist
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
                        if (config.blocklist.isEmpty()) {
                            Text("No custom blocked domains.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        } else {
                            config.blocklist.sorted().forEach { domain ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Outlined.Block, contentDescription = null, tint = colors.danger)
                                    Spacer(Modifier.width(8.dp))
                                    Text(domain, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono), color = colors.textPrimary, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onRemoveBlocklist(domain) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove $domain", tint = colors.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Recent Events
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Recent Popup Activity (${events.size})", style = MaterialTheme.typography.titleSmall, color = colors.accent, modifier = Modifier.weight(1f))
                            if (events.isNotEmpty()) {
                                TextButton(onClick = onClearHistory) { Text("Clear") }
                            }
                        }
                        if (events.isEmpty()) {
                            Text(
                                "No popup events recorded in this session.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        } else {
                            events.take(25).forEach { ev ->
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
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
                                                "${ev.destinationHost} (${ev.eventType.label})",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "From ${ev.originHost} • ${ev.reason}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.textSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (ev.action != PopupDecisionAction.ALLOW && ev.destinationHost != "unknown") {
                                            TextButton(onClick = { onAddAllowlist(ev.destinationHost) }) {
                                                Text("Allow")
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = colors.border.copy(alpha = 0.35f))
                                }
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
                    Text("Reset Popup Protection Rules")
                }
            }
        }
    }
}

@Composable
private fun PopupToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
