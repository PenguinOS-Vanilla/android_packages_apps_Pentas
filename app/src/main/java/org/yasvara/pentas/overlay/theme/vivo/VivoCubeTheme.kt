/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme.vivo

import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.TunerTab
import org.yasvara.pentas.overlay.theme.FloatingAppDockColumn
import org.yasvara.pentas.overlay.theme.GamebarTheme
import org.yasvara.pentas.overlay.theme.ThemeQuickSwitcherOverlay
import org.yasvara.pentas.overlay.theme.ThemeTileIcon
import org.yasvara.pentas.overlay.theme.applyTierThermal
import org.yasvara.pentas.overlay.theme.currentThermalTier
import org.yasvara.pentas.overlay.theme.openGameSettings
import org.yasvara.pentas.overlay.theme.rememberBypassCharging
import org.yasvara.pentas.overlay.theme.rememberSessionDuration
import org.yasvara.pentas.overlay.theme.rttColor
import org.yasvara.pentas.overlay.theme.themeAccent
import org.yasvara.pentas.overlay.theme.themePanelAlpha
import org.yasvara.pentas.overlay.theme.unifiedOverlayTiles
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.thermal.ThermalProfiles
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * 1:1 Vivo / iQOO Ultra Game Mode / Game Cube (`com.vivo.gamecube` v14.0.10):
 * - Two-card floating pair (`62dp` EdgeDockView + `6dp` gap + `250dp` EdgeExpandPageView = `318dp x 335dp`),
 *   `20dp` squircle corners, `#F2202020` fill, mirrored cleanly by screen edge
 * - Tab 1 (Performance): Dual morphing CPU/GPU frequency rings (Battery Saver `#7DDB89` / Balanced `#92D5FF` /
 *   Monster `#FFC72C->#E6822C` 3D torus) + 3-col telemetry (Duration, FPS, Battery) + 3-pill `ModeShiftBar`
 *   with ambient under-glow + `#FFC72C` capsule Brightness slider + Network Ping & Wi-Fi/Data `50dp` cards
 * - Tab 2 (Engine / Q-Chip Zone): 3 stacked dark cards wired to real Pentas Kelir, FrameFX/Touch & Dolby/Bypass
 * - Tab 3 (Game tools): 3-column `46dp x 46dp` (`11.52dp` radius) tiles (`#A6FFFFFF` ON / `#26FFFFFF` OFF)
 */
@Singleton
class VivoCubeTheme @Inject constructor() : GamebarTheme {
    override val id = "vivo"
    override val name = "Vivo Game Cube"
    override val tag = "1:1 Ultra Mode"
    override val description = "Two-card 62dp dock + 250dp panel, dual morphing CPU/GPU rings, ModeShiftBar glow & 3-col 46dp tool grid."
    override val signatureAccent = Color(0xFFFFCF44)
    override val iconRes = R.drawable.ic_brand_vivo
    override val sortOrder = 5

    override fun preferredHeightDp(isLandscape: Boolean): Int = 335

