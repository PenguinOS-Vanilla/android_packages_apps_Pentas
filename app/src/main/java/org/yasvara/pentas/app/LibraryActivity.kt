/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.data.AppKind
import org.yasvara.pentas.data.AppLists
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.banner.GameBannerRepository
import org.yasvara.pentas.data.fpsstats.FpsStatsRepository
import org.yasvara.pentas.data.model.AppRef
import org.yasvara.pentas.data.repo.InstalledAppsRepository
import org.yasvara.pentas.session.SessionService
import org.yasvara.pentas.settings.fpsstats.FpsStatsActivity
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.ui.kit.FloatingPillBar
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.SplitActionButton
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.theme.PentasTheme
import java.util.Locale

/** The launcher entry: adaptive M3 Expressive game library with in-place orientation morphing & universal 16:9 banners. */
class LibraryActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { PentasTheme { Library(resumeRevision = resumeTick.intValue) } }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LibraryDeps {
    fun appLists(): AppLists
    fun settings(): AppSettings
    fun apps(): InstalledAppsRepository
    fun banners(): GameBannerRepository
    fun bitmaps(): BannerBitmapCache
    fun icons(): AppIconCache
    fun perApp(): PerAppSettingStore
    fun fpsStats(): FpsStatsRepository
}

private data class GameEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val isLive: Boolean,
    val thermalLabel: String,
    val resolutionLabel: String,
    val fpsAvg: Float?,
)

private val LANDSCAPE_STYLES = listOf(
    "carousel" to "Carousel",
    "console_dock" to "Console Dock",
    "split_grid" to "Split Grid",
)

private fun loadGames(ctx: Context, deps: LibraryDeps): List<GameEntry> {
    val pm = ctx.packageManager
    val perApp = deps.perApp()
    val icons = deps.icons()
    val livePkg = Settings.System.getString(ctx.contentResolver, SessionService.KEY_SESSION_LIVE).orEmpty()
    val customJson = Settings.System.getStringForUser(
        ctx.contentResolver, ThermalProfiles.KEY_CUSTOM_PROFILES, UserHandle.USER_CURRENT,
    )
    val latestFps = HashMap<String, Float>()
    for (session in deps.fpsStats().listSessions()) {
        if (session.fpsAvg > 0f && session.packageName !in latestFps) {
            latestFps[session.packageName] = session.fpsAvg
        }
    }

    return deps.appLists().games()
        .mapNotNull { pkg ->
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val name = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(pkg)
            val thermalIdx = ThermalProfiles.canonicalIndex(perApp.thermalProfile(pkg))
            val thermal = if (thermalIdx == ThermalProfiles.PROFILE_INHERIT) "Global" else ThermalProfiles.nameOf(thermalIdx, customJson)
            val scale = perApp.resolution(pkg)
            val res = if (scale == "1.0") "Native 1.0×" else "${scale}×"
            GameEntry(
                packageName = pkg,
                label = name,
                icon = icons.icon(pkg, 128),
                isLive = pkg == livePkg,
                thermalLabel = thermal,
                resolutionLabel = res,
                fpsAvg = latestFps[pkg],
            )
        }
        .sortedWith(compareByDescending<GameEntry> { it.isLive }.thenBy { it.label.lowercase() })
}

@Composable
private fun rememberBanner(pkg: String, deps: LibraryDeps, reqW: Int): ImageBitmap? =
    rememberGameBanner(pkg, deps.banners(), deps.bitmaps(), deps.settings(), reqW)

private fun launchGame(ctx: Context, pkg: String) {
    ctx.packageManager.getLaunchIntentForPackage(pkg)?.let(ctx::startActivity)
}

