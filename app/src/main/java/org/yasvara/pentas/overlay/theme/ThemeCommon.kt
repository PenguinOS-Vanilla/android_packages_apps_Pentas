/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.app.GameActivity
import org.yasvara.pentas.data.model.AppRef
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Overlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.dock.openInWindow
import org.yasvara.pentas.overlay.dock.screenBoundsOf
import org.yasvara.pentas.overlay.tiles.TileAction
import org.yasvara.pentas.overlay.tiles.tilePainter
import org.yasvara.pentas.thermal.KernelNodeIO
import org.yasvara.pentas.thermal.ThermalNodes
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.theme.ColorSource
import kotlin.math.abs
import kotlin.math.roundToInt
import org.yasvara.pentas.device.DeviceSupport

/** Formats battery wattage to 1 decimal place, clamping negative zero (e.g. -0.04f -> "0.0"). */
fun formatWatts(powerW: Float): String {
    val clamped = if (!powerW.isFinite() || abs(powerW) < 0.05f) 0f else powerW
    return String.format("%.1f", clamped)
}

/** Opens Pentas per-game settings activity from any theme header. */
fun openGameSettings(o: Overlay, context: Context) {
    context.startActivity(
        Intent(context, GameActivity::class.java)
            .putExtra(GameActivity.EXTRA_PACKAGE, o.pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Resolves either the theme's signature color or active M3 primary depending on ColorSource. */
@Composable
fun themeAccent(signature: Color): Color {
    val o = LocalOverlay.current
    val src by o.settings.colorSourceState
    return if (ColorSource.fromKey(src) == ColorSource.SIGNATURE) signature else MaterialTheme.colorScheme.primary
}

/** Panel alpha configured by the user (0.65f..1f). */
@Composable
fun themePanelAlpha(): Float = LocalOverlay.current.settings.panelAlphaState.value / 100f

/** Applies a 3-tier OEM performance mode (0 = Saver, 1 = Balanced/Auto, 2 = Performance/Pro/Wild/Monster). */
fun applyTierThermal(o: Overlay, tier: Int) {
    val pkg = o.pkg ?: return
    val profileIdx = when (tier) {
        0 -> ThermalProfiles.PROFILE_BATTERY_SAVER
        2 -> ThermalProfiles.PROFILE_PERFORMANCE
        else -> ThermalProfiles.PROFILE_AUTO
    }
    o.state.profile.intValue = profileIdx
    o.perApp.setThermalProfile(pkg, profileIdx)
}

fun currentThermalTier(profileIdx: Int): Int = when (profileIdx) {
    ThermalProfiles.PROFILE_BATTERY_SAVER -> 0
    ThermalProfiles.PROFILE_PERFORMANCE -> 2
    else -> 1
}

/** Applies ASUS ROG 4-mode system profile (0 = X-Mode, 1 = Dynamic, 2 = Ultra Durable, 3 = Advanced/Heavy Gaming). */
fun applyRogThermal(o: Overlay, rogMode: Int) {
    val pkg = o.pkg ?: return
    val profileIdx = when (rogMode) {
        0 -> ThermalProfiles.PROFILE_PERFORMANCE
        2 -> ThermalProfiles.PROFILE_BATTERY_SAVER
        3 -> 4 // Heavy Gaming / Advanced custom headroom
        else -> ThermalProfiles.PROFILE_AUTO
    }
    o.state.profile.intValue = profileIdx
    o.perApp.setThermalProfile(pkg, profileIdx)
}

fun currentRogMode(profileIdx: Int): Int = when {
    profileIdx == ThermalProfiles.PROFILE_PERFORMANCE -> 0
    profileIdx == ThermalProfiles.PROFILE_BATTERY_SAVER -> 2
    profileIdx == 4 || profileIdx >= ThermalProfiles.CUSTOM_PROFILE_BASE -> 3
    else -> 1
}

/** Live media volume (0f..1f) + setter backed by AudioManager.STREAM_MUSIC. */
@Composable
fun rememberMediaVolume(): Pair<Float, (Float) -> Unit> {
    val ctx = LocalContext.current
    val am = remember(ctx) { ctx.getSystemService(AudioManager::class.java) }
    val maxVol = remember(am) { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var fraction by remember {
        mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol)
    }
    LaunchedEffect(Unit) {
        while (true) {
            fraction = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
            delay(800L)
        }
    }
    val setter: (Float) -> Unit = remember(am, maxVol) {
        { f ->
            val clamped = f.coerceIn(0f, 1f)
            fraction = clamped
            val target = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
        }
    }
    return fraction to setter
}

/** Live bypass charging toggle state & setter backed by Settings.System + kernel node check. */
@Composable
fun rememberBypassCharging(): Triple<Boolean, Boolean, () -> Unit> {
    val ctx = LocalContext.current
    val cr = ctx.contentResolver
    val available = DeviceSupport.bypassCharging
    var mode by remember {
        mutableIntStateOf(
            Settings.System.getIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, 0, UserHandle.USER_CURRENT),
        )
    }
    LaunchedEffect(available) {
        if (!available) return@LaunchedEffect
        while (true) {
            mode = withContext(Dispatchers.IO) {
                Settings.System.getIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, 0, UserHandle.USER_CURRENT)
            }
            delay(1500L)
        }
    }
    val enabled = mode != ThermalNodes.BYPASS_MODE_OFF
    val toggle: () -> Unit = {
        if (available) {
            val next = if (enabled) ThermalNodes.BYPASS_MODE_OFF else ThermalNodes.BYPASS_MODE_FORCE
            mode = next
            Settings.System.putIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, next, UserHandle.USER_CURRENT)
        }
    }
    return Triple(available, enabled, toggle)
}

