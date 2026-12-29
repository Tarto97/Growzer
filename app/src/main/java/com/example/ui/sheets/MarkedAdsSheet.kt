package com.example.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.MarkedAdEntity
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Separate management screen for user-marked advertisements.
 * Does NOT silently block or delete webpage content — only tracks user markings
 * and displays subtle visual indicators on webpages when enabled.
 */
@Composable
fun MarkedAdsSheet(
    markedAds: List<MarkedAdEntity>,
    onOpenUrl: (String) -> Unit,
    onRemove: (Long) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    GrowzerOverlayScreen(
        title = "Marked Advertisements",
        subtitle = "${markedAds.size} marked · separate from ad blocker rules",
        onClose = onClose,
        headerActions = {
            if (markedAds.isNotEmpty()) {
                IconButton(onClick = onClearAll) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = "Clear all marked advertisements",
                        tint = colors.danger
                    )
                }
            }
        }
    ) {
        Surface(
            color = colors.warning.copy(alpha = 0.12f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = "Marked links and domains are highlighted with a subtle dashed amber border when visited. Growzer does not automatically block or remove them unless you add a separate rule in Content Block Rules.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.warning,
                modifier = Modifier.padding(12.dp)
            )
        }

        if (markedAds.isEmpty()) {
            GrowzerEmptyState(
                icon = Icons.Outlined.Flag,
                title = "No Marked Advertisements",
                description = "Long-press any link on a webpage and choose 'Mark as Advertisement' to track it here."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(markedAds, key = { it.id }) { ad ->
                    GrowzerCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUrl(ad.url) }
                                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        color = colors.warning.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = ad.elementType,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = colors.warning,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = ad.domain.ifBlank { ad.url },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (ad.label.isNotBlank()) {
                                    Text(
                                        text = ad.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${ad.url} · ${dateFmt.format(Date(ad.markedAt))}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onOpenUrl(ad.url) }) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = "Open URL", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(2.dp))
                            IconButton(onClick = { onRemove(ad.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Remove marking", tint = colors.danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
