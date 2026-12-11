/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.charging.ChargeReadings
import org.yasvara.pentas.charging.ChargingProfileListActivity
import org.yasvara.pentas.charging.ChargingProfileRepository
import org.yasvara.pentas.thermal.KernelNodeIO
import org.yasvara.pentas.thermal.PerfTuner
import org.yasvara.pentas.thermal.ThermalNodes
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.thermal.custom.CustomProfileListActivity
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.Sym
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.theme.PentasTheme
import org.yasvara.pentas.ui.tuning.ClockEditor
import java.util.Locale
import org.yasvara.pentas.device.DeviceProfiles
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.device.PlatformSupport
import org.yasvara.pentas.charging.ChargingCautionDialog
import org.yasvara.pentas.charging.ChargingCautions

/** The system-wide baseline every game starts from: live SoC telemetry, clocks, thermal scene, charging. */
class GlobalActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { PentasTheme { Global(revision = resumeTick.intValue, finish = ::finish) } }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface GlobalDeps {
    fun perf(): PerfTuner
    fun charging(): ChargingProfileRepository
}

private data class GlobalTelemetry(
    val cpuC: Float? = null,
    val gpuC: Float? = null,
    val batteryC: Float? = null,
    val batteryPct: Int? = null,
    val watts: Float? = null,
    val charging: Boolean = false,
)

private val CORE_THERMAL_INDICES = listOf(0, 2, 3, 4, 7, 16)

private fun buildPresetProfile(perf: PerfTuner, ratio: Float): PerfTuner.PerfProfile {
    if (ratio >= 0.999f) return PerfTuner.PerfProfile()
    val clusters = perf.cpuClusters.associate { c ->
        val freqs = c.availableKhz
        val targetMax = if (freqs.size > 1) {
            freqs[((freqs.lastIndex) * ratio).toInt().coerceIn(0, freqs.lastIndex)]
        } else null
        c.policyIndex to PerfTuner.ClusterTuning(
            maxKhz = targetMax?.takeIf { it != c.hwMaxKhz },
        )
    }
    val gpuFreqs = perf.gpuInfo.availableHz
    val gpuMax = if (gpuFreqs.size > 1) {
        gpuFreqs[((gpuFreqs.lastIndex) * ratio).toInt().coerceIn(0, gpuFreqs.lastIndex)]
            .takeIf { it != perf.gpuInfo.hwMaxHz }
    } else null
    return PerfTuner.PerfProfile(clusters = clusters, gpuMaxHz = gpuMax)
}

