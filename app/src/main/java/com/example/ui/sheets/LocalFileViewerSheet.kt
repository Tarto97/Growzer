package com.example.ui.sheets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.UrlUtils
import com.example.localfile.LocalDocumentFormatter
import com.example.localfile.LocalFileAccessResult
import com.example.localfile.LocalFileCategory
import com.example.localfile.LocalFileEntry
import com.example.localfile.LocalFileSourceType
import com.example.localfile.LocalViewerState
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

import android.util.LruCache
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import com.example.localfile.MediaRendererTarget
import com.example.localfile.NativeMediaPlayerView
import kotlinx.coroutines.launch

@Composable
fun LocalFileViewerSheet(
    viewerState: LocalViewerState,
    onOpenExternal: (String, String) -> Unit,
    onPickWithSaf: () -> Unit,
    onToggleHtmlJs: (Boolean) -> Unit,
    onSwitchMediaRenderer: (MediaRendererTarget) -> Unit = {},
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var isMediaFullscreen by remember(viewerState.uriString) { mutableStateOf(false) }
    val result = viewerState.accessResult
    val isNativeMediaActive = result is LocalFileAccessResult.Ready &&
        (result.entry.category == LocalFileCategory.VIDEO || result.entry.category == LocalFileCategory.AUDIO) &&
        viewerState.activeMediaRenderer == MediaRendererTarget.NATIVE_MEDIA3

    if (isNativeMediaActive && isMediaFullscreen && result is LocalFileAccessResult.Ready) {
        NativeMediaPlayerView(
            entry = result.entry,
            isFullscreen = true,
            onToggleFullscreen = { isMediaFullscreen = false },
            onSwitchToWebView = {
                isMediaFullscreen = false
                onSwitchMediaRenderer(MediaRendererTarget.WEBVIEW_HTML5)
            },
            onOpenExternal = { onOpenExternal(result.entry.uriString, result.entry.mimeType) },
            onPickWithSaf = onPickWithSaf,
            modifier = Modifier.fillMaxSize()
        )
        return
    }
    val title = when (result) {
        is LocalFileAccessResult.Ready -> result.entry.displayName
        else -> UrlUtils.decodeLocalDisplayName(viewerState.uriString).ifBlank { "Local File" }
    }
    val subtitle = when (result) {
        is LocalFileAccessResult.Ready -> "${result.entry.category.label} · ${UrlUtils.formatBytes(result.entry.sizeBytes)} · ${result.entry.mimeType}"
        is LocalFileAccessResult.Denied -> "Access denied"
        is LocalFileAccessResult.NotFound -> "File not found"
        is LocalFileAccessResult.Unsupported -> "Unsupported format"
    }

    GrowzerOverlayScreen(
        title = title,
        subtitle = subtitle,
        onClose = onClose,
        headerActions = {
            IconButton(onClick = onPickWithSaf) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = "Open another local file", tint = colors.textSecondary)
            }
            if (result is LocalFileAccessResult.Ready) {
                IconButton(onClick = { onOpenExternal(result.entry.uriString, result.entry.mimeType) }) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = "Open in external app", tint = colors.accent)
                }
            }
        }
    ) {
        when (result) {
            is LocalFileAccessResult.Denied -> LocalFileErrorView(
                title = "Storage Access Denied",
                message = result.reason,
                uri = result.uriString,
                onPickWithSaf = onPickWithSaf,
                onOpenExternal = null
            )
            is LocalFileAccessResult.NotFound -> LocalFileErrorView(
                title = "File Not Found",
                message = result.reason,
                uri = result.uriString,
                onPickWithSaf = onPickWithSaf,
                onOpenExternal = null
            )
            is LocalFileAccessResult.Unsupported -> LocalFileErrorView(
                title = "Format Not Supported In-App",
                message = result.reason,
                uri = result.uriString,
                onPickWithSaf = onPickWithSaf,
                onOpenExternal = { onOpenExternal(result.uriString, result.mimeType) }
            )
            is LocalFileAccessResult.Ready -> {
                val entry = result.entry
                when (entry.category) {
                    LocalFileCategory.PDF -> LocalPdfViewer(
                        entry = entry,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                    LocalFileCategory.TEXT -> LocalTextViewer(
                        entry = entry,
                        mode = TextViewerMode.PLAIN,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                    LocalFileCategory.JSON -> LocalTextViewer(
                        entry = entry,
                        mode = TextViewerMode.JSON,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                    LocalFileCategory.XML -> LocalTextViewer(
                        entry = entry,
                        mode = TextViewerMode.XML,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                    LocalFileCategory.CSV -> LocalCsvViewer(
                        entry = entry,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                    LocalFileCategory.HTML -> LocalHtmlSandboxViewer(
                        entry = entry,
                        allowJs = viewerState.allowLocalHtmlJs,
                        onToggleJs = onToggleHtmlJs,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                    LocalFileCategory.VIDEO, LocalFileCategory.AUDIO -> {
                        if (viewerState.activeMediaRenderer == MediaRendererTarget.NATIVE_MEDIA3) {
                            NativeMediaPlayerView(
                                entry = entry,
                                isFullscreen = isMediaFullscreen,
                                onToggleFullscreen = { isMediaFullscreen = !isMediaFullscreen },
                                onSwitchToWebView = { onSwitchMediaRenderer(MediaRendererTarget.WEBVIEW_HTML5) },
                                onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) },
                                onPickWithSaf = onPickWithSaf
                            )
                        } else {
                            LocalFileErrorView(
                                title = "Playing in WebView Viewport",
                                message = "WebView HTML5 player is active for ${entry.displayName}. If decoding fails, switch to Growzer Native Player (Media3).",
                                uri = entry.uriString,
                                onPickWithSaf = onPickWithSaf,
                                onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) },
                                primaryActionLabel = "Native Player (Media3)",
                                onPrimaryAction = { onSwitchMediaRenderer(MediaRendererTarget.NATIVE_MEDIA3) }
                            )
                        }
                    }
                    LocalFileCategory.UNSUPPORTED -> LocalFileErrorView(
                        title = "Unsupported Format",
                        message = "No built-in viewer for ${entry.mimeType}.",
                        uri = entry.uriString,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalFileErrorView(
    title: String,
    message: String,
    uri: String,
    onPickWithSaf: () -> Unit,
    onOpenExternal: (() -> Unit)?,
    primaryActionLabel: String = "Choose File (SAF)",
    onPrimaryAction: (() -> Unit)? = null
) {
    val colors = GrowzerThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = colors.warning,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        Spacer(Modifier.height(6.dp))
        Text(
            text = uri,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
            color = colors.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPrimaryAction ?: onPickWithSaf) {
                Text(primaryActionLabel)
            }
            if (onOpenExternal != null) {
                OutlinedButton(onClick = onOpenExternal) {
                    Text("Open Externally")
                }
            }
        }
    }
}

@Composable
private fun LocalPdfViewer(
    entry: LocalFileEntry,
    onPickWithSaf: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val colors = GrowzerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var rendererHolder by remember(entry.uriString) { mutableStateOf<PdfSession?>(null) }
    var errorMsg by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val hScroll = rememberScrollState()

    val bitmapCache = remember(entry.uriString) {
        val maxKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(4 * 1024, 24 * 1024)
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    LaunchedEffect(entry.uriString) {
        errorMsg = null
        val opened = withContext(Dispatchers.IO) {
            try {
                val pfd = openPfd(context, entry)
                    ?: return@withContext Result.failure<PdfSession>(
                        SecurityException("Growzer does not currently have permission to access this file. Select the file again to authorize access.")
                    )
                val renderer = try {
                    PdfRenderer(pfd)
                } catch (e: Exception) {
                    runCatching { pfd.close() }
                    return@withContext Result.failure<PdfSession>(e)
                }
                Result.success(PdfSession(pfd, renderer))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        opened.onSuccess { session ->
            rendererHolder = session
        }.onFailure { err ->
            errorMsg = when (err) {
                is SecurityException -> "Growzer does not currently have permission to access this file. Select the file again to authorize access."
                is java.io.FileNotFoundException -> "This PDF file could not be found. It may have been deleted or moved."
                else -> err.message ?: "Unable to render PDF document."
            }
        }
    }

    DisposableEffect(entry.uriString) {
        onDispose {
            val s = rendererHolder
            rendererHolder = null
            bitmapCache.evictAll()
            if (s != null) {
                synchronized(s.lock) {
                    runCatching { s.renderer.close() }
                    runCatching { s.pfd.close() }
                }
            }
        }
    }

    val session = rendererHolder
    when {
        errorMsg != null -> LocalFileErrorView(
            title = "PDF Render Error",
            message = errorMsg.orEmpty(),
            uri = entry.uriString,
            onPickWithSaf = onPickWithSaf,
            onOpenExternal = onOpenExternal
        )
        session == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        else -> {
            val pageCount = session.renderer.pageCount
            val currentPage by remember {
                derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, pageCount.coerceAtLeast(1)) }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            enabled = currentPage > 1,
                            onClick = {
                                scope.launch { listState.animateScrollToItem((currentPage - 2).coerceAtLeast(0)) }
                            }
                        ) {
                            Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous page", tint = colors.textSecondary)
                        }
                        Text(
                            text = "Page $currentPage/$pageCount · ${(zoom * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = colors.textSecondary
                        )
                        IconButton(
                            enabled = currentPage < pageCount,
                            onClick = {
                                scope.launch { listState.animateScrollToItem(currentPage.coerceAtMost((pageCount - 1).coerceAtLeast(0))) }
                            }
                        ) {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = "Next page", tint = colors.textSecondary)
                        }
                    }
                    Row {
                        IconButton(onClick = { zoom = (zoom - 0.25f).coerceAtLeast(1f) }) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", tint = colors.textSecondary)
                        }
                        IconButton(onClick = { zoom = (zoom + 0.25f).coerceAtMost(2.5f) }) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", tint = colors.accent)
                        }
                    }
                }
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val pageWidth = maxWidth * zoom
                    val innerModifier = if (zoom > 1.01f) {
                        Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScroll)
                    } else {
                        Modifier.fillMaxSize()
                    }
                    Box(modifier = innerModifier) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = if (zoom > 1.01f) Modifier.width(pageWidth) else Modifier.fillMaxSize()
                        ) {
                            items(pageCount) { pageIndex ->
                                PdfPageCard(
                                    session = session,
                                    pageIndex = pageIndex,
                                    zoom = zoom,
                                    bitmapCache = bitmapCache
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private class PdfSession(val pfd: ParcelFileDescriptor, val renderer: PdfRenderer) {
    val lock = Any()
}

@Composable
private fun PdfPageCard(
    session: PdfSession,
    pageIndex: Int,
    zoom: Float,
    bitmapCache: LruCache<String, Bitmap>
) {
    val zoomBucket = (zoom * 100).toInt()
    val cacheKey = "${pageIndex}_$zoomBucket"
    var bitmap by remember(session, cacheKey) { mutableStateOf<Bitmap?>(bitmapCache.get(cacheKey)) }
    var aspect by remember(session, pageIndex) { mutableFloatStateOf(0.75f) }

    LaunchedEffect(session, cacheKey) {
        val cached = bitmapCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            bitmap = cached
            if (cached.height > 0) aspect = cached.width.toFloat() / cached.height.toFloat()
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.IO) {
            synchronized(session.lock) {
                runCatching {
                    session.renderer.openPage(pageIndex).use { page ->
                        val baseW = 960
                        val targetW = (baseW * zoom).toInt().coerceIn(640, 2000)
                        val ratio = page.width.toFloat() / page.height.coerceAtLeast(1).toFloat()
                        val targetH = (targetW / ratio).toInt().coerceIn(300, 3200)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp to ratio
                    }
                }.getOrNull()
            }
        }
        if (rendered != null) {
            bitmapCache.put(cacheKey, rendered.first)
            bitmap = rendered.first
            aspect = rendered.second
        }
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, GrowzerThemeTokens.colors.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "PDF page ${pageIndex + 1}",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect.coerceAtLeast(0.25f))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        }
    }
}

private enum class TextViewerMode { PLAIN, JSON, XML }

@Composable
private fun LocalTextViewer(
    entry: LocalFileEntry,
    mode: TextViewerMode,
    onPickWithSaf: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val colors = GrowzerThemeTokens.colors
    var rawText by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var truncated by remember(entry.uriString) { mutableStateOf(false) }
    var errorMsg by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var formatted by remember(mode) { mutableStateOf(mode != TextViewerMode.PLAIN) }
    var fontSizeSp by remember { mutableIntStateOf(13) }

    LaunchedEffect(entry.uriString) {
        withContext(Dispatchers.IO) {
            try {
                openInputStream(context, entry)?.use { input ->
                    val read = LocalDocumentFormatter.readBoundedUtf8(input)
                    rawText = read.content
                    truncated = read.truncated
                } ?: run { errorMsg = "Unable to open file stream." }
            } catch (_: SecurityException) {
                errorMsg = "Growzer does not currently have permission to access this file. Select the file again to authorize access."
            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to read document."
            }
        }
    }

    val displayed = remember(rawText, formatted, mode) {
        val raw = rawText ?: return@remember ""
        if (!formatted) return@remember raw
        when (mode) {
            TextViewerMode.JSON -> LocalDocumentFormatter.formatJson(raw)
            TextViewerMode.XML -> LocalDocumentFormatter.formatXml(raw)
            TextViewerMode.PLAIN -> raw
        }
    }

    when {
        errorMsg != null -> LocalFileErrorView("Read Error", errorMsg.orEmpty(), entry.uriString, onPickWithSaf, onOpenExternal)
        rawText == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        else -> Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                if (mode != TextViewerMode.PLAIN) {
                    FilterChip(
                        selected = formatted,
                        onClick = { formatted = !formatted },
                        label = { Text(if (formatted) "Formatted" else "Raw", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (truncated) {
                    Text(
                        text = "Preview capped at 1 MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.warning
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(10) }) {
                    Icon(Icons.Outlined.ZoomOut, contentDescription = "Smaller text", tint = colors.textSecondary)
                }
                IconButton(onClick = { fontSizeSp = (fontSizeSp + 1).coerceAtMost(22) }) {
                    Icon(Icons.Outlined.ZoomIn, contentDescription = "Larger text", tint = colors.accent)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Text(
                    text = displayed,
                    fontFamily = JetBrainsMono,
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp + 5).sp,
                    color = colors.textPrimary
                )
            }
        }
    }
}

@Composable
private fun LocalCsvViewer(
    entry: LocalFileEntry,
    onPickWithSaf: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val colors = GrowzerThemeTokens.colors
    var rawText by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var truncated by remember(entry.uriString) { mutableStateOf(false) }
    var errorMsg by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var showRaw by remember { mutableStateOf(false) }

    LaunchedEffect(entry.uriString) {
        withContext(Dispatchers.IO) {
            try {
                openInputStream(context, entry)?.use { input ->
                    val read = LocalDocumentFormatter.readBoundedUtf8(input)
                    rawText = read.content
                    truncated = read.truncated
                } ?: run { errorMsg = "Unable to open CSV file." }
            } catch (_: SecurityException) {
                errorMsg = "Growzer does not currently have permission to access this file. Select the file again to authorize access."
            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to read CSV file."
            }
        }
    }

    val rows = remember(rawText) {
        rawText?.let { LocalDocumentFormatter.parseCsv(it) }.orEmpty()
    }

    when {
        errorMsg != null -> LocalFileErrorView("CSV Error", errorMsg.orEmpty(), entry.uriString, onPickWithSaf, onOpenExternal)
        rawText == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        else -> Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                FilterChip(
                    selected = !showRaw,
                    onClick = { showRaw = false },
                    label = { Text("Table (${rows.size} rows)", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = showRaw,
                    onClick = { showRaw = true },
                    label = { Text("Raw", style = MaterialTheme.typography.labelSmall) }
                )
                if (truncated) {
                    Text("1 MB cap", style = MaterialTheme.typography.labelSmall, color = colors.warning)
                }
            }
            if (showRaw) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    Text(
                        text = rawText.orEmpty(),
                        fontFamily = JetBrainsMono,
                        fontSize = 12.sp,
                        color = colors.textPrimary
                    )
                }
            } else if (rows.isEmpty()) {
                GrowzerEmptyState(
                    icon = Icons.Outlined.Description,
                    title = "Empty CSV",
                    description = "No tabular rows were found in this file."
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp)
                ) {
                    itemsIndexed(rows) { rowIdx, row ->
                        val isHeader = rowIdx == 0
                        Row(
                            modifier = Modifier
                                .background(if (isHeader) colors.surfaceSecondary else Color.Transparent)
                                .padding(vertical = 8.dp)
                        ) {
                            row.forEach { cell ->
                                Text(
                                    text = cell,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isHeader) colors.accent else colors.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(min = 100.dp, max = 220.dp)
                                        .padding(horizontal = 10.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.4f), thickness = 0.6.dp)
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LocalHtmlSandboxViewer(
    entry: LocalFileEntry,
    allowJs: Boolean,
    onToggleJs: (Boolean) -> Unit,
    onPickWithSaf: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val colors = GrowzerThemeTokens.colors
    var htmlContent by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var errorMsg by remember(entry.uriString) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.uriString) {
        withContext(Dispatchers.IO) {
            try {
                openInputStream(context, entry)?.use { input ->
                    htmlContent = LocalDocumentFormatter.readBoundedUtf8(input, maxBytes = 2 * 1024 * 1024).content
                } ?: run { errorMsg = "Unable to open HTML file." }
            } catch (_: SecurityException) {
                errorMsg = "Growzer does not currently have permission to access this file. Select the file again to authorize access."
            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to read HTML file."
            }
        }
    }

    when {
        errorMsg != null -> LocalFileErrorView("HTML Error", errorMsg.orEmpty(), entry.uriString, onPickWithSaf, onOpenExternal)
        htmlContent == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        else -> Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Sandboxed local view",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent
                )
                Spacer(Modifier.weight(1f))
                FilterChip(
                    selected = allowJs,
                    onClick = { onToggleJs(!allowJs) },
                    label = { Text(if (allowJs) "JS: On" else "JS: Off", style = MaterialTheme.typography.labelSmall) }
                )
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = allowJs
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            domStorageEnabled = false
                            databaseEnabled = false
                            builtInZoomControls = true
                            displayZoomControls = false
                            setSupportZoom(true)
                        }
                        webViewClient = object : WebViewClient() {
                            // Isolate local HTML: block external network & file/content subresources
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                return if (reqUrl.startsWith("data:image/", true)) null
                                else WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = true
                        }
                    }
                },
                update = { wv ->
                    wv.settings.javaScriptEnabled = allowJs
                    val tag = "${entry.uriString}|$allowJs"
                    if (wv.tag != tag) {
                        wv.tag = tag
                        wv.loadDataWithBaseURL(
                            "https://sandbox.growzer.invalid/",
                            htmlContent.orEmpty(),
                            "text/html",
                            "UTF-8",
                            null
                        )
                    }
                },
                onRelease = { wv ->
                    runCatching {
                        wv.stopLoading()
                        wv.loadUrl("about:blank")
                        wv.destroy()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun openInputStream(context: Context, entry: LocalFileEntry): InputStream? = when (entry.sourceType) {
    LocalFileSourceType.FILE_URI -> entry.canonicalPath?.let { FileInputStream(File(it)) }
    LocalFileSourceType.CONTENT_URI, LocalFileSourceType.SAF_PICKER ->
        context.contentResolver.openInputStream(Uri.parse(entry.uriString))
}

private fun openPfd(context: Context, entry: LocalFileEntry): ParcelFileDescriptor? = when (entry.sourceType) {
    LocalFileSourceType.FILE_URI -> entry.canonicalPath?.let {
        ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    LocalFileSourceType.CONTENT_URI, LocalFileSourceType.SAF_PICKER ->
        context.contentResolver.openFileDescriptor(Uri.parse(entry.uriString), "r")
}