    @Composable
    override fun Render(mode: Int, onLeft: Boolean, close: () -> Unit) {
        val o = LocalOverlay.current
        val haptic = LocalHapticFeedback.current
        val pickerOpen by o.state.themePickerOpen
        val alpha = themePanelAlpha()

        val pkg = o.pkg
        LaunchedEffect(pkg) { if (pkg != null) o.state.profile.intValue = ThermalProfiles.canonicalIndex(o.perApp.thermalProfile(pkg)) }
        val tier = currentThermalTier(o.state.profile.intValue)

        var activeTab by remember { mutableIntStateOf(0) } // 0 = Performance, 1 = Engine (Q-Chip), 2 = Game Tools
        val vivoGold = themeAccent(Color(0xFFFFCF44))
        val panelBg = Color(0xFF202020).copy(alpha = (0.95f * alpha).coerceIn(0.65f, 0.98f))

        // Outer `62dp x 335dp` Vertical Dock (`edge_game_mode_dock_layout.xml`)
        val edgeDock: @Composable () -> Unit = {
            Column(
                Modifier
                    .width(62.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(panelBg)
                    .padding(top = 16.dp, bottom = 10.dp, start = 4.dp, end = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val dockTabs = remember {
                    listOf(
                        Triple("Perf", R.drawable.sym_speed, 0),
                        Triple("Engine", R.drawable.sym_auto_awesome, 1),
                        Triple("Tools", R.drawable.sym_videogame_asset, 2),
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    dockTabs.forEach { (title, iconRes, idx) ->
                        val selected = activeTab == idx
                        val tint by animateColorAsState(
                            if (selected) vivoGold else Color(0x99FFFFFF),
                            label = "vivoTab",
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    activeTab = idx
                                }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Glyph(iconRes, tint, 22.dp)
                            Text(
                                title,
                                style = label(8.5.sp, if (selected) 650 else 450),
                                color = tint,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                // `16dp x 1dp` divider (`#4DFFFFFF`)
                Box(
                    Modifier
                        .padding(vertical = 8.dp)
                        .size(16.dp, 1.dp)
                        .background(Color(0x4DFFFFFF)),
                )

                // Scrollable 36dp mini-apps + bottom circular white Edit button
                Box(Modifier.weight(1f)) {
                    FloatingAppDockColumn(
                        close = close,
                        iconSize = 34.dp,
                        cornerRadius = 10.dp,
                        itemSpacing = 6.dp,
                        showLabels = true,
                        showAllAppsButton = true,
                        allAppsBg = Color.White,
                        allAppsIconTint = Color(0xFF202020),
                        allAppsIconRes = R.drawable.sym_edit,
                        allAppsCircle = true,
                    )
                }
            }
        }

        // Inner `250dp x 335dp` Expanded Panel (`edge_game_mode_expand_page_main.xml`)
        val expandPanel: @Composable () -> Unit = {
            Box(
                Modifier
                    .width(250.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(panelBg),
            ) {
                when (activeTab) {
                    0 -> VivoPerformancePanel(
                        tier = tier,
                        vivoGold = vivoGold,
                        onSelectTier = { idx ->
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            applyTierThermal(o, idx)
                        },
                    )

                    1 -> VivoQChipEnginePanel(
                        vivoGold = vivoGold,
                        onClose = close,
                    )

                    else -> VivoGameToolsPanel(
                        vivoGold = vivoGold,
                        onClose = close,
                    )
                }

                ThemeQuickSwitcherOverlay(
                    visible = pickerOpen,
                    onDismiss = { o.state.themePickerOpen.value = false },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp, start = 10.dp, end = 10.dp),
                )
            }
        }

        // Exact edge mirroring (`62dp` dock on outer screen edge, `6dp` gap, `250dp` panel inward)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onLeft) {
                edgeDock()
                expandPanel()
            } else {
                expandPanel()
                edgeDock()
            }
        }
    }
}

@Composable
private fun VivoPerformancePanel(
    tier: Int,
    vivoGold: Color,
    onSelectTier: (Int) -> Unit,
) {
    val o = LocalOverlay.current
    val haptic = LocalHapticFeedback.current
    val level by o.brightness.level

    val wifiTile = o.tiles.find("wifi")
    val mobileTile = o.tiles.find("mobile_data")
    val wifiOn = wifiTile?.observeEnabled()?.value ?: false
    val mobileOn = mobileTile?.observeEnabled()?.value ?: false

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 6.dp, bottom = 12.dp),
    ) {
        // Top Dual CPU/GPU Morphing Rings + 3-Column Telemetry (`phone_status_panel_layout.xml`)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            if (o.settings.quickThemeSwitcherState.value) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color(0x14FFFFFF))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            o.state.themePickerOpen.value = !o.state.themePickerOpen.value
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.sym_palette, Color(0xCCFFFFFF), 11.dp, "Switch theme")
                }
            }

