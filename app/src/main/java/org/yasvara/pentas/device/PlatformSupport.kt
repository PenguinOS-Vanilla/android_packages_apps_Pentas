/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import android.content.Context
import android.os.ServiceManager
import org.yasvara.pentas.overlay.dock.freeformAvailable

/**
 * Which Yasvara platform services this build has. PenguinOS ships none of them yet, so the
 * features that only talk to them are hidden instead of showing controls that change nothing.
 * Every probe is a non-blocking servicemanager lookup, made once per process.
 */
object PlatformSupport {
    /** system_server's PentasService: video sessions, games + video bypass, its own policy. */
    val pentasService: Boolean by lazy { has("yasvara_pentas") }

    /** The framefx broker: Kelir, Lapis, Luwes, Upscale, Texture, shading, Lepas, translate. */
    val framefx: Boolean by lazy { has("yasvara_framefx") }

    /** Nada audio effects. */
    val nada: Boolean by lazy { has("yasvara_nada") }

    /** Hentak 4D haptics. */
    val hentak: Boolean by lazy { has("yasvara_hentak") }

    /** LMOFreeform, which opens apps in floating windows on PenguinOS. */
    fun freeform(context: Context): Boolean = freeformAvailable(context)

    /** Runs every probe so the first screen that asks doesn't wait on servicemanager. */
    fun warm() {
        pentasService; framefx; nada; hentak
    }

    private fun has(name: String) = runCatching { ServiceManager.checkService(name) != null }.getOrDefault(false)
}
