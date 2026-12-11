/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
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
import org.yasvara.pentas.data.AppKind
import org.yasvara.pentas.data.AppListState
import org.yasvara.pentas.data.AppLists
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SwitchRow
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.theme.PentasTheme
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.device.PlatformSupport

/** The game and video lists: which apps open the sidebar, and what bypass charging follows. */
class AppListsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val kind = if (intent.getStringExtra(EXTRA_KIND) == AppKind.VIDEO.name) AppKind.VIDEO else AppKind.GAME
        setContent { PentasTheme { AppListsScreen(kind, ::finish) } }
    }

    companion object {
        private const val EXTRA_KIND = "kind"

        fun start(context: Context, kind: AppKind) {
            val intent = Intent(context, AppListsActivity::class.java).putExtra(EXTRA_KIND, kind.name)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppListsDeps {
    fun appLists(): AppLists
    fun icons(): AppIconCache
}

private data class Snapshot(val rows: List<AppLists.Row> = emptyList(), val state: AppListState = AppListState())

@Composable
private fun AppListsScreen(initial: AppKind, finish: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val deps = remember { EntryPointAccessors.fromApplication(ctx.applicationContext, AppListsDeps::class.java) }
    val lists = deps.appLists()
    // Video apps get a sidebar only from system_server's PentasService; without it the list is games only.
    val video = PlatformSupport.pentasService
    var tab by rememberSaveable { mutableStateOf(if (video) initial else AppKind.GAME) }
    var rev by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }

    val snap by produceState(Snapshot(), rev) {
        value = withContext(Dispatchers.IO) { Snapshot(lists.rows(), lists.state()) }
    }
    val set = { pkg: String, kind: AppKind -> lists.setKind(pkg, kind); rev++ }

    val allMembers = remember(snap.rows, tab) { snap.rows.filter { it.kind == tab } }
    val allRemoved = remember(snap.rows, snap.state, tab) {
        snap.rows.filter { it.kind == AppKind.NONE && snap.state.removed(it.app, tab) }
    }
    val trimmed = filterQuery.trim()
    val members = remember(allMembers, trimmed) {
        if (trimmed.isEmpty()) allMembers
        else allMembers.filter {
            it.label.contains(trimmed, ignoreCase = true) || it.app.pkg.contains(trimmed, ignoreCase = true)
        }
    }
    val removed = remember(allRemoved, trimmed) {
        if (trimmed.isEmpty()) allRemoved
        else allRemoved.filter {
            it.label.contains(trimmed, ignoreCase = true) || it.app.pkg.contains(trimmed, ignoreCase = true)
        }
    }
    val own = if (tab == AppKind.GAME) snap.state.games else snap.state.videos

    Screen(if (video) "Game & video apps" else "Game apps", onBack = finish, actions = {
        RoundButton(R.drawable.sym_add, "Add app", { adding = true }, size = 40.dp, active = true)
    }) {
        if (video) Segmented(
            listOf("Games" to AppKind.GAME, "Video" to AppKind.VIDEO), tab, { tab = it }, height = 40.dp,
        )

        // Inline search & filter pill directly on the main list screen
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(CircleShape)
                .background(cs.surfaceContainerHigh)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(R.drawable.sym_search, cs.onSurfaceVariant, 18.dp)
            Box(Modifier.weight(1f)) {
                if (filterQuery.isEmpty()) {
                    Text(
                        if (tab == AppKind.GAME) "Filter games..." else "Filter video apps...",
                        style = label(14.sp),
                        color = cs.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = label(14.sp).copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                )
            }
            if (filterQuery.isNotEmpty()) {
                RoundButton(R.drawable.sym_close, "Clear filter", { filterQuery = "" }, size = 28.dp)
            }
        }

        if (tab == AppKind.GAME) Block {
            SwitchRow("Find games automatically", snap.state.autoGames, { lists.autoGames = it; rev++ })
            Text(
                "Apps that declare themselves games join the list on their own.",
                style = label(11.5.sp),
                color = cs.onSurfaceVariant,
            )
        }

        val countHeader = if (trimmed.isEmpty()) "${members.size}" else "${members.size} / ${allMembers.size}"
        Section(if (tab == AppKind.GAME) "Games · $countHeader" else "Video apps · $countHeader")
        if (members.isEmpty()) {
            Text(
                when {
                    trimmed.isNotEmpty() -> "No matching apps"
                    tab == AppKind.GAME -> "No games yet"
                    else -> "No video apps yet"
                },
                Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
                style = label(13.sp),
                color = cs.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            members.forEachIndexed { i, row ->
                AppRow(
                    row = row,
                    deps = deps,
                    subtitle = if (own[row.app.pkg] == true) "Added · Tap to tune" else "Found automatically · Tap to tune",
                    index = i,
                    count = members.size,
                    action = R.drawable.sym_close,
                    actionDesc = "Remove",
                    onClick = { GameActivity.start(ctx, row.app.pkg) },
                    onAction = { set(row.app.pkg, AppKind.NONE) },
                )
            }
        }

        if (removed.isNotEmpty()) {
            Section("Taken out")
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                removed.forEachIndexed { i, row ->
                    AppRow(
                        row = row,
                        deps = deps,
                        subtitle = "Found automatically, taken out",
                        index = i,
                        count = removed.size,
                        action = R.drawable.sym_restart_alt,
                        actionDesc = "Put back",
                        onClick = { GameActivity.start(ctx, row.app.pkg) },
                        onAction = { set(row.app.pkg, tab) },
                    )
                }
            }
        }

        Text(
            if (tab == AppKind.GAME) {
                if (DeviceSupport.bypassCharging) "Games open the game sidebar. Bypass charging set to Games runs while one is in front."
                else "Games open the game sidebar."
            }
            else "Video and music apps open the video sidebar. Bypass charging set to Games + video also runs for them.",
            Modifier.padding(start = 4.dp, top = 8.dp),
            style = label(11.5.sp),
            color = cs.onSurfaceVariant,
        )
    }

    if (adding) {
        AddAppSheet(snap.rows.filter { it.kind != tab }, tab, deps) { pkg ->
            adding = false
            if (pkg != null) set(pkg, tab)
        }
    }
}

@Composable
private fun AppRow(
    row: AppLists.Row,
    deps: AppListsDeps,
    subtitle: String,
    index: Int,
    count: Int,
    action: Int,
    actionDesc: String,
    onClick: () -> Unit,
    onAction: () -> Unit,
) {
    ListItem(
        title = row.label,
        shape = Kit.connected(index, count, 24.dp, 6.dp),
        modifier = Modifier.height(60.dp),
        subtitle = subtitle,
        leading = { AppIcon(row.app.pkg, deps) },
        trailing = { RoundButton(action, actionDesc, onAction, size = 36.dp) },
        onClick = onClick,
    )
}

@Composable
private fun AppIcon(pkg: String, deps: AppListsDeps) {
    val bmp by produceState(deps.icons().peekIcon(pkg, 96), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) { deps.icons().icon(pkg, 96) }
    }
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        bmp?.let { Image(it, null, Modifier.size(40.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAppSheet(candidates: List<AppLists.Row>, kind: AppKind, deps: AppListsDeps, onDone: (String?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val shown = remember(candidates, query) {
        if (query.isBlank()) candidates else candidates.filter { it.label.contains(query.trim(), true) }
    }
    ModalBottomSheet(onDismissRequest = { onDone(null) }, containerColor = cs.surfaceContainerLow) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (kind == AppKind.GAME) "Add a game" else "Add a video app",
                style = label(18.sp, 600),
                color = cs.onSurface,
                modifier = Modifier.padding(start = 4.dp),
            )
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
                        query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        textStyle = label(15.sp).copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                    )
                }
            }
            LazyColumn(Modifier.fillMaxWidth().height(420.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(shown, key = { it.app.pkg }) { row ->
                    val haptics = LocalPentasHaptics.current
                    Row(
                        Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(16.dp))
                            .clickable {
                                haptics.play(HapticToken.SuccessCelebration)
                                onDone(row.app.pkg)
                            }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        AppIcon(row.app.pkg, deps)
                        Column(Modifier.weight(1f)) {
                            Text(
                                row.label,
                                style = label(15.sp, 550),
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            when (row.kind) {
                                AppKind.GAME -> "Moves out of games"
                                AppKind.VIDEO -> "Moves out of video apps"
                                AppKind.NONE -> null
                            }?.let { Text(it, style = label(12.sp), color = cs.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
}
