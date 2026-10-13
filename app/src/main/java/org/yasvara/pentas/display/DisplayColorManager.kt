/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.display

import android.content.Context
import android.hardware.display.ColorDisplayManager
import org.yasvara.pentas.device.DeviceProfile
import org.yasvara.pentas.device.DeviceProfiles
import org.yasvara.pentas.device.Ledger

/**
 * Applies a game's display colour mode and restores the user's mode afterwards. The mode it
 * replaces is journaled in the [Ledger]: setColorMode persists, so a ":ui" death mid-game would
 * otherwise keep the game's style for good.
 */
class DisplayColorManager private constructor(
    context: Context,
    private val deviceProfile: DeviceProfile,
    private val ledger: Ledger,
) {
    private val cdm: ColorDisplayManager? = runCatching {
        context.getSystemService(ColorDisplayManager::class.java)
    }.getOrNull()

    fun applyForGame(style: Int) = applyStyle(style)

    fun applyStyle(style: Int) {
        if (cdm == null) return
        val target = deviceProfile.colorModeMap[style] ?: return
        runCatching { ledger.edit { hold(Ledger.Target.ColorMode, target.toString(), session = true) } }
    }

    fun restore() {
        if (cdm == null) return
        runCatching { ledger.edit { release(Ledger.Target.ColorMode) } }
    }

    companion object {
        @Volatile
        private var INSTANCE: DisplayColorManager? = null

        fun get(context: Context, ledger: Ledger): DisplayColorManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: DisplayColorManager(
                    context.applicationContext,
                    DeviceProfiles.get(context.applicationContext),
                    ledger,
                ).also { INSTANCE = it }
            }
        }
    }
}
