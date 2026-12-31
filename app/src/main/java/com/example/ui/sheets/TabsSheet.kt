package com.example.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.R
import com.example.core.BrowserTab
import com.example.core.HomepageDefaults
import com.example.ui.components.GrowzerLogoMark
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun TabsSheet(
    tabs: List<BrowserTab>,
    activeTabId: String,
    closedCount: Int,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onDuplicateTab: (BrowserTab) -> Unit,
    onReorderTab: (isPrivateMode: Boolean, fromIndexInMode: Int, toIndexInMode: Int) -> Unit,
    onMoveTabToStart: (String) -> Unit,
    onMoveTabToEnd: (String) -> Unit,
    onOpenUrlInOtherMode: (BrowserTab) -> Unit,
    onNewTab: (Boolean) -> Unit,
    onRestoreClosed: () -> Unit,
    onCloseAllPrivate: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var showPrivate by remember {
        mutableStateOf(tabs.firstOrNull { it.id == activeTabId }?.isPrivate == true)
    }
    var pendingCrossModeTab by remember { mutableStateOf<BrowserTab?>(null) }

    val regularTabs = remember(tabs) { tabs.filter { !it.isPrivate } }
    val privateTabs = remember(tabs) { tabs.filter { it.isPrivate } }
    val displayed = if (showPrivate) privateTabs else regularTabs
    val latestDisplayed by rememberUpdatedState(displayed)
    val latestShowPrivate by rememberUpdatedState(showPrivate)

    val listState = rememberLazyListState()
    var draggedTabId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val rowStepPx = remember(density) { with(density) { 82.dp.toPx() } }
    val edgeThresholdPx = remember(density) { with(density) { 64.dp.toPx() } }

    fun handleDragDelta(tabId: String, deltaY: Float) {
        if (draggedTabId != tabId) return
        dragOffsetY += deltaY
        val currentList = latestDisplayed
        val currentIndex = currentList.indexOfFirst { it.id == tabId }
        if (currentIndex == -1) return

        // Reorder smoothly when crossing half a row step
        val steps = (dragOffsetY / rowStepPx).roundToInt()
        if (steps != 0) {
            val targetIndex = (currentIndex + steps).coerceIn(0, currentList.lastIndex)
            if (targetIndex != currentIndex) {
                onReorderTab(latestShowPrivate, currentIndex, targetIndex)
                dragOffsetY -= (targetIndex - currentIndex) * rowStepPx
            }
        }

        // Gentle edge auto-scrolling when dragging near top/bottom of viewport
        val layoutInfo = listState.layoutInfo
        val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == tabId }
        if (itemInfo != null) {
            val itemCenter = itemInfo.offset + dragOffsetY + itemInfo.size / 2f
            val topEdge = layoutInfo.viewportStartOffset + edgeThresholdPx
            val bottomEdge = layoutInfo.viewportEndOffset - edgeThresholdPx
            val scrollAmount = when {
                itemCenter < topEdge -> -(topEdge - itemCenter).coerceAtMost(28f)
                itemCenter > bottomEdge -> (itemCenter - bottomEdge).coerceAtMost(28f)
                else -> 0f
            }
            if (scrollAmount != 0f) {
                coroutineScope.launch { listState.scrollBy(scrollAmount) }
            }
        }
    }

    GrowzerOverlayScreen(
        title = "Tabs",
        subtitle = "${regularTabs.size} standard · ${privateTabs.size} incognito",
        onClose = onClose,
        headerActions = {
            if (closedCount > 0 && !showPrivate) {
                IconButton(onClick = onRestoreClosed) {
                    Icon(
                        imageVector = Icons.Outlined.Restore,
                        contentDescription = "Restore last closed tab",
                        tint = colors.accent
                    )
                }
            }
            if (showPrivate && privateTabs.isNotEmpty()) {
                IconButton(onClick = onCloseAllPrivate) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = "Close all incognito tabs",
                        tint = colors.danger
                    )
                }
            }
        }
    ) {
        // Mode switcher chips (strictly isolated lists)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = !showPrivate,
                onClick = {
                    draggedTabId = null
                    dragOffsetY = 0f
                    showPrivate = false
                },
                label = { Text("Standard (${regularTabs.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accent.copy(alpha = 0.18f),
                    selectedLabelColor = colors.accent
                ),
                modifier = Modifier.testTag("tabs_mode_standard")
            )
            FilterChip(
                selected = showPrivate,
                onClick = {
                    draggedTabId = null
                    dragOffsetY = 0f
                    showPrivate = true
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Incognito (${privateTabs.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.incognitoAccent.copy(alpha = 0.2f),
                    selectedLabelColor = colors.incognitoAccent
                ),
                modifier = Modifier.testTag("tabs_mode_incognito")
            )
            Spacer(Modifier.weight(1f))
            if (displayed.size > 1) {
                Text(
                    text = "Hold to drag",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
        }

        if (displayed.isEmpty()) {
            Box(modifier = Modifier.weight(1f)) {
                GrowzerEmptyState(
                    icon = Icons.Outlined.VisibilityOff,
                    title = if (showPrivate) "No Incognito Tabs" else "No Open Tabs",
                    description = if (showPrivate) {
                        "Open a private tab to browse without saving history or cookies."
                    } else {
                        "Tap New Tab below to start browsing."
                    }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("compact_tabs_list")
            ) {
                itemsIndexed(displayed, key = { _, tab -> tab.id }) { index, tab ->
                    val isSelected = tab.id == activeTabId
                    val isDragging = draggedTabId == tab.id
                    val accent = if (tab.isPrivate) colors.incognitoAccent else colors.accent

                    CompactTabRow(
                        tab = tab,
                        index = index,
                        totalInMode = displayed.size,
                        isSelected = isSelected,
                        isDragging = isDragging,
                        dragOffsetY = if (isDragging) dragOffsetY else 0f,
                        accent = accent,
                        onSelect = { onSelectTab(tab.id) },
                        onClose = {
                            if (draggedTabId == tab.id) {
                                draggedTabId = null
                                dragOffsetY = 0f
                            }
                            onCloseTab(tab.id)
                        },
                        onDuplicate = { onDuplicateTab(tab) },
                        onMoveToStart = { onMoveTabToStart(tab.id) },
                        onMoveToEnd = { onMoveTabToEnd(tab.id) },
                        onRequestCrossModeOpen = { pendingCrossModeTab = tab },
                        onDragStart = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            draggedTabId = tab.id
                            dragOffsetY = 0f
                        },
                        onDragDelta = { delta -> handleDragDelta(tab.id, delta) },
                        onDragEnd = {
                            draggedTabId = null
                            dragOffsetY = 0f
                        },
                        modifier = if (isDragging) Modifier else Modifier.animateItem()
                    )
                }
            }
        }

        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))

        // Bottom New Tab / Incognito bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onNewTab(true) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("sheet_new_incognito_button")
            ) {
                Icon(Icons.Outlined.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Incognito", maxLines = 1)
            }
            Button(
                onClick = { onNewTab(false) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier
                    .weight(1f)
                    .testTag("sheet_new_tab_button")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Tab", fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }

    // Explicit warning dialog before opening a URL in the opposite browsing mode
    pendingCrossModeTab?.let { source ->
        val toPrivate = !source.isPrivate
        AlertDialog(
            onDismissRequest = { pendingCrossModeTab = null },
            icon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = colors.warning) },
            title = {
                Text(if (toPrivate) "Open URL in Incognito?" else "Open URL in Standard?")
            },
            text = {
                Text(
                    if (toPrivate) {
                        "Only the page URL will be opened in a fresh Incognito tab. Your Standard session, cookies, and login state will not be transferred."
                    } else {
                        "Only the page URL will be opened in a fresh Standard tab. No Incognito cookies, storage, or private session data will be exposed or transferred."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingCrossModeTab = null
                        onOpenUrlInOtherMode(source)
                    },
                    modifier = Modifier.testTag("confirm_cross_mode_open")
                ) {
                    Text(if (toPrivate) "Open Isolated" else "Open in Standard", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCrossModeTab = null }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun CompactTabRow(
    tab: BrowserTab,
    index: Int,
    totalInMode: Int,
    isSelected: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    accent: Color,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onDuplicate: () -> Unit,
    onMoveToStart: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRequestCrossModeOpen: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = when {
            isDragging && tab.isPrivate -> colors.incognitoSurface
            isDragging -> colors.surfaceSecondary
            tab.isPrivate -> colors.incognitoSurface
            isSelected -> colors.surfaceSecondary.copy(alpha = 0.85f)
            else -> colors.surface
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (isDragging || isSelected) 1.5.dp else 1.dp,
            color = if (isDragging || isSelected) accent else colors.border.copy(alpha = 0.7f)
        ),
        shadowElevation = if (isDragging) 10.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 10f else 0f)
            .offset { IntOffset(0, dragOffsetY.roundToInt()) }
            .graphicsLayer {
                if (isDragging) {
                    scaleX = 1.02f
                    scaleY = 1.02f
                }
            }
            .heightIn(min = 76.dp)
            .pointerInput(tab.id, totalInMode) {
                if (totalInMode > 1) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { onDragStart() },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragEnd() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.y)
                        }
                    )
                }
            }
            .clickable(enabled = !isDragging) { onSelect() }
            .testTag("tab_card_${tab.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
        ) {
            // Drag handle (48dp touch target, immediate vertical drag)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .pointerInput(tab.id, totalInMode) {
                        if (totalInMode > 1) {
                            detectDragGestures(
                                onDragStart = { onDragStart() },
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    onDragDelta(dragAmount.y)
                                }
                            )
                        }
                    }
                    .testTag("tab_drag_handle_${tab.id}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.DragIndicator,
                    contentDescription = stringResource(R.string.cd_drag_handle),
                    tint = if (isDragging) accent else colors.textSecondary.copy(alpha = if (totalInMode > 1) 0.7f else 0.25f),
                    modifier = Modifier.size(18.dp)
                )
            }

            // Website favicon / logo + compact loading indicator
            CompactTabFavicon(tab = tab, accent = accent)

            Spacer(Modifier.width(10.dp))

            // Title + Domain/URL (compact 2-line hierarchy)
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = tab.displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (tab.isPlayingVideo) {
                        Icon(
                            imageVector = Icons.Outlined.PictureInPictureAlt,
                            contentDescription = "Playing video",
                            tint = accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (tab.isHome) "growzer://home" else tab.domain.ifBlank { tab.url },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = if (isSelected) accent else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (tab.isDesktopMode) {
                        Text(
                            text = "· Desktop",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Contextual tab options menu (48dp touch target)
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("tab_menu_${tab.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.cd_tab_options),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (index > 0) {
                        DropdownMenuItem(
                            text = { Text("Move to beginning") },
                            leadingIcon = { Icon(Icons.Outlined.VerticalAlignTop, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onMoveToStart()
                            }
                        )
                    }
                    if (index < totalInMode - 1) {
                        DropdownMenuItem(
                            text = { Text("Move to end") },
                            leadingIcon = { Icon(Icons.Outlined.VerticalAlignBottom, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onMoveToEnd()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Duplicate tab") },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (tab.isPrivate) "Open URL in Standard…" else "Open URL in Incognito…") },
                        leadingIcon = { Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onRequestCrossModeOpen()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Close tab", color = colors.danger) },
                        leadingIcon = { Icon(Icons.Outlined.Close, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onClose()
                        }
                    )
                }
            }

            // Close tab button (48dp touch target)
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("tab_close_${tab.id}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactTabFavicon(
    tab: BrowserTab,
    accent: Color
) {
    val colors = GrowzerThemeTokens.colors
    // Never fetch third-party favicon URLs for Incognito tabs to preserve privacy
    val faviconUrl = remember(tab.url, tab.isPrivate, tab.isHome) {
        if (tab.isPrivate || tab.isHome) null else HomepageDefaults.faviconFor(tab.url)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(accent.copy(alpha = 0.14f))
    ) {
        when {
            tab.isPrivate -> Icon(
                imageVector = Icons.Outlined.VisibilityOff,
                contentDescription = stringResource(R.string.cd_private_badge),
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            tab.isHome -> GrowzerLogoMark(size = 18.dp, primaryColor = accent)
            else -> {
                Text(
                    text = tab.domain.firstOrNull()?.uppercaseChar()?.toString() ?: "G",
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
                if (!faviconUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = faviconUrl,
                        contentDescription = tab.displayTitle,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(5.dp))
                    )
                }
            }
        }
        if (tab.isLoading) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = accent,
                trackColor = colors.border.copy(alpha = 0.25f),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}