            VivoTelemetryHeaderBlock(tier = tier)
        }

        Spacer(Modifier.height(6.dp))

        // 3-Pill `ModeShiftBar` (`216dp x 38dp` + ambient under-glow strip)
        VivoModeShiftBar(
            tier = tier,
            vivoGold = vivoGold,
            onSelectTier = onSelectTier,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )

        // Hairline divider (`#0DFFFFFF`)
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Color(0x0DFFFFFF)))

        // Brightness Capsule Slider (`brightness_layout.xml`: `216dp x 8dp` visual, `#33FFFFFF` / `#FFC72C`, NO auto button)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Brightness", style = label(11.5.sp, 550), color = Color.White)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .let { mod ->
                        val pentasHaptics = LocalPentasHaptics.current
                        mod.pointerInput(Unit) {
                            detectTapGestures { offset ->
                                if (size.width > 0) {
                                    val f = (offset.x / size.width).coerceIn(0f, 1f)
                                    pentasHaptics.play(HapticToken.SliderStep(f))
                                    onBrightness(o, f)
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
                                    onBrightness(o, f)
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(Color(0x33FFFFFF)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(level.coerceIn(0.05f, 1f))
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xFFFFC72C)),
                    )
                }
            }
        }

        // Hairline divider
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Color(0x0DFFFFFF)))

        // Network Switch & Live Ping (`network_swtich_layout.xml`)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                VivoNetworkPingReadout()
                Text(
                    "Perf tuner",
                    style = label(10.5.sp, 600),
                    color = vivoGold,
                    modifier = Modifier.clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        o.state.tuner(TunerTab.PERF)
                    },
                )
            }

            // Two `102dp x 50dp` (`8dp` radius) cards: Wi-Fi (`#FFCF44` ON) & Mobile Data (`#F2AA61` ON)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VivoNetworkCard(
                    title = "Wi-Fi",
                    iconRes = R.drawable.sym_wifi,
                    active = wifiOn,
                    activeBg = Color(0xFFFFCF44),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        wifiTile?.toggle() ?: o.state.open(Page.WIFI)
                    },
                    modifier = Modifier.weight(1f),
                )
                VivoNetworkCard(
                    title = "Mobile data",
                    iconRes = R.drawable.sym_signal_cellular_alt,
                    active = mobileOn,
                    activeBg = Color(0xFFF2AA61),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        mobileTile?.toggle()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun VivoTelemetryHeaderBlock(tier: Int) {
    val o = LocalOverlay.current
    val snap by o.bus.snapshot.collectAsState()
    val fpsHistory by o.fps.realFpsHistory.collectAsState()
    val liveFps = (fpsHistory.lastOrNull() ?: 60f).roundToInt()
    val (durVal, durUnit) = rememberSessionDuration(o.session.startElapsedMs)

    val cpuGhz = if (snap.cpuFreqMaxKhz > 0L) String.format("%.1f", snap.cpuFreqMaxKhz / 1_000_000f) else "${snap.cpuUsageTotal}"
    val cpuUnit = if (snap.cpuFreqMaxKhz > 0L) "GHz" else "%"
    val gpuVal = if (snap.gpuFreqMhz > 0) "${snap.gpuFreqMhz}" else "${snap.gpuUsage}"
    val gpuUnit = if (snap.gpuFreqMhz > 0) "MHz" else "%"

    Column(Modifier.fillMaxWidth()) {
        // Dual CPU / GPU Frequency Rings (morphing per mode!)
        Row(
            Modifier.fillMaxWidth().height(86.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VivoMorphingRing(
                title = "CPU",
                value = cpuGhz,
                unit = cpuUnit,
                fraction = (snap.cpuUsageTotal / 100f).coerceIn(0.15f, 1f),
                tier = tier,
                isCpu = true,
            )
            VivoMorphingRing(
                title = "GPU",
                value = gpuVal,
                unit = gpuUnit,
                fraction = (snap.gpuUsage / 100f).coerceIn(0.15f, 1f),
                tier = tier,
                isCpu = false,
            )
        }

        // 3-Column Telemetry Strip (Game duration | FPS | Battery remaining)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(durVal, style = num(12.sp, 600), color = Color.White)
                    Text(durUnit, style = label(8.5.sp, 500), color = Color.White, modifier = Modifier.padding(start = 1.dp, bottom = 1.dp))
                }
                Text("Game duration", style = label(7.5.sp, 400), color = Color(0x99FFFFFF))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$liveFps", style = num(12.sp, 600), color = Color.White)
                    Text("fps", style = label(8.5.sp, 500), color = Color.White, modifier = Modifier.padding(start = 1.dp, bottom = 1.dp))
                }
                Text("FPS", style = label(7.5.sp, 400), color = Color(0x99FFFFFF))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${snap.batteryCapacity}%", style = num(12.sp, 600), color = Color.White)
                Text("Battery", style = label(7.5.sp, 400), color = Color(0x99FFFFFF))
            }
        }
    }
}

