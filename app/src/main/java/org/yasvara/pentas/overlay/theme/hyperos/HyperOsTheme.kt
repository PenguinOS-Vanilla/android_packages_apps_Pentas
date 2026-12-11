/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme.hyperos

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.yasvara.pentas.R
import org.yasvara.pentas.device.PlatformSupport
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.TunerTab
import org.yasvara.pentas.overlay.theme.FloatingAppDockColumn
import org.yasvara.pentas.overlay.theme.GamebarTheme
import org.yasvara.pentas.overlay.theme.ThemeQuickSwitcherOverlay
import org.yasvara.pentas.overlay.theme.ThemeTileIcon
import org.yasvara.pentas.overlay.theme.applyTierThermal
import org.yasvara.pentas.overlay.theme.clearBackgroundMemory
import org.yasvara.pentas.overlay.theme.currentThermalTier
import org.yasvara.pentas.overlay.theme.formatWatts
import org.yasvara.pentas.overlay.theme.openGameSettings
import org.yasvara.pentas.overlay.theme.rememberBypassCharging
import org.yasvara.pentas.overlay.theme.themeAccent
import org.yasvara.pentas.overlay.theme.themePanelAlpha
import org.yasvara.pentas.overlay.theme.unifiedOverlayTiles
import org.yasvara.pentas.overlay.ui.rememberClock
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.thermal.ThermalProfiles
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 1:1 HyperOS SecurityCenter V8 Game Turbo (`com.miui.securitycenter` 13.8.0):
 * - Detached floating app dock (`68dp`, `#E6545454`, squircle icons + 2x2 All Apps button) mirrored by edge
 * - `290dp` dark charcoal panel (`#E6252525`, `24dp` radius) with `139dp` stepped cyber-notch top glow
 * - `PerformancePanelViewNew`: circular neon FPS speedometer dial + horizontal laser flare,
 *   50-tick micro-segmented CPU/GPU equalizer bars, and Balanced (`#3482FF`) / Wild Boost (`#99FF0000`) toggle
 * - Hybrid 2-tier grid: 2-column `#14FFFFFF` hero cards (Clear Memory & Performance Settings)
 *   above a 4-column bare duotone icon grid (`#277AF7` active, no circle/box backing)
 * - Detached `32dp` vertical floating Brightness pillar toggled from the Brightness icon
 */
@Singleton
class HyperOsTheme @Inject constructor() : GamebarTheme {
    override val id = "hyperos"
    override val name = "HyperOS Game Turbo"
    override val tag = "1:1 Security V8"
    override val description = "Detached app dock, cyber-notch glow, neon FPS dial, 50-tick CPU/GPU bars, Wild Boost & bare duotone grid."
    override val signatureAccent = Color(0xFF3482FF)
    override val iconRes = R.drawable.ic_brand_hyperos
    override val sortOrder = 1

    override fun preferredHeightDp(isLandscape: Boolean): Int = if (isLandscape) 368 else 488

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
        val wildBoost = currentThermalTier(o.state.profile.intValue) == 2

        var activeTab by remember { mutableIntStateOf(0) } // 0 = Ultimate mode, 1 = Pentas Studio
        var showBrightnessPillar by remember { mutableStateOf(false) }
        var ramCleanedMsg by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(ramCleanedMsg) {
            if (ramCleanedMsg != null) {
                delay(2400L)
                ramCleanedMsg = null
            }
        }

        val balanceBlue = themeAccent(Color(0xFF3482FF))
        val balanceIconBlue = Color(0xFF277AF7)
        val wildRed = Color(0xFFFF2203)
        val panelBg = Color(0xFF252525).copy(alpha = (0.90f * alpha).coerceIn(0.62f, 0.98f))
        val dockBg = Color(0xFF545454).copy(alpha = (0.90f * alpha).coerceIn(0.55f, 0.94f))

