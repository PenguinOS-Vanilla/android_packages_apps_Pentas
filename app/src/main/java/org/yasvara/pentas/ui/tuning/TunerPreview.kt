/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.Tag
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Feature key identifying which floating AOSP preview is open. */
enum class PreviewKey {
    LUWES, UPSCALE, ANISO, LOD, VRS, LEPAS, KELIR, PERF, TOUCH, HENTAK, NADA,
}

/** Immutable live parameter snapshot rendered by [TunerPreviewCard]. */
@Immutable
sealed interface TunerPreviewSpec {
    val key: PreviewKey

    @Immutable
    data class Luwes(
        val multiplier: Int,
        val extrapolate: Boolean,
        val hudProtection: Boolean,
        val qualcommAfme: Boolean,
        val panelHz: Int = 120,
        val dynamic: Boolean = false,
        val targetFps: Int = 0,
    ) : TunerPreviewSpec { override val key = PreviewKey.LUWES }

    @Immutable
    data class Upscale(
        val on: Boolean,
        val spatialOnly: Boolean,
        val sharpnessPct: Int,
        val scale: Float = 0.75f,
    ) : TunerPreviewSpec { override val key = PreviewKey.UPSCALE }

    @Immutable
    data class Aniso(val level: Int) : TunerPreviewSpec { override val key = PreviewKey.ANISO }

    @Immutable
    data class Lod(val biasEighths: Int) : TunerPreviewSpec { override val key = PreviewKey.LOD }

    @Immutable
    data class Vrs(val rate: Int, val adaptive: Boolean) : TunerPreviewSpec { override val key = PreviewKey.VRS }

    @Immutable
    data class Lepas(val targetFps: Int) : TunerPreviewSpec { override val key = PreviewKey.LEPAS }

    @Immutable
    data class Kelir(val wholeScreen: Boolean, val hideHud: Boolean) : TunerPreviewSpec {
        override val key = PreviewKey.KELIR
    }

    @Immutable
    data class Perf(val globalScope: Boolean, val peakGhz: Float = 2.8f, val thermalCapGhz: Float = 2.4f) :
        TunerPreviewSpec { override val key = PreviewKey.PERF }

    @Immutable
    data class Touch(val edgeLevel: Int) : TunerPreviewSpec { override val key = PreviewKey.TOUCH }

    @Immutable
    data class Hentak(val source: Int, val strong: Boolean) : TunerPreviewSpec { override val key = PreviewKey.HENTAK }

    @Immutable
    data class Nada(val enabled: Boolean) : TunerPreviewSpec { override val key = PreviewKey.NADA }
}

/**
 * Session-local controller for the floating "?" preview card.
 * When [active] is null, [TunerPreviewCard] composes nothing — 0% CPU/GPU and 0 canvas allocations.
 */
@Stable
class TunerPreviewController {
    var active by mutableStateOf<TunerPreviewSpec?>(null)
        private set

    fun isActive(key: PreviewKey): Boolean = active?.key == key

    fun toggle(spec: TunerPreviewSpec) {
        active = if (active?.key == spec.key) null else spec
    }

    /** Updates the open floating card live when its matching control changes; no-op when closed. */
    fun updateIfActive(spec: TunerPreviewSpec) {
        val cur = active
        if (cur != null && cur.key == spec.key && cur != spec) active = spec
    }

    fun dismiss() {
        if (active != null) active = null
    }
}

val LocalTunerPreview = staticCompositionLocalOf<TunerPreviewController?> { null }

/**
 * Keeps the floating preview synced with live control values (zero-allocation no-op when closed)
 * and returns `(isActive, onToggle)` for [org.yasvara.pentas.ui.kit.SettingRow].
 */
@Composable
fun rememberPreviewHelp(spec: TunerPreviewSpec): Pair<Boolean, (() -> Unit)?> {
    val host = LocalTunerPreview.current ?: return false to null
    SideEffect { host.updateIfActive(spec) }
    val active = host.isActive(spec.key)
    return active to { host.toggle(spec) }
}

/**
 * 100% flat AOSP Material 3 Expressive floating preview card.
 * Renders pure vector Canvas animations (zero bitmaps/assets) and stops its frame clock when hidden.
 */
@Composable
fun TunerPreviewCard(
    controller: TunerPreviewController,
    modifier: Modifier = Modifier,
) {
    val spec = controller.active
    AnimatedVisibility(
        visible = spec != null,
        enter = fadeIn(Kit.fast()) + scaleIn(Kit.fast(), initialScale = 0.96f),
        exit = fadeOut(Kit.fast()) + scaleOut(Kit.fast(), targetScale = 0.96f),
        modifier = modifier,
    ) {
        val active = spec ?: return@AnimatedVisibility
        FloatingPreviewBody(active, onDismiss = controller::dismiss)
    }
}

@Composable
private fun FloatingPreviewBody(spec: TunerPreviewSpec, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var slowMo by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var simTime by remember(spec.key) { mutableFloatStateOf(0f) }

    // Frame clock runs ONLY while this floating card is visible and unpaused.
    LaunchedEffect(spec.key, paused, slowMo) {
        if (paused) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    simTime += dt * 60f * if (slowMo) 0.25f else 1f
                }
                lastNs = now
            }
        }
    }

    val meta = remember(spec) { spec.meta() }
    val reusablePath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(cs.surface.copy(alpha = 0.97f))
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(24.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header: subsystem chip + 0.25x slow-mo + pause + close
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        meta.subsystem,
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(cs.primaryContainer)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        style = num(9.5.sp, 700),
                        color = cs.onPrimaryContainer,
                    )
                    Tag(meta.tag, warn = meta.warn, risk = meta.risk)
                }
                Text(
                    meta.title,
                    style = label(13.sp, 650),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ControlPill(if (slowMo) "0.25×" else "1×", active = slowMo) { slowMo = !slowMo }
            ControlPill(if (paused) "▶" else "❚❚", active = paused) { paused = !paused }
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHigh)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", style = label(11.sp, 700), color = cs.onSurface)
            }
        }

        // Flat AOSP Vector Canvas
        Box(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(cs.surfaceContainerLowest)
                .border(1.dp, cs.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
        ) {
            Canvas(Modifier.matchParentSize()) {
                val t = simTime
                clipRect {
                    when (spec) {
                        is TunerPreviewSpec.Luwes -> drawLuwes(spec, t, cs, reusablePath)
                        is TunerPreviewSpec.Upscale -> drawUpscale(spec, t, cs, reusablePath)
                        is TunerPreviewSpec.Aniso -> drawAniso(spec, t, cs, reusablePath)
                        is TunerPreviewSpec.Lod -> drawLod(spec, t, cs)
                        is TunerPreviewSpec.Vrs -> drawVrs(spec, t, cs, reusablePath, dashEffect)
                        is TunerPreviewSpec.Lepas -> drawLepas(spec, t, cs)
                        is TunerPreviewSpec.Kelir -> drawKelir(spec, t, cs, reusablePath)
                        is TunerPreviewSpec.Perf -> drawPerf(spec, t, cs, reusablePath, dashEffect)
                        is TunerPreviewSpec.Touch -> drawTouch(spec, t, cs)
                        is TunerPreviewSpec.Hentak -> drawHentak(spec, t, cs, reusablePath)
                        is TunerPreviewSpec.Nada -> drawNada(spec, t, cs)
                    }
                }
            }
            Text(
                meta.canvasPill,
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cs.surfaceContainer.copy(alpha = 0.92f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                style = num(9.5.sp, 600),
                color = cs.onSurface,
            )
        }

        // 3 Flat Telemetry Pills
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MetricTile(meta.m1Label, meta.m1Value, cs.primary, Modifier.weight(1f))
            MetricTile(meta.m2Label, meta.m2Value, if (meta.risk) cs.error else cs.secondary, Modifier.weight(1f))
            MetricTile(meta.m3Label, meta.m3Value, if (meta.warn) cs.tertiary else cs.onSurface, Modifier.weight(1f))
        }

        // Concise 2-line AOSP explanation
        Text(
            meta.desc,
            style = label(11.sp),
            color = cs.onSurfaceVariant,
            lineHeight = 15.sp,
        )
    }
}

