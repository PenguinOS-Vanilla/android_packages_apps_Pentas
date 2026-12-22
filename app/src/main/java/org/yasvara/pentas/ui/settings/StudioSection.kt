/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.R
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.overlay.handle.HandleQuickAction
import org.yasvara.pentas.overlay.handle.HandleStyle
import org.yasvara.pentas.overlay.handle.HandleTelemetry
import org.yasvara.pentas.overlay.handle.HandleVisual
import org.yasvara.pentas.overlay.handle.rememberHandleConfig
import org.yasvara.pentas.overlay.tiles.TileRegistry
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.PentasHaptics
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.Slider
import org.yasvara.pentas.ui.kit.Toggle
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.theme.ColorSource
import org.yasvara.pentas.ui.theme.PentasColorResolver
import org.yasvara.pentas.ui.theme.SurfaceMode

private enum class StudioMode(val label: String) { GAMEBAR("Gamebar"), LIBRARY("Game Library") }
private enum class GamebarTab(val label: String) { THEME("Theme"), PILL("Pill (20)"), COLOR("Color"), QS("QS & Tools") }

private data class ThemeCardMeta(
    val id: String,
    val name: String,
    val tag: String,
    val desc: String,
    val accent: Color,
    val iconRes: Int,
)

private val BUILTIN_THEMES = listOf(
    ThemeCardMeta("yasvara", "Yasvara M3E", "Default", "320dp panel + 52dp rail, 4 live tiles, Material 3 Expressive.", Color(0xFF7DD3FC), R.drawable.ic_brand_yasvara),
    ThemeCardMeta("hyperos", "HyperOS Game Turbo", "1:1 Security V8", "Detached app dock, cyber-notch glow, neon FPS dial, 50-tick CPU/GPU bars & bare duotone grid.", Color(0xFF3482FF), R.drawable.ic_brand_hyperos),
    ThemeCardMeta("coloros", "ColorOS HyperBoost", "1:1 ColorOS 16", "Detached 60dp nav capsule, dual FPS & Ping dials, 3-mode HyperBoost pill & 3-col inverted tiles.", Color(0xFF64BD0B), R.drawable.ic_brand_coloros),
    ThemeCardMeta("rog", "ROG Game Genie", "1:1 Cockpit", "4-mode fighter cockpit HUD, expandable Mode/Info deck, hex sliders, 6-seg CPU/GPU bars & 3x2 wings.", Color(0xFFFF0029), R.drawable.ic_brand_rog),
    ThemeCardMeta("vivo", "Vivo Game Cube", "1:1 Ultra Mode", "Two-card 62dp dock + 250dp panel, dual morphing CPU/GPU rings, ModeShiftBar & 3-col 46dp grid.", Color(0xFFFFCF44), R.drawable.ic_brand_vivo),
)

private data class SimpleTileMeta(val id: String, val label: String, val category: String, val icon: Int)

private val STUDIO_TILE_CATALOG = listOf(
    SimpleTileMeta("wifi", "Wi-Fi", "Connectivity", R.drawable.sym_wifi),
    SimpleTileMeta("mobile_data", "Mobile Data", "Connectivity", R.drawable.sym_signal_cellular_alt),
    SimpleTileMeta("bluetooth", "Bluetooth", "Connectivity", R.drawable.sym_bluetooth),
    SimpleTileMeta("super_report", "Super Touch", "Pentas", R.drawable.sym_touch_app),
    SimpleTileMeta("fast_touch", "Fast Touch", "Pentas", R.drawable.sym_bolt),
    SimpleTileMeta("dnd", "DND", "Pentas", R.drawable.sym_do_not_disturb_on),
    SimpleTileMeta("screenshot", "Screenshot", "Pentas", R.drawable.sym_screenshot),
    SimpleTileMeta("stay_awake", "Stay Awake", "Pentas", R.drawable.sym_coffee),
    SimpleTileMeta("widgets", "Widgets", "Pentas", R.drawable.sym_widgets),
    SimpleTileMeta("kelir", "Kelir", "Pentas", R.drawable.sym_palette),
    SimpleTileMeta("hide_hud", "Hide HUD", "Pentas", R.drawable.sym_visibility_off),
    SimpleTileMeta("lock_gesture", "Lock Nav", "Pentas", R.drawable.sym_lock),
    SimpleTileMeta("dolby", "Dolby", "Pentas", R.drawable.sym_graphic_eq),
    SimpleTileMeta("stats_record", "FPS Log", "Pentas", R.drawable.sym_monitoring),
    SimpleTileMeta("flashlight", "Flashlight", "System", R.drawable.sym_flashlight_on),
    SimpleTileMeta("auto_rotate", "Auto Rotate", "System", R.drawable.sym_screen_rotation_up),
    SimpleTileMeta("battery_saver", "Battery Saver", "System", R.drawable.sym_battery_saver),
    SimpleTileMeta("night_light", "Night Light", "System", R.drawable.sym_nights_stay),
    SimpleTileMeta("hotspot", "Hotspot", "System", R.drawable.sym_wifi_tethering),
    SimpleTileMeta("cast", "Cast", "System", R.drawable.sym_cast),
)

