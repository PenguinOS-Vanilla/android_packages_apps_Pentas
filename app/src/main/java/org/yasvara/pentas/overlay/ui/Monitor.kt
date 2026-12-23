/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.monitor.Widget
import org.yasvara.pentas.overlay.ui.monitor.MonitorDetailContent
import org.yasvara.pentas.overlay.ui.monitor.MonitorMetric
import org.yasvara.pentas.overlay.ui.monitor.MonitorTabsRow
import org.yasvara.pentas.overlay.ui.monitor.MonitorTilesSection
import org.yasvara.pentas.overlay.ui.monitor.rememberMonitorSlotState
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.Slider
import org.yasvara.pentas.ui.kit.Toggle
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num

/**
 * The game home's customizable live telemetry monitor.
 *
 * Uses a 2-layer M3 Expressive Focal-Origin GPU choreography (100% `graphicsLayer`, zero
 * `SharedTransitionLayout`, zero lookahead):
 * 1. Top strip morphs cleanly between the 4 customizable live tiles and the connected tab bar.
 * 2. Expanding a tile scales its Detail Card out from the tapped tile's horizontal focal origin
 *    (`pivotX = (slotIndex + 0.5f) / 4f`, `pivotY = 0f`), and switching tabs while expanded slides
 *    directionally with subtle GPU scale + fade.
 */
@Composable
fun Monitor(modifier: Modifier, controls: @Composable ColumnScope.() -> Unit) {
    val o = LocalOverlay.current
    val slotState = rememberMonitorSlotState()
    val slots = slotState.slots
    val legacyOpen by o.state.metric

    var openMetric by remember {
        mutableStateOf(legacyOpen?.let { MonitorMetric.fromLegacyMetric(it) })
    }
    var lastOpenMetric by remember {
        mutableStateOf(openMetric ?: slots.first())
    }
    var focalSlotIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(legacyOpen) {
        if (legacyOpen != null) {
            val mapped = MonitorMetric.fromLegacyMetric(legacyOpen!!)
            openMetric = mapped
            lastOpenMetric = mapped
            val idx = slotState.currentSlots.indexOf(mapped)
            if (idx >= 0) focalSlotIndex = idx
        }
    }

    LaunchedEffect(slots, openMetric) {
        o.bus.setIoConsumerActive(MonitorMetric.IO in slots || openMetric == MonitorMetric.IO)
    }
    DisposableEffect(o.bus) {
        onDispose { o.bus.setIoConsumerActive(false) }
    }

    fun toggleMetric(slotIndex: Int, metric: MonitorMetric) {
        focalSlotIndex = slotIndex.coerceIn(0, MonitorMetric.SLOT_COUNT - 1)
        val next = if (openMetric == metric) null else metric
        openMetric = next
        if (next != null) {
            lastOpenMetric = next
        }
        o.state.metric.value = next?.toLegacyMetric()
    }

    val isExpanded = openMetric != null

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Kit.Gap)) {
        // Layer 1: Top strip (Tiles ↔ Compact Tabs) — fast GPU fade + subtle scale.
        AnimatedContent(
            targetState = isExpanded,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(initialScale = 0.96f, animationSpec = tween(160))) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.97f, animationSpec = tween(110)))
            },
            label = "monitorTopStrip",
        ) { expanded ->
            if (!expanded) {
                MonitorTilesSection(
                    slotState = slotState,
                    onOpenMetric = { idx, metric -> toggleMetric(idx, metric) },
                )
            } else {
                MonitorTabsRow(
                    slots = slots,
                    open = lastOpenMetric,
                    onSelect = { idx, metric -> toggleMetric(idx, metric) },
                )
            }
        }

        // Layer 2: Body (Controls ↔ Focal-Origin Detail Card) — pure graphicsLayer scale/fade.
        val focalOrigin = TransformOrigin(
            pivotFractionX = (focalSlotIndex.coerceIn(0, MonitorMetric.SLOT_COUNT - 1) + 0.5f) / MonitorMetric.SLOT_COUNT.toFloat(),
            pivotFractionY = 0f,
        )
        AnimatedContent(
            targetState = isExpanded,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val transition = if (targetState) {
                    (scaleIn(
                        initialScale = 0.86f,
                        transformOrigin = focalOrigin,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
                    ) + fadeIn(tween(150))) togetherWith
                        (fadeOut(tween(110)) + scaleOut(targetScale = 0.96f, animationSpec = tween(110)))
                } else {
                    (fadeIn(tween(150)) + scaleIn(
                        initialScale = 0.96f,
                        animationSpec = spring(dampingRatio = 0.84f, stiffness = 500f),
                    )) togetherWith
                        (scaleOut(
                            targetScale = 0.88f,
                            transformOrigin = focalOrigin,
                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 560f),
                        ) + fadeOut(tween(110)))
                }
                transition using SizeTransform(clip = false)
            },
            label = "monitorBody",
        ) { expanded ->
            if (!expanded) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(Kit.Gap),
                    content = controls,
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(Kit.Card))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    // Directional tab switch while expanded: slide + subtle scale + fade.
                    AnimatedContent(
                        targetState = lastOpenMetric,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            val fromIdx = slotState.currentSlots.indexOf(initialState)
                            val toIdx = slotState.currentSlots.indexOf(targetState)
                            val dir = if (toIdx >= fromIdx) 1 else -1
                            (slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 520f)) { dir * it / 8 } +
                                scaleIn(
                                    initialScale = 0.96f,
                                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
                                ) +
                                fadeIn(tween(140))) togetherWith
                                (slideOutHorizontally(spring(dampingRatio = 0.86f, stiffness = 560f)) { -dir * it / 8 } +
                                    scaleOut(targetScale = 0.96f, animationSpec = tween(110)) +
                                    fadeOut(tween(100)))
                        },
                        label = "monitorDetailTab",
                    ) { metric ->
                        MonitorDetailContent(metric)
                    }
                }
            }
        }
    }
}

