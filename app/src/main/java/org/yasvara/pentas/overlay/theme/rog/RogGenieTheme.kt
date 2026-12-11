/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme.rog

import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.TunerTab
import org.yasvara.pentas.overlay.theme.GamebarTheme
import org.yasvara.pentas.overlay.theme.OverlayAnchor
import org.yasvara.pentas.overlay.theme.ThemeQuickSwitcherOverlay
import org.yasvara.pentas.overlay.theme.ThemeTileIcon
import org.yasvara.pentas.overlay.theme.applyRogThermal
import org.yasvara.pentas.overlay.theme.currentRogMode
import org.yasvara.pentas.overlay.theme.formatWatts
import org.yasvara.pentas.overlay.theme.openGameSettings
import org.yasvara.pentas.overlay.theme.rememberBypassCharging
import org.yasvara.pentas.overlay.theme.rememberMediaVolume
import org.yasvara.pentas.overlay.theme.rttColor
import org.yasvara.pentas.overlay.theme.themeAccent
import org.yasvara.pentas.overlay.theme.themePanelAlpha
import org.yasvara.pentas.overlay.ui.rememberClock
import org.yasvara.pentas.telemetry.TelemetrySnapshot
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.thermal.ThermalProfiles
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class RogModePalette(
    val title: String,
    val modeColor: Color,
    val barTrack: Color,
    val barFillBottom: Color,
    val sideLine: Color,
    val dotGlow: Color,
)

private val ROG_PALETTES = listOf(
    RogModePalette("X-MODE", Color(0xFFFF0029), Color(0xFF4E0004), Color(0xFF551FE3), Color(0xFFFF0029), Color(0xFFBD0100)),
    RogModePalette("DYNAMIC", Color(0xFFF94B00), Color(0xFF4D4D4D), Color(0xFF3A0AE6), Color(0xFF969696), Color(0xFFFF4A10)),
    RogModePalette("ULTRA DURABLE", Color(0xFF00FF94), Color(0xFF4D4D4D), Color(0xFF620AE6), Color(0xFF969696), Color(0xFF00BD57)),
    RogModePalette("ADVANCED", Color(0xFF4DB4FF), Color(0xFF4D4D4D), Color(0xFF76009F), Color(0xFF969696), Color(0xFF00AEFF)),
)

private data class RogWingEntry(
    val id: String,
    val label: String,
    val active: Boolean,
    val onClick: () -> Unit,
    val icon: @Composable (Color) -> Unit,
)