/**
 * Flat Material 3 Expressive Dual-Mode Customization Studio:
 * - Mode 1: Gamebar (Live interactive preview + 5 Themes, 20 Pill styles, Material You Color, QS & Tools Editor)
 * - Mode 2: Game Library (Vertical/Portrait & Horizontal/Landscape live preview + independent layout pickers)
 * Every Advanced section is collapsed by default so casual users are never overwhelmed.
 */
@Composable
fun PentasCustomizationStudio(
    appSettings: AppSettings,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var studioMode by rememberSaveable { mutableStateOf(StudioMode.GAMEBAR) }
    var gamebarTab by rememberSaveable { mutableStateOf(GamebarTab.THEME) }
    var previewOpen by rememberSaveable { mutableStateOf(true) }
    var previewLibLandscape by rememberSaveable { mutableStateOf(false) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Top Dual-Mode Switcher (Gamebar | Game Library)
        Segmented(
            options = listOf("Gamebar" to StudioMode.GAMEBAR, "Game Library" to StudioMode.LIBRARY),
            selected = studioMode,
            onSelect = { studioMode = it },
            height = 40.dp,
        )

        // Flat M3E Live Interactive Preview Card
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(cs.surfaceContainer)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(cs.primary))
                    Text("Live Preview", style = label(13.sp, 650), color = cs.onSurface)
                }
                if (studioMode == StudioMode.GAMEBAR) {
                    Text(
                        if (previewOpen) "Show Pill" else "Open Gamebar",
                        Modifier
                            .clip(CircleShape)
                            .background(cs.primaryContainer)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                previewOpen = !previewOpen
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        style = label(11.sp, 650),
                        color = cs.onPrimaryContainer,
                    )
                } else {
                    Text(
                        if (previewLibLandscape) "Mode: Landscape" else "Mode: Portrait",
                        Modifier
                            .clip(CircleShape)
                            .background(cs.primaryContainer)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                previewLibLandscape = !previewLibLandscape
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        style = label(11.sp, 650),
                        color = cs.onPrimaryContainer,
                    )
                }
            }

            AnimatedContent(studioMode, transitionSpec = { fadeIn(Kit.fast()) togetherWith fadeOut(Kit.fast()) }, label = "studioPreview") { m ->
                if (m == StudioMode.GAMEBAR) {
                    GamebarLivePreviewFrame(
                        settings = appSettings,
                        sidebarOpen = previewOpen,
                        onToggleOpen = { previewOpen = !previewOpen },
                    )
                } else {
                    LibraryLivePreviewFrame(
                        settings = appSettings,
                        landscape = previewLibLandscape,
                    )
                }
            }
        }

        // Controls Panel per Studio Mode
        AnimatedContent(studioMode, transitionSpec = { fadeIn(Kit.fast()) togetherWith fadeOut(Kit.fast()) }, label = "studioControls") { m ->
            if (m == StudioMode.GAMEBAR) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Segmented(
                        options = GamebarTab.entries.map { it.label to it },
                        selected = gamebarTab,
                        onSelect = {
                            gamebarTab = it
                            if (it == GamebarTab.PILL) previewOpen = false
                            if (it == GamebarTab.THEME || it == GamebarTab.QS) previewOpen = true
                        },
                        height = 36.dp,
                    )
                    when (gamebarTab) {
                        GamebarTab.THEME -> ThemeStudioTab(appSettings) { previewOpen = true }
                        GamebarTab.PILL -> PillStudioTab(appSettings) { previewOpen = false }
                        GamebarTab.COLOR -> ColorStudioTab(appSettings)
                        GamebarTab.QS -> QsStudioTab(appSettings) { previewOpen = true }
                    }
                }
            } else {
                LibraryStudioControls(
                    settings = appSettings,
                    onSelectPreviewOrientation = { previewLibLandscape = it },
                )
            }
        }
    }
}