// ── widgets ───────────────────────────────────────────────────────────────

/** Settings for the native Rust HUD widgets; open widgets can be dragged meanwhile. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetsPage() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val set = o.widgets.settings
    SubPage("On-screen widgets", trailing = {
        Text("${set.count} on", style = label(11.sp), color = cs.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
    }) {
        Widget.entries.forEachIndexed { i, w ->
            val enabled = set.enabled(w)
            val subtitle = when (w) {
                Widget.CLASSIC -> "Rings + per-cluster micro table"
                Widget.MINI -> "Top bar · dynamic stacked icons"
                Widget.PROCESSES -> "Compact CPU bars · tap header to cycle"
                Widget.TEMP -> "CPU · GPU · Battery thermal pill"
                Widget.NETWORK -> "Live graph + kernel RTT"
            }
            Block(shape = Kit.connected(i, Widget.entries.size), padding = 10.dp) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(w.label, style = label(13.sp, 600), color = cs.onSurface)
                        Text(subtitle, style = label(10.sp), color = cs.onSurfaceVariant)
                    }
                    if (enabled && w != Widget.MINI) {
                        val isMini = set.isCollapsed(w)
                        Text(
                            if (isMini) "Pill" else "Full",
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(if (isMini) cs.secondaryContainer else cs.surfaceContainerHigh)
                                .clickable {
                                    haptics.play(HapticToken.ChipSelect)
                                    set.toggleCollapsed(w)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            style = label(10.5.sp, 600),
                            color = if (isMini) cs.onSecondaryContainer else cs.onSurfaceVariant,
                        )
                    }
                    Toggle(enabled, { set.setEnabled(w, it) })
                }
                if (w.fields.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        w.fields.forEach { f ->
                            val on = set.shows(w, f)
                            Text(
                                f.label,
                                Modifier.clip(RoundedCornerShape(if (on) 10.dp else 6.dp))
                                    .background(if (on) cs.secondaryContainer else cs.surfaceContainerHigh)
                                    .clickable {
                                        haptics.play(if (!on) HapticToken.SwitchOn else HapticToken.SwitchOff)
                                        set.setShows(w, f, !on)
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                style = label(10.5.sp, if (on) 600 else 500),
                                color = if (on) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (w == Widget.MINI) {
                    Segmented(
                        listOf("Top Left" to 1, "Top Center" to 0, "Top Right" to 2),
                        set.miniAnchor.takeIf { it in 0..2 } ?: 0,
                        { set.miniAnchor = it },
                        height = 26.dp,
                    )
                }
            }
        }
        Block(padding = 10.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Opacity", style = label(12.sp), color = cs.onSurface)
                Slider(set.opacity, { set.opacity = it }, Modifier.weight(1f), range = 0.3f..1f)
                Text("${(set.opacity * 100).toInt()}%", style = num(12.sp, 600), color = cs.onSurface)
            }
            SettingRow("Lock position") {
                Toggle(set.lockPosition, { set.lockPosition = it })
            }
            SettingRow("Show widgets in capture") {
                Toggle(set.showInCapture, { set.showInCapture = it })
            }
        }
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Glyph(R.drawable.sym_drag_pan, cs.onSurfaceVariant, 14.dp)
            Text("Drag anytime · double-tap or tap pill to minimize/expand", style = label(10.5.sp), color = cs.onSurfaceVariant)
        }
    }
}
