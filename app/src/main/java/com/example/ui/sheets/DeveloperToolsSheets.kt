package com.example.ui.sheets

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.NetworkLogEntry
import com.example.core.PageResourceInfo
import com.example.data.AdBlockRuleEntity
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun ViewSourceSheet(
    url: String,
    source: String,
    isLoading: Boolean,
    onCopied: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val clipboard = LocalClipboardManager.current
    GrowzerOverlayScreen(
        title = "View Source",
        subtitle = url,
        onClose = onClose,
        headerActions = {
            if (source.isNotBlank()) {
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString(source))
                    onCopied()
                }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy HTML source", tint = colors.accent)
                }
            }
        }
    ) {
        if (isLoading) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator(color = colors.accent)
            }
        } else {
            SelectionContainer {
                Text(
                    text = source.ifBlank { "(Empty document)" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMono,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    ),
                    color = colors.textPrimary,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(16.dp)
                )
            }
        }
    }
}

@Composable
fun ResourceInspectorSheet(
    info: PageResourceInfo?,
    isLoading: Boolean,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Resource Inspector",
        subtitle = info?.url ?: "Inspecting current DOM",
        onClose = onClose
    ) {
        if (isLoading) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator(color = colors.accent)
            }
        } else if (info != null) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    GrowzerCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Document Summary", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            MetricRow("Protocol", info.protocol.ifBlank { "unknown" })
                            MetricRow("Ready State", info.readyState.ifBlank { "unknown" })
                            MetricRow("Load Time", "${info.loadTimeMs} ms")
                            MetricRow("Transfer Size", "${info.estimatedTransferKb} KB")
                            MetricRow("DOM Nodes", "${info.domElements}")
                            MetricRow("Scripts / Styles", "${info.scriptCount} / ${info.stylesheetCount}")
                            MetricRow("Images / Links / Iframes", "${info.imageCount} / ${info.linkCount} / ${info.iframeCount}")
                        }
                    }
                }
                item {
                    GrowzerCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Active User-Agent", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                            Text(
                                text = info.userAgent,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary
                            )
                        }
                    }
                }
                if (info.resources.isNotEmpty()) {
                    item {
                        Text(
                            text = "Performance Resource Entries (${info.resources.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textSecondary
                        )
                    }
                    items(info.resources) { resLine ->
                        GrowzerCard {
                            Text(
                                text = resLine,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    val colors = GrowzerThemeTokens.colors
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )
    }
}

@Composable
fun NetworkLogSheet(
    entries: List<NetworkLogEntry>,
    totalBlocked: Int,
    onClear: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var selectedFilter by remember { mutableStateOf<com.example.core.NetworkRequestStatus?>(null) }
    val timeFmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()) }
    val filtered = remember(entries, selectedFilter) {
        if (selectedFilter == null) entries else entries.filter { it.status == selectedFilter }
    }
    val allowedCount = remember(entries) { entries.count { it.status == com.example.core.NetworkRequestStatus.ALLOWED } }
    val blockedCount = remember(entries) { entries.count { it.status == com.example.core.NetworkRequestStatus.BLOCKED } }
    val failedCount = remember(entries) { entries.count { it.status == com.example.core.NetworkRequestStatus.FAILED } }
    val redirectedCount = remember(entries) { entries.count { it.status == com.example.core.NetworkRequestStatus.REDIRECTED } }

    GrowzerOverlayScreen(
        title = "Network Log",
        subtitle = "${entries.size} captured · $totalBlocked blocked · $failedCount failed",
        onClose = onClose,
        headerActions = {
            if (entries.isNotEmpty()) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear network log", tint = colors.danger)
                }
            }
        }
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text("All (${entries.size})") }
            )
            FilterChip(
                selected = selectedFilter == com.example.core.NetworkRequestStatus.BLOCKED,
                onClick = { selectedFilter = com.example.core.NetworkRequestStatus.BLOCKED },
                label = { Text("Blocked ($blockedCount)") }
            )
            FilterChip(
                selected = selectedFilter == com.example.core.NetworkRequestStatus.FAILED,
                onClick = { selectedFilter = com.example.core.NetworkRequestStatus.FAILED },
                label = { Text("Failed ($failedCount)") }
            )
            FilterChip(
                selected = selectedFilter == com.example.core.NetworkRequestStatus.REDIRECTED,
                onClick = { selectedFilter = com.example.core.NetworkRequestStatus.REDIRECTED },
                label = { Text("Redirected ($redirectedCount)") }
            )
            FilterChip(
                selected = selectedFilter == com.example.core.NetworkRequestStatus.ALLOWED,
                onClick = { selectedFilter = com.example.core.NetworkRequestStatus.ALLOWED },
                label = { Text("Allowed ($allowedCount)") }
            )
        }
        if (filtered.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.NetworkCheck,
                title = "No Network Requests",
                description = "Load any webpage to inspect live intercepted requests, errors, redirects, and tracker blocks."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { entry ->
                    val badgeColor = when (entry.status) {
                        com.example.core.NetworkRequestStatus.BLOCKED -> colors.danger
                        com.example.core.NetworkRequestStatus.FAILED -> colors.warning
                        com.example.core.NetworkRequestStatus.REDIRECTED -> colors.accentSecondary
                        com.example.core.NetworkRequestStatus.PENDING -> colors.textSecondary
                        com.example.core.NetworkRequestStatus.ALLOWED -> colors.accent
                    }
                    GrowzerCard {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    color = badgeColor.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (entry.httpStatusCode != null) {
                                            "${entry.status.label} ${entry.httpStatusCode}"
                                        } else {
                                            entry.status.label
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Surface(
                                    color = colors.surfaceSecondary,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = entry.resourceType,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = colors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = entry.host,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = timeFmt.format(java.util.Date(entry.timestamp)),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.textSecondary
                                )
                            }
                            Text(
                                text = entry.url,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!entry.dnsInfo.isNullOrBlank()) {
                                Text(
                                    text = "DNS: ${entry.dnsInfo}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accentSecondary
                                )
                            }
                            val detailText = listOfNotNull(
                                entry.failureCategory?.takeIf { it.isNotBlank() },
                                entry.reason?.takeIf { it.isNotBlank() }
                            ).distinct().joinToString(" · ")
                            if (detailText.isNotBlank()) {
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BlockRulesSheet(
    rules: List<AdBlockRuleEntity>,
    builtInCount: Int,
    onAddRule: (String, String, String) -> Unit,
    onToggleRule: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var showAdd by remember { mutableStateOf(false) }
    GrowzerOverlayScreen(
        title = "Content Block Rules",
        subtitle = "$builtInCount total active filters",
        onClose = onClose,
        headerActions = {
            IconButton(onClick = { showAdd = true }) {
                Icon(Icons.Outlined.Add, contentDescription = "Add rule", tint = colors.accent)
            }
        }
    ) {
        if (rules.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.Shield,
                title = "No Custom Rules",
                description = "Use 'Mark Ad' in the floating menu or tap + to add custom domain or CSS hiding rules."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rules, key = { it.id }) { rule ->
                    GrowzerCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.pattern,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${rule.ruleType} · ${rule.hostScope.ifBlank { "Global" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
                                )
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onToggleRule(rule.id, it) }
                            )
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = { onDeleteRule(rule.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = colors.danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var pattern by remember { mutableStateOf("") }
        var scope by remember { mutableStateOf("") }
        var isDomain by remember { mutableStateOf(true) }
        val validation = remember(pattern, isDomain) {
            if (isDomain) com.example.privacy.adblock.FilterRuleParser.validateCustomRule(pattern)
            else com.example.privacy.adblock.FilterRuleParser.validateCustomRule("##${pattern.trim()}")
        }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Custom Filtering Rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isDomain, onClick = { isDomain = true }, label = { Text("ABP / Domain") })
                        FilterChip(selected = !isDomain, onClick = { isDomain = false }, label = { Text("CSS Selector") })
                    }
                    OutlinedTextField(
                        value = pattern,
                        onValueChange = { pattern = it },
                        label = { Text(if (isDomain) "||ads.example.com^ or @@||site.com^" else ".banner-ad") },
                        isError = pattern.isNotBlank() && !validation.isValid,
                        supportingText = {
                            if (pattern.isNotBlank()) {
                                Text(
                                    text = if (validation.isValid) validation.ruleSummary else (validation.errorMessage ?: "Invalid rule"),
                                    color = if (validation.isValid) colors.accent else colors.danger
                                )
                            } else {
                                Text(
                                    text = "Supports ||domain^, @@exceptions, \$third-party, hosts, and ##.selector",
                                    color = colors.textSecondary
                                )
                            }
                        },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = scope,
                        onValueChange = { scope = it },
                        label = { Text("Site scope (optional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pattern.isNotBlank() && validation.isValid,
                    onClick = {
                        onAddRule(
                            pattern,
                            scope,
                            if (isDomain) AdBlockRuleEntity.TYPE_DOMAIN else AdBlockRuleEntity.TYPE_CSS_SELECTOR
                        )
                        showAdd = false
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}
