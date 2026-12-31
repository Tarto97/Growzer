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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.OpenInNewOff
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ActiveSheet
import com.example.core.BrowserSettings
import com.example.core.SearchEngine
import com.example.core.UserAgentPreset
import com.example.data.MenuConfigEntity
import com.example.menu.MenuRegistry
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.ThemeMode
import com.example.vendor.RuntimeAvailability
import com.example.vendor.RuntimeEnvironmentReport

@Composable
fun SettingsSheet(
    settings: BrowserSettings,
    runtimeReport: RuntimeEnvironmentReport?,
    onThemeChange: (ThemeMode) -> Unit,
    onAccentChange: (AccentPreset) -> Unit,
    onSearchEngineChange: (SearchEngine) -> Unit,
    onUpdateSettings: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onOpenSheet: (ActiveSheet) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Settings",
        subtitle = "Growzer · Grow Together",
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Appearance
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Appearance", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onThemeChange(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        Text("Accent Color", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(AccentPreset.entries) { preset ->
                                val selected = settings.accentPreset == preset
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(preset.primary)
                                        .clickable { onAccentChange(preset) }
                                ) {
                                    if (selected) {
                                        Icon(Icons.Outlined.Check, contentDescription = preset.label, tint = Color(0xFF0A140B), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.BROWSER_LAYOUT) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.ViewAgenda, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Browser Layout", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Address bar top/bottom, compact bar & visible controls", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                    }
                }
            }

            // Search Engine
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Search Engine", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SearchEngine.entries) { engine ->
                                FilterChip(
                                    selected = settings.searchEngine == engine,
                                    onClick = { onSearchEngineChange(engine) },
                                    label = { Text(engine.label) }
                                )
                            }
                        }
                    }
                }
            }

            // Privacy & Security
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Privacy & Security", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        SettingSwitchRow(
                            title = "HTTPS-First Mode",
                            subtitle = "Upgrade bare domains to HTTPS automatically",
                            checked = settings.httpsFirst,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(httpsFirst = checked) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        SettingSwitchRow(
                            title = "Ad & Tracker Blocking",
                            subtitle = "Intercept known ad and analytics domains",
                            checked = settings.adBlockingEnabled,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(adBlockingEnabled = checked) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        SettingSwitchRow(
                            title = "JavaScript Execution",
                            subtitle = "Allow websites to run sandboxed scripts",
                            checked = settings.javaScriptEnabled,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(javaScriptEnabled = checked) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        SettingSwitchRow(
                            title = "Block Pop-up Windows",
                            subtitle = "Prevent scripts from opening unrequested windows",
                            checked = settings.blockPopups,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(blockPopups = checked) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        SettingSwitchRow(
                            title = "Third-Party Cookies",
                            subtitle = "Allow cross-site cookies in standard tabs",
                            checked = settings.allowThirdPartyCookies,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(allowThirdPartyCookies = checked) } }
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.PRIVACY_DASHBOARD) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Privacy Dashboard", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Unified DNS, Ad Blocking & protection presets", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.PRIVATE_DNS) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Dns, contentDescription = null, tint = colors.accentSecondary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Private DNS", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("DNS-over-HTTPS (DoH), DoT & fallback policy", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.AD_BLOCK_SETTINGS) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Ad Blocking", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Filter lists, 9 categories, custom rules & whitelist", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.POPUP_PROTECTION) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.OpenInNewOff, contentDescription = null, tint = colors.warning)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Popup Protection", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Automatic, manual & smart popup ad blocking rules", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                    }
                }
            }

            // Runtime & Customization Shortcuts
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("System & Menu", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.RUNTIME_INFO) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Memory, contentDescription = null, tint = colors.accentSecondary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Native Runtime Manager", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text(
                                    runtimeReport?.let { "${it.activeRuntimeName} · ${it.activeRuntimeVersion}" } ?: "Inspect runtime",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.textSecondary
                                )
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.CUSTOMIZE_MENU) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Customize Floating Menu", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Rearrange or hide actions across all 3 pages", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.DOWNLOADS) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Download Storage", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Destination folder, Archive/Media/Picture/Other & migration", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.HOMEPAGE_CUSTOMIZE) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.DashboardCustomize, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Customize Homepage", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Wallpaper, background colors, shortcuts, and visible sections", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.MARKED_ADS) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Flag, contentDescription = null, tint = colors.warning)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Marked Advertisements", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Review or remove user-marked ad links and images", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.BLOCK_RULES) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Custom Block Rules", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Manage domain and CSS cosmetic filters", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSheet(ActiveSheet.USERSCRIPTS) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Code, contentDescription = null, tint = colors.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Userscripts", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("Install, edit, import & manage .user.js scripts", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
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
fun RuntimeInfoSheet(
    report: RuntimeEnvironmentReport?,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Runtime Manager",
        subtitle = "Native OS rendering detection (no bundled engine)",
        onClose = onClose
    ) {
        if (report == null) return@GrowzerOverlayScreen
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                GrowzerCard(isHighlighted = report.isRuntimeAvailable) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Host Environment", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Text("${report.operatingSystem} ${report.androidVersion} (API ${report.apiLevel})", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                        Text(report.deviceModel, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.textSecondary)
                        Text("Active Provider: ${report.activeRuntimeName}", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                        Text("Package: ${report.activePackageName}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.textSecondary)
                        Text("Version: ${report.activeRuntimeVersion}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.accent)
                    }
                }
            }

            items(report.vendors) { vendor ->
                GrowzerCard(isHighlighted = vendor.isActive) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(vendor.displayName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Surface(
                                color = if (vendor.isActive) colors.accent.copy(alpha = 0.18f) else colors.surfaceSecondary,
                                shape = CircleShape
                            ) {
                                Text(
                                    text = if (vendor.isActive) "ACTIVE" else "NOT INSTALLED",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (vendor.isActive) colors.accent else colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        when (val av = vendor.availability) {
                            is RuntimeAvailability.Available -> {
                                Text("Detected ${av.version} (${av.packageName})", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = colors.textSecondary)
                            }
                            is RuntimeAvailability.Unavailable -> {
                                Text(av.reason, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                                Text(av.installHint, style = MaterialTheme.typography.labelSmall, color = colors.warning)
                            }
                        }
                        if (vendor.capabilities.isNotEmpty()) {
                            Text("Verified Capabilities (${vendor.capabilities.size})", style = MaterialTheme.typography.labelMedium, color = colors.accent)
                            vendor.capabilities.forEach { cap ->
                                Text(
                                    text = "✓ ${cap.label} — ${cap.description}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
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
fun ToolsHubSheet(
    totalBlocked: Int,
    builtInRules: Int,
    onOpenSheet: (ActiveSheet) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Browser Tools",
        subtitle = "Growzer diagnostics & utilities",
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                ToolCard(
                    icon = Icons.Outlined.Memory,
                    title = "Native Runtime Manager",
                    subtitle = "Inspect WebView package, version, and verified capabilities",
                    onClick = { onOpenSheet(ActiveSheet.RUNTIME_INFO) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.Security,
                    title = "Privacy Dashboard",
                    subtitle = "Combined Private DNS, Ad Blocking & live stats",
                    onClick = { onOpenSheet(ActiveSheet.PRIVACY_DASHBOARD) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.Dns,
                    title = "Private DNS",
                    subtitle = "Configure encrypted DoH / DoT providers & test connection",
                    onClick = { onOpenSheet(ActiveSheet.PRIVATE_DNS) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.Shield,
                    title = "Ad Blocking Engine",
                    subtitle = "$totalBlocked blocked requests · $builtInRules active rules",
                    onClick = { onOpenSheet(ActiveSheet.AD_BLOCK_SETTINGS) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.NetworkCheck,
                    title = "Network Request Log",
                    subtitle = "Real-time intercepted and blocked subresource requests",
                    onClick = { onOpenSheet(ActiveSheet.NETWORK_LOG) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.Code,
                    title = "Resource Inspector",
                    subtitle = "Analyze DOM nodes, scripts, styles, and load timing",
                    onClick = { onOpenSheet(ActiveSheet.RESOURCE_INSPECTOR) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.QrCodeScanner,
                    title = "QR Code Scanner",
                    subtitle = "Scan URLs with the native camera",
                    onClick = { onOpenSheet(ActiveSheet.QR_SCANNER) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.DashboardCustomize,
                    title = "Customize Homepage",
                    subtitle = "Wallpaper, colors, shortcuts layout, and dashboard sections",
                    onClick = { onOpenSheet(ActiveSheet.HOMEPAGE_CUSTOMIZE) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.Flag,
                    title = "Marked Advertisements",
                    subtitle = "View or clear user-marked links and images (non-blocking)",
                    onClick = { onOpenSheet(ActiveSheet.MARKED_ADS) }
                )
            }
            item {
                ToolCard(
                    icon = Icons.Outlined.Tune,
                    title = "Customize Floating Menu",
                    subtitle = "Reorder, move between pages, or hide menu actions",
                    onClick = { onOpenSheet(ActiveSheet.CUSTOMIZE_MENU) }
                )
            }
        }
    }
}

@Composable
private fun ToolCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerCard(modifier = Modifier.clickable { onClick() }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Surface(
                color = colors.accent.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(21.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
        }
    }
}

@Composable
fun UserAgentSheet(
    currentCustomUa: String?,
    onApply: (String?) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var customText by remember { mutableStateOf(currentCustomUa ?: "") }
    GrowzerOverlayScreen(
        title = "User-Agent",
        subtitle = "Control how websites identify Growzer",
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(UserAgentPreset.entries) { preset ->
                val isSelected = (preset.userAgent == currentCustomUa) ||
                    (preset == UserAgentPreset.NATIVE && currentCustomUa.isNullOrBlank())
                GrowzerCard(
                    isHighlighted = isSelected,
                    modifier = Modifier.clickable { onApply(preset.userAgent) }
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(preset.label, style = MaterialTheme.typography.titleSmall, color = if (isSelected) colors.accent else colors.textPrimary)
                        Text(
                            preset.userAgent ?: "Default Android System WebView string",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Custom String", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        OutlinedTextField(
                            value = customText,
                            onValueChange = { customText = it },
                            label = { Text("Mozilla/5.0 ...") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onApply(customText.trim().ifBlank { null }) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Apply User-Agent")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ZoomSheet(
    currentZoomPercent: Int,
    onZoomChange: (Int) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Page Zoom",
        subtitle = "Adjust webpage text and scale",
        onClose = onClose
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "$currentZoomPercent%",
                style = MaterialTheme.typography.displaySmall.copy(fontFamily = JetBrainsMono),
                color = colors.accent
            )
            Slider(
                value = currentZoomPercent.toFloat(),
                onValueChange = { onZoomChange(it.toInt()) },
                valueRange = 50f..200f,
                steps = 14
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(75, 100, 125, 150, 175).forEach { preset ->
                    FilterChip(
                        selected = currentZoomPercent == preset,
                        onClick = { onZoomChange(preset) },
                        label = { Text("$preset%") }
                    )
                }
            }
            OutlinedButton(onClick = { onZoomChange(100) }) {
                Text("Reset to 100%")
            }
        }
    }
}

@Composable
fun ClearDataSheet(
    onClear: (history: Boolean, cookies: Boolean, cache: Boolean, sitePolicies: Boolean) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var history by remember { mutableStateOf(true) }
    var cookies by remember { mutableStateOf(true) }
    var cache by remember { mutableStateOf(true) }
    var policies by remember { mutableStateOf(false) }

    GrowzerOverlayScreen(
        title = "Clear Browsing Data",
        subtitle = "Choose which local data to remove",
        onClose = onClose
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GrowzerCard {
                Column(modifier = Modifier.padding(8.dp)) {
                    ClearRow("Browsing History", "Clear all recorded standard tab visits", history) { history = it }
                    ClearRow("Cookies & Site Sessions", "Sign out of websites across tabs", cookies) { cookies = it }
                    ClearRow("Cached Files & Web Storage", "Free temporary page storage", cache) { cache = it }
                    ClearRow("Site Policies", "Reset per-site blocking toggles", policies) { policies = it }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onClear(history, cookies, cache, policies) },
                enabled = history || cookies || cache || policies,
                colors = ButtonDefaults.buttonColors(containerColor = colors.danger),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Clear Selected Data", fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

@Composable
private fun ClearRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = GrowzerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
    }
}

@Composable
fun CustomizeMenuSheet(
    savedConfigs: List<MenuConfigEntity>,
    onSave: (List<MenuConfigEntity>) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var selectedPage by remember { mutableIntStateOf(0) }

    val initialList = remember(savedConfigs) {
        val map = savedConfigs.associateBy { it.actionId }
        MenuRegistry.allActions.map { def ->
            map[def.id] ?: MenuConfigEntity(def.id, def.defaultPage, def.defaultPosition, true)
        }
    }
    var configs by remember(initialList) { mutableStateOf(initialList) }

    val pageItems = remember(configs, selectedPage) {
        configs.filter { it.pageIndex == selectedPage }.sortedBy { it.positionIndex }
    }

    GrowzerOverlayScreen(
        title = "Customize Menu",
        subtitle = "Arrange 3 pages of floating actions",
        onClose = onClose,
        headerActions = {
            IconButton(onClick = { onReset() }) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset menu defaults", tint = colors.warning)
            }
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Page 1", "Page 2", "Page 3").forEachIndexed { idx, label ->
                FilterChip(
                    selected = selectedPage == idx,
                    onClick = { selectedPage = idx },
                    label = { Text(label) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(pageItems, key = { it.actionId }) { cfg ->
                val def = MenuRegistry.findById(cfg.actionId) ?: return@items
                val idx = pageItems.indexOf(cfg)
                GrowzerCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(def.icon, contentDescription = null, tint = if (cfg.isVisible) colors.accent else colors.textSecondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(def.displayName, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                            Text("Pos ${idx + 1}", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                        }
                        IconButton(
                            enabled = idx > 0,
                            onClick = {
                                val prev = pageItems[idx - 1]
                                configs = configs.map {
                                    when (it.actionId) {
                                        cfg.actionId -> it.copy(positionIndex = prev.positionIndex)
                                        prev.actionId -> it.copy(positionIndex = cfg.positionIndex)
                                        else -> it
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            enabled = idx < pageItems.lastIndex,
                            onClick = {
                                val next = pageItems[idx + 1]
                                configs = configs.map {
                                    when (it.actionId) {
                                        cfg.actionId -> it.copy(positionIndex = next.positionIndex)
                                        next.actionId -> it.copy(positionIndex = cfg.positionIndex)
                                        else -> it
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                        }
                        Switch(
                            checked = cfg.isVisible,
                            onCheckedChange = { vis ->
                                configs = configs.map { if (it.actionId == cfg.actionId) it.copy(isVisible = vis) else it }
                            }
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.padding(16.dp)) {
            Button(
                onClick = {
                    onSave(configs)
                    onClose()
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Layout", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
