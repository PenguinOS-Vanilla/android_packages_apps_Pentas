/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.monitor.AppMemory
import org.yasvara.pentas.overlay.monitor.AppRow
import org.yasvara.pentas.overlay.monitor.HOT_SOC
import org.yasvara.pentas.overlay.monitor.ICON_PX
import org.yasvara.pentas.overlay.monitor.ProcessRow
import org.yasvara.pentas.overlay.monitor.RunningApps
import org.yasvara.pentas.overlay.monitor.Widget
import org.yasvara.pentas.telemetry.ClusterSnap
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.Tag
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.utils.rememberAppIconCache

private const val TOP_APPS = 20
private const val LOCAL_HIST_LEN = 60
private var lastRamApps: Map<Boolean, List<AppMemory>> = emptyMap()

/**
 * Dispatches to the modular detail card for [metric].
 * Each card subscribes only to its own narrow state slice to minimize recompositions.
 */
@Composable
fun MonitorDetailContent(metric: MonitorMetric) {
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (metric) {
            MonitorMetric.FPS -> FpsDetailCard()
            MonitorMetric.CPU -> CpuDetailCard()
            MonitorMetric.GPU -> GpuDetailCard()
            MonitorMetric.RAM -> RamDetailCard()
            MonitorMetric.IO -> IoDetailCard()
            MonitorMetric.NET -> NetDetailCard()
            MonitorMetric.POWER -> PowerDetailCard()
        }
    }
}

// ── Shared card primitives ────────────────────────────────────────────────

/** A card's big live number and its unit, then [trailing] facts at the end. */
@Composable
private fun CardHead(value: String, unit: String, trailing: @Composable RowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(value, style = num(28.sp, 620), color = cs.primary)
        Text(unit, style = label(11.sp), color = cs.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun Temp(c: Float) {
    val cs = MaterialTheme.colorScheme
    Text("%.1f°".format(c), style = num(13.sp, 600), color = if (c >= HOT_SOC) cs.error else cs.onSurface)
}

@Composable
private fun StatPill(title: String, value: String, modifier: Modifier = Modifier, warn: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(cs.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(title, style = label(9.5.sp, 500), color = cs.onSurfaceVariant)
        Text(value, style = num(12.sp, 600), color = if (warn) cs.error else cs.onSurface, maxLines = 1)
    }
}

// ── 1. FPS Detail Card ────────────────────────────────────────────────────

@Composable
private fun ColumnScope.FpsDetailCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val throttled by remember(o.bus) {
        o.bus.snapshot.map { it.thermalHeadroomReduced }.distinctUntilChanged()
    }.collectAsState(o.bus.snapshot.value.thermalHeadroomReduced)
    val fps by o.fps.realFpsHistory.collectAsState()
    val panel = rememberPanelRates()

    CardHead("${fps.lastOrNull()?.toInt() ?: 0}", "fps") {
        if (throttled) {
            Text(
                "Throttled",
                Modifier
                    .clip(CircleShape)
                    .background(cs.errorContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                style = label(10.5.sp, 600),
                color = cs.onErrorContainer,
            )
        }
        Text("${panel.hz} Hz", style = num(13.sp, 600), color = cs.onSurfaceVariant)
    }

    val shown = remember(fps) { fps.filter { it > 0 } }
    if (shown.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("Min" to shown.min(), "Avg" to shown.average().toFloat(), "Max" to shown.max()).forEach { (k, v) ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$k ", style = label(10.5.sp), color = cs.onSurfaceVariant)
                    Text("${v.toInt()}", style = num(12.sp, 600), color = cs.onSurface)
                }
            }
        }
    }

    val peak = fps.maxOrNull() ?: 0f
    val top = panel.ladder.firstOrNull { it >= peak - 2f } ?: maxOf(panel.hz, peak.roundToInt())
    TelemetryGraph(
        values = fps,
        top = top + 5f,
        guides = panel.ladder.map(Int::toFloat),
        modifier = Modifier.weight(1f),
    )

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("On screen", style = label(11.sp, 600), color = cs.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Widget.entries.forEach { w ->
            val on = o.widgets.settings.enabled(w)
            val shortLbl = when (w) {
                Widget.PROCESSES -> "Proc"
                Widget.TEMP -> "Temp"
                Widget.NETWORK -> "Net"
                else -> w.label
            }
            Text(
                shortLbl,
                Modifier
                    .clip(RoundedCornerShape(if (on) 14.dp else 8.dp))
                    .background(if (on) cs.secondaryContainer else cs.surfaceContainerHigh)
                    .clickable {
                        haptics.play(if (!on) HapticToken.SwitchOn else HapticToken.SwitchOff)
                        o.widgets.settings.setEnabled(w, !on)
                    }
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                style = label(10.5.sp, if (on) 600 else 500),
                color = if (on) cs.onSecondaryContainer else cs.onSurfaceVariant,
            )
        }
        RoundButton(R.drawable.sym_edit, "Widget settings", { o.state.open(Page.WIDGETS) }, size = 28.dp)
    }
}

