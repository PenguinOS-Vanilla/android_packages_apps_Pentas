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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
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
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.charging.ChargingProfileRepository
import org.yasvara.pentas.data.AppKind
import org.yasvara.pentas.data.AppLists
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.banner.GameBannerRepository
import org.yasvara.pentas.kelir.Kelir
import org.yasvara.pentas.thermal.PerfTuner
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Sym
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.theme.PentasTheme
import org.yasvara.pentas.ui.tuning.GameClocks
import org.yasvara.pentas.ui.tuning.GraphicsEditor
import org.yasvara.pentas.ui.tuning.KelirEditor
import org.yasvara.pentas.ui.tuning.LocalTunerPreview
import org.yasvara.pentas.ui.tuning.SoundEditor
import org.yasvara.pentas.ui.tuning.TouchEditor
import org.yasvara.pentas.ui.tuning.TunerPreviewCard
import org.yasvara.pentas.ui.tuning.TunerPreviewController
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.device.PlatformSupport
import android.net.Uri

/** One game's page: widescreen banner identity, launch, tuning, and safe reset to global defaults. */
class GameActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: return finish()
        setContent { PentasTheme { GameScreen(pkg, ::finish) } }
    }

    companion object {
        const val EXTRA_PACKAGE = "package_name"
        fun start(context: Context, pkg: String) =
            context.startActivity(Intent(context, GameActivity::class.java).putExtra(EXTRA_PACKAGE, pkg))
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface GameDeps {
    fun perApp(): PerAppSettingStore
    fun perf(): PerfTuner
    fun appLists(): AppLists
    fun charging(): ChargingProfileRepository
    fun kelir(): Kelir
    fun icons(): AppIconCache
    fun banners(): GameBannerRepository
    fun bitmaps(): BannerBitmapCache
    fun settings(): AppSettings
}

private enum class Part(val title: String) {
    GRAPHICS("Graphics"), KELIR("Kelir"), PERFORMANCE("Performance"), THERMAL("Thermal profile"), TOUCH("Touch"),
    SOUND("Sound"), CHARGING("Charging"),
}

@Composable
private fun GameScreen(pkg: String, finish: () -> Unit) {
    val ctx = LocalContext.current
    val deps = remember { EntryPointAccessors.fromApplication(ctx.applicationContext, GameDeps::class.java) }
    var part by remember { mutableStateOf<Part?>(null) }
    val preview = remember { TunerPreviewController() }
    LaunchedEffect(part) { preview.dismiss() }
    BackHandler(preview.active != null) { preview.dismiss() }
    BackHandler(part != null && preview.active == null) { part = null }
    CompositionLocalProvider(LocalTunerPreview provides preview) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(part, label = "part") { p ->
                if (p == null) Overview(pkg, deps, onOpen = { part = it }, finish = finish)
                else Screen(p.title, onBack = { part = null }) {
                    when (p) {
                        Part.GRAPHICS -> GraphicsEditor(pkg)
                        Part.KELIR -> KelirEditor(pkg, comfortable = true)
                        Part.PERFORMANCE -> GameClocks(pkg)
                        Part.THERMAL -> ThermalList(pkg, deps.perApp())
                        Part.TOUCH -> TouchEditor(pkg, pad = false)
                        Part.SOUND -> SoundEditor(pkg)
                        Part.CHARGING -> ChargingList(pkg, deps.charging())
                    }
                }
            }
            TunerPreviewCard(
                preview,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Overview(pkg: String, deps: GameDeps, onOpen: (Part) -> Unit, finish: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val pm = ctx.packageManager
    val haptics = LocalPentasHaptics.current
    var rev by remember { mutableIntStateOf(0) }

    val name = remember(pkg) { deps.icons().label(pkg) }
    val icon by produceState(deps.icons().peekIcon(pkg, 192), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) { deps.icons().icon(pkg, 192) }
    }
    val banner = rememberGameBanner(pkg, deps.banners(), deps.bitmaps(), deps.settings(), reqW = 960)
    val listed = remember(pkg, rev) { deps.appLists().kindOf(pkg) == AppKind.GAME }

    val perApp = deps.perApp()
    // The render scale is read back from GameManager, a binder call: keep it off the main thread.
    val scale by produceState<String?>(null, pkg, rev) {
        value = withContext(Dispatchers.IO) { runCatching { perApp.resolution(pkg) }.getOrDefault("1.0") }
    }
    val customJson = remember(rev) {
        Settings.System.getStringForUser(ctx.contentResolver, ThermalProfiles.KEY_CUSTOM_PROFILES, UserHandle.USER_CURRENT)
    }
    val thermalIdx = remember(pkg, rev) { ThermalProfiles.canonicalIndex(perApp.thermalProfile(pkg)) }
    val thermalLabel = remember(thermalIdx, customJson) {
        if (thermalIdx == ThermalProfiles.PROFILE_INHERIT) "Follow global"
        else ThermalProfiles.nameOf(thermalIdx, customJson)
    }
    val clockScopeLabel = remember(pkg, rev) {
        if (deps.perf().clockScope(pkg) == PerfTuner.ClockScope.GLOBAL) "Global clocks" else "Own clocks"
    }
    val resLabel = when (scale) {
        null -> "Checking…"
        "1.0" -> "Native"
        else -> "${scale}×"
    }

    Screen(name, onBack = finish) {
        // Widescreen 16:9 banner + identity card (connected flat M3E split)
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(28.dp, 28.dp, 6.dp, 6.dp)),
            ) {
                GameBannerArt(
                    banner = banner,
                    icon = icon,
                    modifier = Modifier.fillMaxSize(),
                    showFallbackEmblem = true,
                    emblemSize = 52.dp,
                )
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BannerStatusPill(thermalLabel)
                    BannerStatusPill(resLabel)
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp, 6.dp, 28.dp, 28.dp))
                    .background(cs.surfaceContainer)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(60.dp)
                            .clip(MaterialShapes.Cookie12Sided.toShape())
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        icon?.let { Image(it, null, Modifier.size(46.dp)) }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            pkg,
                            style = label(12.sp),
                            fontFamily = FontFamily.Monospace,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (listed) "Game · $clockScopeLabel" else "App · $clockScopeLabel",
                            style = label(13.sp, 600),
                            color = cs.primary,
                        )
                    }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceContainerHigh)
                            .clickable(role = Role.Button) {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                            .setData(Uri.fromParts("package", pkg, null)),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Sym.Info, "App info", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                        .clickable(role = Role.Button) {
                            haptics.play(HapticToken.SuccessCelebration)
                            pm.getLaunchIntentForPackage(pkg)?.let(ctx::startActivity)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Glyph(R.drawable.sym_play_arrow, cs.onPrimary, 20.dp)
                        Text("Play", style = label(16.sp, 650), color = cs.onPrimary, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        val kelirLabel = if (!PlatformSupport.framefx) null else remember(pkg, rev) {
            deps.kelir().slots(pkg).let { s ->
                s.running?.let { "Slot ${s.active + 1} · ${it.nodes.size} filters" } ?: "Off"
            }
        }
        val chargingLabel = remember(pkg, rev) {
            deps.charging().getAppProfileId(pkg)?.let { id -> deps.charging().getById(id)?.name } ?: "Follow global"
        }
        // Kelir runs in framefx; charging curves need the Yasvara thermal daemon.
        val rows = listOfNotNull(
            Triple(Part.GRAPHICS, Sym.AspectRatio, resLabel),
            if (PlatformSupport.framefx) Triple(Part.KELIR, Sym.Palette, kelirLabel) else null,
            Triple(Part.PERFORMANCE, Sym.Speed, clockScopeLabel),
            Triple(Part.THERMAL, Sym.Thermostat, thermalLabel),
            Triple(Part.TOUCH, Sym.TouchApp, null),
            Triple(Part.SOUND, Sym.GraphicEq, null),
            if (DeviceSupport.thermalDaemon) Triple(Part.CHARGING, Sym.BatteryChargingFull, chargingLabel) else null,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { i, (p, ic, v) -> NavRow(ic, p.title, v, i, rows.size) { onOpen(p) } }
        }

        // Safe reset (keeps game in library) + destructive remove separated clearly
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cs.surfaceContainerHigh)
                    .clickable(role = Role.Button) {
                        haptics.play(HapticToken.WarningAlert)
                        perApp.removeAllForPackage(pkg)
                        deps.perf().setClockScope(pkg, PerfTuner.ClockScope.GLOBAL)
                        deps.perf().saveProfileFor(pkg, PerfTuner.PerfProfile())
                        deps.charging().setAppProfileId(pkg, null)
                        deps.charging().applyActiveProfile(pkg)
                        rev++
                    }
                    .padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(R.drawable.sym_restart_alt, cs.onSurface, 18.dp)
                Text("Reset tuning to global defaults", style = label(14.sp, 600), color = cs.onSurface)
            }

            if (listed) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(cs.errorContainer)
                        .clickable(role = Role.Button) {
                            haptics.play(HapticToken.WarningAlert)
                            deps.appLists().setKind(pkg, AppKind.NONE)
                            perApp.removeAllForPackage(pkg)
                            finish()
                        }
                        .padding(horizontal = 18.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Glyph(R.drawable.sym_delete, cs.onErrorContainer, 18.dp)
                    Text("Remove from games", style = label(14.sp, 600), color = cs.onErrorContainer)
                }
            }
        }
    }
}

