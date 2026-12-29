package com.example.ui.sheets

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ActiveSheet
import com.example.data.FilterSubscriptionEntity
import com.example.data.WhitelistedDomainEntity
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.FilterCategory
import com.example.privacy.adblock.PrivacyStatsSnapshot
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdBlockSettingsSheet(
    config: AdBlockConfig,
    stats: PrivacyStatsSnapshot,
    onUpdateConfig: ((AdBlockConfig) -> AdBlockConfig) -> Unit,
    onToggleCategory: (FilterCategory, Boolean) -> Unit,
    onUpdateAllFilters: () -> Unit,
    onClearFilterCache: () -> Unit,
    onResetSettings: () -> Unit,
    onOpenSheet: (ActiveSheet) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors

    GrowzerOverlayScreen(
        title = "Ad Blocking",
        subtitle = "${stats.loadedRuleCount} rules · ${stats.totalBlocked} blocked total",
        onClose = onClose,
        headerActions = {
            IconButton(onClick = onResetSettings, modifier = Modifier.testTag("adblock_reset_button")) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset Ad Blocking settings", tint = colors.warning)
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Core Protection Switches
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Core Protection", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        ToggleSettingItem("Enable Ad Blocking", "Master switch for request & cosmetic filtering", config.masterEnabled) {
                            onUpdateConfig { cfg -> cfg.copy(masterEnabled = it) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        ToggleSettingItem("Tracking Protection", "Block cross-site trackers, analytics & social pixels", config.trackingProtectionEnabled) {
                            onUpdateConfig { cfg -> cfg.copy(trackingProtectionEnabled = it) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        ToggleSettingItem("Annoyance Blocking", "Block popups, push prompts & cookie banners", config.annoyanceBlockingEnabled) {
                            onUpdateConfig { cfg -> cfg.copy(annoyanceBlockingEnabled = it) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        ToggleSettingItem("Automatic Filter Updates", "Refresh stale enabled lists daily when online", config.autoUpdateEnabled) {
                            onUpdateConfig { cfg -> cfg.copy(autoUpdateEnabled = it) }
                        }
                    }
                }
            }

            // Management Navigation Links
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        NavLinkItem(Icons.Outlined.FormatListBulleted, "Manage Filter Lists", "${stats.activeListsCount} active subscriptions") {
                            onOpenSheet(ActiveSheet.FILTER_LISTS)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        NavLinkItem(Icons.Outlined.Rule, "Manage Custom Rules", "ABP syntax, domain & CSS hiding editor") {
                            onOpenSheet(ActiveSheet.BLOCK_RULES)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        NavLinkItem(Icons.Outlined.Security, "Manage Whitelist", "Permanent & temporary site exceptions") {
                            onOpenSheet(ActiveSheet.WHITELIST)
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f), modifier = Modifier.padding(horizontal = 14.dp))
                        NavLinkItem(Icons.Outlined.NetworkCheck, "View Blocking Statistics", "Detailed intercepted request log") {
                            onOpenSheet(ActiveSheet.NETWORK_LOG)
                        }
                    }
                }
            }

            // Quick Actions
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onUpdateAllFilters,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update Lists")
                    }
                    OutlinedButton(
                        onClick = onClearFilterCache,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Cache")
                    }
                }
            }

            // 9 Independent Filter Categories
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Filter Categories (9)", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        FilterCategory.entries.forEachIndexed { idx, cat ->
                            if (idx > 0) HorizontalDivider(color = colors.border.copy(alpha = 0.4f))
                            ToggleSettingItem(
                                title = cat.label,
                                subtitle = cat.description,
                                checked = cat in config.enabledCategories,
                                onCheckedChange = { onToggleCategory(cat, it) }
                            )
                        }
                    }
                }
            }

            // Category Stats Summary
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Blocked Breakdown", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        BreakdownRow("Advertisements", stats.adsBlocked)
                        BreakdownRow("Trackers", stats.trackersBlocked)
                        BreakdownRow("Analytics", stats.analyticsBlocked)
                        BreakdownRow("Social Trackers", stats.socialBlocked)
                        BreakdownRow("Malicious Domains", stats.maliciousBlocked)
                        BreakdownRow("Annoyances", stats.annoyancesBlocked)
                        BreakdownRow("Cookie Notices", stats.cookieNoticesBlocked)
                    }
                }
            }
        }
    }
}

