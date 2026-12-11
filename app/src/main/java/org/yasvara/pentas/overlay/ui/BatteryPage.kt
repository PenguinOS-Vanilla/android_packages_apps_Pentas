/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import android.content.ContentResolver
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yasvara.pentas.thermal.KernelNodeIO
import org.yasvara.pentas.thermal.ThermalNodes
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import java.io.File
import kotlin.math.abs
import org.yasvara.pentas.device.DeviceProfile
import org.yasvara.pentas.device.DeviceProfiles
import org.yasvara.pentas.device.DeviceSupport

private fun tnum(size: TextUnit, weight: Int = 600) =
    num(size, weight).copy(fontFeatureSettings = "tnum")

private data class Pack(
    val capacity: Int,
    val currentUa: Long,
    val voltageUv: Long,
    val cellC: Float,
    val boardC: Float?,
    val boardLabel: String?,
    val full: Long,
    val design: Long,
    val cycles: Int,
    val adapter: String?,
    /** The user's choice (mithermal_bypass_charging), not the node system_server drives from it. */
    val bypassMode: Int,
    val bypassState: Int,
    val bypassDrainMa: Int,
    val cpDieC: Int?,
    val cpFswKhz: Int?,
) {
    val watts get() = abs(currentUa / 1e6f * voltageUv / 1e6f)
    val charging get() = currentUa > 0
    val health get() = if (design > 0) full * 100f / design else 0f
}

private fun uevent(dir: String): Map<String, String> = runCatching {
    File("/sys/class/power_supply/$dir/uevent").readLines().mapNotNull { l ->
        l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it).removePrefix("POWER_SUPPLY_") to l.substring(it + 1) }
    }.toMap()
}.getOrDefault(emptyMap())

/** The gauge reports "unsupported" as a large negative sentinel; reject out-of-band values. */
private fun Map<String, String>.num(k: String, sane: LongRange) = this[k]?.trim()?.toLongOrNull()?.takeIf { it in sane }

private fun readPack(cr: ContentResolver, profile: DeviceProfile): Pack {
    val b = uevent("battery")
    val u = uevent("usb")
    val usbOnline = u["ONLINE"]?.trim() == "1"
    val state = if (DeviceSupport.bypassCharging) {
        KernelNodeIO.read(ThermalNodes.BYPASS_STATE)?.trim()?.split(' ')?.mapNotNull { it.toIntOrNull() }.orEmpty()
    } else emptyList()
    return Pack(
        capacity = b["CAPACITY"]?.trim()?.toIntOrNull() ?: 0,
        currentUa = -(b.num("CURRENT_NOW", -60_000_000L..60_000_000L) ?: 0L),
        voltageUv = b.num("VOLTAGE_NOW", 0L..6_000_000L) ?: 0L,
        cellC = (b.num("TEMP", -500L..1500L) ?: 0L) / 10f,
        // The board thermistor the kernel publishes, found by type: zone numbers differ per device.
        boardC = profile.boardTempPath?.let { KernelNodeIO.readLong(it) }
            ?.let { if (it > 1000L) it / 1000f else it / 10f },
        boardLabel = profile.boardTempLabel,
        full = b.num("CHARGE_FULL", 0L..20_000_000L) ?: 0L,
        design = b.num("CHARGE_FULL_DESIGN", 0L..20_000_000L) ?: 0L,
        cycles = b["CYCLE_COUNT"]?.trim()?.toIntOrNull() ?: 0,
        adapter = if (usbOnline) "%s · %.1f V".format(u["TYPE"] ?: "USB", (u.num("VOLTAGE_NOW", 0L..25_000_000L) ?: 0L) / 1e6) else null,
        bypassMode = if (!DeviceSupport.bypassCharging) ThermalNodes.BYPASS_MODE_OFF
            else Settings.System.getIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, 0, UserHandle.USER_CURRENT),
        bypassState = state.getOrElse(0) { 0 },
        bypassDrainMa = state.getOrElse(1) { 0 },
        cpDieC = if (usbOnline) KernelNodeIO.readInt(ThermalNodes.CP_TDIE)?.takeIf { it in 1..150 } else null,
        cpFswKhz = if (usbOnline) KernelNodeIO.readInt(ThermalNodes.CP_FSW)?.takeIf { it in 100..2000 } else null,
    )
}

