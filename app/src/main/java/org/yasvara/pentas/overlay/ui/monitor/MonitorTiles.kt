/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui.monitor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.monitor.HOT_SOC
import org.yasvara.pentas.telemetry.ClusterSnap
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.floatingReorderItem
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.kit.rememberLinearReorderState
import org.yasvara.pentas.ui.kit.segmentShape

/**
 * 4-slot live telemetry tile strip with direct long-press GPU drag-and-drop reordering.
 * Tap any tile to expand its detail card; long-press and drag horizontally to reorder.
 * Swapping which 4 metrics appear lives in the main Edit page (pencil icon).
 */
@Composable
fun MonitorTilesSection(
    slotState: MonitorSlotState,
    onOpenMetric: (slotIndex: Int, metric: MonitorMetric) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val slots = slotState.slots
    val slotIds = remember(slots) { slots.map { it.id } }
    val reorderState = rememberLinearReorderState(horizontal = true, gap = 4.dp)
    val tileShape = remember { RoundedCornerShape(Kit.Card) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        slots.forEachIndexed { index, metric ->
            key(metric.id) {
                val floating = reorderState.draggingId == metric.id && reorderState.lifted
                Column(
                    Modifier
                        .weight(1f)
                        .height(88.dp)
                        .floatingReorderItem(
                            state = reorderState,
                            id = metric.id,
                            ids = slotIds,
                            shape = tileShape,
                            onSwap = { from, to -> slotState.swap(from, to) },
                            onCommit = { slotState.commit() },
                        )
                        .clip(tileShape)
                        .background(cs.surfaceContainer)
                        .then(if (floating) Modifier.border(1.5.dp, cs.primary, tileShape) else Modifier)
                        .clickable {
                            haptics.play(HapticToken.DrawerExpand)
                            onOpenMetric(index, metric)
                        }
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 7.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    MetricTileBody(metric)
                }
            }
        }
    }
}

/**
 * The 4 pinned tiles folded into a connected tab strip while a detail card is expanded.
 */
@Composable
fun MonitorTabsRow(
    slots: List<MonitorMetric>,
    open: MonitorMetric,
    onSelect: (slotIndex: Int, metric: MonitorMetric) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        slots.forEachIndexed { index, m ->
            val on = m == open
            val bg by animateColorAsState(if (on) cs.primary else cs.surfaceContainer, label = "tabBg")
            val dim = if (on) cs.onPrimary else cs.onSurfaceVariant
            val fg = if (on) cs.onPrimary else cs.onSurface
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(segmentShape(index, slots.size, on, 20.dp))
                    .background(bg)
                    .selectable(on, role = Role.Tab) {
                        haptics.play(if (on) HapticToken.PanelDismiss else HapticToken.ChipSelect)
                        onSelect(index, m)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(m.shortLabel, style = label(10.sp, 600), color = dim)
                TabLiveValue(m, fg, dim)
            }
        }
    }
}

/** Subscribes narrowly per tab so each tab only recomposes when its own metric changes. */
@Composable
private fun TabLiveValue(m: MonitorMetric, fg: Color, dim: Color) {
    val o = LocalOverlay.current
    val pair = when (m) {
        MonitorMetric.FPS -> {
            val fps by remember(o.fps) {
                o.fps.realFpsHistory.map { it.lastOrNull()?.toInt() ?: 0 }.distinctUntilChanged()
            }.collectAsState(o.fps.realFpsHistory.value.lastOrNull()?.toInt() ?: 0)
            "$fps" to ""
        }
        MonitorMetric.CPU -> {
            val khz by remember(o.bus) {
                o.bus.snapshot.map { it.cpuFreqMaxKhz }.distinctUntilChanged()
            }.collectAsState(o.bus.snapshot.value.cpuFreqMaxKhz)
            "%.1f".format(khz / 1e6f) to "GHz"
        }
        MonitorMetric.GPU -> {
            val mhz by remember(o.bus) {
                o.bus.snapshot.map { it.gpuFreqMhz }.distinctUntilChanged()
            }.collectAsState(o.bus.snapshot.value.gpuFreqMhz)
            "$mhz" to "MHz"
        }
        MonitorMetric.RAM -> {
            val ram by remember(o.bus) {
                o.bus.snapshot.map { it.ramUsedGb to ramGb(it) }.distinctUntilChanged()
            }.collectAsState(o.bus.snapshot.value.let { it.ramUsedGb to ramGb(it) })
            "%.1f".format(ram.first) to "/ ${ram.second}"
        }
        MonitorMetric.IO -> {
            val totalMbps by remember(o.bus) {
                o.bus.snapshot.map { it.io.totalMbps }.distinctUntilChanged()
            }.collectAsState(o.bus.snapshot.value.io.totalMbps)
            "%.1f".format(totalMbps) to "MB/s"
        }
        MonitorMetric.NET -> {
            val rx by remember(o.bus) {
                o.bus.netSnapshot.map { it.rxKbps }.distinctUntilChanged()
            }.collectAsState(o.bus.netSnapshot.value.rxKbps)
            formatRateKbps(rx)
        }
        MonitorMetric.POWER -> {
            val w by remember(o.bus) {
                o.bus.snapshot.map { it.batteryPowerW }.distinctUntilChanged()
            }.collectAsState(o.bus.snapshot.value.batteryPowerW)
            "%.1f".format(w) to "W"
        }
    }
    TileValue(pair, size = 14.sp, color = fg, unit = dim)
}