@Composable
private fun VivoNetworkPingReadout() {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    val rtt = snap.net.rttMs
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Network", style = label(11.5.sp, 550), color = Color.White)
        Text(
            if (rtt > 0) "$rtt" else "--",
            style = num(13.sp, 700),
            color = rttColor(rtt),
        )
        Text("ms", style = label(8.5.sp, 400), color = Color(0x99FFFFFF), modifier = Modifier.padding(bottom = 1.dp))
    }
}

private fun onBrightness(o: org.yasvara.pentas.overlay.Overlay, fraction: Float) {
    o.brightness.set(fraction.coerceIn(0f, 1f))
}

@Composable
private fun VivoMorphingRing(
    title: String,
    value: String,
    unit: String,
    fraction: Float,
    tier: Int,
    isCpu: Boolean,
) {
    val boxSize = when (tier) {
        0 -> 62.dp // Battery Saver flat compact ring
        2 -> 84.dp // Monster 3D amber torus
        else -> 76.dp // Balanced glowing cyan orb
    }
    val titleColor = when (tier) {
        2 -> if (isCpu) Color(0xFFE6822C) else Color(0xFFFFC72C)
        else -> Color.White
    }

    Box(Modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val cx = w / 2f
                    val strokePx = if (tier == 0) 2.5.dp.toPx() else 3.dp.toPx()
                    val pad = if (tier == 2) 6.dp.toPx() else 4.dp.toPx()
                    val trackStroke = Stroke(strokePx)
                    val arcStroke = Stroke(strokePx, cap = StrokeCap.Round)
                    val arcTopLeft = Offset(pad, pad)
                    val arcSize = Size(w - pad * 2, h - pad * 2)
                    val ringRadius = (w / 2f) - pad

                    val saverSweepBrush = if (tier == 0) {
                        Brush.sweepGradient(listOf(Color(0xFF7DDB89), Color(0xFFC8F5CE), Color(0xFF7DDB89)))
                    } else null
                    val balGlowBrush = if (tier == 1) {
                        Brush.radialGradient(
                            0.55f to Color.Transparent,
                            0.85f to Color(0x2E92D5FF),
                            1f to Color.Transparent,
                        )
                    } else null
                    val monsterGlowBrush = if (tier != 0 && tier != 1) {
                        Brush.radialGradient(
                            0.45f to Color.Transparent,
                            0.80f to Color(0x36FFC72C),
                            1f to Color.Transparent,
                        )
                    } else null
                    val monsterTorusBrush = if (tier != 0 && tier != 1) {
                        Brush.linearGradient(listOf(Color(0xFFFFC72C), Color(0xFFE6822C)))
                    } else null
                    val monsterOuterStroke = Stroke(width = 2.8.dp.toPx())
                    val monsterInnerStroke = Stroke(width = 1.dp.toPx())
                    val needleStart = Offset(cx, h - pad - 4.dp.toPx())
                    val needleEnd = Offset(cx, h - pad + 2.dp.toPx())
                    val needleW = 2.dp.toPx()
                    val outerOvalTopLeft = Offset(pad, pad + 5.dp.toPx())
                    val outerOvalSize = Size(w - pad * 2, h - pad * 2 - 10.dp.toPx())
                    val innerOvalTopLeft = Offset(pad + 3.dp.toPx(), pad + 2.dp.toPx())
                    val innerOvalSize = Size(w - pad * 2 - 6.dp.toPx(), h - pad * 2 - 4.dp.toPx())

                    onDrawBehind {
                        when (tier) {
                            0 -> {
                                // Battery Saver: flat mint-green ring (`#7DDB89`) + bottom tick accent
                                drawCircle(Color(0x287DDB89), radius = ringRadius, style = trackStroke)
                                drawArc(
                                    brush = saverSweepBrush!!,
                                    startAngle = 120f,
                                    sweepAngle = 300f * fraction,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = arcStroke,
                                )
                            }

                            1 -> {
                                // Balanced: luminous sky-blue/cyan glowing orbital ring (`#92D5FF`) + 6 o'clock needle
                                drawCircle(brush = balGlowBrush!!)
                                drawCircle(Color(0x2492D5FF), radius = ringRadius, style = trackStroke)
                                drawArc(
                                    color = Color(0xFF92D5FF),
                                    startAngle = 115f,
                                    sweepAngle = 310f * fraction,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = arcStroke,
                                )
                                // 6 o'clock cyan tick needle
                                drawLine(
                                    Color(0xFF92D5FF),
                                    needleStart,
                                    needleEnd,
                                    strokeWidth = needleW,
                                    cap = StrokeCap.Round,
                                )
                            }

                            else -> {
                                // Monster Mode: 3D-tilted amber-gold split energy torus (`#FFC72C` -> `#E6822C`)
                                drawCircle(brush = monsterGlowBrush!!)
                                rotate(degrees = if (isCpu) -16f else 16f) {
                                    drawOval(
                                        brush = monsterTorusBrush!!,
                                        topLeft = outerOvalTopLeft,
                                        size = outerOvalSize,
                                        style = monsterOuterStroke,
                                    )
                                }
                                rotate(degrees = if (isCpu) 22f else -22f) {
                                    drawOval(
                                        color = Color(0x66FFC72C),
                                        topLeft = innerOvalTopLeft,
                                        size = innerOvalSize,
                                        style = monsterInnerStroke,
                                    )
                                }
                            }
                        }
                    }
                },
        )

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = label(8.sp, 700), color = titleColor)
            Text(value, style = num(16.5.sp, 700), color = Color.White)
            Text(unit, style = label(6.5.sp, 500), color = Color(0x47FFFFFF))
        }
    }
}