/** Formats active game session duration for OEM telemetry headers (e.g. "24" to "m" or "1.4" to "h"). */
@Composable
fun rememberSessionDuration(startElapsedMs: Long): Pair<String, String> {
    var elapsedSec by remember(startElapsedMs) {
        mutableLongStateOf(
            if (startElapsedMs > 0L) ((SystemClock.elapsedRealtime() - startElapsedMs) / 1000L).coerceAtLeast(0L) else 0L,
        )
    }
    LaunchedEffect(startElapsedMs) {
        if (startElapsedMs <= 0L) return@LaunchedEffect
        while (true) {
            elapsedSec = ((SystemClock.elapsedRealtime() - startElapsedMs) / 1000L).coerceAtLeast(0L)
            delay(5_000L)
        }
    }
    val mins = elapsedSec / 60L
    return if (mins >= 60L) {
        String.format("%.1f", mins / 60f) to "h"
    } else {
        mins.coerceAtLeast(1L).toString() to "m"
    }
}

/** Kills background cached processes (excluding active game and Pentas) and returns freed MB estimate. */
fun clearBackgroundMemory(context: Context, keepPkg: String?): Int {
    val am = context.getSystemService(ActivityManager::class.java) ?: return 0
    val before = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
    val procs = runCatching { am.runningAppProcesses }.getOrNull().orEmpty()
    for (p in procs) {
        if (p.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) {
            for (pkg in p.pkgList) {
                if (pkg != context.packageName && pkg != keepPkg) {
                    runCatching { am.killBackgroundProcesses(pkg) }
                }
            }
        }
    }
    val after = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
    return ((after - before).coerceAtLeast(0L) / (1024L * 1024L)).toInt()
}

/** OEM-standard network RTT latency color coding. */
fun rttColor(rttMs: Int, good: Color = Color(0xFF47C666), mid: Color = Color(0xFFF6C100), bad: Color = Color(0xFFEF526C)): Color =
    when {
        rttMs <= 0 -> Color(0xFF808080)
        rttMs < 60 -> good
        rttMs < 120 -> mid
        else -> bad
    }