        val dock: @Composable () -> Unit = {
            Column(
                Modifier
                    .width(66.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(dockBg)
                    .padding(vertical = 12.dp, horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(Modifier.weight(1f)) {
                    FloatingAppDockColumn(
                        close = close,
                        iconSize = 44.dp,
                        cornerRadius = 13.dp,
                        itemSpacing = 11.dp,
                        showAllAppsButton = false,
                    )
                }
                // HyperOS 24dp x 2dp divider pill
                Box(
                    Modifier
                        .padding(vertical = 8.dp)
                        .size(24.dp, 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33FFFFFF)),
                )
                // HyperOS 44dp squircle 2x2 All Apps button
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Color(0x5CE6E6E6))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            o.state.appsPin.value = false
                            o.state.open(Page.APPS)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    HyperOsAllAppsGlyph(Modifier.size(24.dp))
                }
            }
        }

        val brightnessPillar: @Composable () -> Unit = {
            AnimatedVisibility(
                visible = showBrightnessPillar,
                enter = expandHorizontally(Kit.fast()) + fadeIn(Kit.fast()),
                exit = shrinkHorizontally(Kit.fast()) + fadeOut(Kit.fast()),
            ) {
                HyperOsBrightnessPillar(
                    level = o.brightness.level.value,
                    auto = o.brightness.auto.value,
                    onChange = o.brightness::set,
                    onToggleAuto = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        o.brightness.toggleAuto()
                    },
                )
            }
        }

        val mainPanel: @Composable () -> Unit = {
            Box(
                Modifier
                    .width(290.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(panelBg),
            ) {
                // 139dp ambient stepped cyber-notch top glow (`game_toolbox_title_bg*.webp`)
                HyperOsCyberNotchHeaderBackdrop(
                    wildBoost = wildBoost,
                    activeTab = activeTab,
                    balanceColor = balanceBlue,
                    wildColor = wildRed,
                    modifier = Modifier.fillMaxWidth().height(139.dp),
                )

                Column(Modifier.fillMaxSize()) {
                    // Dual-Tab Header (`Ultimate mode` | `Pentas`)
                    val headerH = if (isLand) 34.dp else 42.dp
                    Box(Modifier.fillMaxWidth().height(headerH)) {
                        Row(
                            Modifier.fillMaxSize().padding(top = if (isLand) 4.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf("Ultimate mode", "Pentas").forEachIndexed { idx, title ->
                                val selected = activeTab == idx
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            activeTab = idx
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        title,
                                        style = label(12.sp, if (selected) 700 else 500),
                                        color = if (selected) Color(0xF2FFFFFF) else Color(0x80FFFFFF),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (o.settings.quickThemeSwitcherState.value) {
                            Box(
                                Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 8.dp, top = if (isLand) 4.dp else 6.dp)
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x18FFFFFF))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        o.state.themePickerOpen.value = !o.state.themePickerOpen.value
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Glyph(R.drawable.sym_palette, Color(0xCCFFFFFF), 12.dp, "Switch theme")
                            }
                        }
                    }

                    if (activeTab == 0) {
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // PerformancePanelViewNew (266dp wide, 10dp radius)
                            HyperOsPerformanceCard(
                                wildBoost = wildBoost,
                                isLand = isLand,
                                balanceColor = balanceBlue,
                                onSelectMode = { wild ->
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    applyTierThermal(o, if (wild) 2 else 1)
                                },
                            )

                            // Top 2-Column Hero Action Cards (`game_toolbox_function_item_dual.xml`)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HyperOsClearMemoryCard(
                                    ramCleanedMsg = ramCleanedMsg,
                                    isLand = isLand,
                                    balanceBlue = balanceBlue,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        val freed = clearBackgroundMemory(ctx, o.pkg)
                                        ramCleanedMsg = if (freed > 0) "Freed +${freed} MB" else "Memory optimized"
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                HyperOsDualHeroCard(
                                    title = "Performance",
                                    subtitle = "Thermal & FPS tuner",
                                    iconRes = R.drawable.sym_developer_board,
                                    isLand = isLand,
                                    accent = Color.White,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        o.state.tuner(TunerTab.PERF)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // 4-Column Bare Duotone Quick-Toggle Grid (`game_toolbox_function_item_single.xml`)
                            val tiles = unifiedOverlayTiles()
                            val (_, bypassOn, toggleBypass) = rememberBypassCharging()
                            val quickSlots = buildList<@Composable () -> Unit> {
                                // Brightness (toggles detached 32dp vertical pillar!)
                                add {
                                    HyperOsBareTile(
                                        label = "Brightness",
                                        active = showBrightnessPillar,
                                        activeBlue = balanceIconBlue,
                                        isLand = isLand,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            showBrightnessPillar = !showBrightnessPillar
                                        },
                                        icon = { tint -> Glyph(R.drawable.sym_brightness_7, tint, 23.dp) },
                                    )
                                }
                                // Screen Record
                                add {
                                    HyperOsBareTile(
                                        label = "Record",
                                        active = o.state.recording.value,
                                        activeBlue = balanceIconBlue,
                                        isLand = isLand,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            o.state.open(Page.RECORD)
                                        },
                                        icon = { tint -> Glyph(R.drawable.sym_monitoring, tint, 23.dp) },
                                    )
                                }
                                // Bypass Charging
                                add {
                                    HyperOsBareTile(
                                        label = "Bypass",
                                        active = bypassOn,
                                        activeBlue = balanceIconBlue,
                                        isLand = isLand,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            toggleBypass()
                                        },
                                        icon = { tint -> Glyph(R.drawable.sym_bolt, tint, 23.dp) },
                                    )
                                }
                                // All user Pentas toggles & tools
                                tiles.forEach { t ->
                                    add {
                                        val on by t.observeEnabled()
                                        HyperOsBareTile(
                                            label = t.label,
                                            active = on,
                                            activeBlue = balanceIconBlue,
                                            isLand = isLand,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                t.toggle()
                                            },
                                            icon = { tint -> ThemeTileIcon(t, tint, 23.dp) },
                                        )
                                    }
                                }
                                // Settings
                                add {
                                    HyperOsBareTile(
                                        label = "Settings",
                                        active = false,
                                        activeBlue = balanceIconBlue,
                                        isLand = isLand,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            openGameSettings(o, ctx)
                                        },
                                        icon = { tint -> Glyph(R.drawable.sym_settings, tint, 23.dp) },
                                    )
                                }
                            }

                            quickSlots.chunked(4).forEach { rowItems ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    rowItems.forEach { slot ->
                                        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { slot() }
                                    }
                                    repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    } else {
                        // Tab 2: Real Pentas Studio / Engine Controls (never empty!)
                        HyperOsPentasStudioTab(
                            accent = if (wildBoost) wildRed else balanceBlue,
                            onClose = close,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }

                ThemeQuickSwitcherOverlay(
                    visible = pickerOpen,
                    onDismiss = { o.state.themePickerOpen.value = false },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 42.dp, start = 10.dp, end = 10.dp),
                )
            }
        }

        // Exact edge mirroring: dock stays on outer screen edge, brightness pillar on inner side!
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onLeft) {
                dock()
                mainPanel()
                brightnessPillar()
            } else {
                brightnessPillar()
                mainPanel()
                dock()
            }
        }
    }
}

