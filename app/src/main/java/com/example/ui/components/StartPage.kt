package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.R
import com.example.core.FrequentSite
import com.example.core.HomepageConfig
import com.example.core.HomepageDefaults
import com.example.core.SearchEngine
import com.example.core.ShortcutLayout
import com.example.core.UrlUtils
import com.example.data.BookmarkEntity
import com.example.data.HistoryEntity
import com.example.data.HomepageShortcutEntity
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import com.example.vendor.RuntimeEnvironmentReport
import java.io.File
import kotlin.math.roundToInt

@Composable
fun GrowzerStartPage(
    isPrivate: Boolean,
    searchEngine: SearchEngine,
    config: HomepageConfig,
    shortcuts: List<HomepageShortcutEntity>,
    bookmarks: List<BookmarkEntity>,
    history: List<HistoryEntity>,
    totalBlocked: Int,
    markedAdsCount: Int,
    runtimeReport: RuntimeEnvironmentReport?,
    onSearchTap: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onScanQr: () -> Unit,
    onOpenRuntimeInfo: () -> Unit,
    onOpenCustomize: () -> Unit,
    onOpenMarkedAds: () -> Unit,
    onUpsertShortcut: (HomepageShortcutEntity) -> Unit,
    onDeleteShortcut: (Long) -> Unit,
    onReorderShortcuts: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    val surface = if (isPrivate) colors.incognitoSurface else colors.surface.copy(alpha = if (config.customWallpaperPath != null) 0.86f else 1f)
    val border = if (isPrivate) colors.incognitoBorder else colors.border
    val accent = if (isPrivate) colors.incognitoAccent else colors.accent

    var showShortcutEditor by remember { mutableStateOf(false) }
    var editingShortcut by remember { mutableStateOf<HomepageShortcutEntity?>(null) }
    var isReorderMode by remember { mutableStateOf(false) }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_growzer_banner_1798555709988)
    } else null

    val frequentSites = remember(history) {
        history
            .filter { !it.url.startsWith("growzer://") }
            .groupBy { UrlUtils.extractHost(it.url).ifBlank { it.url } }
            .mapNotNull { (host, visits) ->
                val latest = visits.maxByOrNull { it.visitedAt } ?: return@mapNotNull null
                FrequentSite(
                    title = latest.title.ifBlank { host },
                    url = latest.url,
                    host = host,
                    visitCount = visits.size
                )
            }
            .sortedByDescending { it.visitCount }
            .take(6)
    }

    val wallpaperFile = remember(config.customWallpaperPath) {
        config.customWallpaperPath?.let { File(it) }?.takeIf { it.exists() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (isPrivate) {
                    Brush.verticalGradient(listOf(colors.incognitoBg, colors.incognitoBg))
                } else if (colors.isDark) {
                    Brush.verticalGradient(listOf(Color(config.bgPreset.topHex), Color(config.bgPreset.bottomHex)))
                } else {
                    Brush.verticalGradient(listOf(colors.bg, colors.surfaceSecondary.copy(alpha = 0.4f)))
                }
            )
    ) {
        // Optional Custom Wallpaper Background (from zero-permission Photo Picker)
        if (!isPrivate && wallpaperFile != null) {
            AsyncImage(
                model = wallpaperFile,
                contentDescription = "Homepage wallpaper",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = config.wallpaperDimPercent / 100f))
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Utility Row (Brand + Customize trigger when banner is hidden)
            if (!config.showHeroBanner) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GrowzerLogoMark(size = 26.dp, primaryColor = accent)
                            Text(
                                text = if (isPrivate) "Growzer Incognito" else "Growzer",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.textPrimary
                            )
                        }
                        IconButton(
                            onClick = onOpenCustomize,
                            modifier = Modifier.testTag("start_page_customize_button")
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = "Customize homepage", tint = accent)
                        }
                    }
                }
            }

            // Hero Header Banner
            if (config.showHeroBanner) {
                item {
                    Surface(
                        color = surface,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 7.2f)
                        ) {
                            AsyncImage(
                                model = R.drawable.img_growzer_banner_1798555709988,
                                contentDescription = "Growzer botanical background",
                                placeholder = previewPainter,
                                error = previewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                colors.bg.copy(alpha = if (isPrivate) 0.72f else 0.28f),
                                                colors.bg.copy(alpha = if (isPrivate) 0.90f else 0.80f)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        GrowzerLogoMark(size = 34.dp, primaryColor = accent)
                                        Column {
                                            Text(
                                                text = if (isPrivate) "Growzer Incognito" else "Growzer",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = Color(0xFFEDF2F7)
                                            )
                                            Text(
                                                text = if (isPrivate) "Private session · Zero saved history" else "Grow Together · Tumbuh Bersama",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (isPrivate) accent else Color(0xFFCBD5E1)
                                            )
                                        }
                                    }

                                    if (!isPrivate) {
                                        IconButton(
                                            onClick = onOpenCustomize,
                                            modifier = Modifier.testTag("start_page_customize_button")
                                        ) {
                                            Surface(
                                                color = Color(0xFF090D12).copy(alpha = 0.65f),
                                                shape = CircleShape,
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Tune,
                                                        contentDescription = "Customize homepage",
                                                        tint = Color(0xFFEDF2F7),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (config.showWidgets) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        StatusPill(
                                            icon = if (isPrivate) Icons.Outlined.VisibilityOff else Icons.Outlined.Shield,
                                            label = if (isPrivate) "Isolated" else "$totalBlocked blocked",
                                            accent = accent
                                        )
                                        StatusPill(
                                            icon = Icons.Outlined.Memory,
                                            label = runtimeReport?.let {
                                                "WebView ${it.activeRuntimeVersion.substringBefore('.')}"
                                            } ?: "Native Runtime",
                                            accent = colors.accentSecondary,
                                            onClick = onOpenRuntimeInfo
                                        )
                                        if (!isPrivate && markedAdsCount > 0) {
                                            StatusPill(
                                                icon = Icons.Outlined.Flag,
                                                label = "$markedAdsCount marked",
                                                accent = colors.warning,
                                                onClick = onOpenMarkedAds
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Optional Search Bar
            if (config.showSearchBar) {
                item {
                    Surface(
                        color = surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSearchTap() }
                            .testTag("start_page_search_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "Search ${searchEngine.label} or enter URL",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onScanQr,
                                modifier = Modifier.testTag("start_page_qr_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.QrCodeScanner,
                                    contentDescription = "Scan QR code",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Optional Widgets Row when Hero Banner is hidden
            if (!config.showHeroBanner && config.showWidgets && !isPrivate) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            icon = Icons.Outlined.Shield,
                            label = "$totalBlocked blocked",
                            accent = accent
                        )
                        StatusPill(
                            icon = Icons.Outlined.Memory,
                            label = runtimeReport?.let {
                                "WebView ${it.activeRuntimeVersion.substringBefore('.')}"
                            } ?: "Runtime",
                            accent = colors.accentSecondary,
                            onClick = onOpenRuntimeInfo
                        )
                        StatusPill(
                            icon = Icons.Outlined.Flag,
                            label = "$markedAdsCount marked ads",
                            accent = colors.warning,
                            onClick = onOpenMarkedAds
                        )
                    }
                }
            }

            // Customizable Website Shortcuts (Grid/List, Add/Edit/Delete, Drag-and-Drop Reordering!)
            if (config.showShortcuts && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Shortcuts",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (wallpaperFile != null) Color(0xFFEDF2F7) else colors.textSecondary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (shortcuts.size > 1) {
                                    TextButton(
                                        onClick = { isReorderMode = !isReorderMode },
                                        modifier = Modifier.testTag("shortcuts_reorder_toggle")
                                    ) {
                                        Text(
                                            text = if (isReorderMode) "Done" else "Reorder",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isReorderMode) accent else colors.textSecondary
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        editingShortcut = null
                                        showShortcutEditor = true
                                    },
                                    modifier = Modifier.testTag("add_shortcut_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Add,
                                        contentDescription = "Add shortcut",
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (shortcuts.isEmpty()) {
                            Surface(
                                color = surface,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingShortcut = null
                                        showShortcutEditor = true
                                    }
                            ) {
                                Text(
                                    text = "Tap + to add your first homepage shortcut.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        } else if (config.shortcutLayout == ShortcutLayout.LIST || isReorderMode) {
                            ReorderableShortcutList(
                                shortcuts = shortcuts,
                                iconSizeDp = config.iconSizeDp.coerceIn(36, 56),
                                surface = surface,
                                border = border,
                                accent = accent,
                                showDragHandles = isReorderMode,
                                onOpenUrl = onOpenUrl,
                                onEdit = {
                                    editingShortcut = it
                                    showShortcutEditor = true
                                },
                                onDelete = onDeleteShortcut,
                                onReorder = onReorderShortcuts
                            )
                        } else {
                            val cols = config.gridColumns.coerceIn(3, 5)
                            val rows = shortcuts.chunked(cols)
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                rows.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        for (col in 0 until cols) {
                                            val sc = rowItems.getOrNull(col)
                                            if (sc != null) {
                                                ShortcutGridTile(
                                                    shortcut = sc,
                                                    iconSizeDp = config.iconSizeDp,
                                                    surface = surface,
                                                    border = border,
                                                    defaultAccent = accent,
                                                    onClick = { onOpenUrl(sc.url) },
                                                    onEdit = {
                                                        editingShortcut = sc
                                                        showShortcutEditor = true
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            } else {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Incognito notice
            if (isPrivate) {
                item {
                    Surface(
                        color = surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Private Browsing Active",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "Growzer won't save your browsing history, DOM storage, or cookies for this tab. Closing all Incognito tabs wipes cookies and cache immediately.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }

            // Frequently Visited
            if (config.showFrequentlyVisited && frequentSites.isNotEmpty() && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeading(Icons.Outlined.TrendingUp, "Frequently Visited", wallpaperFile != null)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(frequentSites, key = { it.url }) { site ->
                                Surface(
                                    color = surface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, border),
                                    modifier = Modifier
                                        .width(164.dp)
                                        .clickable { onOpenUrl(site.url) }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp)
                                    ) {
                                        SiteFaviconBadge(
                                            url = site.url,
                                            title = site.title,
                                            customIconText = null,
                                            customColorHex = null,
                                            sizeDp = 32,
                                            accent = accent
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = site.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textPrimary,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${site.visitCount} visits",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = accent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bookmarks Strip
            if (config.showBookmarks && bookmarks.isNotEmpty() && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeading(Icons.Outlined.Bookmark, "Bookmarks", wallpaperFile != null)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(bookmarks.take(10), key = { it.id }) { bm ->
                                Surface(
                                    color = surface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, border),
                                    modifier = Modifier
                                        .width(150.dp)
                                        .clickable { onOpenUrl(bm.url) }
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = bm.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = UrlUtils.extractHost(bm.url),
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

            // Recently Visited
            val recent = history.distinctBy { it.url }.take(6)
            if (config.showRecentlyVisited && recent.isNotEmpty() && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeading(Icons.Outlined.History, "Recently Visited", wallpaperFile != null)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(recent, key = { it.id }) { entry ->
                                Surface(
                                    color = surface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, border),
                                    modifier = Modifier
                                        .width(164.dp)
                                        .clickable { onOpenUrl(entry.url) }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.History,
                                            contentDescription = null,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = entry.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textPrimary,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = UrlUtils.extractHost(entry.url),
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
            }

            // Recommended Websites
            if (config.showRecommended && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeading(Icons.Outlined.Explore, "Recommended", wallpaperFile != null)
                        val recRows = HomepageDefaults.recommendedSites.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            recRows.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { rec ->
                                        Surface(
                                            color = surface,
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, border),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onOpenUrl(rec.url) }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(12.dp)
                                            ) {
                                                SiteFaviconBadge(
                                                    url = rec.url,
                                                    title = rec.title,
                                                    customIconText = null,
                                                    customColorHex = null,
                                                    sizeDp = 30,
                                                    accent = colors.accentSecondary
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Column {
                                                    Text(
                                                        text = rec.title,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colors.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = rec.category,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.textSecondary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showShortcutEditor) {
        ShortcutEditorDialog(
            existing = editingShortcut,
            nextSortOrder = shortcuts.size,
            onSave = { entity ->
                onUpsertShortcut(entity)
                showShortcutEditor = false
                editingShortcut = null
            },
            onDelete = { id ->
                onDeleteShortcut(id)
                showShortcutEditor = false
                editingShortcut = null
            },
            onDismiss = {
                showShortcutEditor = false
                editingShortcut = null
            }
        )
    }
}

@Composable
private fun SectionHeading(
    icon: ImageVector,
    title: String,
    overWallpaper: Boolean
) {
    val colors = GrowzerThemeTokens.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (overWallpaper) Color(0xFFEDF2F7) else colors.textSecondary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = if (overWallpaper) Color(0xFFEDF2F7) else colors.textSecondary
        )
    }
}

@Composable
private fun ReorderableShortcutList(
    shortcuts: List<HomepageShortcutEntity>,
    iconSizeDp: Int,
    surface: Color,
    border: Color,
    accent: Color,
    showDragHandles: Boolean,
    onOpenUrl: (String) -> Unit,
    onEdit: (HomepageShortcutEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onReorder: (Int, Int) -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val rowHeightPx = with(LocalDensity.current) { 68.dp.toPx() }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shortcuts.forEachIndexed { index, sc ->
            val isDragging = draggingIndex == index
            Surface(
                color = surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(if (isDragging) 1.5.dp else 1.dp, if (isDragging) accent else border),
                shadowElevation = if (isDragging) 8.dp else 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragging) 2f else 0f)
                    .offset { IntOffset(0, if (isDragging) dragOffsetY.roundToInt() else 0) }
                    .graphicsLayer {
                        if (isDragging) {
                            scaleX = 1.02f
                            scaleY = 1.02f
                        }
                    }
                    .pointerInput(shortcuts, index) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingIndex = index
                                dragOffsetY = 0f
                            },
                            onDragEnd = {
                                draggingIndex = -1
                                dragOffsetY = 0f
                            },
                            onDragCancel = {
                                draggingIndex = -1
                                dragOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount.y
                                val steps = (dragOffsetY / rowHeightPx).toInt()
                                if (steps != 0) {
                                    val target = (draggingIndex + steps).coerceIn(0, shortcuts.lastIndex)
                                    if (target != draggingIndex) {
                                        onReorder(draggingIndex, target)
                                        draggingIndex = target
                                        dragOffsetY -= steps * rowHeightPx
                                    }
                                }
                            }
                        )
                    }
                    .clickable(enabled = !showDragHandles) { onOpenUrl(sc.url) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    if (showDragHandles) {
                        Icon(
                            imageVector = Icons.Outlined.DragIndicator,
                            contentDescription = "Drag to reorder",
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    SiteFaviconBadge(
                        url = sc.url,
                        title = sc.title,
                        customIconText = sc.customIconText,
                        customColorHex = sc.customColorHex,
                        sizeDp = iconSizeDp,
                        accent = accent
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sc.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = UrlUtils.extractHost(sc.url).ifBlank { sc.url },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onEdit(sc) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit shortcut", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onDelete(sc.id) }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete shortcut", tint = colors.danger, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutGridTile(
    shortcut: HomepageShortcutEntity,
    iconSizeDp: Int,
    surface: Color,
    border: Color,
    defaultAccent: Color,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp)
            .testTag("shortcut_tile_${shortcut.id}")
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Surface(
                color = surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, border),
                modifier = Modifier.size(iconSizeDp.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SiteFaviconBadge(
                        url = shortcut.url,
                        title = shortcut.title,
                        customIconText = shortcut.customIconText,
                        customColorHex = shortcut.customColorHex,
                        sizeDp = (iconSizeDp - 10).coerceAtLeast(28),
                        accent = defaultAccent
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceSecondary.copy(alpha = 0.9f))
                    .clickable { onEdit() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit ${shortcut.title}",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = shortcut.title,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SiteFaviconBadge(
    url: String,
    title: String,
    customIconText: String?,
    customColorHex: String?,
    sizeDp: Int,
    accent: Color
) {
    val tint = remember(customColorHex, accent) {
        try {
            if (!customColorHex.isNullOrBlank()) Color(android.graphics.Color.parseColor(customColorHex)) else accent
        } catch (_: Exception) {
            accent
        }
    }
    val label = remember(customIconText, title, url) {
        customIconText?.takeIf { it.isNotBlank() }?.take(2)
            ?: UrlUtils.extractHost(url).firstOrNull()?.uppercaseChar()?.toString()
            ?: title.firstOrNull()?.uppercaseChar()?.toString()
            ?: "G"
    }
    val faviconUrl = remember(url, customIconText) {
        if (!customIconText.isNullOrBlank()) null else HomepageDefaults.faviconFor(url)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.14f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = tint,
            fontWeight = FontWeight.Bold
        )
        if (!faviconUrl.isNullOrBlank()) {
            AsyncImage(
                model = faviconUrl,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size((sizeDp * 0.72f).dp)
                    .clip(RoundedCornerShape(6.dp))
            )
        }
    }
}

@Composable
private fun ShortcutEditorDialog(
    existing: HomepageShortcutEntity?,
    nextSortOrder: Int,
    onSave: (HomepageShortcutEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var url by remember(existing) { mutableStateOf(existing?.url ?: "https://") }
    var customIcon by remember(existing) { mutableStateOf(existing?.customIconText ?: "") }
    var selectedHex by remember(existing) {
        mutableStateOf(existing?.customColorHex ?: HomepageDefaults.shortcutAccentHexes.first())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Shortcut" else "Edit Shortcut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customIcon,
                    onValueChange = { customIcon = it.take(2) },
                    label = { Text("Custom Icon (emoji or 1–2 chars, optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Badge Color", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomepageDefaults.shortcutAccentHexes.forEach { hex ->
                        val c = Color(android.graphics.Color.parseColor(hex))
                        val isSel = selectedHex == hex
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(c)
                                .clickable { selectedHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSel) {
                                Surface(
                                    color = Color.Transparent,
                                    shape = CircleShape,
                                    border = BorderStroke(2.dp, Color.White),
                                    modifier = Modifier.size(30.dp)
                                ) {}
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmedUrl = url.trim().let {
                        if (it.startsWith("http://", true) || it.startsWith("https://", true)) it
                        else "https://$it"
                    }
                    if (trimmedUrl.length > 8) {
                        onSave(
                            HomepageShortcutEntity(
                                id = existing?.id ?: 0,
                                title = title.trim().ifBlank { UrlUtils.extractHost(trimmedUrl) },
                                url = trimmedUrl,
                                customIconText = customIcon.trim().ifBlank { null },
                                customColorHex = selectedHex,
                                faviconUrl = HomepageDefaults.faviconFor(trimmedUrl),
                                sortOrder = existing?.sortOrder ?: nextSortOrder
                            )
                        )
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = { onDelete(existing.id) }) {
                        Text("Delete", color = colors.danger)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
private fun StatusPill(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: (() -> Unit)? = null
) {
    Surface(
        color = Color(0xFF090D12).copy(alpha = 0.72f),
        shape = CircleShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier
            .clip(CircleShape)
            .let { if (onClick != null) it.clickable { onClick() } else it }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFEDF2F7),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
