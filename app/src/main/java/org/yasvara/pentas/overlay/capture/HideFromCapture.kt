/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.capture

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.SurfaceControl
import android.view.ViewRootImpl
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/** Rekam's switch for showing overlays in captures; read here so Rekam can own it later. */
private const val KEY_SHOW_IN_CAPTURE = "rekam_show_in_capture"

/**
 * Keeps the window hosting this composition out of screenshots and screen recordings, unless
 * Global `rekam_show_in_capture` is 1. Same behaviour as Rekam's `HideFromCapture`, which
 * PenguinOS lacks: SurfaceFlinger skips the window's layer when it composes a capture.
 */
@Composable
fun HideFromCapture() {
    val view = LocalView.current
    val resolver = LocalContext.current.contentResolver
    fun hidden() = Settings.Global.getInt(resolver, KEY_SHOW_IN_CAPTURE, 0) != 1
    var hide by remember { mutableStateOf(hidden()) }

    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                hide = hidden()
            }
        }
        runCatching {
            resolver.registerContentObserver(Settings.Global.getUriFor(KEY_SHOW_IN_CAPTURE), false, observer)
        }
        onDispose { runCatching { resolver.unregisterContentObserver(observer) } }
    }

    DisposableEffect(view, hide) {
        val root: ViewRootImpl? = view.viewRootImpl
        val callback = object : ViewRootImpl.SurfaceChangedCallback {
            override fun surfaceCreated(t: SurfaceControl.Transaction) {
                root?.surfaceControl?.let { t.setSkipScreenshot(it, hide) }
            }

            override fun surfaceReplaced(t: SurfaceControl.Transaction) {
                root?.surfaceControl?.let { t.setSkipScreenshot(it, hide) }
            }

            override fun surfaceDestroyed() = Unit
        }
        root?.addSurfaceChangedCallback(callback)
        root?.surfaceControl?.takeIf { it.isValid }?.let { sc ->
            runCatching { SurfaceControl.Transaction().use { it.setSkipScreenshot(sc, hide).apply() } }
                .onFailure { Log.w("Pentas", "Couldn't set capture visibility", it) }
        }
        onDispose { root?.removeSurfaceChangedCallback(callback) }
    }
}