@Composable
private fun VivoModeShiftBar(
    tier: Int,
    vivoGold: Color,
    onSelectTier: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillColors = remember(vivoGold) { listOf(Color(0xFF7DDB89), Color(0xFF92D5FF), vivoGold) }
    val glowBrushes = remember(pillColors) {
        pillColors.map { c -> Brush.verticalGradient(listOf(c.copy(alpha = 0.35f), Color.Transparent)) }
    }
    val labels = remember { listOf("Saver", "Balanced", "Monster") }

    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Color(0x0FFFFFFF))
                .padding(horizontal = 3.dp, vertical = 3.5.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { idx, name ->
                val selected = idx == tier
                val bg by animateColorAsState(if (selected) pillColors[idx] else Color.Transparent, label = "vivoMode")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(9.dp))
                        .background(bg)
                        .clickable { onSelectTier(idx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        name,
                        style = label(9.5.sp, 750).copy(
                            fontStyle = if (idx == 2) FontStyle.Italic else FontStyle.Normal,
                        ),
                        color = when {
                            selected -> Color(0xCC000000)
                            idx == 2 -> Color(0xFFFFA100)
                            else -> Color(0x66FFFFFF)
                        },
                        maxLines = 1,
                    )
                }
            }
        }
        // Under-bar ambient glow strip (`mode_light_effect_layout`, `10dp` tall under active pill)
        Row(Modifier.fillMaxWidth().height(10.dp)) {
            repeat(3) { idx ->
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (idx == tier) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(glowBrushes[idx]),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VivoNetworkCard(
    title: String,
    iconRes: Int,
    active: Boolean,
    activeBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(if (active) activeBg else Color(0x0FFFFFFF), label = "vivoNetBg")
    val fg by animateColorAsState(if (active) Color(0xCC000000) else Color(0x99FFFFFF), label = "vivoNetFg")

    Column(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(iconRes, fg, 22.dp)
        Spacer(Modifier.height(2.dp))
        Text(title, style = label(8.5.sp, if (active) 650 else 500), color = fg, maxLines = 1)
    }
}

/** Tab 2: Q-Chip / Pentas Engine Zone (`layout_qchip_content.xml`). */
@Composable
private fun VivoQChipEnginePanel(
    vivoGold: Color,
    onClose: () -> Unit,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val (_, bypassOn, toggleBypass) = rememberBypassCharging()
    val kelirTile = o.tiles.find("kelir")
    val kelirOn = kelirTile?.observeEnabled()?.value ?: false

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Glyph(R.drawable.sym_auto_awesome, vivoGold, 19.dp)
                Text("Pentas Engine", style = label(13.5.sp, 600), color = Color.White)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (o.settings.quickThemeSwitcherState.value) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(Color(0x18FFFFFF))
                            .clickable { o.state.themePickerOpen.value = !o.state.themePickerOpen.value },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(R.drawable.sym_palette, Color(0xCCFFFFFF), 12.dp) }
                }
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(Color(0x18FFFFFF))
                        .clickable { openGameSettings(o, ctx) },
                    contentAlignment = Alignment.Center,
                ) { Glyph(R.drawable.sym_settings, Color(0xCCFFFFFF), 12.dp) }
            }
        }

        // 3 stacked Q-Chip dark feature cards (`#4D000000`, `8dp` radius, `54dp` icon well)
        if (kelirTile != null) VivoQChipCard(
            title = "Kelir Color Engine",
            subtitle = if (kelirOn) "Live color grading active · Tap to tune" else "Enhance contrast, HDR & visual presets",
            iconRes = R.drawable.sym_palette,
            active = kelirOn,
            accent = vivoGold,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                o.state.tuner(TunerTab.KELIR)
            },
        )
        VivoQChipCard(
            title = "FrameFX & Touch",
            subtitle = "Upscale, texture, Luwes & touch sampling",
            iconRes = R.drawable.sym_touch_app,
            active = false,
            accent = vivoGold,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                o.state.tuner(TunerTab.GRAPHICS)
            },
        )
        VivoQChipCard(
            title = if (bypassOn) "Bypass Charge · ON" else "Bypass & Audio",
            subtitle = if (bypassOn) "Direct AC power active · Tap to toggle" else "Direct bypass charging & Dolby gaming",
            iconRes = R.drawable.sym_bolt,
            active = bypassOn,
            accent = vivoGold,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                toggleBypass()
            },
        )

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x14FFFFFF))
                .clickable(onClick = onClose)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Close Game Cube", style = label(10.sp, 600), color = Color(0x99FFFFFF))
        }
    }
}