@Composable
private fun HyperOsCyberNotchHeaderBackdrop(
    wildBoost: Boolean,
    activeTab: Int,
    balanceColor: Color,
    wildColor: Color,
    modifier: Modifier = Modifier,
) {
    val glowColor by animateColorAsState(if (wildBoost) wildColor else balanceColor, label = "miNotchGlow")
    val linePath = remember { Path() }
    Spacer(
        modifier.drawWithCache {
            val w = size.width
            val bgBrush = Brush.verticalGradient(
                0f to glowColor.copy(alpha = 0.28f),
                0.55f to glowColor.copy(alpha = 0.08f),
                1f to Color.Transparent,
            )
            val lineBrush = Brush.horizontalGradient(
                listOf(glowColor.copy(alpha = 0.15f), glowColor.copy(alpha = 0.85f), glowColor.copy(alpha = 0.15f)),
            )
            val lineStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
            val yLow = 34.dp.toPx()
            val yHigh = 24.dp.toPx()
            val mid = w * 0.5f
            val notch = 10.dp.toPx()
            linePath.rewind()
            if (activeTab == 0) {
                linePath.moveTo(0f, yLow)
                linePath.lineTo(mid - notch, yLow)
                linePath.lineTo(mid + notch, yHigh)
                linePath.lineTo(w, yHigh)
            } else {
                linePath.moveTo(0f, yHigh)
                linePath.lineTo(mid - notch, yHigh)
                linePath.lineTo(mid + notch, yLow)
                linePath.lineTo(w, yLow)
            }
            onDrawBehind {
                // Soft downward radial ambient glow
                drawRect(brush = bgBrush)
                // Stepped cyber-notch line framing the active tab (`___\___`)
                drawPath(linePath, brush = lineBrush, style = lineStroke)
            }
        },
    )
}