@Composable
private fun Library(resumeRevision: Int) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val deps = remember { EntryPointAccessors.fromApplication(ctx.applicationContext, LibraryDeps::class.java) }
    var rev by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedPkg by rememberSaveable { mutableStateOf<String?>(null) }

    var compact by remember { deps.settings().libraryCompactState }
    val orientationPref by remember { deps.settings().libraryOrientationState }
    val portraitStyle by remember { deps.settings().libraryPortraitStyleState }
    val showHeroPref by remember { deps.settings().libraryShowHeroState }

    // Synchronize Activity requestedOrientation with the user's orientation preference
    LaunchedEffect(orientationPref, activity) {
        activity?.requestedOrientation = when (orientationPref) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val games by produceState(emptyList<GameEntry>(), rev, resumeRevision) {
        value = withContext(Dispatchers.IO) { loadGames(ctx, deps) }
    }

    // Pre-warm top banner bitmaps in RAM for zero-jank rotation morphs
    LaunchedEffect(games) {
        if (games.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                games.take(6).forEach { g ->
                    deps.banners().getCached(g.packageName)?.localPath?.let { path ->
                        deps.bitmaps().getImageBitmap(path, 720)
                    }
                }
            }
        }
    }

    val filtered = remember(games, query) {
        val q = query.trim()
        if (q.isEmpty()) games else games.filter { it.label.contains(q, ignoreCase = true) }
    }

    BackHandler(searching) {
        searching = false
        query = ""
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val isLandscape = when (orientationPref) {
            "landscape" -> true
            "portrait" -> false
            else -> maxWidth > maxHeight
        }

        AnimatedContent(
            targetState = isLandscape,
            transitionSpec = {
                (fadeIn(Kit.default()) + scaleIn(Kit.default(), initialScale = 0.96f))
                    .togetherWith(fadeOut(Kit.fast()) + scaleOut(Kit.fast(), targetScale = 1.03f))
            },
            label = "library_orientation_morph",
        ) { landscape ->
            if (landscape) {
                LandscapeLibrary(
                    games = filtered,
                    deps = deps,
                    selectedPkg = selectedPkg,
                    onSelectPkg = { selectedPkg = it },
                    onSwitchOrientation = { deps.settings().libraryOrientation = "portrait" },
                    searching = searching,
                    query = query,
                    onQueryChange = { query = it },
                    onToggleSearch = {
                        searching = !searching
                        if (!searching) query = ""
                    },
                    onAdd = { adding = true },
                )
            } else {
                PortraitLibrary(
                    games = filtered,
                    deps = deps,
                    compact = compact || portraitStyle == "compact_list",
                    columns = when (portraitStyle) {
                        "compact_list", "full_banner" -> 1
                        "arcade_3col" -> 3
                        else -> if (compact) 1 else 2
                    },
                    showHeroPref = showHeroPref && portraitStyle == "hero_grid",
                    onSelectPkg = { selectedPkg = it },
                    onSwitchOrientation = { deps.settings().libraryOrientation = "landscape" },
                    onToggleCompact = {
                        val next = !compact
                        compact = next
                        deps.settings().libraryCompact = next
                        deps.settings().libraryPortraitStyle = if (next) "compact_list" else "hero_grid"
                    },
                    searching = searching,
                    query = query,
                    onQueryChange = { query = it },
                    onToggleSearch = {
                        searching = !searching
                        if (!searching) query = ""
                    },
                    onAdd = { adding = true },
                )
            }
        }
    }

    if (adding) {
        AddGameSheet(
            deps = deps,
            existing = games.mapTo(HashSet()) { it.packageName },
            onDone = { adding = false; rev++ },
        )
    }
}