// ── 2. CPU Detail Card ────────────────────────────────────────────────────

private data class CpuDetailSlice(
    val usageTotal: Int,
    val tempC: Float,
    val clusters: List<ClusterSnap>,
    val coreUsage: List<Float>,
)

@Composable
private fun ColumnScope.CpuDetailCard() {
    val o = LocalOverlay.current
    val slice by remember(o.bus) {
        o.bus.snapshot
            .map { CpuDetailSlice(it.cpuUsageTotal, it.cpuTempC, it.cpuClusters, it.cpuCoreUsage) }
            .distinctUntilChanged()
    }.collectAsState(
        o.bus.snapshot.value.let { CpuDetailSlice(it.cpuUsageTotal, it.cpuTempC, it.cpuClusters, it.cpuCoreUsage) },
    )
    val procs by o.widgets.processes.collectAsState()
    val icons = rememberAppIconCache()
    var filter by remember { mutableIntStateOf(0) } // 0 = All, 1 = Apps
    val shown = remember(procs, filter) {
        if (filter == 1) procs.filter { it.kind == 0 } else procs
    }

    CardHead("${slice.usageTotal}", "%") { Temp(slice.tempC) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        slice.clusters.forEach { ClusterRow(it, slice.coreUsage) }
    }
    Segmented(listOf("All" to 0, "Apps" to 1), filter, { filter = it }, height = 26.dp)
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items(shown, key = { "${it.kind}:${it.uid}:${it.name}" }) { ProcessRow(it, icons, 18.dp, 12.sp) }
    }
}

/** Live and max clock, the thermal cap while one is in force, and each core's load. */
@Composable
private fun ClusterRow(c: ClusterSnap, load: List<Float>) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(c.name, Modifier.width(44.dp), style = label(11.sp, 600), color = cs.onSurfaceVariant, maxLines = 1)
        Text(ghz(c.curKhz), style = num(12.sp, 600), color = cs.onSurface)
        Text("/ ${ghz(c.hwMaxKhz)}", style = label(10.5.sp), color = cs.onSurfaceVariant)
        if (c.scalingMaxKhz < c.hwMaxKhz) Tag("Cap ${ghz(c.scalingMaxKhz)}", warn = true)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            c.cpuIds.forEach { id ->
                Box(
                    Modifier
                        .width(8.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(cs.surfaceContainerHighest),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(((load.getOrNull(id) ?: 0f) / 100f).coerceIn(0f, 1f))
                            .background(cs.primary),
                    )
                }
            }
        }
    }
}

// ── 3. GPU Detail Card ────────────────────────────────────────────────────

private data class GpuDetailSlice(
    val usage: Int,
    val freqMhz: Int,
    val capHz: Long,
    val tempC: Float,
    val gpuMemMb: Int,
    val history: List<Int>,
)