@Composable
private fun Global(revision: Int, finish: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val cr = ctx.contentResolver
    val haptics = LocalPentasHaptics.current
    val deps = remember { EntryPointAccessors.fromApplication(ctx.applicationContext, GlobalDeps::class.java) }
    val perf = deps.perf()
    val charging = deps.charging()

    var clocks by remember(revision) { mutableStateOf(perf.loadGlobalProfile()) }
    var customClocksOpen by remember { mutableStateOf(!clocks.isDefault) }
    var thermal by remember(revision) {
        mutableIntStateOf(
            ThermalProfiles.canonicalIndex(
                Settings.System.getIntForUser(cr, ThermalProfiles.KEY_THERMAL_PROFILE, 0, UserHandle.USER_CURRENT)
            )
        )
    }
    var curve by remember(revision) { mutableStateOf(charging.getGlobalProfileId()) }
    var bypassMode by remember(revision) {
        mutableIntStateOf(
            Settings.System.getIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, ThermalNodes.BYPASS_MODE_OFF, UserHandle.USER_CURRENT)
        )
    }
    var pendingBypass by remember { mutableStateOf<Int?>(null) }
    var showMoreThermal by remember { mutableStateOf(false) }

    val customJson = remember(revision) {
        Settings.System.getStringForUser(cr, ThermalProfiles.KEY_CUSTOM_PROFILES, UserHandle.USER_CURRENT)
    }
    val allThermalOptions = remember(customJson) { ThermalProfiles.options(customJson) }
    val coreThermalOptions = remember(allThermalOptions) {
        CORE_THERMAL_INDICES.mapNotNull { idx -> allThermalOptions.firstOrNull { it.index == idx } }
    }
    val extraThermalOptions = remember(allThermalOptions) {
        allThermalOptions.filter { it.index !in CORE_THERMAL_INDICES }
    }
    val curves = remember(revision) { charging.loadAll() }
    val hasBypassNode = DeviceSupport.bypassCharging
    val daemon = DeviceSupport.thermalDaemon

    var telemetry by remember { mutableStateOf(GlobalTelemetry()) }
    LaunchedEffect(Unit) {
        // Zones by type, never by number: the numbering differs per device and kernel.
        val profile = withContext(Dispatchers.IO) { DeviceProfiles.get(ctx) }
        fun hottest(paths: List<String>) =
            paths.mapNotNull { KernelNodeIO.readLong(it)?.takeIf { v -> v > 0L } }.maxOrNull()?.let { it / 1000f }
        while (true) {
            telemetry = withContext(Dispatchers.IO) {
                val cpu = hottest(profile.cpuTempPaths)
                val gpu = hottest(profile.gpuTempPaths)
                val chg = ChargeReadings.read()
                GlobalTelemetry(
                    cpuC = cpu,
                    gpuC = gpu,
                    batteryC = chg.cellC,
                    batteryPct = chg.capacity,
                    watts = chg.packWatts,
                    charging = chg.charging,
                )
            }
            delay(1500)
        }
    }

    val isModified = !clocks.isDefault || thermal != 0 || curve != null || bypassMode != ThermalNodes.BYPASS_MODE_OFF
    val activeThermalName = remember(thermal, customJson) { ThermalProfiles.nameOf(thermal, customJson) }
    val activeCurveName = remember(curve, curves) {
        curves.firstOrNull { it.id == curve }?.name ?: "Cool 90W"
    }

    Screen("Global", onBack = finish) {
        // ── Bento 1: Live SoC & Battery Telemetry Header ────────────────────────
        Block(shape = RoundedCornerShape(28.dp), padding = 16.dp) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        if (isModified) "Custom baseline active" else "Stock baseline",
                        style = label(15.sp, 650),
                        color = cs.onSurface,
                    )
                    Text(
                        if (daemon) "$activeThermalName · $activeCurveName" else activeThermalName,
                        style = label(12.sp, 500),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isModified) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(cs.errorContainer)
                            .clickable(role = Role.Button) {
                                haptics.play(HapticToken.WarningAlert)
                                val stock = PerfTuner.PerfProfile()
                                clocks = stock
                                customClocksOpen = false
                                perf.saveGlobalProfile(stock)
                                thermal = 0
                                Settings.System.putIntForUser(cr, ThermalProfiles.KEY_THERMAL_PROFILE, 0, UserHandle.USER_CURRENT)
                                curve = null
                                charging.setGlobalProfileId(null)
                                charging.applyActiveProfile(null)
                                bypassMode = ThermalNodes.BYPASS_MODE_OFF
                                Settings.System.putIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, ThermalNodes.BYPASS_MODE_OFF, UserHandle.USER_CURRENT)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Glyph(R.drawable.sym_restart_alt, cs.onErrorContainer, 15.dp)
                        Text("Reset all", style = label(12.sp, 650), color = cs.onErrorContainer)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TelemetryPill(
                    title = "CPU",
                    value = telemetry.cpuC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "–",
                    sub = if (clocks.isDefault) "Stock" else "Capped",
                    modifier = Modifier.weight(1f),
                )
                TelemetryPill(
                    title = "GPU",
                    value = telemetry.gpuC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "–",
                    sub = if (clocks.gpuMaxHz == null && clocks.gpuMinHz == null) "Stock" else "Custom",
                    modifier = Modifier.weight(1f),
                )
                TelemetryPill(
                    title = "Battery",
                    value = telemetry.batteryC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "–",
                    sub = buildString {
                        telemetry.batteryPct?.let { append("$it%") }
                        if (telemetry.charging && telemetry.watts != null) {
                            if (isNotEmpty()) append(" · ")
                            append(String.format(Locale.US, "%.0fW", telemetry.watts))
                        }
                        if (isEmpty()) append("Idle")
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // ── Bento 2: Collapsible Clock Envelope ─────────────────────────────────
        Section("Clock envelope")
        Block(shape = RoundedCornerShape(24.dp), padding = 14.dp) {
            Segmented(
                options = listOf("Stock Auto" to false, "Custom Limits" to true),
                selected = customClocksOpen,
                onSelect = { custom ->
                    customClocksOpen = custom
                    if (!custom && !clocks.isDefault) {
                        val stock = PerfTuner.PerfProfile()
                        clocks = stock
                        perf.saveGlobalProfile(stock)
                    }
                },
                height = 38.dp,
            )
            if (!customClocksOpen) {
                Text(
                    "Hardware frequency tables are unlocked and governed by the active thermal profile.",
                    style = label(12.sp, 450),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                )
            }
            AnimatedVisibility(
                visible = customClocksOpen,
                enter = expandVertically(Kit.default()) + fadeIn(Kit.fast()),
                exit = shrinkVertically(Kit.default()) + fadeOut(Kit.fast()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PresetChip("Eco 70%", Modifier.weight(1f)) {
                            val next = buildPresetProfile(perf, 0.70f)
                            clocks = next
                            perf.saveGlobalProfile(next)
                        }
                        PresetChip("Balanced 85%", Modifier.weight(1f)) {
                            val next = buildPresetProfile(perf, 0.85f)
                            clocks = next
                            perf.saveGlobalProfile(next)
                        }
                        PresetChip("Max Stock", Modifier.weight(1f)) {
                            val next = PerfTuner.PerfProfile()
                            clocks = next
                            perf.saveGlobalProfile(next)
                        }
                    }
                    ClockEditor(perf, clocks) {
                        clocks = it
                        perf.saveGlobalProfile(it)
                    }
                }
            }
        }

        // ── Bento 3: Thermal Scene Picker (2-Column Quick Grid + Accordion) ─────
        Section("Thermal scene")
        Block(shape = RoundedCornerShape(24.dp), padding = 12.dp) {
            coreThermalOptions.chunked(2).forEach { pair ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    pair.forEach { option ->
                        val selected = option.index == thermal
                        val bg by animateColorAsState(
                            if (selected) cs.primary else cs.surfaceContainerHigh,
                            label = "th_bg",
                        )
                        val fg = if (selected) cs.onPrimary else cs.onSurface
                        Row(
                            Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(bg)
                                .clickable(role = Role.RadioButton) {
                                    haptics.play(HapticToken.ChipSelect)
                                    thermal = option.index
                                    Settings.System.putIntForUser(
                                        cr, ThermalProfiles.KEY_THERMAL_PROFILE, option.index, UserHandle.USER_CURRENT
                                    )
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                option.name,
                                style = label(13.sp, if (selected) 650 else 500),
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(Sym.Check, null, tint = fg, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            if (extraThermalOptions.isNotEmpty()) {
                val activeInExtra = extraThermalOptions.any { it.index == thermal }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (activeInExtra) cs.secondaryContainer else cs.surfaceContainerHigh)
                        .clickable {
                            haptics.play(HapticToken.TapLight)
                            showMoreThermal = !showMoreThermal
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (activeInExtra) "More & custom · $activeThermalName"
                        else "More & custom profiles (${extraThermalOptions.size})",
                        style = label(12.5.sp, 600),
                        color = if (activeInExtra) cs.onSecondaryContainer else cs.onSurfaceVariant,
                    )
                    Glyph(
                        if (showMoreThermal) R.drawable.sym_close else R.drawable.sym_expand_more,
                        if (activeInExtra) cs.onSecondaryContainer else cs.onSurfaceVariant,
                        18.dp,
                    )
                }

                AnimatedVisibility(
                    visible = showMoreThermal,
                    enter = expandVertically(Kit.default()) + fadeIn(Kit.fast()),
                    exit = shrinkVertically(Kit.default()) + fadeOut(Kit.fast()),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        extraThermalOptions.forEachIndexed { i, o ->
                            ListItem(
                                title = o.name,
                                shape = Kit.connected(i, extraThermalOptions.size, 16.dp, 5.dp),
                                modifier = Modifier.height(48.dp),
                                selected = o.index == thermal,
                                trailing = if (o.index == thermal) ({ Icon(Sym.Check, null, tint = cs.onSecondaryContainer) }) else null,
                                onClick = {
                                    thermal = o.index
                                    Settings.System.putIntForUser(
                                        cr, ThermalProfiles.KEY_THERMAL_PROFILE, o.index, UserHandle.USER_CURRENT
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
        if (daemon) NavRow(Sym.Add, "Custom thermal profiles", null, 0, 1) { CustomProfileListActivity.start(ctx) }

        // ── Bento 4: Charging Curve & 4-Mode Smart Bypass ───────────────────────
        // Bypass needs a writable bypass node; charging curves need the Yasvara thermal daemon.
        if (hasBypassNode || daemon) Section("Charging & smart bypass")
        if (hasBypassNode) {
            Block(shape = RoundedCornerShape(24.dp), padding = 14.dp) {
                Text("Bypass charging", style = label(14.sp, 650), color = cs.onSurface)
                Text(
                    when (bypassMode) {
                        ThermalNodes.BYPASS_MODE_AUTO -> "Power routes directly to the SoC while playing games."
                        ThermalNodes.BYPASS_MODE_GAMES_VIDEO -> "Bypass activates during games and video playback."
                        ThermalNodes.BYPASS_MODE_FORCE -> "Always route adapter power directly to the SoC."
                        else -> "Normal battery charging."
                    },
                    style = label(12.sp, 450),
                    color = cs.onSurfaceVariant,
                )
                Segmented(
                    // Games + video needs system_server's video sessions.
                    options = listOfNotNull(
                        "Off" to ThermalNodes.BYPASS_MODE_OFF,
                        "Games" to ThermalNodes.BYPASS_MODE_AUTO,
                        ("Video" to ThermalNodes.BYPASS_MODE_GAMES_VIDEO).takeIf { PlatformSupport.pentasService },
                        "Always" to ThermalNodes.BYPASS_MODE_FORCE,
                    ),
                    selected = bypassMode.takeIf { PlatformSupport.pentasService || it != ThermalNodes.BYPASS_MODE_GAMES_VIDEO }
                        ?: ThermalNodes.BYPASS_MODE_AUTO,
                    onSelect = { next ->
                        if (ChargingCautions.turnsBypassOn(bypassMode, next)) {
                            pendingBypass = next
                        } else {
                            bypassMode = next
                            Settings.System.putIntForUser(
                                cr, ThermalProfiles.KEY_BYPASS_CHARGING, next, UserHandle.USER_CURRENT
                            )
                        }
                    },
                    height = 38.dp,
                )
            }
            pendingBypass?.let { next ->
                ChargingCautionDialog(
                    title = ChargingCautions.BYPASS_TITLE,
                    text = ChargingCautions.BYPASS_TEXT,
                    onConfirm = {
                        pendingBypass = null
                        bypassMode = next
                        Settings.System.putIntForUser(
                            cr, ThermalProfiles.KEY_BYPASS_CHARGING, next, UserHandle.USER_CURRENT
                        )
                    },
                    onDismiss = { pendingBypass = null },
                )
            }
        }

        val ids = listOf<String?>(null) + curves.map { it.id }
        if (daemon) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ids.forEachIndexed { i, id ->
                ListItem(
                    title = curves.firstOrNull { it.id == id }?.name ?: "Cool 90W (Default)",
                    shape = Kit.connected(i, ids.size + 1, 24.dp, 6.dp),
                    modifier = Modifier.height(52.dp),
                    selected = id == curve,
                    trailing = if (id == curve) ({ Icon(Sym.Check, null, tint = cs.onSecondaryContainer) }) else null,
                    onClick = {
                        curve = id
                        charging.setGlobalProfileId(id)
                        charging.applyActiveProfile(null)
                    },
                )
            }
            NavRow(Sym.Add, "Charging curves", null, ids.size, ids.size + 1) { ChargingProfileListActivity.start(ctx) }
        }
    }
}

@Composable
private fun TelemetryPill(title: String, value: String, sub: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(cs.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = label(11.sp, 600), color = cs.onSurfaceVariant)
        Text(value, style = num(18.sp, 700), color = cs.onSurface, maxLines = 1)
        Text(sub, style = label(10.5.sp, 500), color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PresetChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    Box(
        modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(cs.surfaceContainerHigh)
            .clickable(role = Role.Button) {
                haptics.play(HapticToken.ChipSelect)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = label(12.sp, 600), color = cs.onSurface, maxLines = 1)
    }
}
