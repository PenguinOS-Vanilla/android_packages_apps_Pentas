/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.charging.ChargingProfileListActivity
import org.yasvara.pentas.charging.ChargingProfiles
import org.yasvara.pentas.data.AppKind
import org.yasvara.pentas.data.AppLists
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.fpsstats.FpsStatsRepository
import org.yasvara.pentas.settings.fpsstats.FpsStatsActivity
import org.yasvara.pentas.thermal.ThermalNodes
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.thermal.custom.CustomProfileListActivity
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Sym
import org.yasvara.pentas.ui.settings.PentasCustomizationStudio
import org.yasvara.pentas.ui.theme.PentasTheme
import org.yasvara.pentas.utils.rememberAppIconCache
import kotlin.math.roundToInt
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.device.PlatformSupport
import org.yasvara.pentas.charging.ChargingCautionDialog
import org.yasvara.pentas.charging.ChargingCautions

/** Pentas settings: compact live session & global baseline banner, customization studio, library, performance, session rules. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface SettingsDeps {
    fun settings(): AppSettings
    fun appLists(): AppLists
    fun fpsStats(): FpsStatsRepository
}

class SettingsActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val deps = EntryPointAccessors.fromApplication(applicationContext, SettingsDeps::class.java)
        setContent {
            PentasTheme(settings = deps.settings()) {
                PentasSettingsScreen(deps = deps, revision = resumeTick.intValue, onBack = { finish() })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

// ── Data ────────────────────────────────────────────────────────────────────────────────

private data class Library(val games: List<String>, val labels: List<String>)

private data class Overview(
    val library: Library,
    val videoApps: Int,
    val sessions: Int,
    val lastFps: Float?,
    val thermal: String,
    val chargingProfile: String,
    val liveAppLabel: String?,
)

private fun loadOverview(context: Context, deps: SettingsDeps): Overview {
    val rows = deps.appLists().rows()
    val gameRows = rows.filter { it.kind == AppKind.GAME }
    val sessions = runCatching { deps.fpsStats().listSessions() }.getOrDefault(emptyList())
    val cr = context.contentResolver
    val thermal = ThermalProfiles.nameOf(
        ThermalProfiles.canonicalIndex(
            Settings.System.getIntForUser(cr, ThermalProfiles.KEY_THERMAL_PROFILE, 0, UserHandle.USER_CURRENT),
        ),
        Settings.System.getStringForUser(cr, ThermalProfiles.KEY_CUSTOM_PROFILES, UserHandle.USER_CURRENT),
    )
    val activeChgId = Settings.System.getStringForUser(
        cr, ChargingProfiles.KEY_GLOBAL_PROFILE, UserHandle.USER_CURRENT
    )?.takeIf { it.isNotEmpty() }
    val chargingProfile = if (activeChgId == null) {
        "Cool 90W"
    } else {
        runCatching {
            val arr = org.json.JSONArray(
                Settings.System.getStringForUser(cr, ChargingProfiles.KEY_CUSTOM_PROFILES, UserHandle.USER_CURRENT) ?: "[]"
            )
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .firstOrNull { it.optString("id") == activeChgId }
                ?.optString("name")?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "Custom"
    }
    val liveAppLabel = Settings.System.getString(cr, "pentas_session_live")
        ?.takeIf { it.isNotEmpty() }
        ?.let { pkg ->
            runCatching {
                context.packageManager.getApplicationLabel(
                    context.packageManager.getApplicationInfo(pkg, 0)
                ).toString()
            }.getOrNull()
        }
    return Overview(
        library = Library(gameRows.map { it.app.pkg }, gameRows.map { it.label }),
        videoApps = rows.count { it.kind == AppKind.VIDEO },
        sessions = sessions.size,
        lastFps = sessions.maxByOrNull { it.startTimeMs }?.fpsAvg,
        thermal = thermal,
        chargingProfile = chargingProfile,
        liveAppLabel = liveAppLabel,
    )
}

// ── Screen ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun PentasSettingsScreen(deps: SettingsDeps, revision: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val appSettings = deps.settings()
    val obs = appSettings.observable
    val overview by produceState<Overview?>(null, revision) {
        value = withContext(Dispatchers.IO) { loadOverview(context.applicationContext, deps) }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            top = top + 8.dp, bottom = bottom + 32.dp, start = 12.dp, end = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item {
            FilledTonalIconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Sym.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.height(12.dp))
            Hero(
                overview = overview,
                onOpenGlobal = { context.startActivity(Intent(context, GlobalActivity::class.java)) },
            )
        }

        item {
            val cs = MaterialTheme.colorScheme
            Spacer(Modifier.height(12.dp))
            BentoCard(Modifier.fillMaxWidth(), onClick = {
                context.startActivity(Intent(context, HelpActivity::class.java))
            }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Sym.Info, contentDescription = null, tint = cs.primary, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Help & guide", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                        Text("Learn how games, the sidebar, sessions and device features work.",
                            fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant)
                    }
                    Icon(Sym.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
                }
            }
        }

        item { SectionLabel("Customization Studio") }
        item { PentasCustomizationStudio(appSettings) }

        item { SectionLabel("Library") }
        item { LibraryCard(overview?.library) { context.startActivity(Intent(context, LibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)) } }

        item { SectionLabel("Apps") }
        item {
            Group {
                // Video apps get a sidebar only from system_server's PentasService.
                val video = PlatformSupport.pentasService
                LinkRow("Games", overview?.library?.games?.size?.let { countLabel(it) }, if (video) Position.FIRST else Position.SINGLE) {
                    AppListsActivity.start(context, AppKind.GAME)
                }
                if (video) LinkRow("Video apps", overview?.videoApps?.let { countLabel(it) }, Position.LAST) {
                    AppListsActivity.start(context, AppKind.VIDEO)
                }
            }
        }

        item { SectionLabel("Performance") }
        item {
            SessionsCard(overview) { context.startActivity(Intent(context, FpsStatsActivity::class.java)) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThermalCard(overview?.thermal, Modifier.weight(1f)) {
                    if (DeviceSupport.thermalDaemon) CustomProfileListActivity.start(context)
                    else context.startActivity(Intent(context, GlobalActivity::class.java))
                }
                if (DeviceSupport.thermalDaemon) {
                    ChargingCard(overview?.chargingProfile, revision, Modifier.weight(1f)) { ChargingProfileListActivity.start(context) }
                }
            }
        }

        item { SectionLabel("During a session") }
        item {
            Group {
                SegmentRow(
                    obs,
                    AppSettings.KEY_GAME_DND_MODE,
                    "0",
                    "Game DND",
                    listOf("0" to "Off", "1" to "No Banner", "2" to "Vibrate", "3" to "Silent"),
                    subtitle = "Session-only · auto-restores when game closes",
                    position = Position.FIRST,
                )
                SwitchRow(obs, AppSettings.KEY_DANMAKU, true, "Banner notifications",
                    "While Game DND is off, show new notifications as a slim banner instead of a heads-up")
                SegmentRow(obs, "pentas_calls_mode", "0", "Incoming calls",
                    listOf("0" to "Ring", "1" to "Answer", "2" to "Decline"))
                SwitchRow(obs, AppSettings.KEY_CALL_OVERLAY, true, "Call buttons",
                    "In Ring mode, show answer and decline beside the handle")
                SegmentRow(obs, "pentas_ringer_mode", "3", "Ringer",
                    listOf("0" to "Silent", "1" to "Vibrate", "2" to "Sound", "3" to "Keep"))
                SwitchRow(obs, AppSettings.KEY_LOCK_BOTTOM_GESTURE, false, "Lock home swipe",
                    "Blocks the swipe that reveals the navigation bar in full-screen games. Side back still works")
                SwitchRow(obs, AppSettings.KEY_NO_THREE_SCREENSHOT, true, "Block three-finger screenshot",
                    "Stops the gesture from firing mid-game")
                SwitchRow(obs, "pentas_stay_awake", false, "Keep screen on", null)
                SwitchRow(obs, "pentas_auto_brightness_disabled", true, "Lock brightness",
                    "Auto-brightness pauses in game", Position.LAST)
            }
        }

        item { SectionLabel("Game launch") }
        item {
            Group {
                SwitchRow(obs, AppSettings.KEY_MEMORY_MANAGEMENT, false, "Free memory",
                    "Close background apps when a game starts", Position.FIRST)
                SwitchRow(obs, AppSettings.KEY_CACHE_MANAGEMENT, false, "Clear large caches",
                    "Wipe the game's cache once it passes 100 MB", Position.LAST)
            }
        }

        item { SectionLabel("Banners") }
        item {
            Group {
                SwitchRow(obs, "pentas_banner_auto_fetch", true, "Game banners",
                    "From Play Store when a game is added", Position.SINGLE)
            }
        }
    }
}

// ── Compact Live Session & Global Baseline Hero (no duplicate mockup) ───────────────────

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Hero(overview: Overview?, onOpenGlobal: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val live = overview?.liveAppLabel
    val baselineSummary = if (overview != null) {
        "${overview.thermal} · ${overview.chargingProfile}"
    } else {
        "Clocks, thermal & charging defaults"
    }

    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(cs.surfaceContainer)
    ) {
        Box(
            Modifier.size(220.dp).offset(x = 200.dp, y = (-70).dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(cs.primaryContainer.copy(alpha = 0.50f))
        )
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Pentas",
                        fontSize = 34.sp,
                        lineHeight = 38.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface,
                    )
                    Text(
                        "Sidebars for games and apps",
                        fontSize = 13.5.sp,
                        color = cs.onSurfaceVariant,
                    )
                }
                Pill(
                    text = if (live != null) "Live · $live" else "Idle",
                    bg = if (live != null) cs.primary else cs.surfaceContainerHigh,
                    fg = if (live != null) cs.onPrimary else cs.onSurfaceVariant,
                )
            }

            // Direct Global Baseline shortcut bar inside Hero
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(cs.surfaceContainerHigh)
                    .clickable(role = Role.Button) {
                        haptics.play(HapticToken.TapLight)
                        onOpenGlobal()
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.sym_tune, cs.onPrimaryContainer, 18.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Global baseline", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                    Text(
                        baselineSummary,
                        fontSize = 12.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Sym.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color) {
    Box(
        Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(bg)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── Bento ───────────────────────────────────────────────────────────────────────────────

/** Card with the Yasvara press: corners 28 → 16 and a slight scale, sprung back on release. */
@Composable
private fun BentoCard(
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val radius by animateDpAsState(if (pressed) 16.dp else 28.dp,
        spring(dampingRatio = 0.6f, stiffness = 800f), label = "radius")
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f,
        spring(dampingRatio = 0.6f, stiffness = 800f), label = "scale")
    val haptics = LocalPentasHaptics.current
    Box(
        modifier.scale(scale).clip(RoundedCornerShape(radius)).background(container)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.play(HapticToken.TapLight)
                    onClick()
                },
            )
            .padding(20.dp)
    ) { content() }
}