@Composable
fun FilterListsSheet(
    subscriptions: List<FilterSubscriptionEntity>,
    isUpdating: Boolean,
    onToggleSubscription: (String, Boolean) -> Unit,
    onUpdateSingle: (FilterSubscriptionEntity) -> Unit,
    onUpdateAll: () -> Unit,
    onAddCustom: (name: String, url: String, category: FilterCategory) -> Unit,
    onDeleteCustom: (FilterSubscriptionEntity) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    var showAddDialog by remember { mutableStateOf(false) }

    GrowzerOverlayScreen(
        title = "Filter Lists",
        subtitle = "${subscriptions.count { it.enabled }} enabled of ${subscriptions.size}",
        onClose = onClose,
        headerActions = {
            if (isUpdating) {
                Box(modifier = Modifier.padding(end = 8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.accent)
                }
            } else {
                IconButton(onClick = onUpdateAll, modifier = Modifier.testTag("filters_update_all_button")) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Update all filter lists", tint = colors.accent)
                }
            }
            IconButton(onClick = { showAddDialog = true }, modifier = Modifier.testTag("filters_add_button")) {
                Icon(Icons.Outlined.Add, contentDescription = "Add custom filter list", tint = colors.accent)
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(subscriptions, key = { it.id }) { sub ->
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sub.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                                Text(sub.description, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                            Switch(
                                checked = sub.enabled,
                                onCheckedChange = { onToggleSubscription(sub.id, it) }
                            )
                        }
                        Text(
                            text = sub.url,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val updatedText = if (sub.lastUpdatedAt > 0L) dateFmt.format(Date(sub.lastUpdatedAt)) else "Not downloaded"
                            Text(
                                text = "${sub.ruleCount} rules · ${sub.duplicateCount} dupes · $updatedText",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                            Row {
                                IconButton(
                                    onClick = { onUpdateSingle(sub) },
                                    enabled = !isUpdating && sub.lastStatus != FilterSubscriptionEntity.STATUS_UPDATING
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Update ${sub.name}", tint = colors.accent, modifier = Modifier.size(18.dp))
                                }
                                if (!sub.isBuiltIn) {
                                    IconButton(onClick = { onDeleteCustom(sub) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Remove ${sub.name}", tint = colors.danger, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        if (!sub.lastError.isNullOrBlank()) {
                            Surface(color = colors.danger.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = "Error: ${sub.lastError}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.danger,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        var category by remember { mutableStateOf(FilterCategory.CUSTOM_LISTS) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Filter Subscription") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("List Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("HTTPS Subscription URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(FilterCategory.CUSTOM_LISTS, FilterCategory.GENERAL_ADS, FilterCategory.TRACKING, FilterCategory.ANNOYANCES)) { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddCustom(name, url, category)
                        showAddDialog = false
                    }
                ) {
                    Text("Add & Fetch", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun WhitelistSheet(
    whitelisted: List<WhitelistedDomainEntity>,
    activeHost: String,
    onAddDomain: (domain: String, isTemporary: Boolean) -> Unit,
    onRemoveDomain: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var domainInput by remember { mutableStateOf("") }
    var temporary by remember { mutableStateOf(false) }

    GrowzerOverlayScreen(
        title = "Website Whitelist",
        subtitle = "${whitelisted.size} exception(s) active",
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Add Whitelist Domain", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        OutlinedTextField(
                            value = domainInput,
                            onValueChange = { domainInput = it },
                            label = { Text("Domain (e.g. example.com)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("whitelist_domain_input")
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !temporary, onClick = { temporary = false }, label = { Text("Permanent") })
                            FilterChip(selected = temporary, onClick = { temporary = true }, label = { Text("Temporary") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    onAddDomain(domainInput, temporary)
                                    domainInput = ""
                                },
                                enabled = domainInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Add Domain")
                            }
                            if (activeHost.isNotBlank() && activeHost != "growzer://home") {
                                OutlinedButton(
                                    onClick = { onAddDomain(activeHost, temporary) }
                                ) {
                                    Text("Use Current")
                                }
                            }
                        }
                    }
                }
            }

            if (whitelisted.isEmpty()) {
                item {
                    GrowzerEmptyState(
                        icon = Icons.Outlined.Shield,
                        title = "No Whitelisted Sites",
                        description = "Add domains here to disable ad blocking and cosmetic filtering on trusted sites."
                    )
                }
            } else {
                items(whitelisted, key = { it.domain }) { entry ->
                    GrowzerCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.domain, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono), color = colors.textPrimary)
                                Text(
                                    text = if (entry.isTemporary) "Temporary exception" else "Permanent exception",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.isTemporary) colors.warning else colors.accent
                                )
                            }
                            IconButton(onClick = { onRemoveDomain(entry.domain) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Remove ${entry.domain}", tint = colors.danger)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleSettingItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NavLinkItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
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
        Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun BreakdownRow(label: String, count: Long) {
    val colors = GrowzerThemeTokens.colors
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        Text(
            text = "$count",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
    }
}
