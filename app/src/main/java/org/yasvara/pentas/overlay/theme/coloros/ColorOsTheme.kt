/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme.coloros

import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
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
import org.yasvara.pentas.overlay.theme.formatWatts
import org.yasvara.pentas.overlay.theme.openGameSettings
import org.yasvara.pentas.overlay.theme.rememberBypassCharging
import org.yasvara.pentas.overlay.theme.themeAccent
import org.yasvara.pentas.overlay.theme.themePanelAlpha
import org.yasvara.pentas.overlay.theme.unifiedOverlayTiles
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
 * 1:1 ColorOS 16 HyperBoost Game Assistant (`com.oplus.games` v10.44.36):
 * - Two detached smoked-glass surfaces (`332dp x 336dp` land / `324dp x 336dp` port):
 *   - Outer `60dp`/`54dp` full-capsule (`30dp` radius) nav bar: 3 vertical tabs (Perf / Tools / Me) + circular quick apps
 *   - Inner `266dp x 336dp` (`20dp` radius) main panel
 * - Tab 1 (Performance): `HYPERBOOST` horizon arc + dual symmetrical FPS & Network tachometer dials + center Battery
 *   + 3-mode sliding pill (`Power saving #77DBDB` / `Balanced #7DDB1F` / `Pro Gamer #FA4F00`) + enhancement rows
 * - Tab 2 (Tools): 3-col compact perf bar + `36dp` `#A5FFFFFF` brightness pill w/ integrated lock + 3-col `66dp` inverted tiles
 * - Tab 3 (Me): Pentas session summary, bypass charging, record, widgets, theme switcher & settings
 */
@Singleton
class ColorOsTheme @Inject constructor() : GamebarTheme {
    override val id = "coloros"
    override val name = "ColorOS HyperBoost"
    override val tag = "1:1 ColorOS 16"
    override val description = "Detached 60dp nav capsule, dual FPS & Ping dials, 3-mode HyperBoost pill & 3-col inverted glass tiles."
    override val signatureAccent = Color(0xFF64BD0B)
    override val iconRes = R.drawable.ic_brand_coloros
    override val sortOrder = 2

    override fun preferredHeightDp(isLandscape: Boolean): Int = 336

    @Composable
    override fun Render(mode: Int, onLeft: Boolean, close: () -> Unit) {
        OplusGameAssistantSurface(
            brandWordmark = "HYPERBOOST",
            hdrFeatureName = "Game Color Plus",
            primaryBrandColor = Color(0xFF64BD0B),
            onLeft = onLeft,
            close = close,
        )
    }
}