@Composable
private fun CardLabel(text: String) =
    Text(text, fontSize = 12.sp, letterSpacing = 0.3.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun AsyncSquircleIcon(pkg: String, icons: AppIconCache) {
    val cs = MaterialTheme.colorScheme
    val bmp by produceState(icons.peekIcon(pkg, 120), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) { icons.icon(pkg, 120) }
    }
    if (bmp != null) {
        Image(bmp!!, null, Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)))
    } else {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHighest))
    }
}

@Composable
private fun LibraryCard(library: Library?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val icons = rememberAppIconCache()
    BentoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardLabel("Games")
                Text(library?.games?.size?.toString() ?: "–", fontSize = 44.sp, lineHeight = 48.sp,
                    fontWeight = FontWeight.Medium, color = cs.onSurface)
                if (library != null && library.labels.isNotEmpty()) {
                    Text(library.labels.joinToString(", "), fontSize = 13.sp,
                        color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            // One squircle per game (up to three), then the add tile.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val slots = (library?.games ?: emptyList()).take(3)
                listOf(0, 2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in row until row + 2) {
                            val pkg = slots.getOrNull(i)
                            when {
                                pkg != null -> AsyncSquircleIcon(pkg, icons)
                                i == slots.size -> Box(
                                    Modifier.size(40.dp).clip(RoundedCornerShape(14.dp))
                                        .border(2.dp, cs.outlineVariant, RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Sym.Add, "Add game", tint = cs.outline) }
                                else -> Spacer(Modifier.size(40.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionsCard(overview: Overview?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    BentoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column {
            CardLabel("Session history")
            Spacer(Modifier.height(6.dp))
            val count = overview?.sessions ?: 0
            if (count == 0) {
                Text("No sessions recorded yet", fontSize = 17.sp, color = cs.onSurface)
                Text("Frame rate, frame time and temperature are saved after each game.",
                    fontSize = 13.sp, color = cs.onSurfaceVariant, lineHeight = 18.sp)
                Spacer(Modifier.height(14.dp))
                val line = cs.outlineVariant
                Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                    drawLine(line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 18f)))
                }
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(count.toString(), fontSize = 44.sp, lineHeight = 48.sp,
                        fontWeight = FontWeight.Medium, color = cs.onSurface)
                    Spacer(Modifier.width(8.dp))
                    Text(if (count == 1) "session" else "sessions", fontSize = 15.sp,
                        color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                }
                overview?.lastFps?.let {
                    Text("Last game averaged ${it.roundToInt()} fps", fontSize = 13.sp,
                        color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ThermalCard(name: String?, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    BentoCard(modifier.height(196.dp), onClick = onClick) {
        Column(Modifier.fillMaxSize()) {
            CardLabel("Thermal")
            Spacer(Modifier.height(6.dp))
            Text(name ?: "–", fontSize = 17.sp, color = cs.onSurface, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            val curve = cs.primary
            val axis = cs.outlineVariant
            Canvas(Modifier.fillMaxWidth().height(64.dp)) {
                val w = size.width
                val h = size.height
                drawLine(axis, Offset(0f, h - 2), Offset(w, h - 2), 2.dp.toPx())
                val p = Path().apply {
                    moveTo(4f, h * 0.2f)
                    lineTo(w * 0.45f, h * 0.2f)
                    cubicTo(w * 0.62f, h * 0.2f, w * 0.66f, h * 0.62f, w * 0.78f, h * 0.7f)
                    cubicTo(w * 0.86f, h * 0.76f, w * 0.92f, h * 0.78f, w - 4f, h * 0.78f)
                }
                drawPath(p, curve, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(curve, 5.dp.toPx(), Offset(w * 0.45f, h * 0.2f))
            }
        }
    }
}

private val BYPASS_MODES = listOf(
    ThermalNodes.BYPASS_MODE_OFF to "Off",
    ThermalNodes.BYPASS_MODE_AUTO to "Games",
    ThermalNodes.BYPASS_MODE_GAMES_VIDEO to "Video",
    ThermalNodes.BYPASS_MODE_FORCE to "Always",
)

@Composable
private fun ChargingCard(
    profileName: String?,
    revision: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val cr = LocalContext.current.contentResolver
    val haptics = LocalPentasHaptics.current
    var bypassMode by remember(revision) {
        mutableIntStateOf(
            Settings.System.getIntForUser(
                cr, ThermalProfiles.KEY_BYPASS_CHARGING, ThermalNodes.BYPASS_MODE_OFF,
                UserHandle.USER_CURRENT,
            )
        )
    }
    // Bypass needs a writable kernel node; the Video mode needs PentasService's video sessions.
    val supportsBypass = DeviceSupport.bypassCharging
    val modes = BYPASS_MODES.filter { (mode, _) ->
        mode != ThermalNodes.BYPASS_MODE_GAMES_VIDEO || PlatformSupport.pentasService
    }
    val bypass = supportsBypass && bypassMode != ThermalNodes.BYPASS_MODE_OFF
    var pendingBypass by remember { mutableStateOf<Int?>(null) }
    pendingBypass?.let { next ->
        ChargingCautionDialog(
            title = ChargingCautions.BYPASS_TITLE,
            text = ChargingCautions.BYPASS_TEXT,
            onConfirm = {
                pendingBypass = null
                bypassMode = next
                Settings.System.putIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, next, UserHandle.USER_CURRENT)
            },
            onDismiss = { pendingBypass = null },
        )
    }
    val bypassLabel = when (if (supportsBypass) bypassMode else ThermalNodes.BYPASS_MODE_OFF) {
        ThermalNodes.BYPASS_MODE_FORCE -> "Bypass: Always"
        ThermalNodes.BYPASS_MODE_AUTO -> "Bypass: Games"
        ThermalNodes.BYPASS_MODE_GAMES_VIDEO -> "Bypass: Games + video"
        else -> "Bypass off"
    }
    BentoCard(modifier.height(196.dp), onClick = onClick) {
        Column(Modifier.fillMaxSize()) {
            CardLabel("Charging")
            Spacer(Modifier.height(6.dp))
            Text(profileName ?: "Cool 90W", fontSize = 17.sp, color = cs.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(bypassLabel, fontSize = 12.sp,
                color = if (bypass) cs.primary else cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))

            // Charger → SoC diagram
            val active = cs.primary
            val idle = cs.outlineVariant
            Canvas(Modifier.fillMaxWidth().height(34.dp)) {
                val h = size.height
                val w = size.width
                drawLine(active, Offset(0f, h / 2), Offset(w * 0.28f, h / 2), 3.5.dp.toPx(), StrokeCap.Round)
                drawRoundRect(
                    active,
                    Offset(w * 0.28f, h * 0.18f),
                    Size(w * 0.30f, h * 0.64f),
                    CornerRadius(7.dp.toPx()),
                    style = Stroke(2.5.dp.toPx()),
                )
                drawLine(
                    if (bypass) idle else active,
                    Offset(w * 0.58f, h / 2),
                    Offset(w * 0.84f, h / 2),
                    3.5.dp.toPx(),
                    StrokeCap.Round,
                    pathEffect = if (bypass) PathEffect.dashPathEffect(floatArrayOf(2f, 12f)) else null,
                )
                drawRoundRect(
                    if (bypass) idle else active,
                    Offset(w * 0.86f, h * 0.22f),
                    Size(w * 0.12f, h * 0.56f),
                    CornerRadius(4.dp.toPx()),
                )
            }
            Spacer(Modifier.height(8.dp))

            // Smart Bypass quick-selector pills (fully synced with GlobalActivity)
            if (supportsBypass) Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                modes.forEach { (mode, shortLabel) ->
                    val selected = bypassMode == mode
                    Box(
                        Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) cs.primary else cs.surfaceContainerHighest)
                            .clickable(role = Role.RadioButton) {
                                haptics.play(HapticToken.ChipSelect)
                                if (ChargingCautions.turnsBypassOn(bypassMode, mode)) {
                                    pendingBypass = mode
                                } else {
                                    bypassMode = mode
                                    Settings.System.putIntForUser(
                                        cr, ThermalProfiles.KEY_BYPASS_CHARGING, mode, UserHandle.USER_CURRENT
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            shortLabel,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

// ── Connected lists ─────────────────────────────────────────────────────────────────────

private enum class Position { FIRST, MIDDLE, LAST, SINGLE }

private fun Position.shape() = when (this) {
    Position.FIRST -> RoundedCornerShape(24.dp, 24.dp, 6.dp, 6.dp)
    Position.SINGLE -> RoundedCornerShape(24.dp)
    Position.LAST -> RoundedCornerShape(6.dp, 6.dp, 24.dp, 24.dp)
    Position.MIDDLE -> RoundedCornerShape(6.dp)
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 28.dp, bottom = 10.dp))

@Composable
private fun Group(content: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }

@Composable
private fun RowShell(
    position: Position,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val base = Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(position.shape())
        .background(MaterialTheme.colorScheme.surfaceContainer)
    val haptics = LocalPentasHaptics.current
    Box(
        (if (onClick != null) base.clickable {
            haptics.play(HapticToken.TapLight)
            onClick()
        } else base)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) { content() }
}

@Composable
private fun Titles(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) {
            Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun countLabel(n: Int) = if (n == 1) "1 app" else "$n apps"

@Composable
private fun LinkRow(title: String, subtitle: String?, position: Position, onClick: () -> Unit) {
    RowShell(position, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Titles(title, subtitle, Modifier.weight(1f))
            Icon(Sym.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(
    obs: org.yasvara.pentas.utils.ObservablePreferences,
    key: String,
    default: Boolean,
    title: String,
    subtitle: String?,
    position: Position = Position.MIDDLE,
) {
    val checked by remember { obs.booleanState(key, default) }
    RowShell(position, onClick = { obs.setBoolean(key, default, !checked) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val haptics = LocalPentasHaptics.current
            Titles(title, subtitle, Modifier.weight(1f))
            Spacer(Modifier.width(16.dp))
            Switch(checked = checked, onCheckedChange = {
                haptics.play(if (it) HapticToken.SwitchOn else HapticToken.SwitchOff)
                obs.setBoolean(key, default, it)
            })
        }
    }
}

@Composable
private fun SegmentRow(
    obs: org.yasvara.pentas.utils.ObservablePreferences,
    key: String,
    default: String,
    title: String,
    options: List<Pair<String, String>>,
    subtitle: String? = null,
    position: Position = Position.MIDDLE,
) {
    val value by remember { obs.stringState(key, default) }
    val cs = MaterialTheme.colorScheme
    RowShell(position) {
        Column {
            Titles(title, subtitle)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEachIndexed { i, (v, label) ->
                    val selected = v == value
                    val outer = 20.dp
                    val inner by animateDpAsState(if (selected) 20.dp else 6.dp,
                        spring(dampingRatio = 0.6f, stiffness = 800f), label = "seg")
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) outer else inner,
                        bottomStart = if (i == 0) outer else inner,
                        topEnd = if (i == options.lastIndex) outer else inner,
                        bottomEnd = if (i == options.lastIndex) outer else inner,
                    )
                    Box(
                        Modifier.weight(1f).height(40.dp).clip(shape)
                            .background(if (selected) cs.primary else cs.surfaceContainerHighest)
                            .let { mod ->
                                val haptics = LocalPentasHaptics.current
                                mod.clickable(role = Role.RadioButton) {
                                    haptics.play(HapticToken.ChipSelect)
                                    obs.setString(key, default, v)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            color = if (selected) cs.onPrimary else cs.onSurface, maxLines = 1)
                    }
                }
            }
        }
    }
}