@Composable
private fun ColumnScope.GpuDetailCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot
            .map { GpuDetailSlice(it.gpuUsage, it.gpuFreqMhz, it.gpuCapHz, it.gpuTempC, it.gpuMemMb, it.gpuUsageHistory) }
            .distinctUntilChanged()
    }.collectAsState(
        o.bus.snapshot.value.let { GpuDetailSlice(it.gpuUsage, it.gpuFreqMhz, it.gpuCapHz, it.gpuTempC, it.gpuMemMb, it.gpuUsageHistory) },
    )
    val steps = o.perf.gpuInfo.availableHz
    val historyFloats = remember(slice.history) { slice.history.map(Int::toFloat) }

    CardHead("${slice.usage}", "%") {
        Text("${slice.freqMhz} MHz", style = num(13.sp, 600), color = cs.onSurfaceVariant)
        Temp(slice.tempC)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatPill("GPU Mem", if (slice.gpuMemMb > 0) "${slice.gpuMemMb} MB" else "— MB", Modifier.weight(1f))
        StatPill("Clock", "${slice.freqMhz} MHz", Modifier.weight(1f))
        StatPill("Cap", if (slice.capHz > 0L) "${slice.capHz / 1_000_000} MHz" else "None", Modifier.weight(1f))
    }

    TelemetryGraph(
        values = historyFloats,
        top = 100f,
        guides = listOf(50f),
        modifier = Modifier.weight(1f),
    )

    if (steps.isEmpty()) return
    GpuLadder(slice.freqMhz, slice.capHz, Modifier.fillMaxWidth().height(36.dp), 3.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${steps.first() / 1_000_000}", style = num(11.sp, 500), color = cs.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        if (slice.capHz in 1 until steps.last()) Tag("Cap ${slice.capHz / 1_000_000} MHz", warn = true)
        Spacer(Modifier.weight(1f))
        Text("${steps.last() / 1_000_000} MHz", style = num(11.sp, 500), color = cs.onSurfaceVariant)
    }
}

// ── 4. RAM Detail Card ────────────────────────────────────────────────────

private data class RamDetailSlice(
    val usedGb: Float,
    val totalGbInt: Int,
    val swapUsedGb: Float,
    val swapTotalGb: Float,
)

@Composable
private fun ColumnScope.RamDetailCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val slice by remember(o.bus) {
        o.bus.snapshot
            .map { RamDetailSlice(it.ramUsedGb, ramGb(it), it.swapUsedGb, it.swapTotalGb) }
            .distinctUntilChanged()
    }.collectAsState(
        o.bus.snapshot.value.let { RamDetailSlice(it.ramUsedGb, ramGb(it), it.swapUsedGb, it.swapTotalGb) },
    )
    val icons = rememberAppIconCache()
    var system by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(lastRamApps) }

    LaunchedEffect(Unit) {
        val source = RunningApps(ctx)
        while (true) {
            val fresh = withContext(Dispatchers.IO) {
                source.sample()
                    .groupBy { it.system }
                    .mapValues { (_, v) -> v.take(TOP_APPS).onEach { icons.icon(it.pkg, ICON_PX) } }
            }
            lastRamApps = fresh
            apps = fresh
            delay(3_000)
        }
    }

    CardHead("%.1f".format(slice.usedGb), "/ ${slice.totalGbInt} GB") {
        if (slice.swapTotalGb > 0f) {
            val full = slice.swapUsedGb / slice.swapTotalGb > 0.95f
            Text(
                if (full) "swap full" else "swap %.1f / %.0f".format(slice.swapUsedGb, ceil(slice.swapTotalGb)),
                style = label(11.sp),
                color = if (full) cs.error else cs.onSurfaceVariant,
            )
        }
    }
    Segmented(listOf("User" to false, "System" to true), system, { system = it }, height = 28.dp)
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(apps[system].orEmpty(), key = { it.pkg }) {
            AppRow(it.pkg, mem(it.pssKb), icons, size = 20.dp, text = 12.sp)
        }
    }
}

// ── 5. IO Detail Card ─────────────────────────────────────────────────────

private data class IoDetailSlice(
    val readMbps: Float,
    val writeMbps: Float,
    val totalMbps: Float,
    val history: List<Float>,
    val swapUsedGb: Float,
    val swapTotalGb: Float,
)

