/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui.monitor

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Metric
import org.yasvara.pentas.telemetry.NetSnapshot
import org.yasvara.pentas.telemetry.PanelRates
import org.yasvara.pentas.telemetry.TelemetrySnapshot
import org.yasvara.pentas.ui.kit.moved

/**
 * Registry of all telemetry metrics that can be pinned to the 4-slot Monitor strip
 * and expanded into modular detail cards.
 */
enum class MonitorMetric(
    val id: String,
    val shortLabel: String,
    val fullLabel: String,
    @DrawableRes val iconRes: Int,
) {
    FPS("FPS", "FPS", "Frame Rate", R.drawable.sym_speed),
    CPU("CPU", "CPU", "Processor", R.drawable.sym_memory),
    GPU("GPU", "GPU", "Graphics", R.drawable.sym_developer_board),
    RAM("RAM", "RAM", "Memory", R.drawable.sym_dns),
    IO("IO", "I/O", "Storage I/O", R.drawable.sym_storage),
    NET("NET", "NET", "Network", R.drawable.sym_wifi),
    POWER("POWER", "PWR", "Power", R.drawable.sym_bolt);

    /** Maps to legacy [Metric] when applicable so [org.yasvara.pentas.overlay.OverlayState] stays in sync. */
    fun toLegacyMetric(): Metric? = when (this) {
        FPS -> Metric.FPS
        CPU -> Metric.CPU
        GPU -> Metric.GPU
        RAM -> Metric.RAM
        IO, NET, POWER -> null
    }

    companion object {
        const val SLOT_COUNT = 4

        val DEFAULT_SLOTS: List<MonitorMetric> = listOf(FPS, CPU, GPU, RAM)

        fun fromId(id: String): MonitorMetric? = entries.firstOrNull { it.id == id }

        fun fromLegacyMetric(metric: Metric): MonitorMetric = when (metric) {
            Metric.FPS -> FPS
            Metric.CPU -> CPU
            Metric.GPU -> GPU
            Metric.RAM -> RAM
        }
    }
}

/**
 * SharedPreferences store for the user's ordered 4 pinned telemetry slots.
 */
class MonitorPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSlots(): List<MonitorMetric> {
        val raw = prefs.getString(KEY_PINNED_SLOTS, null) ?: return MonitorMetric.DEFAULT_SLOTS
        val parsed = raw.split(',')
            .mapNotNull { MonitorMetric.fromId(it.trim()) }
            .distinct()
            .take(MonitorMetric.SLOT_COUNT)
        if (parsed.size == MonitorMetric.SLOT_COUNT) return parsed
        val merged = parsed.toMutableList()
        for (fallback in MonitorMetric.DEFAULT_SLOTS) {
            if (merged.size >= MonitorMetric.SLOT_COUNT) break
            if (fallback !in merged) merged += fallback
        }
        return merged
    }

    fun saveSlots(slots: List<MonitorMetric>) {
        val sanitized = slots.distinct().take(MonitorMetric.SLOT_COUNT)
        if (sanitized.size != MonitorMetric.SLOT_COUNT) return
        prefs.edit().putString(KEY_PINNED_SLOTS, sanitized.joinToString(",") { it.id }).apply()
    }

    fun resetToDefault(): List<MonitorMetric> {
        prefs.edit().remove(KEY_PINNED_SLOTS).apply()
        return MonitorMetric.DEFAULT_SLOTS
    }

    companion object {
        private const val PREFS_NAME = "pentas_monitor_prefs"
        private const val KEY_PINNED_SLOTS = "pinned_slots"
    }
}

/**
 * Stateful holder for the 4 pinned slots with instant in-memory reordering, duplicate-free swapping,
 * and SharedPreferences persistence.
 */
@Stable
class MonitorSlotState(private val prefs: MonitorPrefs) {
    val slotsFlow: StateFlow<List<MonitorMetric>> = sharedSlots(prefs)

    val slots: List<MonitorMetric>
        @Composable get() = slotsFlow.collectAsState().value

    val currentSlots: List<MonitorMetric>
        get() = slotsFlow.value

