package com.example.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.UrlUtils
import com.example.data.BookmarkEntity
import com.example.data.DownloadEntity
import com.example.data.HistoryEntity
import com.example.data.SavedPageEntity
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun BookmarksSheet(
    bookmarks: List<BookmarkEntity>,
    onOpenUrl: (String) -> Unit,
    onAddOrUpdate: (BookmarkEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var selectedFolder by remember { mutableStateOf("All") }
    var editing by remember { mutableStateOf<BookmarkEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }

    val folders = remember(bookmarks) {
        listOf("All") + bookmarks.map { it.folder.ifBlank { "General" } }.distinct().sorted()
    }
    val filtered = remember(bookmarks, selectedFolder) {
        if (selectedFolder == "All") bookmarks else bookmarks.filter { it.folder == selectedFolder }
    }

    GrowzerOverlayScreen(
        title = "Bookmarks",
        subtitle = "${bookmarks.size} saved in SQLite",
        onClose = onClose,
        headerActions = {
            IconButton(onClick = { showImportDialog = true }) {
                Icon(Icons.Outlined.FileUpload, contentDescription = "Import bookmarks", tint = colors.textSecondary)
            }
            IconButton(onClick = onExportJson) {
                Icon(Icons.Outlined.FileDownload, contentDescription = "Export bookmarks", tint = colors.textSecondary)
            }
            IconButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Outlined.Add, contentDescription = "Add bookmark", tint = colors.accent)
            }
        }
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(folders) { folder ->
                FilterChip(
                    selected = selectedFolder == folder,
                    onClick = { selectedFolder = folder },
                    label = { Text(folder) }
                )
            }
        }

        if (filtered.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.BookmarkBorder,
                title = "No Bookmarks",
                description = "Save your favorite websites to access them quickly from the start page."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { bm ->
                    GrowzerCard(modifier = Modifier.clickable { onOpenUrl(bm.url) }) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bm.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = UrlUtils.formatDisplayUrl(bm.url),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = bm.folder,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accent
                                )
                            }
                            IconButton(onClick = { editing = bm }) {
                                Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.cd_edit), tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDelete(bm.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.cd_delete), tint = colors.danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || editing != null) {
        val current = editing
        var title by remember(current) { mutableStateOf(current?.title ?: "") }
        var url by remember(current) { mutableStateOf(current?.url ?: "https://") }
        var folder by remember(current) { mutableStateOf(current?.folder ?: "General") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false; editing = null },
            title = { Text(if (current == null) "Add Bookmark" else "Edit Bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL") }, singleLine = true)
                    OutlinedTextField(value = folder, onValueChange = { folder = it }, label = { Text("Folder") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (url.isNotBlank()) {
                            onAddOrUpdate(
                                BookmarkEntity(
                                    id = current?.id ?: 0,
                                    title = title.ifBlank { UrlUtils.extractHost(url) },
                                    url = url.trim(),
                                    folder = folder.ifBlank { "General" }
                                )
                            )
                        }
                        showAddDialog = false
                        editing = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false; editing = null }) { Text("Cancel") }
            }
        )
    }

    if (showImportDialog) {
        var json by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Bookmarks JSON") },
            text = {
                OutlinedTextField(
                    value = json,
                    onValueChange = { json = it },
                    label = { Text("Paste Growzer JSON") },
                    minLines = 4,
                    maxLines = 8
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onImportJson(json)
                        showImportDialog = false
                    }
                ) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun HistorySheet(
    history: List<HistoryEntity>,
    onOpenUrl: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var query by remember { mutableStateOf("") }

    val grouped = remember(history, query) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) history else history.filter {
            it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
        }
        val calToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val calYesterday = calToday - 86_400_000L
        filtered.groupBy {
            when {
                it.visitedAt >= calToday -> "Today"
                it.visitedAt >= calYesterday -> "Yesterday"
                else -> "Earlier"
            }
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    GrowzerOverlayScreen(
        title = "History",
        subtitle = "${history.size} recorded visits",
        onClose = onClose,
        headerActions = {
            if (history.isNotEmpty()) {
                IconButton(onClick = onClearAll) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear history", tint = colors.danger)
                }
            }
        }
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text("Search history") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )

        if (grouped.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.History,
                title = "No History Yet",
                description = "Websites visited in standard tabs appear here. Incognito tabs are never logged."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                grouped.forEach { (bucket, entries) ->
                    item(key = "hdr_$bucket") {
                        Text(
                            text = bucket,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.accent,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    items(entries, key = { it.id }) { item ->
                        GrowzerCard(modifier = Modifier.clickable { onOpenUrl(item.url) }) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${timeFmt.format(Date(item.visitedAt))} · ${UrlUtils.extractHost(item.url)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onDeleteItem(item.id) }) {
                                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cd_delete), tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsSheet(
    downloads: List<DownloadEntity>,
    liveSnapshots: Map<String, com.example.downloads.DownloadLiveSnapshot> = emptyMap(),
    preferredConnections: Int = com.example.downloads.DownloadEngineConfig.DEFAULT_CONNECTIONS,
    storageConfig: com.example.downloads.storage.DownloadStorageConfig = com.example.downloads.storage.DownloadStorageConfig(),
    storageInfo: com.example.downloads.storage.StorageDestinationInfo = com.example.downloads.storage.StorageDestinationInfo(),
    isMigrating: Boolean = false,
    migrationSummary: com.example.downloads.storage.MigrationSummary? = null,
    onPreferredConnectionsChange: (Int) -> Unit = {},
    onSelectStorageMode: (com.example.downloads.storage.DownloadStorageMode) -> Unit = {},
    onPickCustomDirectory: () -> Unit = {},
    onRestoreDefaultStorage: () -> Unit = {},
    onOpenDownloadDirectory: () -> Unit = {},
    onRefreshStorageInfo: () -> Unit = {},
    onMigrateLegacyDownloads: () -> Unit = {},
    onDismissMigrationSummary: () -> Unit = {},
    onPause: (String) -> Unit,
    onResume: (DownloadEntity) -> Unit,
    onRetry: (DownloadEntity) -> Unit = onResume,
    onCancel: (DownloadEntity) -> Unit,
    onOpen: (DownloadEntity) -> Unit,
    onShare: (DownloadEntity) -> Unit = {},
    onDelete: (DownloadEntity) -> Unit,
    onPickLocalFile: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var expandedIds by remember { mutableStateOf(setOf<String>()) }
    var selectedFilter by remember { mutableStateOf(com.example.downloads.storage.DownloadCategoryFilter.ALL) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showMigrationDialog by remember { mutableStateOf(false) }

    val activeCount = remember(downloads, liveSnapshots) {
        downloads.count { dl ->
            val snap = liveSnapshots[dl.id]
            snap?.engineState?.isActive == true || dl.status == DownloadEntity.STATUS_DOWNLOADING
        }
    }
    val categoryCounts = remember(downloads) {
        downloads.groupingBy { com.example.downloads.storage.DownloadCategory.fromId(it.category) }.eachCount()
    }
    val filteredDownloads = remember(downloads, selectedFilter) {
        val cat = selectedFilter.category ?: return@remember downloads
        downloads.filter { com.example.downloads.storage.DownloadCategory.fromId(it.category) == cat }
    }

    if (showLocationDialog) {
        DownloadLocationPickerDialog(
            currentConfig = storageConfig,
            onSelectMode = onSelectStorageMode,
            onPickCustomDirectory = onPickCustomDirectory,
            onRestoreDefault = onRestoreDefaultStorage,
            onDismiss = { showLocationDialog = false }
        )
    }
    if (showInfoDialog) {
        DownloadStorageInfoDialog(
            storageInfo = storageInfo,
            totalDownloads = downloads.size,
            categoryCounts = categoryCounts,
            onOpenFolder = onOpenDownloadDirectory,
            onDismiss = { showInfoDialog = false }
        )
    }
    if (showMigrationDialog) {
        DownloadMigrationConfirmDialog(
            count = storageInfo.legacyMigratableCount,
            targetPath = storageInfo.displayPath,
            onConfirm = onMigrateLegacyDownloads,
            onDismiss = { showMigrationDialog = false }
        )
    }

    GrowzerOverlayScreen(
        title = "Downloads",
        subtitle = if (activeCount > 0) "$activeCount active · ${downloads.size} total" else "${downloads.size} files · ${storageConfig.mode.label}",
        onClose = onClose,
        headerActions = {
            if (onPickLocalFile != null) {
                IconButton(onClick = onPickLocalFile) {
                    Icon(
                        Icons.Outlined.FolderSpecial,
                        contentDescription = stringResource(R.string.cd_open_local_file),
                        tint = colors.accent
                    )
                }
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "storage_card") {
                DownloadStorageCard(
                    storageConfig = storageConfig,
                    storageInfo = storageInfo,
                    totalDownloads = downloads.size,
                    categoryCounts = categoryCounts,
                    isMigrating = isMigrating,
                    migrationSummary = migrationSummary,
                    onOpenLocationPicker = { showLocationDialog = true },
                    onRestoreDefault = onRestoreDefaultStorage,
                    onOpenFolder = onOpenDownloadDirectory,
                    onOpenStorageInfo = {
                        onRefreshStorageInfo()
                        showInfoDialog = true
                    },
                    onRequestMigration = { showMigrationDialog = true },
                    onDismissMigrationSummary = onDismissMigrationSummary
                )
            }

            item(key = "segment_pool") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Segments:",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    listOf(4, 8, 12, 16).forEach { count ->
                        FilterChip(
                            selected = preferredConnections == count,
                            onClick = { onPreferredConnectionsChange(count) },
                            label = { Text("$count", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            item(key = "category_filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(com.example.downloads.storage.DownloadCategoryFilter.entries) { filter ->
                        val count = if (filter.category == null) downloads.size else (categoryCounts[filter.category] ?: 0)
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text("${filter.label} ($count)", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            if (filteredDownloads.isEmpty()) {
                item(key = "empty_state") {
                    GrowzerEmptyState(
                        icon = Icons.Outlined.Download,
                        title = if (downloads.isEmpty()) "No Downloads" else "No ${selectedFilter.label} Files",
                        description = if (downloads.isEmpty()) {
                            "Files downloaded from webpages use dynamic HTTP Range segmentation and are automatically organized into Archive, Media, Picture, and Other folders."
                        } else {
                            "Downloaded ${selectedFilter.label.lowercase(Locale.US)} files will appear here automatically."
                        }
                    )
                }
            } else {
                items(filteredDownloads, key = { it.id }) { dl ->
                    val snap = liveSnapshots[dl.id]
                    val engineState = snap?.engineState ?: when (dl.status) {
                        DownloadEntity.STATUS_DOWNLOADING -> com.example.downloads.DownloadEngineState.DOWNLOADING
                        DownloadEntity.STATUS_PAUSED -> com.example.downloads.DownloadEngineState.PAUSED
                        DownloadEntity.STATUS_COMPLETED -> com.example.downloads.DownloadEngineState.COMPLETED
                        DownloadEntity.STATUS_FAILED -> com.example.downloads.DownloadEngineState.FAILED
                        DownloadEntity.STATUS_CANCELLED -> com.example.downloads.DownloadEngineState.CANCELLED
                        else -> com.example.downloads.DownloadEngineState.PREPARING
                    }
                    val total = snap?.totalBytes?.takeIf { it > 0L } ?: dl.totalBytes
                    val downloaded = snap?.bytesCommitted ?: dl.bytesDownloaded
                    val progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    val pct = (progress * 100f).toInt().coerceIn(0, 100)
                    val isExpanded = expandedIds.contains(dl.id)
                    val category = com.example.downloads.storage.DownloadCategory.fromId(dl.category)
                    val isPendingSave = snap?.isPendingPublish == true
                    val statusColor = when (engineState) {
                        com.example.downloads.DownloadEngineState.COMPLETED -> colors.accent
                        com.example.downloads.DownloadEngineState.FAILED -> colors.danger
                        com.example.downloads.DownloadEngineState.RECOVERING_SEGMENT -> colors.warning
                        com.example.downloads.DownloadEngineState.PAUSED -> colors.warning
                        else -> colors.textSecondary
                    }

                    GrowzerCard {
                        Column(
                            modifier = Modifier
                                .clickable {
                                    expandedIds = if (isExpanded) expandedIds - dl.id else expandedIds + dl.id
                                }
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dl.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sizeLabel = if (total > 0L) {
                                        "${UrlUtils.formatBytes(downloaded)} / ${UrlUtils.formatBytes(total)} ($pct%)"
                                    } else {
                                        UrlUtils.formatBytes(downloaded)
                                    }
                                    val stateLabel = if (isPendingSave) "Save failed (file preserved)" else engineState.label
                                    Text(
                                        text = "${category.folderName} · $stateLabel · $sizeLabel",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = statusColor
                                    )
                                    if (snap != null && (engineState.isActive || snap.recoveringCount > 0)) {
                                        val speedTxt = if (snap.speedBytesPerSec > 0L) "${UrlUtils.formatBytes(snap.speedBytesPerSec)}/s" else "Measuring…"
                                        val etaTxt = snap.etaSeconds?.let { formatEtaShort(it) } ?: "—"
                                        val connTxt = if (snap.supportsRanges) {
                                            "${snap.activeConnections}/${snap.preferredConnections} conns"
                                        } else {
                                            "Single stream"
                                        }
                                        val recoverTxt = if (snap.recoveringCount > 0) " · Recovering ${snap.recoveringCount}" else ""
                                        Text(
                                            text = "$speedTxt · ETA $etaTxt · $connTxt$recoverTxt",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                                when (engineState) {
                                    com.example.downloads.DownloadEngineState.DETECTING_SERVER,
                                    com.example.downloads.DownloadEngineState.PREPARING,
                                    com.example.downloads.DownloadEngineState.DOWNLOADING,
                                    com.example.downloads.DownloadEngineState.RESUMING,
                                    com.example.downloads.DownloadEngineState.RECOVERING_SEGMENT,
                                    com.example.downloads.DownloadEngineState.MERGING,
                                    com.example.downloads.DownloadEngineState.VERIFYING -> {
                                        IconButton(onClick = { onPause(dl.id) }) {
                                            Icon(Icons.Outlined.Pause, contentDescription = "Pause", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onCancel(dl) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = colors.danger)
                                        }
                                    }
                                    com.example.downloads.DownloadEngineState.PAUSED -> {
                                        IconButton(onClick = { onResume(dl) }) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Resume", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onCancel(dl) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = colors.danger)
                                        }
                                    }
                                    com.example.downloads.DownloadEngineState.COMPLETED -> {
                                        IconButton(onClick = { onOpen(dl) }) {
                                            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open file", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onShare(dl) }) {
                                            Icon(Icons.Outlined.FileUpload, contentDescription = "Share file", tint = colors.textSecondary)
                                        }
                                        IconButton(onClick = { onDelete(dl) }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Remove", tint = colors.textSecondary)
                                        }
                                    }
                                    com.example.downloads.DownloadEngineState.FAILED -> {
                                        IconButton(onClick = { onRetry(dl) }) {
                                            Icon(
                                                Icons.Outlined.PlayArrow,
                                                contentDescription = if (isPendingSave) "Retry saving file" else "Retry",
                                                tint = colors.accent
                                            )
                                        }
                                        IconButton(onClick = { onDelete(dl) }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Remove", tint = colors.textSecondary)
                                        }
                                    }
                                    com.example.downloads.DownloadEngineState.CANCELLED -> {
                                        IconButton(onClick = { onRetry(dl) }) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Restart", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onDelete(dl) }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Remove", tint = colors.textSecondary)
                                        }
                                    }
                                }
                            }

                            // Multi-segment progress visualization
                            val segments = snap?.segments.orEmpty()
                            if (engineState != com.example.downloads.DownloadEngineState.COMPLETED &&
                                engineState != com.example.downloads.DownloadEngineState.CANCELLED
                            ) {
                                if (segments.size > 1 && total > 0L) {
                                    SegmentProgressBar(
                                        segments = segments,
                                        totalBytes = total,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        color = if (engineState == com.example.downloads.DownloadEngineState.FAILED) colors.danger else colors.accent,
                                        trackColor = colors.surfaceSecondary,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            val err = snap?.errorMessage ?: dl.errorMessage
                            if (!err.isNullOrBlank()) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.danger,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (snap != null && engineState == com.example.downloads.DownloadEngineState.COMPLETED) {
                                Text(
                                    text = snap.verificationStatus.label + if (snap.supportsRanges) " · ${segments.size} segments" else " · Single stream",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.accent
                                )
                            }

                            // Expandable per-segment byte-range breakdown
                            if (isExpanded && segments.isNotEmpty()) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    segments.forEachIndexed { idx, seg ->
                                        val segPct = (seg.progressFraction * 100f).toInt()
                                        val retryTxt = if (seg.retryCount > 0) " · r${seg.retryCount}" else ""
                                        Text(
                                            text = "S${idx + 1} [${UrlUtils.formatBytes(seg.startOffset)}–${UrlUtils.formatBytes(seg.endOffset)}] ${seg.status.label} $segPct%$retryTxt",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = when (seg.status) {
                                                com.example.downloads.SegmentStatus.COMPLETED -> colors.accent
                                                com.example.downloads.SegmentStatus.INVALID,
                                                com.example.downloads.SegmentStatus.FAILED -> colors.danger
                                                com.example.downloads.SegmentStatus.RECOVERING -> colors.warning
                                                else -> colors.textSecondary
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Text(
                                text = dl.displayPath ?: dl.localPath,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentProgressBar(
    segments: List<com.example.downloads.SegmentState>,
    totalBytes: Long,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    androidx.compose.foundation.Canvas(modifier = modifier) {
        if (totalBytes <= 0L || segments.isEmpty()) return@Canvas
        val w = size.width
        val h = size.height
        val corner = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
        drawRoundRect(
            color = colors.surfaceSecondary,
            size = size,
            cornerRadius = corner
        )
        segments.forEach { seg ->
            val left = (seg.startOffset.toFloat() / totalBytes.toFloat()) * w
            val segW = (seg.totalLength.toFloat() / totalBytes.toFloat()) * w
            val doneW = segW * seg.progressFraction
            val fillColor = when (seg.status) {
                com.example.downloads.SegmentStatus.COMPLETED -> colors.accent
                com.example.downloads.SegmentStatus.DOWNLOADING -> colors.accent.copy(alpha = 0.85f)
                com.example.downloads.SegmentStatus.RECOVERING -> colors.warning
                com.example.downloads.SegmentStatus.INVALID,
                com.example.downloads.SegmentStatus.FAILED -> colors.danger
                com.example.downloads.SegmentStatus.PAUSED -> colors.warning.copy(alpha = 0.65f)
                com.example.downloads.SegmentStatus.PENDING -> colors.surfaceSecondary
            }
            if (doneW > 0.5f) {
                drawRect(
                    color = fillColor,
                    topLeft = androidx.compose.ui.geometry.Offset(left, 0f),
                    size = androidx.compose.ui.geometry.Size(doneW.coerceAtMost(w - left), h)
                )
            }
            // Subtle separator tick between segments
            if (left > 1f) {
                drawLine(
                    color = colors.bg.copy(alpha = 0.65f),
                    start = androidx.compose.ui.geometry.Offset(left, 0f),
                    end = androidx.compose.ui.geometry.Offset(left, h),
                    strokeWidth = 1.2f
                )
            }
        }
    }
}

private fun formatEtaShort(seconds: Long): String {
    if (seconds < 0L) return "—"
    if (seconds < 60L) return "${seconds}s"
    val mins = seconds / 60L
    val remSec = seconds % 60L
    if (mins < 60L) return "${mins}m ${remSec}s"
    val hrs = mins / 60L
    val remMin = mins % 60L
    return "${hrs}h ${remMin}m"
}

@Composable
fun SavedPagesSheet(
    pages: List<SavedPageEntity>,
    onOpen: (SavedPageEntity) -> Unit,
    onDelete: (SavedPageEntity) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Saved Pages",
        subtitle = "Offline WebArchive (.mht) snapshots",
        onClose = onClose
    ) {
        if (pages.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.FolderSpecial,
                title = "No Offline Pages",
                description = "Use Save Page on menu page 2 to store webpages for offline reading."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(pages, key = { it.id }) { page ->
                    GrowzerCard(modifier = Modifier.clickable { onOpen(page) }) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = page.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${UrlUtils.formatBytes(page.sizeBytes)} · ${UrlUtils.extractHost(page.url)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onDelete(page) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = colors.danger)
                            }
                        }
                    }
                }
            }
        }
    }
}