private data class RogNeonStrokes(
    val outer: Stroke,
    val mid: Stroke,
    val inner: Stroke,
    val core: Stroke,
) {
    constructor(coreWidth: Float, haloWidth: Float) : this(
        outer = Stroke(haloWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        mid = Stroke(haloWidth * 0.52f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        inner = Stroke(coreWidth * 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        core = Stroke(coreWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/**
 * Exact OEM vector paths parsed directly from `com.asus.gamewidget` v9.9.0.64 resources
 * (`main_panel_bg.xml`, `main_panel_side_line.xml`, `main_panel_sidebar_bg.xml`,
 *  `main_panel_center_frame.xml`, `sub_panel_background.xml`, `sub_panel_expand_btn.xml`).
 */
private object RogPaths {
    private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

    // Pre-allocated Stroke instances to avoid per-frame allocations inside Canvas draw passes
    val stroke1_8 = Stroke(1.8f)
    val stroke2_0 = Stroke(2f)
    val stroke2_2 = Stroke(2.2f)
    val stroke2_4Round = Stroke(2.4f, cap = StrokeCap.Round)
    val stroke6_0 = Stroke(6f)
    val neonRim = RogNeonStrokes(coreWidth = 1.8f, haloWidth = 10f)
    val neonSideLand = RogNeonStrokes(coreWidth = 2.4f, haloWidth = 18f)
    val neonSidePort = RogNeonStrokes(coreWidth = 2.4f, haloWidth = 16f)

    // Precomputed Dot-Matrix Radial Glow Orb coordinates & alpha in native `612 x 272` console space
    val orbDots: List<Triple<Float, Float, Float>> by lazy {
        buildList {
            val cx = 306f
            val cy = 148f
            val maxR = 148f
            val step = 14f
            val half = 3.1f
            var gy = cy - maxR
            while (gy <= cy + maxR) {
                var gx = cx - maxR
                while (gx <= cx + maxR) {
                    val d = hypot(gx - cx, gy - cy)
                    if (d <= maxR) {
                        val a = (1f - d / maxR).coerceIn(0f, 1f) * 0.85f
                        add(Triple(gx - half, gy - half, a))
                    }
                    gx += step
                }
                gy += step
            }
        }
    }

    val orbCornerTicks: List<Pair<Offset, Offset>> = listOf(
        Offset(306f - 105f, 148f - 105f) to Offset(306f - 88f, 148f - 88f),
        Offset(306f + 105f, 148f - 105f) to Offset(306f + 88f, 148f - 88f),
        Offset(306f - 105f, 148f + 105f) to Offset(306f - 88f, 148f + 88f),
        Offset(306f + 105f, 148f + 105f) to Offset(306f + 88f, 148f + 88f),
    )

    // `drawable-land/main_panel_bg.xml` (viewport 2211 x 386)
    val mainHull: Path by lazy {
        parse("M2203.9,311c8.7,-7.7 9.6,-21 2,-29.8L1999.7,42.7c-9.7,-11.2 -23.5,-17.9 -38.3,-18.6L1453.6,-0.2c-11.7,-0.6 -23.2,2.7 -32.8,9.2l-89.3,60.5c-8.9,6 -19.5,9.3 -30.3,9.3H909.7c-10.8,0 -21.3,-3.2 -30.3,-9.3L790.2,9c-9.7,-6.5 -21.2,-9.8 -32.9,-9.2L249.4,24.1c-14.8,0.7 -28.6,7.4 -38.3,18.6L5.2,281.1c-7.6,8.8 -6.7,22.2 2.1,29.9l85.7,74.8h2026.8L2203.9,311z")
    }
    val centerDomeFill: Path by lazy {
        parse("M909.7,78.8h391.4c10.8,0 21.3,-3.2 30.3,-9.3l63.6,-43.1c-85.9,-11.9 -184.6,-18.7 -289.6,-18.7s-203.7,6.7 -289.6,18.7l63.6,43.1C888.4,75.6 898.9,78.8 909.7,78.8z")
    }
    val centerDomeArc: Path by lazy {
        parse("M1395.1,26.4c-85.9,-11.9 -184.6,-18.7 -289.6,-18.7s-203.7,6.7 -289.6,18.7")
    }
    val wingContoursLeft: List<Pair<Path, Stroke>> by lazy {
        listOf(
            parse("M154.4,385.7l-57.9,-58.1c-9.8,-8.2 -11.1,-22.8 -2.9,-32.6c0.1,-0.1 0.1,-0.2 0.2,-0.2L341.5,20.3") to Stroke(1.5f),
            parse("M178.7,385.7l-58.1,-58.5c-9.8,-8.3 -11.1,-23 -2.8,-32.8c0,0 0.1,-0.1 0.1,-0.1L338.9,48.9c1.2,-1.5 27.8,-29.9 29.7,-30") to Stroke(1.3f),
            parse("M203,385.7l-58.3,-59c-9.8,-8.4 -11,-23.2 -2.7,-33L364.5,46.1c2.5,-3 27.3,-28.3 31,-28.5") to Stroke(1.1f),
            parse("M227.3,385.7l-58.4,-59.4c-9.9,-8.4 -11.1,-23.3 -2.7,-33.2l224,-250c3.7,-4.4 26.7,-26.8 32.4,-27") to Stroke(0.9f),
            parse("M251.6,385.7L193,325.9c-9.9,-8.5 -11.1,-23.3 -2.7,-33.3L415.8,40.4c4.9,-5.9 26.2,-25.2 33.8,-25.6") to Stroke(0.72f),
            parse("M275.9,385.7l-58.8,-60.3c-9.9,-8.5 -11.1,-23.4 -2.7,-33.4l227,-254.5c6.2,-7.4 25.7,-23.6 35.1,-24.1") to Stroke(0.54f),
            parse("M300.2,385.7l-59,-60.7c-9.9,-8.6 -11.1,-23.5 -2.7,-33.5L467.1,34.7c7.4,-8.9 25.1,-22.1 36.5,-22.7") to Stroke(0.36f),
            parse("M324.5,385.7l-59.2,-61.1c-9.9,-8.6 -11.1,-23.6 -2.7,-33.7L492.7,31.9c8.6,-10.4 24.6,-20.5 37.8,-21.2") to Stroke(0.2f),
        )
    }
    val wingContoursRight: List<Pair<Path, Stroke>> by lazy {
        listOf(
            parse("M2059,385.7l57.9,-58.1c9.8,-8.2 11.1,-22.8 2.9,-32.6c-0.1,-0.1 -0.1,-0.2 -0.2,-0.2L1871.9,20.3") to Stroke(1.5f),
            parse("M2034.7,385.7l58.1,-58.5c9.8,-8.3 11.1,-23 2.8,-32.8c0,0 -0.1,-0.1 -0.1,-0.1L1874.6,48.9c-1.2,-1.5 -27.8,-29.9 -29.7,-30") to Stroke(1.3f),
            parse("M2010.4,385.7l58.3,-59c9.9,-8.4 11.1,-23.1 2.7,-33L1849,46.1c-2.5,-3 -27.3,-28.3 -31,-28.5") to Stroke(1.1f),
            parse("M1986.1,385.7l58.4,-59.4c9.9,-8.4 11.1,-23.3 2.7,-33.2l-224,-250c-3.7,-4.4 -26.7,-26.8 -32.4,-27") to Stroke(0.9f),
            parse("M1961.8,385.7l58.6,-59.8c9.9,-8.5 11.1,-23.3 2.7,-33.3L1797.7,40.4c-4.9,-5.9 -26.2,-25.2 -33.8,-25.6") to Stroke(0.72f),
            parse("M1937.6,385.7l58.8,-60.3c9.9,-8.5 11.1,-23.4 2.7,-33.4L1772,37.5c-6.2,-7.4 -25.7,-23.6 -35.1,-24.1") to Stroke(0.54f),
            parse("M1913.3,385.7l59,-60.7c9.9,-8.6 11.1,-23.5 2.7,-33.5L1746.4,34.7c-7.4,-8.9 -25.1,-22.1 -36.5,-22.7") to Stroke(0.36f),
            parse("M1889,385.7l59.2,-61.1c9.9,-8.6 11.1,-23.6 2.7,-33.7L1720.7,31.9c-8.7,-10.4 -24.6,-20.5 -37.8,-21.2") to Stroke(0.2f),
        )
    }

    // `drawable/main_panel_side_line.xml` (viewport 1228 x 513)
    val sideLine: Path by lazy {
        parse("M1183,206.1H987.1c-10.8,0 -21.3,-3.2 -30.3,-9.3l-89.4,-60.5c-9.7,-6.5 -21.2,-9.8 -32.8,-9.2l-508.2,24.3c-14.8,0.7 -28.6,7.4 -38.3,18.6L82.2,408.4c-7.6,8.8 -6.7,22.2 2.1,29.9L170,513")
    }

    // `drawable/main_panel_sidebar_bg.xml` (viewport 393 x 401, ordered bottom=0 to top=5)
    val sideBarSegments: List<Path> by lazy {
        listOf(
            parse("M129.69,401h34c-14.17,-14.12 -30,-29.36 -41.77,-41.36H81.17l20.42,17.11Z"),
            parse("M115.3,291.75H46.09l-4,4.59 -0.2,0.23a23.13,23.13 0,0 0,2.89 32.57l23.84,20H112c-3.62,-4.07 -6.16,-7.32 -7.16,-9.4 -7.3,-15.29 -7.1,-25 6.08,-42.64C111.57,296.27 113.07,294.43 115.3,291.75Z"),
            parse("M174.41,223.9h-70L65,269.73l-9.93,11.54h69.16C135.64,268 153.42,247.54 174.41,223.9Z"),
            parse("M235.84,156H162.79l-49.34,57.39h70.34C200.05,195.2 217.83,175.55 235.84,156Z"),
            parse("M300.39,88.15H221.16l-49.34,57.37h73.75C264.33,125.34 283.08,105.62 300.39,88.15Z"),
            parse("M310.89,77.65C328.7,60 344.5,45.41 356.5,36l-70.87,3.57a55.35,55.35 0,0 0,-39.19 19.19L230.2,77.65Z"),
        )
    }

    // `drawable/main_panel_center_frame.xml` (viewport 612 x 272)
    val centerFrame: Path by lazy {
        parse("M138.2,2.8h-33.8c-9.4,0 -17.7,6 -20.6,14.9l-90.9,277C-10.8,306 -4.6,318.3 6.8,322c2.2,0.7 4.5,1.1 6.8,1.1h584.9c12,0 21.7,-9.7 21.7,-21.6c0,-2.3 -0.4,-4.6 -1.1,-6.8l-90.9,-277C525.3,8.8 517,2.8 507.6,2.8h-33.7")
    }

    // `drawable/sub_panel_background.xml` (viewport 1292.3 x 271)
    val subPanelArch: Path by lazy {
        parse("M330.8,193.1l25.7,17.4l-0.1-0.8c88.2-12.2,188.4-18.7,289.7-18.7s201.5,6.5,289.7,18.7l-0.1,0.8l0,0 l25.7-17.4c9.6-6.6,21.2-9.8,32.8-9.2l297.3,14.2v-1.6l0,0c-0.3-18.7-8.1-28.5-18.8-35.6L1110.6,54.5c-6.9-4.5-14.9-6.9-23.1-6.9 c0,0-278.7-6.5-441.4-6.5S206,47.6,206,47.6c-8.2,0-16.2,2.4-23.1,6.9L20.7,160.2c-10.9,7.2-20,11.3-20,37.5v0.4L298,183.9 C309.6,183.3,321.2,186.5,330.8,193.1z")
    }
    val subPanelRimTop: Path by lazy {
        parse("M0.7,197.7c0,-26.2 9.1,-30.3 20,-37.5L182.9,54.5c6.9,-4.5 14.9,-6.9 23.1,-6.9c0,0 277.4,-6.5 440.1,-6.5s441.4,6.5 441.4,6.5c8.2,0 16.2,2.4 23.1,6.9l162.1,106.4c10.7,7.1 18.5,16.9 18.8,35.6")
    }

    // `drawable/sub_panel_expand_btn.xml` (viewport 276.5 x 41.5)
    val subExpandTab: Path by lazy {
        parse("M233.6,40c6.3,0,18.6,0.7,18.6,0.7l-17.6-24.1c-4.2-5.8-10.9-9.2-18.1-9.2H59.9c-7.2,0-13.9,3.4-18.1,9.2 L24.4,40.4c0,0,13.1-0.5,20-0.5c0,0,39.8-1.4,93.9-1.4S233.6,40,233.6,40z")
    }
    val subExpandChevron: Path by lazy {
        parse("M114.6,28.1l22.7-9.1c1.2-0.5,2.5-0.5,3.7,0l22.7,9.7")
    }
    // `drawable/sub_panel_expand_underline.xml` (viewport 364.18 x 8.03)
    val subExpandUnderline: Path by lazy {
        parse("M0.06,6.68C43.88,3.33,102.67 0.75 ,179.79 0.75 c79,0,139.42,2.87,184.33,6.53")
    }
}

/**
 * 1:1 ASUS ROG Game Genie Cockpit (`com.asus.gamewidget` v9.9.0.64):
 * - Uses exact OEM vector paths (`main_panel_bg`, `main_panel_side_line`, `main_panel_sidebar_bg`,
 *   `main_panel_center_frame`, `sub_panel_background`, `sub_panel_expand_btn`) scaled in the native
 *   `2211 x 591` landscape coordinate system and rotated 90° edge-docked portrait spine.
 * - 4 dynamic ROG themes (`X-MODE #FF0029`, `DYNAMIC #F94B00`, `ULTRA DURABLE #00FF94`, `ADVANCED #4DB4FF`).
 * - White-hot neon wing perimeter halo, 6-segment diagonal CPU/GPU chevrons, dot-matrix radial orb,
 *   glowing white mode & GAME GENIE typography, angled `-2.5°`/`+2.5°` hex sliders, expandable upper
 *   Mode/Info deck, and Left (Toggles) & Right (Tools) wings fully populated with real Pentas features.
 */
@Singleton
class RogGenieTheme @Inject constructor() : GamebarTheme {
    override val id = "rog"
    override val name = "ROG Game Genie"
    override val tag = "1:1 Cockpit"
    override val description = "Exact 2211px fighter cockpit hull, white-hot neon wings, 6-seg CPU/GPU chevrons, hex sliders & Mode/Info deck."
    override val anchor = OverlayAnchor.BOTTOM_CENTER
    override val signatureAccent = Color(0xFFFF0029)
    override val iconRes = R.drawable.ic_brand_rog
    override val sortOrder = 4

    @Composable
    override fun Render(mode: Int, onLeft: Boolean, close: () -> Unit) {
        val o = LocalOverlay.current
        val ctx = LocalContext.current
        val haptic = LocalHapticFeedback.current
        val cfg = LocalConfiguration.current
        val isLand = cfg.screenWidthDp > cfg.screenHeightDp
        val pickerOpen by o.state.themePickerOpen
        val alpha = themePanelAlpha()

        val pkg = o.pkg
        LaunchedEffect(pkg) { if (pkg != null) o.state.profile.intValue = ThermalProfiles.canonicalIndex(o.perApp.thermalProfile(pkg)) }
        val rogMode = currentRogMode(o.state.profile.intValue)
        val rawPal = ROG_PALETTES[rogMode.coerceIn(0, ROG_PALETTES.lastIndex)]
        val modeColor by animateColorAsState(themeAccent(rawPal.modeColor), label = "rogModeCol")
        val pal = rawPal.copy(
            modeColor = modeColor,
            sideLine = if (rogMode == 0) modeColor else rawPal.sideLine,
        )

        var subExpanded by remember { mutableStateOf(false) }
        var subTabInfo by remember { mutableStateOf(false) } // false = System Modes, true = Live Info

        val brightness by o.brightness.level
        val autoBright by o.brightness.auto
        val (volume, setVolume) = rememberMediaVolume()
        val (_, bypassOn, toggleBypass) = rememberBypassCharging()

        // Left/Top Wing: Pentas Quick Toggles + Bypass + Lock Brightness (always populated!)
        val leftWing = buildList {
            o.tiles.toggles.forEach { t ->
                val on = t.observeEnabled().value
                add(
                    RogWingEntry(t.id, t.label, on, {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        t.toggle()
                    }) { tint -> ThemeTileIcon(t, tint, 15.dp) },
                )
            }
            add(
                RogWingEntry("rog_bypass", "Bypass", bypassOn, {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    toggleBypass()
                }) { tint -> Glyph(R.drawable.sym_bolt, tint, 15.dp) },
            )
            add(
                RogWingEntry("rog_lock_bright", "Lock Bright", !autoBright, {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.brightness.toggleAuto()
                }) { tint -> Glyph(R.drawable.sym_brightness_auto, tint, 15.dp) },
            )
        }

        // Right/Bottom Wing: Pentas Tools + Record + Float Apps + Battery (always populated!)
        val rightWing = buildList {
            o.tiles.tools.forEach { t ->
                val on = t.observeEnabled().value
                add(
                    RogWingEntry(t.id, t.label, on, {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        t.toggle()
                    }) { tint -> ThemeTileIcon(t, tint, 15.dp) },
                )
            }
            add(
                RogWingEntry("rog_record", "Record", o.state.recording.value, {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.open(Page.RECORD)
                }) { tint -> Glyph(R.drawable.sym_monitoring, tint, 15.dp) },
            )
            add(
                RogWingEntry("rog_apps", "Float Apps", false, {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.appsPin.value = false
                    o.state.open(Page.APPS)
                }) { tint -> Glyph(R.drawable.sym_picture_in_picture, tint, 15.dp) },
            )
            add(
                RogWingEntry("rog_battery", "Battery", false, {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.open(Page.BATTERY)
                }) { tint -> Glyph(R.drawable.sym_battery_charging_full, tint, 15.dp) },
            )
        }

        if (isLand) {
            RogLandscapeCockpit(
                pal = pal,
                alpha = alpha,
                rogMode = rogMode,
                subExpanded = subExpanded,
                subTabInfo = subTabInfo,
                pickerOpen = pickerOpen,
                brightness = brightness,
                volume = volume,
                leftWing = leftWing,
                rightWing = rightWing,
                onToggleSubExpand = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    subExpanded = !subExpanded
                },
                onToggleSubInfo = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    subTabInfo = it
                },
                onSelectMode = { idx ->
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    applyRogThermal(o, idx)
                },
                onBrightness = o.brightness::set,
                onVolume = setVolume,
                onOpenTuner = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.tuner(TunerTab.PERF)
                },
                onOpenSettings = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    openGameSettings(o, ctx)
                },
            )
        } else {
            RogPortraitEdgeCockpit(
                onLeft = onLeft,
                pal = pal,
                alpha = alpha,
                rogMode = rogMode,
                subExpanded = subExpanded,
                subTabInfo = subTabInfo,
                pickerOpen = pickerOpen,
                brightness = brightness,
                volume = volume,
                leftWing = leftWing,
                rightWing = rightWing,
                onToggleSubExpand = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    subExpanded = !subExpanded
                },
                onToggleSubInfo = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    subTabInfo = it
                },
                onSelectMode = { idx ->
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    applyRogThermal(o, idx)
                },
                onBrightness = o.brightness::set,
                onVolume = setVolume,
                onOpenTuner = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.tuner(TunerTab.PERF)
                },
                onOpenSettings = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    openGameSettings(o, ctx)
                },
            )
        }
    }
}