@Composable
private fun HyperOsClearMemoryCard(
    ramCleanedMsg: String?,
    isLand: Boolean,
    balanceBlue: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    HyperOsDualHeroCard(
        title = "Clear memory",
        subtitle = ramCleanedMsg ?: "Free up RAM · ${snap.ramPct.toInt()}%",
        iconRes = R.drawable.sym_rocket_launch,
        isLand = isLand,
        accent = if (ramCleanedMsg != null) balanceBlue else Color.White,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun HyperOsPerformanceCard(
    wildBoost: Boolean,
    isLand: Boolean,
    balanceColor: Color,
    onSelectMode: (Boolean) -> Unit,
) {
    val o = LocalOverlay.current
    val snap by o.bus.snapshot.collectAsState()
    val fpsHistory by o.fps.realFpsHistory.collectAsState()
    val liveFps = (fpsHistory.lastOrNull() ?: 60f).roundToInt()
    val cpuPct = snap.cpuUsageTotal
    val gpuPct = snap.gpuUsage
    val batteryPct = snap.batteryCapacity
    val charging = snap.batteryCharging

    val cardBrush = remember(wildBoost) {
        if (wildBoost) {
            Brush.verticalGradient(
                0f to Color(0x1A0C0C0C),
                0.52f to Color(0x4D8F0000),
                1f to Color(0x4DFF2203),
            )
        } else {
            Brush.verticalGradient(
                0f to Color(0x32000000),
                1f to Color(0x48000000),
            )
        }
    }
    val dialAccent = if (wildBoost) Color(0xFFFF4500) else Color(0xFF00D8FF)
    val dialAccent2 = if (wildBoost) Color(0xFFFF1800) else balanceColor

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(cardBrush)
            .padding(
                top = if (isLand) 7.dp else 9.dp,
                bottom = if (isLand) 8.dp else 10.dp,
                start = 9.dp,
                end = 9.dp,
            ),
    ) {
        // Layer A: Top Mini Status Row (Clock left + Battery glyph & % right)
        Row(
            Modifier.fillMaxWidth().height(11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(rememberClock(), style = num(8.sp, 500), color = Color(0xCCFFFFFF))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                // Mini 16x7dp battery outline
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(15.dp, 7.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x55FFFFFF))
                            .padding(1.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(batteryPct.coerceIn(0, 100) / 100f)
                                .clip(RoundedCornerShape(1.dp))
                                .background(if (charging) Color(0xFF4ADE80) else Color(0xCCFFFFFF)),
                        )
                    }
                    Box(Modifier.size(1.5.dp, 3.dp).background(Color(0x77FFFFFF)))
                }
                Text("$batteryPct%", style = num(8.sp, 500), color = Color(0xCCFFFFFF))
            }
        }

        // Layer B + C: Center Circular Neon FPS Dial + Flanking 50-Tick CPU & GPU Bars
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (isLand) 74.dp else 88.dp),
        ) {
            // Neon circular FPS dial + horizontal laser-beam flare across full card width
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val cx = size.width / 2f
                        val cy = size.height * 0.48f
                        val center = Offset(cx, cy)
                        val radius = if (isLand) 31.dp.toPx() else 36.dp.toPx()
                        val laserBrush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.32f to dialAccent.copy(alpha = 0.45f),
                            0.5f to dialAccent,
                            0.68f to dialAccent.copy(alpha = 0.45f),
                            1f to Color.Transparent,
                        )
                        val laserStrokeW = 2.dp.toPx()
                        val glowBrush = Brush.radialGradient(
                            0f to dialAccent.copy(alpha = 0.34f),
                            0.55f to dialAccent2.copy(alpha = 0.14f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius * 1.95f,
                        )
                        val haloBrush = Brush.sweepGradient(
                            0f to dialAccent2.copy(alpha = 0.35f),
                            0.25f to dialAccent,
                            0.5f to dialAccent2.copy(alpha = 0.35f),
                            0.75f to dialAccent,
                            1f to dialAccent2.copy(alpha = 0.35f),
                            center = center,
                        )
                        val haloStroke = Stroke(width = 2.dp.toPx())
                        val tickColor = dialAccent.copy(alpha = 0.72f)
                        val tickStrokeW = 1.dp.toPx()
                        val innerR = radius - 5.dp.toPx()
                        val tickR = radius - 2.dp.toPx()
                        val tickSegments = buildList(22) {
                            for (deg in -50..50 step 10) {
                                val rad1 = deg.toDouble() * PI / 180.0
                                add(
                                    Offset(cx + (innerR * cos(rad1)).toFloat(), cy + (innerR * sin(rad1)).toFloat()) to
                                        Offset(cx + (tickR * cos(rad1)).toFloat(), cy + (tickR * sin(rad1)).toFloat()),
                                )
                                val rad2 = (180 - deg).toDouble() * PI / 180.0
                                add(
                                    Offset(cx + (innerR * cos(rad2)).toFloat(), cy + (innerR * sin(rad2)).toFloat()) to
                                        Offset(cx + (tickR * cos(rad2)).toFloat(), cy + (tickR * sin(rad2)).toFloat()),
                                )
                            }
                        }

                        onDrawBehind {
                            // Horizontal neon laser-beam flare (`balance_mode.webp` / `performance_mode.webp`)
                            drawLine(
                                brush = laserBrush,
                                start = Offset(0f, cy),
                                end = Offset(size.width, cy),
                                strokeWidth = laserStrokeW,
                            )
                            drawRect(brush = glowBrush)
                            // Dark dial core
                            drawCircle(Color(0xD90E1118), radius = radius, center = center)
                            // Glowing outer neon halo ring
                            drawCircle(
                                brush = haloBrush,
                                radius = radius,
                                center = center,
                                style = haloStroke,
                            )
                            // Symmetrical left & right tachometer tick arcs inside dial
                            tickSegments.forEach { (p0, p1) ->
                                drawLine(tickColor, p0, p1, strokeWidth = tickStrokeW)
                            }
                        }
                    },
            )

            // Center FPS number & label inside dial
            Column(
                Modifier.align(Alignment.Center).padding(bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!isLand) {
                    Text("Frame rate", style = label(7.5.sp, 500), color = Color(0xFFD8D3D5))
                }
                Text("$liveFps", style = num(22.sp, 800), color = Color.White)
                Text("FPS", style = label(7.sp, 700), color = dialAccent)
            }

            // Left flank: CPU % + 50-tick micro-segmented bar
            HyperOsUsageColumn(
                title = "CPU",
                pct = cpuPct,
                wildBoost = wildBoost,
                balanceColor = balanceColor,
                modifier = Modifier.align(Alignment.BottomStart).width(80.dp),
            )
            // Right flank: GPU % + 50-tick micro-segmented bar
            HyperOsUsageColumn(
                title = "GPU",
                pct = gpuPct,
                wildBoost = wildBoost,
                balanceColor = balanceColor,
                modifier = Modifier.align(Alignment.BottomEnd).width(80.dp),
            )
        }

        Spacer(Modifier.height(if (isLand) 7.dp else 9.dp))

        // Layer D: Balanced (`#FF3482FF`) / Wild Boost (`#99FF0000`) Segmented Toggle (`bg_perf_panel_mode_group.xml`)
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (isLand) 28.dp else 34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x14FFFFFF)),
        ) {
            val balBg by animateColorAsState(if (!wildBoost) balanceColor else Color.Transparent, label = "miBal")
            val wildBg by animateColorAsState(if (wildBoost) Color(0x99FF0000) else Color.Transparent, label = "miWild")

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(balBg)
                    .clickable { onSelectMode(false) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Balanced",
                    style = label(12.sp, if (!wildBoost) 650 else 500),
                    color = if (!wildBoost) Color.White else Color(0x99FFFFFF),
                    maxLines = 1,
                )
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(wildBg)
                    .clickable { onSelectMode(true) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Wild Boost",
                    style = label(12.sp, if (wildBoost) 650 else 500),
                    color = if (wildBoost) Color.White else Color(0x99FFFFFF),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HyperOsUsageColumn(
    title: String,
    pct: Int,
    wildBoost: Boolean,
    balanceColor: Color,
    modifier: Modifier = Modifier,
) {
    val activeCount = ((pct.coerceIn(0, 100) / 100f) * 32).roundToInt()
    val startCol = if (wildBoost) Color(0xFFFF2203) else balanceColor
    val endCol = if (wildBoost) Color(0xFFFF7A00) else Color(0xFF3CEDFF)
    val tickColors = remember(startCol, endCol) {
        List(32) { i ->
            val t = i / 32f
            Color(
                red = startCol.red + (endCol.red - startCol.red) * t,
                green = startCol.green + (endCol.green - startCol.green) * t,
                blue = startCol.blue + (endCol.blue - startCol.blue) * t,
                alpha = 1f,
            )
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, style = label(7.5.sp, 500), color = Color(0xCCFFFFFF), modifier = Modifier.padding(bottom = 2.dp))
            Spacer(Modifier.width(3.dp))
            Text("$pct", style = num(15.sp, 700), color = Color.White)
            Text("%", style = label(7.5.sp, 500), color = Color(0xCCFFFFFF), modifier = Modifier.padding(bottom = 2.dp))
        }
        // Micro-segmented equalizer bar (`bg_performance_usage_bar.xml`)
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val ticks = 32
            val step = size.width / ticks
            val barW = (step * 0.52f).coerceAtLeast(1f)
            val barSize = Size(barW, size.height)
            val inactiveCol = Color(0x26FFFFFF)
            for (i in 0 until ticks) {
                drawRect(
                    color = if (i < activeCount) tickColors[i] else inactiveCol,
                    topLeft = Offset(i * step, 0f),
                    size = barSize,
                )
            }
        }
    }
}