// ── Per-metric narrow tile bodies ─────────────────────────────────────────

@Composable
private fun MetricTileBody(metric: MonitorMetric) {
    when (metric) {
        MonitorMetric.FPS -> FpsTileBody()
        MonitorMetric.CPU -> CpuTileBody()
        MonitorMetric.GPU -> GpuTileBody()
        MonitorMetric.RAM -> RamTileBody()
        MonitorMetric.IO -> IoTileBody()
        MonitorMetric.NET -> NetTileBody()
        MonitorMetric.POWER -> PowerTileBody()
    }
}

@Composable
private fun FpsTileBody() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val now by remember(o.fps) {
        o.fps.realFpsHistory.map { it.lastOrNull() ?: 0f }.distinctUntilChanged()
    }.collectAsState(o.fps.realFpsHistory.value.lastOrNull() ?: 0f)
    val panel = rememberPanelRates()

    TileLabel("FPS", "${panel.hz} Hz")
    Text("${now.toInt()}", style = num(22.sp, 620), color = cs.primary)
    val rates = panel.ladder
    val top = rates.lastOrNull() ?: 1
    Ladder(
        n = rates.size,
        height = { rates[it].toFloat() / top },
        lit = { now >= rates[it] - 2 },
        capped = { rates[it] > panel.hz },
        modifier = Modifier.fillMaxWidth().height(8.dp),
        gap = 2.dp,
    )
}

private data class CpuTileSlice(
    val tempC: Float,
    val maxKhz: Long,
    val clusters: List<ClusterSnap>,
)

@Composable
private fun CpuTileBody() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot.map { CpuTileSlice(it.cpuTempC, it.cpuFreqMaxKhz, it.cpuClusters) }.distinctUntilChanged()
    }.collectAsState(o.bus.snapshot.value.let { CpuTileSlice(it.cpuTempC, it.cpuFreqMaxKhz, it.cpuClusters) })

    TileLabel("CPU", "%.0f°".format(slice.tempC), slice.tempC >= HOT_SOC)
    val top = slice.clusters.maxOfOrNull { it.hwMaxKhz }?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        slice.clusters.forEach { c ->
            Box(
                Modifier
                    .fillMaxWidth(c.hwMaxKhz.toFloat() / top)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHighest),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth((c.curKhz.toFloat() / c.hwMaxKhz.coerceAtLeast(1)).coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(if (c.scalingMaxKhz < c.hwMaxKhz) cs.tertiary else cs.primary),
                )
            }
        }
    }
    TileValue("%.1f".format(slice.maxKhz / 1e6f) to "GHz")
}

private data class GpuTileSlice(
    val usage: Int,
    val freqMhz: Int,
    val capHz: Long,
)

@Composable
private fun GpuTileBody() {
    val o = LocalOverlay.current
    val slice by remember(o.bus) {
        o.bus.snapshot.map { GpuTileSlice(it.gpuUsage, it.gpuFreqMhz, it.gpuCapHz) }.distinctUntilChanged()
    }.collectAsState(o.bus.snapshot.value.let { GpuTileSlice(it.gpuUsage, it.gpuFreqMhz, it.gpuCapHz) })

    TileLabel("GPU", "${slice.usage}%")
    GpuLadder(slice.freqMhz, slice.capHz, Modifier.fillMaxWidth().height(26.dp), 1.5.dp)
    TileValue("${slice.freqMhz}" to "MHz")
}

private data class RamTileSlice(
    val usedGb: Float,
    val totalGbInt: Int,
)

@Composable
private fun RamTileBody() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot.map { RamTileSlice(it.ramUsedGb, ramGb(it)) }.distinctUntilChanged()
    }.collectAsState(o.bus.snapshot.value.let { RamTileSlice(it.ramUsedGb, ramGb(it)) })

    TileLabel("RAM")
    Row(Modifier.fillMaxWidth().height(9.dp), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
        repeat(slice.totalGbInt.coerceIn(1, 24)) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i < slice.usedGb) cs.primary else cs.surfaceContainerHighest),
            )
        }
    }
    TileValue("%.1f".format(slice.usedGb) to "/ ${slice.totalGbInt}")
}

private data class IoTileSlice(
    val readMbps: Float,
    val writeMbps: Float,
    val totalMbps: Float,
)