@Composable
private fun VivoQChipCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(74.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) accent.copy(alpha = 0.16f) else Color(0x4D000000))
            .then(if (active) Modifier.border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (active) accent.copy(alpha = 0.24f) else Color(0x14FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(iconRes, if (active) accent else Color.White, 22.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = label(12.sp, 600), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = label(8.5.sp, 400), color = Color(0xB3FFFFFF), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Tab 3: Game Tools 3-Column `46dp x 46dp` (`11.52dp` radius) Grid (`function_switch_list_layout.xml`). */
@Composable
private fun VivoGameToolsPanel(
    vivoGold: Color,
    onClose: () -> Unit,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val tiles = unifiedOverlayTiles()
    val (_, bypassOn, toggleBypass) = rememberBypassCharging()

    val toolItems = buildList<@Composable () -> Unit> {
        tiles.forEach { t ->
            add {
                val on by t.observeEnabled()
                VivoToolTile(
                    label = t.label,
                    active = on,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        t.toggle()
                    },
                    icon = { tint -> ThemeTileIcon(t, tint, 20.dp) },
                )
            }
        }
        add {
            VivoToolTile(
                label = "Bypass",
                active = bypassOn,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    toggleBypass()
                },
                icon = { tint -> Glyph(R.drawable.sym_bolt, tint, 20.dp) },
            )
        }
        add {
            VivoToolTile(
                label = "Record",
                active = o.state.recording.value,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.open(Page.RECORD)
                },
                icon = { tint -> Glyph(R.drawable.sym_monitoring, tint, 20.dp) },
            )
        }
        add {
            VivoToolTile(
                label = "Settings",
                active = false,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    openGameSettings(o, ctx)
                },
                icon = { tint -> Glyph(R.drawable.sym_settings, tint, 20.dp) },
            )
        }
        add {
            VivoToolTile(
                label = "Close",
                active = false,
                onClick = onClose,
                icon = { tint -> Glyph(R.drawable.sym_close, tint, 20.dp) },
            )
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 11.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        toolItems.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { cell -> Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { cell() } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Exact `46dp x 46dp` (`11.52dp` radius) Vivo tile: `#A6FFFFFF` ON + `#D9000000` icon, `#26FFFFFF` OFF + `#CCFFFFFF` icon. */
@Composable
private fun VivoToolTile(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val bg by animateColorAsState(if (active) Color(0xA6FFFFFF) else Color(0x26FFFFFF), label = "vivoTileBg")
    val iconTint by animateColorAsState(if (active) Color(0xD9000000) else Color(0xCCFFFFFF), label = "vivoTileIcon")

    Column(
        Modifier
            .width(64.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(11.5.dp))
                .background(bg)
                .then(
                    if (!active) Modifier.border(0.5.dp, Color(0x33979797), RoundedCornerShape(11.5.dp)) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            icon(iconTint)
        }
        Text(
            label,
            style = label(8.5.sp, 450),
            color = Color(0x99FFFFFF),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 10.sp,
        )
    }
}