@Composable
private fun ColumnScope.IoDetailCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot
            .map { IoDetailSlice(it.io.readMbps, it.io.writeMbps, it.io.totalMbps, it.io.history, it.swapUsedGb, it.swapTotalGb) }
            .distinctUntilChanged()
    }.collectAsState(
        o.bus.snapshot.value.let { IoDetailSlice(it.io.readMbps, it.io.writeMbps, it.io.totalMbps, it.io.history, it.swapUsedGb, it.swapTotalGb) },
    )

    val swapPct = if (slice.swapTotalGb > 0f) (slice.swapUsedGb / slice.swapTotalGb * 100f).coerceIn(0f, 100f) else 0f
    val peak = slice.history.maxOrNull() ?: 0f
    val top = maxOf(20f, ceil(peak / 20f) * 20f)

    CardHead("%.1f".format(slice.totalMbps), "MB/s") {
        Text("UFS", style = num(12.sp, 600), color = cs.onSurfaceVariant)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatPill("Read", "%.1f MB/s".format(slice.readMbps), Modifier.weight(1f))
        StatPill("Write", "%.1f MB/s".format(slice.writeMbps), Modifier.weight(1f))
        StatPill(
            "Swap",
            if (slice.swapTotalGb > 0f) "%.1f GB".format(slice.swapUsedGb) else "Off",
            Modifier.weight(1f),
            warn = swapPct > 90f,
        )
    }

    TelemetryGraph(
        values = slice.history,
        top = top,
        guides = listOf(top * 0.5f),
        modifier = Modifier.weight(1f),
        formatGuide = { "${it.roundToInt()}" },
    )

    Text(
        "Live block I/O ready — showing swap pressure until pantaud IoSnapshot is connected",
        style = label(10.sp),
        color = cs.onSurfaceVariant,
    )
}

// ── 6. NET Detail Card ────────────────────────────────────────────────────

@Composable
private fun ColumnScope.NetDetailCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val net by o.bus.netSnapshot.collectAsState()
    var graphMode by remember { mutableIntStateOf(0) } // 0 = RX Throughput, 1 = RTT

    val rxPair = formatRateKbps(net.rxKbps)
    val txPair = formatRateKbps(net.txKbps)
    val linkBadge = remember(net.linkMask, net.wifiStandard, net.cellGen) {
        buildString {
            when {
                net.hasWifi -> append(if (net.wifiStandard >= 4) "Wi-Fi ${net.wifiStandard}" else "Wi-Fi")
                net.hasCell -> append(
                    when (net.cellGen) {
                        6 -> "5G+"
                        5 -> "5G"
                        4 -> "4G"
                        3 -> "3G"
                        2 -> "2G"
                        else -> "Cellular"
                    },
                )
                net.hasEth -> append("Ethernet")
                else -> append("Offline")
            }
            if (net.hasVpn) append(" · VPN")
        }
    }

    CardHead(rxPair.first, rxPair.second) {
        Text(
            linkBadge,
            Modifier
                .clip(CircleShape)
                .background(cs.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            style = label(10.sp, 600),
            color = cs.onSecondaryContainer,
        )
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatPill("Upload", "${txPair.first} ${txPair.second}", Modifier.weight(1f))
        StatPill("Ping", if (net.rttMs > 0) "${net.rttMs} ms" else "—", Modifier.weight(1f), warn = net.rttMs >= 120)
        StatPill("Jitter", if (net.jitterMs > 0) "${net.jitterMs} ms" else "—", Modifier.weight(1f))
    }

    Segmented(listOf("Download" to 0, "Latency" to 1), graphMode, { graphMode = it }, height = 26.dp)

    val series = remember(net.wifiRxHistKbps, net.cellRxHistKbps, net.rttHistMs, net.hasWifi, graphMode) {
        if (graphMode == 0) {
            val raw = if (net.hasWifi || net.wifiRxHistKbps.isNotEmpty()) net.wifiRxHistKbps else net.cellRxHistKbps
            raw.map(Int::toFloat)
        } else {
            net.rttHistMs.map(Int::toFloat)
        }
    }
    val peak = series.maxOrNull() ?: 0f
    val top = if (graphMode == 0) maxOf(64f, peak * 1.15f) else maxOf(60f, peak * 1.2f)
    val mid = (top / 2f).roundToInt().toFloat()

    TelemetryGraph(
        values = series,
        top = top,
        guides = listOf(mid),
        modifier = Modifier.weight(1f),
        formatGuide = { v -> if (graphMode == 0) "${v.roundToInt()}K" else "${v.roundToInt()}ms" },
    )

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Wi-Fi ${formatSessionKb(net.wifiSessionKb)} · Cell ${formatSessionKb(net.cellSessionKb)}",
            style = label(10.5.sp),
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        if (net.retransPerSec > 0) {
            Tag("Retx ${net.retransPerSec}/s", warn = true)
        } else if (net.wifiLinkMbps > 0) {
            Text("${net.wifiLinkMbps} Mbps", style = num(10.5.sp, 600), color = cs.onSurfaceVariant)
        }
    }
}

