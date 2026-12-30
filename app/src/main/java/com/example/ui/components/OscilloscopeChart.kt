package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LabOutline
import com.example.ui.theme.LabVoid
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.TextMuted

@Composable
fun OscilloscopeChart(
    samples: List<Float>,
    lineColor: Color,
    title: String,
    readoutText: String,
    minLabel: String,
    maxLabel: String,
    valueMin: Float = 0f,
    valueMax: Float = 1f,
    thresholdNormalized: Float? = null,
    height: Dp = 176.dp,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LabVoid)
            .border(1.dp, LabOutline, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = readoutText,
                style = MaterialTheme.typography.labelMedium,
                color = lineColor
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val gridColor = LabOutline.copy(alpha = 0.55f)

                // Horizontal grid lines (4 divisions)
                for (i in 0..4) {
                    val y = h * (i / 4f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f
                    )
                }
                // Vertical grid lines (6 divisions)
                for (i in 0..6) {
                    val x = w * (i / 6f)
                    drawLine(
                        color = gridColor.copy(alpha = 0.35f),
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1f
                    )
                }

                // Optional rule threshold line
                if (thresholdNormalized != null) {
                    val ty = h - (thresholdNormalized.coerceIn(0f, 1f) * h)
                    drawLine(
                        color = SignalCoral.copy(alpha = 0.85f),
                        start = Offset(0f, ty),
                        end = Offset(w, ty),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    )
                }

                if (samples.size < 2) return@Canvas

                val range = (valueMax - valueMin).coerceAtLeast(0.001f)
                val stepX = w / (samples.size - 1).coerceAtLeast(1)

                val linePath = Path()
                val fillPath = Path()

                var lastX = 0f
                var lastY = h / 2f

                samples.forEachIndexed { idx, value ->
                    val norm = ((value - valueMin) / range).coerceIn(0f, 1f)
                    val x = idx * stepX
                    val y = h - (norm * (h - 10f)) - 5f
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        val midX = (lastX + x) * 0.5f
                        linePath.cubicTo(midX, lastY, midX, y, x, y)
                        fillPath.cubicTo(midX, lastY, midX, y, x, y)
                    }
                    lastX = x
                    lastY = y
                }

                fillPath.lineTo(lastX, h)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lineColor.copy(alpha = 0.28f),
                            lineColor.copy(alpha = 0.02f)
                        )
                    )
                )

                // Soft glow under primary trace
                drawPath(
                    path = linePath,
                    color = lineColor.copy(alpha = 0.22f),
                    style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Active head marker
                drawCircle(
                    color = lineColor.copy(alpha = 0.3f),
                    radius = 10f,
                    center = Offset(lastX, lastY)
                )
                drawCircle(
                    color = Color.White,
                    radius = 4.2f,
                    center = Offset(lastX, lastY)
                )
            }

            if (samples.size < 2) {
                Text(
                    text = "Waiting for real sensor data…",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // Scale labels
            Text(
                text = maxLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                modifier = Modifier.align(Alignment.TopStart).padding(2.dp)
            )
            Text(
                text = minLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                modifier = Modifier.align(Alignment.BottomStart).padding(2.dp)
            )
        }
    }
}

@Composable
fun MiniSparkline(
    samples: List<Float>,
    color: Color,
    valueMin: Float = 0f,
    valueMax: Float = 1f,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (samples.size < 2) return@Canvas
        val w = size.width
        val h = size.height
        val range = (valueMax - valueMin).coerceAtLeast(0.001f)
        val stepX = w / (samples.size - 1).coerceAtLeast(1)
        val path = Path()
        samples.forEachIndexed { i, v ->
            val norm = ((v - valueMin) / range).coerceIn(0f, 1f)
            val x = i * stepX
            val y = h - norm * h
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
