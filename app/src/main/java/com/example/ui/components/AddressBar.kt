package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.AddressBarAlignment
import com.example.core.BrowserTab
import com.example.core.UrlUtils
import com.example.data.BookmarkEntity
import com.example.data.HistoryEntity
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono

@Composable
fun DesktopTabStrip(
    tabs: List<BrowserTab>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    Surface(
        color = colors.bg,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val isSelected = tab.id == activeTabId
                    val pillBg = when {
                        isSelected && tab.isPrivate -> colors.incognitoSurface
                        isSelected -> colors.surfaceSecondary
                        else -> colors.surface.copy(alpha = 0.6f)
                    }
                    val pillBorder = when {
                        isSelected && tab.isPrivate -> colors.incognitoAccent.copy(alpha = 0.55f)
                        isSelected -> colors.border
                        else -> colors.border.copy(alpha = 0.35f)
                    }
                    Surface(
                        color = pillBg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, pillBorder),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clickable { onSelectTab(tab.id) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 2.dp)
                        ) {
                            if (tab.isPrivate) {
                                Icon(
                                    imageVector = Icons.Outlined.VisibilityOff,
                                    contentDescription = stringResource(R.string.cd_private_badge),
                                    tint = colors.incognitoAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = tab.displayTitle,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(120.dp)
                            )
                            IconButton(
                                onClick = { onCloseTab(tab.id) },
                                modifier = Modifier.testTag("desktop_close_tab_${tab.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_close),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = onNewTab,
                modifier = Modifier.testTag("desktop_new_tab_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = stringResource(R.string.cd_new_tab),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun GrowzerAddressBar(
    tab: BrowserTab?,
    isFocused: Boolean,
    draft: String,
    isPrivate: Boolean,
    bookmarks: List<BookmarkEntity>,
    history: List<HistoryEntity>,
    searchEngineName: String,
    onFocusRequested: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onCancelFocus: () -> Unit,
    onReloadOrStop: () -> Unit,
    onOpenNetworkLog: () -> Unit,
    showReloadButton: Boolean = true,
    addressBarWidthPercent: Int = 100,
    addressBarAlignment: AddressBarAlignment = AddressBarAlignment.CENTER,
    compactMode: Boolean = false,
    isBottomPlacement: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    val barBg = if (isPrivate) colors.incognitoBg else colors.bg
    val pillBg = if (isPrivate) colors.incognitoSurface else colors.surface
    val pillBorder = when {
        isFocused && isPrivate -> colors.incognitoAccent
        isFocused -> colors.accent
        isPrivate -> colors.incognitoBorder
        else -> colors.border
    }

    LaunchedEffect(isFocused) {
        if (isFocused) {
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
            }
        } else {
            focusManager.clearFocus()
        }
    }

    val suggestions = remember(draft, bookmarks, history, isFocused) {
        if (!isFocused) emptyList()
        else {
            val q = draft.trim().lowercase()
            val bMatches = bookmarks
                .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
                .take(4)
                .map { Triple(it.title, it.url, true) }
            val hMatches = history
                .filter { h ->
                    (q.isEmpty() || h.title.lowercase().contains(q) || h.url.lowercase().contains(q)) &&
                        bMatches.none { it.second == h.url }
                }
                .distinctBy { it.url }
                .take(5)
                .map { Triple(it.title, it.url, false) }
            bMatches + hMatches
        }
    }

    val pillFraction = (addressBarWidthPercent.coerceIn(70, 100) / 100f)
    val rowArrangement = when (addressBarAlignment) {
        AddressBarAlignment.START -> Arrangement.Start
        AddressBarAlignment.CENTER -> Arrangement.Center
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
    ) {
        if (isBottomPlacement) {
            HorizontalDivider(
                color = (if (isPrivate) colors.incognitoBorder else colors.border).copy(alpha = 0.45f),
                thickness = 0.8.dp
            )
            if (tab?.isLoading == true) {
                LinearProgressIndicator(
                    progress = { (tab.progress.coerceIn(5, 100) / 100f) },
                    color = if (isPrivate) colors.incognitoAccent else colors.accent,
                    trackColor = colors.surfaceSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }
        }

        // Suggestions above the bar when anchored at the bottom
        if (isBottomPlacement) {
            AnimatedVisibility(
                visible = isFocused && suggestions.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    color = if (isPrivate) colors.incognitoSurface else colors.surface,
                    border = BorderStroke(1.dp, if (isPrivate) colors.incognitoBorder else colors.border),
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                        items(suggestions) { (title, url, isBookmark) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSubmit(url) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Icon(
                                    imageVector = if (isBookmark) Icons.Outlined.Bookmark else Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = if (isBookmark) colors.accent else colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = UrlUtils.formatDisplayUrl(url),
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = if (compactMode) 4.dp else 8.dp),
            horizontalArrangement = rowArrangement,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = pillBg,
                shape = RoundedCornerShape(if (compactMode) 14.dp else 16.dp),
                border = BorderStroke(if (isFocused) 1.5.dp else 1.dp, pillBorder),
                modifier = (if (isFocused) Modifier.weight(1f) else Modifier.fillMaxWidth(pillFraction))
                    .heightIn(min = 48.dp)
                    .clickable(enabled = !isFocused) { onFocusRequested() }
                    .testTag("address_bar_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp)
                ) {
                    // Security / Mode Indicator
                    val url = tab?.url.orEmpty()
                    when {
                        isFocused -> Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = stringResource(R.string.cd_search),
                            tint = if (isPrivate) colors.incognitoAccent else colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        isPrivate -> Icon(
                            imageVector = Icons.Outlined.VisibilityOff,
                            contentDescription = stringResource(R.string.cd_private_badge),
                            tint = colors.incognitoAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        tab?.isHome != false -> GrowzerLogoMark(size = 20.dp)
                        tab.isSslError -> Icon(
                            imageVector = Icons.Outlined.LockOpen,
                            contentDescription = stringResource(R.string.cd_security_insecure),
                            tint = colors.danger,
                            modifier = Modifier.size(18.dp)
                        )
                        UrlUtils.isLocalFileUri(url) || url.startsWith("https://${com.example.localfile.StorageAccessManager.VIRTUAL_MEDIA_HOST}/", true) -> Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = stringResource(R.string.cd_security_local),
                            tint = colors.accent,
                            modifier = Modifier.size(17.dp)
                        )
                        UrlUtils.isSecureUrl(url) -> Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = stringResource(R.string.cd_security_secure),
                            tint = colors.accent,
                            modifier = Modifier.size(17.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Outlined.LockOpen,
                            contentDescription = stringResource(R.string.cd_security_insecure),
                            tint = colors.warning,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(Modifier.width(10.dp))

                    if (isFocused) {
                        BasicTextField(
                            value = draft,
                            onValueChange = onDraftChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMono,
                                fontSize = 13.sp,
                                color = colors.textPrimary
                            ),
                            cursorBrush = SolidColor(if (isPrivate) colors.incognitoAccent else colors.accent),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Go,
                                keyboardType = KeyboardType.Uri
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    if (draft.isNotBlank()) onSubmit(draft) else onCancelFocus()
                                }
                            ),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (draft.isEmpty()) {
                                        Text(
                                            text = "Search $searchEngineName or enter URL",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester)
                                .testTag("address_bar_input")
                        )
                        if (draft.isNotEmpty()) {
                            IconButton(
                                onClick = { onDraftChange("") },
                                modifier = Modifier.testTag("address_bar_clear")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_clear_url),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    tab?.isHome != false -> if (isPrivate) "Incognito · Search or enter URL" else "Search or enter URL"
                                    else -> UrlUtils.extractHost(tab.url).ifBlank { tab.url }
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (tab?.isHome != false) FontWeight.Normal else FontWeight.Medium
                                ),
                                color = if (tab?.isHome != false) colors.textSecondary else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Real blocked request shield badge when on webpage
                        if (tab != null && !tab.isHome && tab.blockedCount > 0) {
                            Surface(
                                color = colors.accent.copy(alpha = 0.14f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onOpenNetworkLog() }
                                    .padding(end = 2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Shield,
                                        contentDescription = stringResource(R.string.cd_blocking_shield),
                                        tint = colors.accent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "${tab.blockedCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        if (showReloadButton && tab != null && !tab.isHome) {
                            IconButton(
                                onClick = onReloadOrStop,
                                modifier = Modifier.testTag("address_bar_reload")
                            ) {
                                Icon(
                                    imageVector = if (tab.isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                                    contentDescription = if (tab.isLoading) stringResource(R.string.cd_stop) else stringResource(R.string.cd_reload),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (isFocused) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isPrivate) colors.incognitoAccent else colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCancelFocus() }
                        .padding(horizontal = 10.dp, vertical = 12.dp)
                )
            }
        }

        if (!isBottomPlacement) {
            // Loading progress bar
            if (tab?.isLoading == true) {
                LinearProgressIndicator(
                    progress = { (tab.progress.coerceIn(5, 100) / 100f) },
                    color = if (isPrivate) colors.incognitoAccent else colors.accent,
                    trackColor = colors.surfaceSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            } else {
                HorizontalDivider(color = (if (isPrivate) colors.incognitoBorder else colors.border).copy(alpha = 0.45f), thickness = 0.8.dp)
            }

            // Autocomplete suggestions dropdown
            AnimatedVisibility(
                visible = isFocused && suggestions.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
            Surface(
                color = if (isPrivate) colors.incognitoSurface else colors.surface,
                border = BorderStroke(1.dp, if (isPrivate) colors.incognitoBorder else colors.border),
                shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(suggestions) { (title, url, isBookmark) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSubmit(url) }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = if (isBookmark) Icons.Outlined.Bookmark else Icons.Outlined.History,
                                contentDescription = null,
                                tint = if (isBookmark) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = UrlUtils.formatDisplayUrl(url),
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
}
