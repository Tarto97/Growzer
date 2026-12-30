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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.AddressBarAlignment
import com.example.core.AddressBarPosition
import com.example.core.BrowserLayoutConfig
import com.example.core.NavLayoutStyle
import com.example.ui.theme.GrowzerThemeTokens
import kotlin.math.roundToInt

@Composable
fun BrowserLayoutSheet(
    config: BrowserLayoutConfig,
    canNavigateBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    onUpdateConfig: ((BrowserLayoutConfig) -> BrowserLayoutConfig) -> Unit,
    onResetDefaults: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Browser Layout",
        subtitle = "Address bar position, toolbar density & buttons",
        canNavigateBack = canNavigateBack,
        onBack = onBack,
        onClose = onClose
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Address Bar Position", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AddressBarPosition.entries.forEach { pos ->
                                FilterChip(
                                    selected = config.addressBarPosition == pos,
                                    onClick = { onUpdateConfig { it.copy(addressBarPosition = pos) } },
                                    label = { Text(pos.label) },
                                    modifier = Modifier.testTag("layout_bar_pos_${pos.id}")
                                )
                            }
                        }
                        Text(
                            if (config.addressBarPosition == AddressBarPosition.BOTTOM) {
                                "Anchored above the bottom controls and shifts automatically above the keyboard."
                            } else {
                                "Positioned at the top of the screen below the status bar."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        Text("Navigation Toolbar Style", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NavLayoutStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = config.navLayoutStyle == style,
                                    onClick = { onUpdateConfig { it.copy(navLayoutStyle = style) } },
                                    label = { Text(style.label) },
                                    modifier = Modifier.testTag("layout_nav_style_${style.id}")
                                )
                            }
                        }
                    }
                }
            }

            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Address Bar Size & Alignment", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AddressBarAlignment.entries.forEach { align ->
                                FilterChip(
                                    selected = config.addressBarAlignment == align,
                                    onClick = { onUpdateConfig { it.copy(addressBarAlignment = align) } },
                                    label = { Text(align.label) },
                                    modifier = Modifier.testTag("layout_bar_align_${align.id}")
                                )
                            }
                        }
                        Text(
                            "Width: ${config.addressBarWidthPercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Slider(
                            value = config.addressBarWidthPercent.toFloat(),
                            onValueChange = { value ->
                                val snapped = ((value / 5f).roundToInt() * 5).coerceIn(70, 100)
                                onUpdateConfig { it.copy(addressBarWidthPercent = snapped) }
                            },
                            valueRange = 70f..100f,
                            steps = 5,
                            modifier = Modifier.testTag("layout_bar_width_slider")
                        )
                    }
                }
            }

            item {
                GrowzerCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Visibility Controls", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                        Text(
                            "Hiding a button only declutters the bar; its feature remains available via gestures or the menu.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                        LayoutSwitchRow("Show Address Bar", config.addressBarVisible) { v ->
                            onUpdateConfig { it.copy(addressBarVisible = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        LayoutSwitchRow("Show Navigation Toolbar", config.navToolbarVisible) { v ->
                            onUpdateConfig { it.copy(navToolbarVisible = v) }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                        LayoutSwitchRow("Back Button", config.showBackButton) { v ->
                            onUpdateConfig { it.copy(showBackButton = v) }
                        }
                        LayoutSwitchRow("Forward Button", config.showForwardButton) { v ->
                            onUpdateConfig { it.copy(showForwardButton = v) }
                        }
                        LayoutSwitchRow("Reload / Stop Button", config.showReloadButton) { v ->
                            onUpdateConfig { it.copy(showReloadButton = v) }
                        }
                        LayoutSwitchRow("Tabs Counter Button", config.showTabsButton) { v ->
                            onUpdateConfig { it.copy(showTabsButton = v) }
                        }
                        LayoutSwitchRow("Bookmarks Shortcut", config.showBookmarksButton) { v ->
                            onUpdateConfig { it.copy(showBookmarksButton = v) }
                        }
                        LayoutSwitchRow("Menu Trigger Button", config.showMenuButton) { v ->
                            onUpdateConfig { it.copy(showMenuButton = v) }
                        }
                        LayoutSwitchRow("Home Button", config.showHomeButton) { v ->
                            onUpdateConfig { it.copy(showHomeButton = v) }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.fillMaxWidth().testTag("layout_reset_button")
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Reset Layout to Default")
                }
            }
        }
    }
}

@Composable
private fun LayoutSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
