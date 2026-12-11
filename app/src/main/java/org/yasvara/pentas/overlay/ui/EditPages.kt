/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import org.yasvara.pentas.R
import org.yasvara.pentas.data.model.AppRef
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.dock.openInWindow
import org.yasvara.pentas.overlay.dock.screenBoundsOf
import org.yasvara.pentas.overlay.handle.HandleStyle
import org.yasvara.pentas.overlay.handle.HandleVisual
import org.yasvara.pentas.overlay.handle.rememberHandleConfig
import org.yasvara.pentas.overlay.tiles.TileAction
import org.yasvara.pentas.overlay.tiles.TileRegistry
import org.yasvara.pentas.overlay.tiles.tilePainter
import org.yasvara.pentas.overlay.ui.monitor.MonitorMetric
import org.yasvara.pentas.overlay.ui.monitor.MonitorSlotState
import org.yasvara.pentas.overlay.ui.monitor.rememberMonitorSlotState
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.PageHeader
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.Slider
import org.yasvara.pentas.ui.kit.SwitchRow
import org.yasvara.pentas.ui.kit.floatingReorderItem
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.rememberLinearReorderState
import org.yasvara.pentas.ui.kit.segmentShape
import org.yasvara.pentas.ui.theme.ColorSource
import org.yasvara.pentas.ui.theme.PentasColorResolver
import org.yasvara.pentas.ui.theme.SurfaceMode
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class EditTab(val title: String) {
    TILES("Tiles"), THEME("Theme"), COLOR("Color"),
}

/** Tiles, theme, and color, pinned in the panel. The palette popover never mounted on this page. */
@Composable
fun EditPage() {
    val o = LocalOverlay.current
    val haptics = LocalPentasHaptics.current
    val monitorSlots = rememberMonitorSlotState()
    var tab by remember { mutableStateOf(EditTab.TILES) }

    Column(
        Modifier.fillMaxSize().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(Kit.Gap),
    ) {
        PageHeader(
            title = "Edit",
            onBack = { o.state.home() },
            back = R.drawable.sym_arrow_back,
            trailing = {
                RoundButton(R.drawable.sym_restart_alt, "Reset", onClick = {
                    haptics.play(HapticToken.WarningAlert)
                    when (tab) {
                        EditTab.TILES -> {
                            monitorSlots.reset()
                            o.tiles.reset()
                        }
                        EditTab.THEME -> {
                            o.settings.themeId = "yasvara"
                            o.settings.handleStyle = HandleStyle.CLASSIC.id
                        }
                        EditTab.COLOR -> {
                            o.settings.colorSource = ColorSource.MONET.key
                            o.settings.surfaceMode = SurfaceMode.AMOLED.key
                            o.settings.panelAlpha = 95
                            o.settings.enableWindowBlur = false
                        }
                    }
                })
            },
        )
        Segmented(
            options = EditTab.entries.map { it.title to it },
            selected = tab,
            onSelect = { tab = it },
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Kit.Gap),
        ) {
            when (tab) {
                EditTab.TILES -> EditTilesTab(monitorSlots)
                EditTab.THEME -> EditThemeTab()
                EditTab.COLOR -> EditColorTab()
            }
        }
    }
}

