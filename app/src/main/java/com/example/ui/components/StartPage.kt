package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.SearchEngine
import com.example.core.UrlUtils
import com.example.data.BookmarkEntity
import com.example.data.HistoryEntity
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import com.example.vendor.RuntimeEnvironmentReport

@Composable
fun GrowzerStartPage(
    isPrivate: Boolean,
    searchEngine: SearchEngine,
    bookmarks: List<BookmarkEntity>,
    history: List<HistoryEntity>,
    totalBlocked: Int,
    runtimeReport: RuntimeEnvironmentReport?,
    onSearchTap: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onScanQr: () -> Unit,
    onOpenRuntimeInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    val bg = if (isPrivate) colors.incognitoBg else colors.bg
    val surface = if (isPrivate) colors.incognitoSurface else colors.surface
    val border = if (isPrivate) colors.incognitoBorder else colors.border
    val accent = if (isPrivate) colors.incognitoAccent else colors.accent

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_growzer_banner_1798555709988)
    } else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero Banner Card with Organic Generated Artwork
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
                            .aspectRatio(16f / 7.8f)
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
                                            bg.copy(alpha = if (isPrivate) 0.72f else 0.30f),
                                            bg.copy(alpha = if (isPrivate) 0.90f else 0.80f)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.SpaceBetween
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
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = if (isPrivate) "Private session · Zero saved history" else "Grow Together · Tumbuh Bersama",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isPrivate) accent else colors.textSecondary
                                    )
                                }
                            }

                            // Pill status row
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
                            }
                        }
                    }
                }
            }

            // Search Pill Bar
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
                        modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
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

            // Speed Dials / Bookmarks Grid
            if (bookmarks.isNotEmpty() && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Quick Access",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textSecondary
                        )
                        val rows = bookmarks.take(8).chunked(4)
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                for (i in 0 until 4) {
                                    val bm = rowItems.getOrNull(i)
                                    if (bm != null) {
                                        SpeedDialCard(
                                            bookmark = bm,
                                            accent = accent,
                                            onClick = { onOpenUrl(bm.url) },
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

            // Incognito reassurance card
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

            // Recent History Strip
            val recent = history.distinctBy { it.url }.take(6)
            if (recent.isNotEmpty() && !isPrivate) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Recently Visited",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textSecondary
                        )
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

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun StatusPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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

@Composable
private fun SpeedDialCard(
    bookmark: BookmarkEntity,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    val initial = UrlUtils.extractHost(bookmark.url).firstOrNull()?.uppercaseChar()?.toString() ?: "G"
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp)
            .testTag("speed_dial_${bookmark.id}")
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier.size(52.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleLarge,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = bookmark.title,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