/** Shared 1:1 OPlus Games v10.44.36 architecture powering both ColorOS 16 and OxygenOS 16 themes. */
@Composable
internal fun OplusGameAssistantSurface(
    brandWordmark: String,
    hdrFeatureName: String,
    primaryBrandColor: Color,
    onLeft: Boolean,
    close: () -> Unit,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val cfg = LocalConfiguration.current
    val isLand = cfg.screenWidthDp > cfg.screenHeightDp
    val pickerOpen by o.state.themePickerOpen
    val alpha = themePanelAlpha()

    val pkg = o.pkg
    LaunchedEffect(pkg) { if (pkg != null) o.state.profile.intValue = ThermalProfiles.canonicalIndex(o.perApp.thermalProfile(pkg)) }
    val tier = currentThermalTier(o.state.profile.intValue)

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Performance, 1 = Tools, 2 = Me
    val primaryAccent = themeAccent(primaryBrandColor)

    // Exact `bg_assistant_panel_blur.xml` smoked-glass composite (#CC000000 + #26262626 + #14525252)
    val glassBase = Color(0xFF101114).copy(alpha = (0.90f * alpha).coerceIn(0.62f, 0.96f))
    val navWidth = if (isLand) 60.dp else 54.dp
    val gapWidth = if (isLand) 6.dp else 4.dp

    val navCapsule: @Composable () -> Unit = {
        Column(
            Modifier
                .width(navWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(30.dp))
                .background(glassBase)
                .padding(top = 18.dp, bottom = 14.dp, start = 4.dp, end = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 3 Vertical Navigation Tabs (`Performance`, `Tools`, `Me`)
            val navTabs = remember {
                listOf(
                    Triple("Perf", R.drawable.sym_speed, 0),
                    Triple("Tools", R.drawable.sym_widgets, 1),
                    Triple("Me", R.drawable.sym_tune, 2),
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                navTabs.forEach { (title, iconRes, idx) ->
                    val selected = activeTab == idx
                    val tint by animateColorAsState(
                        if (selected) primaryAccent else Color(0x59FFFFFF),
                        label = "oplusNav",
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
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
                            style = label(9.5.sp, if (selected) 600 else 450),
                            color = tint,
                            maxLines = 1,
                        )
                    }
                }
            }

            // `28dp x 1px` hairline divider (`#26FFFFFF`)
            Box(
                Modifier
                    .padding(vertical = 10.dp)
                    .size(28.dp, 1.dp)
                    .background(Color(0x26FFFFFF)),
            )

            // Circular 32dp Quick Apps with specular ring (`item_game_app_cell_sider_bar.xml`)
            Box(Modifier.weight(1f)) {
                FloatingAppDockColumn(
                    close = close,
                    iconSize = 32.dp,
                    cornerRadius = 16.dp,
                    itemSpacing = 10.dp,
                    specularRing = true,
                    showAllAppsButton = true,
                    allAppsBg = Color(0x14FFFFFF),
                    allAppsIconTint = Color(0x99FFFFFF),
                    allAppsCircle = true,
                )
            }
        }
    }

    val mainPanel: @Composable () -> Unit = {
        Box(
            Modifier
                .width(266.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(glassBase),
        ) {
            when (activeTab) {
                0 -> OplusPerformanceTab(
                    brandWordmark = brandWordmark,
                    hdrFeatureName = hdrFeatureName,
                    primaryAccent = primaryAccent,
                    tier = tier,
                    onSelectTier = { idx ->
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        applyTierThermal(o, idx)
                    },
                )

                1 -> OplusToolsTab(
                    primaryAccent = primaryAccent,
                    onJumpPerf = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        activeTab = 0
                    },
                )

                else -> OplusMeTab(
                    primaryAccent = primaryAccent,
                    onClose = close,
                )
            }

            ThemeQuickSwitcherOverlay(
                visible = pickerOpen,
                onDismiss = { o.state.themePickerOpen.value = false },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp, start = 10.dp, end = 10.dp),
            )
        }
    }

    // Mirror outer capsule to screen edge cleanly
    Row(horizontalArrangement = Arrangement.spacedBy(gapWidth)) {
        if (onLeft) {
            navCapsule()
            mainPanel()
        } else {
            mainPanel()
            navCapsule()
        }
    }
}