// ── Flat M3E Collapsible Advanced Accordion (Closed by Default) ────────────

@Composable
private fun AdvancedAccordion(
    title: String = "Advanced",
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var expanded by rememberSaveable(title) { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(cs.surfaceContainer)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    expanded = !expanded
                }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = label(13.sp, 650), color = cs.onSurface)
                if (subtitle != null && !expanded) {
                    Text(subtitle, style = label(11.sp), color = cs.onSurfaceVariant)
                }
            }
            Glyph(
                if (expanded) R.drawable.sym_close else R.drawable.sym_expand_more,
                tint = cs.onSurfaceVariant,
                size = 18.dp,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(Kit.default()) + fadeIn(Kit.fast()),
            exit = shrinkVertically(Kit.default()) + fadeOut(Kit.fast()),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

// ── Live Preview Frames ────────────────────────────────────────────────────

@Composable
private fun GamebarLivePreviewFrame(
    settings: AppSettings,
    sidebarOpen: Boolean,
    onToggleOpen: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val themeId by settings.themeIdState
    val handleCfg = rememberHandleConfig(settings)
    val onLeft = settings.x < 0
    val accent = when (ColorSource.fromKey(settings.colorSourceState.value)) {
        ColorSource.SIGNATURE -> PentasColorResolver.signatureSeedFor(themeId)
        else -> cs.primary
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(2.05f)
            .clip(RoundedCornerShape(22.dp))
            .border(2.dp, cs.surfaceContainerHighest, RoundedCornerShape(22.dp))
            .background(Color(0xFF07090F))
            .clickable { onToggleOpen() },
    ) {
        // Subtle simulated game HUD
        Row(
            Modifier.align(Alignment.TopStart).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "120 FPS · 38°C",
                Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 6.dp, vertical = 2.dp),
                style = num(8.5.sp, 600),
                color = Color(0xFF86EFAC),
            )
        }

        if (!sidebarOpen) {
            Box(
                Modifier
                    .align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 4.dp),
            ) {
                HandleVisual(
                    style = handleCfg.style,
                    onLeft = onLeft,
                    isIdle = false,
                    pressed = false,
                    floating = false,
                    config = handleCfg,
                    telemetry = HandleTelemetry(fps = 120, tempC = 39f, batteryPct = 82),
                    previewMode = true,
                )
            }
        } else {
            // Miniature authentic theme preview
            if (themeId == "rog") {
                val trap = GenericShape { sz, _ ->
                    moveTo(sz.width * 0.07f, 0f)
                    lineTo(sz.width * 0.93f, 0f)
                    lineTo(sz.width, sz.height)
                    lineTo(0f, sz.height)
                    close()
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.92f).padding(bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(44.dp, 3.dp).background(accent))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clip(trap)
                            .background(Color(0xFF0D0E16))
                            .border(1.2.dp, accent, trap)
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(3) { Box(Modifier.size(16.dp).clip(CircleShape).background(accent.copy(alpha = 0.25f))) }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("X-MODE", Modifier.clip(RoundedCornerShape(4.dp)).background(accent).padding(horizontal = 8.dp, vertical = 1.dp), style = label(8.sp, 800), color = Color.White)
                            Text("GAME GENIE", style = label(9.sp, 800), color = Color.White)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(3) { Box(Modifier.size(16.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) }
                        }
                    }
                }
            } else {
                Row(
                    Modifier
                        .align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val hasDetachedRail = themeId in listOf("hyperos", "yasvara", "coloros", "vivo")
                    val miniRail: @Composable () -> Unit = {
                        Column(
                            Modifier
                                .width(if (themeId == "coloros") 22.dp else 20.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(if (themeId == "coloros") 11.dp else 9.dp))
                                .background(cs.surfaceContainerHigh)
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            repeat(4) { Box(Modifier.size(11.dp).clip(CircleShape).background(accent.copy(alpha = 0.55f))) }
                        }
                    }
                    val miniPanel: @Composable () -> Unit = {
                        Column(
                            Modifier
                                .width(142.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .background(cs.surfaceContainerHigh.copy(alpha = settings.panelAlphaState.value / 100f))
                                .border(0.75.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    when (themeId) {
                                        "hyperos" -> "ULTIMATE"
                                        "coloros" -> "HYPERBOOST"
                                        "vivo" -> "CPU · GPU"
                                        else -> "PENTAS"
                                    },
                                    style = label(8.5.sp, 800),
                                    color = accent,
                                )
                                Text("120 FPS", style = num(8.5.sp, 700), color = Color.White)
                            }
                            Box(
                                Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    when (themeId) {
                                        "hyperos" -> "Neon Dial · Wild Boost"
                                        "coloros" -> "FPS · Ping · Pro Gamer"
                                        "vivo" -> "Dual Rings · Monster"
                                        else -> "FPS · CPU · GPU · RAM"
                                    },
                                    style = label(8.sp, 600),
                                    color = accent,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                repeat(if (themeId == "hyperos") 4 else 3) { idx ->
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(18.dp)
                                            .clip(RoundedCornerShape(if (themeId == "hyperos") 9.dp else 5.dp))
                                            .background(if (idx % 2 == 0) Color(0xA6FFFFFF) else Color.White.copy(alpha = 0.12f)),
                                    )
                                }
                            }
                        }
                    }
                    if (onLeft) {
                        if (hasDetachedRail) miniRail()
                        miniPanel()
                    } else {
                        miniPanel()
                        if (hasDetachedRail) miniRail()
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryLivePreviewFrame(
    settings: AppSettings,
    landscape: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val portraitStyle by settings.libraryPortraitStyleState
    val landscapeStyle by settings.libraryLandscapeStyleState
    val showHero by settings.libraryShowHeroState
    val showBadges by settings.libraryShowBadgesState

    Box(
        Modifier
            .fillMaxWidth()
            .height(172.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!landscape) {
            // Portrait Phone Mockup
            Column(
                Modifier
                    .width(106.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .border(2.dp, cs.surfaceContainerHighest, RoundedCornerShape(18.dp))
                    .background(cs.background)
                    .padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("Pentas", style = label(9.sp, 700), color = cs.onSurface)
                if (showHero && portraitStyle == "hero_grid") {
                    Box(
                        Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(cs.primaryContainer),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        if (showBadges) {
                            Text("120 FPS", Modifier.padding(4.dp), style = num(6.5.sp, 700), color = cs.onPrimaryContainer)
                        }
                    }
                }
                val cols = when (portraitStyle) {
                    "compact_list", "full_banner" -> 1
                    "arcade_3col" -> 3
                    else -> 2
                }
                val cardH = when (portraitStyle) {
                    "compact_list" -> 16.dp
                    "full_banner" -> 28.dp
                    "arcade_3col" -> 24.dp
                    else -> 26.dp
                }
                repeat(if (cols == 1) 3 else 2) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(cols) {
                            Box(
                                Modifier.weight(1f).height(cardH).clip(RoundedCornerShape(6.dp)).background(cs.surfaceContainerHigh),
                            )
                        }
                    }
                }
            }
        } else {
            // Landscape Phone Mockup
            Column(
                Modifier
                    .fillMaxWidth(0.88f)
                    .aspectRatio(2.05f)
                    .clip(RoundedCornerShape(18.dp))
                    .border(2.dp, cs.surfaceContainerHighest, RoundedCornerShape(18.dp))
                    .background(cs.background)
                    .padding(8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pentas Library", style = label(9.sp, 700), color = cs.onSurface)
                    if (showBadges) Text("Performance · 120 FPS", style = num(7.5.sp, 600), color = cs.primary)
                }
                when (landscapeStyle) {
                    "console_dock" -> {
                        Row(Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                            Box(Modifier.weight(1.4f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(cs.primaryContainer))
                            repeat(3) {
                                Box(Modifier.weight(1f).fillMaxHeight(0.75f).clip(RoundedCornerShape(10.dp)).background(cs.surfaceContainerHigh))
                            }
                        }
                    }
                    "split_grid" -> {
                        Column(Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            repeat(2) {
                                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    repeat(4) { Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHigh)) }
                                }
                            }
                        }
                    }
                    else -> {
                        Row(Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(24.dp).fillMaxHeight(0.7f).clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHigh))
                            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(cs.primaryContainer))
                            Box(Modifier.width(24.dp).fillMaxHeight(0.7f).clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHigh))
                        }
                    }
                }
            }
        }
    }
}