@Composable
fun BatteryPage() {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val cr = context.contentResolver
    var pack by remember { mutableStateOf<Pack?>(null) }
    var flow by remember { mutableStateOf(listOf<Float>()) }
    LaunchedEffect(Unit) {
        val profile = withContext(Dispatchers.IO) { DeviceProfiles.get(context) }
        while (true) {
            val p = withContext(Dispatchers.IO) { readPack(cr, profile) }
            pack = p
            val signedW = if (p.watts < 0.005f) 0f else if (p.charging) p.watts else -p.watts
            flow = (flow + signedW).takeLast(90)
            delay(1000)
        }
    }
    SubPage("Battery") {
        val p = pack ?: return@SubPage
        val displayW = if (p.watts < 0.005f) 0f else p.watts
        val sign = when {
            abs(p.currentUa) < 60_000 || displayW == 0f -> ""
            p.charging -> "+"
            else -> "−"
        }
        Block(padding = 12.dp) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${p.capacity}%", style = tnum(30.sp, 620), color = if (p.charging) cs.primary else cs.onSurface)
                Column(Modifier.padding(bottom = 3.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "%s%.2f W".format(sign, displayW),
                        style = tnum(13.sp, 600),
                        color = cs.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        "%.2f A · %.2f V".format(abs(p.currentUa) / 1e6, p.voltageUv / 1e6),
                        style = tnum(11.sp, 500),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(Kit.Gap)) {
                Chip("Cell", "%.1f°".format(p.cellC), p.cellC >= 42f, Modifier.weight(1f))
                Chip(p.boardLabel ?: "Board", p.boardC?.let { "%.1f°".format(it) } ?: "—", false, Modifier.weight(1f))
                Chip("Health", "%.0f%%".format(p.health), p.health in 0.1f..80f, Modifier.weight(1f))
            }
        }
        Block(padding = 10.dp) {
            PowerFlow(flow)
            p.adapter?.let { SettingRow("Adapter", value = it) }
        }
        if (p.bypassMode != ThermalNodes.BYPASS_MODE_OFF) Block(padding = 10.dp) {
            SettingRow("Bypass", value = when (p.bypassMode) {
                ThermalNodes.BYPASS_MODE_FORCE -> "Always"
                ThermalNodes.BYPASS_MODE_GAMES_VIDEO -> "Games + video"
                else -> "Games"
            })
            SettingRow("State", value = when (p.bypassState) {
                ThermalNodes.BYPASS_ST_CP_BYPASS -> "CP Direct (98%)"
                ThermalNodes.BYPASS_ST_ACTIVE -> "Buck Active"
                ThermalNodes.BYPASS_ST_DEFICIT,
                ThermalNodes.BYPASS_ST_ASSIST -> "Assist"
                ThermalNodes.BYPASS_ST_FULL -> "Full"
                else -> "Standby"
            })
            SettingRow("Pack", value = if (p.bypassDrainMa > 0) "−${p.bypassDrainMa} mA" else "+${-p.bypassDrainMa} mA")
            if (p.cpDieC != null || p.cpFswKhz != null) {
                val cpInfo = listOfNotNull(
                    p.cpDieC?.let { "${it}°C" },
                    p.cpFswKhz?.let { "${it} kHz" },
                ).joinToString(" · ")
                SettingRow("Charge pump", value = cpInfo)
            }
        }
        Block(padding = 10.dp) {
            SettingRow("Capacity", value = "%.0f / %.0f mAh".format(p.full / 1000.0, p.design / 1000.0))
            SettingRow("Cycles", value = "${p.cycles}")
        }
    }
}

@Composable
private fun Chip(name: String, value: String, warn: Boolean, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (warn) cs.errorContainer else cs.surfaceContainerHigh, Kit.fast(), label = "chipBg")
    val fg by animateColorAsState(if (warn) cs.onErrorContainer else cs.onSurface, Kit.fast(), label = "chipFg")
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = tnum(13.sp, 620), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(name, style = label(10.sp), color = if (warn) fg.copy(alpha = 0.8f) else cs.onSurfaceVariant, maxLines = 1)
    }
}

/** Power into (+) or out of (−) the pack over the last 90 s; the centre line is 0 W. */
@Composable
private fun PowerFlow(history: List<Float>) {
    val cs = MaterialTheme.colorScheme
    val path = remember { Path() }
    Canvas(Modifier.fillMaxWidth().height(64.dp).padding(vertical = 2.dp)) {
        val mid = size.height / 2
        drawLine(cs.outlineVariant, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        if (history.size < 2) return@Canvas
        val peak = history.maxOf { abs(it) }.coerceAtLeast(0.5f)
        val dx = size.width / (history.size - 1)
        val padY = 3.dp.toPx()
        path.reset()
        history.forEachIndexed { i, v ->
            val y = mid - v / peak * (mid - padY)
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * dx, y)
        }
        drawPath(
            path,
            if (history.last() >= 0f) cs.primary else cs.tertiary,
            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
