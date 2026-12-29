package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.menu.ResolvedMenuAction
import com.example.ui.theme.GrowzerThemeTokens
import kotlinx.coroutines.launch

/**
 * Signature Growzer Floating Bottom Action Panel:
 * - 3 swipeable pages
 * - 5 columns × 2 rows (10 actions per page)
 * - Icon above compact label
 * - Interactive page indicator dots
 * - Rounded elevated dark surface floating above the webpage viewport
 * - Tap outside to dismiss
 */
@Composable
fun FloatingActionMenuOverlay(
    visible: Boolean,
    pages: List<List<ResolvedMenuAction>>,
    currentPage: Int,
    isPrivate: Boolean,
    onPageChange: (Int) -> Unit,
    onActionClick: (ResolvedMenuAction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val pageLabels = listOf("Basic Browsing", "Webpage Tools", "Advanced Tools")
    val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, 2), pageCount = { 3 })

    LaunchedEffect(pagerState.currentPage) {
        onPageChange(pagerState.currentPage)
    }

    LaunchedEffect(currentPage) {
        if (pagerState.currentPage != currentPage && currentPage in 0..2) {
            pagerState.animateScrollToPage(currentPage)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Dim scrim to tap outside and dismiss
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMedium))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
                    .testTag("floating_menu_scrim")
            )
        }

        // Floating panel anchored above bottom bar
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                initialOffsetY = { it / 2 },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(),
            exit = slideOutVertically(
                targetOffsetY = { it / 2 },
                animationSpec = spring(stiffness = Spring.StiffnessMedium)
            ) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 68.dp)
        ) {
            val panelBg = if (isPrivate) colors.incognitoSurface else colors.surface
            val panelBorder = if (isPrivate) colors.incognitoBorder else colors.border
            val accent = if (isPrivate) colors.incognitoAccent else colors.accent

            Surface(
                color = panelBg.copy(alpha = 0.97f),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, panelBorder),
                tonalElevation = 10.dp,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { /* absorb inner clicks */ }
                    .testTag("floating_action_menu_panel")
            ) {
                Column(
                    modifier = Modifier.padding(top = 12.dp, bottom = 14.dp)
                ) {
                    // Subtle handle + active page title
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GrowzerLogoMark(size = 16.dp, primaryColor = accent)
                            Text(
                                text = pageLabels.getOrElse(pagerState.currentPage) { "Actions" },
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary
                            )
                        }
                        Text(
                            text = "${pagerState.currentPage + 1} / 3",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // 3 Swipeable Pages of 5 Columns × 2 Rows
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("floating_menu_pager")
                    ) { pageIdx ->
                        val items = pages.getOrElse(pageIdx) { emptyList() }.take(10)
                        val row1 = items.take(5)
                        val row2 = items.drop(5).take(5)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MenuGridRow(
                                items = row1,
                                accent = accent,
                                onActionClick = onActionClick
                            )
                            MenuGridRow(
                                items = row2,
                                accent = accent,
                                onActionClick = onActionClick
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Interactive Page Indicator Dots
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) { idx ->
                            val isSelected = pagerState.currentPage == idx
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(idx) }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("menu_page_dot_$idx")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(
                                            width = if (isSelected) 20.dp else 6.dp,
                                            height = 6.dp
                                        )
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) accent else colors.border
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuGridRow(
    items: List<ResolvedMenuAction>,
    accent: Color,
    onActionClick: (ResolvedMenuAction) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        for (col in 0 until 5) {
            val item = items.getOrNull(col)
            if (item != null) {
                MenuActionTile(
                    action = item,
                    accent = accent,
                    onClick = { onActionClick(item) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MenuActionTile(
    action: ResolvedMenuAction,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GrowzerThemeTokens.colors
    val iconContainerBg = when {
        action.isActive -> accent.copy(alpha = 0.20f)
        else -> colors.surfaceSecondary.copy(alpha = 0.72f)
    }
    val iconTint = when {
        action.isActive -> accent
        else -> colors.textPrimary
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 2.dp)
            .alpha(if (action.isEnabled) 1f else 0.42f)
            .testTag("menu_action_${action.definition.id}")
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Surface(
                color = iconContainerBg,
                shape = RoundedCornerShape(14.dp),
                border = if (action.isActive) BorderStroke(1.dp, accent.copy(alpha = 0.6f)) else null,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = action.definition.icon,
                        contentDescription = action.definition.displayName,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            if (!action.badgeText.isNullOrBlank()) {
                Surface(
                    color = accent,
                    shape = CircleShape,
                    modifier = Modifier.padding(top = 0.dp, end = 0.dp)
                ) {
                    Text(
                        text = action.badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color(0xFF09100A),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        Text(
            text = action.definition.displayName,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                lineHeight = 12.sp,
                fontWeight = if (action.isActive) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (action.isActive) accent else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