// ── Tab 1: Theme Studio ────────────────────────────────────────────────────

@Composable
private fun ThemeStudioTab(settings: AppSettings, onPick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val activeId by settings.themeIdState

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BUILTIN_THEMES.forEach { t ->
                val selected = t.id == activeId
                val bg by animateColorAsState(if (selected) cs.primaryContainer else cs.surfaceContainerHigh, label = "thBg")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            settings.themeId = t.id
                            onPick()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(t.iconRes, t.accent, 21.dp, t.name)
                    }
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t.name, style = label(13.sp, 650), color = if (selected) cs.onPrimaryContainer else cs.onSurface)
                            Text(t.tag, style = label(10.sp, 500), color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant)
                        }
                        Text(t.desc, style = label(11.sp), color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (selected) Glyph(R.drawable.sym_check_circle, cs.primary, 18.dp)
                }
            }
        }

        AdvancedAccordion("Advanced Theme & Surface", "Surface mode, opacity, window blur, quick switcher") {
            SettingRow("Quick Theme in Sidebar") {
                Toggle(settings.quickThemeSwitcherState.value, { settings.quickThemeSwitcher = it })
            }
            Segmented(
                options = SurfaceMode.entries.map { it.label to it.key },
                selected = settings.surfaceModeState.value,
                onSelect = { settings.surfaceMode = it },
                height = 32.dp,
            )
            SettingRow("Panel Opacity", value = "${settings.panelAlphaState.value}%")
            Slider(
                value = settings.panelAlphaState.value.toFloat(),
                onChange = { settings.panelAlpha = it.toInt() },
                range = 65f..100f,
            )
            SettingRow("Cross-Window Blur") {
                Toggle(settings.enableWindowBlurState.value, { settings.enableWindowBlur = it })
            }
        }
    }
}

