package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GrowzerThemeTokens

/**
 * Clean organic Growzer emblem: twin-leaf sprout cradling inside a subtle compass arc.
 */
@Composable
fun GrowzerLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    primaryColor: Color = GrowzerThemeTokens.colors.accent,
    secondaryColor: Color = GrowzerThemeTokens.colors.accentSecondary
) {
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "Growzer emblem" }
    ) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.085f

        // Outer compass arc (open at bottom-left/top-right subtly)
        drawArc(
            color = secondaryColor,
            startAngle = -55f,
            sweepAngle = 210f,
            useCenter = false,
            topLeft = Offset(stroke, stroke),
            size = Size(w - stroke * 2f, h - stroke * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )

        // Left organic leaf
        val leftLeaf = Path().apply {
            moveTo(w * 0.48f, h * 0.80f)
            cubicTo(w * 0.22f, h * 0.66f, w * 0.16f, h * 0.34f, w * 0.46f, h * 0.22f)
            cubicTo(w * 0.48f, h * 0.48f, w * 0.50f, h * 0.64f, w * 0.48f, h * 0.80f)
            close()
        }
        drawPath(path = leftLeaf, color = primaryColor)

        // Right sprout leaf
        val rightLeaf = Path().apply {
            moveTo(w * 0.52f, h * 0.72f)
            cubicTo(w * 0.52f, h * 0.48f, w * 0.68f, h * 0.34f, w * 0.82f, h * 0.34f)
            cubicTo(w * 0.80f, h * 0.56f, w * 0.66f, h * 0.69f, w * 0.52f, h * 0.72f)
            close()
        }
        drawPath(path = rightLeaf, color = secondaryColor)
    }
}