// ── Landscape 1:1 Unified 2211x591 Fighter Cockpit (`res/layout-land/panel.xml`) ──

@Composable
private fun RogLandscapeCockpit(
    pal: RogModePalette,
    alpha: Float,
    rogMode: Int,
    subExpanded: Boolean,
    subTabInfo: Boolean,
    pickerOpen: Boolean,
    brightness: Float,
    volume: Float,
    leftWing: List<RogWingEntry>,
    rightWing: List<RogWingEntry>,
    onToggleSubExpand: () -> Unit,
    onToggleSubInfo: (Boolean) -> Unit,
    onSelectMode: (Int) -> Unit,
    onBrightness: (Float) -> Unit,
    onVolume: (Float) -> Unit,
    onOpenTuner: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val o = LocalOverlay.current
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Fit `2211 x 591` cleanly to full landscape width (capped at 790dp on tablets)
        val canvasWDp = maxWidth.coerceAtMost(790.dp)
        // `uDp` = 1 native ROG px in dp!
        val uDp = canvasWDp / 2211f
        val topCrop = if (subExpanded) 0f else 150f
        val totalHDp = uDp * (591f - topCrop)
        val hullHDp = uDp * 386f
        val hullTopDp = totalHDp - hullHDp // = (205 - topCrop) * u

        Box(Modifier.size(canvasWDp, totalHDp)) {
            // ── Layer 1: Static Vector Artwork (Sub-Panel Arch + Main Hull + White-Core Neon SideLines + Dot-Matrix Orb) ──
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val u = size.width / 2211f
                        val yOff = -topCrop * u
                        val hullTop = 205f * u + yOff
                        val hullColor = Color.Black.copy(alpha = (0.68f * alpha).coerceIn(0.55f, 0.90f))
                        val contourColor = Color(0xFF4D4D4D).copy(alpha = 0.65f)
                        val dotSize = Size(6.2f, 6.2f)
                        val tickCol = pal.modeColor.copy(alpha = 0.55f)

                        onDrawBehind {
                            // 1A. Sub-Panel background arch (when expanded) OR collapsed dome tab
                            if (subExpanded) {
                                withTransform({
                                    translate(left = 459.35f * u, top = 22f * u + yOff)
                                    scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                                }) {
                                    drawPath(RogPaths.subPanelArch, Color.Black.copy(alpha = 0.52f * alpha))
                                    drawNeonLine(RogPaths.subPanelRimTop, pal.modeColor, RogPaths.neonRim)
                                }
                                // Top collapse trapezoid button (flipped vertically at y=0..42)
                                withTransform({
                                    translate(left = (2211f - 276.5f) / 2f * u, top = 22f * u + yOff)
                                    scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                                }) {
                                    drawPath(RogPaths.subExpandTab, pal.modeColor.copy(alpha = 0.50f))
                                    drawPath(RogPaths.subExpandTab, pal.modeColor, style = RogPaths.stroke1_8)
                                    // Downward chevron
                                    withTransform({
                                        translate(left = 138.25f, top = 23.5f)
                                        scale(scaleX = 1f, scaleY = -1f, pivot = Offset.Zero)
                                        translate(left = -138.25f, top = -23.5f)
                                    }) {
                                        drawPath(RogPaths.subExpandChevron, Color.White, style = RogPaths.stroke2_4Round)
                                    }
                                }
                            } else {
                                // Collapsed expand tab sitting FLUSH right on top of the center dome cradle (`y=167..212`)
                                withTransform({
                                    translate(left = (2211f - 276.5f) / 2f * u, top = 167f * u + yOff)
                                    scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                                }) {
                                    drawPath(RogPaths.subExpandTab, pal.modeColor.copy(alpha = 0.50f))
                                    drawPath(RogPaths.subExpandTab, pal.modeColor, style = RogPaths.stroke1_8)
                                    drawPath(RogPaths.subExpandChevron, Color.White, style = RogPaths.stroke2_4Round)
                                }
                                withTransform({
                                    translate(left = (2211f - 364.18f) / 2f * u, top = 207f * u + yOff)
                                    scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                                }) {
                                    drawPath(RogPaths.subExpandUnderline, pal.modeColor, style = RogPaths.stroke2_0)
                                }
                            }

                            // 1B. Main Fighter-Cockpit Hull (`2211 x 386` at `y = 205u..591u`)
                            withTransform({
                                translate(left = 0f, top = hullTop)
                                scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                            }) {
                                drawPath(RogPaths.mainHull, hullColor)
                                drawPath(RogPaths.centerDomeFill, pal.modeColor.copy(alpha = 0.40f))
                                drawPath(RogPaths.centerDomeArc, pal.modeColor, style = RogPaths.stroke2_2)
                                RogPaths.wingContoursLeft.forEach { (p, st) ->
                                    drawPath(p, contourColor, style = st)
                                }
                                RogPaths.wingContoursRight.forEach { (p, st) ->
                                    drawPath(p, contourColor, style = st)
                                }
                            }

                            // 1D. Glowing White-Core Neon Outer Wing Perimeter Lines (`main_panel_side_line.xml` + `halo_xmode.png`)
                            withTransform({
                                translate(left = -74f * u, top = 78f * u + yOff)
                                scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                            }) {
                                drawNeonLine(RogPaths.sideLine, pal.sideLine, RogPaths.neonSideLand)
                            }
                            withTransform({
                                translate(left = (2211f + 74f) * u, top = 78f * u + yOff)
                                scale(scaleX = -u, scaleY = u, pivot = Offset.Zero)
                            }) {
                                drawNeonLine(RogPaths.sideLine, pal.sideLine, RogPaths.neonSideLand)
                            }

                            // 1E. Center Console Trapezoid Frame (`612 x 272` at `x=799.5u, y=319u`) + Dot-Matrix Orb
                            withTransform({
                                translate(left = 799.5f * u, top = 319f * u + yOff)
                                scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
                            }) {
                                clipRect(0f, 0f, 612f, 272f) {
                                    drawPath(RogPaths.centerFrame, pal.modeColor, style = RogPaths.stroke2_2)
                                    // Twin top accent tabs (`118,0` and `460.9,0`, `33.3 x 5.5`)
                                    drawRect(pal.modeColor, Offset(118f, 0f), Size(33.3f, 6.5f))
                                    drawRect(pal.modeColor, Offset(460.9f, 0f), Size(33.3f, 6.5f))

                                    // Precomputed Dot-Matrix Radial Glow Orb (`300 x 300`, centered `cx=306, cy=148`)
                                    RogPaths.orbDots.forEach { (x, y, a) ->
                                        drawRect(pal.dotGlow.copy(alpha = a), Offset(x, y), dotSize)
                                    }
                                    // 4 subtle corner L-diagonal HUD ticks framing the orb
                                    RogPaths.orbCornerTicks.forEach { (p0, p1) ->
                                        drawLine(tickCol, p0, p1, strokeWidth = 2.5f)
                                    }
                                }
                            }
                        }
                    },
            )

            // ── Layer 1C: Isolated Live CPU & GPU 6-Segment Diagonal Chevron Bars ──
            RogSideBarChevronsLayer(
                topCrop = topCrop,
                pal = pal,
                modifier = Modifier.fillMaxSize(),
            )

            // ── Layer 2: CPU & GPU Angular Corner Labels (`main_panel_cpu_hint` / `gpu_hint`) ──
            Text(
                "CPU",
                style = label((32f * uDp.value).coerceIn(7.5f, 11f).sp, 900).copy(
                    letterSpacing = 1.sp,
                    fontStyle = FontStyle.Italic,
                ),
                color = pal.modeColor,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = uDp * 145f, bottom = uDp * 18f),
            )
            Text(
                "GPU",
                style = label((32f * uDp.value).coerceIn(7.5f, 11f).sp, 900).copy(
                    letterSpacing = 1.sp,
                    fontStyle = FontStyle.Italic,
                ),
                color = pal.modeColor,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = uDp * 145f, bottom = uDp * 18f),
            )

            // ── Layer 3: Expandable Sub-Panel Interactive Controls ──
            if (subExpanded) {
                // Clickable top collapse tab hit target
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = uDp * 18f)
                        .size(uDp * 320f, uDp * 52f)
                        .clickable(onClick = onToggleSubExpand),
                )
                // Sub-panel content row (`y = 70u..205u`, width `1060u` centered)
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = uDp * 72f)
                        .size(uDp * 1040f, uDp * 124f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(uDp * 34f),
                ) {
                    // Left Pill Mode/Info Switch (`sub_panel_switch_container.xml`)
                    RogSubPanelPillSwitch(
                        showInfo = subTabInfo,
                        accent = pal.modeColor,
                        onSelect = onToggleSubInfo,
                    )

                    if (!subTabInfo) {
                        // 4 Circular System Mode Buttons + Edit Square
                        val modes = listOf(
                            Triple(0, "X-Mode", R.drawable.sym_local_fire_department),
                            Triple(1, "Dynamic", R.drawable.sym_speed),
                            Triple(2, "Durable", R.drawable.sym_battery_saver),
                            Triple(3, "Adv", R.drawable.sym_tune),
                        )
                        Row(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            modes.forEach { (idx, tip, iconRes) ->
                                val selected = idx == rogMode
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.clickable { onSelectMode(idx) },
                                ) {
                                    Box(
                                        Modifier
                                            .size((uDp * 92f).coerceIn(28.dp, 36.dp))
                                            .clip(CircleShape)
                                            .background(if (selected) pal.modeColor.copy(alpha = 0.18f) else Color(0x1AFFFFFF))
                                            .border(
                                                1.4.dp,
                                                if (selected) pal.modeColor else Color.White.copy(alpha = 0.72f),
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Glyph(iconRes, if (selected) Color.White else Color(0x99FFFFFF), 16.dp, tip)
                                    }
                                }
                            }
                            // Advanced Edit square (`mode_btn_advanced_edit`)
                            Box(
                                Modifier
                                    .size((uDp * 64f).coerceIn(22.dp, 28.dp))
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0x1AFFFFFF))
                                    .border(1.2.dp, pal.modeColor, RoundedCornerShape(5.dp))
                                    .clickable(onClick = onOpenTuner),
                                contentAlignment = Alignment.Center,
                            ) {
                                Glyph(R.drawable.sym_edit, Color.White, 13.dp, "Edit mode")
                            }
                            if (o.settings.quickThemeSwitcherState.value) {
                                Box(
                                    Modifier
                                        .size((uDp * 64f).coerceIn(22.dp, 28.dp))
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0x1AFFFFFF))
                                        .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(5.dp))
                                        .clickable { o.state.themePickerOpen.value = !o.state.themePickerOpen.value },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Glyph(R.drawable.sym_palette, Color.White, 13.dp, "Switch theme")
                                }
                            }
                        }
                    } else {
                        // 5-Metric Live Telemetry Info Row (`sub_panel_content_info.xml`)
                        RogLiveTelemetryRow(
                            modeColor = pal.modeColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                // Clickable collapsed expand tab hit target right over the dome arch
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = uDp * (160f - topCrop))
                        .size(uDp * 340f, uDp * 54f)
                        .clickable(onClick = onToggleSubExpand),
                )
            }

            // ── Layer 4: Angled Brightness (-2.5°) & Volume (+2.5°) Hex Sliders FLUSH on upper wing decks ──
            RogHexSlider(
                value = brightness,
                onChange = onBrightness,
                iconRes = R.drawable.sym_brightness_7,
                accent = pal.modeColor,
                tiltDeg = -2.5f,
                modifier = Modifier
                    .offset(x = uDp * 320f, y = hullTopDp - uDp * 44f)
                    .size(uDp * 410f, uDp * 78f),
            )
            RogHexSlider(
                value = volume,
                onChange = onVolume,
                iconRes = R.drawable.sym_music_note,
                accent = pal.modeColor,
                tiltDeg = 2.5f,
                modifier = Modifier
                    .offset(x = uDp * 1481f, y = hullTopDp - uDp * 44f)
                    .size(uDp * 410f, uDp * 78f),
            )

            // ── Layer 5: Left Wing — 3x2 Scrollable Pentas Toggles (`x=277u, w=510u, h=328u`) ──
            RogWingGrid(
                entries = leftWing,
                accent = pal.modeColor,
                columns = 3,
                circleDp = (uDp * 68f).coerceIn(24.dp, 32.dp),
                modifier = Modifier
                    .offset(x = uDp * 276f, y = uDp * (260f - topCrop))
                    .size(uDp * 512f, uDp * 326f),
            )

            // ── Layer 6: Center Console (`x=800u, w=612u, h=307u`) ──
            Box(
                Modifier
                    .offset(x = uDp * 800f, y = uDp * (284f - topCrop))
                    .size(uDp * 612f, uDp * 307f),
            ) {
                // Top 74u status strip: Clock (`#939393`) + Slanted 6-Bar `#00FF49` Battery
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = uDp * 16f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(uDp * 24f),
                ) {
                    Text(
                        rememberClock(),
                        style = num((27f * uDp.value).coerceIn(8.5f, 11f).sp, 600),
                        color = Color(0xFF939393),
                    )
                    RogBatteryReadout(fontSizeSp = (27f * uDp.value).coerceIn(8.5f, 11f))
                }

                // Glowing PURE WHITE + mode-color neon halo Mode Title + GAME GENIE (matches real PNGs!)
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(top = uDp * 28f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectMode((rogMode + 1) % 4) }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val glowRadiusPx = with(density) { 10.dp.toPx() }
                    Text(
                        pal.title,
                        style = label((38f * uDp.value).coerceIn(10f, 14f).sp, 900).copy(
                            letterSpacing = 2.2.sp,
                            shadow = Shadow(color = pal.modeColor, offset = Offset.Zero, blurRadius = glowRadiusPx),
                        ),
                        color = Color.White,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(uDp * 8f))
                    Text(
                        "GAME GENIE",
                        style = label((46f * uDp.value).coerceIn(11.5f, 16.5f).sp, 900).copy(
                            letterSpacing = 2.8.sp,
                            fontStyle = FontStyle.Italic,
                            shadow = Shadow(color = pal.modeColor, offset = Offset.Zero, blurRadius = glowRadiusPx * 1.25f),
                        ),
                        color = Color.White,
                        maxLines = 1,
                    )
                }

                // Bottom-Left: Armoury / Pentas Tuner (`main_panel_center_btn_ac`)
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = uDp * 48f, bottom = uDp * 22f)
                        .size((uDp * 86f).coerceIn(26.dp, 34.dp))
                        .clip(CircleShape)
                        .clickable(onClick = onOpenTuner),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.sym_tune, Color(0xE6FFFFFF), 17.dp, "Tuner")
                }

                // Bottom-Right: Settings (`main_panel_center_btn_settings`)
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = uDp * 48f, bottom = uDp * 22f)
                        .size((uDp * 86f).coerceIn(26.dp, 34.dp))
                        .clip(CircleShape)
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.sym_settings, Color(0xE6FFFFFF), 17.dp, "Settings")
                }
            }

            // ── Layer 7: Right Wing — 3x2 Scrollable Pentas Tools (`x=1424u, w=510u, h=328u`) ──
            RogWingGrid(
                entries = rightWing,
                accent = pal.modeColor,
                columns = 3,
                circleDp = (uDp * 68f).coerceIn(24.dp, 32.dp),
                modifier = Modifier
                    .offset(x = uDp * 1424f, y = uDp * (260f - topCrop))
                    .size(uDp * 512f, uDp * 326f),
            )

            // Quick Theme Switcher popover (when triggered)
            ThemeQuickSwitcherOverlay(
                visible = pickerOpen,
                onDismiss = { o.state.themePickerOpen.value = false },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(260.dp)
                    .padding(top = 6.dp),
            )
        }
    }
}