@Composable
private fun HyperOsDualHeroCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    isLand: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x14FFFFFF))
            .clickable(onClick = onClick)
            .padding(
                start = 10.dp,
                end = 6.dp,
                top = if (isLand) 7.dp else 10.dp,
                bottom = if (isLand) 7.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = label(11.5.sp, 600),
                color = Color(0xF2FFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = label(8.5.sp, 400),
                color = Color(0x80FFFFFF),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Glyph(iconRes, accent.copy(alpha = 0.90f), 26.dp)
    }
}

@Composable
private fun HyperOsBareTile(
    label: String,
    active: Boolean,
    activeBlue: Color,
    isLand: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val tint by animateColorAsState(if (active) activeBlue else Color(0xE6FFFFFF), label = "miBareIcon")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(top = if (isLand) 5.dp else 10.dp, bottom = 3.dp, start = 2.dp, end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (isLand) 3.dp else 4.dp),
    ) {
        icon(tint)
        Text(
            label,
            style = label(8.5.sp, if (active) 600 else 400),
            color = if (active) activeBlue else Color(0x80FFFFFF),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 10.sp,
        )
    }
}

/** Detached 32dp vertical floating Brightness Pillar (`gb_turbo_brightness.xml`). */
@Composable
private fun HyperOsBrightnessPillar(
    level: Float,
    auto: Boolean,
    onChange: (Float) -> Unit,
    onToggleAuto: () -> Unit,
) {
    Column(
        Modifier.width(34.dp).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Top 32dp Auto-Brightness squircle
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (auto) Color(0xE63482FF) else Color(0xF0151515))
                .clickable(onClick = onToggleAuto),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(R.drawable.sym_brightness_auto, Color.White, 16.dp, "Auto brightness")
        }
        Spacer(Modifier.height(8.dp))
        // Vertical pill SeekBar (`#F0151515` track / `#E6DDDDDD` fill)
        Box(
            Modifier
                .width(34.dp)
                .height(176.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xF0151515))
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
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(level.coerceIn(0.04f, 1f))
                    .background(Color(0xE6DDDDDD)),
            )
            Box(Modifier.padding(bottom = 10.dp)) {
                Glyph(
                    R.drawable.sym_brightness_7,
                    if (level > 0.22f) Color(0xFF151515) else Color.White,
                    16.dp,
                )
            }
        }
    }
}

