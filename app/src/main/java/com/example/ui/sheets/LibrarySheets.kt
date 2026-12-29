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
    onPause: (String) -> Unit,
    onResume: (DownloadEntity) -> Unit,
    onCancel: (DownloadEntity) -> Unit,
    onOpen: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    GrowzerOverlayScreen(
        title = "Downloads",
        subtitle = "${downloads.size} files in app storage",
        onClose = onClose
    ) {
        if (downloads.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.Download,
                title = "No Downloads",
                description = "Files downloaded from webpages appear here with pause, resume, and open controls."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(downloads, key = { it.id }) { dl ->
                    val progress = if (dl.totalBytes > 0L) (dl.bytesDownloaded.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                    GrowzerCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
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
                                    val sizeLabel = if (dl.totalBytes > 0L) {
                                        "${UrlUtils.formatBytes(dl.bytesDownloaded)} / ${UrlUtils.formatBytes(dl.totalBytes)}"
                                    } else {
                                        UrlUtils.formatBytes(dl.bytesDownloaded)
                                    }
                                    Text(
                                        text = "${dl.status} · $sizeLabel",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = when (dl.status) {
                                            DownloadEntity.STATUS_COMPLETED -> colors.accent
                                            DownloadEntity.STATUS_FAILED -> colors.danger
                                            else -> colors.textSecondary
                                        }
                                    )
                                }
                                when (dl.status) {
                                    DownloadEntity.STATUS_DOWNLOADING -> {
                                        IconButton(onClick = { onPause(dl.id) }) {
                                            Icon(Icons.Outlined.Pause, contentDescription = "Pause", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onCancel(dl) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = colors.danger)
                                        }
                                    }
                                    DownloadEntity.STATUS_PAUSED -> {
                                        IconButton(onClick = { onResume(dl) }) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Resume", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onCancel(dl) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = colors.danger)
                                        }
                                    }
                                    DownloadEntity.STATUS_COMPLETED -> {
                                        IconButton(onClick = { onOpen(dl) }) {
                                            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open file", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onDelete(dl) }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = colors.textSecondary)
                                        }
                                    }
                                    else -> {
                                        IconButton(onClick = { onDelete(dl) }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = colors.textSecondary)
                                        }
                                    }
                                }
                            }
                            if (dl.status == DownloadEntity.STATUS_DOWNLOADING || dl.status == DownloadEntity.STATUS_PAUSED) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    color = colors.accent,
                                    trackColor = colors.surfaceSecondary,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Text(
                                text = dl.localPath,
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
