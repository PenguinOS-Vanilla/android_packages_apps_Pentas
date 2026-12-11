/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yasvara.pentas.audio.DolbyBridge
import org.yasvara.pentas.audio.DolbyProfileClient
import org.yasvara.pentas.data.AngleDriver
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.RenderResolutionState
import org.yasvara.pentas.data.encodeRenderScale
import org.yasvara.pentas.thermal.PerfTuner
import org.yasvara.pentas.touch.GameTouchModeManager
import org.yasvara.pentas.touch.RateMeter
import org.yasvara.pentas.touch.TouchDebuggerActivity
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.RangeSlider
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.Slider
import org.yasvara.pentas.ui.kit.SwitchRow
import org.yasvara.pentas.ui.kit.Sym
import org.yasvara.pentas.ui.kit.Tag
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.yasvara.pentas.device.PlatformSupport
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import org.yasvara.pentas.ui.kit.Kit

private fun factor(f: Float): String =
    if (abs(f - 1f) < 0.001f) "1.0" else "%.2f".format(f).trimEnd('0').trimEnd('.').let { if ('.' in it) it else "$it.0" }

private val SSAA = listOf(1.25f, 1.5f, 2f)
// Stops of the slider below, named as upscalers name them.
private val RENDER_PRESETS = listOf(
    "Native" to 1f, "Quality" to 0.75f, "Balanced" to 0.65f, "Performance" to 0.5f, "Ultra" to 0.35f,
)
private const val ALIH_TARGET = "alih_target_language"

@Composable fun LiveTag() = Tag("Live")
@Composable fun RestartTag() = Tag("Restart", warn = true)
/** How far a feature reaches into the game, for its anti-cheat: nothing, its memory, its code. */
@Composable fun SafeTag() = Tag("Safe")
@Composable fun CautionTag() = Tag("Caution", warn = true)
@Composable fun RiskTag() = Tag("Risk", risk = true)

// ── graphics ──────────────────────────────────────────────────────────────

