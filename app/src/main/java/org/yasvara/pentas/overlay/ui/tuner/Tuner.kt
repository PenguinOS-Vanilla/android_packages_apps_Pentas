/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui.tuner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.TunerTab
import org.yasvara.pentas.session.SidebarMode
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.PageHeader
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.tuning.GameClocks
import org.yasvara.pentas.ui.tuning.GraphicsEditor
import org.yasvara.pentas.ui.tuning.KelirEditor
import org.yasvara.pentas.ui.tuning.SoundEditor
import org.yasvara.pentas.ui.tuning.TouchEditor
import org.yasvara.pentas.ui.tuning.VideoEditor
import org.yasvara.pentas.device.PlatformSupport

// Kelir (and the video editor in its tab) run in framefx.
private val GameTabOptions = TunerTab.entries.map { it.label to it }
    .filter { (_, tab) -> tab != TunerTab.KELIR || PlatformSupport.framefx }
private val MediaTabOptions = listOf(
    "Video" to TunerTab.KELIR,
    "Display" to TunerTab.GRAPHICS,
    "Sound" to TunerTab.SOUND,
).filter { (_, tab) -> tab != TunerTab.KELIR || PlatformSupport.framefx }
private val GameTabs = GameTabOptions.map { it.second }
private val MediaTabs = MediaTabOptions.map { it.second }

private val TabSlideSpec = spring<IntOffset>(dampingRatio = 0.88f, stiffness = 620f)
private val TabFadeIn = spring<Float>(dampingRatio = 1f, stiffness = 1600f)
private val TabFadeOut = spring<Float>(dampingRatio = 1f, stiffness = 3200f)
private val TabSizeTransform = SizeTransform(clip = false)

/** The tuner inside the sidebar: tabs on top, the shared per-game editors below. */
@Composable
fun Tuner(mode: Int) {
    val o = LocalOverlay.current
    val pkg = o.pkg ?: return
    val game = mode == SidebarMode.MODE_GAME
    val tabs = if (game) GameTabs else MediaTabs
    val options = if (game) GameTabOptions else MediaTabOptions
    var tab by o.state.tunerTab
    val activeTab = if (tab in tabs) tab else tabs.first()
    LaunchedEffect(tabs, tab) {
        if (tab !in tabs) tab = tabs.first()
    }
    val onBack = remember(o) { { o.state.home() } }
    val onSelect = remember(o) {
        { next: TunerTab ->
            tab = next
            o.state.tunerPreview.dismiss()
        }
    }
    val onCompare = remember(o) { { o.state.comparing.value = true } }

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(Kit.Gap)) {
        PageHeader("Tuner", onBack = onBack, back = R.drawable.sym_arrow_back)
        Segmented(options, selected = activeTab, onSelect = onSelect)
        AnimatedContent(
            targetState = activeTab,
            modifier = Modifier.fillMaxWidth().weight(1f),
            transitionSpec = {
                val forward = tabs.indexOf(targetState) >= tabs.indexOf(initialState)
                val enter = slideInHorizontally(TabSlideSpec) { w ->
                    val dx = (w * 0.08f).roundToInt()
                    if (forward) dx else -dx
                } + fadeIn(TabFadeIn)
                val exit = slideOutHorizontally(TabSlideSpec) { w ->
                    val dx = (w * 0.08f).roundToInt()
                    if (forward) -dx else dx
                } + fadeOut(TabFadeOut)
                (enter togetherWith exit).using(TabSizeTransform)
            },
            label = "tuner_tab",
        ) { currentTab ->
            var padTouching by remember(currentTab) { mutableStateOf(false) }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = !padTouching),
                verticalArrangement = Arrangement.spacedBy(Kit.Gap),
            ) {
                when (currentTab) {
                    TunerTab.PERF -> GameClocks(pkg)
                    TunerTab.GRAPHICS -> GraphicsEditor(pkg, game)
                    TunerTab.KELIR -> {
                        if (!game) VideoEditor(pkg)
                        KelirEditor(pkg, onCompare = onCompare)
                    }
                    TunerTab.TOUCH -> TouchEditor(
                        pkg,
                        pad = true,
                        onPadTouching = { padTouching = it },
                    )
                    TunerTab.SOUND -> SoundEditor(pkg)
                }
            }
        }
    }
}

private val TunerTab.label get() = when (this) {
    TunerTab.PERF -> "Perf"
    TunerTab.GRAPHICS -> "Graphics"
    TunerTab.KELIR -> "Kelir"
    TunerTab.TOUCH -> "Touch"
    TunerTab.SOUND -> "Sound"
}