/** Authentic 2x2 rounded-squircle All Apps glyph (`gb_all_app_list_icon_normal.xml`). */
@Composable
private fun HyperOsAllAppsGlyph(modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            val gap = size.width * 0.14f
            val cell = (size.width - gap) / 2f
            val cellSize = Size(cell, cell)
            val r = CornerRadius(cell * 0.34f, cell * 0.34f)
            val brush = Brush.verticalGradient(listOf(Color.White, Color(0xCCFFFFFF)))
            val step = cell + gap
            onDrawBehind {
                drawRoundRect(brush, Offset(0f, 0f), cellSize, r)
                drawRoundRect(brush, Offset(step, 0f), cellSize, r)
                drawRoundRect(brush, Offset(0f, step), cellSize, r)
                drawRoundRect(brush, Offset(step, step), cellSize, r)
            }
        },
    )
}

/** Tab 2 in HyperOS panel: Real Pentas engines, battery/bypass, media, and settings so zero space is empty. */
@Composable
private fun HyperOsPentasStudioTab(
    accent: Color,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val (_, bypassOn, toggleBypass) = rememberBypassCharging()
    val np by o.media.now

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Live thermal & battery card
        HyperOsPowerThermalCard(
            accent = accent,
            bypassOn = bypassOn,
            onOpenBattery = { o.state.open(Page.BATTERY) },
            onToggleBypass = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                toggleBypass()
            },
        )

        // Media controls if playing
        np?.let { n ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x14FFFFFF))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Glyph(R.drawable.sym_music_note, accent, 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(n.title, style = label(11.sp, 600), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(n.artist.ifEmpty { n.app }, style = label(9.sp), color = Color(0x80FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = o.media::previous), contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.sym_skip_previous, Color(0xCCFFFFFF), 18.dp)
                }
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = o.media::playPause), contentAlignment = Alignment.Center) {
                    Glyph(if (n.playing) R.drawable.sym_pause else R.drawable.sym_play_arrow, accent, 18.dp)
                }
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = o.media::next), contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.sym_skip_next, Color(0xCCFFFFFF), 18.dp)
                }
            }
        }

        // Pentas Engine quick launcher rows
        listOfNotNull(
            (Triple("Kelir Color Engine", "Live color grading & visual filters", R.drawable.sym_palette) to { o.state.tuner(TunerTab.KELIR) })
                .takeIf { PlatformSupport.framefx },
            Triple("Graphics & FrameFX", "Upscale, Luwes & texture tuning", R.drawable.sym_auto_awesome) to { o.state.tuner(TunerTab.GRAPHICS) },
            Triple("Touch Response", "Sampling rate & precision tuning", R.drawable.sym_touch_app) to { o.state.tuner(TunerTab.TOUCH) },
            Triple("Dolby & Audio", "Immersive gaming sound presets", R.drawable.sym_graphic_eq) to { o.state.tuner(TunerTab.SOUND) },
            Triple("Floating Widgets", "On-screen FPS & hardware monitor", R.drawable.sym_widgets) to { o.state.open(Page.WIDGETS) },
            Triple("Game Settings", "Per-app profile & sidebar options", R.drawable.sym_settings) to { openGameSettings(o, ctx) },
        ).forEach { (meta, action) ->
            val (title, sub, icon) = meta
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0x14FFFFFF))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        action()
                    }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(icon, accent, 19.dp)
                Column(Modifier.weight(1f)) {
                    Text(title, style = label(11.5.sp, 600), color = Color(0xF2FFFFFF), maxLines = 1)
                    Text(sub, style = label(8.5.sp, 400), color = Color(0x80FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Glyph(R.drawable.sym_chevron_right, Color(0x66FFFFFF), 15.dp)
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x12FFFFFF))
                .clickable(onClick = onClose)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Close Game Turbo", style = label(10.5.sp, 600), color = Color(0x99FFFFFF))
        }
    }
}

@Composable
private fun HyperOsPowerThermalCard(
    accent: Color,
    bypassOn: Boolean,
    onOpenBattery: () -> Unit,
    onToggleBypass: () -> Unit,
) {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF))
            .clickable(onClick = onOpenBattery)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Power & Thermal", style = label(12.sp, 650), color = Color(0xF2FFFFFF))
            Text(
                "CPU %.0f°C · Batt %.0f°C · %sW".format(snap.cpuTempC, snap.batteryTempC, formatWatts(snap.batteryPowerW)),
                style = num(9.5.sp, 500),
                color = Color(0x99FFFFFF),
            )
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (bypassOn) accent else Color(0x1FFFFFFF))
                .clickable(onClick = onToggleBypass)
                .padding(horizontal = 8.dp, vertical = 5.dp),
        ) {
            Text(
                if (bypassOn) "Bypass ON" else "Bypass",
                style = label(9.5.sp, 650),
                color = Color.White,
            )
        }
    }
}