@Composable
private fun OplusPerformanceTab(
    brandWordmark: String,
    hdrFeatureName: String,
    primaryAccent: Color,
    tier: Int,
    onSelectTier: (Int) -> Unit,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val modeColor = when (tier) {
        0 -> Color(0xFF77DBDB) // Low power cyan
        2 -> Color(0xFFFA4F00) // Pro Gamer fiery orange-red
        else -> Color(0xFF7DDB1F) // Balanced vibrant green
    }
    val dialGlow by animateColorAsState(modeColor, label = "oplusDialGlow")
    val arcPath = remember { Path() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 183dp Hero Dashboard (`performance_panel_big_layout.xml`)
        Box(
            Modifier
                .fillMaxWidth()
                .height(183.dp),
        ) {
            // Subtle top curved horizon hairline arc & ambient glow
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val bgBrush = Brush.verticalGradient(
                            0f to dialGlow.copy(alpha = 0.16f),
                            0.6f to Color.Transparent,
                        )
                        val arcBrush = Brush.horizontalGradient(
                            listOf(Color.Transparent, dialGlow.copy(alpha = 0.55f), Color.Transparent),
                        )
                        val arcStroke = Stroke(1.dp.toPx())
                        val insetX = 16.dp.toPx()
                        val endY = 16.dp.toPx()
                        val ctrlY = 2.dp.toPx()
                        arcPath.rewind()
                        arcPath.moveTo(insetX, endY)
                        arcPath.quadraticTo(w / 2f, ctrlY, w - insetX, endY)
                        onDrawBehind {
                            drawRect(brush = bgBrush)
                            drawPath(arcPath, brush = arcBrush, style = arcStroke)
                        }
                    },
            )

            // Centered italic engine wordmark (`HYPERBOOST` / `OP Gaming Core`)
            Text(
                brandWordmark,
                style = label(10.5.sp, 800).copy(
                    fontStyle = FontStyle.Italic,
                    letterSpacing = 1.4.sp,
                ),
                color = Color(0xCCE6E6E6),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )

            // Quick theme switcher pill top-end (if enabled)
            if (o.settings.quickThemeSwitcherState.value) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 10.dp)
                        .size(22.dp)
                        .clip(CircleShape)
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

            // Dual Symmetrical Tachometer Dials (Left FPS clockwise, Right Network counter-clockwise) + Center Battery
            OplusPerformanceDialsRow(
                dialGlow = dialGlow,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(114.dp)
                    .align(Alignment.TopCenter)
                    .padding(top = 26.dp, start = 4.dp, end = 4.dp),
            )

            // 3-Mode Sliding Pill Selector (`234dp x 34dp`, radius `17dp`, `#0DFFFFFF` track, `3dp` inset)
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(Color(0x0DFFFFFF))
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val modes = remember {
                    listOf(
                        "Low power" to Color(0xFF77DBDB),
                        "Balanced" to Color(0xFF7DDB1F),
                        "Pro Gamer" to Color(0xFFFA4F00),
                    )
                }
                modes.forEachIndexed { idx, (name, pillColor) ->
                    val selected = idx == tier
                    val bg by animateColorAsState(if (selected) pillColor else Color.Transparent, label = "oplusPill")
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(14.dp))
                            .background(bg)
                            .clickable { onSelectTier(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            name,
                            style = label(
                                10.sp,
                                if (selected) 750 else 500,
                            ).copy(fontStyle = if (idx == 2) FontStyle.Italic else FontStyle.Normal),
                            color = if (selected) Color.Black else Color(0x8AFFFFFF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 2-Up Feature Enhancement Cards (`item_perf_setting_panel_card.xml`, `#0AFFFFFF`, `8dp` radius)
        val kelirTile = o.tiles.find("kelir")
        val touchTile = o.tiles.find("super_report") ?: o.tiles.find("fast_touch")
        val kelirOn = kelirTile?.observeEnabled()?.value ?: false
        val touchOn = touchTile?.observeEnabled()?.value ?: false

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (kelirTile != null) OplusPerfOptionCard(
                title = hdrFeatureName,
                subtitle = if (kelirOn) "Active" else "Off",
                selected = kelirOn,
                accent = primaryAccent,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    kelirTile.toggle()
                },
                modifier = Modifier.weight(1f),
            )
            OplusPerfOptionCard(
                title = "Touch Boost",
                subtitle = if (touchOn) "Hyper" else "Standard",
                selected = touchOn,
                accent = primaryAccent,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    touchTile?.toggle() ?: o.state.tuner(TunerTab.TOUCH)
                },
                modifier = Modifier.weight(1f),
            )
        }

        // Game Enhancement Rows (`item_perf_tools_section.xml`, `#0DFFFFFF`, `12dp` radius, `minHeight 44dp`)
        Text(
            "Game enhancement tools",
            style = label(10.5.sp, 550),
            color = Color(0x8AFFFFFF),
            modifier = Modifier.padding(start = 16.dp, top = 2.dp),
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OplusPerfActionRow("Thermal & FPS Tuner", R.drawable.sym_developer_board, primaryAccent) {
                o.state.tuner(TunerTab.PERF)
            }
            OplusPerfActionRow("Sound enhancement", R.drawable.sym_graphic_eq, primaryAccent) {
                o.state.tuner(TunerTab.SOUND)
            }
            OplusPerfActionRow("More game settings", R.drawable.sym_settings, Color(0x8AFFFFFF)) {
                openGameSettings(o, ctx)
            }
        }
    }
}

