/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui.monitor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import org.yasvara.pentas.ui.kit.num

/**
 * Reusable zero-jank live telemetry line graph.
 *
 * Uses [Modifier.drawWithCache] to cache [Stroke], [PathEffect], and the vertical gradient [Brush]
 * across frames, reuses pre-allocated [Path] instances, and pre-measures guide labels via
 * [rememberTextMeasurer] so `onDrawBehind` performs zero heap allocations.
 */
@Composable
fun TelemetryGraph(
    values: List<Float>,
    top: Float,
    guides: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    avgColor: Color = MaterialTheme.colorScheme.tertiary,
    gridColor: Color = MaterialTheme.colorScheme.outlineVariant,
    showAverage: Boolean = true,
    fillTopAlpha: Float = 0.24f,
    formatGuide: (Float) -> String = { "${it.roundToInt()}" },
) {
    val cs = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val safeTop = top.coerceAtLeast(1f)
    val labelStyle = remember(cs.onSurfaceVariant) {
        num(9.5.sp, 500).copy(color = cs.onSurfaceVariant)
    }
    val marks = remember(guides, safeTop, labelStyle) {
        guides.filter { it > 0f && it < safeTop }.map { g ->
            g to measurer.measure(formatGuide(g), labelStyle)
        }
    }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val avg = remember(values, showAverage) {
        if (showAverage && values.size >= 2) values.average().toFloat() else 0f
    }

    Box(
        modifier
            .fillMaxWidth()
            .drawWithCache {
                val gridStrokePx = 1.dp.toPx()
                val avgStrokePx = 1.5.dp.toPx()
                val padPx = 4.dp.toPx()
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                val lineStroke = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val fillBrush = Brush.verticalGradient(
                    colors = listOf(
                        lineColor.copy(alpha = fillTopAlpha),
                        lineColor.copy(alpha = 0.0f),
                    ),
                    startY = 0f,
                    endY = size.height.coerceAtLeast(1f),
                )
                val labelW = marks.maxOfOrNull { it.second.size.width + padPx } ?: 0f
                val plotW = (size.width - labelW).coerceAtLeast(1f)
                val plotH = size.height.coerceAtLeast(1f)

                onDrawBehind {
                    fun yOf(v: Float): Float {
                        val clamped = (v / safeTop).coerceIn(0f, 1f)
                        return plotH - clamped * plotH
                    }

                    marks.forEach { (g, layout) ->
                        val gy = yOf(g)
                        drawLine(gridColor, Offset(0f, gy), Offset(plotW, gy), gridStrokePx)
                        drawText(
                            layout,
                            topLeft = Offset(
                                x = size.width - layout.size.width,
                                y = (gy - layout.size.height / 2f).coerceIn(0f, (plotH - layout.size.height).coerceAtLeast(0f)),
                            ),
                        )
                    }

                    if (values.size < 2) return@onDrawBehind

                    val dx = plotW / (values.size - 1)
                    linePath.reset()
                    fillPath.reset()

                    val firstY = yOf(values[0])
                    linePath.moveTo(0f, firstY)
                    fillPath.moveTo(0f, plotH)
                    fillPath.lineTo(0f, firstY)

                    for (i in 1 until values.size) {
                        val x = i * dx
                        val y = yOf(values[i])
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }

                    fillPath.lineTo(plotW, plotH)
                    fillPath.close()

                    drawPath(fillPath, brush = fillBrush)
                    if (showAverage) {
                        val ay = yOf(avg)
                        drawLine(avgColor, Offset(0f, ay), Offset(plotW, ay), avgStrokePx, pathEffect = dashEffect)
                    }
                    drawPath(linePath, color = lineColor, style = lineStroke)
                }
            },
    )
}