@Composable
fun GraphicsEditor(pkg: String, game: Boolean = true) {
    val t = rememberTuning()
    val ctx = LocalContext.current
    val perApp = t.perApp()
    val scope = rememberCoroutineScope()
    var resolution by remember(pkg) { mutableStateOf<RenderResolutionState?>(null) }
    var scale by remember(pkg) { mutableFloatStateOf(1f) }
    var applying by remember(pkg) { mutableStateOf(false) }
    var resolutionError by remember(pkg) { mutableStateOf<String?>(null) }
    val screen = remember {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        max(b.width(), b.height()) to min(b.width(), b.height())
    }
    LaunchedEffect(pkg, game) {
        if (game) {
            val state = withContext(Dispatchers.IO) { perApp.resolutionState(pkg) }
            resolution = state
            scale = state.scale
        }
    }
    // GameManager calls are binder calls: apply off main, then show what actually took.
    fun commit(f: Float) {
        val max = resolution?.max ?: 1f
        if (resolution?.available != true || applying) return
        applying = true
        scope.launch {
            val (applied, state) = withContext(Dispatchers.IO) {
                perApp.setResolution(pkg, encodeRenderScale(f, max)) to perApp.resolutionState(pkg)
            }
            resolution = state
            scale = state.scale
            resolutionError = if (applied) null else "Couldn't apply render resolution. Try again."
            applying = false
        }
    }

    if (game) Block(padding = 10.dp) {
        val state = resolution
        val ready = state?.available == true && !applying
        SettingRow("Render resolution", tag = {
            when {
                state == null -> Tag("Checking")
                !state.available -> Tag("Unavailable", warn = true)
                applying -> Tag("Applying")
                state.live -> LiveTag()
                else -> RestartTag()
            }
        }, value = "%.2f×".format(scale))
        if (state?.available == true) {
            ScaleFigure(scale, screen)
            Segmented(
                RENDER_PRESETS,
                selected = RENDER_PRESETS.firstOrNull { abs(it.second - scale) < 0.005f }?.second ?: 0f,
                onSelect = { if (ready) commit(it) },
            )
        }
        Slider(min(scale, 1f), { scale = it }, range = 0.25f..1f, steps = 14, onCommit = ::commit,
            description = "Render resolution", enabled = ready)
        // Supersampling needs PentasService; GameManager only scales down.
        if (state != null && state.max > 1f) {
            SettingRow("Supersampling") {}
            Segmented(
                listOf("Off" to 1f) + SSAA.map { "${factor(it)}×" to it },
                selected = SSAA.firstOrNull { it == scale } ?: 1f,
                onSelect = { if (ready && (it > 1f || scale > 1f)) commit(it) },
            )
        }
        Text(
            resolutionError ?: state?.unavailableReason
                ?: if (state?.live == true) "Changes game rendering detail, not screen resolution."
                else "Changes game rendering detail, not screen resolution. Fully close and reopen the game to apply.",
            style = label(11.sp),
            color = if (resolutionError == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
    }
    // Upscale, texture and shading run in framefx.
    val framefx = PlatformSupport.framefx
    if (game && framefx) UpscaleEditor(pkg)
    if (game && framefx) TextureEditor(pkg)
    if (game && framefx) ShadingEditor(pkg)
    Block(padding = 10.dp) {
        var style by remember(pkg) { mutableIntStateOf(t.perApp().displayStyle(pkg)) }
        SettingRow("Display color", tag = { LiveTag() })
        Segmented(
            listOf("Original" to 0, "Vivid" to 1, "Saturated" to 2, "P3" to 3, "sRGB" to 4),
            selected = style, onSelect = { style = it; t.perApp().setDisplayStyle(pkg, it) },
        )
    }
    // The DSPP switches are applied by Yasvara's system_server.
    if (PlatformSupport.pentasService) Block(padding = 10.dp) {
        var gameContrast by remember(pkg) { mutableStateOf(t.perApp().dfGameContrast(pkg)) }
        var sdr2Hdr by remember(pkg) { mutableStateOf(t.perApp().dfSdr2Hdr(pkg)) }
        SettingRow("DisplayFeature (DSPP)", tag = { LiveTag() })
        if (game) {
            SwitchRow(
                "GameContrast",
                gameContrast,
                { gameContrast = it; t.perApp().setDfGameContrast(pkg, it) },
            )
        }
        SwitchRow(
            "SDR → HDR",
            sdr2Hdr,
            { sdr2Hdr = it; t.perApp().setDfSdr2Hdr(pkg, it) },
        )
        Text(
            "Hardware DSPP pipeline with zero GPU overhead (independent of Vulkan Kelir shaders).",
            style = label(11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!game) return
    if (framefx) {
        LepasEditor(pkg)
        LuwesEditor(pkg)
        TranslateEditor(pkg)
    }
    Section("Advanced")
    Block(padding = 10.dp) {
        val angle = t.angle()
        if (angle.available) {
            var api by remember(pkg) { mutableStateOf(angle.get(pkg)) }
            SettingRow("GLES driver", tag = { RestartTag() })
            Segmented(
                listOf("Default" to AngleDriver.DEFAULT, "ANGLE" to AngleDriver.ANGLE, "Native" to AngleDriver.NATIVE),
                selected = api, onSelect = { api = it; angle.set(pkg, it) },
            )
        }
        var gpuComp by remember(pkg) { mutableStateOf(t.perApp().gpuComposition(pkg)) }
        SwitchRow("GPU composition", gpuComp, { gpuComp = it; t.perApp().setGpuComposition(pkg, it) }, tag = { LiveTag() })
    }
}

/** Alih: the game's text in another language, in the game's own draws. Needs Vulkan, so ANGLE for GLES. */
@Composable
private fun TranslateEditor(pkg: String) {
    val t = rememberTuning()
    val resolver = LocalContext.current.contentResolver
    val luwes = t.luwes()
    val angle = t.angle()
    var on by remember(pkg) { mutableStateOf(luwes.lapis(pkg).textTap) }
    var target by remember { mutableStateOf(Settings.Global.getString(resolver, ALIH_TARGET).orEmpty()) }
    Block(padding = 10.dp) {
        SwitchRow("Translate text", on, { want ->
            if (luwes.setTextTap(pkg, want)) {
                on = want
                if (want && angle.available && angle.get(pkg) == AngleDriver.DEFAULT) {
                    angle.set(pkg, AngleDriver.ANGLE)
                }
            }
        }, tag = { RestartTag() })
        if (on) {
            Segmented(
                listOf("System" to "", "Indonesian" to "id", "English" to "en", "Japanese" to "ja"),
                selected = target,
                onSelect = { target = it; Settings.Global.putString(resolver, ALIH_TARGET, it) },
            )
            Text("Replaces text in the game. On-screen text goes to Google Translate. Off for online competitive games.",
                style = label(11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Screen and drawn buffer as nested rectangles, sized to scale. */
@Composable
private fun ScaleFigure(scale: Float, screen: Pair<Int, Int>) {
    val cs = MaterialTheme.colorScheme
    val (w, h) = screen
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.height(54.dp).fillMaxWidth(0.42f).clip(RoundedCornerShape(6.dp))
            .border(1.5.dp, cs.outline, RoundedCornerShape(6.dp)), contentAlignment = Alignment.TopStart) {
            val s = scale.coerceAtMost(1f)
            Box(Modifier.fillMaxWidth(s).fillMaxHeight(s).clip(RoundedCornerShape(4.dp)).background(cs.primary.copy(alpha = 0.55f)))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Screen  ${w}×$h", style = num(11.sp, 500), color = cs.onSurfaceVariant)
            Text("Drawn  ${(w * scale).roundToInt()}×${(h * scale).roundToInt()}", style = num(11.sp, 600), color = cs.onSurface)
        }
    }
}

// ── clocks ────────────────────────────────────────────────────────────────

/** Per-game clocks: own limits or the global baseline. */
@Composable
fun GameClocks(pkg: String) {
    val perf = rememberTuning().perf()
    var scope by remember(pkg) { mutableIntStateOf(perf.clockScope(pkg)) }
    var profile by remember(pkg) { mutableStateOf(perf.loadProfile(pkg) ?: PerfTuner.PerfProfile()) }
    var pendingScope by remember(pkg) { mutableIntStateOf(scope) }
    var confirmScope by remember(pkg) { mutableStateOf(false) }
    var tuningAvailable by remember(perf) { mutableStateOf(false) }
    val (perfHelpActive, onPerfHelp) = rememberPreviewHelp(
        TunerPreviewSpec.Perf(globalScope = scope == PerfTuner.ClockScope.GLOBAL),
    )
    // Choosing a scope only matters where Pentas can set some clock at all.
    if (tuningAvailable) Block(padding = 10.dp) {
        SettingRow("Clock scope", tag = { LiveTag() }, helpActive = perfHelpActive, onHelp = onPerfHelp)
        Segmented(
            listOf("This game" to PerfTuner.ClockScope.PER_APP, "Global" to PerfTuner.ClockScope.GLOBAL),
            selected = scope, onSelect = {
                if (scope != it) {
                    pendingScope = it
                    confirmScope = true
                }
            },
        )
    }
    if (confirmScope && tuningAvailable) ClockWarningCard(
        title = if (pendingScope == PerfTuner.ClockScope.GLOBAL) "Use global clocks for this game?" else "Use this game's clocks?",
        message = if (pendingScope == PerfTuner.ClockScope.GLOBAL) {
            "This game will follow global CPU and GPU limits. Thermal control may adjust clocks dynamically during gameplay."
        } else {
            "This game will use custom clock limits instead of the global baseline. Custom frequencies may affect battery life, thermals, or frame pacing."
        },
        confirmLabel = if (pendingScope == PerfTuner.ClockScope.GLOBAL) "Use global" else "Use game limits",
        onConfirm = {
            scope = pendingScope
            perf.setClockScope(pkg, pendingScope)
            confirmScope = false
        },
        onDismiss = { confirmScope = false },
    )
    val global = scope == PerfTuner.ClockScope.GLOBAL
    ClockEditor(
        perf, if (global) perf.loadGlobalProfile() else profile, editable = !global,
        warningKey = pkg,
        onAvailabilityChanged = { tuningAvailable = it },
        onCommit = { profile = it; perf.saveProfileFor(pkg, it) },
    )
}

/**
 * Min/max clock per CPU cluster and GPU, snapped to the kernel tables.
 *
 * Manual tuning sits behind a switch with a one-time warning per [warningKey], and the first
 * limit applied asks for confirmation. A saved custom profile is still applied in game, so it
 * counts as enabled even if it predates the switch. Going back to stock never asks.
 */
@Composable
fun ClockEditor(
    perf: PerfTuner,
    profile: PerfTuner.PerfProfile,
    editable: Boolean = true,
    warningKey: Any = "global",
    onAvailabilityChanged: (Boolean) -> Unit = {},
    onCommit: (PerfTuner.PerfProfile) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val context = LocalContext.current
    val perfPrefs = remember(context) { context.getSharedPreferences("perf_tuner_ui", Context.MODE_PRIVATE) }
    val scopeKey = warningKey.toString()
    var tuningEnabled by remember(scopeKey, profile) {
        mutableStateOf(perfPrefs.getBoolean("manual_tuning_$scopeKey", false) || !profile.isDefault)
    }
    var showEnableCaution by remember { mutableStateOf(false) }
    var draftProfile by remember(profile) { mutableStateOf(profile) }
    var showClockConfirmation by remember { mutableStateOf(false) }
    var clockWarningAcknowledged by remember(warningKey) { mutableStateOf(false) }
    var live by remember { mutableStateOf(emptyMap<Int, Long>()) }
    var gpuCap by remember { mutableLongStateOf(0L) }
    // Write access changes only with the ROM or SELinux policy: probe on entry and on resume,
    // not on a timer, so denied nodes are not reopened every few seconds.
    var probe by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { probe++ }
    var writableCpu by remember { mutableStateOf<Map<Int, Boolean>?>(null) }
    var writableGpu by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(perf, probe) {
        val (cpu, gpu) = withContext(Dispatchers.IO) {
            perf.cpuClusters.associate { it.policyIndex to perf.canTuneCpuRange(it) } to perf.canTuneGpuRange()
        }
        writableCpu = cpu
        writableGpu = gpu
    }
    val gpu = perf.gpuInfo
    val cpuRanges = perf.cpuClusters.filter { it.availableKhz.size > 1 }
    val hasGpuRange = gpu.availableHz.size > 1
    val tuningAvailable = writableCpu?.let { w -> cpuRanges.any { w[it.policyIndex] == true } } == true ||
        (hasGpuRange && writableGpu == true)
    LaunchedEffect(tuningAvailable) {
        if (!tuningAvailable) {
            draftProfile = profile
            showClockConfirmation = false
            showEnableCaution = false
        }
        onAvailabilityChanged(tuningAvailable)
    }
    LaunchedEffect(Unit) {
        while (true) {
            val (cpuLive, gpuLive) = withContext(Dispatchers.IO) {
                perf.cpuClusters.associate { it.policyIndex to perf.cpuLiveMaxKhz(it) } to perf.gpuLiveMaxHz()
            }
            live = cpuLive
            gpuCap = gpuLive
            delay(1500)
        }
    }

    fun applyClockChange(updated: PerfTuner.PerfProfile) {
        draftProfile = updated
        if (!clockWarningAcknowledged) showClockConfirmation = true else onCommit(updated)
    }

    // Going back to stock needs no warning, and must not be left half done by a Cancel.
    fun disableTuning() {
        tuningEnabled = false
        perfPrefs.edit().putBoolean("manual_tuning_$scopeKey", false).apply()
        draftProfile = PerfTuner.PerfProfile()
        showClockConfirmation = false
        onCommit(PerfTuner.PerfProfile())
    }

    if (tuningAvailable && editable) {
        Block(padding = 10.dp) {
            SwitchRow(
                "Manual clock tuning",
                tuningEnabled,
                onChange = { enable -> if (enable) showEnableCaution = true else disableTuning() },
                tag = { if (tuningEnabled) Tag("Active", warn = true) else Tag("Default (Safe)") },
            )
        }
        Text(
            if (tuningEnabled) {
                "Caution: Manual tuning active. If you encounter thermal throttling, battery drain, or stutters, toggle off to revert to stock defaults."
            } else {
                "Hardware frequencies are managed automatically by the kernel. Enable above to configure manual clock boundaries at your own risk."
            },
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = label(11.sp),
            color = if (tuningEnabled) cs.error else cs.onSurfaceVariant,
        )
    }
    val canEdit = editable && tuningEnabled
    if (cpuRanges.isNotEmpty()) Block(padding = 10.dp) {
        cpuRanges.forEach { c ->
            val t = draftProfile.clusters[c.policyIndex] ?: PerfTuner.ClusterTuning()
            ClockRange(
                c.name, c.availableKhz, t.minKhz ?: c.hwMinKhz, t.maxKhz ?: c.hwMaxKhz, live[c.policyIndex] ?: 0L,
                canEdit, writableCpu?.get(c.policyIndex), format = { "%.2f".format(it / 1e6) }, unit = "GHz",
            ) { lo, hi ->
                val tuned = t.copy(minKhz = lo.takeIf { it != c.hwMinKhz }, maxKhz = hi.takeIf { it != c.hwMaxKhz })
                applyClockChange(draftProfile.copy(clusters = draftProfile.clusters + (c.policyIndex to tuned)))
            }
        }
    }
    if (hasGpuRange) Block(padding = 10.dp) {
        ClockRange(
            "GPU", gpu.availableHz, draftProfile.gpuMinHz ?: gpu.hwMinHz, draftProfile.gpuMaxHz ?: gpu.hwMaxHz, gpuCap,
            canEdit, writableGpu, format = { "${it / 1_000_000}" }, unit = "MHz",
        ) { lo, hi ->
            applyClockChange(draftProfile.copy(
                gpuMinHz = lo.takeIf { it != gpu.hwMinHz },
                gpuMaxHz = hi.takeIf { it != gpu.hwMaxHz },
            ))
        }
    }
    val readOnly = writableCpu?.let { w -> cpuRanges.any { w[it.policyIndex] == false } } == true ||
        (hasGpuRange && writableGpu == false)
    if (readOnly) Text(
        "This kernel doesn't let Pentas set some of these clocks. They show the live limit instead.",
        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        style = label(11.sp),
        color = cs.onSurfaceVariant,
    )
    if (editable && tuningAvailable && (!draftProfile.isDefault || tuningEnabled)) Text(
        "Reset to stock and disable",
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
            haptics.play(HapticToken.WarningAlert)
            disableTuning()
        }.padding(8.dp),
        style = label(12.sp, 600), color = cs.error,
    )
    if (showEnableCaution && tuningAvailable) ClockWarningCard(
        title = "Caution: Performance Tuning",
        message = "Manual CPU and GPU clock control is intended for advanced users only.\n\nAltering frequency limits beyond stock configurations can cause thermal throttling, rapid battery drain, app crashes, or unexpected reboots.\n\nProceed at your own risk. You can disable this toggle at any time to immediately restore stock hardware scaling.",
        confirmLabel = "Enable at own risk",
        onConfirm = {
            tuningEnabled = true
            perfPrefs.edit().putBoolean("manual_tuning_$scopeKey", true).apply()
            clockWarningAcknowledged = true
            showEnableCaution = false
        },
        onDismiss = { showEnableCaution = false },
    )
    if (showClockConfirmation && tuningAvailable) ClockWarningCard(
        title = "Apply clock limits?",
        message = "Custom frequency limits can increase temperature and power draw or reduce stability. Default clocks are recommended for optimal efficiency.",
        confirmLabel = "Apply limits",
        onConfirm = {
            clockWarningAcknowledged = true
            showClockConfirmation = false
            onCommit(draftProfile)
        },
        onDismiss = {
            draftProfile = profile
            showClockConfirmation = false
        },
    )
}

/** An inline confirmation: a caution (error tint) when [title] says so, otherwise a plain question. */
@Composable
internal fun ClockWarningCard(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val isCaution = title.contains("Caution", ignoreCase = true)
    Block(
        modifier = Modifier.border(
            1.dp,
            if (isCaution) cs.error.copy(alpha = 0.5f) else cs.primary.copy(alpha = 0.35f),
            RoundedCornerShape(Kit.Card),
        ),
        color = cs.surfaceContainerHigh,
        padding = 14.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = if (isCaution) Sym.Info else Sym.Speed,
                contentDescription = null,
                tint = if (isCaution) cs.error else cs.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(title, style = label(15.sp, 650), color = if (isCaution) cs.error else cs.onSurface)
        }
        Text(message, style = label(12.5.sp), color = cs.onSurfaceVariant, lineHeight = 18.sp)
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { haptics.play(HapticToken.ChipSelect); onDismiss() },
                colors = ButtonDefaults.textButtonColors(contentColor = cs.onSurfaceVariant),
            ) {
                Text("Cancel", style = label(13.sp, 600))
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { haptics.play(HapticToken.WarningAlert); onConfirm() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isCaution) cs.error else cs.primary,
                    contentColor = if (isCaution) cs.onError else cs.onPrimary,
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(confirmLabel, style = label(13.sp, 600))
            }
        }
    }
}

/** One clock domain: floor and ceiling over [table]; a tag shows a lower live ceiling. */
@Composable
private fun ClockRange(
    name: String,
    table: List<Long>,
    min: Long,
    max: Long,
    liveCap: Long,
    editable: Boolean,
    /** Whether both ends of the range can be written; null while that is still being checked. */
    accessGranted: Boolean?,
    format: (Long) -> String,
    unit: String,
    onCommit: (Long, Long) -> Unit,
) {
    if (table.size < 2) return
    if (accessGranted != true) {
        SettingRow(name,
            value = liveCap.takeIf { it > 0L }?.let { "${format(it)} $unit" } ?: "Automatic",
            tag = { Tag(if (accessGranted == null) "Checking" else "Read-only") })
        return
    }
    // Saved bounds may be crossed or outside today's table; order and clamp them.
    val initial = remember(name, min, max, table) { clockRangeIndices(table, min, max) }
    var lo by remember(name, min, max, table) { mutableIntStateOf(initial.first) }
    var hi by remember(name, min, max, table) { mutableIntStateOf(initial.second) }
    val ceiling = liveCap.takeIf { it in 1 until table[hi] }
    SettingRow(name, value = "${format(table[lo])} – ${format(table[hi])} $unit",
        tag = ceiling?.let { { Tag(format(it), warn = true) } })
    RangeSlider(
        lo, hi, table.size,
        onChange = { a, b -> if (editable) { lo = a; hi = b } },
        onCommit = { a, b -> if (editable) onCommit(table[a], table[b]) },
        marker = ceiling?.let { table.indexOfNearest(it) },
    )
}

private fun List<Long>.indexOfNearest(v: Long): Int = indices.minByOrNull { abs(this[it] - v) } ?: 0

// ── touch ─────────────────────────────────────────────────────────────────

@Composable
fun TouchEditor(
    pkg: String,
    pad: Boolean,
    onPadTouching: (Boolean) -> Unit = {},
) {
    val touch = rememberTuning().touch()
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    var scanRate by remember(pkg) { mutableIntStateOf(touch.scanRateHz(pkg)) }
    val transport = touch.activeTransport.value
    if (pad) Block(padding = 6.dp) {
        TouchPad(
            targetHz = scanRate,
            transport = transport,
            onPadTouching = onPadTouching,
        )
    }
    Block(padding = 6.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cs.primaryContainer.copy(alpha = 0.22f))
                .clickable {
                    haptics.play(HapticToken.ChipSelect)
                    TouchDebuggerActivity.start(ctx, pkg)
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Sym.TouchApp,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Touch Lab 2.0", style = label(13.sp, 700), color = cs.onSurface)
                    Tag("16K", warn = true)
                }
                Text(
                    "Jitter, linearity, stall & 18×39 edge coverage",
                    style = label(11.sp),
                    color = cs.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Sym.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    // Without the HAL only the driver's boost switch is left, and nothing reports the live rate.
    if (!touch.isAvailable && touch.supportsSuperReport) Block(padding = 10.dp) {
        var on by remember(pkg) { mutableStateOf(touch.superReport(pkg)) }
        SwitchRow("Super touch", on, { on = it; touch.setSuperReport(pkg, it) }, tag = { LiveTag() })
    }
    if (touch.isAvailable) Block(padding = 10.dp) {
        var damping by remember(pkg) { mutableIntStateOf(touch.thpDamping(pkg)) }
        var dspProfile by remember(pkg) { mutableStateOf(touch.thpProfile(pkg)) }
        var ossSupported by remember { mutableStateOf(true) }
        LaunchedEffect(touch.isAvailable) {
            ossSupported = withContext(Dispatchers.IO) { touch.supportsOssThpInterpolation }
        }
        LaunchedEffect(scanRate) { touch.refreshReportRate() }
        val selectedOpt = GameTouchModeManager.ScanRateOption.fromHz(scanRate)
        SettingRow(
            "Scan rate",
            value = "${touch.reportRateHz.intValue} Hz",
            tag = { LiveTag() },
        )
        Segmented(
            listOf(
                "60" to 60,
                "120" to 120,
                "240 Raw" to 240,
                "480 2×" to 480,
            ),
            selected = scanRate.takeIf { it <= 480 },
            onSelect = { scanRate = it; touch.setScanRateHz(pkg, it) },
        )
        SettingRow(
            "OSS THP interpolation",
            value = if (scanRate in 720..1920) selectedOpt.fullLabel else null,
            tag = { Tag("OSS", warn = false) },
        )
        Segmented(
            listOf(
                "720 3×" to 720,
                "960 4×" to 960,
                "1000" to 1000,
                "1920 8×" to 1920,
            ),
            selected = scanRate.takeIf { it in 720..1920 },
            onSelect = { scanRate = it; touch.setScanRateHz(pkg, it) },
        )
        SettingRow(
            "Ultra THP · 16K",
            value = if (scanRate >= 3840) selectedOpt.fullLabel else null,
            tag = {
                Tag(
                    if (transport == GameTouchModeManager.TRANSPORT_SHM) "SHM" else "Exp",
                    warn = true,
                )
            },
        )
        Segmented(
            listOf(
                "4K 16×" to 3840,
                "8K 32×" to 7680,
                "16K 64×" to 15360,
            ),
            selected = scanRate.takeIf { it >= 3840 },
            onSelect = { scanRate = it; touch.setScanRateHz(pkg, it) },
        )
        SettingRow("DSP profile", tag = { LiveTag() })
        Segmented(
            GameTouchModeManager.ThpDspProfile.entries.map { it.label to it },
            selected = dspProfile,
            onSelect = { dspProfile = it; touch.setThpProfile(pkg, it) },
        )
        if (scanRate >= 480) {
            SettingRow("Anti-overshoot damping", value = "$damping%")
            Slider(
                damping.toFloat(),
                { damping = it.roundToInt() },
                range = 0f..100f,
                steps = 19,
                onCommit = {
                    val v = it.roundToInt()
                    damping = v
                    touch.setThpDamping(pkg, v)
                },
            )
        }
        if (touch.ossThpFallbackActive.value || (!ossSupported && scanRate > 480)) {
            Text(
                "Stock HAL active — falling back to 480 Hz boost",
                style = label(11.sp),
                color = cs.onSurfaceVariant,
            )
        }
    }
    if (touch.isAvailable) Block(padding = 10.dp) {
        var stable by remember(pkg) { mutableStateOf(touch.stable(pkg)) }
        SettingRow("Touch response")
        Segmented(listOf("Fast" to false, "Stable" to true), stable, { stable = it; touch.setStable(pkg, it) })
    }
    if (touch.supportsEdgeFilter) Block(padding = 10.dp) {
        val levels = listOf("Off" to GameTouchModeManager.EDGE_OFF, "Low" to GameTouchModeManager.EDGE_LOW,
            "Mid" to GameTouchModeManager.EDGE_MEDIUM, "High" to GameTouchModeManager.EDGE_HIGH)
        var edge by remember(pkg) { mutableIntStateOf(touch.edgeFilter(pkg)) }
        val (edgeHelpActive, onEdgeHelp) = rememberPreviewHelp(TunerPreviewSpec.Touch(edgeLevel = edge))
        SettingRow("Edge rejection", tag = { LiveTag() }, helpActive = edgeHelpActive, onHelp = onEdgeHelp)
        Segmented(levels, edge, { edge = it; touch.setEdgeFilter(pkg, it) })
        // Grip rejection lives only in the kernel filter.
        if (touch.supportsKernelFilter) {
            var grip by remember(pkg) { mutableIntStateOf(touch.gripSuppression(pkg)) }
            SettingRow("Grip suppression")
            Segmented(levels, grip, { grip = it; touch.setGripSuppression(pkg, it) })
        }
    }
    if (touch.isAvailable) Block(padding = 10.dp) {
        var expert by remember(pkg) { mutableIntStateOf(touch.expertMode(pkg)) }
        var upThreshold by remember(pkg) { mutableIntStateOf(touch.upThreshold(pkg)) }
        var tolerance by remember(pkg) { mutableIntStateOf(touch.tolerance(pkg)) }
        var aimSens by remember(pkg) { mutableIntStateOf(touch.aimSensitivity(pkg)) }
        var tapStab by remember(pkg) { mutableIntStateOf(touch.tapStability(pkg)) }
        SettingRow("Expert mode", tag = { LiveTag() })
        Segmented(
            listOf(
                "Classic" to GameTouchModeManager.EXPERT_CLASSIC,
                "Pro" to GameTouchModeManager.EXPERT_PRO,
                "Extreme" to GameTouchModeManager.EXPERT_EXTREME,
            ),
            selected = expert,
            onSelect = { expert = it; touch.setExpertMode(pkg, it) },
        )
        TouchTuneSlider("Touch-up threshold", upThreshold, { upThreshold = it }) {
            touch.setUpThreshold(pkg, it)
        }
        TouchTuneSlider("Jitter tolerance", tolerance, { tolerance = it }) {
            touch.setTolerance(pkg, it)
        }
        TouchTuneSlider("Aim sensitivity", aimSens, { aimSens = it }) {
            touch.setAimSensitivity(pkg, it)
        }
        TouchTuneSlider("Tap stability", tapStab, { tapStab = it }) {
            touch.setTapStability(pkg, it)
        }
        val isCustom = expert != GameTouchModeManager.EXPERT_CLASSIC ||
            upThreshold != 2 || tolerance != 2 || aimSens != 2 || tapStab != 2
        if (isCustom) Text(
            "Reset touch tuning",
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                haptics.play(HapticToken.WarningAlert)
                touch.resetFineTuning(pkg)
                expert = GameTouchModeManager.EXPERT_CLASSIC
                upThreshold = 2; tolerance = 2; aimSens = 2; tapStab = 2
            }.padding(8.dp),
            style = label(12.sp, 600),
            color = cs.error,
        )
    }
}

@Composable
private fun TouchTuneSlider(
    title: String,
    level: Int,
    onChange: (Int) -> Unit,
    onCommit: (Int) -> Unit,
) {
    SettingRow(title, value = "$level / 4")
    Slider(
        level.toFloat(),
        { onChange(it.roundToInt().coerceIn(0, 4)) },
        range = 0f..4f,
        steps = 3,
        onCommit = { onCommit(it.roundToInt().coerceIn(0, 4)) },
    )
}

/**
 * Hardware touch-rate instrument pad backed by a native [TouchPadSurfaceView].
 * Captures raw unbatched [MotionEvent] history at nanosecond precision up to 16K Hz with
 * zero per-sample Compose recompositions and double-locked scroll suppression
 * (`requestDisallowInterceptTouchEvent` + [onPadTouching] disabling parent `verticalScroll`).
 */
@Composable
private fun TouchPad(
    targetHz: Int,
    transport: String,
    onPadTouching: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    var touching by remember { mutableStateOf(false) }
    var hz by remember { mutableIntStateOf(0) }
    var peak by remember { mutableIntStateOf(0) }
    var meanDeltaMs by remember { mutableFloatStateOf(0f) }
    var jitterMs by remember { mutableFloatStateOf(0f) }
    var maxSpikeMs by remember { mutableFloatStateOf(0f) }
    var fingerCount by remember { mutableIntStateOf(0) }
    var hasTelemetry by remember { mutableStateOf(false) }

    val targetLabel = remember(targetHz) {
        GameTouchModeManager.ScanRateOption.fromHz(targetHz).shortLabel
    }
    val isShm = transport == GameTouchModeManager.TRANSPORT_SHM
    val accentArgb = cs.primary.toArgb()
    val gridArgb = cs.outlineVariant.copy(alpha = 0.24f).toArgb()
    val progress = if (targetHz > 0) (hz.toFloat() / targetHz.toFloat()).coerceIn(0f, 1f) else 0f
    val borderColor = if (touching) cs.primary.copy(alpha = 0.72f) else cs.outlineVariant.copy(alpha = 0.42f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(164.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerLowest)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp)),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TouchPadSurfaceView(ctx).apply {
                    setColors(accentArgb, gridArgb)
                    onTouchStateChanged = { active ->
                        touching = active
                        onPadTouching(active)
                        if (active) haptics.play(HapticToken.ThumbGrab)
                    }
                    onTierReached = { tier ->
                        haptics.play(if (tier >= 3) HapticToken.SuccessCelebration else HapticToken.ChipSelect)
                    }
                    onTelemetry = { curHz, curPeak, meanMs, jitMs, spkMs, fingers, valid ->
                        hz = curHz
                        peak = curPeak
                        meanDeltaMs = meanMs
                        jitterMs = jitMs
                        maxSpikeMs = spkMs
                        fingerCount = fingers
                        hasTelemetry = valid
                    }
                }
            },
            update = { view ->
                view.setColors(accentArgb, gridArgb)
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(cs.surfaceContainerHigh.copy(alpha = 0.78f))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isShm) Color(0xFF34D399) else cs.primary),
                )
                Text(
                    "$transport · $targetLabel",
                    style = num(10.sp, 650),
                    color = cs.onSurface,
                )
            }
            Text(
                if (fingerCount > 0) "${fingerCount}PT LIVE" else "SWIPE TO TEST",
                style = num(10.sp, 600),
                color = if (fingerCount > 0) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.75f),
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (hz > 0) "$hz" else "—",
                    style = num(34.sp, 720),
                    color = if (hz > 0 && progress >= 0.85f) cs.primary else cs.onSurface,
                )
                Text(
                    text = "Hz",
                    style = label(12.sp, 600),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp),
                )
            }
            if (peak > 0) {
                Text(
                    text = "PEAK $peak Hz",
                    style = num(10.5.sp, 620),
                    color = cs.primary.copy(alpha = 0.9f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasTelemetry) {
                    Text(
                        "Δt %.2f ms".format(java.util.Locale.ROOT, meanDeltaMs),
                        style = num(10.sp, 550),
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "Jitter %.2f ms".format(java.util.Locale.ROOT, jitterMs),
                        style = num(10.sp, 550),
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "Spike %.1f ms".format(java.util.Locale.ROOT, maxSpikeMs),
                        style = num(10.sp, 550),
                        color = cs.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Drag or circle freely — scroll locked while touching",
                        style = label(10.5.sp),
                        color = cs.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(cs.surfaceContainerHighest.copy(alpha = 0.5f)),
            ) {
                if (progress > 0f) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(cs.primary),
                    )
                }
            }
        }
    }
}