@Composable
private fun OplusPerformanceDialsRow(
    dialGlow: Color,
    modifier: Modifier = Modifier,
) {
    val o = LocalOverlay.current
    val snap by o.bus.snapshot.collectAsState()
    val fpsHistory by o.fps.realFpsHistory.collectAsState()
    val liveFps = (fpsHistory.lastOrNull() ?: 60f).roundToInt()
    val rttMs = snap.net.rttMs

    Box(modifier) {
        OplusTachometerDial(
            title = "FPS",
            value = "$liveFps",
            unit = "fps",
            fraction = (liveFps / 120f).coerceIn(0.08f, 1f),
            clockwise = true,
            accent = dialGlow,
            modifier = Modifier.size(108.dp).align(Alignment.CenterStart),
        )

        // Center Battery Readout between the two dials
        Column(
            Modifier.align(Alignment.Center).padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Battery", style = label(9.sp, 500), color = Color(0x8AFFFFFF))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "${snap.batteryCapacity}",
                    style = num(16.sp, 800).copy(fontStyle = FontStyle.Italic),
                    color = Color(0xE6FFFFFF),
                )
                Text(
                    "%",
                    style = label(8.sp, 600),
                    color = Color(0xE6FFFFFF),
                    modifier = Modifier.padding(bottom = 2.dp, start = 1.dp),
                )
            }
        }

        OplusTachometerDial(
            title = "Network",
            value = if (rttMs > 0) "$rttMs" else "--",
            unit = "ms",
            fraction = if (rttMs > 0) (1f - (rttMs / 200f).coerceIn(0f, 0.9f)) else 0.55f,
            clockwise = false,
            accent = dialGlow,
            modifier = Modifier.size(108.dp).align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun OplusTachometerDial(
    title: String,
    value: String,
    unit: String,
    fraction: Float,
    clockwise: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val animFracState = animateFloatAsState(fraction.coerceIn(0.05f, 1f), Kit.default(), label = "oplusDial")
    val wedgePath = remember { Path() }
    Box(modifier, contentAlignment = Alignment.Center) {
        Spacer(
            Modifier
                .fillMaxSize()
                .padding(8.dp)
                .drawWithCache {
                    val stroke = 3.5.dp.toPx()
                    val arcInset = stroke / 2f
                    val arcTopLeft = Offset(arcInset, arcInset)
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val arcStroke = Stroke(stroke, cap = StrokeCap.Round)
                    val startDeg = if (clockwise) 130f else 50f
                    val totalSweep = if (clockwise) 235f else -235f
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val tipR = (size.minDimension / 2f) - 1.dp.toPx()
                    val baseR = tipR - 9.dp.toPx()

                    onDrawBehind {
                        val activeSweep = totalSweep * animFracState.value
                        // Track arc
                        drawArc(
                            color = Color(0x1CFFFFFF),
                            startAngle = startDeg,
                            sweepAngle = totalSweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = arcStroke,
                        )
                        // Active tachometer arc
                        drawArc(
                            color = accent,
                            startAngle = startDeg,
                            sweepAngle = activeSweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = arcStroke,
                        )
                        // Radial triangular pointer wedge (`perf_dashboard_normal_pointer.xml`)
                        val angleRad = (startDeg + activeSweep) * PI / 180.0
                        val tipX = cx + (tipR * cos(angleRad)).toFloat()
                        val tipY = cy + (tipR * sin(angleRad)).toFloat()
                        val b1X = cx + (baseR * cos(angleRad - 0.14)).toFloat()
                        val b1Y = cy + (baseR * sin(angleRad - 0.14)).toFloat()
                        val b2X = cx + (baseR * cos(angleRad + 0.14)).toFloat()
                        val b2Y = cy + (baseR * sin(angleRad + 0.14)).toFloat()
                        wedgePath.rewind()
                        wedgePath.moveTo(tipX, tipY)
                        wedgePath.lineTo(b1X, b1Y)
                        wedgePath.lineTo(b2X, b2Y)
                        wedgePath.close()
                        drawPath(wedgePath, accent)
                    }
                },
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = label(9.5.sp, 500), color = Color(0xE6FFFFFF))
            Text(
                value,
                style = num(25.sp, 800).copy(fontStyle = FontStyle.Italic),
                color = Color(0xE6FFFFFF),
            )
            Text(unit, style = label(9.5.sp, 400), color = Color(0x4DFFFFFF))
        }
    }
}

@Composable
private fun OplusPerfOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x0AFFFFFF))
            .border(
                width = if (selected) 1.4.dp else 0.5.dp,
                color = if (selected) accent else Color(0x0AFFFFFF),
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            title,
            style = label(10.sp, 600),
            color = if (selected) Color(0xE6FFFFFF) else Color(0x8AFFFFFF),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            style = label(8.5.sp, 500),
            color = if (selected) accent else Color(0x4DFFFFFF),
            maxLines = 1,
        )
    }
}