// ── Portrait 1:1 Vertical Edge-Docked ROG Fighter Spine (`res/layout/panel.xml` & `panel_r.xml`) ──

@Composable
private fun RogPortraitEdgeCockpit(
    onLeft: Boolean,
    pal: RogModePalette,
    alpha: Float,
    rogMode: Int,
    subExpanded: Boolean,
    subTabInfo: Boolean,
    pickerOpen: Boolean,
    brightness: Float,
    volume: Float,
    leftWing: List<RogWingEntry>,
    rightWing: List<RogWingEntry>,
    onToggleSubExpand: () -> Unit,
    onToggleSubInfo: (Boolean) -> Unit,
    onSelectMode: (Int) -> Unit,
    onBrightness: (Float) -> Unit,
    onVolume: (Float) -> Unit,
    onOpenTuner: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val o = LocalOverlay.current
    val density = LocalDensity.current
    val cfg = LocalConfiguration.current
    val spineH = (cfg.screenHeightDp - 48).coerceIn(480, 680).dp
    val spineW = 148.dp
    val centerGlowBrush = remember(pal.dotGlow) {
        Brush.radialGradient(listOf(pal.dotGlow.copy(alpha = 0.42f), Color(0x66000000)))
    }

    val spineContent: @Composable () -> Unit = {
        Box(Modifier.size(spineW, spineH)) {
            // Exact OEM cockpit hull rotated 90° onto the left or right vertical edge!
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val u = size.height / 2211f
                        val wScale = size.width / 386f
                        val hullColor = Color.Black.copy(alpha = (0.76f * alpha).coerceIn(0.60f, 0.92f))
                        val contourColor = Color(0xFF4D4D4D).copy(alpha = 0.6f)

                        onDrawBehind {
                            withTransform({
                                if (onLeft) {
                                    translate(left = size.width, top = 0f)
                                    rotate(degrees = 90f, pivot = Offset.Zero)
                                    scale(scaleX = u, scaleY = wScale, pivot = Offset.Zero)
                                } else {
                                    translate(left = 0f, top = size.height)
                                    rotate(degrees = -90f, pivot = Offset.Zero)
                                    scale(scaleX = u, scaleY = wScale, pivot = Offset.Zero)
                                }
                            }) {
                                drawPath(RogPaths.mainHull, hullColor)
                                drawPath(RogPaths.centerDomeFill, pal.modeColor.copy(alpha = 0.40f))
                                drawPath(RogPaths.centerDomeArc, pal.modeColor, style = RogPaths.stroke2_2)
                                RogPaths.wingContoursLeft.forEach { (p, st) ->
                                    drawPath(p, contourColor, style = st)
                                }
                                RogPaths.wingContoursRight.forEach { (p, st) ->
                                    drawPath(p, contourColor, style = st)
                                }
                            }
                            // Glowing white-core neon edge perimeter along the rotated spine
                            withTransform({
                                if (onLeft) {
                                    translate(left = size.width + 127f * wScale, top = -74f * u)
                                    rotate(degrees = 90f, pivot = Offset.Zero)
                                    scale(scaleX = u, scaleY = wScale, pivot = Offset.Zero)
                                } else {
                                    translate(left = -127f * wScale, top = size.height + 74f * u)
                                    rotate(degrees = -90f, pivot = Offset.Zero)
                                    scale(scaleX = u, scaleY = wScale, pivot = Offset.Zero)
                                }
                            }) {
                                drawNeonLine(RogPaths.sideLine, pal.sideLine, RogPaths.neonSidePort)
                            }
                            withTransform({
                                if (onLeft) {
                                    translate(left = size.width + 127f * wScale, top = size.height + 74f * u)
                                    rotate(degrees = 90f, pivot = Offset.Zero)
                                    scale(scaleX = -u, scaleY = wScale, pivot = Offset.Zero)
                                } else {
                                    translate(left = -127f * wScale, top = -74f * u)
                                    rotate(degrees = -90f, pivot = Offset.Zero)
                                    scale(scaleX = -u, scaleY = wScale, pivot = Offset.Zero)
                                }
                            }) {
                                drawNeonLine(RogPaths.sideLine, pal.sideLine, RogPaths.neonSidePort)
                            }
                        }
                    },
            )

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(
                        top = 24.dp,
                        bottom = 24.dp,
                        start = if (onLeft) 8.dp else 14.dp,
                        end = if (onLeft) 14.dp else 8.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top CPU indicator
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("CPU", style = label(8.5.sp, 900).copy(fontStyle = FontStyle.Italic), color = pal.modeColor)
                    RogPortraitUsageText(isCpu = true)
                }

                // Top Wing: 2-Column Scrollable Pentas Toggles
                RogWingGrid(
                    entries = leftWing,
                    accent = pal.modeColor,
                    columns = 2,
                    circleDp = 30.dp,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp),
                )

                // Center ROG Console (Dot-matrix glow + Mode + GAME GENIE + Clock/Batt + Tuner/Settings)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(142.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.2.dp, pal.modeColor, RoundedCornerShape(14.dp))
                        .background(centerGlowBrush)
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(rememberClock(), style = num(8.5.sp, 600), color = Color(0xFF939393))
                            RogBatteryReadout(fontSizeSp = 8.5f, spacingDp = 5.dp)
                        }

                        Column(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onSelectMode((rogMode + 1) % 4) }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val glowPx = with(density) { 8.dp.toPx() }
                            Text(
                                pal.title,
                                style = label(10.5.sp, 900).copy(
                                    letterSpacing = 1.6.sp,
                                    shadow = Shadow(pal.modeColor, Offset.Zero, glowPx),
                                ),
                                color = Color.White,
                                maxLines = 1,
                            )
                            Text(
                                "GAME GENIE",
                                style = label(12.sp, 900).copy(
                                    letterSpacing = 1.6.sp,
                                    fontStyle = FontStyle.Italic,
                                    shadow = Shadow(pal.modeColor, Offset.Zero, glowPx * 1.2f),
                                ),
                                color = Color.White,
                                maxLines = 1,
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onOpenTuner), contentAlignment = Alignment.Center) {
                                Glyph(R.drawable.sym_tune, Color(0xE6FFFFFF), 15.dp, "Tuner")
                            }
                            if (o.settings.quickThemeSwitcherState.value) {
                                Box(
                                    Modifier.size(24.dp).clip(CircleShape).background(Color(0x18FFFFFF))
                                        .clickable { o.state.themePickerOpen.value = !o.state.themePickerOpen.value },
                                    contentAlignment = Alignment.Center,
                                ) { Glyph(R.drawable.sym_palette, Color.White, 13.dp, "Theme") }
                            }
                            Box(Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onOpenSettings), contentAlignment = Alignment.Center) {
                                Glyph(R.drawable.sym_settings, Color(0xE6FFFFFF), 15.dp, "Settings")
                            }
                        }
                    }
                }

                // Bottom Wing: 2-Column Scrollable Pentas Tools
                RogWingGrid(
                    entries = rightWing,
                    accent = pal.modeColor,
                    columns = 2,
                    circleDp = 30.dp,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp),
                )

                // Bottom GPU indicator
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("GPU", style = label(8.5.sp, 900).copy(fontStyle = FontStyle.Italic), color = pal.modeColor)
                    RogPortraitUsageText(isCpu = false)
                }
            }
        }
    }

    // Inner-edge vertical Hex Sliders + side-expanding Mode/Info Deck
    val innerControls: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(
                Modifier.height(spineH).padding(vertical = 72.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                RogVerticalHexSlider(brightness, onBrightness, R.drawable.sym_brightness_7, pal.modeColor)
                // Side pull-out tab for Mode / Info deck
                Box(
                    Modifier
                        .size(22.dp, 68.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pal.modeColor.copy(alpha = 0.45f))
                        .border(1.2.dp, pal.modeColor, RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleSubExpand),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(
                        if ((onLeft && subExpanded) || (!onLeft && !subExpanded)) R.drawable.sym_chevron_left else R.drawable.sym_chevron_right,
                        Color.White,
                        15.dp,
                    )
                }
                RogVerticalHexSlider(volume, onVolume, R.drawable.sym_music_note, pal.modeColor)
            }

            AnimatedVisibility(
                visible = subExpanded,
                enter = expandHorizontally(Kit.fast()) + fadeIn(Kit.fast()),
                exit = shrinkHorizontally(Kit.fast()) + fadeOut(Kit.fast()),
            ) {
                Column(
                    Modifier
                        .width(116.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xCC0A0B10))
                        .border(1.2.dp, pal.modeColor, RoundedCornerShape(16.dp))
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RogSubPanelPillSwitch(subTabInfo, pal.modeColor, onToggleSubInfo)
                    if (!subTabInfo) {
                        listOf(
                            Triple(0, "X-Mode", R.drawable.sym_local_fire_department),
                            Triple(1, "Dynamic", R.drawable.sym_speed),
                            Triple(2, "Durable", R.drawable.sym_battery_saver),
                            Triple(3, "Advanced", R.drawable.sym_tune),
                        ).forEach { (idx, name, icon) ->
                            val sel = idx == rogMode
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) pal.modeColor.copy(alpha = 0.22f) else Color(0x14FFFFFF))
                                    .border(1.dp, if (sel) pal.modeColor else Color(0x33FFFFFF), RoundedCornerShape(10.dp))
                                    .clickable { onSelectMode(idx) }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Glyph(icon, if (sel) pal.modeColor else Color.White, 15.dp)
                                Text(name, style = label(9.5.sp, if (sel) 700 else 500), color = Color.White, maxLines = 1)
                            }
                        }
                    } else {
                        RogPortraitLiveTelemetryColumn(modeColor = pal.modeColor)
                    }
                }
            }
        }
    }

    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onLeft) {
                spineContent()
                innerControls()
            } else {
                innerControls()
                spineContent()
            }
        }
        ThemeQuickSwitcherOverlay(
            visible = pickerOpen,
            onDismiss = { o.state.themePickerOpen.value = false },
            modifier = Modifier
                .align(Alignment.Center)
                .width(240.dp),
        )
    }
}

