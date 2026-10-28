/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.telemetry.NetSnapshot
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Toggle
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.telemetry.network.PingSource

private val CellColor = Color(0xFF6EE7B7)
private val TxColor = Color(0xFFFBBF24)

private fun tnum(size: TextUnit, weight: Int = 600) =
    num(size, weight).copy(fontFeatureSettings = "tnum")

private data class BtDeviceRow(
    val device: BluetoothDevice,
    val title: String,
    val connected: Boolean,
    val battery: Int,
)

private data class WifiScanRow(
    val ssid: String,
    val networkId: Int?,
    val bars: Int,
)

/** Re-runs [onEvent] whenever one of [actions] is broadcast, while composed. */
@Composable
private fun Broadcasts(vararg actions: String, onEvent: (Intent) -> Unit) {
    val ctx = LocalContext.current
    val currentOnEvent by rememberUpdatedState(onEvent)
    DisposableEffect(ctx) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = currentOnEvent(i)
        }
        ctx.registerReceiver(r, IntentFilter().apply { actions.forEach(::addAction) }, Context.RECEIVER_EXPORTED)
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
}

@Composable
private fun MetricRow(
    title: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = label(12.5.sp),
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        Text(
            value,
            style = tnum(12.sp, 500),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyStateCard(icon: Int, title: String, subtitle: String) {
    val cs = MaterialTheme.colorScheme
    Block(padding = 12.dp) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(cs.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(icon, cs.onSurfaceVariant, 16.dp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = label(13.sp, 600), color = cs.onSurface, maxLines = 1)
                Text(subtitle, style = label(11.sp), color = cs.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun BluetoothPage() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val adapter = remember(ctx) { ctx.getSystemService(BluetoothManager::class.java)?.adapter }
    var on by remember { mutableStateOf(adapter?.isEnabled == true) }
    var devices by remember { mutableStateOf(emptyList<BtDeviceRow>()) }
    val sync = remember(adapter) {
        {
            on = adapter?.isEnabled == true
            devices = runCatching { adapter?.bondedDevices?.toList() }.getOrNull().orEmpty()
                .map { d ->
                    BtDeviceRow(
                        device = d,
                        title = d.alias ?: d.name ?: d.address,
                        connected = d.isConnected,
                        battery = d.batteryLevel,
                    )
                }
                .sortedWith(compareByDescending<BtDeviceRow> { it.connected }.thenBy { it.title })
        }
    }
    LaunchedEffect(sync) { sync() }
    Broadcasts(
        BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothDevice.ACTION_ACL_CONNECTED,
        BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
        BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED,
    ) { sync() }
    SubPage("Bluetooth", trailing = {
        Toggle(on, { want -> runCatching { if (want) adapter?.enable() else adapter?.disable() } })
    }) {
        if (!on) {
            EmptyStateCard(R.drawable.sym_bluetooth, "Bluetooth is off", "Turn on to manage paired devices")
            return@SubPage
        }
        if (devices.isEmpty()) {
            EmptyStateCard(R.drawable.sym_bluetooth, "No paired devices", "Pair a device in system Settings first")
            return@SubPage
        }
        Section("Paired devices")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            devices.forEachIndexed { i, row ->
                ListItem(
                    title = row.title,
                    shape = Kit.connected(i, devices.size),
                    subtitle = if (row.connected) "Connected" else null,
                    selected = row.connected,
                    leading = {
                        Glyph(
                            R.drawable.sym_bluetooth,
                            if (row.connected) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            18.dp,
                        )
                    },
                    trailing = if (row.connected && row.battery in 0..100) ({
                        Text(
                            "${row.battery}%",
                            style = tnum(11.sp, 600),
                            color = cs.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }) else null,
                    onClick = { runCatching { if (row.connected) row.device.disconnect() else row.device.connect() } },
                )
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun WifiPage() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val wifi = remember(ctx) { ctx.getSystemService(WifiManager::class.java) }
    var on by remember { mutableStateOf(wifi.isWifiEnabled) }
    var rev by remember { mutableIntStateOf(0) }
    Broadcasts(
        WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.SCAN_RESULTS_AVAILABLE_ACTION,
        WifiManager.NETWORK_STATE_CHANGED_ACTION,
    ) { on = wifi.isWifiEnabled; rev++ }
    LaunchedEffect(on) { if (on) runCatching { wifi.startScan() } }
    SubPage("Wi-Fi", trailing = { Toggle(on, { wifi.setWifiEnabled(it) }) }) {
        if (!on) {
            EmptyStateCard(R.drawable.sym_wifi, "Wi-Fi is off", "Turn on to view and join nearby networks")
            return@SubPage
        }
        @Suppress("DEPRECATION") val info = remember(rev) { wifi.connectionInfo }
        val current = info?.ssid?.trim('"')?.takeIf { info.networkId != -1 }
        if (current != null) Block(padding = 10.dp) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Glyph(R.drawable.sym_wifi, cs.primary, 18.dp)
                Text(
                    current,
                    style = label(13.sp, 600),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Connected",
                    style = label(10.sp, 600),
                    color = cs.onSecondaryContainer,
                    modifier = Modifier.clip(CircleShape).background(cs.secondaryContainer)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            MetricRow("Signal", "${info.rssi} dBm")
            MetricRow("Link", "${info.linkSpeed} Mbps · ${String.format(Locale.US, "%.1f", info.frequency / 1000f)} GHz")
        }
        @Suppress("DEPRECATION") val nearby = remember(rev, current) {
            val saved = runCatching { wifi.configuredNetworks }.getOrNull().orEmpty()
                .associateBy { it.SSID.trim('"') }
            wifi.scanResults.filter { it.SSID.isNotEmpty() && it.SSID != current }
                .groupBy { it.SSID }.map { (_, v) -> v.maxBy { it.level } }
                .sortedWith(compareByDescending<android.net.wifi.ScanResult> { it.SSID in saved }.thenByDescending { it.level })
                .map { r ->
                    WifiScanRow(
                        ssid = r.SSID,
                        networkId = saved[r.SSID]?.networkId,
                        bars = WifiManager.calculateSignalLevel(r.level, 5),
                    )
                }
        }
        if (nearby.isNotEmpty()) {
            Section("Nearby")
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                nearby.forEachIndexed { i, r ->
                    val saved = r.networkId != null
                    ListItem(
                        title = r.ssid,
                        shape = Kit.connected(i, nearby.size),
                        subtitle = if (saved) "Saved" else null,
                        leading = {
                            Glyph(
                                R.drawable.sym_wifi,
                                if (saved) cs.onSurface else cs.onSurfaceVariant,
                                18.dp,
                            )
                        },
                        trailing = {
                            Text(
                                "${r.bars}/4",
                                style = tnum(11.sp, 500),
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        onClick = r.networkId?.let { id -> { wifi.connect(id, null) } },
                    )
                }
            }
        }
    }
}

@Composable
fun PingPage() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val net by o.network.snapshot.collectAsState()
    val wifiColor = cs.primary

    val transportLabel = remember(
        net.hasWifi, net.hasCell, net.wifiStandard, net.wifiFreqMhz, net.cellGen, net.hasEth, net.hasVpn,
    ) {
        buildString {
            if (net.hasWifi && net.hasCell) append("Wi-Fi + Mobile")
            else if (net.hasWifi) {
                append(when (net.wifiStandard) { 7 -> "Wi-Fi 7"; 6 -> "Wi-Fi 6"; 5 -> "Wi-Fi 5"; else -> "Wi-Fi" })
                if (net.wifiFreqMhz > 0) append(" · ${String.format(Locale.US, "%.1f", net.wifiFreqMhz / 1000f)} GHz")
            } else if (net.hasCell) {
                append(when (net.cellGen) { 6 -> "5G+"; 5 -> "5G NR"; 4 -> "4G LTE"; 3 -> "3G"; else -> "Mobile Data" })
            } else if (net.hasEth) append("Ethernet")
            else append("Offline")
            if (net.hasVpn) append(" · VPN")
        }
    }

    val highRtt = net.rttMs >= 120

    SubPage("Network") {
        // Unified 1-Graph card combining Wi-Fi + Mobile Data + Upload + Passive Kernel RTT
        Block(padding = 10.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(
                    if (net.hasWifi) R.drawable.sym_wifi else R.drawable.sym_signal_cellular_alt,
                    if (net.hasWifi) wifiColor else CellColor,
                    16.dp,
                )
                Text(
                    transportLabel,
                    style = label(12.sp, 600),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val rttText = if (net.rttMs > 0) "${net.rttMs} ms ±${net.jitterMs}" else "—"
                Text(
                    rttText,
                    style = tnum(11.sp, 600),
                    color = if (highRtt) cs.onErrorContainer else cs.primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (highRtt) cs.errorContainer else cs.surfaceContainerHigh)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }

            // Without pantaud the latency is pinged, not passive TCP RTT: say what was measured.
            o.network.pingSource?.let { source ->
                Text(
                    when (source) {
                        PingSource.GAME_ENDPOINTS -> "Estimated RTT to the game's servers, by ICMP or a TCP connect; it may differ from the game's own ping."
                        PingSource.NETWORK_ROUTE -> "The game's servers can't be seen, so this is the network's DNS server or gateway, not game-server latency."
                        PingSource.NONE -> "Waiting for a measurable endpoint from this game."
                    },
                    style = label(11.sp), color = cs.onSurfaceVariant,
                )
            }

            UnifiedNetGraph(net, wifiColor, CellColor, TxColor, Modifier.fillMaxWidth().height(92.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot(wifiColor, "Wi-Fi")
                LegendDot(CellColor, "Mobile")
                LegendDot(TxColor, "↑ Up")
                Spacer(Modifier.weight(1f))
                Text(
                    "W ${fmtDataKb(net.wifiSessionKb)} · M ${fmtDataKb(net.cellSessionKb)}",
                    style = tnum(10.sp, 500),
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Live throughput tiles (connected horizontal pair)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SpeedTile(
                title = "Download",
                value = fmtSpeedBps(net.rxBps),
                accent = wifiColor,
                shape = RoundedCornerShape(Kit.Card, Kit.Inner, Kit.Inner, Kit.Card),
                modifier = Modifier.weight(1f),
            )
            SpeedTile(
                title = "Upload",
                value = fmtSpeedBps(net.txBps),
                accent = TxColor,
                shape = RoundedCornerShape(Kit.Inner, Kit.Card, Kit.Card, Kit.Inner),
                modifier = Modifier.weight(1f),
            )
        }

        Section("Link details")
        Block(padding = 10.dp) {
            if (net.hasWifi || net.wifiRxBps > 0L) {
                MetricRow(
                    "Wi-Fi",
                    buildString {
                        append("↓ ${fmtSpeedBps(net.wifiRxBps)}")
                        if (net.wifiRssiDbm < 0) append(" · ${net.wifiRssiDbm} dBm")
                        if (net.wifiLinkMbps > 0) append(" · ${net.wifiLinkMbps}M")
                    },
                )
            }
            if (net.hasCell || net.cellRxBps > 0L) {
                MetricRow(
                    "Mobile Data",
                    buildString {
                        append("↓ ${fmtSpeedBps(net.cellRxBps)}")
                        if (net.cellRsrpDbm < 0) append(" · ${net.cellRsrpDbm} dBm")
                    },
                )
            }
            MetricRow(
                "TCP RTT",
                if (net.rttMs > 0) "${net.rttMs} ms (±${net.jitterMs} · ${net.retransPerSec} retx/s)" else "—",
                valueColor = if (highRtt) cs.error else cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SpeedTile(
    title: String,
    value: String,
    accent: Color,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(shape).background(cs.surfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            Text(title, style = label(10.5.sp, 500), color = cs.onSurfaceVariant, maxLines = 1)
        }
        Text(
            value,
            style = tnum(14.sp, 650),
            color = cs.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text, style = label(10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun UnifiedNetGraph(
    net: NetSnapshot,
    wifiColor: Color,
    cellColor: Color,
    txColor: Color,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val gridColor = remember(cs.outlineVariant) { cs.outlineVariant.copy(alpha = 0.45f) }
    val wifiFill = remember(wifiColor) { wifiColor.copy(alpha = 0.28f) }
    val cellFill = remember(cellColor) { cellColor.copy(alpha = 0.30f) }

    val wArea = remember { Path() }
    val wLine = remember { Path() }
    val cArea = remember { Path() }
    val cLine = remember { Path() }
    val txPath = remember { Path() }

    val gridStrokePx = remember(density) { with(density) { 1.dp.toPx() } }
    val solidStroke = remember(density) {
        with(density) { Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round) }
    }
    val txStroke = remember(density) {
        with(density) {
            Stroke(
                width = 1.3.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
            )
        }
    }

    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(cs.surfaceContainerHigh)) {
        val h = size.height
        val w = size.width
        drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), gridStrokePx)
        drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), gridStrokePx)

        val wifiHist = net.wifiRxHistKbps
        val cellHist = net.cellRxHistKbps
        val txHist = net.txHistKbps
        val n = minOf(wifiHist.size, cellHist.size, txHist.size)
        if (n < 2) return@Canvas

        var peak = 64f
        var hasWifiTraffic = false
        var hasCellTraffic = false
        var hasTxTraffic = false
        for (i in 0 until n) {
            val wv = wifiHist[i]
            val cv = cellHist[i]
            val tv = txHist[i]
            if (wv > 0) hasWifiTraffic = true
            if (cv > 0) hasCellTraffic = true
            if (tv > 0) hasTxTraffic = true
            val tot = (wv + cv).toFloat()
            val tx = tv.toFloat()
            if (tot > peak) peak = tot
            if (tx > peak) peak = tx
        }
        val dx = w / (n - 1).coerceAtLeast(1)
        val scale = (h - 10f) / peak
        fun y(v: Float) = h - 4f - v * scale

        // 1) Wi-Fi Download area + stroke (only if Wi-Fi had traffic)
        if (hasWifiTraffic) {
            wArea.rewind()
            wLine.rewind()
            wArea.moveTo(0f, h)
            for (i in 0 until n) {
                val px = i * dx
                val py = y(wifiHist[i].toFloat())
                wArea.lineTo(px, py)
                if (i == 0) wLine.moveTo(px, py) else wLine.lineTo(px, py)
            }
            wArea.lineTo((n - 1) * dx, h)
            wArea.close()
            drawPath(wArea, wifiFill)
            drawPath(wLine, wifiColor, style = solidStroke)
        }

        // 2) Mobile Data stacked area + stroke (only if Mobile had traffic)
        if (hasCellTraffic) {
            cArea.rewind()
            cLine.rewind()
            for (i in 0 until n) {
                val px = i * dx
                val py = y((wifiHist[i] + cellHist[i]).toFloat())
                if (i == 0) {
                    cArea.moveTo(px, py)
                    cLine.moveTo(px, py)
                } else {
                    cArea.lineTo(px, py)
                    cLine.lineTo(px, py)
                }
            }
            for (i in n - 1 downTo 0) cArea.lineTo(i * dx, y(wifiHist[i].toFloat()))
            cArea.close()
            drawPath(cArea, cellFill)
            drawPath(cLine, cellColor, style = solidStroke)
        }

        // 3) Upload (Tx) dashed line
        if (hasTxTraffic) {
            txPath.rewind()
            for (i in 0 until n) {
                val px = i * dx
                val py = y(txHist[i].toFloat())
                if (i == 0) txPath.moveTo(px, py) else txPath.lineTo(px, py)
            }
            drawPath(txPath, txColor, style = txStroke)
        }
    }
}

private fun fmtSpeedBps(bps: Long): String {
    val kbps = bps / 1024.0
    return when {
        kbps >= 1024.0 -> String.format(Locale.US, "%.1f MB/s", kbps / 1024.0)
        kbps >= 1.0 -> String.format(Locale.US, "%.0f KB/s", kbps)
        bps > 0L -> "$bps B/s"
        else -> "0 KB/s"
    }
}

private fun fmtDataKb(kb: Long): String = when {
    kb >= 1_048_576L -> String.format(Locale.US, "%.1f GB", kb / 1_048_576.0)
    kb >= 1024L -> String.format(Locale.US, "%.0f MB", kb / 1024.0)
    else -> "$kb KB"
}