@Composable
private fun ControlPill(text: String, active: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(26.dp)
            .clip(CircleShape)
            .background(if (active) cs.primaryContainer else cs.surfaceContainerHigh)
            .let { mod ->
                val haptics = LocalPentasHaptics.current
                mod.clickable(role = Role.Button) {
                    haptics.play(HapticToken.ChipSelect)
                    onClick()
                }
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = num(10.sp, 700), color = if (active) cs.onPrimaryContainer else cs.onSurfaceVariant)
    }
}

@Composable
private fun MetricTile(labelText: String, value: String, accent: Color, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(cs.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(labelText, style = label(9.5.sp), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = num(11.sp, 650), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private data class PreviewMeta(
    val subsystem: String,
    val tag: String,
    val warn: Boolean = false,
    val risk: Boolean = false,
    val title: String,
    val canvasPill: String,
    val m1Label: String, val m1Value: String,
    val m2Label: String, val m2Value: String,
    val m3Label: String, val m3Value: String,
    val desc: String,
)

private fun TunerPreviewSpec.meta(): PreviewMeta = when (this) {
    is TunerPreviewSpec.Luwes -> {
        val outFps = if (targetFps > 0) min(panelHz, targetFps)
            else if (multiplier <= 0) 60 else min(panelHz, 60 * multiplier)
        val modeLabel = when {
            dynamic -> "DYNAMIC"
            extrapolate -> "EXTRAP"
            else -> "INTERP"
        }
        val active = targetFps > 0 || multiplier > 0
        PreviewMeta(
            subsystem = "LUWES · FFXC #1",
            tag = "Live",
            title = "Frame Generation & HUD Guard",
            canvasPill = if (!active) "OFF · 60 FPS NATIVE"
                else if (targetFps > 0) "${targetFps} FPS $modeLabel · ${if (hudProtection) "HUD LOCKED" else "HUD UNGUARDED"}"
                else "${multiplier}× $modeLabel · ${if (hudProtection) "HUD LOCKED" else "HUD UNGUARDED"}",
            m1Label = "Cadence", m1Value = "$outFps fps",
            m2Label = "HUD layer", m2Value = if (hudProtection) "Lapis split" else "Warps",
            m3Label = "Latency", m3Value = if (!active) "0 ms" else if (extrapolate) "Low lag" else if (dynamic) "Adaptive" else "+1 frame",
            warn = !extrapolate && !dynamic && active,
            risk = !hudProtection && active,
            desc = if (hudProtection)
                "Lapis taps the 3D scene before UI passes so Luwes warps only 3D motion while keeping crosshairs and HUD razor-sharp."
            else
                "Without HUD protection, optical-flow vectors warp static UI elements along with the background, causing HUD ghosting.",
        )
    }
    is TunerPreviewSpec.Upscale -> PreviewMeta(
        subsystem = "UPSCALE · FFXC #4",
        tag = "Live",
        title = "SGSR Scene Upscaler",
        canvasPill = if (!on) "BYPASSED" else "${if (spatialOnly) "SGSR 1 SPATIAL" else "SGSR 2 TEMPORAL"} · ${(scale * 100).roundToInt()}%→100%",
        m1Label = "Filter", m1Value = if (!on) "Off" else if (spatialOnly) "SGSR 1" else "SGSR 2",
        m2Label = "HUD res", m2Value = "100% Native",
        m3Label = "Sharpness", m3Value = if (!on) "—" else "$sharpnessPct%",
        desc = if (spatialOnly)
            "Single-pass spatial edge upscaler on the 3D render target, freeing fragment shaders while compositing UI at full display resolution."
        else
            "Accumulates jittered TAA frames and velocity vectors (SGSR 2) where available, falling back to SGSR 1, always keeping HUD native.",
    )
    is TunerPreviewSpec.Aniso -> PreviewMeta(
        subsystem = "TEXTURE · FFXC #5",
        tag = "Restart",
        warn = true,
        title = "Anisotropic Filtering",
        canvasPill = if (level <= 1) "1× ISOTROPIC (BLURRY SLANT)" else "${level}× TAP ARRAY",
        m1Label = "Footprint", m1Value = "${max(1, level)}:1",
        m2Label = "Horizon", m2Value = if (level >= 8) "Crisp" else if (level >= 4) "Moderate" else "Smeared",
        m3Label = "GPU cost", m3Value = if (level >= 16) "~1.5% BW" else "< 1% BW",
        desc = "Ground and walls viewed at shallow angles stretch across texels. Elongated anisotropic taps keep distant surfaces sharp.",
    )
    is TunerPreviewSpec.Lod -> PreviewMeta(
        subsystem = "TEXTURE · FFXC #5",
        tag = "Restart",
        warn = true,
        title = "Texture Detail (LOD Bias)",
        canvasPill = when (biasEighths) {
            0 -> "LOD 0.0 · GAME DEFAULT"
            -4 -> "LOD −0.5 · SHARPER"
            else -> "LOD −1.0 · SHARPEST"
        },
        m1Label = "Mip shift", m1Value = "%.2f".format(biasEighths / 8f),
        m2Label = "Motion", m2Value = if (biasEighths <= -8) "Shimmer risk" else "Stable",
        m3Label = "Best with", m3Value = if (biasEighths == 0) "Any AA" else "TAA / FXAA",
        desc = "Selects higher-resolution mipmaps earlier. Sharper suits games with TAA; Sharpest can shimmer in motion without anti-aliasing.",
    )
    is TunerPreviewSpec.Vrs -> {
        val labelRate = when (rate) { 1 -> "2×1"; 2 -> "2×2"; 3 -> "4×4"; else -> "1×1" }
        val save = when (rate) { 1 -> "−12% GPU"; 2 -> "−21% GPU"; 3 -> "−36% GPU"; else -> "0% saved" }
        PreviewMeta(
            subsystem = "SHADING · FFXC #5",
            tag = if (rate == 0) "Restart" else "Live",
            warn = rate == 0,
            title = "Variable Rate Shading (VRS)",
            canvasPill = "3D $labelRate · ${if (adaptive && rate > 0) "ADAPTIVE ON" else "FIXED RATE"}",
            m1Label = "3D block", m1Value = labelRate,
            m2Label = "GPU load", m2Value = save,
            m3Label = "HUD rate", m3Value = "1×1 Sharp",
            desc = "Shades depth-tested 3D geometry in pixel blocks while HUD and text stay 1×1. Adaptive keeps full 1×1 rate until frame time spikes.",
        )
    }
    is TunerPreviewSpec.Lepas -> PreviewMeta(
        subsystem = "LEPASD · FFXC #8",
        tag = "Caution",
        warn = true,
        title = "Lepas Panel Rate Unlocker",
        canvasPill = if (targetFps <= 0) "GAME CAP" else "UNLOCK → $targetFps HZ · TRACERPID=0",
        m1Label = "Target", m1Value = if (targetFps <= 0) "Game" else "$targetFps Hz",
        m2Label = "Method", m2Value = "256B Heap",
        m3Label = "Trace", m3Value = "TracerPid=0",
        desc = "External daemon locates the game's internal frame limiter via structural heap fingerprinting and holds it at the panel refresh rate.",
    )
    is TunerPreviewSpec.Kelir -> PreviewMeta(
        subsystem = "KELIR · FFXC #2",
        tag = "Live",
        title = "Kelir 3D Depth & HUD Split",
        canvasPill = when {
            hideHud -> "PHOTO MODE · HIDE HUD"
            wholeScreen -> "STAGE B · WHOLE SCREEN"
            else -> "STAGE A · 3D UNDER HUD"
        },
        m1Label = "Stage", m1Value = if (wholeScreen) "Stage B" else "Stage A",
        m2Label = "HUD", m2Value = if (hideHud) "Hidden" else if (wholeScreen) "Tinted" else "Untouched",
        m3Label = "Depth", m3Value = if (wholeScreen) "Off" else "Z-Buffer",
        desc = "Reads Lapis Z-buffer to grade only the 3D scene under the HUD, or hides the HUD for clean captures on Vulkan games.",
    )
    is TunerPreviewSpec.Perf -> PreviewMeta(
        subsystem = "PERF · KERNEL",
        tag = "Live",
        title = "CPU/GPU Floor & Thermal Cap",
        canvasPill = if (globalScope) "GLOBAL BASELINE" else "PER-APP · THERMAL CLAMP",
        m1Label = "Scope", m1Value = if (globalScope) "Global" else "This game",
        m2Label = "Thermal", m2Value = "%.2f GHz".format(thermalCapGhz),
        m3Label = "Scroll", m3Value = "Horizontal lock",
        desc = "Floor prevents frame-time drops on load spikes; ceiling caps peak heat. Amber dashed line shows active kernel thermal throttling.",
    )
    is TunerPreviewSpec.Touch -> PreviewMeta(
        subsystem = "TOUCH ENGINE",
        tag = "Live",
        title = "Landscape Edge Palm Rejection",
        canvasPill = if (edgeLevel == 0) "EDGE FILTER OFF" else "GRIP SHIELD · LEVEL $edgeLevel",
        m1Label = "Guard", m1Value = "${edgeLevel * 8} px",
        m2Label = "Playfield", m2Value = "Full Hz",
        m3Label = "Pad", m3Value = "Scroll-safe",
        desc = "Drops accidental palm touches along the left and right landscape bezels while preserving full touch sampling across the center.",
    )
    is TunerPreviewSpec.Hentak -> PreviewMeta(
        subsystem = "HENTAK · 4D",
        tag = when (source) { 0 -> "Safe"; 1 -> "Caution"; else -> "Risk" },
        warn = source == 1,
        risk = source >= 2,
        title = "4D Audio-to-Haptic Motor",
        canvasPill = when (source) { 0 -> "EXTERNAL MIXER (SAFE)"; 1 -> "LAPIS SOUND RING"; else -> "DIRECT CODE PATCH" },
        m1Label = "Source", m1Value = when (source) { 0 -> "Mixer"; 1 -> "Sound ring"; else -> "Code patch" },
        m2Label = "Safety", m2Value = when (source) { 0 -> "100% Safe"; 1 -> "Caution"; else -> "Anti-cheat risk" },
        m3Label = "Drive", m3Value = if (strong) "Overdrive" else "Normal",
        desc = when (source) {
            0 -> "Listens to bass and gunshot transients from the Android audio mixer with zero game memory access."
            1 -> "Reads game sound engine events through Lapis shared ring for tighter weapon feedback; touches process memory."
            else -> "Patches audio call sites directly where no hook reaches. Use only on offline or non-competitive titles."
        },
    )
    is TunerPreviewSpec.Nada -> PreviewMeta(
        subsystem = "NADA · DSP",
        tag = "Live",
        title = "In-Mixer Fast Audio DSP",
        canvasPill = if (enabled) "FAST-MIXER · ~7 MS" else "DEVICE PROFILE",
        m1Label = "Thread", m1Value = "Fast-mixer",
        m2Label = "Latency", m2Value = "~7 ms",
        m3Label = "State", m3Value = if (enabled) "Per-game" else "Default",
        desc = "Runs parametric EQ and spatializer directly inside Android's fast-mixer thread without adding Bluetooth or app-level lag.",
    )
}

// ── 11 Pure Flat AOSP Canvas Renderers (Zero Gradients, Zero Allocations) ────

private fun DrawScope.drawArrowFlat(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, sw: Float = 2f) {
    drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
    val dx = x2 - x1
    val dy = y2 - y1
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len
    val head = 6f
    drawLine(color, Offset(x2, y2), Offset(x2 - ux * head - uy * 3.5f, y2 - uy * head + ux * 3.5f), strokeWidth = sw)
    drawLine(color, Offset(x2, y2), Offset(x2 - ux * head + uy * 3.5f, y2 - uy * head - ux * 3.5f), strokeWidth = sw)
}

private fun DrawScope.drawLuwes(spec: TunerPreviewSpec.Luwes, t: Float, cs: ColorScheme, path: Path) {
    val pad = 10.dp.toPx()
    val w = size.width
    val h = size.height
    val trackY = 28.dp.toPx()
    val trackH = 22.dp.toPx()

    // Top cadence strip
    drawRoundRect(cs.surfaceContainer, Offset(pad, trackY), Size(w - pad * 2, trackH), CornerRadius(8.dp.toPx()))
    val mult = when {
        spec.multiplier > 0 -> spec.multiplier
        spec.targetFps > 0 -> 2
        else -> 1
    }
    val slots = 8
    val slotW = (w - pad * 2 - 8.dp.toPx()) / slots
    val activeIdx = ((t * 0.08f * mult).toInt()).mod(slots)
    for (i in 0 until slots) {
        val isReal = i % mult == 0
        val isCur = i == activeIdx
        val sx = pad + 4.dp.toPx() + i * slotW
        drawRoundRect(
            color = when {
                isReal && isCur -> cs.primary
                isReal -> cs.primaryContainer
                isCur -> cs.secondary
                else -> cs.secondaryContainer
            },
            topLeft = Offset(sx + 2f, trackY + 4.dp.toPx()),
            size = Size((slotW - 4f).coerceAtLeast(2f), trackH - 8.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )
    }

    // Bottom 3D stage + motion vectors + HUD guard
    val stY = trackY + trackH + 8.dp.toPx()
    val stH = (h - stY - pad).coerceAtLeast(32f)
    val horizonY = stY + stH * 0.42f
    drawRoundRect(cs.surfaceContainerLow, Offset(pad, stY), Size(w - pad * 2, stH), CornerRadius(10.dp.toPx()))
    clipRect(pad, stY, w - pad, stY + stH) {
        drawLine(cs.outlineVariant, Offset(pad, horizonY), Offset(w - pad, horizonY), strokeWidth = 1.dp.toPx())
        // Parallax flat geometric peaks
        val speed = if (spec.multiplier <= 0) 0.55f else 1.4f
        val scroll = (t * speed) % 90f
        var mx = pad - scroll - 90f
        while (mx < w) {
            path.reset()
            path.moveTo(mx, horizonY)
            path.lineTo(mx + 38f, stY + 10.dp.toPx())
            path.lineTo(mx + 76f, horizonY)
            path.close()
            drawPath(path, cs.surfaceContainerHigh)
            mx += 90f
        }
        val phase = if (spec.multiplier <= 0) (t * 0.16f).toInt() / 0.16f else t
        val span = (w - pad * 2 - 48.dp.toPx()).coerceAtLeast(20f)
        val rx = pad + 18.dp.toPx() + ((phase * 2f) % span)
        val ry = horizonY + 8.dp.toPx()

        if (spec.multiplier > 0) {
            val vc = if (spec.qualcommAfme) cs.primary else cs.tertiary
            val vLen = if (spec.extrapolate) 16.dp.toPx() else 11.dp.toPx()
            for (r in -1..1) {
                val vy = ry + 9.dp.toPx() + r * 9.dp.toPx()
                drawArrowFlat(rx - 14.dp.toPx(), vy, rx - 14.dp.toPx() + vLen, vy, vc, 1.5.dp.toPx())
            }
        }
        drawRoundRect(cs.primary, Offset(rx, ry), Size(24.dp.toPx(), 18.dp.toPx()), CornerRadius(5.dp.toPx()))
        drawRoundRect(cs.onPrimary, Offset(rx + 14.dp.toPx(), ry + 4.dp.toPx()), Size(6.dp.toPx(), 5.dp.toPx()), CornerRadius(2.dp.toPx()))

        // HUD box (ghosts when unguarded)
        val hudW = 68.dp.toPx()
        val hudH = 26.dp.toPx()
        val hudX = w - pad - hudW - 8.dp.toPx()
        val hudY = stY + 8.dp.toPx()
        val ghost = if (spec.multiplier > 0 && !spec.hudProtection) sin(t * 0.5f) * 7.dp.toPx() else 0f
        if (abs(ghost) > 1f) {
            drawRoundRect(cs.errorContainer.copy(alpha = 0.6f), Offset(hudX + ghost, hudY), Size(hudW, hudH), CornerRadius(6.dp.toPx()))
        }
        drawRoundRect(cs.surfaceContainerLowest, Offset(hudX, hudY), Size(hudW, hudH), CornerRadius(6.dp.toPx()))
        drawRoundRect(
            if (spec.hudProtection) cs.secondary else cs.error,
            Offset(hudX, hudY), Size(hudW, hudH), CornerRadius(6.dp.toPx()),
            style = Stroke(1.5.dp.toPx()),
        )
        drawRoundRect(
            if (spec.hudProtection) cs.secondary else cs.error,
            Offset(hudX + 7.dp.toPx(), hudY + 15.dp.toPx()),
            Size(hudW * 0.6f, 5.dp.toPx()),
            CornerRadius(2.5.dp.toPx()),
        )
    }
}

private fun DrawScope.drawUpscale(spec: TunerPreviewSpec.Upscale, t: Float, cs: ColorScheme, path: Path) {
    val pad = 10.dp.toPx()
    val topY = 30.dp.toPx()
    val boxH = (size.height - topY - pad).coerceAtLeast(48f)
    val gap = 12.dp.toPx()
    val colW = (size.width - pad * 2 - gap * 2) / 3f

    // 1. Scaled 3D target
    val x1 = pad
    drawRoundRect(cs.surfaceContainer, Offset(x1, topY), Size(colW, boxH), CornerRadius(10.dp.toPx()))
    val inPad = 8.dp.toPx()
    val fullW = colW - inPad * 2
    val fullH = boxH - inPad * 2
    val s = spec.scale.coerceIn(0.35f, 1f)
    drawRect(cs.outlineVariant, Offset(x1 + inPad, topY + inPad), Size(fullW, fullH), style = Stroke(1.dp.toPx()))
    drawRect(cs.primaryContainer, Offset(x1 + inPad, topY + inPad), Size(fullW * s, fullH * s))
    drawRect(cs.primary, Offset(x1 + inPad, topY + inPad), Size(fullW * s, fullH * s), style = Stroke(1.5.dp.toPx()))

    drawArrowFlat(x1 + colW + 2.dp.toPx(), topY + boxH / 2f, x1 + colW + gap - 2.dp.toPx(), topY + boxH / 2f, cs.primary)

    // 2. SGSR 1 spatial kernel vs SGSR 2 temporal jitter
    val x2 = x1 + colW + gap
    drawRoundRect(cs.surfaceContainer, Offset(x2, topY), Size(colW, boxH), CornerRadius(10.dp.toPx()))
    val cx2 = x2 + colW / 2f
    val cy2 = topY + boxH / 2f
    if (!spec.on) {
        drawLine(cs.outline, Offset(cx2 - 14.dp.toPx(), cy2), Offset(cx2 + 14.dp.toPx(), cy2), strokeWidth = 2.dp.toPx())
    } else if (!spec.spatialOnly) {
        val r = 16.dp.toPx()
        drawRect(cs.outlineVariant, Offset(cx2 - r, cy2 - r), Size(r * 2, r * 2), style = Stroke(1.dp.toPx()))
        for (i in 0 until 4) {
            val a = t * 0.08f + i * (PI.toFloat() / 2f)
            val jx = cx2 + cos(a) * 10.dp.toPx()
            val jy = cy2 + sin(a) * 10.dp.toPx()
            drawCircle(if (i == 0) cs.secondary else cs.primary, 3.5.dp.toPx(), Offset(jx, jy))
            drawLine(cs.primaryContainer, Offset(jx, jy), Offset(cx2, cy2), strokeWidth = 1.dp.toPx())
        }
    } else {
        val step = 13.dp.toPx()
        val cell = 10.dp.toPx()
        for (r in -1..1) for (c in -1..1) {
            val col = when {
                r == 0 && c == 0 -> cs.primary
                r == 0 || c == 0 -> cs.primaryContainer
                else -> cs.surfaceContainerHigh
            }
            drawRoundRect(col, Offset(cx2 + c * step - cell / 2f, cy2 + r * step - cell / 2f), Size(cell, cell), CornerRadius(2.dp.toPx()))
        }
    }

    drawArrowFlat(x2 + colW + 2.dp.toPx(), topY + boxH / 2f, x2 + colW + gap - 2.dp.toPx(), topY + boxH / 2f, cs.secondary)

    // 3. 100% reconstructed octagon + native HUD bar
    val x3 = x2 + colW + gap
    drawRoundRect(cs.surfaceContainer, Offset(x3, topY), Size(colW, boxH), CornerRadius(10.dp.toPx()))
    val cx3 = x3 + colW / 2f
    val cy3 = topY + boxH * 0.44f
    val rad = min(colW, boxH) * 0.28f
    path.reset()
    val rot = t * 0.025f
    for (i in 0 until 8) {
        val ang = rot + i * (PI.toFloat() / 4f)
        val px = cx3 + cos(ang) * rad
        val py = cy3 + sin(ang) * rad
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    drawPath(path, if (spec.on) cs.primaryContainer else cs.surfaceContainerHigh)
    val sw = if (spec.on) (1f + (spec.sharpnessPct / 100f) * 1.5f).dp.toPx() else 1.dp.toPx()
    drawPath(path, if (spec.on) cs.primary else cs.outline, style = Stroke(sw))
    drawRoundRect(cs.secondaryContainer, Offset(x3 + 8.dp.toPx(), topY + boxH - 16.dp.toPx()), Size(colW - 16.dp.toPx(), 10.dp.toPx()), CornerRadius(4.dp.toPx()))
    drawRoundRect(cs.secondary, Offset(x3 + 12.dp.toPx(), topY + boxH - 13.dp.toPx()), Size((colW - 24.dp.toPx()) * 0.65f, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
}

private fun DrawScope.drawAniso(spec: TunerPreviewSpec.Aniso, t: Float, cs: ColorScheme, path: Path) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val botY = size.height - pad
    val splitX = size.width * 0.62f
    val horizonY = topY + 18.dp.toPx()

    // Left: receding 3D perspective runway
    clipRect(pad, topY, splitX - 4.dp.toPx(), botY) {
        drawRoundRect(cs.surfaceContainerLow, Offset(pad, topY), Size(splitX - pad - 4.dp.toPx(), botY - topY), CornerRadius(10.dp.toPx()))
        val sharpness = when {
            spec.level <= 1 -> 0.12f
            spec.level <= 2 -> 0.34f
            spec.level <= 4 -> 0.56f
            spec.level <= 8 -> 0.80f
            else -> 1.0f
        }
        val rows = 10
        val scroll = (t * 0.04f) % 1f
        val cx = pad + (splitX - pad - 4.dp.toPx()) / 2f
        for (r in 0 until rows) {
            val t0 = (r + scroll) / rows
            val t1 = (r + 1 + scroll) / rows
            val y0 = horizonY + t0.pow(1.8f) * (botY - horizonY)
            val y1 = horizonY + t1.pow(1.8f) * (botY - horizonY)
            val smeared = t0 < (1f - sharpness) * 0.78f
            for (c in -4..4) {
                val x0L = cx + c * 14f * (0.28f + t0 * 2.1f)
                val x0R = cx + (c + 1) * 14f * (0.28f + t0 * 2.1f)
                val x1R = cx + (c + 1) * 14f * (0.28f + t1 * 2.1f)
                val x1L = cx + c * 14f * (0.28f + t1 * 2.1f)
                path.reset()
                path.moveTo(x0L, y0); path.lineTo(x0R, y0); path.lineTo(x1R, y1); path.lineTo(x1L, y1); path.close()
                val col = when {
                    smeared -> cs.surfaceContainerHigh
                    (r + c + 20) % 2 == 0 -> cs.primaryContainer
                    else -> cs.surfaceContainerLowest
                }
                drawPath(path, col)
            }
        }
        drawLine(cs.primary, Offset(pad, horizonY), Offset(splitX - 4.dp.toPx(), horizonY), strokeWidth = 1.5.dp.toPx())
    }

    // Right: UV texel footprint diagram
    val rx = splitX + 4.dp.toPx()
    val rw = size.width - rx - pad
    drawRoundRect(cs.surfaceContainer, Offset(rx, topY), Size(rw, botY - topY), CornerRadius(10.dp.toPx()))
    val gx = rx + 10.dp.toPx()
    val gy = topY + 12.dp.toPx()
    val gw = (rw - 20.dp.toPx()).coerceAtLeast(16f)
    val gh = (botY - topY - 24.dp.toPx()).coerceAtLeast(16f)
    val step = 12.dp.toPx()
    var x = gx
    while (x <= gx + gw) { drawLine(cs.outlineVariant.copy(alpha = 0.5f), Offset(x, gy), Offset(x, gy + gh), 1f); x += step }
    var y = gy
    while (y <= gy + gh) { drawLine(cs.outlineVariant.copy(alpha = 0.5f), Offset(gx, y), Offset(gx + gw, y), 1f); y += step }

    val midX = gx + gw / 2f
    val midY = gy + gh / 2f + sin(t * 0.04f) * 5.dp.toPx()
    if (spec.level <= 1) {
        val side = min(gw, gh) * 0.55f
        drawRoundRect(cs.errorContainer.copy(alpha = 0.65f), Offset(midX - side / 2f, midY - side / 2f), Size(side, side), CornerRadius(4.dp.toPx()))
        drawRoundRect(cs.error, Offset(midX - side / 2f, midY - side / 2f), Size(side, side), CornerRadius(4.dp.toPx()), style = Stroke(1.5.dp.toPx()))
    } else {
        val taps = when { spec.level <= 2 -> 2; spec.level <= 4 -> 4; spec.level <= 8 -> 6; else -> 8 }
        val stripH = min(gh - 8.dp.toPx(), taps * 8.dp.toPx())
        val stripW = 14.dp.toPx()
        drawRoundRect(cs.primaryContainer, Offset(midX - stripW / 2f, midY - stripH / 2f), Size(stripW, stripH), CornerRadius(7.dp.toPx()))
        drawRoundRect(cs.primary, Offset(midX - stripW / 2f, midY - stripH / 2f), Size(stripW, stripH), CornerRadius(7.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        for (i in 0 until taps) {
            val ty = midY - stripH / 2f + ((i + 0.5f) / taps) * stripH
            drawCircle(cs.secondary, 2.2.dp.toPx(), Offset(midX, ty))
        }
    }
}

private fun DrawScope.drawLod(spec: TunerPreviewSpec.Lod, t: Float, cs: ColorScheme) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val botY = size.height - pad
    val midX = size.width * 0.44f

    // Left: Flat mipmap pyramid
    drawRoundRect(cs.surfaceContainer, Offset(pad, topY), Size(midX - pad - 4.dp.toPx(), botY - topY), CornerRadius(10.dp.toPx()))
    val widths = floatArrayOf(0.84f, 0.66f, 0.48f, 0.32f)
    val activeIdx = when { spec.biasEighths <= -8 -> 0; spec.biasEighths <= -4 -> 1; else -> 2 }
    val availW = (midX - pad * 2 - 12.dp.toPx()).coerceAtLeast(24f)
    val barH = ((botY - topY - 26.dp.toPx()) / 4f).coerceAtLeast(10f)
    for (i in 0 until 4) {
        val by = topY + 10.dp.toPx() + i * (barH + 4.dp.toPx())
        val bw = availW * widths[i]
        val on = i == activeIdx
        drawRoundRect(if (on) cs.primaryContainer else cs.surfaceContainerHigh, Offset(pad + 8.dp.toPx(), by), Size(bw, barH), CornerRadius(4.dp.toPx()))
        if (on) drawRoundRect(cs.primary, Offset(pad + 8.dp.toPx(), by), Size(bw, barH), CornerRadius(4.dp.toPx()), style = Stroke(1.5.dp.toPx()))
    }

    // Right: Panning facade showing shimmer at Sharpest (-8)
    val rx = midX + 4.dp.toPx()
    val rw = size.width - rx - pad
    clipRect(rx, topY, rx + rw, botY) {
        drawRoundRect(cs.surfaceContainerLow, Offset(rx, topY), Size(rw, botY - topY), CornerRadius(10.dp.toPx()))
        val camX = sin(t * 0.05f) * 10.dp.toPx()
        val cols = when { spec.biasEighths <= -8 -> 16; spec.biasEighths <= -4 -> 10; else -> 5 }
        val rows = max(4, (cols * 0.55f).toInt())
        val cw = (rw - 16.dp.toPx()) / cols
        val ch = (botY - topY - 16.dp.toPx()) / rows
        for (r in 0 until rows) for (c in 0 until cols) {
            val shimmer = spec.biasEighths <= -8 && ((r * 3 + c * 5 + (t * 0.6f).toInt()) % 7 == 0)
            val col = when {
                shimmer -> cs.tertiary
                (r + c) % 2 == 0 -> if (spec.biasEighths <= -4) cs.primaryContainer else cs.surfaceContainerHigh
                else -> cs.surfaceContainerLowest
            }
            drawRect(col, Offset(rx + 8.dp.toPx() + camX + c * cw, topY + 8.dp.toPx() + r * ch), Size((cw - 1f).coerceAtLeast(1f), (ch - 1f).coerceAtLeast(1f)))
        }
    }
}

private fun DrawScope.drawVrs(spec: TunerPreviewSpec.Vrs, t: Float, cs: ColorScheme, path: Path, dash: PathEffect) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val sparkH = 32.dp.toPx()
    val splitY = size.height - pad - sparkH - 6.dp.toPx()

    val isSpiking = sin(t * 0.05f) > 0.3f
    val effRate = if (spec.adaptive && !isSpiking) 0 else spec.rate
    val bx = when (effRate) { 1 -> 9.dp.toPx(); 2 -> 9.dp.toPx(); 3 -> 15.dp.toPx(); else -> 4.dp.toPx() }
    val by = when (effRate) { 1 -> 4.dp.toPx(); 2 -> 9.dp.toPx(); 3 -> 15.dp.toPx(); else -> 4.dp.toPx() }

    // Top: coarse 3D sphere + 1x1 sharp HUD crosshair
    clipRect(pad, topY, size.width - pad, splitY) {
        drawRoundRect(cs.surfaceContainerLow, Offset(pad, topY), Size(size.width - pad * 2, splitY - topY), CornerRadius(10.dp.toPx()))
        val cx = size.width * 0.42f + sin(t * 0.05f) * 22.dp.toPx()
        val cy = topY + (splitY - topY) * 0.52f
        val rad = 32.dp.toPx()
        var y = topY + 4f
        while (y < splitY - 4f) {
            var x = pad + 4f
            while (x < size.width - pad - 4f) {
                val d = hypot(x - cx, y - cy)
                val col = when {
                    d < rad * 0.48f -> cs.primary
                    d < rad -> cs.primaryContainer
                    else -> cs.surfaceContainer
                }
                drawRect(col, Offset(x, y), Size((bx - 1f).coerceAtLeast(1f), (by - 1f).coerceAtLeast(1f)))
                x += bx
            }
            y += by
        }
        // Crisp 1x1 HUD crosshair
        val rCross = 10.dp.toPx()
        drawCircle(cs.secondary, rCross, Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
        drawLine(cs.secondary, Offset(cx - 16.dp.toPx(), cy), Offset(cx + 16.dp.toPx(), cy), 1.5.dp.toPx())
        drawLine(cs.secondary, Offset(cx, cy - 16.dp.toPx()), Offset(cx, cy + 16.dp.toPx()), 1.5.dp.toPx())
    }

    // Bottom: frame-time sparkline with 16.6ms threshold
    val sy = splitY + 6.dp.toPx()
    drawRoundRect(cs.surfaceContainer, Offset(pad, sy), Size(size.width - pad * 2, sparkH), CornerRadius(8.dp.toPx()))
    val budgetY = sy + sparkH * 0.45f
    drawLine(cs.tertiary, Offset(pad + 8.dp.toPx(), budgetY), Offset(size.width - pad - 8.dp.toPx(), budgetY), 1.dp.toPx(), pathEffect = dash)
    path.reset()
    val startX = pad + 8.dp.toPx()
    val endX = size.width - pad - 8.dp.toPx()
    var px = startX
    var first = true
    while (px <= endX) {
        val wave = max(0f, sin(px * 0.04f + t * 0.05f))
        val py = sy + sparkH - 6.dp.toPx() - wave * (sparkH - 12.dp.toPx())
        if (first) { path.moveTo(px, py); first = false } else path.lineTo(px, py)
        px += 5f
    }
    drawPath(path, if (isSpiking && spec.adaptive) cs.secondary else cs.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
}

private fun DrawScope.drawLepas(spec: TunerPreviewSpec.Lepas, t: Float, cs: ColorScheme) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val boxH = 44.dp.toPx()
    drawRoundRect(cs.surfaceContainer, Offset(pad, topY), Size(size.width - pad * 2, boxH), CornerRadius(10.dp.toPx()))

    val blocks = 9
    val bw = (size.width - pad * 2 - 16.dp.toPx()) / blocks
    val scanIdx = (t * 0.12f).toInt().mod(blocks)
    val capIdx = 6
    val unlocked = spec.targetFps > 60
    for (i in 0 until blocks) {
        val bx = pad + 8.dp.toPx() + i * bw
        val isCap = i == capIdx
        val col = when {
            isCap && unlocked -> cs.secondaryContainer
            isCap -> cs.tertiaryContainer
            i == scanIdx -> cs.primaryContainer
            else -> cs.surfaceContainerHigh
        }
        drawRoundRect(col, Offset(bx + 2f, topY + 10.dp.toPx()), Size((bw - 4f).coerceAtLeast(4f), boxH - 20.dp.toPx()), CornerRadius(4.dp.toPx()))
        if (isCap) {
            drawRoundRect(if (unlocked) cs.secondary else cs.tertiary, Offset(bx + 2f, topY + 10.dp.toPx()), Size((bw - 4f).coerceAtLeast(4f), boxH - 20.dp.toPx()), CornerRadius(4.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
    }

    // Bottom: VSync pulse train
    val botY = topY + boxH + 8.dp.toPx()
    val botH = (size.height - botY - pad).coerceAtLeast(32f)
    drawRoundRect(cs.surfaceContainerLow, Offset(pad, botY), Size(size.width - pad * 2, botH), CornerRadius(10.dp.toPx()))
    val pulses = when { spec.targetFps >= 144 -> 14; spec.targetFps >= 120 -> 11; spec.targetFps >= 90 -> 8; else -> 5 }
    val spacing = (size.width - pad * 2 - 20.dp.toPx()) / pulses
    val phase = (t * 1.4f) % spacing
    val pCol = if (unlocked) cs.secondary else cs.primary
    for (i in 0..pulses) {
        val px = pad + 10.dp.toPx() + i * spacing - phase
        if (px < pad + 6.dp.toPx() || px > size.width - pad - 6.dp.toPx()) continue
        drawLine(pCol, Offset(px, botY + botH - 8.dp.toPx()), Offset(px, botY + 12.dp.toPx()), 2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(pCol, 2.5.dp.toPx(), Offset(px, botY + 10.dp.toPx()))
    }
}

private fun DrawScope.drawKelir(spec: TunerPreviewSpec.Kelir, t: Float, cs: ColorScheme, path: Path) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val botY = size.height - pad
    val splitX = size.width * 0.6f

    // Left: Z-buffer layered scene
    clipRect(pad, topY, splitX - 4.dp.toPx(), botY) {
        val lw = splitX - pad - 4.dp.toPx()
        drawRoundRect(if (spec.wholeScreen) cs.tertiaryContainer else cs.primaryContainer.copy(alpha = 0.55f), Offset(pad, topY), Size(lw, botY - topY), CornerRadius(10.dp.toPx()))
        path.reset()
        path.moveTo(pad, botY); path.lineTo(pad + lw * 0.3f, topY + 34.dp.toPx()); path.lineTo(pad + lw * 0.62f, botY)
        path.lineTo(pad + lw * 0.85f, topY + 28.dp.toPx()); path.lineTo(pad + lw, botY); path.close()
        drawPath(path, cs.surfaceContainerHigh)

        val sx = pad + lw * 0.52f + sin(t * 0.04f) * 12.dp.toPx()
        drawRoundRect(cs.tertiary, Offset(sx - 12.dp.toPx(), botY - 40.dp.toPx()), Size(24.dp.toPx(), 32.dp.toPx()), CornerRadius(8.dp.toPx()))

        if (!spec.hideHud) {
            val hudCol = if (spec.wholeScreen) cs.tertiary else cs.secondary
            drawRoundRect(if (spec.wholeScreen) cs.tertiaryContainer else cs.surfaceContainerLowest, Offset(pad + 8.dp.toPx(), topY + 8.dp.toPx()), Size(44.dp.toPx(), 22.dp.toPx()), CornerRadius(5.dp.toPx()))
            drawRoundRect(hudCol, Offset(pad + 8.dp.toPx(), topY + 8.dp.toPx()), Size(44.dp.toPx(), 22.dp.toPx()), CornerRadius(5.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
    }

    // Right: 17-point luma curve + 8-color swatch
    val rx = splitX + 4.dp.toPx()
    val rw = size.width - rx - pad
    drawRoundRect(cs.surfaceContainer, Offset(rx, topY), Size(rw, botY - topY), CornerRadius(10.dp.toPx()))
    val cx = rx + 10.dp.toPx()
    val cy = topY + 10.dp.toPx()
    val cw = (rw - 20.dp.toPx()).coerceAtLeast(16f)
    val ch = (botY - topY - 34.dp.toPx()).coerceAtLeast(16f)
    drawRect(cs.outlineVariant, Offset(cx, cy), Size(cw, ch), style = Stroke(1.dp.toPx()))
    path.reset()
    val gamma = if (spec.wholeScreen) 0.72f else 0.88f
    for (i in 0..16) {
        val u = i / 16f
        val v = u.pow(gamma)
        val px = cx + u * cw
        val py = cy + ch - v * ch
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    drawPath(path, cs.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))

    val swatches = arrayOf(cs.primaryContainer, cs.primary, cs.secondaryContainer, cs.secondary, cs.tertiaryContainer, cs.tertiary, cs.errorContainer, cs.onSurface)
    val sw = cw / swatches.size
    swatches.forEachIndexed { idx, col ->
        drawRect(col, Offset(cx + idx * sw, botY - 16.dp.toPx()), Size((sw - 2f).coerceAtLeast(2f), 8.dp.toPx()))
    }
}

private fun DrawScope.drawPerf(spec: TunerPreviewSpec.Perf, t: Float, cs: ColorScheme, path: Path, dash: PathEffect) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val botY = size.height - pad
    drawRoundRect(cs.surfaceContainer, Offset(pad, topY), Size(size.width - pad * 2, botY - topY), CornerRadius(10.dp.toPx()))

    val floorY = botY - 12.dp.toPx()
    val chartH = (botY - topY - 24.dp.toPx()).coerceAtLeast(24f)
    val userFrac = ((spec.peakGhz - 1f) / 2.2f).coerceIn(0.15f, 0.95f)
    val thermFrac = ((spec.thermalCapGhz - 1f) / 2.2f).coerceIn(0.15f, 0.95f)
    val userY = floorY - userFrac * chartH
    val thermY = floorY - thermFrac * chartH
    val effY = max(userY, thermY)

    drawRect(cs.primaryContainer.copy(alpha = 0.45f), Offset(pad + 8.dp.toPx(), userY), Size(size.width - pad * 2 - 16.dp.toPx(), floorY - userY))
    drawLine(cs.primary, Offset(pad + 8.dp.toPx(), userY), Offset(size.width - pad - 8.dp.toPx(), userY), 1.5.dp.toPx())
    drawLine(cs.tertiary, Offset(pad + 8.dp.toPx(), thermY), Offset(size.width - pad - 8.dp.toPx(), thermY), 1.5.dp.toPx(), pathEffect = dash)

    path.reset()
    val sx = pad + 10.dp.toPx()
    val ex = size.width - pad - 10.dp.toPx()
    var x = sx
    var first = true
    while (x <= ex) {
        val demand = 0.25f + 0.72f * abs(sin((x + t * 2f) * 0.025f))
        val py = max(effY, floorY - demand * chartH)
        if (first) { path.moveTo(x, py); first = false } else path.lineTo(x, py)
        x += 5f
    }
    drawPath(path, cs.secondary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
}

private fun DrawScope.drawTouch(spec: TunerPreviewSpec.Touch, t: Float, cs: ColorScheme) {
    val px = 22.dp.toPx()
    val py = 30.dp.toPx()
    val pw = size.width - px * 2
    val ph = size.height - py - 12.dp.toPx()
    drawRoundRect(cs.surfaceContainerLow, Offset(px, py), Size(pw, ph), CornerRadius(14.dp.toPx()))
    drawRoundRect(cs.outlineVariant, Offset(px, py), Size(pw, ph), CornerRadius(14.dp.toPx()), style = Stroke(1.5.dp.toPx()))

    val zoneW = spec.edgeLevel * 14.dp.toPx()
    if (zoneW > 0f) {
        drawRoundRect(cs.errorContainer, Offset(px + 2f, py + 2f), Size(zoneW, ph - 4f), CornerRadius(12.dp.toPx()))
        drawRoundRect(cs.errorContainer, Offset(px + pw - 2f - zoneW, py + 2f), Size(zoneW, ph - 4f), CornerRadius(12.dp.toPx()))
    }
    // Simulated palm touch on left edge
    drawCircle(if (zoneW >= 10.dp.toPx()) cs.error else cs.tertiary, 6.dp.toPx(), Offset(px + 10.dp.toPx(), py + ph * 0.62f))
    // Active center swipe samples
    val cx = size.width / 2f
    val cy = py + ph / 2f
    for (i in 0 until 8) {
        val a = t * 0.06f - i * 0.28f
        drawCircle(if (i == 0) cs.primary else cs.primaryContainer, if (i == 0) 4.5.dp.toPx() else 2.5.dp.toPx(), Offset(cx + cos(a) * 32.dp.toPx(), cy + sin(a) * 18.dp.toPx()))
    }
}

private fun DrawScope.drawHentak(spec: TunerPreviewSpec.Hentak, t: Float, cs: ColorScheme, path: Path) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val col = when (spec.source) { 0 -> cs.secondary; 1 -> cs.tertiary; else -> cs.error }

    // Top: audio transient wave
    val waveH = 44.dp.toPx()
    drawRoundRect(cs.surfaceContainer, Offset(pad, topY), Size(size.width - pad * 2, waveH), CornerRadius(10.dp.toPx()))
    path.reset()
    val sx = pad + 8.dp.toPx()
    val ex = size.width - pad - 8.dp.toPx()
    var x = sx
    var first = true
    while (x <= ex) {
        val burst = if (((x + t * 2.5f) / 48f).toInt() % 2 == 0) (if (spec.strong) 16.dp.toPx() else 12.dp.toPx()) else 3.dp.toPx()
        val y = topY + waveH / 2f + sin((x + t * 3.2f) * 0.26f) * burst
        if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
        x += 4f
    }
    drawPath(path, col, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))

    // Bottom: linear motor impulse bars
    val botY = topY + waveH + 8.dp.toPx()
    val botH = (size.height - botY - pad).coerceAtLeast(32f)
    drawRoundRect(cs.surfaceContainerLow, Offset(pad, botY), Size(size.width - pad * 2, botH), CornerRadius(10.dp.toPx()))
    val bars = 16
    val bw = (size.width - pad * 2 - 16.dp.toPx()) / bars
    for (i in 0 until bars) {
        val hit = sin(t * 0.16f - i * 0.5f) > 0.35f
        val bh = if (hit) botH * (if (spec.strong) 0.72f else 0.55f) else botH * 0.18f
        drawRoundRect(if (hit) col else cs.surfaceContainerHigh, Offset(pad + 8.dp.toPx() + i * bw + 2f, botY + botH - 6.dp.toPx() - bh), Size((bw - 4f).coerceAtLeast(2f), bh), CornerRadius(2.dp.toPx()))
    }
}

private fun DrawScope.drawNada(spec: TunerPreviewSpec.Nada, t: Float, cs: ColorScheme) {
    val pad = 10.dp.toPx()
    val topY = 28.dp.toPx()
    val botY = size.height - pad
    drawRoundRect(cs.surfaceContainer, Offset(pad, topY), Size(size.width - pad * 2, botY - topY), CornerRadius(10.dp.toPx()))
    val bands = 14
    val bw = (size.width - pad * 2 - 16.dp.toPx()) / bands
    val maxH = (botY - topY - 20.dp.toPx()).coerceAtLeast(20f)
    for (i in 0 until bands) {
        val boost = spec.enabled && i in 7..11
        val base = if (boost) 0.82f else 0.36f
        val anim = 0.08f * sin(t * 0.12f + i * 0.7f)
        val bh = ((base + anim) * maxH).coerceIn(6f, maxH)
        drawRoundRect(
            if (boost) cs.secondary else cs.primary,
            Offset(pad + 8.dp.toPx() + i * bw + 2f, botY - 10.dp.toPx() - bh),
            Size((bw - 4f).coerceAtLeast(2f), bh),
            CornerRadius(3.dp.toPx()),
        )
    }
}