// ── Shared ROG Drawing & Control Primitives ──────────────────────────────────

/** Leaf telemetry layer for the 6-segment diagonal CPU/GPU chevron bars so only this layer redraws per tick. */
@Composable
private fun RogSideBarChevronsLayer(
    topCrop: Float,
    pal: RogModePalette,
    modifier: Modifier = Modifier,
) {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    val cpuSegs = ((snap.cpuUsageTotal.coerceIn(0, 100) / 100f) * 6f).roundToInt().coerceIn(0, 6)
    val gpuSegs = ((snap.gpuUsage.coerceIn(0, 100) / 100f) * 6f).roundToInt().coerceIn(0, 6)

    Spacer(
        modifier.drawWithCache {
            val u = size.width / 2211f
            val yOff = -topCrop * u
            val fillBrush = Brush.verticalGradient(
                0f to pal.modeColor,
                1f to pal.barFillBottom,
                startY = 36f,
                endY = 401f,
            )
            val haloColor = pal.modeColor.copy(alpha = 0.22f)
            onDrawBehind {
                drawRogSideBarChevrons(u = u, yOff = yOff, leftSide = true, litSegs = cpuSegs, pal = pal, fillBrush = fillBrush, haloColor = haloColor)
                drawRogSideBarChevrons(u = u, yOff = yOff, leftSide = false, litSegs = gpuSegs, pal = pal, fillBrush = fillBrush, haloColor = haloColor)
            }
        },
    )
}

