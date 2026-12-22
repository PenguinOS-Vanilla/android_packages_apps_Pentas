/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.rekam.controls.RekamControls

private val RecordTargets = listOf("This game" to true, "Full screen" to false)

/** Rekam's own controller in the sidebar; only the choice of what to record is Pentas's. */
@Composable
fun RecordPage() {
    val o = LocalOverlay.current
    val ctx = LocalContext.current
    val onDone = remember(o) { { o.state.home() } }
    val onEdit = remember(ctx) {
        {
            ctx.startService(Intent().setClassName("org.yasvara.rekam", "org.yasvara.rekam.ui.StudioService"))
            Unit
        }
    }
    SubPage("Record") {
        RekamControls(
            client = o.record.client,
            target = { select ->
                var game by remember { mutableStateOf(o.record.gameMode) }
                LaunchedEffect(game) { select(o.record.target(game)) }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Section("Capture target")
                    Segmented(
                        options = RecordTargets,
                        selected = game,
                        onSelect = { game = it },
                    )
                }
            },
            onDone = onDone,
            onEdit = onEdit,
        )
    }
}