/** Reusable floating-app dock rail used by HyperOS (detached), OPlus (nav capsule), and Vivo (edge dock). */
@Composable
fun FloatingAppDockColumn(
    close: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 32.dp,
    cornerRadius: Dp = 10.dp,
    itemSpacing: Dp = 8.dp,
    showLabels: Boolean = false,
    specularRing: Boolean = false,
    showAllAppsButton: Boolean = true,
    allAppsBg: Color = Color.White.copy(alpha = 0.14f),
    allAppsIconTint: Color = Color.White,
    allAppsIconRes: Int = R.drawable.sym_widgets,
    allAppsCircle: Boolean = false,
    maxApps: Int = 10,
) {
    val o = LocalOverlay.current
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val mode = o.session.mode
    var apps by remember { mutableStateOf(emptyList<AppRef>()) }
    LaunchedEffect(mode, o.pkg) { apps = o.shortcuts.load(mode, o.pkg, maxApps) }

    Column(
        modifier = modifier.fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
            apps.forEach { app ->
                val bmp = remember(app.packageName) { app.icon?.toBitmap(96, 96)?.asImageBitmap() }
                var iconBounds by remember(app.packageName) { mutableStateOf<android.graphics.Rect?>(null) }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        openInWindow(view.context, app.packageName, iconBounds)
                        close()
                    },
                ) {
                    Box(
                        Modifier
                            .size(iconSize)
                            .onGloballyPositioned { iconBounds = screenBoundsOf(view, it) }
                            .clip(shape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .then(
                                if (specularRing) Modifier.border(0.75.dp, Color(0x24FFFFFF), shape) else Modifier,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        bmp?.let { Image(it, app.label, Modifier.size(iconSize)) }
                    }
                    if (showLabels) {
                        Text(
                            app.label,
                            style = label(8.5.sp, 400),
                            color = Color(0x99FFFFFF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
            }
        }
        if (showAllAppsButton) {
            val btnShape = remember(allAppsCircle, cornerRadius) {
                if (allAppsCircle) CircleShape else RoundedCornerShape(cornerRadius)
            }
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .size(if (allAppsCircle) 32.dp else iconSize)
                    .clip(btnShape)
                    .background(allAppsBg)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        o.state.appsPin.value = false
                        o.state.open(Page.APPS)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Glyph(allAppsIconRes, allAppsIconTint, if (allAppsCircle) 15.dp else (iconSize * 0.48f), "All apps")
            }
        }
    }
}

/** Collects combined user toggles + tools for OEM themes that display a unified grid. */
@Composable
fun unifiedOverlayTiles(): List<TileAction> {
    val o = LocalOverlay.current
    return remember(o.tiles.toggles.size, o.tiles.tools.size) {
        (o.tiles.toggles + o.tiles.tools).distinctBy { it.id }
    }
}

@Composable
fun ThemeTileIcon(tile: TileAction, tint: Color, size: Dp = 18.dp) {
    Icon(tilePainter(tile), tile.label, Modifier.size(size), tint = tint)
}

/** Compact quick-theme + tuner + settings action icons shared across OEM theme headers. */
@Composable
fun ThemeHeaderActions(
    iconTint: Color,
    chipBg: Color,
    chipRadius: Dp = 12.dp,
    onClose: (() -> Unit)? = null,
) {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val showQuickTheme by o.settings.quickThemeSwitcherState

    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showQuickTheme) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(chipRadius))
                    .background(chipBg)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        o.state.themePickerOpen.value = !o.state.themePickerOpen.value
                    },
                contentAlignment = Alignment.Center,
            ) { Glyph(R.drawable.sym_palette, iconTint, 14.dp, "Switch theme") }
        }
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(chipRadius))
                .background(chipBg)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    o.state.tuner(o.state.tunerTab.value)
                },
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.sym_tune, iconTint, 14.dp, "Tuner") }
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(chipRadius))
                .background(chipBg)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    openGameSettings(o, ctx)
                },
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.sym_settings, iconTint, 14.dp, "Settings") }
        if (onClose != null) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(chipRadius))
                    .background(chipBg)
                    .clickable { onClose() },
                contentAlignment = Alignment.Center,
            ) { Glyph(R.drawable.sym_close, iconTint, 14.dp, "Close") }
        }
    }
}