@Composable
private fun PortraitLibrary(
    games: List<GameEntry>,
    deps: LibraryDeps,
    compact: Boolean,
    columns: Int = if (compact) 1 else 2,
    showHeroPref: Boolean = true,
    onSelectPkg: (String) -> Unit,
    onSwitchOrientation: () -> Unit,
    onToggleCompact: () -> Unit,
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onAdd: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val showHero = showHeroPref && !searching && games.isNotEmpty()
    val hero = if (showHero) games.first() else null
    val listGames = if (showHero) games.drop(1) else games

    Box(Modifier.fillMaxSize().background(cs.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimatedContent(searching, Modifier.weight(1f), label = "portrait_header") { isSearch ->
                    if (isSearch) {
                        SearchPill(query, onQueryChange, Modifier.fillMaxWidth())
                    } else {
                        Text(
                            "Pentas",
                            style = label(28.sp, 650),
                            color = cs.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                RoundButton(
                    icon = R.drawable.sym_rotate_right,
                    desc = "Landscape view",
                    onClick = onSwitchOrientation,
                    size = 38.dp,
                )
                RoundButton(
                    icon = if (compact) R.drawable.sym_view_carousel else R.drawable.sym_view_list,
                    desc = if (compact) "Grid view" else "Compact list",
                    onClick = onToggleCompact,
                    size = 38.dp,
                )
                RoundButton(
                    icon = if (searching) R.drawable.sym_close else R.drawable.sym_search,
                    desc = if (searching) "Close search" else "Search games",
                    onClick = onToggleSearch,
                    size = 38.dp,
                    active = searching,
                )
            }

            if (games.isEmpty()) {
                EmptyLibraryState(searching, Modifier.fillMaxSize().padding(bottom = 84.dp))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = if (searching) 24.dp else 104.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 10.dp),
                ) {
                    hero?.let { h ->
                        item(key = "hero_${h.packageName}", span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.padding(bottom = 4.dp)) {
                                PortraitHeroCard(h, deps, onSelect = { onSelectPkg(h.packageName) })
                            }
                        }
                    }
                    itemsIndexed(listGames, key = { _, g -> g.packageName }) { index, game ->
                        if (compact) {
                            CompactGameRow(
                                game = game,
                                deps = deps,
                                index = index,
                                count = listGames.size,
                                onPlay = { onSelectPkg(game.packageName); launchGame(ctx, game.packageName) },
                                onTune = { onSelectPkg(game.packageName); GameActivity.start(ctx, game.packageName) },
                            )
                        } else {
                            SplitTileGameCard(game, deps, onSelect = { onSelectPkg(game.packageName) })
                        }
                    }
                }
            }
        }

        if (!searching) {
            FloatingPillBar(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
                vertical = false,
            ) {
                RoundButton(R.drawable.sym_monitoring, "Sessions", { ctx.startActivity(Intent(ctx, FpsStatsActivity::class.java)) }, size = 40.dp)
                RoundButton(R.drawable.sym_tune, "Global baseline", { ctx.startActivity(Intent(ctx, GlobalActivity::class.java)) }, size = 40.dp)
                RoundButton(R.drawable.sym_settings, "Settings", { ctx.startActivity(Intent(ctx, SettingsActivity::class.java)) }, size = 40.dp)
                RoundButton(R.drawable.sym_add, "Add game", onAdd, size = 40.dp, active = true)
            }
        }
    }
}

