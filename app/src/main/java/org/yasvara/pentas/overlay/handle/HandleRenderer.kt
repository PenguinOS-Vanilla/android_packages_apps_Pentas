/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.handle

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.R
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.num

private val ContrastRimDark = Color(0x6B06080E)
private val ContrastRimSoft = Color(0x5206080E)
private val SpecularStrong = Color(0xEBFFFFFF)
private val SpecularMid = Color(0x47FFFFFF)
private val SpecularSoft = Color(0x9EFFFFFF)
private val SpecularSubtle = Color(0x70FFFFFF)
private val SpecularHairline = Color(0xBDFFFFFF)
private val GlassCoreTop = Color(0x52121622)
private val GlassCoreMid = Color(0x3B1C2232)
private val GlassCoreBottom = Color(0x520F131D)
private val GlassSheenTop = Color(0x6EFFFFFF)
private val GlassSheenUpperMid = Color(0x28FFFFFF)
private val GlassSheenLowerMid = Color(0x14FFFFFF)
private val GlassSheenBottom = Color(0x4AFFFFFF)
private val RogRed = Color(0xFFFF1E42)
private val HeatHigh = Color(0xFFEF4444)
private val HeatMid = Color(0xFFF59E0B)
private val HeatLow = Color(0xFF22C55E)
private val HudScrim = Color(0xDE0A0C14)
private val HudScrimDeep = Color(0xE60A0C14)
private val RingCoreScrim = Color(0x73080A10)
private val BatteryTrackFill = Color(0x4D0B0E16)
private val BatteryTrackSheen = Color(0x26FFFFFF)

/** Optional live telemetry fed into telemetry-aware pill styles (FPS Badge, Thermal Pulse, Battery Arc, Mini Island). */
@Immutable
data class HandleTelemetry(
    val fps: Int = 120,
    val tempC: Float = 38f,
    val batteryPct: Int = 80,
)

private fun buildEdgeTabPath(width: Float, height: Float, radius: Float, onLeft: Boolean): Path =
    Path().apply {
        val innerR = CornerRadius(radius, radius)
        val flatR = CornerRadius.Zero
        addRoundRect(
            RoundRect(
                left = 0f,
                top = 0f,
                right = width,
                bottom = height,
                topLeftCornerRadius = if (onLeft) flatR else innerR,
                topRightCornerRadius = if (onLeft) innerR else flatR,
                bottomRightCornerRadius = if (onLeft) innerR else flatR,
                bottomLeftCornerRadius = if (onLeft) flatR else innerR,
            ),
        )
    }

/**
 * Pure visual composable for all 20 edge-handle styles.
 * Used identically by [org.yasvara.pentas.overlay.Sidebar] and the Settings Studio Live Preview.
 *
 * All idle/active alpha, pulse, and press transitions are read strictly inside [graphicsLayer]
 * and all vector geometry/brushes/strokes are cached in [Modifier.drawWithCache] for zero-allocation
 * 120 Hz rendering without measure or layout passes during gameplay.
 */