@Composable
private fun RogLiveTelemetryRow(
    modeColor: Color,
    modifier: Modifier = Modifier,
) {
    val o = LocalOverlay.current
    val snap by o.bus.snapshot.collectAsState()
    val fpsHistory by o.fps.realFpsHistory.collectAsState()
    val liveFps = (fpsHistory.lastOrNull() ?: 60f).roundToInt()
    val rtt = snap.net.rttMs
    val cpuGhz = if (snap.cpuFreqMaxKhz > 0L) String.format("%.1f", snap.cpuFreqMaxKhz / 1_000_000f) else "--"
    Row(
        modifier,
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RogInfoMetric(R.drawable.sym_speed, "$liveFps", "FPS", modeColor, Color.White)
        RogInfoMetric(R.drawable.sym_thermostat, "%.0f°".format(snap.cpuTempC), "C", modeColor, Color.White)
        RogInfoMetric(
            R.drawable.sym_wifi,
            if (rtt > 0) "$rtt" else "--",
            "MS",
            modeColor,
            rttColor(rtt, good = Color(0xFF00FF35), mid = Color(0xFFFFFF2C), bad = Color(0xFFFF0029)),
        )
        RogInfoMetric(R.drawable.sym_bolt, formatWatts(snap.batteryPowerW), "W", modeColor, Color.White)
        RogInfoMetric(R.drawable.sym_developer_board, cpuGhz, "GHz", modeColor, Color.White)
    }
}