@Composable
private fun IoTileBody() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot.map { IoTileSlice(it.io.readMbps, it.io.writeMbps, it.io.totalMbps) }.distinctUntilChanged()
    }.collectAsState(o.bus.snapshot.value.let { IoTileSlice(it.io.readMbps, it.io.writeMbps, it.io.totalMbps) })

    val readFrac = (slice.readMbps / 200f).coerceIn(0f, 1f)
    val writeFrac = (slice.writeMbps / 200f).coerceIn(0f, 1f)

    TileLabel("I/O", "UFS")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (slice.readMbps > 0f) readFrac.coerceAtLeast(0.06f) else 0f).clip(CircleShape).background(cs.primary))
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (slice.writeMbps > 0f) writeFrac.coerceAtLeast(0.04f) else 0f).clip(CircleShape).background(cs.tertiary))
        }
    }
    TileValue("%.1f".format(slice.totalMbps) to "MB/s")
}

private data class NetTileSlice(
    val rxKbps: Float,
    val txKbps: Float,
    val rttMs: Int,
)

@Composable
private fun NetTileBody() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.netSnapshot.map { NetTileSlice(it.rxKbps, it.txKbps, it.rttMs) }.distinctUntilChanged()
    }.collectAsState(o.bus.netSnapshot.value.let { NetTileSlice(it.rxKbps, it.txKbps, it.rttMs) })

    val rttLabel = if (slice.rttMs > 0) "${slice.rttMs}ms" else "—"
    TileLabel("NET", rttLabel, warn = slice.rttMs >= 120)
    // Dual RX (primary) / TX (tertiary) normalized bar indicators (scaled to 2 MB/s ceiling).
    val rxFrac = (slice.rxKbps / 2048f).coerceIn(0.06f, 1f)
    val txFrac = (slice.txKbps / 2048f).coerceIn(0.04f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (slice.rxKbps > 0f) rxFrac else 0f).clip(CircleShape).background(cs.primary))
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (slice.txKbps > 0f) txFrac else 0f).clip(CircleShape).background(cs.tertiary))
        }
    }
    TileValue(formatRateKbps(slice.rxKbps))
}

private data class PowerTileSlice(
    val powerW: Float,
    val capacity: Int,
    val charging: Boolean,
    val tempC: Float,
)

@Composable
private fun PowerTileBody() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot.map {
            PowerTileSlice(it.batteryPowerW, it.batteryCapacity, it.batteryCharging, it.batteryTempC)
        }.distinctUntilChanged()
    }.collectAsState(
        o.bus.snapshot.value.let {
            PowerTileSlice(it.batteryPowerW, it.batteryCapacity, it.batteryCharging, it.batteryTempC)
        },
    )

    TileLabel("PWR", "${slice.capacity}%", warn = slice.tempC >= 43f)
    // Battery charge bar + power draw ratio bar (10 W reference).
    val capFrac = (slice.capacity / 100f).coerceIn(0f, 1f)
    val loadFrac = (slice.powerW / 10f).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(capFrac)
                    .clip(CircleShape)
                    .background(if (slice.charging) cs.tertiary else cs.primary),
            )
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(loadFrac)
                    .clip(CircleShape)
                    .background(if (slice.powerW >= 8f) cs.error else cs.secondary),
            )
        }
    }
    TileValue("%.1f".format(slice.powerW) to "W")
}

// ── Shared tile visual primitives ─────────────────────────────────────────

@Composable
internal fun TileLabel(text: String, value: String? = null, warn: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = label(10.5.sp), color = cs.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        value?.let {
            Text(it, style = num(10.5.sp, 560), color = if (warn) cs.error else cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TileValue(
    v: Pair<String, String>,
    size: TextUnit = 16.sp,
    color: Color = MaterialTheme.colorScheme.onSurface,
    unit: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(v.first, style = num(size, 620), color = color)
        if (v.second.isNotEmpty()) Text(" ${v.second}", style = label(10.sp), color = unit)
    }
}

/** Rising steps, lit up to the live value; steps above the live ceiling are dimmed. */
@Composable
internal fun Ladder(
    n: Int,
    height: (Int) -> Float,
    lit: (Int) -> Boolean,
    capped: (Int) -> Boolean,
    modifier: Modifier,
    gap: Dp,
) {
    val cs = MaterialTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
        repeat(n) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(height(i))
                    .clip(RoundedCornerShape(gap))
                    .background(
                        when {
                            capped(i) -> cs.surfaceContainerHighest.copy(alpha = 0.4f)
                            lit(i) -> cs.primary
                            else -> cs.surfaceContainerHighest
                        },
                    ),
            )
        }
    }
}

@Composable
internal fun GpuLadder(gpuFreqMhz: Int, gpuCapHz: Long, modifier: Modifier, gap: Dp) {
    val steps = LocalOverlay.current.perf.gpuInfo.availableHz
    if (steps.isEmpty()) return
    Ladder(
        n = steps.size,
        height = { 0.15f + 0.85f * (it + 1) / steps.size },
        lit = { steps[it] / 1_000_000 <= gpuFreqMhz },
        capped = { gpuCapHz > 0 && steps[it] > gpuCapHz },
        modifier = modifier,
        gap = gap,
    )
}