// ── 7. POWER Detail Card ──────────────────────────────────────────────────

private data class PowerDetailSlice(
    val powerW: Float,
    val capacity: Int,
    val charging: Boolean,
    val batteryTempC: Float,
    val cpuTempC: Float,
    val gpuTempC: Float,
    val ddrTempC: Float,
    val throttled: Boolean,
    val tickMs: Long,
)

@Composable
private fun ColumnScope.PowerDetailCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val slice by remember(o.bus) {
        o.bus.snapshot
            .map {
                PowerDetailSlice(
                    powerW = it.batteryPowerW,
                    capacity = it.batteryCapacity,
                    charging = it.batteryCharging,
                    batteryTempC = it.batteryTempC,
                    cpuTempC = it.cpuTempC,
                    gpuTempC = it.gpuTempC,
                    ddrTempC = it.ddrTempC,
                    throttled = it.thermalHeadroomReduced,
                    tickMs = it.tickMs,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(
        o.bus.snapshot.value.let {
            PowerDetailSlice(
                powerW = it.batteryPowerW,
                capacity = it.batteryCapacity,
                charging = it.batteryCharging,
                batteryTempC = it.batteryTempC,
                cpuTempC = it.cpuTempC,
                gpuTempC = it.gpuTempC,
                ddrTempC = it.ddrTempC,
                throttled = it.thermalHeadroomReduced,
                tickMs = it.tickMs,
            )
        },
    )

    val wattHistory = remember { mutableStateListOf<Float>() }
    LaunchedEffect(slice.tickMs) {
        wattHistory.add(slice.powerW)
        if (wattHistory.size > LOCAL_HIST_LEN) wattHistory.removeAt(0)
    }

    CardHead("%.1f".format(slice.powerW), "W") {
        Text(
            if (slice.charging) "Charging · ${slice.capacity}%" else "${slice.capacity}%",
            Modifier
                .clip(CircleShape)
                .background(if (slice.charging) cs.tertiaryContainer else cs.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            style = label(10.5.sp, 600),
            color = if (slice.charging) cs.onTertiaryContainer else cs.onSecondaryContainer,
        )
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatPill("Battery", "%.1f°".format(slice.batteryTempC), Modifier.weight(1f), warn = slice.batteryTempC >= 43f)
        StatPill("CPU", "%.1f°".format(slice.cpuTempC), Modifier.weight(1f), warn = slice.cpuTempC >= HOT_SOC)
        StatPill("GPU", "%.1f°".format(slice.gpuTempC), Modifier.weight(1f), warn = slice.gpuTempC >= HOT_SOC)
        if (slice.ddrTempC > 0f) {
            StatPill("DDR", "%.1f°".format(slice.ddrTempC), Modifier.weight(1f))
        }
    }

    val peakW = wattHistory.maxOrNull() ?: 0f
    val topW = maxOf(8f, ceil(peakW * 1.2f))
    TelemetryGraph(
        values = wattHistory.toList(),
        top = topW,
        guides = listOf(topW / 2f),
        modifier = Modifier.weight(1f),
        lineColor = if (slice.charging) cs.tertiary else cs.primary,
        formatGuide = { "%.0fW".format(it) },
    )

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (slice.charging) "External power active" else "Battery discharge rate",
            style = label(10.5.sp),
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        if (slice.throttled) Tag("Thermal cap", warn = true)
    }
}