@Composable
fun HandleVisual(
    style: HandleStyle,
    onLeft: Boolean,
    isIdle: Boolean,
    pressed: Boolean,
    floating: Boolean,
    config: HandleConfig,
    telemetry: HandleTelemetry = HandleTelemetry(),
    previewMode: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val alphaState = animateFloatAsState(
        targetValue = when {
            floating || pressed -> 1f
            style == HandleStyle.GESTURE_ONLY -> if (previewMode) 0.55f else 0.02f
            isIdle -> config.idleAlpha
            else -> config.activeAlpha
        },
        label = "hAlpha",
    )
    val scaleState = animateFloatAsState(
        targetValue = (if (floating) 1.08f else if (pressed) 1.04f else 1f) * config.scale,
        animationSpec = Kit.fast(),
        label = "hScale",
    )
    val pressScaleXState = animateFloatAsState(
        targetValue = if (!floating && pressed) 1.14f else 1f,
        animationSpec = Kit.fast(),
        label = "hPressX",
    )

    // Floating reposition mode uses a clear 3-dot M3 Expressive drag capsule across all styles.
    if (floating) {
        val bg = cs.primaryContainer
        val border = cs.primary
        val dotColor = cs.onPrimaryContainer
        Box(
            Modifier
                .size(18.dp, 56.dp)
                .graphicsLayer {
                    alpha = alphaState.value
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                }
                .drawWithCache {
                    val radius = size.minDimension * 0.5f
                    val corner = CornerRadius(radius, radius)
                    val outerW = 1.dp.toPx()
                    val outerInset = outerW * 0.5f
                    val outerTL = Offset(outerInset, outerInset)
                    val outerSz = Size(size.width - outerW, size.height - outerW)
                    val outerR = (radius - outerInset).coerceAtLeast(0f)
                    val outerCorner = CornerRadius(outerR, outerR)
                    val outerStroke = Stroke(outerW)

                    val borderW = 1.5.dp.toPx()
                    val borderInset = borderW * 0.5f
                    val borderTL = Offset(borderInset, borderInset)
                    val borderSz = Size(size.width - borderW, size.height - borderW)
                    val borderR = (radius - borderInset).coerceAtLeast(0f)
                    val borderCorner = CornerRadius(borderR, borderR)
                    val borderStroke = Stroke(borderW)

                    val specStroke = Stroke(0.75.dp.toPx())
                    val specBrush = Brush.verticalGradient(
                        listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                    )
                    val dotRadius = 2.dp.toPx()
                    val dotStep = 8.dp.toPx()
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val dotTop = Offset(cx, cy - dotStep)
                    val dotMid = Offset(cx, cy)
                    val dotBot = Offset(cx, cy + dotStep)

                    onDrawBehind {
                        drawRoundRect(bg, cornerRadius = corner)
                        drawRoundRect(
                            color = ContrastRimDark,
                            topLeft = outerTL,
                            size = outerSz,
                            cornerRadius = outerCorner,
                            style = outerStroke,
                        )
                        drawRoundRect(
                            color = border,
                            topLeft = borderTL,
                            size = borderSz,
                            cornerRadius = borderCorner,
                            style = borderStroke,
                        )
                        drawRoundRect(
                            brush = specBrush,
                            topLeft = borderTL,
                            size = borderSz,
                            cornerRadius = borderCorner,
                            style = specStroke,
                        )
                        drawCircle(dotColor, radius = dotRadius, center = dotTop)
                        drawCircle(dotColor, radius = dotRadius, center = dotMid)
                        drawCircle(dotColor, radius = dotRadius, center = dotBot)
                    }
                },
        )
        return
    }

    val edgePad = if (previewMode) 0.dp else config.edgeMarginDp.dp
    val baseMod = Modifier
        .padding(horizontal = edgePad)
        .graphicsLayer {
            alpha = alphaState.value
            val s = scaleState.value
            scaleX = s * pressScaleXState.value
            scaleY = s
        }
    val uniformMod = Modifier
        .padding(horizontal = edgePad)
        .graphicsLayer {
            alpha = alphaState.value
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }

    when (style) {
        HandleStyle.CLASSIC -> {
            val fill = cs.primary
            Box(
                baseMod
                    .size(5.dp, 48.dp)
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val rimW = 0.85.dp.toPx()
                        val rimInset = rimW * 0.5f
                        val rimTL = Offset(rimInset, rimInset)
                        val rimSz = Size(size.width - rimW, size.height - rimW)
                        val rimR = (r - rimInset).coerceAtLeast(0f)
                        val rimCorner = CornerRadius(rimR, rimR)
                        val darkStroke = Stroke(rimW)
                        val specW = 0.75.dp.toPx()
                        val specInset = rimW + specW * 0.5f
                        val specTL = Offset(specInset, specInset)
                        val specSz = Size(
                            (size.width - specInset * 2f).coerceAtLeast(0f),
                            (size.height - specInset * 2f).coerceAtLeast(0f),
                        )
                        val specR = (r - specInset).coerceAtLeast(0f)
                        val specCorner = CornerRadius(specR, specR)
                        val specStroke = Stroke(specW)
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, SpecularMid, SpecularSoft),
                        )
                        onDrawBehind {
                            drawRoundRect(fill, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = rimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = darkStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = specTL,
                                size = specSz,
                                cornerRadius = specCorner,
                                style = specStroke,
                            )
                        }
                    },
            )
        }

        HandleStyle.CHEVRON -> {
            val bg = cs.surfaceContainerHigh.copy(alpha = 0.92f)
            val accent = cs.primary
            val accentBorder = accent.copy(alpha = 0.78f)
            Box(
                baseMod
                    .size(16.dp, 44.dp)
                    .drawWithCache {
                        val path = buildEdgeTabPath(size.width, size.height, 14.dp.toPx(), onLeft)
                        val darkStroke = Stroke(1.25.dp.toPx())
                        val borderStroke = Stroke(1.dp.toPx())
                        val specStroke = Stroke(0.7.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        onDrawBehind {
                            drawPath(path, ContrastRimDark, style = darkStroke)
                            drawPath(path, bg)
                            drawPath(path, accentBorder, style = borderStroke)
                            drawPath(path, specBrush, style = specStroke)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Glyph(
                    if (onLeft) R.drawable.sym_chevron_right else R.drawable.sym_chevron_left,
                    tint = accent,
                    size = 13.dp,
                )
            }
        }

        HandleStyle.NEON_STRIP -> {
            val primary = cs.primary
            val glowEnabled = config.glowEnabled
            Box(
                baseMod
                    .size(4.5.dp, 56.dp)
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val bodyBrush = if (glowEnabled) {
                            Brush.verticalGradient(
                                listOf(
                                    primary.copy(alpha = 0.30f),
                                    primary,
                                    Color.White,
                                    primary,
                                    primary.copy(alpha = 0.30f),
                                ),
                            )
                        } else {
                            Brush.verticalGradient(listOf(primary, primary))
                        }
                        val outerW = 0.9.dp.toPx()
                        val outerInset = outerW * 0.5f
                        val outerTL = Offset(outerInset, outerInset)
                        val outerSz = Size(size.width - outerW, size.height - outerW)
                        val outerR = (r - outerInset).coerceAtLeast(0f)
                        val outerCorner = CornerRadius(outerR, outerR)
                        val outerStroke = Stroke(outerW)

                        val coreX = size.width * 0.5f
                        val corePad = r + 3.dp.toPx()
                        val coreStart = Offset(coreX, corePad)
                        val coreEnd = Offset(coreX, (size.height - corePad).coerceAtLeast(corePad))
                        val coreW = 0.9.dp.toPx()
                        val coreBrush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, SpecularHairline, Color.Transparent),
                            startY = coreStart.y,
                            endY = coreEnd.y,
                        )
                        onDrawBehind {
                            drawRoundRect(bodyBrush, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = outerTL,
                                size = outerSz,
                                cornerRadius = outerCorner,
                                style = outerStroke,
                            )
                            drawLine(
                                brush = coreBrush,
                                start = coreStart,
                                end = coreEnd,
                                strokeWidth = coreW,
                                cap = StrokeCap.Round,
                            )
                        }
                    },
            )
        }

        HandleStyle.FLOATING_ORB -> {
            val bg = cs.surfaceContainerHigh.copy(alpha = 0.92f)
            val accent = cs.primary
            Box(
                uniformMod
                    .size(28.dp)
                    .drawWithCache {
                        val radius = size.minDimension * 0.5f
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val darkW = 1.dp.toPx()
                        val borderW = 1.5.dp.toPx()
                        val specW = 0.75.dp.toPx()
                        val darkStroke = Stroke(darkW)
                        val borderStroke = Stroke(borderW)
                        val specStroke = Stroke(specW)
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        val borderRadius = (radius - borderW * 0.5f).coerceAtLeast(0f)
                        val specRadius = (radius - borderW - specW * 0.5f).coerceAtLeast(0f)
                        onDrawBehind {
                            drawCircle(ContrastRimDark, radius = radius, center = center, style = darkStroke)
                            drawCircle(bg, radius = radius, center = center)
                            drawCircle(accent, radius = borderRadius, center = center, style = borderStroke)
                            drawCircle(specBrush, radius = specRadius, center = center, style = specStroke)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Glyph(R.drawable.sym_videogame_asset, tint = accent, size = 14.dp)
            }
        }

        HandleStyle.NOTCH_WING -> {
            val primary = cs.primary
            val container = cs.primaryContainer
            Box(
                baseMod
                    .size(11.dp, 54.dp)
                    .drawWithCache {
                        val path = buildEdgeTabPath(size.width, size.height, 18.dp.toPx(), onLeft)
                        val bodyBrush = Brush.verticalGradient(listOf(primary, container))
                        val darkStroke = Stroke(1.1.dp.toPx())
                        val specStroke = Stroke(0.85.dp.toPx())
                        val specBrush = Brush.linearGradient(
                            colors = listOf(SpecularSoft, SpecularMid, SpecularSubtle),
                            start = if (onLeft) Offset(size.width, 0f) else Offset(0f, 0f),
                            end = if (onLeft) Offset(0f, size.height) else Offset(size.width, size.height),
                        )
                        onDrawBehind {
                            drawPath(path, ContrastRimDark, style = darkStroke)
                            drawPath(path, bodyBrush)
                            drawPath(path, specBrush, style = specStroke)
                        }
                    },
            )
        }

        HandleStyle.FPS_BADGE -> {
            val accent = cs.primary
            val fpsTextStyle = remember { num(10.sp, 700) }
            Box(
                baseMod
                    .drawWithCache {
                        val r = 10.dp.toPx()
                        val corner = CornerRadius(r, r)
                        val outerW = 1.dp.toPx()
                        val borderW = 1.dp.toPx()
                        val borderInset = borderW * 0.5f
                        val borderTL = Offset(borderInset, borderInset)
                        val borderSz = Size(size.width - borderW, size.height - borderW)
                        val borderR = (r - borderInset).coerceAtLeast(0f)
                        val borderCorner = CornerRadius(borderR, borderR)
                        val outerStroke = Stroke(outerW)
                        val borderStroke = Stroke(borderW)
                        val specStroke = Stroke(0.7.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, Color.Transparent),
                        )
                        onDrawBehind {
                            drawRoundRect(ContrastRimDark, cornerRadius = corner, style = outerStroke)
                            drawRoundRect(HudScrim, cornerRadius = corner)
                            drawRoundRect(
                                color = accent,
                                topLeft = borderTL,
                                size = borderSz,
                                cornerRadius = borderCorner,
                                style = borderStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = borderTL,
                                size = borderSz,
                                cornerRadius = borderCorner,
                                style = specStroke,
                            )
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${telemetry.fps}",
                    style = fpsTextStyle,
                    color = accent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        HandleStyle.TRIPLE_DOT -> {
            val bg = cs.surfaceContainerHigh.copy(alpha = 0.88f)
            val outline = cs.outlineVariant
            val dotColor = cs.primary
            Box(
                baseMod
                    .size(11.dp, 32.dp)
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val darkStroke = Stroke(1.dp.toPx())
                        val rimW = 0.75.dp.toPx()
                        val rimInset = rimW * 0.5f
                        val rimTL = Offset(rimInset, rimInset)
                        val rimSz = Size(size.width - rimW, size.height - rimW)
                        val rimR = (r - rimInset).coerceAtLeast(0f)
                        val rimCorner = CornerRadius(rimR, rimR)
                        val rimStroke = Stroke(rimW)
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        val dotRadius = 2.dp.toPx()
                        val dotStep = 8.dp.toPx()
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val dTop = Offset(cx, cy - dotStep)
                        val dMid = Offset(cx, cy)
                        val dBot = Offset(cx, cy + dotStep)
                        onDrawBehind {
                            drawRoundRect(ContrastRimDark, cornerRadius = corner, style = darkStroke)
                            drawRoundRect(bg, cornerRadius = corner)
                            drawRoundRect(
                                color = outline,
                                topLeft = rimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = rimStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = rimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = rimStroke,
                            )
                            drawCircle(dotColor, radius = dotRadius, center = dTop)
                            drawCircle(dotColor, radius = dotRadius, center = dMid)
                            drawCircle(dotColor, radius = dotRadius, center = dBot)
                        }
                    },
            )
        }

        HandleStyle.ROG_BLADE -> {
            val primary = cs.primary
            Box(
                baseMod
                    .size(10.dp, 54.dp)
                    .drawWithCache {
                        val bladePath = Path().apply {
                            if (onLeft) {
                                moveTo(0f, 0f)
                                lineTo(size.width, size.height * 0.16f)
                                lineTo(size.width, size.height * 0.84f)
                                lineTo(0f, size.height)
                            } else {
                                moveTo(size.width, 0f)
                                lineTo(0f, size.height * 0.16f)
                                lineTo(0f, size.height * 0.84f)
                                lineTo(size.width, size.height)
                            }
                            close()
                        }
                        val edgeX = if (onLeft) size.width - 0.9.dp.toPx() else 0.9.dp.toPx()
                        val specStart = Offset(edgeX, size.height * 0.18f)
                        val specEnd = Offset(edgeX, size.height * 0.82f)
                        val bodyBrush = Brush.verticalGradient(listOf(RogRed, primary))
                        val darkStroke = Stroke(1.2.dp.toPx(), join = StrokeJoin.Miter)
                        val specW = 0.85.dp.toPx()
                        val specBrush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, SpecularHairline, SpecularMid, Color.Transparent),
                            startY = specStart.y,
                            endY = specEnd.y,
                        )
                        onDrawBehind {
                            drawPath(bladePath, ContrastRimDark, style = darkStroke)
                            drawPath(bladePath, bodyBrush)
                            drawLine(
                                brush = specBrush,
                                start = specStart,
                                end = specEnd,
                                strokeWidth = specW,
                                cap = StrokeCap.Round,
                            )
                        }
                    },
            )
        }

        HandleStyle.HYPER_GLASS -> {
            Box(
                baseMod
                    .size(6.dp, 54.dp)
                    .drawWithCache {
                        val pillRadius = size.minDimension * 0.5f
                        val corner = CornerRadius(pillRadius, pillRadius)

                        val outerW = 1.dp.toPx()
                        val outerInset = outerW * 0.5f
                        val outerTL = Offset(outerInset, outerInset)
                        val outerSz = Size(size.width - outerW, size.height - outerW)
                        val outerR = (pillRadius - outerInset).coerceAtLeast(0f)
                        val outerCorner = CornerRadius(outerR, outerR)
                        val outerStroke = Stroke(outerW)

                        val specW = 0.85.dp.toPx()
                        val specInset = outerW + specW * 0.5f
                        val specTL = Offset(specInset, specInset)
                        val specSz = Size(
                            (size.width - specInset * 2f).coerceAtLeast(0f),
                            (size.height - specInset * 2f).coerceAtLeast(0f),
                        )
                        val specR = (pillRadius - specInset).coerceAtLeast(0f)
                        val specCorner = CornerRadius(specR, specR)
                        val specStroke = Stroke(specW)

                        val coreBrush = Brush.verticalGradient(
                            listOf(GlassCoreTop, GlassCoreMid, GlassCoreBottom),
                        )
                        val sheenBrush = Brush.verticalGradient(
                            listOf(GlassSheenTop, GlassSheenUpperMid, GlassSheenLowerMid, GlassSheenBottom),
                        )
                        val rimBrush = Brush.linearGradient(
                            colors = listOf(SpecularStrong, SpecularMid, SpecularSoft),
                            start = if (onLeft) Offset(size.width, 0f) else Offset(0f, 0f),
                            end = if (onLeft) Offset(0f, size.height) else Offset(size.width, size.height),
                        )

                        val glintX = if (onLeft) {
                            size.width - specInset - 0.55.dp.toPx()
                        } else {
                            specInset + 0.55.dp.toPx()
                        }
                        val glintPadY = pillRadius + 2.dp.toPx()
                        val glintStart = Offset(glintX, glintPadY)
                        val glintEnd = Offset(glintX, (size.height - glintPadY).coerceAtLeast(glintPadY))
                        val glintW = 0.75.dp.toPx()
                        val glintBrush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, SpecularHairline, SpecularMid, Color.Transparent),
                            startY = glintStart.y,
                            endY = glintEnd.y,
                        )

                        onDrawBehind {
                            drawRoundRect(coreBrush, cornerRadius = corner)
                            drawRoundRect(sheenBrush, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = outerTL,
                                size = outerSz,
                                cornerRadius = outerCorner,
                                style = outerStroke,
                            )
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = specTL,
                                size = specSz,
                                cornerRadius = specCorner,
                                style = specStroke,
                            )
                            drawLine(
                                brush = glintBrush,
                                start = glintStart,
                                end = glintEnd,
                                strokeWidth = glintW,
                                cap = StrokeCap.Round,
                            )
                        }
                    },
            )
        }

        HandleStyle.LIQUID_DROP -> {
            val fill = cs.primary
            val dotColor = cs.onPrimary
            Box(
                baseMod
                    .size(16.dp, 38.dp)
                    .drawWithCache {
                        val path = buildEdgeTabPath(size.width, size.height, 24.dp.toPx(), onLeft)
                        val darkStroke = Stroke(1.1.dp.toPx())
                        val specStroke = Stroke(0.8.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSoft, Color.Transparent, SpecularMid),
                        )
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val dotRadius = 2.5.dp.toPx()
                        onDrawBehind {
                            drawPath(path, ContrastRimDark, style = darkStroke)
                            drawPath(path, fill)
                            drawPath(path, specBrush, style = specStroke)
                            drawCircle(dotColor, radius = dotRadius, center = center)
                        }
                    },
            )
        }

        HandleStyle.THERMAL_PULSE -> {
            val pulseState: State<Float>? = if (config.glowEnabled) {
                rememberInfiniteTransition(label = "thermPulse").animateFloat(
                    initialValue = 0.65f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
                    label = "pulseVal",
                )
            } else {
                null
            }
            val heatColor = when {
                telemetry.tempC >= 42f -> HeatHigh
                telemetry.tempC >= 38f -> HeatMid
                else -> HeatLow
            }
            Box(
                Modifier
                    .padding(horizontal = edgePad)
                    .size(6.dp, 48.dp)
                    .graphicsLayer {
                        val pulseMul = pulseState?.value ?: 1f
                        alpha = alphaState.value * pulseMul
                        val s = scaleState.value
                        scaleX = s * pressScaleXState.value
                        scaleY = s
                    }
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val rimW = 0.9.dp.toPx()
                        val rimInset = rimW * 0.5f
                        val rimTL = Offset(rimInset, rimInset)
                        val rimSz = Size(size.width - rimW, size.height - rimW)
                        val rimR = (r - rimInset).coerceAtLeast(0f)
                        val rimCorner = CornerRadius(rimR, rimR)
                        val darkStroke = Stroke(rimW)
                        val specW = 0.75.dp.toPx()
                        val specInset = rimW + specW * 0.5f
                        val specTL = Offset(specInset, specInset)
                        val specSz = Size(
                            (size.width - specInset * 2f).coerceAtLeast(0f),
                            (size.height - specInset * 2f).coerceAtLeast(0f),
                        )
                        val specR = (r - specInset).coerceAtLeast(0f)
                        val specCorner = CornerRadius(specR, specR)
                        val specStroke = Stroke(specW)
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, SpecularMid, SpecularSoft),
                        )
                        onDrawBehind {
                            drawRoundRect(heatColor, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = rimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = darkStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = specTL,
                                size = specSz,
                                cornerRadius = specCorner,
                                style = specStroke,
                            )
                        }
                    },
            )
        }

        HandleStyle.DUAL_SPLIT -> {
            val topColor = cs.primary
            val bottomColor = cs.tertiary
            Box(
                baseMod
                    .size(6.dp, 47.dp)
                    .drawWithCache {
                        val gap = 3.dp.toPx()
                        val segH = ((size.height - gap) * 0.5f).coerceAtLeast(0f)
                        val segSz = Size(size.width, segH)
                        val r = size.width * 0.5f
                        val corner = CornerRadius(r, r)
                        val topTL = Offset.Zero
                        val botTL = Offset(0f, segH + gap)
                        val rimW = 0.85.dp.toPx()
                        val rimInset = rimW * 0.5f
                        val rimSz = Size(size.width - rimW, (segH - rimW).coerceAtLeast(0f))
                        val rimR = (r - rimInset).coerceAtLeast(0f)
                        val rimCorner = CornerRadius(rimR, rimR)
                        val topRimTL = Offset(rimInset, rimInset)
                        val botRimTL = Offset(rimInset, segH + gap + rimInset)
                        val darkStroke = Stroke(rimW)
                        val specStroke = Stroke(0.7.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        onDrawBehind {
                            drawRoundRect(topColor, topLeft = topTL, size = segSz, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = topRimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = darkStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = topRimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = specStroke,
                            )
                            drawRoundRect(bottomColor, topLeft = botTL, size = segSz, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = botRimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = darkStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = botRimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = specStroke,
                            )
                        }
                    },
            )
        }

        HandleStyle.HEX_TRIGGER -> {
            val bg = cs.surfaceContainerHigh
            val accent = cs.primary
            Box(
                baseMod
                    .size(15.dp, 42.dp)
                    .drawWithCache {
                        val hexPath = Path().apply {
                            if (onLeft) {
                                moveTo(size.width * 0.25f, 0f)
                                lineTo(size.width, size.height * 0.16f)
                                lineTo(size.width, size.height * 0.84f)
                                lineTo(size.width * 0.25f, size.height)
                                lineTo(0f, size.height * 0.78f)
                                lineTo(0f, size.height * 0.22f)
                            } else {
                                moveTo(size.width * 0.75f, 0f)
                                lineTo(0f, size.height * 0.16f)
                                lineTo(0f, size.height * 0.84f)
                                lineTo(size.width * 0.75f, size.height)
                                lineTo(size.width, size.height * 0.78f)
                                lineTo(size.width, size.height * 0.22f)
                            }
                            close()
                        }
                        val darkStroke = Stroke(2.2.dp.toPx(), join = StrokeJoin.Round)
                        val borderStroke = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
                        val specStroke = Stroke(0.7.dp.toPx(), join = StrokeJoin.Round)
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        val barW = 3.5.dp.toPx()
                        val barH = 14.dp.toPx()
                        val barTL = Offset((size.width - barW) * 0.5f, (size.height - barH) * 0.5f)
                        val barSz = Size(barW, barH)
                        val barCorner = CornerRadius(barW * 0.5f, barW * 0.5f)
                        onDrawBehind {
                            drawPath(hexPath, ContrastRimDark, style = darkStroke)
                            drawPath(hexPath, bg)
                            drawPath(hexPath, accent, style = borderStroke)
                            drawPath(hexPath, specBrush, style = specStroke)
                            drawRoundRect(accent, topLeft = barTL, size = barSz, cornerRadius = barCorner)
                        }
                    },
            )
        }

        HandleStyle.STEALTH_LINE -> {
            Box(
                baseMod
                    .size(3.dp, 44.dp)
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val outerStroke = Stroke(0.9.dp.toPx())
                        val coreBrush = Brush.verticalGradient(
                            listOf(
                                Color(0x66FFFFFF),
                                Color(0xD9FFFFFF),
                                Color(0x66FFFFFF),
                            ),
                        )
                        onDrawBehind {
                            drawRoundRect(ContrastRimSoft, cornerRadius = corner, style = outerStroke)
                            drawRoundRect(coreBrush, cornerRadius = corner)
                        }
                    },
            )
        }

        HandleStyle.CYBER_BRACKET -> {
            val accent = cs.primary
            Box(
                baseMod
                    .size(12.dp, 46.dp)
                    .drawWithCache {
                        val strokePx = 2.2.dp.toPx()
                        val edgeX = if (onLeft) size.width - strokePx else strokePx
                        val tipX = if (onLeft) strokePx else size.width - strokePx
                        val path = Path().apply {
                            moveTo(tipX, strokePx)
                            lineTo(edgeX, strokePx)
                            lineTo(edgeX, size.height - strokePx)
                            lineTo(tipX, size.height - strokePx)
                        }
                        val backingStroke = Stroke(
                            width = strokePx + 1.4.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                        val primaryStroke = Stroke(
                            width = strokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                        val specStroke = Stroke(
                            width = 0.7.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        onDrawBehind {
                            drawPath(path, ContrastRimDark, style = backingStroke)
                            drawPath(path, accent, style = primaryStroke)
                            drawPath(path, specBrush, style = specStroke)
                        }
                    },
            )
        }

        HandleStyle.RING_HALO -> {
            val accent = cs.primary
            Box(
                uniformMod
                    .size(24.dp)
                    .drawWithCache {
                        val radius = size.minDimension * 0.5f
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val ringW = 2.5.dp.toPx()
                        val ringRadius = (radius - ringW * 0.5f).coerceAtLeast(0f)
                        val darkStroke = Stroke(1.dp.toPx())
                        val ringStroke = Stroke(ringW)
                        val specStroke = Stroke(0.75.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSoft, Color.Transparent, SpecularMid),
                        )
                        onDrawBehind {
                            drawCircle(ContrastRimDark, radius = radius, center = center, style = darkStroke)
                            drawCircle(RingCoreScrim, radius = radius, center = center)
                            drawCircle(accent, radius = ringRadius, center = center, style = ringStroke)
                            drawCircle(specBrush, radius = ringRadius, center = center, style = specStroke)
                        }
                    },
            )
        }

        HandleStyle.BATTERY_ARC -> {
            val fillFrac = (telemetry.batteryPct / 100f).coerceIn(0.05f, 1f)
            val battColor = when {
                telemetry.batteryPct <= 20 -> HeatHigh
                telemetry.batteryPct <= 45 -> HeatMid
                else -> HeatLow
            }
            Box(
                baseMod
                    .size(8.dp, 50.dp)
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val outerW = 0.9.dp.toPx()
                        val outerInset = outerW * 0.5f
                        val outerTL = Offset(outerInset, outerInset)
                        val outerSz = Size(size.width - outerW, size.height - outerW)
                        val outerR = (r - outerInset).coerceAtLeast(0f)
                        val outerCorner = CornerRadius(outerR, outerR)
                        val darkStroke = Stroke(outerW)
                        val specStroke = Stroke(0.7.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, SpecularMid, SpecularSoft),
                        )

                        val pad = 1.5.dp.toPx()
                        val innerW = (size.width - pad * 2f).coerceAtLeast(0f)
                        val maxFillH = (size.height - pad * 2f).coerceAtLeast(0f)
                        val fillH = (maxFillH * fillFrac).coerceAtLeast(innerW.coerceAtMost(maxFillH))
                        val fillTL = Offset(pad, size.height - pad - fillH)
                        val fillSz = Size(innerW, fillH)
                        val fillR = innerW * 0.5f
                        val fillCorner = CornerRadius(fillR, fillR)

                        onDrawBehind {
                            drawRoundRect(BatteryTrackFill, cornerRadius = corner)
                            drawRoundRect(BatteryTrackSheen, cornerRadius = corner)
                            drawRoundRect(
                                color = ContrastRimDark,
                                topLeft = outerTL,
                                size = outerSz,
                                cornerRadius = outerCorner,
                                style = darkStroke,
                            )
                            drawRoundRect(
                                brush = specBrush,
                                topLeft = outerTL,
                                size = outerSz,
                                cornerRadius = outerCorner,
                                style = specStroke,
                            )
                            drawRoundRect(
                                color = battColor,
                                topLeft = fillTL,
                                size = fillSz,
                                cornerRadius = fillCorner,
                            )
                        }
                    },
            )
        }

        HandleStyle.MINI_ISLAND -> {
            val dotColor = if (telemetry.tempC >= 42f) HeatHigh else cs.primary
            val islandTextStyle = remember { num(9.5.sp, 700) }
            Row(
                baseMod
                    .drawWithCache {
                        val r = size.minDimension * 0.5f
                        val corner = CornerRadius(r, r)
                        val outerStroke = Stroke(1.dp.toPx())
                        val rimW = 0.85.dp.toPx()
                        val rimInset = rimW * 0.5f
                        val rimTL = Offset(rimInset, rimInset)
                        val rimSz = Size(size.width - rimW, size.height - rimW)
                        val rimR = (r - rimInset).coerceAtLeast(0f)
                        val rimCorner = CornerRadius(rimR, rimR)
                        val rimStroke = Stroke(rimW)
                        val rimBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color(0x2EFFFFFF), SpecularMid),
                        )
                        onDrawBehind {
                            drawRoundRect(ContrastRimDark, cornerRadius = corner, style = outerStroke)
                            drawRoundRect(HudScrimDeep, cornerRadius = corner)
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = rimTL,
                                size = rimSz,
                                cornerRadius = rimCorner,
                                style = rimStroke,
                            )
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .drawWithCache {
                            val r = size.minDimension * 0.5f
                            val c = Offset(r, r)
                            onDrawBehind { drawCircle(dotColor, radius = r, center = c) }
                        },
                )
                Text(
                    text = "${telemetry.fps}",
                    style = islandTextStyle,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        HandleStyle.SWIPE_RIBBON -> {
            val bg = cs.primaryContainer
            val accent = cs.primary
            Box(
                baseMod
                    .size(14.dp, 42.dp)
                    .drawWithCache {
                        val path = buildEdgeTabPath(size.width, size.height, 14.dp.toPx(), onLeft)
                        val darkStroke = Stroke(1.2.dp.toPx())
                        val borderStroke = Stroke(1.dp.toPx())
                        val specStroke = Stroke(0.7.dp.toPx())
                        val specBrush = Brush.verticalGradient(
                            listOf(SpecularSubtle, Color.Transparent, SpecularMid),
                        )
                        val barW = 2.5.dp.toPx()
                        val barH = 18.dp.toPx()
                        val barTL = Offset((size.width - barW) * 0.5f, (size.height - barH) * 0.5f)
                        val barSz = Size(barW, barH)
                        val barCorner = CornerRadius(barW * 0.5f, barW * 0.5f)
                        onDrawBehind {
                            drawPath(path, ContrastRimDark, style = darkStroke)
                            drawPath(path, bg)
                            drawPath(path, accent, style = borderStroke)
                            drawPath(path, specBrush, style = specStroke)
                            drawRoundRect(accent, topLeft = barTL, size = barSz, cornerRadius = barCorner)
                        }
                    },
            )
        }

        HandleStyle.GESTURE_ONLY -> {
            val outline = cs.outline
            Box(
                baseMod
                    .size(10.dp, 54.dp)
                    .drawWithCache {
                        if (!previewMode) {
                            onDrawBehind {}
                        } else {
                            val r = 8.dp.toPx()
                            val strokeW = 1.dp.toPx()
                            val inset = strokeW * 0.5f
                            val tl = Offset(inset, inset)
                            val sz = Size(size.width - strokeW, size.height - strokeW)
                            val corner = CornerRadius((r - inset).coerceAtLeast(0f), (r - inset).coerceAtLeast(0f))
                            val stroke = Stroke(strokeW)
                            onDrawBehind {
                                drawRoundRect(
                                    color = outline,
                                    topLeft = tl,
                                    size = sz,
                                    cornerRadius = corner,
                                    style = stroke,
                                )
                            }
                        }
                    },
            )
        }
    }
}