@Composable
private fun RogPortraitLiveTelemetryColumn(modeColor: Color) {
    val o = LocalOverlay.current
    val snap by o.bus.snapshot.collectAsState()
    val fpsHistory by o.fps.realFpsHistory.collectAsState()
    val liveFps = (fpsHistory.lastOrNull() ?: 60f).roundToInt()
    val rtt = snap.net.rttMs
    val cpuGhz = if (snap.cpuFreqMaxKhz > 0L) String.format("%.1f", snap.cpuFreqMaxKhz / 1_000_000f) else "--"
    RogInfoMetric(R.drawable.sym_speed, "$liveFps", "FPS", modeColor, Color.White)
    RogInfoMetric(R.drawable.sym_thermostat, "%.0f°".format(snap.cpuTempC), "C", modeColor, Color.White)
    RogInfoMetric(
        R.drawable.sym_wifi,
        if (rtt > 0) "$rtt" else "--",
        "MS",
        modeColor,
        rttColor(rtt, good = Color(0xFF00FF35), mid = Color(0xFFFFFF2C), bad = Color(0xFFFF0029)),
    )
    RogInfoMetric(R.drawable.sym_bolt, formatWatts(snap.batteryPowerW), "W", modeColor, Color.White)
    RogInfoMetric(R.drawable.sym_developer_board, cpuGhz, "GHz", modeColor, Color.White)
}

@Composable
private fun RogBatteryReadout(
    fontSizeSp: Float,
    spacingDp: Dp = 4.dp,
) {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacingDp)) {
        RogBatteryGlyph(snap.batteryCapacity)
        Text(
            "${snap.batteryCapacity}%",
            style = num(fontSizeSp.sp, 600),
            color = Color(0xFF939393),
        )
    }
}

@Composable
private fun RogPortraitUsageText(isCpu: Boolean) {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    val pct = if (isCpu) snap.cpuUsageTotal else snap.gpuUsage
    Text("$pct%", style = num(9.sp, 700), color = Color(0xCCFFFFFF))
}

/** Multi-pass white-hot core + neon glow bloom (`main_panel_side_line_halo_xmode.png`). */
private fun DrawScope.drawNeonLine(
    path: Path,
    glowColor: Color,
    strokes: RogNeonStrokes,
) {
    drawPath(path, glowColor.copy(alpha = 0.16f), style = strokes.outer)
    drawPath(path, glowColor.copy(alpha = 0.36f), style = strokes.mid)
    drawPath(path, glowColor.copy(alpha = 0.85f), style = strokes.inner)
    drawPath(path, Color.White.copy(alpha = 0.96f), style = strokes.core)
}

/** Draws exact 6-segment curved diagonal CPU/GPU chevrons (`main_panel_sidebar_bg.xml`). */
private fun DrawScope.drawRogSideBarChevrons(
    u: Float,
    yOff: Float,
    leftSide: Boolean,
    litSegs: Int,
    pal: RogModePalette,
    fillBrush: Brush,
    haloColor: Color,
) {
    withTransform({
        if (leftSide) {
            translate(left = -22f * u, top = 190f * u + yOff)
            scale(scaleX = u, scaleY = u, pivot = Offset.Zero)
        } else {
            translate(left = (2211f + 22f) * u, top = 190f * u + yOff)
            scale(scaleX = -u, scaleY = u, pivot = Offset.Zero)
        }
    }) {
        RogPaths.sideBarSegments.forEachIndexed { idx, segPath ->
            if (idx < litSegs) {
                drawPath(segPath, haloColor, style = RogPaths.stroke6_0)
                drawPath(segPath, fillBrush)
            } else {
                drawPath(segPath, pal.barTrack)
            }
        }
    }
}

@Composable
private fun RogSubPanelPillSwitch(
    showInfo: Boolean,
    accent: Color,
    onSelect: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .size(62.dp, 26.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.30f))
            .border(1.2.dp, accent, CircleShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(if (showInfo) accent.copy(alpha = 0.78f) else Color.Transparent)
                .clickable { onSelect(true) },
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.sym_info, Color.White, 13.dp, "Info") }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(if (!showInfo) accent.copy(alpha = 0.78f) else Color.Transparent)
                .clickable { onSelect(false) },
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.sym_videogame_asset, Color.White, 13.dp, "Modes") }
    }
}