@Composable
private fun OplusPerfActionRow(
    title: String,
    iconRes: Int,
    iconTint: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x0DFFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(iconRes, iconTint, 17.dp)
        Text(title, style = label(11.5.sp, 550), color = Color(0xE6FFFFFF), modifier = Modifier.weight(1f), maxLines = 1)
        Glyph(R.drawable.sym_chevron_right, Color(0x66FFFFFF), 15.dp)
    }
}

/** Tab 2: Tools (`assistant_panel_toolkit_tab.xml`). */
@Composable
private fun OplusToolsTab(
    primaryAccent: Color,
    onJumpPerf: () -> Unit,
) {
    val o = LocalOverlay.current
    val haptic = LocalHapticFeedback.current
    val level by o.brightness.level
    val auto by o.brightness.auto
    val tiles = unifiedOverlayTiles()
    val (_, bypassOn, toggleBypass) = rememberBypassCharging()

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Compact 3-column performance header bar (`performance_panel_small_layout.xml`)
        OplusToolsPerfHeader(primaryAccent = primaryAccent, onJumpPerf = onJumpPerf)

        // Full-width `36dp` Pill Brightness Slider (`oplus_toggle_slider_view_layout.xml`: `#0FFFFFFF` / `#A5FFFFFF`, integrated lock)
        OplusBrightnessPillSlider(
            level = level,
            autoLocked = !auto,
            onChange = o.brightness::set,
            onToggleAuto = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                o.brightness.toggleAuto()
            },
        )

        // 3-Column `66dp x 66dp` Smooth-Square Inverted Grid (`item_game_tool_cell_main_panel.xml`)
        val allCells = buildList<@Composable () -> Unit> {
            tiles.forEach { t ->
                add {
                    val on by t.observeEnabled()
                    OplusToolCell(
                        label = t.label,
                        active = on,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            t.toggle()
                        },
                        icon = { tint -> ThemeTileIcon(t, tint, 21.dp) },
                    )
                }
            }
            add {
                OplusToolCell(
                    label = "Record",
                    active = o.state.recording.value,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        o.state.open(Page.RECORD)
                    },
                    icon = { tint -> Glyph(R.drawable.sym_monitoring, tint, 21.dp) },
                )
            }
            add {
                OplusToolCell(
                    label = "Bypass",
                    active = bypassOn,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        toggleBypass()
                    },
                    icon = { tint -> Glyph(R.drawable.sym_bolt, tint, 21.dp) },
                )
            }
            add {
                OplusToolCell(
                    label = "Edit",
                    active = false,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        o.state.open(Page.EDIT)
                    },
                    icon = { tint -> Glyph(R.drawable.sym_edit, tint, 21.dp) },
                )
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            allCells.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { cell -> Box(Modifier.weight(1f)) { cell() } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun OplusBrightnessPillSlider(
    level: Float,
    autoLocked: Boolean,
    onChange: (Float) -> Unit,
    onToggleAuto: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(Color(0x0FFFFFFF))
            .border(0.5.dp, Color(0x0AFFFFFF), RoundedCornerShape(25.dp))
            .let { mod ->
                val pentasHaptics = LocalPentasHaptics.current
                mod.pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (offset.x > 38.dp.toPx() && size.width > 0) {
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
        // `#A5FFFFFF` 65% white progress fill
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(level.coerceIn(0.16f, 1f))
                .clip(RoundedCornerShape(25.dp))
                .background(Color(0xA5FFFFFF)),
        )
        // Integrated left circular auto-brightness / lock button (`28dp`, `#33000000` backdrop when active)
        Box(
            Modifier
                .padding(start = 4.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(if (autoLocked) Color(0x33000000) else Color.Transparent)
                .clickable(onClick = onToggleAuto),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(
                if (autoLocked) R.drawable.sym_brightness_7 else R.drawable.sym_brightness_auto,
                tint = Color.Black,
                size = 18.dp,
            )
        }
    }
}

/** `66dp x 66dp` smooth-rect (`12dp`) tile: OFF `#0FFFFFFF`, ON `#A5FFFFFF` with `#BF000000` dark inverted content. */
@Composable
private fun OplusToolCell(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val bg by animateColorAsState(if (active) Color(0xA5FFFFFF) else Color(0x0FFFFFFF), label = "oplusCellBg")
    val contentTint by animateColorAsState(if (active) Color(0xBF000000) else Color(0xE6FFFFFF), label = "oplusCellFg")
    val labelTint by animateColorAsState(if (active) Color(0xBF000000) else Color(0x66FFFFFF), label = "oplusCellLbl")

    Column(
        Modifier
            .fillMaxWidth()
            .height(66.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(0.5.dp, Color(0x0AFFFFFF), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(contentTint)
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = label(9.5.sp, if (active) 600 else 450),
            color = labelTint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 11.sp,
        )
    }
}

@Composable
private fun OplusToolsPerfHeader(
    primaryAccent: Color,
    onJumpPerf: () -> Unit,
) {
    val o = LocalOverlay.current
    val snap by o.bus.snapshot.collectAsState()
    val fpsHistory by o.fps.realFpsHistory.collectAsState()
    val liveFps = (fpsHistory.lastOrNull() ?: 60f).roundToInt()
    val rttMs = snap.net.rttMs

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onJumpPerf)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("FPS", style = label(9.5.sp, 500), color = Color(0x99FFFFFF))
            Text("$liveFps", style = num(10.5.sp, 700), color = primaryAccent)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Net", style = label(9.5.sp, 500), color = Color(0x99FFFFFF))
            Text(if (rttMs > 0) "${rttMs}ms" else "--", style = num(10.5.sp, 700), color = primaryAccent)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%.0f°C".format(snap.batteryTempC), style = label(9.5.sp, 500), color = Color(0x99FFFFFF))
            Text("${snap.batteryCapacity}%", style = num(10.5.sp, 700), color = primaryAccent)
        }
    }
}

