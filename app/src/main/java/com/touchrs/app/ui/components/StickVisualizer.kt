package com.touchrs.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.touchrs.app.input.StickOutput
import java.util.Locale

@Composable
fun StickVisualizer(
    stick: StickOutput,
    modifier: Modifier = Modifier,
    size: Dp = 128.dp,
    showReadout: Boolean = true,
) {
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val crossColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val vectorColor = MaterialTheme.colorScheme.primary
    val dotColor = if (stick.isZero) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = (minOf(this.size.width, this.size.height) / 2f) - 6.dp.toPx()

            drawCircle(color = bgColor, radius = radius, center = center)
            drawCircle(
                color = ringColor,
                radius = radius,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = crossColor,
                radius = radius * 0.5f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawLine(
                color = crossColor,
                start = Offset(center.x - radius, center.y),
                end = Offset(center.x + radius, center.y),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = crossColor,
                start = Offset(center.x, center.y - radius),
                end = Offset(center.x, center.y + radius),
                strokeWidth = 1.dp.toPx(),
            )

            val tip = Offset(
                x = center.x + stick.rx.coerceIn(-1f, 1f) * radius,
                y = center.y + stick.ry.coerceIn(-1f, 1f) * radius,
            )
            if (!stick.isZero) {
                drawLine(
                    color = vectorColor.copy(alpha = 0.75f),
                    start = center,
                    end = tip,
                    strokeWidth = 3.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                color = dotColor,
                radius = 8.dp.toPx(),
                center = tip,
            )
        }

        if (showReadout) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = String.format(Locale.US, "RX: %+.2f", stick.rx),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = String.format(Locale.US, "RY: %+.2f", stick.ry),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = String.format(Locale.US, "速度: %.0f dp/s", stick.velocityDpPerSec),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