/** One horizontal toggle row, so a sideways drag matches the home bar. Tools are tap-to-remove. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTilesTab(monitorSlots: MonitorSlotState) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val reg = o.tiles
    val toggleTiles = reg.toggles
    val toolTiles = reg.tools
    val toggleIds = toggleTiles.map { it.id }
    val toolIds = toolTiles.map { it.id }
    var addToToggles by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var selectedMetricSlot by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { o.state.keyboard.value = false } }

    val metricSlots = monitorSlots.slots
    val metricIds = remember(metricSlots) { metricSlots.map { it.id } }
    val metricReorder = rememberLinearReorderState(horizontal = true, gap = 4.dp)
    val metricShape = remember { RoundedCornerShape(12.dp) }

    Section("Telemetry · ${metricSlots.size}/${MonitorMetric.SLOT_COUNT} · Hold & drag or tap to swap")
    Row(
        Modifier.fillMaxWidth().height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        metricSlots.forEachIndexed { i, metric ->
            key(metric.id) {
                val floating = metricReorder.draggingId == metric.id && metricReorder.lifted
                val selected = i == selectedMetricSlot
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .floatingReorderItem(
                            state = metricReorder,
                            id = metric.id,
                            ids = metricIds,
                            shape = metricShape,
                            onSwap = { from, to ->
                                monitorSlots.swap(from, to)
                                if (selectedMetricSlot == from) selectedMetricSlot = to
                                else if (selectedMetricSlot == to) selectedMetricSlot = from
                            },
                            onCommit = { monitorSlots.commit() },
                        )
                        .clip(metricShape)
                        .background(if (selected) cs.primaryContainer else cs.secondaryContainer)
                        .then(
                            if (floating || selected) Modifier.border(1.5.dp, cs.primary, metricShape) else Modifier
                        )
                        .clickable {
                            haptics.play(HapticToken.ChipSelect)
                            selectedMetricSlot = i
                        },
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(
                        metric.iconRes,
                        if (selected) cs.onPrimaryContainer else cs.onSecondaryContainer,
                        14.dp,
                    )
                    Text(
                        metric.shortLabel,
                        style = label(11.sp, 600),
                        color = if (selected) cs.onPrimaryContainer else cs.onSecondaryContainer,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Only pantaud can read storage throughput.
        MonitorMetric.entries.filter { it != MonitorMetric.IO || o.bus.isNativeDaemonInstalled }.forEach { candidate ->
            val pinnedIdx = metricSlots.indexOf(candidate)
            val isCurrent = pinnedIdx == selectedMetricSlot
            val isPinnedElsewhere = pinnedIdx >= 0 && !isCurrent
            val bg = when {
                isCurrent -> cs.primary
                isPinnedElsewhere -> cs.secondaryContainer
                else -> cs.surfaceContainerHigh
            }
            val fg = when {
                isCurrent -> cs.onPrimary
                isPinnedElsewhere -> cs.onSecondaryContainer
                else -> cs.onSurfaceVariant
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .clickable {
                        haptics.play(HapticToken.ChipSelect)
                        monitorSlots.assignSlot(selectedMetricSlot, candidate)
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Glyph(candidate.iconRes, fg, 13.dp)
                Text(
                    if (isPinnedElsewhere) "${candidate.shortLabel} #${pinnedIdx + 1}" else candidate.shortLabel,
                    style = label(11.sp, if (isCurrent) 600 else 500),
                    color = fg,
                )
            }
        }
    }

    Section("Quick toggles · ${toggleTiles.size}/${TileRegistry.TOGGLE_SLOTS} · Hold and drag")
    val toggleReorder = rememberLinearReorderState(horizontal = true, gap = 3.dp)
    Row(
        Modifier.fillMaxWidth().height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        toggleTiles.forEachIndexed { i, t ->
            key(t.id) {
                val shape = segmentShape(i, toggleTiles.size.coerceAtLeast(1), false, 18.dp)
                val floating = toggleReorder.draggingId == t.id && toggleReorder.lifted
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .floatingReorderItem(
                            state = toggleReorder,
                            id = t.id,
                            ids = toggleIds,
                            shape = shape,
                            onSwap = { from, to -> reg.moveToggle(from, to) },
                            onCommit = { reg.persistOrder() },
                        )
                        .clip(shape)
                        .background(cs.secondaryContainer)
                        .then(if (floating) Modifier.border(1.5.dp, cs.primary, shape) else Modifier)
                        .clickable {
                            haptics.play(HapticToken.WarningAlert)
                            reg.setToggles(toggleIds - t.id)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(tilePainter(t), t.label, Modifier.size(18.dp), tint = cs.onSecondaryContainer)
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(2.dp).size(12.dp)
                            .clip(CircleShape).background(cs.surfaceContainerHighest.copy(alpha = 0.85f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(R.drawable.sym_close, cs.onSurfaceVariant, 8.dp)
                    }
                }
            }
        }
        repeat((TileRegistry.TOGGLE_SLOTS - toggleTiles.size).coerceAtLeast(0)) {
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(R.drawable.sym_add, cs.outline, 14.dp)
            }
        }
    }

    Section("Tools · ${toolTiles.size} · Tap to remove")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        toolTiles.forEach { t ->
            key(t.id) {
                Row(
                    Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(cs.secondaryContainer)
                        .clickable {
                            haptics.play(HapticToken.WarningAlert)
                            reg.setTools(toolIds - t.id)
                        }
                        .padding(start = 10.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(tilePainter(t), null, Modifier.size(15.dp), tint = cs.onSecondaryContainer)
                    Text(t.label, style = label(11.sp, 550), maxLines = 1, color = cs.onSecondaryContainer)
                    Glyph(R.drawable.sym_close, cs.onSecondaryContainer.copy(alpha = 0.65f), 12.dp)
                }
            }
        }
    }

    val free = reg.pool.filter { tile ->
        tile.id !in toggleIds && tile.id !in toolIds &&
            (search.isBlank() || tile.label.contains(search.trim(), ignoreCase = true))
    }
    if (reg.pool.any { it.id !in toggleIds && it.id !in toolIds }) {
        val canToggle = toggleIds.size < TileRegistry.TOGGLE_SLOTS
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Section("Available")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("→ Toggle" to true, "→ Tool" to false).forEach { (txt, isToggle) ->
                    val on = addToToggles == isToggle && (!isToggle || canToggle)
                    val enabled = !isToggle || canToggle
                    Text(
                        txt,
                        Modifier.clip(CircleShape)
                            .background(if (on) cs.primaryContainer else cs.surfaceContainerHigh)
                            .clickable(enabled = enabled) {
                                haptics.play(HapticToken.ChipSelect)
                                addToToggles = isToggle
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        style = label(10.sp, 600),
                        color = when {
                            !enabled -> cs.outline
                            on -> cs.onPrimaryContainer
                            else -> cs.onSurfaceVariant
                        },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(32.dp).clip(CircleShape)
                .background(cs.surfaceContainerHigh).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 14.dp)
            Box(Modifier.weight(1f)) {
                if (search.isEmpty()) Text("Filter tiles…", style = label(11.5.sp), color = cs.onSurfaceVariant)
                BasicTextField(
                    search,
                    { search = it },
                    Modifier.fillMaxWidth().onFocusChanged { o.state.keyboard.value = it.isFocused },
                    singleLine = true,
                    textStyle = label(11.5.sp).copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                )
            }
            if (search.isNotEmpty()) {
                Box(
                    Modifier.size(18.dp).clip(CircleShape).clickable {
                        haptics.play(HapticToken.TapLight)
                        search = ""
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.sym_close, cs.onSurfaceVariant, 12.dp)
                }
            }
        }
        free.groupBy { it.group }.forEach { (group, tiles) ->
            if (group.isNotBlank()) Section(group)
            AvailableChips(tiles) { tile ->
                haptics.play(HapticToken.SwitchOn)
                if (addToToggles && canToggle && tile.id != "widgets") reg.setToggles(toggleIds + tile.id)
                else reg.setTools(toolIds + tile.id)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AvailableChips(tiles: List<TileAction>, onTap: (TileAction) -> Unit) {
    val cs = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        tiles.forEach { t ->
            Row(
                Modifier.height(32.dp).clip(RoundedCornerShape(10.dp)).background(cs.surfaceContainerHigh)
                    .clickable { onTap(t) }
                    .padding(start = 8.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Glyph(R.drawable.sym_add, cs.primary, 13.dp)
                Icon(tilePainter(t), null, Modifier.size(15.dp), tint = cs.onSurfaceVariant)
                Text(t.label, style = label(11.sp, 550), maxLines = 1, color = cs.onSurface)
            }
        }
    }
}

@Composable
private fun EditThemeTab() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val currentId by o.settings.themeIdState
    val handleCfg = rememberHandleConfig(o.settings)
    val activeStyle by o.settings.handleStyleState

    Section("Gamebar theme")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        o.themes.all.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { theme ->
                    val selected = theme.id == currentId
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier.weight(1f).height(54.dp).clip(shape)
                            .background(if (selected) cs.primaryContainer else cs.surfaceContainer)
                            .then(if (selected) Modifier.border(1.5.dp, cs.primary, shape) else Modifier)
                            .clickable {
                                haptics.play(HapticToken.ChipSelect)
                                o.settings.themeId = theme.id
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(RoundedCornerShape(10.dp))
                                .background(theme.signatureAccent.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Glyph(theme.iconRes, theme.signatureAccent, 18.dp, theme.name)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                theme.name.substringBefore(" "),
                                style = label(12.sp, 650),
                                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                theme.tag,
                                style = label(9.5.sp),
                                color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().height(34.dp).clip(CircleShape).background(cs.secondaryContainer)
            .clickable {
                haptics.play(HapticToken.TapLight)
                o.state.home()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Preview ${o.themes.find(currentId).name} →",
            style = label(11.5.sp, 650),
            color = cs.onSecondaryContainer,
        )
    }

    Section("Edge pill")
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HandleStyle.entries.forEach { st ->
            val selected = st.id == activeStyle
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier.width(66.dp).height(68.dp).clip(shape)
                    .background(if (selected) cs.primaryContainer else cs.surfaceContainer)
                    .then(if (selected) Modifier.border(1.5.dp, cs.primary, shape) else Modifier)
                    .clickable {
                        haptics.play(HapticToken.ChipSelect)
                        o.settings.handleStyle = st.id
                    }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    HandleVisual(
                        style = st,
                        onLeft = false,
                        isIdle = false,
                        pressed = false,
                        floating = false,
                        config = handleCfg.copy(scale = 0.65f),
                        previewMode = true,
                    )
                }
                Text(
                    st.label.substringBefore(" "),
                    style = label(8.5.sp, if (selected) 700 else 500),
                    color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EditColorTab() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val srcKey by o.settings.colorSourceState
    val seedArgb by o.settings.customSeedColorState
    val surfaceKey by o.settings.surfaceModeState
    val alphaPct by o.settings.panelAlphaState
    val blurOn by o.settings.enableWindowBlurState
    val applyApp by o.settings.applyColorToAppState

    Block(padding = 10.dp) {
        SettingRow("Accent palette")
        Segmented(
            options = listOf(
                "Monet" to ColorSource.MONET.key,
                "Custom" to ColorSource.CUSTOM.key,
                "Theme" to ColorSource.SIGNATURE.key,
            ),
            selected = srcKey,
            onSelect = { o.settings.colorSource = it },
        )
        if (srcKey == ColorSource.CUSTOM.key) {
            PentasColorResolver.presets.chunked(4).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    row.forEach { preset ->
                        val selected = preset.argb == seedArgb
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(preset.argb))
                                .then(
                                    if (selected) Modifier.border(2.5.dp, cs.onSurface, CircleShape)
                                    else Modifier.border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape),
                                )
                                .clickable {
                                    haptics.play(HapticToken.ChipSelect)
                                    o.settings.customSeedColor = preset.argb
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Glyph(R.drawable.sym_check, Color(0xFF090B10), 16.dp)
                        }
                    }
                }
            }
            val hsv = remember(seedArgb) {
                FloatArray(3).also { android.graphics.Color.colorToHSV(seedArgb, it) }
            }
            var hue by remember { mutableFloatStateOf(hsv[0]) }
            LaunchedEffect(seedArgb) {
                if (abs(hsv[0] - hue) > 1.5f) hue = hsv[0]
            }
            SettingRow("Custom hue", value = "${hue.roundToInt()}°")
            Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
                drawRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 0.85f, 1f) }))
            }
            Slider(
                value = hue,
                onChange = { h ->
                    hue = h
                    o.settings.customSeedColor = Color.hsv(h, 0.78f, 0.98f).toArgb()
                },
                range = 0f..360f,
            )
        }
    }
    Block(padding = 10.dp) {
        SettingRow("Surface")
        Segmented(
            options = listOf(
                "AMOLED" to SurfaceMode.AMOLED.key,
                "Elevated" to SurfaceMode.ELEVATED.key,
                "Glass" to SurfaceMode.GLASS.key,
            ),
            selected = surfaceKey,
            onSelect = { o.settings.surfaceMode = it },
        )
        SettingRow("Panel opacity", value = "$alphaPct%")
        Slider(
            value = alphaPct.toFloat(),
            onChange = { o.settings.panelAlpha = it.roundToInt() },
            range = 65f..100f,
        )
        SwitchRow("Window blur", blurOn, { o.settings.enableWindowBlur = it })
        SwitchRow("Apply color to Pentas app", applyApp, { o.settings.applyColorToApp = it })
    }
}

/** Launchable apps with search: open one in a window, or pin it as a rail shortcut. */
@Composable
fun AppsPage() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val pin by o.state.appsPin
    var all by remember { mutableStateOf(emptyList<AppRef>()) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { all = o.shortcuts.launchable() }
    DisposableEffect(Unit) { onDispose { o.state.keyboard.value = false } }
    val shown = remember(all, query) {
        if (query.isBlank()) all else all.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }
    }
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(Kit.Gap)) {
        PageHeader(
            if (pin) "Add shortcut" else "Open in a window",
            onBack = { o.state.home() },
            back = R.drawable.sym_arrow_back,
        )
        Row(
            Modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(cs.surfaceContainerHigh).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 16.dp)
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search", style = label(12.5.sp), color = cs.onSurfaceVariant)
                BasicTextField(
                    query, { query = it }, Modifier.fillMaxWidth().onFocusChanged { o.state.keyboard.value = it.isFocused },
                    singleLine = true, textStyle = label(12.5.sp).copy(color = cs.onSurface), cursorBrush = SolidColor(cs.primary),
                )
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(Kit.Card))
                .background(cs.surfaceContainerLow).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(shown, key = { it.packageName }) { app ->
                val view = LocalView.current
                val bmp = remember(app.packageName) { app.icon?.toBitmap(72, 72)?.asImageBitmap() }
                var iconBounds by remember(app.packageName) { mutableStateOf<android.graphics.Rect?>(null) }
                Row(
                    Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).clickable {
                        haptics.play(HapticToken.SuccessCelebration)
                        if (pin) {
                            o.shortcuts.pin(o.session.mode, app.packageName)
                        } else {
                            o.shortcuts.recordLaunch(app.packageName)
                            openInWindow(view.context, app.packageName, iconBounds)
                        }
                        o.state.home()
                    }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    bmp?.let { Image(it, null, Modifier.size(28.dp).onGloballyPositioned { c -> iconBounds = screenBoundsOf(view, c) }) }
                        ?: Box(Modifier.width(28.dp).onGloballyPositioned { c -> iconBounds = screenBoundsOf(view, c) })
                    Text(
                        app.label,
                        Modifier.weight(1f),
                        style = label(12.5.sp, 550),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
