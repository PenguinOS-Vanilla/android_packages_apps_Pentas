/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.theme.themePanelAlpha
import org.yasvara.pentas.overlay.ui.tuner.Tuner
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.PageHeader

val PanelWidth = 320.dp

private val PageSlideIn = tween<IntOffset>(durationMillis = 200, easing = FastOutSlowInEasing)
private val PageSlideOut = tween<IntOffset>(durationMillis = 160, easing = FastOutSlowInEasing)
private val PageFadeIn = tween<Float>(durationMillis = 160, easing = FastOutSlowInEasing)
private val PageFadeOut = tween<Float>(durationMillis = 90, easing = FastOutSlowInEasing)
private val PageSizeTransform = SizeTransform(clip = true)

/** The 320 dp panel: one page at a time, swapped in place. */
@Composable
fun Panel(mode: Int) {
    val o = LocalOverlay.current
    val page by o.state.page
    val alpha = themePanelAlpha()
    Box(
        Modifier.width(PanelWidth).fillMaxHeight().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = alpha)),
    ) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val forward = targetState != Page.HOME
                val enterOffset: (Int) -> Int = { w ->
                    val dx = (w * 0.08f).roundToInt()
                    if (forward) dx else -dx
                }
                val exitOffset: (Int) -> Int = { w ->
                    val dx = (w * 0.06f).roundToInt()
                    if (forward) -dx else dx
                }
                val enter = slideInHorizontally(PageSlideIn, enterOffset) + fadeIn(PageFadeIn)
                val exit = slideOutHorizontally(PageSlideOut, exitOffset) + fadeOut(PageFadeOut)
                (enter togetherWith exit).using(PageSizeTransform)
            },
            label = "page",
        ) { p ->
            when (p) {
                Page.HOME -> Home(mode)
                Page.WIDGETS -> WidgetsPage()
                Page.TUNER -> Tuner(mode)
                Page.BATTERY -> BatteryPage()
                Page.BLUETOOTH -> BluetoothPage()
                Page.WIFI -> WifiPage()
                Page.PING -> PingPage()
                Page.RECORD -> RecordPage()
                Page.EDIT -> EditPage()
                Page.APPS -> AppsPage()
            }
        }
    }
}

/** A detail page: header with back to home, then scrolling content. */
@Composable
fun SubPage(title: String, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val o = LocalOverlay.current
    val onBack = remember(o) { { o.state.home() } }
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(Kit.Gap)) {
        PageHeader(title, onBack = onBack, back = R.drawable.sym_arrow_back, trailing = trailing)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Kit.Gap),
            content = content,
        )
    }
}
