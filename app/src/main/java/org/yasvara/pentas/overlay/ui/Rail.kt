/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import org.yasvara.pentas.R
import org.yasvara.pentas.data.model.AppRef
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.theme.themePanelAlpha
import org.yasvara.pentas.overlay.dock.openInWindow
import org.yasvara.pentas.overlay.dock.screenBoundsOf
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.floatingReorderItem
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.moved
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.kit.rememberLinearReorderState
import kotlin.math.abs
import org.yasvara.pentas.device.PlatformSupport

/** mm:ss, or h:mm:ss past an hour. */
internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

/** The 52 dp rail beside the panel: session time, ping, record, window, app shortcuts. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Rail(close: () -> Unit) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val panelOpen by o.widgets.panelOpen
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(panelOpen) {
        if (!panelOpen) return@LaunchedEffect
        while (true) { now = android.os.SystemClock.elapsedRealtime(); delay(1000) }
    }
    val recording by o.state.recording
    val since by o.state.recordingSinceMs
    val paused by o.state.recordingPaused
    val recorded by o.state.recordedMs
    val alpha = themePanelAlpha()
    Column(
        Modifier.width(52.dp).fillMaxHeight().clip(RoundedCornerShape(26.dp))
            .background(cs.surface.copy(alpha = alpha)).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(clock(now - o.session.startElapsedMs), style = num(12.sp, 560), color = cs.onSurface)
        Ping()
        Box(Modifier.width(22.dp).height(1.dp).background(cs.outlineVariant))
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(
                when { paused -> cs.tertiaryContainer; recording -> cs.errorContainer; else -> cs.surfaceContainerHigh },
            ).combinedClickable(
                onLongClick = {
                    haptics.play(HapticToken.ThumbGrab)
                    o.state.open(Page.RECORD)
                },
                onClick = {
                    haptics.play(
                        if (recording && !paused) HapticToken.SwitchOff else HapticToken.SuccessCelebration
                    )
                    o.record.tap()
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                paused -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(R.drawable.sym_play_arrow, cs.onTertiaryContainer, 14.dp, "Resume")
                    Text(clock(recorded).takeLast(5), style = num(9.sp, 600), color = cs.onTertiaryContainer)
                }
                recording && since > 0 -> Text(clock(now - since).takeLast(5), style = num(9.5.sp, 600), color = cs.onErrorContainer)
                else -> Box(Modifier.size(12.dp).clip(CircleShape).background(cs.error))
            }
        }
        if (recording && since > 0) RoundButton(R.drawable.sym_stop, "Stop recording", { o.record.stop() }, size = 40.dp)
        val ctx = LocalContext.current
        val freeform = remember { PlatformSupport.freeform(ctx) }
        if (freeform) RoundButton(R.drawable.sym_picture_in_picture, "Open an app in a window", {
            o.state.appsPin.value = false; o.state.open(Page.APPS)
        }, size = 40.dp)
        ShortcutColumn(Modifier.weight(1f), close)
        RoundButton(R.drawable.sym_add, "Add shortcut", {
            o.state.appsPin.value = true; o.state.open(Page.APPS)
        }, size = 40.dp, active = false)
    }
}

@Composable
private fun Ping() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val net by o.network.snapshot.collectAsState()
    val ms = net.rttMs
    val bars = when { ms <= 0 -> 0; ms < 60 -> 3; ms < 120 -> 2; else -> 1 }
    Column(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable {
            haptics.play(HapticToken.TapLight)
            o.state.open(Page.PING)
        }.padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            listOf(4, 7, 11).forEachIndexed { i, h ->
                Box(
                    Modifier.size(4.dp, h.dp).clip(RoundedCornerShape(1.5.dp))
                        .background(if (i < bars) (if (bars == 1) cs.error else cs.primary) else cs.outlineVariant)
                )
            }
        }
        Text(if (ms > 0) "$ms ms" else "—", style = label(10.sp), color = cs.onSurfaceVariant)
    }
}

@Composable
private fun ShortcutColumn(modifier: Modifier, close: () -> Unit) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val mode = o.session.mode
    val panelOpen by o.widgets.panelOpen
    val shortcutsRev by o.shortcuts.revision.collectAsState()
    val last = remember { o.shortcuts.lastRail(mode, o.pkg) }
    var topRecent by remember { mutableStateOf(last.recent) }
    var pinned by remember { mutableStateOf(last.pinned) }
    var overflow by remember { mutableStateOf(last.overflow) }
    var rev by remember { mutableLongStateOf(0) }
    var loadedOnce by remember { mutableStateOf(false) }

    LaunchedEffect(panelOpen, shortcutsRev, rev, mode, o.pkg) {
        if (!panelOpen && loadedOnce) return@LaunchedEffect
        val loaded = o.shortcuts.loadRail(mode, o.pkg, topRecent = TOP_RECENT, slots = SHORTCUTS)
        topRecent = loaded.recent
        pinned = loaded.pinned
        overflow = loaded.overflow
        loadedOnce = true
    }

    val reorder = rememberLinearReorderState(horizontal = false, gap = 6.dp)
    val pinnedIds = remember(pinned) { pinned.map { it.packageName } }
    val scroll = rememberScrollState()
    val unpinThresholdPx = with(LocalDensity.current) { UNPIN_DRAG_DP.toPx() }

    Column(
        modifier.verticalScroll(scroll, enabled = !reorder.isDragging),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        topRecent.forEach { app ->
            key("recent_${app.packageName}") {
                StaticShortcutIcon(app = app, showRecentDot = true, close = close)
            }
        }
        if (topRecent.isNotEmpty() && (pinned.isNotEmpty() || overflow.isNotEmpty())) {
            Box(
                Modifier
                    .padding(vertical = 1.dp)
                    .width(18.dp)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(cs.outlineVariant.copy(alpha = 0.7f)),
            )
        }
        pinned.forEach { app ->
            key("pinned_${app.packageName}") {
                val view = LocalView.current
                val bmp = remember(app.packageName) { app.icon?.toBitmap(96, 96)?.asImageBitmap() }
                var iconBounds by remember(app.packageName) { mutableStateOf<android.graphics.Rect?>(null) }
                val floating = reorder.draggingId == app.packageName && reorder.lifted
                val pullingOut = floating && abs(reorder.dragX) >= unpinThresholdPx
                LaunchedEffect(pullingOut) {
                    if (pullingOut) haptics.play(HapticToken.BoundaryLimit)
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .onGloballyPositioned { iconBounds = screenBoundsOf(view, it) }
                        .floatingReorderItem(
                            state = reorder,
                            id = app.packageName,
                            ids = pinnedIds,
                            shape = CircleShape,
                            onSwap = { from, to -> pinned = pinned.moved(from, to) },
                            onCommit = { o.shortcuts.reorderPinned(mode, pinned.map { it.packageName }) },
                            crossAxisThreshold = UNPIN_DRAG_DP,
                            onCrossAxisDrop = {
                                o.shortcuts.unpin(mode, app.packageName)
                                rev++
                            },
                            floatScale = 1.14f,
                            floatElevation = 12.dp,
                        )
                        .clip(CircleShape)
                        .then(
                            when {
                                pullingOut -> Modifier.border(2.dp, cs.error, CircleShape)
                                floating -> Modifier.border(2.dp, cs.primary, CircleShape)
                                else -> Modifier
                            }
                        )
                        .clickable {
                            haptics.play(HapticToken.TapLight)
                            o.shortcuts.recordLaunch(app.packageName)
                            openInWindow(view.context, app.packageName, iconBounds)
                            close()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    bmp?.let { Image(it, app.label, Modifier.size(40.dp)) }
                    if (pullingOut) {
                        Box(
                            Modifier.size(40.dp).background(cs.error.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) { Glyph(R.drawable.sym_close, cs.onError, 18.dp, "Unpin") }
                    }
                }
            }
        }
        overflow.forEach { app ->
            key("overflow_${app.packageName}") {
                StaticShortcutIcon(app = app, showRecentDot = false, close = close)
            }
        }
    }
}

@Composable
private fun StaticShortcutIcon(app: AppRef, showRecentDot: Boolean, close: () -> Unit) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val view = LocalView.current
    val bmp = remember(app.packageName) { app.icon?.toBitmap(96, 96)?.asImageBitmap() }
    var iconBounds by remember(app.packageName) { mutableStateOf<android.graphics.Rect?>(null) }

    Box(
        Modifier
            .size(40.dp)
            .onGloballyPositioned { iconBounds = screenBoundsOf(view, it) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable {
                    haptics.play(HapticToken.TapLight)
                    o.shortcuts.recordLaunch(app.packageName)
                    openInWindow(view.context, app.packageName, iconBounds)
                    close()
                },
            contentAlignment = Alignment.Center,
        ) {
            bmp?.let { Image(it, app.label, Modifier.size(40.dp)) }
        }
        if (showRecentDot) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(cs.surface)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(cs.primary),
            )
        }
    }
}

private const val TOP_RECENT = 2
private const val SHORTCUTS = 20
private val UNPIN_DRAG_DP = 38.dp
