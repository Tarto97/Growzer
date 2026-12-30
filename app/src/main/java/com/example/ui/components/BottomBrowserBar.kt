package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.BrowserLayoutConfig
import com.example.core.NavLayoutStyle
import com.example.ui.theme.GrowzerThemeTokens

@Composable
fun BottomBrowserBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    tabCount: Int,
    backgroundTabPulseCount: Int = 0,
    isPrivate: Boolean,
    isMenuOpen: Boolean,
    layoutConfig: BrowserLayoutConfig = BrowserLayoutConfig(),
    onBack: () -> Unit,
    onForward: () -> Unit,
    onMenuToggle: () -> Unit,
    onTabsClick: () -> Unit,
    onHome: () -> Unit,
    onBookmarksClick: () -> Unit = {},
    addressBarSlot: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val badgeScale = remember { Animatable(1f) }
    LaunchedEffect(backgroundTabPulseCount) {
        if (backgroundTabPulseCount > 0) {
            badgeScale.snapTo(1.32f)
            badgeScale.animateTo(1f, animationSpec = spring(dampingRatio = 0.45f, stiffness = 420f))
        }
    }
    val colors = GrowzerThemeTokens.colors
    val barBg = if (isPrivate) colors.incognitoBg else colors.bg
    val borderColor = if (isPrivate) colors.incognitoBorder else colors.border
    val accent = if (isPrivate) colors.incognitoAccent else colors.accent
    val isCompact = layoutConfig.navLayoutStyle == NavLayoutStyle.COMPACT
    val anyNavVisible = layoutConfig.navToolbarVisible && (
        layoutConfig.showBackButton ||
            layoutConfig.showForwardButton ||
            layoutConfig.showMenuButton ||
            layoutConfig.showTabsButton ||
            layoutConfig.showBookmarksButton ||
            layoutConfig.showHomeButton
        )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
            .navigationBarsPadding()
    ) {
        if (addressBarSlot != null) {
            addressBarSlot()
        }
        if (anyNavVisible) {
            if (addressBarSlot == null) {
                HorizontalDivider(color = borderColor.copy(alpha = 0.55f), thickness = 0.8.dp)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isCompact) 48.dp else 56.dp)
                    .padding(horizontal = if (isCompact) 4.dp else 8.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (layoutConfig.showBackButton) {
                    IconButton(
                        onClick = onBack,
                        enabled = canGoBack,
                        modifier = Modifier.testTag("nav_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = colors.textPrimary,
                            modifier = Modifier
                                .size(if (isCompact) 20.dp else 22.dp)
                                .alpha(if (canGoBack) 1f else 0.35f)
                        )
                    }
                }

                if (layoutConfig.showForwardButton) {
                    IconButton(
                        onClick = onForward,
                        enabled = canGoForward,
                        modifier = Modifier.testTag("nav_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = stringResource(R.string.cd_forward),
                            tint = colors.textPrimary,
                            modifier = Modifier
                                .size(if (isCompact) 20.dp else 22.dp)
                                .alpha(if (canGoForward) 1f else 0.35f)
                        )
                    }
                }

                if (layoutConfig.showMenuButton) {
                    Surface(
                        color = if (isMenuOpen) accent.copy(alpha = 0.22f) else colors.surfaceSecondary,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isMenuOpen) accent else borderColor
                        ),
                        modifier = Modifier
                            .clickable { onMenuToggle() }
                            .testTag("floating_menu_trigger")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(
                                width = if (isCompact) 46.dp else 52.dp,
                                height = if (isCompact) 34.dp else 40.dp
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.GridView,
                                contentDescription = stringResource(R.string.cd_menu),
                                tint = if (isMenuOpen) accent else colors.textPrimary,
                                modifier = Modifier.size(if (isCompact) 19.dp else 21.dp)
                            )
                        }
                    }
                }

                if (layoutConfig.showBookmarksButton) {
                    IconButton(
                        onClick = onBookmarksClick,
                        modifier = Modifier.testTag("nav_bookmarks_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkBorder,
                            contentDescription = "Bookmarks",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(if (isCompact) 20.dp else 22.dp)
                        )
                    }
                }

                if (layoutConfig.showTabsButton) {
                    IconButton(
                        onClick = onTabsClick,
                        modifier = Modifier.testTag("tabs_button")
                    ) {
                        Surface(
                            color = if (badgeScale.value > 1.04f) accent.copy(alpha = 0.22f) else colors.surface.copy(alpha = 0f),
                            shape = RoundedCornerShape(7.dp),
                            border = BorderStroke(1.6.dp, if (isPrivate || badgeScale.value > 1.04f) accent else colors.textPrimary),
                            modifier = Modifier
                                .size(if (isCompact) 21.dp else 23.dp)
                                .scale(badgeScale.value)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (tabCount > 99) "∞" else "$tabCount",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isPrivate || badgeScale.value > 1.04f) accent else colors.textPrimary
                                )
                            }
                        }
                    }
                }

                if (layoutConfig.showHomeButton) {
                    IconButton(
                        onClick = onHome,
                        modifier = Modifier.testTag("nav_home_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Home,
                            contentDescription = stringResource(R.string.cd_home),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(if (isCompact) 20.dp else 22.dp)
                        )
                    }
                }
            }
        }
    }
}