private class TouchPadSurfaceView(context: Context) : View(context) {
    private val meter = RateMeter()
    private val density = resources.displayMetrics.density

    private val trailX = FloatArray(TRAIL_CAP)
    private val trailY = FloatArray(TRAIL_CAP)
    private val trailT = LongArray(TRAIL_CAP)
    private var trailHead = 0
    private var trailCount = 0
    private var lastTrailX = Float.NaN
    private var lastTrailY = Float.NaN

    private val pointerX = FloatArray(MAX_POINTERS)
    private val pointerY = FloatArray(MAX_POINTERS)
    private var activePointers = 0
    private var primaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var highestTier = 0
    private var lastUiEmitMs = 0L

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var accentColor = 0xFF6750A4.toInt()

    var onTouchStateChanged: ((Boolean) -> Unit)? = null
    var onTierReached: ((Int) -> Unit)? = null
    var onTelemetry: ((hz: Int, peak: Int, meanDeltaMs: Float, jitterMs: Float, maxSpikeMs: Float, fingers: Int, hasTelemetry: Boolean) -> Unit)? = null

    fun setColors(accent: Int, grid: Int) {
        if (accentColor != accent || gridPaint.color != grid) {
            accentColor = accent
            gridPaint.color = grid
            invalidate()
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val nowMs = SystemClock.uptimeMillis()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                onTouchStateChanged?.invoke(true)
                primaryPointerId = ev.getPointerId(ev.actionIndex)
                highestTier = 0
                meter.reset()
                val nowNs = ev.eventTimeNanos
                meter.addSampleNanos(nowNs)
                meter.addDispatchNanos(nowNs)
                meter.updateNanos(nowNs)
                trailHead = 0
                trailCount = 0
                lastTrailX = Float.NaN
                lastTrailY = Float.NaN
                val x = ev.getX(ev.actionIndex)
                val y = ev.getY(ev.actionIndex)
                pushTrail(x, y, nowMs)
                snapshotPointers(ev, -1)
                emitTelemetry(force = true, nowMs = nowMs)
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                snapshotPointers(ev, -1)
                emitTelemetry(force = true, nowMs = nowMs)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                snapshotPointers(ev, -1)
                val primaryIdx = if (primaryPointerId != MotionEvent.INVALID_POINTER_ID) {
                    ev.findPointerIndex(primaryPointerId)
                } else {
                    -1
                }
                if (primaryIdx >= 0) {
                    val hist = ev.historySize
                    for (h in 0 until hist) {
                        meter.addSampleNanos(ev.getHistoricalEventTimeNanos(h))
                        pushTrail(ev.getHistoricalX(primaryIdx, h), ev.getHistoricalY(primaryIdx, h), nowMs)
                    }
                    val nowNs = ev.eventTimeNanos
                    meter.addSampleNanos(nowNs)
                    meter.addDispatchNanos(nowNs)
                    meter.updateNanos(nowNs)
                    pushTrail(ev.getX(primaryIdx), ev.getY(primaryIdx), nowMs)

                    val curHz = meter.instantHz
                    val tier = when {
                        curHz >= 12000 -> 9
                        curHz >= 6500 -> 8
                        curHz >= 3400 -> 7
                        curHz >= 1800 -> 6
                        curHz >= 900 -> 5
                        curHz >= 700 -> 4
                        curHz >= 460 -> 3
                        curHz >= 230 -> 2
                        curHz >= 115 -> 1
                        else -> 0
                    }
                    if (tier > highestTier) {
                        highestTier = tier
                        onTierReached?.invoke(tier)
                    }
                    emitTelemetry(force = false, nowMs = nowMs)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val upIdx = ev.actionIndex
                if (ev.getPointerId(upIdx) == primaryPointerId) {
                    primaryPointerId = MotionEvent.INVALID_POINTER_ID
                    meter.stop()
                }
                snapshotPointers(ev, upIdx)
                emitTelemetry(force = true, nowMs = nowMs)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                primaryPointerId = MotionEvent.INVALID_POINTER_ID
                activePointers = 0
                meter.stop()
                emitTelemetry(force = true, nowMs = nowMs)
                parent?.requestDisallowInterceptTouchEvent(false)
                onTouchStateChanged?.invoke(false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun snapshotPointers(ev: MotionEvent, skipIdx: Int) {
        var n = 0
        val count = ev.pointerCount
        for (i in 0 until count) {
            if (i == skipIdx) continue
            if (n >= MAX_POINTERS) break
            pointerX[n] = ev.getX(i)
            pointerY[n] = ev.getY(i)
            n++
        }
        activePointers = n
    }

    private fun pushTrail(x: Float, y: Float, nowMs: Long) {
        if (!lastTrailX.isNaN()) {
            val dx = x - lastTrailX
            val dy = y - lastTrailY
            val minStep = 3.5f * density
            if (dx * dx + dy * dy < minStep * minStep) return
        }
        trailX[trailHead] = x
        trailY[trailHead] = y
        trailT[trailHead] = nowMs
        trailHead = (trailHead + 1) % TRAIL_CAP
        if (trailCount < TRAIL_CAP) trailCount++
        lastTrailX = x
        lastTrailY = y
    }

    private fun emitTelemetry(force: Boolean, nowMs: Long) {
        if (!force && nowMs - lastUiEmitMs < UI_THROTTLE_MS) return
        lastUiEmitMs = nowMs
        onTelemetry?.invoke(
            meter.instantHz,
            meter.peakHz,
            meter.meanDeltaMs,
            meter.jitterMs,
            meter.maxSpikeMs,
            activePointers,
            meter.sampleCount > 1,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val step = 28f * density
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, gridPaint)
            x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w, y, gridPaint)
            y += step
        }

        val nowMs = SystemClock.uptimeMillis()
        var hasAliveTrail = false
        if (trailCount >= 2) {
            val startIdx = (trailHead - trailCount + TRAIL_CAP) % TRAIL_CAP
            var prevIdx = startIdx
            for (i in 1 until trailCount) {
                val curIdx = (startIdx + i) % TRAIL_CAP
                val age = nowMs - trailT[curIdx]
                if (age in 0..TRAIL_TTL_MS) {
                    val ageFade = 1f - age.toFloat() / TRAIL_TTL_MS.toFloat()
                    val posFade = i.toFloat() / trailCount.toFloat()
                    val alpha = (ageFade * posFade).coerceIn(0f, 1f)
                    if (alpha > 0.02f) {
                        hasAliveTrail = true
                        glowPaint.color = withAlpha(accentColor, (alpha * 78f).toInt())
                        glowPaint.strokeWidth = (4f + 7f * posFade) * density
                        canvas.drawLine(trailX[prevIdx], trailY[prevIdx], trailX[curIdx], trailY[curIdx], glowPaint)

                        corePaint.color = withAlpha(accentColor, (alpha * 225f).toInt())
                        corePaint.strokeWidth = (1.5f + 2.5f * posFade) * density
                        canvas.drawLine(trailX[prevIdx], trailY[prevIdx], trailX[curIdx], trailY[curIdx], corePaint)
                    }
                }
                prevIdx = curIdx
            }
        }

        for (i in 0 until activePointers) {
            val px = pointerX[i]
            val py = pointerY[i]
            dotPaint.color = withAlpha(accentColor, 46)
            canvas.drawCircle(px, py, 24f * density, dotPaint)
            ringPaint.color = withAlpha(accentColor, 190)
            canvas.drawCircle(px, py, 16f * density, ringPaint)
            dotPaint.color = withAlpha(accentColor, 245)
            canvas.drawCircle(px, py, 4f * density, dotPaint)
        }

        if (hasAliveTrail && activePointers == 0) {
            postInvalidateOnAnimation()
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    companion object {
        private const val TRAIL_CAP = 64
        private const val MAX_POINTERS = 10
        private const val TRAIL_TTL_MS = 280L
        private const val UI_THROTTLE_MS = 32L
    }
}

// ── sound ─────────────────────────────────────────────────────────────────

/** Hentak: the game's shots, hits and blasts felt on the motor, read from the game's own audio. */
@Composable
private fun HentakEditor(pkg: String) {
    val store = rememberTuning().perApp()
    val haptics = LocalPentasHaptics.current
    var mode by remember(pkg) { mutableIntStateOf(store.hentakMode(pkg)) }
    var sens by remember(pkg) { mutableFloatStateOf(store.hentakSensitivity(pkg)) }
    var source by remember(pkg) { mutableIntStateOf(store.hentakSource(pkg)) }
    val (hentakHelpActive, onHentakHelp) = rememberPreviewHelp(
        TunerPreviewSpec.Hentak(source = source, strong = mode == PerAppSettingStore.HENTAK_STRONG),
    )
    Block(padding = 10.dp) {
        SettingRow("4D haptics", tag = { LiveTag() }, helpActive = hentakHelpActive, onHelp = onHentakHelp)
        Segmented(
            listOf("Off" to PerAppSettingStore.HENTAK_OFF, "On" to PerAppSettingStore.HENTAK_ON,
                "Strong" to PerAppSettingStore.HENTAK_STRONG),
            selected = mode,
            onSelect = {
                mode = it
                store.setHentakMode(pkg, it)
                when (it) {
                    PerAppSettingStore.HENTAK_STRONG -> haptics.play(HapticToken.SuccessCelebration)
                    PerAppSettingStore.HENTAK_ON -> haptics.play(HapticToken.SwitchOn)
                }
            },
        )
        if (mode == PerAppSettingStore.HENTAK_OFF) return@Block
        SettingRow("Source", tag = {
            when (source) {
                PerAppSettingStore.SOURCE_AUDIO -> SafeTag()
                PerAppSettingStore.SOURCE_EVENTS -> CautionTag()
                else -> RiskTag()
            }
            RestartTag()
        })
        Segmented(
            listOf("Audio" to PerAppSettingStore.SOURCE_AUDIO, "Game events" to PerAppSettingStore.SOURCE_EVENTS,
                "Code patch" to PerAppSettingStore.SOURCE_PATCH),
            selected = source, onSelect = { source = it; store.setHentakSource(pkg, it) },
        )
        SettingRow("Sensitivity", value = "%.1f×".format(sens))
        Slider(
            sens,
            { sens = it },
            range = 0.5f..1.5f,
            steps = 9,
            onCommit = {
                store.setHentakSensitivity(pkg, it)
                haptics.play(
                    if (mode == PerAppSettingStore.HENTAK_STRONG) HapticToken.SuccessCelebration else HapticToken.SwitchOn
                )
            },
        )
    }
}

@Composable
fun SoundEditor(pkg: String?) {
    if (pkg != null && PlatformSupport.hentak) HentakEditor(pkg)
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val dolby = rememberTuning().dolby()
    LaunchedEffect(dolby) { dolby.refresh() }
    val st = dolby.state
    val options = DolbyProfileClient.optionsFor(st.backend)
    val viaNada = st.backend == DolbyBridge.Backend.NADA
    if (st.available) {
        Block(padding = 10.dp) {
            SwitchRow("Dolby Atmos", st.enabled && st.ready, dolby::setEnabled, enabled = st.ready)
            if (st.ready) {
                options.balancedRows().forEach { row ->
                    Segmented(row, selected = st.homeProfile, onSelect = dolby::setProfile)
                }
            }
            Text(
                when {
                    !st.ready -> "The Dolby effect isn't ready. Open Dolby settings to check it."
                    viaNada -> "For the device that is playing now. A game's own profile below goes over it."
                    st.backend == DolbyBridge.Backend.LUNARIS -> "Used across apps."
                    else -> "Used when a game has no profile of its own."
                },
                style = label(11.sp), color = cs.onSurfaceVariant,
            )
            // Nada has no settings app of its own; the Dolby apps do.
            if (!viaNada) Text(
                "More sound controls",
                Modifier.clip(RoundedCornerShape(8.dp)).clickable { DolbyBridge.openSettings(ctx) }
                    .padding(vertical = 4.dp),
                style = label(12.sp, 650), color = cs.primary,
            )
        }
        // The Dolby app's profile service switches per app; Nada keeps it in the game's profile.
        if (pkg != null && st.ready && st.backend == DolbyBridge.Backend.XIAOMI) DolbyGameProfile(pkg, options)
    }
    if (pkg != null && PlatformSupport.nada) NadaEditor(pkg)
}

/** The Dolby profile [pkg] switches to while in front, kept by the Dolby app's profile service. */
@Composable
private fun DolbyGameProfile(pkg: String, options: List<Pair<String, Int>>) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var assignment by remember(pkg) { mutableStateOf(DolbyProfileClient.Assignment()) }
    LaunchedEffect(pkg) {
        assignment = withContext(Dispatchers.IO) { DolbyProfileClient.getProfile(ctx, pkg) }
    }
    Section("Dolby for this game")
    Block(padding = 10.dp) {
        Text(
            if (assignment.monitoringEnabled) "Switch profile when this game is in front."
            else "Automatic switching is off in Dolby settings.",
            style = label(11.sp),
            color = if (assignment.monitoringEnabled) cs.onSurfaceVariant else cs.error,
        )
        (listOf("Follow default" to DolbyProfileClient.PROFILE_DEFAULT) + options).balancedRows().forEach { row ->
            Segmented(row, selected = assignment.profile, onSelect = { selected ->
                scope.launch {
                    assignment = withContext(Dispatchers.IO) { DolbyProfileClient.setProfile(ctx, pkg, selected) }
                }
            })
        }
        if (!assignment.monitoringEnabled) Text(
            "Set up automatic profiles",
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { DolbyBridge.openSettings(ctx) }
                .padding(vertical = 4.dp),
            style = label(12.sp, 650), color = cs.primary,
        )
    }
}
