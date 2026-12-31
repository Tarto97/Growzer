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

@Composable
fun LocalFileViewerSheet(
    viewerState: LocalViewerState,
    onOpenExternal: (String, String) -> Unit,
    onPickWithSaf: () -> Unit,
    onToggleHtmlJs: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val result = viewerState.accessResult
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
                    LocalFileCategory.PDF -> LocalPdfViewer(entry)
                    LocalFileCategory.TEXT -> LocalTextViewer(entry, mode = TextViewerMode.PLAIN)
                    LocalFileCategory.JSON -> LocalTextViewer(entry, mode = TextViewerMode.JSON)
                    LocalFileCategory.XML -> LocalTextViewer(entry, mode = TextViewerMode.XML)
                    LocalFileCategory.CSV -> LocalCsvViewer(entry)
                    LocalFileCategory.HTML -> LocalHtmlSandboxViewer(
                        entry = entry,
                        allowJs = viewerState.allowLocalHtmlJs,
                        onToggleJs = onToggleHtmlJs
                    )
                    LocalFileCategory.VIDEO, LocalFileCategory.AUDIO -> LocalFileErrorView(
                        title = "Playing in Browser Viewport",
                        message = "Close this sheet to view ${entry.displayName} in Growzer's HTML5 media player, or open it externally.",
                        uri = entry.uriString,
                        onPickWithSaf = onPickWithSaf,
                        onOpenExternal = { onOpenExternal(entry.uriString, entry.mimeType) }
                    )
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
    onOpenExternal: (() -> Unit)?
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
            Button(onClick = onPickWithSaf) {
                Text("Choose File (SAF)")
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
private fun LocalPdfViewer(entry: LocalFileEntry) {
    val context = LocalContext.current
    val colors = GrowzerThemeTokens.colors
    var rendererHolder by remember(entry.uriString) { mutableStateOf<PdfSession?>(null) }
    var errorMsg by remember(entry.uriString) { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val hScroll = rememberScrollState()

    DisposableEffect(entry.uriString) {
        var session: PdfSession? = null
        try {
            val pfd = openPfd(context, entry)
            if (pfd != null) {
                session = PdfSession(pfd, PdfRenderer(pfd))
                rendererHolder = session
            } else {
                errorMsg = "Could not open PDF file descriptor."
            }
        } catch (e: Exception) {
            errorMsg = e.message ?: "Unable to render PDF document."
        }
        onDispose {
            runCatching { session?.renderer?.close() }
            runCatching { session?.pfd?.close() }
            rendererHolder = null
        }
    }

    val session = rendererHolder
    when {
        errorMsg != null -> LocalFileErrorView(
            title = "PDF Render Error",
            message = errorMsg.orEmpty(),
            uri = entry.uriString,
            onPickWithSaf = {},
            onOpenExternal = null
        )
        session == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        else -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "${session.renderer.pageCount} page${if (session.renderer.pageCount == 1) "" else "s"} · ${(zoom * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = colors.textSecondary
                    )
                    Row {
                        IconButton(onClick = { zoom = (zoom - 0.25f).coerceAtLeast(1f) }) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", tint = colors.textSecondary)
                        }
                        IconButton(onClick = { zoom = (zoom + 0.25f).coerceAtMost(2.5f) }) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", tint = colors.accent)
                        }
                    }
                }
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .let { if (zoom > 1.01f) it.horizontalScroll(hScroll) else it }
                ) {
                    items(session.renderer.pageCount) { pageIndex ->
                        PdfPageCard(session = session, pageIndex = pageIndex, zoom = zoom)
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
private fun PdfPageCard(session: PdfSession, pageIndex: Int, zoom: Float) {
    var bitmap by remember(session, pageIndex, zoom) { mutableStateOf<Bitmap?>(null) }
    var aspect by remember(session, pageIndex) { mutableFloatStateOf(0.75f) }

    LaunchedEffect(session, pageIndex, zoom) {
        val rendered = withContext(Dispatchers.IO) {
            synchronized(session.lock) {
                runCatching {
                    session.renderer.openPage(pageIndex).use { page ->
                        val baseW = 1080
                        val targetW = (baseW * zoom).toInt().coerceIn(720, 2200)
                        val ratio = page.width.toFloat() / page.height.coerceAtLeast(1).toFloat()
                        val targetH = (targetW / ratio).toInt().coerceIn(300, 3400)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp to ratio
                    }
                }.getOrNull()
            }
        }
        if (rendered != null) {
            bitmap = rendered.first
            aspect = rendered.second
        }
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, GrowzerThemeTokens.colors.border),
        modifier = if (zoom > 1.01f) {
            Modifier.width((360 * zoom).dp)
        } else {
            Modifier.fillMaxWidth()
        }
    ) {
        val bmp = bitmap
        if (bmp != null) {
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
private fun LocalTextViewer(entry: LocalFileEntry, mode: TextViewerMode) {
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
        errorMsg != null -> LocalFileErrorView("Read Error", errorMsg.orEmpty(), entry.uriString, {}, null)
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
private fun LocalCsvViewer(entry: LocalFileEntry) {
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
            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to read CSV file."
            }
        }
    }

    val rows = remember(rawText) {
        rawText?.let { LocalDocumentFormatter.parseCsv(it) }.orEmpty()
    }

    when {
        errorMsg != null -> LocalFileErrorView("CSV Error", errorMsg.orEmpty(), entry.uriString, {}, null)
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
    onToggleJs: (Boolean) -> Unit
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
            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to read HTML file."
            }
        }
    }

    when {
        errorMsg != null -> LocalFileErrorView("HTML Error", errorMsg.orEmpty(), entry.uriString, {}, null)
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
                                return if (reqUrl.startsWith("data:", true)) null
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
