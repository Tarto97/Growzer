package com.example.ui.sheets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.BrowserSettings
import com.example.core.HomepageBgPreset
import com.example.core.HomepageConfig
import com.example.core.SearchEngine
import com.example.core.ShortcutLayout
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.ThemeMode
import java.io.File

@Composable
fun HomepageCustomizeSheet(
    config: HomepageConfig,
    settings: BrowserSettings,
    onUpdateConfig: ((HomepageConfig) -> HomepageConfig) -> Unit,
    onPickWallpaper: (Uri) -> Unit,
    onRemoveWallpaper: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onSearchEngineChange: (SearchEngine) -> Unit,
    onResetDefaults: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors

    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickWallpaper(uri)
        }
    }

    GrowzerOverlayScreen(
        title = "Customize Homepage",
        subtitle = "Personalize dashboard layout, wallpaper, and sections",
        onClose = onClose,
        headerActions = {
            IconButton(
                onClick = onResetDefaults,
                modifier = Modifier.testTag("homepage_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = "Reset homepage to defaults",
                    tint = colors.warning
                )
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Theme Mode
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Theme", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onThemeChange(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }
                }
            }

            // Background Color & Custom Wallpaper
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Background & Wallpaper", style = MaterialTheme.typography.titleSmall, color = colors.accent)

                        // Preset background gradient swatches
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(HomepageBgPreset.entries) { preset ->
                                val selected = config.customWallpaperPath == null && config.bgPreset == preset
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.clickable {
                                        onRemoveWallpaper()
                                        onUpdateConfig { it.copy(bgPreset = preset) }
                                    }
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color(preset.topHex), Color(preset.bottomHex))
                                                )
                                            )
                                    ) {
                                        Surface(
                                            color = Color.Transparent,
                                            shape = CircleShape,
                                            border = BorderStroke(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) colors.accent else colors.border
                                            ),
                                            modifier = Modifier.size(46.dp)
                                        ) {}
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = preset.label,
                                                tint = colors.accent,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) colors.accent else colors.textSecondary
                                    )
                                }
                            }
                        }

                        // Wallpaper preview & actions
                        if (!config.customWallpaperPath.isNullOrBlank() && File(config.customWallpaperPath).exists()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 6f)
                            ) {
                                Box {
                                    AsyncImage(
                                        model = File(config.customWallpaperPath),
                                        contentDescription = "Selected homepage wallpaper",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .background(Color.Black.copy(alpha = config.wallpaperDimPercent / 100f))
                                    )
                                }
                            }

                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Wallpaper Dim",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                    Text(
                                        "${config.wallpaperDimPercent}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.accent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Slider(
                                    value = config.wallpaperDimPercent.toFloat(),
                                    onValueChange = { valPct ->
                                        onUpdateConfig { it.copy(wallpaperDimPercent = valPct.toInt()) }
                                    },
                                    valueRange = 0f..85f
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_wallpaper_button")
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Choose Wallpaper", maxLines = 1)
                            }
                            if (!config.customWallpaperPath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = onRemoveWallpaper,
                                    modifier = Modifier.testTag("remove_wallpaper_button")
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Remove wallpaper", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Search Engine
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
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

            // Shortcut Layout
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Shortcut Layout", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShortcutLayout.entries.forEach { layout ->
                                FilterChip(
                                    selected = config.shortcutLayout == layout,
                                    onClick = { onUpdateConfig { it.copy(shortcutLayout = layout) } },
                                    label = { Text(layout.label) }
                                )
                            }
                        }

                        if (config.shortcutLayout == ShortcutLayout.GRID) {
                            Text("Grid Columns", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(3, 4, 5).forEach { cols ->
                                    FilterChip(
                                        selected = config.gridColumns == cols,
                                        onClick = { onUpdateConfig { it.copy(gridColumns = cols) } },
                                        label = { Text("$cols cols") }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Icon Size", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                            Text("${config.iconSizeDp} dp", style = MaterialTheme.typography.labelMedium, color = colors.accent)
                        }
                        Slider(
                            value = config.iconSizeDp.toFloat(),
                            onValueChange = { sz -> onUpdateConfig { it.copy(iconSizeDp = sz.toInt()) } },
                            valueRange = 40f..64f,
                            steps = 5
                        )
                    }
                }
            }

            // Homepage Components Visibility
            item {
                GrowzerCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Visible Components", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        HomeToggleRow("Hero Header Banner", config.showHeroBanner) { v ->
                            onUpdateConfig { it.copy(showHeroBanner = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Search Bar", config.showSearchBar) { v ->
                            onUpdateConfig { it.copy(showSearchBar = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Website Shortcuts", config.showShortcuts) { v ->
                            onUpdateConfig { it.copy(showShortcuts = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Status Widgets", config.showWidgets) { v ->
                            onUpdateConfig { it.copy(showWidgets = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Frequently Visited", config.showFrequentlyVisited) { v ->
                            onUpdateConfig { it.copy(showFrequentlyVisited = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Bookmarks Strip", config.showBookmarks) { v ->
                            onUpdateConfig { it.copy(showBookmarks = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Recently Visited", config.showRecentlyVisited) { v ->
                            onUpdateConfig { it.copy(showRecentlyVisited = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        HomeToggleRow("Recommended Sites", config.showRecommended) { v ->
                            onUpdateConfig { it.copy(showRecommended = v) }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Reset Homepage to Defaults")
                }
            }
        }
    }
}

@Composable
private fun HomeToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