@Composable
private fun PortraitHeroCard(game: GameEntry, deps: LibraryDeps, onSelect: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val banner = rememberBanner(game.packageName, deps, reqW = 960)
    val meta = buildString {
        append(game.thermalLabel)
        game.fpsAvg?.let { append(String.format(Locale.US, " · %.1f FPS", it)) }
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(2f)
                .clip(RoundedCornerShape(28.dp, 28.dp, 6.dp, 6.dp))
                .clickable {
                    haptics.play(HapticToken.TapLight)
                    onSelect()
                    GameActivity.start(ctx, game.packageName)
                },
        ) {
            GameBannerArt(
                banner = banner,
                icon = game.icon,
                modifier = Modifier.fillMaxSize(),
                showFallbackEmblem = true,
                emblemSize = 52.dp,
            )
            if (game.isLive) {
                Text(
                    "Playing",
                    Modifier.align(Alignment.TopEnd).padding(10.dp)
                        .clip(CircleShape).background(cs.primary)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    style = label(11.sp, 650),
                    color = cs.onPrimary,
                )
            }
        }

        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(6.dp, 6.dp, 28.dp, 28.dp))
                .background(cs.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            game.icon?.let {
                Image(it, null, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(game.label, style = label(15.sp, 650), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = label(12.sp, 500), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SplitActionButton(
                primaryLabel = "Play",
                primaryIcon = R.drawable.sym_play_arrow,
                onPrimary = { onSelect(); launchGame(ctx, game.packageName) },
                secondaryIcon = R.drawable.sym_tune,
                secondaryDesc = "Tune ${game.label}",
                onSecondary = { onSelect(); GameActivity.start(ctx, game.packageName) },
                height = 38.dp,
            )
        }
    }
}

@Composable
private fun SplitTileGameCard(game: GameEntry, deps: LibraryDeps, onSelect: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val banner = rememberBanner(game.packageName, deps, reqW = 540)
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val outer by animateDpAsState(if (pressed) 16.dp else 24.dp, Kit.fast(), label = "tile_r")

    val haptics = LocalPentasHaptics.current
    Column(
        Modifier.fillMaxWidth().clickable(src, null) {
            haptics.play(HapticToken.TapLight)
            onSelect()
            GameActivity.start(ctx, game.packageName)
        },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(outer, outer, 6.dp, 6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            GameBannerArt(
                banner = banner,
                icon = game.icon,
                modifier = Modifier.fillMaxSize(),
                showFallbackEmblem = true,
                emblemSize = 40.dp,
            )
            if (game.isLive) {
                Text(
                    "Playing",
                    Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .clip(CircleShape).background(cs.primary)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    style = label(10.sp, 650),
                    color = cs.onPrimary,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(6.dp, 6.dp, outer, outer))
                .background(cs.surfaceContainer)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                game.label,
                style = label(13.sp, 600),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            game.fpsAvg?.let {
                Text(
                    String.format(Locale.US, "%.0f", it),
                    style = num(11.sp, 650),
                    color = cs.primary,
                )
            }
        }
    }
}

@Composable
private fun CompactGameRow(
    game: GameEntry,
    deps: LibraryDeps,
    index: Int,
    count: Int,
    onPlay: () -> Unit,
    onTune: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val banner = rememberBanner(game.packageName, deps, reqW = 480)
    val sub = buildString {
        if (game.isLive) append("Playing · ")
        game.fpsAvg?.let { append(String.format(Locale.US, "%.1f FPS · ", it)) }
        append(game.thermalLabel)
    }
    Row(
        Modifier.fillMaxWidth()
            .clip(Kit.connected(index, count, 24.dp, 6.dp))
            .background(cs.surfaceContainer)
            .clickable {
                haptics.play(HapticToken.TapLight)
                onTune()
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(74.dp)
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp)),
        ) {
            GameBannerArt(
                banner = banner,
                icon = game.icon,
                modifier = Modifier.fillMaxSize(),
                showFallbackEmblem = true,
                emblemSize = 24.dp,
            )
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(game.label, style = label(14.sp, 600), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = label(11.5.sp, 500), color = if (game.isLive) cs.primary else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundButton(R.drawable.sym_play_arrow, "Play ${game.label}", onPlay, size = 34.dp, active = true)
        RoundButton(R.drawable.sym_tune, "Tune ${game.label}", onTune, size = 34.dp)
    }
}

@Composable
private fun LandscapeLibrary(
    games: List<GameEntry>,
    deps: LibraryDeps,
    selectedPkg: String?,
    onSelectPkg: (String) -> Unit,
    onSwitchOrientation: () -> Unit,
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onAdd: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val scope = rememberCoroutineScope()
    val dockState = rememberLazyListState()
    val landscapeStyle by remember { deps.settings().libraryLandscapeStyleState }
    val showBadges by remember { deps.settings().libraryShowBadgesState }
    val backdropBlur by remember { deps.settings().libraryBackdropBlurState }

    val initialIdx = remember(games, selectedPkg) {
        selectedPkg?.let { p -> games.indexOfFirst { it.packageName == p }.takeIf { it >= 0 } } ?: 0
    }
    val pagerState = rememberPagerState(initialPage = initialIdx, pageCount = { games.size.coerceAtLeast(1) })
    var dockSelectedIndex by rememberSaveable { mutableIntStateOf(initialIdx) }

    // Keep pager & dock synchronized when returning from Portrait or switching layout styles
    LaunchedEffect(selectedPkg, games) {
        val idx = selectedPkg?.let { p -> games.indexOfFirst { it.packageName == p } } ?: -1
        if (idx >= 0) {
            dockSelectedIndex = idx
            if (pagerState.currentPage != idx) pagerState.scrollToPage(idx)
        }
    }

    val activeIndex = if (games.isEmpty()) 0 else {
        if (landscapeStyle == "carousel") pagerState.currentPage.coerceIn(0, games.lastIndex)
        else dockSelectedIndex.coerceIn(0, games.lastIndex)
    }
    val selected = games.getOrNull(activeIndex)

    LaunchedEffect(selected?.packageName) {
        selected?.packageName?.let(onSelectPkg)
    }

    LaunchedEffect(activeIndex, games.size, landscapeStyle) {
        if (games.isNotEmpty() && landscapeStyle != "split_grid") {
            dockState.animateScrollToItem(activeIndex)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Selective bottom-left blur: artwork on the top/right stays crisp and recognizable,
        // while the left stage & bottom dock sit over a soft frosted-blur + dark matte scrim.
        Crossfade(selected?.packageName, label = "landscape_backdrop") { pkg ->
            val entry = games.firstOrNull { it.packageName == pkg }
            val banner = pkg?.let { rememberBanner(it, deps, reqW = 1200) }
            if (banner != null) {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        bitmap = banner,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    if (backdropBlur) Image(
                        bitmap = banner,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                            .blur(18.dp)
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.Black,
                                            Color.Black.copy(alpha = 0.88f),
                                            Color.Transparent,
                                        ),
                                        start = Offset(0f, size.height),
                                        end = Offset(size.width * 0.85f, size.height * 0.08f),
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                        contentScale = ContentScale.Crop,
                    )
                }
            } else {
                GameBannerArt(
                    banner = null,
                    icon = entry?.icon,
                    modifier = Modifier.fillMaxSize(),
                    showFallbackEmblem = false,
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.56f)))

        Row(
            Modifier.fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FloatingPillBar(vertical = true) {
                RoundButton(R.drawable.sym_add, "Add game", onAdd, size = 40.dp, active = true)
                RoundButton(R.drawable.sym_monitoring, "Sessions", { ctx.startActivity(Intent(ctx, FpsStatsActivity::class.java)) }, size = 40.dp)
                RoundButton(R.drawable.sym_tune, "Global baseline", { ctx.startActivity(Intent(ctx, GlobalActivity::class.java)) }, size = 40.dp)
                RoundButton(R.drawable.sym_settings, "Settings", { ctx.startActivity(Intent(ctx, SettingsActivity::class.java)) }, size = 40.dp)
            }

            Column(Modifier.weight(1f).fillMaxSize()) {
                // Header bar with live Layout Style switcher, Portrait toggle, and inline Search
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Pentas", style = label(22.sp, 650), color = Color.White)
                    RoundButton(
                        icon = if (searching) R.drawable.sym_close else R.drawable.sym_search,
                        desc = if (searching) "Close search" else "Search games",
                        onClick = onToggleSearch,
                        size = 36.dp,
                        active = searching,
                    )
                    if (searching) {
                        SearchPill(query, onQueryChange, Modifier.width(220.dp))
                    }
                    Spacer(Modifier.weight(1f))

                    // 1-tap Layout Style cycler pill (Carousel · Console Dock · Split Grid)
                    val currentStyleLabel = LANDSCAPE_STYLES.firstOrNull { it.first == landscapeStyle }?.second ?: "Carousel"
                    Row(
                        Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(cs.surfaceContainerHigh.copy(alpha = 0.90f))
                            .clickable(role = Role.Button) {
                                haptics.play(HapticToken.ChipSelect)
                                val idx = LANDSCAPE_STYLES.indexOfFirst { it.first == landscapeStyle }.coerceAtLeast(0)
                                val nextStyle = LANDSCAPE_STYLES[(idx + 1) % LANDSCAPE_STYLES.size].first
                                deps.settings().libraryLandscapeStyle = nextStyle
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Glyph(R.drawable.sym_view_carousel, cs.onSurface, 16.dp)
                        Text(currentStyleLabel, style = label(12.sp, 600), color = cs.onSurface)
                    }

                    RoundButton(
                        icon = R.drawable.sym_screen_rotation_up,
                        desc = "Portrait view",
                        onClick = onSwitchOrientation,
                        size = 36.dp,
                    )
                }

                if (games.isNotEmpty()) {
                    AnimatedContent(
                        targetState = landscapeStyle,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = { fadeIn(Kit.default()).togetherWith(fadeOut(Kit.fast())) },
                        label = "landscape_style_morph",
                    ) { style ->
                        when (style) {
                            "console_dock" -> {
                                LazyRow(
                                    state = dockState,
                                    modifier = Modifier.fillMaxSize().padding(top = 12.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    itemsIndexed(games, key = { _, g -> g.packageName }) { index, game ->
                                        val active = index == activeIndex
                                        val cardW by animateDpAsState(if (active) 268.dp else 188.dp, Kit.default(), label = "cdW")
                                        val banner = rememberBanner(game.packageName, deps, reqW = 720)
                                        Box(
                                            Modifier
                                                .width(cardW)
                                                .fillMaxHeight(if (active) 0.94f else 0.78f)
                                                .clip(RoundedCornerShape(24.dp))
                                                .then(if (active) Modifier.border(2.dp, cs.primary, RoundedCornerShape(24.dp)) else Modifier)
                                                .clickable {
                                                    haptics.play(HapticToken.TapLight)
                                                    if (active) launchGame(ctx, game.packageName)
                                                    else dockSelectedIndex = index
                                                },
                                        ) {
                                            GameBannerArt(
                                                banner = banner,
                                                icon = game.icon,
                                                modifier = Modifier.fillMaxSize(),
                                                showFallbackEmblem = true,
                                                emblemSize = 48.dp,
                                            )
                                            Box(
                                                Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .fillMaxWidth()
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .padding(12.dp),
                                            ) {
                                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(
                                                        game.label,
                                                        style = label(if (active) 16.sp else 13.sp, 700),
                                                        color = Color.White,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (showBadges) {
                                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                            SpecPill(game.thermalLabel)
                                                            game.fpsAvg?.let { SpecPill(String.format(Locale.US, "%.0f FPS", it)) }
                                                        }
                                                    }
                                                    if (active) {
                                                        SplitActionButton(
                                                            primaryLabel = "Play",
                                                            primaryIcon = R.drawable.sym_play_arrow,
                                                            onPrimary = { launchGame(ctx, game.packageName) },
                                                            secondaryIcon = R.drawable.sym_tune,
                                                            secondaryDesc = "Tune ${game.label}",
                                                            onSecondary = { GameActivity.start(ctx, game.packageName) },
                                                            height = 36.dp,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            "split_grid" -> {
                                val cols = games.chunked(2)
                                LazyRow(
                                    modifier = Modifier.fillMaxSize().padding(top = 10.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(cols, key = { it.first().packageName }) { pair ->
                                        Column(
                                            Modifier.width(224.dp).fillMaxHeight(),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            pair.forEach { game ->
                                                val banner = rememberBanner(game.packageName, deps, reqW = 480)
                                                Box(
                                                    Modifier
                                                        .weight(1f)
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(18.dp))
                                                        .clickable {
                                                            onSelectPkg(game.packageName)
                                                            GameActivity.start(ctx, game.packageName)
                                                        },
                                                ) {
                                                    GameBannerArt(
                                                        banner = banner,
                                                        icon = game.icon,
                                                        modifier = Modifier.fillMaxSize(),
                                                        showFallbackEmblem = false,
                                                    )
                                                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.54f)))
                                                    Row(
                                                        Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        game.icon?.let {
                                                            Image(it, null, Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
                                                        }
                                                        Column(Modifier.weight(1f)) {
                                                            Text(game.label, style = label(13.sp, 650), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                            if (showBadges) {
                                                                Text(
                                                                    game.fpsAvg?.let { String.format(Locale.US, "%.0f FPS · %s", it, game.thermalLabel) } ?: game.thermalLabel,
                                                                    style = label(10.sp, 500),
                                                                    color = Color.White.copy(alpha = 0.80f),
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                        }
                                                        RoundButton(R.drawable.sym_play_arrow, "Play ${game.label}", { launchGame(ctx, game.packageName) }, size = 30.dp, active = true)
                                                        RoundButton(R.drawable.sym_tune, "Tune ${game.label}", { GameActivity.start(ctx, game.packageName) }, size = 30.dp)
                                                    }
                                                }
                                            }
                                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            else -> {
                                // Carousel: 2-pane widescreen Hero Showcase + 16:9 Banner Dock
                                Column(Modifier.fillMaxSize()) {
                                    HorizontalPager(
                                        state = pagerState,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        key = { idx -> games.getOrNull(idx)?.packageName ?: idx },
                                    ) { page ->
                                        val game = games[page]
                                        val stageBanner = rememberBanner(game.packageName, deps, reqW = 720)
                                        Row(
                                            Modifier.fillMaxSize().padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                                        ) {
                                            Column(
                                                Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Text(
                                                    game.label,
                                                    style = label(30.sp, 700),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (showBadges) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        SpecPill(game.thermalLabel)
                                                        SpecPill(game.resolutionLabel)
                                                        game.fpsAvg?.let { SpecPill(String.format(Locale.US, "%.1f FPS", it)) }
                                                        if (game.isLive) SpecPill("Playing", highlight = true)
                                                    }
                                                }
                                                SplitActionButton(
                                                    primaryLabel = "Play",
                                                    primaryIcon = R.drawable.sym_play_arrow,
                                                    onPrimary = { launchGame(ctx, game.packageName) },
                                                    secondaryIcon = R.drawable.sym_tune,
                                                    secondaryDesc = "Tune ${game.label}",
                                                    onSecondary = { GameActivity.start(ctx, game.packageName) },
                                                    height = 44.dp,
                                                )
                                            }

                                            // Widescreen 16:9 Hero Showcase Card
                                            Box(
                                                Modifier
                                                    .width(248.dp)
                                                    .aspectRatio(16f / 9f)
                                                    .clip(RoundedCornerShape(22.dp))
                                                    .border(1.5.dp, cs.primary.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                                                    .clickable {
                                                        haptics.play(HapticToken.TapLight)
                                                        GameActivity.start(ctx, game.packageName)
                                                    },
                                            ) {
                                                GameBannerArt(
                                                    banner = stageBanner,
                                                    icon = game.icon,
                                                    modifier = Modifier.fillMaxSize(),
                                                    showFallbackEmblem = true,
                                                    emblemSize = 48.dp,
                                                )
                                                game.icon?.let {
                                                    Image(
                                                        it,
                                                        null,
                                                        Modifier
                                                            .align(Alignment.BottomStart)
                                                            .padding(10.dp)
                                                            .size(32.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Bottom 16:9 widescreen banner console dock synced with HorizontalPager
                                    LazyRow(
                                        state = dockState,
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        itemsIndexed(games, key = { _, g -> g.packageName }) { index, game ->
                                            val active = index == activeIndex
                                            DockBannerTile(
                                                game = game,
                                                deps = deps,
                                                active = active,
                                                onClick = {
                                                    haptics.play(HapticToken.TapLight)
                                                    if (active) launchGame(ctx, game.packageName)
                                                    else scope.launch { pagerState.animateScrollToPage(index) }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    EmptyLibraryState(searching, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

/** 16:9 widescreen mini-banner tile for the Landscape Carousel dock. */
@Composable
private fun DockBannerTile(
    game: GameEntry,
    deps: LibraryDeps,
    active: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val banner = rememberBanner(game.packageName, deps, reqW = 480)
    val tileW by animateDpAsState(if (active) 116.dp else 92.dp, Kit.default(), label = "dock_w")
    val tileH by animateDpAsState(if (active) 65.dp else 52.dp, Kit.default(), label = "dock_h")

    Column(
        Modifier
            .width(tileW)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .width(tileW)
                .height(tileH)
                .clip(RoundedCornerShape(14.dp))
                .then(if (active) Modifier.border(2.dp, cs.primary, RoundedCornerShape(14.dp)) else Modifier),
        ) {
            GameBannerArt(
                banner = banner,
                icon = game.icon,
                modifier = Modifier.fillMaxSize(),
                showFallbackEmblem = true,
                emblemSize = if (active) 28.dp else 22.dp,
            )
            game.icon?.let {
                Image(
                    it,
                    null,
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
            }
            if (game.isLive) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(cs.primary),
                )
            }
        }
        Text(
            game.label,
            style = label(11.sp, if (active) 650 else 500),
            color = if (active) Color.White else Color.White.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SpecPill(text: String, highlight: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Text(
        text,
        Modifier.clip(CircleShape)
            .background(if (highlight) cs.primary else cs.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        style = label(12.sp, 600),
        color = if (highlight) cs.onPrimary else cs.onSurface,
    )
}

@Composable
private fun SearchPill(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.height(38.dp).clip(CircleShape).background(cs.surfaceContainerHigh).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 18.dp)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text("Search games", style = label(14.sp), color = cs.onSurfaceVariant)
            }
            BasicTextField(
                value = query,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = label(14.sp).copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
            )
        }
    }
}

@Composable
private fun EmptyLibraryState(searching: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            if (searching) "No matching games" else "No games added yet",
            style = label(14.sp, 550),
            color = cs.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGameSheet(deps: LibraryDeps, existing: Set<String>, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var all by remember { mutableStateOf(emptyList<AppRef>()) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { all = deps.apps().launchableApps().filter { it.packageName !in existing } }
    val filtered = remember(all, query) {
        if (query.isBlank()) all else all.filter { it.label.contains(query, true) }
    }

    ModalBottomSheet(onDismissRequest = onDone, containerColor = cs.surfaceContainerLow) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(CircleShape)
                    .background(cs.surfaceContainerHigh).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 20.dp)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search apps", style = label(15.sp), color = cs.onSurfaceVariant)
                    BasicTextField(
                        query,
                        { query = it },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = label(15.sp).copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                    )
                }
            }
            LazyColumn(
                Modifier.fillMaxWidth().height(360.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val bmp by produceState(deps.icons().peekIcon(app.packageName, 96), app.packageName) {
                        if (value == null) value = withContext(Dispatchers.IO) { deps.icons().icon(app.packageName, 96) }
                    }
                    val haptics = LocalPentasHaptics.current
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp))
                            .clickable {
                                haptics.play(HapticToken.SuccessCelebration)
                                deps.appLists().setKind(app.packageName, AppKind.GAME)
                                onDone()
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        bmp?.let { Image(it, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))) }
                        Text(app.label, style = label(15.sp, 550), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