@Composable
private fun BannerStatusPill(text: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text,
        Modifier
            .clip(CircleShape)
            .background(cs.surfaceContainer.copy(alpha = 0.88f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = label(11.sp, 650),
        color = cs.onSurface,
        maxLines = 1,
    )
}

@Composable
private fun Choice(title: String, selected: Boolean, index: Int, count: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ListItem(
        title = title, shape = Kit.connected(index, count, 24.dp, 6.dp), selected = selected,
        modifier = Modifier.height(56.dp),
        trailing = if (selected) ({ Icon(Sym.Check, null, tint = cs.onSecondaryContainer) }) else null,
        onClick = onClick,
    )
}

@Composable
private fun ThermalList(pkg: String, perApp: PerAppSettingStore) {
    val ctx = LocalContext.current
    var current by remember { mutableIntStateOf(ThermalProfiles.canonicalIndex(perApp.thermalProfile(pkg))) }
    val options = remember {
        ThermalProfiles.options(
            Settings.System.getStringForUser(ctx.contentResolver, ThermalProfiles.KEY_CUSTOM_PROFILES, UserHandle.USER_CURRENT),
            firstName = "Follow global",
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, o ->
            Choice(o.name, o.index == current, i, options.size) { current = o.index; perApp.setThermalProfile(pkg, o.index) }
        }
    }
}

@Composable
private fun ChargingList(pkg: String, repo: ChargingProfileRepository) {
    val profiles = remember { repo.loadAll() }
    var current by remember { mutableStateOf(repo.getAppProfileId(pkg)) }
    val ids = listOf<String?>(null) + profiles.map { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ids.forEachIndexed { i, id ->
            Choice(profiles.firstOrNull { it.id == id }?.name ?: "Follow global", id == current, i, ids.size) {
                current = id
                repo.setAppProfileId(pkg, id)
                repo.applyActiveProfile(pkg)
            }
        }
    }
}