// ── Tab 2: 20 Pill Studio + Advanced ───────────────────────────────────────

@Composable
private fun PillStudioTab(settings: AppSettings, onPick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val cfg = rememberHandleConfig(settings)
    val activeStyle by settings.handleStyleState

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Basic: Side & 20-style gallery
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Segmented(
                options = listOf("Left Edge" to true, "Right Edge" to false),
                selected = settings.x < 0,
                onSelect = { left ->
                    settings.x = if (left) -1 else 1
                    onPick()
                },
                height = 34.dp,
            )

            HandleStyle.entries.chunked(4).forEach { rowStyles ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowStyles.forEach { st ->
                        val selected = st.id == activeStyle
                        val bg by animateColorAsState(if (selected) cs.primaryContainer else cs.surfaceContainerHigh, label = "pillBg")
                        Column(
                            Modifier
                                .weight(1f)
                                .height(74.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(bg)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    settings.handleStyle = st.id
                                    onPick()
                                }
                                .padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                HandleVisual(
                                    style = st,
                                    onLeft = false,
                                    isIdle = false,
                                    pressed = false,
                                    floating = false,
                                    config = cfg.copy(scale = 0.72f),
                                    previewMode = true,
                                )
                            }
                            Text(
                                st.label,
                                style = label(8.5.sp, if (selected) 700 else 500),
                                color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Advanced Pill Customization (Collapsed by Default)
        AdvancedAccordion("Advanced Pill Tuning", "Opacity, scale, edge margin, auto-hide, glow, haptics & gestures") {
            SettingRow("Idle Opacity", value = "${settings.handleIdleAlphaState.value}%")
            Slider(settings.handleIdleAlphaState.value.toFloat(), { settings.handleIdleAlpha = it.toInt(); onPick() }, range = 10f..100f)

            SettingRow("Active Opacity", value = "${settings.handleActiveAlphaState.value}%")
            Slider(settings.handleActiveAlphaState.value.toFloat(), { settings.handleActiveAlpha = it.toInt(); onPick() }, range = 50f..100f)

            SettingRow("Size / Scale", value = "${settings.handleScaleState.value}%")
            Slider(settings.handleScaleState.value.toFloat(), { settings.handleScale = it.toInt(); onPick() }, range = 75f..140f)

            SettingRow("Edge Margin", value = "${settings.handleEdgeMarginDpState.value} dp")
            Slider(settings.handleEdgeMarginDpState.value.toFloat(), { settings.handleEdgeMarginDp = it.toInt(); onPick() }, range = 0f..12f)

            SettingRow("Auto-Dim Delay", value = if (settings.handleAutoHideSecState.value == 0) "Off" else "${settings.handleAutoHideSecState.value}s")
            Slider(settings.handleAutoHideSecState.value.toFloat(), { settings.handleAutoHideSec = it.toInt() }, range = 0f..10f)

            val pentasHaptics = LocalPentasHaptics.current
            var hapticTier by remember { mutableIntStateOf(pentasHaptics.intensityLevel) }
            SettingRow("Glow / Pulse Effect") { Toggle(settings.handleGlowEnabledState.value, { settings.handleGlowEnabled = it }) }
            SettingRow("Haptic Feedback") { Toggle(settings.handleHapticsState.value, { settings.handleHaptics = it }) }
            Text("UI Haptic Intensity", style = label(11.sp, 600), color = cs.onSurfaceVariant)
            Segmented(
                options = listOf(
                    "Off" to PentasHaptics.LEVEL_OFF,
                    "Soft" to PentasHaptics.LEVEL_SOFT,
                    "Crisp" to PentasHaptics.LEVEL_CRISP,
                    "Strong" to PentasHaptics.LEVEL_STRONG,
                ),
                selected = hapticTier,
                onSelect = { tier ->
                    hapticTier = tier
                    pentasHaptics.setIntensityLevel(tier)
                },
                height = 30.dp,
            )

            Text("Swipe Up Quick Action", style = label(11.sp, 600), color = cs.onSurfaceVariant)
            Segmented(
                options = HandleQuickAction.entries.map { it.label to it.key },
                selected = settings.handleSwipeUpActionState.value,
                onSelect = { settings.handleSwipeUpAction = it },
                height = 30.dp,
            )
            Text("Swipe Down Quick Action", style = label(11.sp, 600), color = cs.onSurfaceVariant)
            Segmented(
                options = HandleQuickAction.entries.map { it.label to it.key },
                selected = settings.handleSwipeDownActionState.value,
                onSelect = { settings.handleSwipeDownAction = it },
                height = 30.dp,
            )
        }
    }
}

// ── Tab 3: Material You & Color Studio ─────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorStudioTab(settings: AppSettings) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val src by settings.colorSourceState
    val seedArgb by settings.customSeedColorState

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Segmented(
                options = ColorSource.entries.map { it.label to it.key },
                selected = src,
                onSelect = { settings.colorSource = it },
                height = 34.dp,
            )

            if (src == ColorSource.CUSTOM.key) {
                Text("Pick Accent Color (M3 Tonal Seed)", style = label(11.5.sp, 600), color = cs.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PentasColorResolver.presets.forEach { preset ->
                        val selected = preset.argb == seedArgb
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    settings.customSeedColor = preset.argb
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(Color(preset.argb)))
                            Text(preset.name, style = label(11.sp, if (selected) 650 else 500), color = if (selected) cs.onPrimaryContainer else cs.onSurface)
                        }
                    }
                }
            } else {
                Text(
                    if (src == ColorSource.MONET.key) {
                        "Automatically adapts to your system wallpaper palette (Material You / Monet)."
                    } else {
                        "Uses each OEM theme signature palette (HyperOS Gold, ColorOS Green, ROG/OOS Crimson)."
                    },
                    style = label(11.5.sp),
                    color = cs.onSurfaceVariant,
                )
            }
        }

        AdvancedAccordion("Advanced Color & Surface", "Sync app theme & surface material") {
            SettingRow("Apply Color to Pentas App") {
                Toggle(settings.applyColorToAppState.value, { settings.applyColorToApp = it })
            }
            Segmented(
                options = SurfaceMode.entries.map { it.label to it.key },
                selected = settings.surfaceModeState.value,
                onSelect = { settings.surfaceMode = it },
                height = 32.dp,
            )
        }
    }
}

