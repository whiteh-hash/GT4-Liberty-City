package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.model.FrameSample
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyRed
import com.example.ui.theme.LibertyTextMuted

/**
 * Real-time FPS / Frametime chart plotting actual Choreographer frame callbacks.
 * Draws 60 FPS target line (amber) and 45 FPS sustained minimum floor (muted red).
 */
@Composable
fun FrametimeChart(
    samples: List<FrameSample>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(LibertyObsidian.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
            .border(1.dp, LibertyBorderSubtle, RoundedCornerShape(4.dp))
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "FPS EN TIEMPO REAL (CHOREOGRAPHER)",
                style = MaterialTheme.typography.labelMedium,
                color = LibertyAmber,
            )
            Text(
                text = "${samples.size} muestras",
                style = MaterialTheme.typography.labelSmall,
                color = LibertyTextMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val maxFps = maxOf(75f, samples.maxOfOrNull { it.fps } ?: 60f)
                val minFps = 0f
                val w = size.width
                val h = size.height
                val leftPad = 32.dp.toPx()
                val chartW = (w - leftPad).coerceAtLeast(1f)

                fun yForFps(fps: Float): Float {
                    val norm = ((fps - minFps) / (maxFps - minFps)).coerceIn(0f, 1f)
                    return h - (norm * h)
                }

                // Grid lines at 30, 45, 60 FPS
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                listOf(30f to LibertyBorderSubtle, 45f to LibertyRed.copy(alpha = 0.65f), 60f to LibertyAmber.copy(alpha = 0.85f))
                    .forEach { (fpsRef, lineColor) ->
                        val y = yForFps(fpsRef)
                        drawLine(
                            color = lineColor,
                            start = Offset(leftPad, y),
                            end = Offset(w, y),
                            strokeWidth = if (fpsRef == 60f) 2f else 1.2f,
                            pathEffect = if (fpsRef == 45f) dash else null,
                        )
                    }

                // Baseline
                drawLine(
                    color = LibertyBorderSubtle,
                    start = Offset(leftPad, h),
                    end = Offset(w, h),
                    strokeWidth = 1f,
                )

                if (samples.size >= 2) {
                    val stepX = chartW / (samples.size - 1).coerceAtLeast(1)
                    val linePath = Path()
                    val fillPath = Path()
                    samples.forEachIndexed { idx, sample ->
                        val x = leftPad + idx * stepX
                        val y = yForFps(sample.fps)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        if (idx == samples.lastIndex) {
                            fillPath.lineTo(x, h)
                            fillPath.close()
                        }
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(LibertyAmber.copy(alpha = 0.30f), Color.Transparent),
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = LibertyAmber,
                        style = Stroke(width = 2.6f),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .height(120.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("60", style = MaterialTheme.typography.labelSmall, color = LibertyAmber)
                Text("45", style = MaterialTheme.typography.labelSmall, color = LibertyRed)
                Text("30", style = MaterialTheme.typography.labelSmall, color = LibertyTextMuted)
            }
        }
    }
}
