package com.example.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.UrlUtils
import com.example.downloads.storage.DownloadCategory
import com.example.downloads.storage.DownloadStorageConfig
import com.example.downloads.storage.DownloadStorageMode
import com.example.downloads.storage.MigrationSummary
import com.example.downloads.storage.StorageDestinationInfo
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun DownloadStorageCard(
    storageConfig: DownloadStorageConfig,
    storageInfo: StorageDestinationInfo,
    totalDownloads: Int,
    categoryCounts: Map<DownloadCategory, Int>,
    isMigrating: Boolean,
    migrationSummary: MigrationSummary?,
    onOpenLocationPicker: () -> Unit,
    onRestoreDefault: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenStorageInfo: () -> Unit,
    onRequestMigration: () -> Unit,
    onDismissMigrationSummary: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Outlined.Storage,
                    contentDescription = null,
                    tint = if (storageInfo.isAvailable) colors.accent else colors.danger,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = storageConfig.mode.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    Text(
                        text = storageInfo.displayPath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Stats row: total files + free space
            val freeTxt = storageInfo.freeBytes?.let { "${UrlUtils.formatBytes(it)} free" } ?: "Space info unavailable"
            val foldersTxt = storageInfo.categoryFolders.joinToString(" · ")
            Text(
                text = "$totalDownloads files · $freeTxt",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = colors.accent
            )
            Text(
                text = "Categories: $foldersTxt",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Warning or informational message
            if (!storageInfo.warningMessage.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        if (storageInfo.isAvailable) Icons.Outlined.Info else Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = if (storageInfo.isAvailable) colors.textSecondary else colors.warning,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = storageInfo.warningMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (storageInfo.isAvailable) colors.textSecondary else colors.warning
                    )
                }
            }

            // Quick action row (48dp touch targets via TextButton defaults)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = onOpenLocationPicker,
                    modifier = Modifier.testTag("download_change_location_button")
                ) {
                    Text("Change", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onOpenFolder,
                    modifier = Modifier.testTag("download_open_folder_button")
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Folder", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onOpenStorageInfo,
                    modifier = Modifier.testTag("download_storage_info_button")
                ) {
                    Text("Info", style = MaterialTheme.typography.labelMedium)
                }
                if (storageConfig.mode != DownloadStorageMode.GROWZER_DEFAULT) {
                    TextButton(
                        onClick = onRestoreDefault,
                        modifier = Modifier.testTag("download_restore_default_button")
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Default", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Optional migration banner for existing app-specific downloads
            if (storageInfo.legacyMigratableCount > 0 || isMigrating) {
                HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.DriveFileMove,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isMigrating) {
                            "Moving legacy downloads…"
                        } else {
                            "${storageInfo.legacyMigratableCount} older file(s) in app storage"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRequestMigration,
                        enabled = !isMigrating,
                        modifier = Modifier.testTag("download_migrate_legacy_button")
                    ) {
                        Text(if (isMigrating) "Moving…" else "Move")
                    }
                }
            }

            // Migration report summary
            if (migrationSummary != null) {
                HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Migration: ${migrationSummary.movedCount} moved · ${migrationSummary.skippedCount} skipped · ${migrationSummary.failedCount} failed",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = if (migrationSummary.failedCount > 0) colors.warning else colors.accent,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissMigrationSummary) {
                            Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (migrationSummary.renamedCount > 0) {
                        Text(
                            text = "${migrationSummary.renamedCount} duplicate filename(s) were renamed safely to avoid overwriting.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                    migrationSummary.errors.take(2).forEach { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadLocationPickerDialog(
    currentConfig: DownloadStorageConfig,
    onSelectMode: (DownloadStorageMode) -> Unit,
    onPickCustomDirectory: () -> Unit,
    onRestoreDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Download Location", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LocationOptionRow(
                    title = DownloadStorageMode.GROWZER_DEFAULT.label,
                    subtitle = "Download/Growzer/Downloads/ (Archive, Media, Picture, Other)",
                    selected = currentConfig.mode == DownloadStorageMode.GROWZER_DEFAULT,
                    onClick = {
                        onSelectMode(DownloadStorageMode.GROWZER_DEFAULT)
                        onDismiss()
                    }
                )
                LocationOptionRow(
                    title = DownloadStorageMode.PUBLIC_DOWNLOADS.label,
                    subtitle = "Download/ (Archive, Media, Picture, Other)",
                    selected = currentConfig.mode == DownloadStorageMode.PUBLIC_DOWNLOADS,
                    onClick = {
                        onSelectMode(DownloadStorageMode.PUBLIC_DOWNLOADS)
                        onDismiss()
                    }
                )
                LocationOptionRow(
                    title = DownloadStorageMode.CUSTOM_SAF.label,
                    subtitle = currentConfig.customTreeLabel
                        ?: "Pick any folder or SD card via Android Storage Access Framework",
                    selected = currentConfig.mode == DownloadStorageMode.CUSTOM_SAF,
                    onClick = {
                        onPickCustomDirectory()
                        onDismiss()
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onRestoreDefault()
                onDismiss()
            }) {
                Text("Restore Default")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun LocationOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
    }
}

@Composable
fun DownloadStorageInfoDialog(
    storageInfo: StorageDestinationInfo,
    totalDownloads: Int,
    categoryCounts: Map<DownloadCategory, Int>,
    onOpenFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Storage Information", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoLine("Destination", storageInfo.mode.label)
                InfoLine("Path", storageInfo.displayPath)
                InfoLine("Status", if (storageInfo.isAvailable) "Available & writable" else "Unavailable — re-select folder")
                InfoLine("Available Space", storageInfo.freeBytes?.let { UrlUtils.formatBytes(it) } ?: "Unknown")
                storageInfo.totalBytes?.let { InfoLine("Total Space", UrlUtils.formatBytes(it)) }
                InfoLine("Total Downloads", "$totalDownloads")
                HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                Text("Category Subfolders", style = MaterialTheme.typography.labelMedium, color = colors.accent)
                DownloadCategory.entries.forEach { cat ->
                    InfoLine("${cat.folderName}/", "${categoryCounts[cat] ?: 0} file(s)")
                }
                if (storageInfo.legacyMigratableCount > 0) {
                    InfoLine("Older App Storage", "${storageInfo.legacyMigratableCount} file(s) ready to move")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onOpenFolder()
                onDismiss()
            }) {
                Text("Open Folder")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

@Composable
fun DownloadMigrationConfirmDialog(
    count: Int,
    targetPath: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Move Existing Downloads?", color = colors.textPrimary) },
        text = {
            Text(
                text = "Move $count completed file(s) from Growzer's old app-specific storage into:\n\n$targetPath\n\n" +
                    "Files will be organized into Archive/, Media/, Picture/, and Other/. Duplicate filenames will be renamed safely. Originals are deleted only after verified copy and database update.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) {
                Text("Move Files")
            }
        }
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    val colors = GrowzerThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