// ── Tab 4: User-Friendly QS & Tools Studio ─────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QsStudioTab(settings: AppSettings, onMutate: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var toggles by remember {
        mutableStateOf(settings.quickToggleOrder.ifEmpty { TileRegistry.DEFAULT_TOGGLES })
    }
    var tools by remember {
        mutableStateOf(settings.tileOrder.ifEmpty { TileRegistry.DEFAULT_TOOLS })
    }
    var search by remember { mutableStateOf("") }

    fun save(nextToggles: List<String> = toggles, nextTools: List<String> = tools) {
        toggles = nextToggles.take(TileRegistry.TOGGLE_SLOTS)
        tools = nextTools
        settings.quickToggleOrder = toggles
        settings.tileOrder = tools
        onMutate()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 1-Tap Presets
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Quick Gamebar Presets", style = label(12.sp, 650), color = cs.onSurface)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Default" to (TileRegistry.DEFAULT_TOGGLES to TileRegistry.DEFAULT_TOOLS),
                    "FPS Pro" to (listOf("wifi", "dnd", "super_report", "fast_touch", "lock_gesture") to listOf("widgets", "stats_record", "kelir", "dolby", "screenshot", "hide_hud")),
                    "Chill" to (listOf("wifi", "bluetooth", "dnd", "night_light", "battery_saver") to listOf("stay_awake", "screenshot", "widgets", "dolby")),
                ).forEach { (name, pair) ->
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(cs.surfaceContainerHigh)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                save(pair.first, pair.second)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(name, style = label(11.sp, 600), color = cs.onSurface) }
                }
            }
        }

        // Bucket 1: Quick Toggles (Max 5)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Quick Toggles (Top Row)", style = label(12.sp, 650), color = cs.onSurface)
                Text("${toggles.size} / ${TileRegistry.TOGGLE_SLOTS}", style = num(11.sp, 650), color = cs.primary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                toggles.forEach { id ->
                    val meta = STUDIO_TILE_CATALOG.firstOrNull { it.id == id }
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(cs.primaryContainer)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                save(nextToggles = toggles - id)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (meta != null) Glyph(meta.icon, cs.onPrimaryContainer, 14.dp)
                        Text(meta?.label ?: id, style = label(11.sp, 600), color = cs.onPrimaryContainer)
                        Glyph(R.drawable.sym_close, cs.onPrimaryContainer.copy(alpha = 0.7f), 12.dp)
                    }
                }
            }
        }

        // Bucket 2: Gamebar Tools
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Gamebar Tools (Grid)", style = label(12.sp, 650), color = cs.onSurface)
                Text("${tools.size} items", style = num(11.sp, 600), color = cs.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tools.forEach { id ->
                    val meta = STUDIO_TILE_CATALOG.firstOrNull { it.id == id }
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(cs.surfaceContainerHigh)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                save(nextTools = tools - id)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (meta != null) Glyph(meta.icon, cs.onSurface, 14.dp)
                        Text(meta?.label ?: id, style = label(11.sp, 550), color = cs.onSurface)
                        Glyph(R.drawable.sym_close, cs.onSurfaceVariant, 12.dp)
                    }
                }
            }
        }

        // Advanced: Searchable Tile Pool with explicit + Toggle / + Tool buttons (collapsed default)
        AdvancedAccordion("Add & Search QS Tiles", "Search Pentas / System tiles and choose destination (+ Toggle / + Tool)") {
            Row(
                Modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(cs.surfaceContainerHigh).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 16.dp)
                Box(Modifier.weight(1f)) {
                    if (search.isEmpty()) Text("Search tiles (Wi-Fi, Dolby, Torch...)", style = label(12.sp), color = cs.onSurfaceVariant)
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        textStyle = label(12.sp).copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            val used = (toggles + tools).toSet()
            val available = STUDIO_TILE_CATALOG.filter {
                it.id !in used && (search.isBlank() || it.label.contains(search, ignoreCase = true))
            }
            available.forEach { t ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.surfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Glyph(t.icon, cs.onSurface, 16.dp)
                    Column(Modifier.weight(1f)) {
                        Text(t.label, style = label(12.sp, 600), color = cs.onSurface)
                        Text(t.category, style = label(10.sp), color = cs.onSurfaceVariant)
                    }
                    if (toggles.size < TileRegistry.TOGGLE_SLOTS) {
                        Text(
                            "+ Toggle",
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(cs.surfaceContainerHighest)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    save(nextToggles = toggles + t.id)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            style = label(10.sp, 650),
                            color = cs.onSurface,
                        )
                    }
                    Text(
                        "+ Tool",
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(cs.primaryContainer)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                save(nextTools = tools + t.id)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        style = label(10.sp, 650),
                        color = cs.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

// ── Mode 2: Game Library Vertical & Horizontal Studio ──────────────────────

@Composable
private fun LibraryStudioControls(
    settings: AppSettings,
    onSelectPreviewOrientation: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Portrait (Vertical) Layout Picker
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Portrait Game Library", style = label(12.5.sp, 650), color = cs.onSurface)
            Segmented(
                options = listOf(
                    "Hero + Grid" to "hero_grid",
                    "Compact" to "compact_list",
                    "3-Col" to "arcade_3col",
                    "Banner" to "full_banner",
                ),
                selected = settings.libraryPortraitStyleState.value,
                onSelect = {
                    settings.libraryPortraitStyle = it
                    settings.libraryCompact = (it == "compact_list")
                    onSelectPreviewOrientation(false)
                },
                height = 34.dp,
            )
        }

        // Landscape (Horizontal) Layout Picker
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Landscape Game Library", style = label(12.5.sp, 650), color = cs.onSurface)
            Segmented(
                options = listOf(
                    "Carousel" to "carousel",
                    "Console Dock" to "console_dock",
                    "Split Grid" to "split_grid",
                ),
                selected = settings.libraryLandscapeStyleState.value,
                onSelect = {
                    settings.libraryLandscapeStyle = it
                    onSelectPreviewOrientation(true)
                },
                height = 34.dp,
            )
        }

        // Advanced Library Options (Collapsed Default)
        AdvancedAccordion("Advanced Library", "Orientation lock, Hero Card, FPS/Thermal badges & backdrop blur") {
            Text("Library Orientation", style = label(11.sp, 600), color = cs.onSurfaceVariant)
            Segmented(
                options = listOf("Auto" to "auto", "Portrait" to "portrait", "Landscape" to "landscape"),
                selected = settings.libraryOrientationState.value,
                onSelect = { settings.libraryOrientation = it },
                height = 32.dp,
            )
            SettingRow("Show Hero Card (Portrait)") {
                Toggle(settings.libraryShowHeroState.value, { settings.libraryShowHero = it })
            }
            SettingRow("Show FPS & Thermal Badges") {
                Toggle(settings.libraryShowBadgesState.value, { settings.libraryShowBadges = it })
            }
            SettingRow("Backdrop Blur (Landscape)") {
                Toggle(settings.libraryBackdropBlurState.value, { settings.libraryBackdropBlur = it })
            }
        }
    }
}