@Composable
private fun RogInfoMetric(
    iconRes: Int,
    value: String,
    unit: String,
    glowColor: Color,
    valueColor: Color,
) {
    val glowBrush = remember(glowColor) {
        Brush.radialGradient(listOf(glowColor.copy(alpha = 0.48f), Color.Transparent))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            Modifier
                .size(22.dp)
                .background(glowBrush, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(iconRes, Color.White, 14.dp)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = num(10.5.sp, 800), color = valueColor)
            Text(unit, style = label(6.5.sp, 700), color = Color(0xB3FFFFFF), modifier = Modifier.padding(start = 1.dp, bottom = 1.dp))
        }
    }
}

private fun rogHexShape(): GenericShape = GenericShape { sz, _ ->
    val cx = sz.width / 2f
    val cy = sz.height / 2f
    val rx = sz.width / 2f
    val ry = sz.height / 2f
    for (k in 0 until 6) {
        val a = (k * 60.0 - 90.0) * PI / 180.0
        val x = cx + (rx * cos(a)).toFloat()
        val y = cy + (ry * sin(a)).toFloat()
        if (k == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Angled Brightness (-2.5°) / Volume (+2.5°) slider with pointy-top Hexagonal thumb (`brightness_thumb_icon.xml`). */
@Composable
private fun RogHexSlider(
    value: Float,
    onChange: (Float) -> Unit,
    iconRes: Int,
    accent: Color,
    tiltDeg: Float,
    modifier: Modifier = Modifier,
) {
    val hexShape = remember { rogHexShape() }

    Box(
        modifier
            .rotate(tiltDeg)
            .let { mod ->
                val pentasHaptics = LocalPentasHaptics.current
                mod.pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (size.width > 0) {
                            val f = (offset.x / size.width).coerceIn(0f, 1f)
                            pentasHaptics.play(HapticToken.SliderStep(f))
                            onChange(f)
                        }
                    }
                }
                .pointerInput(Unit) {
                    var lastBucket = -1
                    detectHorizontalDragGestures(
                        onDragStart = { pentasHaptics.play(HapticToken.ThumbGrab) },
                    ) { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            val f = (change.position.x / size.width).coerceIn(0f, 1f)
                            val b = (f * 20f).roundToInt()
                            if (b != lastBucket) {
                                lastBucket = b
                                pentasHaptics.play(if (b == 0 || b == 20) HapticToken.BoundaryLimit else HapticToken.SliderStep(f))
                            }
                            onChange(f)
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(3.dp).padding(horizontal = 10.dp)) {
            drawRoundRect(Color(0xFF666666), cornerRadius = CornerRadius(1.5.dp.toPx()))
            drawRoundRect(
                accent,
                size = Size(size.width * value.coerceIn(0f, 1f), size.height),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val thumbW = 20.dp
            val xOff = (maxWidth - thumbW) * value.coerceIn(0f, 1f)
            Box(
                Modifier
                    .offset(x = xOff)
                    .size(thumbW, 22.dp)
                    .clip(hexShape)
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(iconRes, Color.White, 11.dp)
            }
        }
    }
}

/** Portrait vertical Hex Slider (`VerticalBrightnessBar` / `VerticalVolumeBar`). */
@Composable
private fun RogVerticalHexSlider(
    value: Float,
    onChange: (Float) -> Unit,
    iconRes: Int,
    accent: Color,
) {
    val hexShape = remember { rogHexShape() }
    Box(
        Modifier
            .size(26.dp, 128.dp)
            .let { mod ->
                val pentasHaptics = LocalPentasHaptics.current
                mod.pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (size.height > 0) {
                            val f = (1f - offset.y / size.height).coerceIn(0f, 1f)
                            pentasHaptics.play(HapticToken.SliderStep(f))
                            onChange(f)
                        }
                    }
                }
                .pointerInput(Unit) {
                    var lastBucket = -1
                    detectVerticalDragGestures(
                        onDragStart = { pentasHaptics.play(HapticToken.ThumbGrab) },
                    ) { change, _ ->
                        change.consume()
                        if (size.height > 0) {
                            val f = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                            val b = (f * 20f).roundToInt()
                            if (b != lastBucket) {
                                lastBucket = b
                                pentasHaptics.play(if (b == 0 || b == 20) HapticToken.BoundaryLimit else HapticToken.SliderStep(f))
                            }
                            onChange(f)
                        }
                    }
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.width(3.dp).fillMaxHeight().padding(vertical = 10.dp)) {
            drawRoundRect(Color(0xFF666666), cornerRadius = CornerRadius(1.5.dp.toPx()))
            val h = size.height * value.coerceIn(0f, 1f)
            drawRoundRect(accent, topLeft = Offset(0f, size.height - h), size = Size(size.width, h), cornerRadius = CornerRadius(1.5.dp.toPx()))
        }
        BoxWithConstraints(Modifier.fillMaxHeight()) {
            val thumbH = 22.dp
            val yOff = (maxHeight - thumbH) * (1f - value.coerceIn(0f, 1f))
            Box(
                Modifier
                    .offset(y = yOff)
                    .size(20.dp, thumbH)
                    .clip(hexShape)
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(iconRes, Color.White, 11.dp)
            }
        }
    }
}

/** Exact ROG slanted 6-bar `#00FF49` neon-green battery glyph (`main_panel_ic_battery_6`). */
@Composable
private fun RogBatteryGlyph(pct: Int) {
    val litBars = ((pct.coerceIn(0, 100) / 100f) * 6f).roundToInt().coerceIn(0, 6)
    Spacer(
        Modifier
            .size(19.dp, 10.dp)
            .drawWithCache {
                val bodyW = size.width - 2.dp.toPx()
                val bodySize = Size(bodyW, size.height)
                val bodyCorner = CornerRadius(1.5.dp.toPx())
                val bodyStroke = Stroke(1.dp.toPx())
                val capOffset = Offset(bodyW, size.height * 0.28f)
                val capSize = Size(2.dp.toPx(), size.height * 0.44f)
                val pad = 1.8.dp.toPx()
                val innerW = bodyW - pad * 2
                val step = innerW / 6f
                val slant1 = 1.dp.toPx()
                val slant2 = 0.7.dp.toPx()
                val slant3 = 1.5.dp.toPx()
                val barPaths = List(6) { i ->
                    val x = pad + i * step
                    Path().apply {
                        moveTo(x + slant1, pad)
                        lineTo(x + step - slant2, pad)
                        lineTo(x + step - slant3, size.height - pad)
                        lineTo(x, size.height - pad)
                        close()
                    }
                }
                onDrawBehind {
                    drawRoundRect(Color(0xFF939393), size = bodySize, cornerRadius = bodyCorner, style = bodyStroke)
                    drawRect(Color(0xFF939393), capOffset, capSize)
                    for (i in 0 until litBars) {
                        drawPath(barPaths[i], Color(0xFF00FF49))
                    }
                }
            },
    )
}

/** Scrollable ROG tactical wing grid (`main_panel_toggle.xml` / `main_panel_button.xml`). */
@Composable
private fun RogWingGrid(
    entries: List<RogWingEntry>,
    accent: Color,
    columns: Int,
    circleDp: Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        entries.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { item ->
                    val ringCol by animateColorAsState(if (item.active) accent else Color(0xFF969696), label = "rogRing")
                    val fillCol by animateColorAsState(
                        if (item.active) accent.copy(alpha = 0.26f) else Color(0x66000000),
                        label = "rogFill",
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = item.onClick)
                            .padding(vertical = 1.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            Modifier
                                .size(circleDp)
                                .clip(CircleShape)
                                .background(fillCol)
                                .border(1.35.dp, ringCol, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            item.icon(Color.White)
                        }
                        Text(
                            item.label,
                            style = label(7.5.sp, if (item.active) 650 else 450),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            lineHeight = 8.5.sp,
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
