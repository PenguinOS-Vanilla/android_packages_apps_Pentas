/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem

/** Starts SystemUI's screen recorder on the game alone or on the entire screen. */
@Composable
fun RecordPage() {
    val o = LocalOverlay.current
    SubPage("Record") {
        val choices = if (o.record.gameMode) listOf(true to "This game", false to "Full screen") else listOf(false to "Full screen")
        choices.forEachIndexed { i, (game, name) ->
            ListItem(
                title = name, shape = Kit.connected(i, choices.size),
                leading = { Glyph(if (game) R.drawable.sym_videogame_asset else R.drawable.sym_fullscreen, size = 18.dp) },
                onClick = {
                    if (o.state.recording.value) o.record.stop() else o.record.start(game)
                    o.state.home()
                },
            )
        }
    }
}