/** Tab 3: Me / Pentas Hub (zero empty space). */
@Composable
private fun OplusMeTab(
    primaryAccent: Color,
    onClose: () -> Unit,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val (_, bypassOn, toggleBypass) = rememberBypassCharging()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("System & Pentas", style = label(13.sp, 700), color = Color(0xE6FFFFFF))

        // Live telemetry mini-card
        OplusMeTelemetryCard(primaryAccent = primaryAccent)

        OplusPerfActionRow(
            title = if (bypassOn) "Bypass Charging · ON" else "Bypass Charging · OFF",
            iconRes = R.drawable.sym_bolt,
            iconTint = if (bypassOn) primaryAccent else Color(0x8AFFFFFF),
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            toggleBypass()
        }
        OplusPerfActionRow("Battery & Charging", R.drawable.sym_battery_charging_full, primaryAccent) {
            o.state.open(Page.BATTERY)
        }
        OplusPerfActionRow("Floating Widgets", R.drawable.sym_widgets, primaryAccent) {
            o.state.open(Page.WIDGETS)
        }
        if (o.settings.quickThemeSwitcherState.value) {
            OplusPerfActionRow("Switch Gamebar Theme", R.drawable.sym_palette, primaryAccent) {
                o.state.themePickerOpen.value = !o.state.themePickerOpen.value
            }
        }
        OplusPerfActionRow("Per-Game Settings", R.drawable.sym_settings, Color(0x8AFFFFFF)) {
            openGameSettings(o, ctx)
        }

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x0DFFFFFF))
                .clickable(onClick = onClose)
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Close Assistant", style = label(10.5.sp, 600), color = Color(0x8AFFFFFF))
        }
    }
}

@Composable
private fun OplusMeTelemetryCard(primaryAccent: Color) {
    val snap by LocalOverlay.current.bus.snapshot.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x0DFFFFFF))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text("CPU", style = label(9.sp), color = Color(0x8AFFFFFF))
            Text("${snap.cpuUsageTotal}%", style = num(13.sp, 700), color = Color(0xE6FFFFFF))
        }
        Column {
            Text("GPU", style = label(9.sp), color = Color(0x8AFFFFFF))
            Text("${snap.gpuUsage}%", style = num(13.sp, 700), color = Color(0xE6FFFFFF))
        }
        Column {
            Text("Temp", style = label(9.sp), color = Color(0x8AFFFFFF))
            Text("%.0f°C".format(snap.cpuTempC), style = num(13.sp, 700), color = primaryAccent)
        }
        Column {
            Text("Power", style = label(9.sp), color = Color(0x8AFFFFFF))
            Text("${formatWatts(snap.batteryPowerW)}W", style = num(13.sp, 700), color = Color(0xE6FFFFFF))
        }
    }
}
