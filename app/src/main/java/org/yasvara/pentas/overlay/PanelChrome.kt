/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay

import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.yasvara.pentas.overlay.ui.Panel
import org.yasvara.pentas.overlay.ui.Rail
import org.yasvara.pentas.ui.tuning.TunerPreviewCard
import org.yasvara.pentas.ui.tuning.TunerPreviewController

/** Crisp M3 Expressive spatial spring for panel entrance. */
internal val PanelOpenSpring = spring<Float>(dampingRatio = 0.82f, stiffness = 480f)

/** Critically damped snappy spring for panel dismissal. */
internal val PanelCloseSpring = spring<Float>(dampingRatio = 1f, stiffness = 1600f)

private const val CLOSED_SCALE = 0.96f
private const val SCALE_RANGE = 1f - CLOSED_SCALE
private val SCRIM_BASE_COLOR = Color(0xB3000000)

/**
 * Renders the sidebar panel chrome: GPU-only slide + subtle scale (`0.96f -> 1f`) in
 * [graphicsLayer], zero-recomposition [drawBehind] backdrop scrim, outside-tap dismissal,
 * and optional portrait [TunerPreviewCard].
 */
@Composable
internal fun PanelChrome(
    isBottomCockpit: Boolean,
    isLand: Boolean,
    onLeft: Boolean,
    compactForEdit: Boolean,
    panelHeight: Dp,
    slideProgress: () -> Float,
    showPortraitTunerPreview: Boolean,
    tunerPreview: TunerPreviewController,
    onOutsideTap: () -> Unit,
    content: @Composable () -> Unit,
) {
    val containerMod = (if (isBottomCockpit) {
        Modifier
    } else {
        Modifier
            .padding(horizontal = 8.dp)
            .height(panelHeight)
    })
        .graphicsLayer {
            val progress = slideProgress()
            val scale = 1f - progress * SCALE_RANGE
            scaleX = scale
            scaleY = scale
            alpha = (1f - progress).coerceIn(0f, 1f)
            if (isBottomCockpit && isLand) {
                translationY = progress * 64.dp.toPx()
                transformOrigin = TransformOrigin(0.5f, 1f)
            } else {
                translationX = progress * 120.dp.toPx() * if (onLeft) -1 else 1
                transformOrigin = TransformOrigin(if (onLeft) 0f else 1f, 0.5f)
            }
        }
        .pointerInput(Unit) { detectTapGestures { } }

    val align = when {
        isBottomCockpit && isLand -> Alignment.BottomCenter
        onLeft -> Alignment.CenterStart
        else -> Alignment.CenterEnd
    }
    val rootMod = if (compactForEdit) {
        Modifier
    } else {
        Modifier
            .fillMaxSize()
            .panelScrim(
                isBottomCockpit = isBottomCockpit,
                isLand = isLand,
                onLeft = onLeft,
                slideProgress = slideProgress,
            )
            .pointerInput(Unit) {
                detectTapGestures { onOutsideTap() }
            }
    }

    // Keep content() at a single call site so toggling compactForEdit never disposes
    // SubPage scroll state or retriggers child composition effects.
    Box(rootMod) {
        Box(if (compactForEdit) containerMod else Modifier.align(align).then(containerMod)) {
            content()
        }
        if (!compactForEdit && showPortraitTunerPreview) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                TunerPreviewCard(tunerPreview, Modifier.width(320.dp))
            }
        }
    }
}

/** Shared Pentas sub-pages layout (Tuner, Widgets, Battery, Wi-Fi, BT, Record, Edit, Apps). */
@Composable
internal fun PanelSubpageContent(
    mode: Int,
    onLeft: Boolean,
    isLand: Boolean,
    page: Page,
    tunerPreview: TunerPreviewController,
    onClose: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onLeft) {
            Rail(onClose)
            Panel(mode)
            if (isLand && page == Page.TUNER) {
                TunerPreviewCard(tunerPreview, Modifier.width(308.dp))
            }
        } else {
            if (isLand && page == Page.TUNER) {
                TunerPreviewCard(tunerPreview, Modifier.width(308.dp))
            }
            Panel(mode)
            Rail(onClose)
        }
    }
}

/** Zero-recomposition directional gradient scrim driven in the draw phase. */
private fun Modifier.panelScrim(
    isBottomCockpit: Boolean,
    isLand: Boolean,
    onLeft: Boolean,
    slideProgress: () -> Float,
): Modifier {
    if (!isBottomCockpit) return this
    return drawBehind {
        val scrimAlpha = (1f - slideProgress()).coerceIn(0f, 1f)
        if (scrimAlpha <= 0.001f) return@drawBehind
        val dark = SCRIM_BASE_COLOR.copy(alpha = 0.70f * scrimAlpha)
        val clear = Color.Transparent
        val brush = when {
            isLand -> Brush.verticalGradient(
                0f to clear,
                0.42f to clear,
                0.78f to dark,
                1f to dark,
            )
            onLeft -> Brush.horizontalGradient(
                0f to dark,
                0.36f to dark,
                0.78f to clear,
                1f to clear,
            )
            else -> Brush.horizontalGradient(
                0f to clear,
                0.22f to clear,
                0.64f to dark,
                1f to dark,
            )
        }
        drawRect(brush)
    }
}