    fun swap(fromIndex: Int, toIndex: Int) {
        val cur = sharedFlow.value
        if (fromIndex !in cur.indices || toIndex !in cur.indices || fromIndex == toIndex) return
        sharedFlow.value = cur.moved(fromIndex, toIndex)
    }

    fun commit() {
        prefs.saveSlots(sharedFlow.value)
    }

    /**
     * Places [metric] into [slotIndex]. If [metric] is already pinned in another slot,
     * the two slots are swapped so the 4-slot strip always contains 4 unique metrics.
     */
    fun assignSlot(slotIndex: Int, metric: MonitorMetric) {
        val cur = sharedFlow.value
        if (slotIndex !in cur.indices) return
        val existingIndex = cur.indexOf(metric)
        if (existingIndex == slotIndex) return
        val updated = cur.toMutableList()
        if (existingIndex >= 0) {
            updated[existingIndex] = updated[slotIndex]
        }
        updated[slotIndex] = metric
        sharedFlow.value = updated
        prefs.saveSlots(updated)
    }

    fun reset() {
        sharedFlow.value = prefs.resetToDefault()
    }

    companion object {
        @Volatile private var loaded = false
        private val sharedFlow = MutableStateFlow(MonitorMetric.DEFAULT_SLOTS)

        private fun sharedSlots(prefs: MonitorPrefs): StateFlow<List<MonitorMetric>> {
            if (!loaded) {
                synchronized(this) {
                    if (!loaded) {
                        sharedFlow.value = prefs.loadSlots()
                        loaded = true
                    }
                }
            }
            return sharedFlow.asStateFlow()
        }
    }
}

@Composable
fun rememberMonitorSlotState(): MonitorSlotState {
    val ctx = LocalContext.current
    return remember(ctx) { MonitorSlotState(MonitorPrefs(ctx)) }
}

/** The panel's refresh rates, followed while the caller is on screen. */
@Composable
internal fun rememberPanelRates(): PanelRates {
    val fps = LocalOverlay.current.fps
    return fps.panel.collectAsState(remember { fps.panelRates() }).value
}

// ── Shared formatting helpers ─────────────────────────────────────────────

internal fun ramGb(s: TelemetrySnapshot): Int = ceil(s.ramTotalGb).toInt().coerceAtLeast(1)

internal fun ghz(khz: Long): String = "%.2f".format(khz / 1e6f)

internal fun mem(kb: Long): String =
    if (kb >= 1 shl 20) "%.1f GB".format(kb / 1_048_576f) else "${kb / 1024} MB"

internal fun formatRateKbps(kbps: Float): Pair<String, String> = when {
    kbps >= 1024f -> "%.1f".format(kbps / 1024f) to "MB/s"
    kbps >= 10f -> "${kbps.toInt()}" to "KB/s"
    kbps > 0f -> "%.1f".format(kbps) to "KB/s"
    else -> "0" to "KB/s"
}

internal fun formatSessionKb(kb: Long): String = when {
    kb >= 1_048_576L -> "%.2f GB".format(kb / 1_048_576f)
    kb >= 1024L -> "%.1f MB".format(kb / 1024f)
    else -> "$kb KB"
}

/**
 * A metric's compact headline value and unit, shared by tiles and compact tabs.
 */
internal fun metricHeadline(
    m: MonitorMetric,
    s: TelemetrySnapshot,
    net: NetSnapshot,
    fps: Float,
): Pair<String, String> = when (m) {
    MonitorMetric.FPS -> "${fps.toInt()}" to ""
    MonitorMetric.CPU -> "%.1f".format(s.cpuFreqMaxKhz / 1e6f) to "GHz"
    MonitorMetric.GPU -> "${s.gpuFreqMhz}" to "MHz"
    MonitorMetric.RAM -> "%.1f".format(s.ramUsedGb) to "/ ${ramGb(s)}"
    MonitorMetric.IO -> "%.1f".format(s.io.totalMbps) to "MB/s"
    MonitorMetric.NET -> formatRateKbps(net.rxKbps)
    MonitorMetric.POWER -> "%.1f".format(s.batteryPowerW) to "W"
}
