package com.example.netskan.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

@Composable
fun RadarSweep(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar")
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "angle"
    )

    val color = MaterialTheme.colorScheme.primary

    Canvas(modifier = modifier) {
        val centerOffset = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f

        // Draw concentric circles
        drawCircle(color, radius = radius * 0.33f, style = Stroke(1.dp.toPx()), alpha = 0.25f)
        drawCircle(color, radius = radius * 0.66f, style = Stroke(1.dp.toPx()), alpha = 0.18f)
        drawCircle(color, radius = radius, style = Stroke(1.dp.toPx()), alpha = 0.12f)

        // Rotate canvas so the sweep gradient rotates seamlessly with the radar beam
        rotate(degrees = angle, pivot = centerOffset) {
            drawArc(
                brush = Brush.sweepGradient(
                    0f to Color.Transparent,
                    0.75f to Color.Transparent,
                    0.92f to color.copy(alpha = 0.25f),
                    1f to color.copy(alpha = 0.65f),
                    center = centerOffset
                ),
                startAngle = 270f,
                sweepAngle = 90f,
                useCenter = true
            )
            drawLine(
                color = color.copy(alpha = 0.85f),
                start = centerOffset,
                end = Offset(centerOffset.x + radius, centerOffset.y),
                strokeWidth = 1.5.dp.toPx()
            )
        }
    }
}
