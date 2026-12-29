package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.ContextMenuActionId
import com.example.core.ContextMenuTarget
import com.example.core.ContextMenuType
import com.example.core.ElementInfoDialogState
import com.example.core.UrlUtils
import com.example.ui.theme.JetBrainsMono
import kotlin.math.roundToInt

private data class MenuActionItem(
    val id: ContextMenuActionId,
    val label: String,
    val icon: ImageVector,
    val tint: Color? = null,
    val enabled: Boolean = true,
    val trailingChevron: Boolean = false
)

// Native dark floating popup palette matching Growzer's dark aesthetic
private val PopupBg = Color(0xFF121922)
private val PopupHeaderBg = Color(0xFF18222F)
private val PopupBorder = Color(0xFF283546)
private val PopupTextPrimary = Color(0xFFEAF0F6)
private val PopupTextSecondary = Color(0xFF93A4B8)
private val PopupAccent = Color(0xFF8CCB72)
private val PopupAmber = Color(0xFFE7B46C)
private val PopupDanger = Color(0xFFE68572)

@Composable
fun WebContextMenuOverlay(
    target: ContextMenuTarget?,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isDesktopMode: Boolean,
    onAction: (ContextMenuActionId) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = target != null
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().let { with(density) { it.toPx() } }
    val navBarBottomPx = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().let { with(density) { it.toPx() } }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val marginPx = with(density) { 12.dp.toPx() }
        val menuWidthDp = 258.dp
        val menuWidthPx = with(density) { menuWidthDp.toPx() }

        var measuredHeightPx by remember(target?.type, target?.showMoreOptions) {
            mutableIntStateOf(with(density) { 360.dp.roundToPx() })
        }

        val anchorX = target?.touchX ?: (containerWidthPx / 2f)
        val anchorY = target?.touchY ?: (containerHeightPx / 2f)

        val safeTopPx = statusBarTopPx + marginPx
        val safeBottomPx = containerHeightPx - navBarBottomPx - marginPx
        val maxMenuHeightPx = (safeBottomPx - safeTopPx).coerceAtLeast(with(density) { 180.dp.toPx() })
        val maxMenuHeightDp = with(density) { maxMenuHeightPx.toDp() }

        val effectiveHeight = measuredHeightPx.toFloat().coerceAtMost(maxMenuHeightPx)

        // Adaptive horizontal placement: prefer right of touch point, flip left if overflowing
        val placedRight = anchorX + menuWidthPx + marginPx <= containerWidthPx
        val posX = if (placedRight) {
            anchorX.coerceIn(marginPx, (containerWidthPx - menuWidthPx - marginPx).coerceAtLeast(marginPx))
        } else {
            (anchorX - menuWidthPx).coerceIn(marginPx, (containerWidthPx - menuWidthPx - marginPx).coerceAtLeast(marginPx))
        }

        // Adaptive vertical placement: prefer below touch point, flip above if overflowing
        val placedBelow = anchorY + effectiveHeight <= safeBottomPx
        val posY = if (placedBelow) {
            anchorY.coerceIn(safeTopPx, (safeBottomPx - effectiveHeight).coerceAtLeast(safeTopPx))
        } else {
            (anchorY - effectiveHeight).coerceIn(safeTopPx, (safeBottomPx - effectiveHeight).coerceAtLeast(safeTopPx))
        }

        val transformOrigin = remember(placedRight, placedBelow) {
            TransformOrigin(
                pivotFractionX = if (placedRight) 0.1f else 0.9f,
                pivotFractionY = if (placedBelow) 0.08f else 0.92f
            )
        }

        // Dim scrim to dismiss on outside tap
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMedium))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .testTag("context_menu_scrim")
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                scaleIn(
                    initialScale = 0.84f,
                    transformOrigin = transformOrigin,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ),
            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessHigh)) +
                scaleOut(
                    targetScale = 0.88f,
                    transformOrigin = transformOrigin,
                    animationSpec = spring(stiffness = Spring.StiffnessHigh)
                ),
            modifier = Modifier.offset { IntOffset(posX.roundToInt(), posY.roundToInt()) }
        ) {
            if (target != null) {
                val actions = remember(target, canGoBack, canGoForward, isDesktopMode) {
                    buildActions(target, canGoBack, canGoForward, isDesktopMode)
                }

                Surface(
                    color = PopupBg,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, PopupBorder),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .width(menuWidthDp)
                        .heightIn(max = maxMenuHeightDp)
                        .onSizeChanged { measuredHeightPx = it.height }
                        .testTag("context_menu_popup")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ContextMenuHeader(target = target)
                        HorizontalDivider(color = PopupBorder.copy(alpha = 0.9f), thickness = 0.8.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 4.dp)
                        ) {
                            actions.forEachIndexed { index, item ->
                                ContextMenuRow(
                                    item = item,
                                    onClick = { onAction(item.id) }
                                )
                                if (index < actions.lastIndex &&
                                    (item.id == ContextMenuActionId.OPEN_IN_NEW_TAB ||
                                        item.id == ContextMenuActionId.COPY_LINK ||
                                        item.id == ContextMenuActionId.BACK_TO_MAIN_MENU ||
                                        item.id == ContextMenuActionId.OPEN_IMAGE ||
                                        item.id == ContextMenuActionId.SAVE_IMAGE ||
                                        item.id == ContextMenuActionId.SELECT_ALL_TEXT ||
                                        item.id == ContextMenuActionId.GO_FORWARD)
                                ) {
                                    HorizontalDivider(
                                        color = PopupBorder.copy(alpha = 0.55f),
                                        thickness = 0.6.dp,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                                    )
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
private fun ContextMenuHeader(target: ContextMenuTarget) {
    val isPreview = LocalInspectionMode.current
    val (badgeLabel, badgeIcon, badgeColor) = when (target.type) {
        ContextMenuType.LINK -> Triple("LINK", Icons.Outlined.Link, PopupAccent)
        ContextMenuType.IMAGE -> Triple("IMAGE", Icons.Outlined.Image, Color(0xFF67B7F7))
        ContextMenuType.TEXT -> Triple("TEXT", Icons.Outlined.TextFields, Color(0xFFA78BFA))
        ContextMenuType.EMPTY_PAGE -> Triple("PAGE", Icons.Outlined.OpenInBrowser, PopupAccent)
    }

    val primaryText = when (target.type) {
        ContextMenuType.LINK -> target.linkText?.takeIf { it.isNotBlank() }
            ?: UrlUtils.extractHost(target.linkUrl ?: target.pageUrl).ifBlank { "Hyperlink" }
        ContextMenuType.IMAGE -> target.imageAlt?.takeIf { it.isNotBlank() }
            ?: target.imageUrl?.substringAfterLast('/')?.substringBefore('?')?.takeIf { it.isNotBlank() }
            ?: "Web Image"
        ContextMenuType.TEXT -> target.selectedText?.trim()?.takeIf { it.isNotBlank() } ?: "Selected Text"
        ContextMenuType.EMPTY_PAGE -> target.pageTitle.takeIf { it.isNotBlank() }
            ?: UrlUtils.extractHost(target.pageUrl).ifBlank { "Current Page" }
    }

    val secondaryText = when (target.type) {
        ContextMenuType.LINK -> target.linkUrl ?: target.pageUrl
        ContextMenuType.IMAGE -> target.imageUrl ?: target.pageUrl
        ContextMenuType.TEXT -> "${target.selectedText?.length ?: 0} chars · ${UrlUtils.extractHost(target.pageUrl)}"
        ContextMenuType.EMPTY_PAGE -> target.pageUrl
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(PopupHeaderBg)
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        if (target.type == ContextMenuType.IMAGE && !target.imageUrl.isNullOrBlank() && !isPreview) {
            AsyncImage(
                model = target.imageUrl,
                contentDescription = primaryText,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0D131A))
            )
        } else {
            Surface(
                color = badgeColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(badgeIcon, contentDescription = null, tint = badgeColor, modifier = Modifier.size(19.dp))
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    color = badgeColor.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = if (target.showMoreOptions) "MORE" else badgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (target.isMarkedAsAd) {
                    Surface(
                        color = PopupAmber.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "MARKED AD",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = PopupAmber,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Text(
                text = primaryText,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = PopupTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = PopupTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ContextMenuRow(
    item: MenuActionItem,
    onClick: () -> Unit
) {
    val contentColor = when {
        !item.enabled -> PopupTextSecondary.copy(alpha = 0.4f)
        item.tint != null -> item.tint
        else -> PopupTextPrimary
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = item.enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("ctx_action_${item.id.name.lowercase()}")
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = if (item.enabled) (item.tint ?: PopupTextSecondary) else PopupTextSecondary.copy(alpha = 0.35f),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = item.label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (item.trailingChevron) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = PopupTextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun buildActions(
    target: ContextMenuTarget,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isDesktopMode: Boolean
): List<MenuActionItem> = when (target.type) {
    ContextMenuType.LINK -> {
        if (target.showMoreOptions) {
            listOf(
                MenuActionItem(ContextMenuActionId.BACK_TO_MAIN_MENU, "Back", Icons.AutoMirrored.Outlined.ArrowBack, tint = PopupAccent),
                MenuActionItem(ContextMenuActionId.DOWNLOAD_LINK, "Download Link", Icons.Outlined.Download),
                MenuActionItem(ContextMenuActionId.BOOKMARK_LINK, "Bookmark Link", Icons.Outlined.BookmarkAdd),
                MenuActionItem(ContextMenuActionId.ADD_LINK_TO_SHORTCUTS, "Add to Homepage", Icons.Outlined.AddToHomeScreen),
                MenuActionItem(ContextMenuActionId.MANAGE_MARKED_ADS, "Manage Marked Ads", Icons.Outlined.Flag, tint = PopupAmber)
            )
        } else {
            listOf(
                MenuActionItem(ContextMenuActionId.OPEN_IN_BACKGROUND, "Open in Background", Icons.Outlined.Tab),
                MenuActionItem(ContextMenuActionId.OPEN_IN_NEW_TAB, "Open in New Tab", Icons.AutoMirrored.Outlined.OpenInNew),
                MenuActionItem(ContextMenuActionId.PAGE_INFO, "Page Information", Icons.Outlined.Info),
                if (target.isMarkedAsAd) {
                    MenuActionItem(ContextMenuActionId.UNMARK_AS_AD, "Remove Ad Mark", Icons.Outlined.Flag, tint = PopupAmber)
                } else {
                    MenuActionItem(ContextMenuActionId.MARK_AS_AD, "Mark as Advertisement", Icons.Outlined.Flag, tint = PopupAmber)
                },
                MenuActionItem(ContextMenuActionId.SELECT_TEXT, "Select Text", Icons.Outlined.TextFields),
                MenuActionItem(ContextMenuActionId.COPY_LINK, "Copy Link", Icons.Outlined.ContentCopy),
                MenuActionItem(ContextMenuActionId.SHARE_LINK, "Share", Icons.Outlined.Share),
                MenuActionItem(ContextMenuActionId.MORE_OPTIONS, "More Options", Icons.Outlined.MoreHoriz, trailingChevron = true)
            )
        }
    }

    ContextMenuType.IMAGE -> listOf(
        MenuActionItem(ContextMenuActionId.OPEN_IMAGE_NEW_TAB, "Open Image in New Tab", Icons.AutoMirrored.Outlined.OpenInNew),
        MenuActionItem(ContextMenuActionId.OPEN_IMAGE, "Open Image", Icons.Outlined.Image),
        MenuActionItem(ContextMenuActionId.DOWNLOAD_IMAGE, "Download Image", Icons.Outlined.Download),
        MenuActionItem(ContextMenuActionId.COPY_IMAGE_URL, "Copy Image URL", Icons.Outlined.ContentCopy),
        MenuActionItem(ContextMenuActionId.SHARE_IMAGE, "Share Image", Icons.Outlined.Share),
        MenuActionItem(ContextMenuActionId.SAVE_IMAGE, "Save Image", Icons.Outlined.SaveAlt),
        MenuActionItem(ContextMenuActionId.IMAGE_INFO, "Image Information", Icons.Outlined.Info)
    )

    ContextMenuType.TEXT -> listOf(
        MenuActionItem(ContextMenuActionId.COPY_TEXT, "Copy", Icons.Outlined.ContentCopy),
        MenuActionItem(ContextMenuActionId.SELECT_ALL_TEXT, "Select All", Icons.Outlined.SelectAll),
        MenuActionItem(ContextMenuActionId.SEARCH_SELECTED_TEXT, "Search Selected Text", Icons.Outlined.Search),
        MenuActionItem(ContextMenuActionId.TRANSLATE_SELECTED_TEXT, "Translate Selected Text", Icons.Outlined.Translate),
        MenuActionItem(ContextMenuActionId.SHARE_SELECTED_TEXT, "Share Selected Text", Icons.Outlined.Share),
        MenuActionItem(ContextMenuActionId.WEB_SEARCH_TEXT, "Web Search", Icons.Outlined.TravelExplore)
    )

    ContextMenuType.EMPTY_PAGE -> listOf(
        MenuActionItem(ContextMenuActionId.RELOAD_PAGE, "Reload Page", Icons.Outlined.Refresh),
        MenuActionItem(ContextMenuActionId.GO_BACK, "Go Back", Icons.AutoMirrored.Outlined.ArrowBack, enabled = canGoBack),
        MenuActionItem(ContextMenuActionId.GO_FORWARD, "Go Forward", Icons.AutoMirrored.Outlined.ArrowForward, enabled = canGoForward),
        MenuActionItem(ContextMenuActionId.ADD_PAGE_BOOKMARK, "Add Bookmark", Icons.Outlined.BookmarkAdd),
        MenuActionItem(ContextMenuActionId.SHARE_PAGE, "Share Page", Icons.Outlined.Share),
        MenuActionItem(ContextMenuActionId.PAGE_INFO, "Page Information", Icons.Outlined.Info),
        MenuActionItem(
            ContextMenuActionId.TOGGLE_DESKTOP_SITE,
            if (isDesktopMode) "Mobile Site" else "Toggle Desktop Site",
            Icons.Outlined.DesktopWindows,
            tint = if (isDesktopMode) PopupAccent else null
        )
    )
}

@Composable
fun ElementInfoDialog(
    info: ElementInfoDialogState,
    onCopyUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PopupBg,
        titleContentColor = PopupTextPrimary,
        textContentColor = PopupTextSecondary,
        icon = {
            Icon(
                imageVector = if (info.isSecure) Icons.Outlined.VerifiedUser else Icons.Outlined.Info,
                contentDescription = null,
                tint = if (info.isSecure) PopupAccent else PopupAmber
            )
        },
        title = {
            Text(
                text = info.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoFieldRow(label = "Element Type", value = info.elementType)
                InfoFieldRow(label = "URL", value = info.url, isMono = true)
                if (!info.secondaryLabel.isNullOrBlank() && !info.secondaryValue.isNullOrBlank()) {
                    InfoFieldRow(label = info.secondaryLabel, value = info.secondaryValue)
                }
                if (!info.mimeType.isNullOrBlank()) {
                    InfoFieldRow(label = "MIME Type", value = info.mimeType, isMono = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = (if (info.isSecure) PopupAccent else PopupDanger).copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (info.isSecure) "HTTPS Secure" else "Not HTTPS",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (info.isSecure) PopupAccent else PopupDanger,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (info.isMarkedAsAd) {
                        Surface(
                            color = PopupAmber.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = PopupAmber, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Marked as Ad",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PopupAmber
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = PopupAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = { onCopyUrl(info.url) }) {
                Text("Copy URL", color = PopupTextPrimary)
            }
        }
    )
}

@Composable
private fun InfoFieldRow(label: String, value: String, isMono: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = PopupTextSecondary
        )
        Text(
            text = value,
            style = if (isMono) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = PopupTextPrimary,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }
}
