/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.session

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.GameDndMode
import org.yasvara.pentas.data.SystemSettings
import org.yasvara.pentas.device.Ledger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * System settings a game session borrows (auto brightness, ringer, three-finger screenshot, Game
 * DND) and gives back. The originals live in the [Ledger], so a ":ui" death mid-game still
 * restores them from the next process, and one the user changed mid-game is left alone.
 *
 * Game DND never touches the system DND:
 * - [GameDndMode.NO_BANNER] turns heads-up off; sound and vibration stay normal.
 * - [GameDndMode.VIBRATE_ONLY] also sets the ringer to vibrate.
 * - [GameDndMode.FULL_SILENT] also turns on Pentas's own mode ([Ledger.Target.GameDnd]).
 *
 * With Game DND off, heads-up still goes off when the banner notifications stand in for it.
 */
@Singleton
class SessionTweaks @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AppSettings,
    private val system: SystemSettings,
    private val ledger: Ledger,
) {
    /** Where builds before the ledger kept the originals. */
    private val legacy by lazy { context.getSharedPreferences("session_tweaks", Context.MODE_PRIVATE) }
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private val _activeGameDndMode = MutableStateFlow(GameDndMode.OFF.value)
    val activeGameDndMode: StateFlow<Int> = _activeGameDndMode.asStateFlow()

    fun apply() {
        restore()
        val mode = GameDndMode.fromValue(settings.gameDndMode)
        ledger.edit {
            if (settings.noAutoBrightness) {
                hold(AUTO_BRIGHTNESS, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL.toString(), session = true)
            }
            if (settings.noThreeScreenshot) hold(THREE_SCREENSHOT, "0", session = true)
            holdGameDnd(mode)
        }
        _activeGameDndMode.value = mode.value
    }

    /** Switches Game DND for the running session, for example from the sidebar tile. */
    fun setSessionGameDndMode(mode: GameDndMode) {
        ledger.edit { holdGameDnd(mode) }
        _activeGameDndMode.value = mode.value
    }

    fun restore() {
        restoreLegacy()
        ledger.edit { TWEAKS.forEach { release(it) } }
        _activeGameDndMode.value = GameDndMode.OFF.value
    }

    private fun Ledger.Tx.holdGameDnd(mode: GameDndMode) {
        val ringer = when {
            mode == GameDndMode.VIBRATE_ONLY -> AudioManager.RINGER_MODE_VIBRATE
            settings.ringerMode != RINGER_KEEP -> settings.ringerMode
            else -> null
        }
        // Without heads-up a ringing call would take the whole screen, so the banners only
        // replace it when the call overlay or an auto call action covers incoming calls.
        val banners = settings.danmaku && (settings.callOverlay || settings.callsMode != CallPolicy.MODE_NONE)
        holdOrRelease(HEADS_UP, "0".takeIf { banners || mode != GameDndMode.OFF })
        holdOrRelease(Ledger.Target.Ringer, ringer?.toString())
        holdOrRelease(Ledger.Target.GameDnd, "1".takeIf { mode == GameDndMode.FULL_SILENT })
    }

    private fun Ledger.Tx.holdOrRelease(target: Ledger.Target, value: String?) {
        if (value != null) hold(target, value, session = true) else release(target)
    }

    private fun restoreLegacy() {
        if (!legacy.getBoolean(K_ACTIVE, false)) return
        if (legacy.contains(K_AUTO_BRIGHTNESS)) system.autoBrightness = legacy.getBoolean(K_AUTO_BRIGHTNESS, true)
        if (legacy.contains(K_RINGER)) audio.ringerModeInternal = legacy.getInt(K_RINGER, AudioManager.RINGER_MODE_NORMAL)
        if (legacy.contains(K_HEADS_UP)) {
            Settings.Global.putInt(
                context.contentResolver, Settings.Global.HEADS_UP_NOTIFICATIONS_ENABLED,
                if (legacy.getBoolean(K_HEADS_UP, true)) 1 else 0,
            )
        }
        if (legacy.contains(K_THREE_SCREENSHOT)) system.threeScreenshot = legacy.getInt(K_THREE_SCREENSHOT, 0)
        if (legacy.contains(K_DND)) notifications.setInterruptionFilter(legacy.getInt(K_DND, NotificationManager.INTERRUPTION_FILTER_ALL))
        legacy.edit(commit = true) { clear() }
    }

    private companion object {
        const val RINGER_KEEP = 3
        val AUTO_BRIGHTNESS = Ledger.Target.SystemSetting(Settings.System.SCREEN_BRIGHTNESS_MODE, null)
        val THREE_SCREENSHOT = Ledger.Target.SystemSetting(SystemSettings.KEY_THREE_SCREENSHOT, "0")
        val HEADS_UP = Ledger.Target.GlobalSetting(Settings.Global.HEADS_UP_NOTIFICATIONS_ENABLED, "1")

        /** Dnd is only released: builds before Game DND held the system DND itself. */
        val TWEAKS = listOf(
            AUTO_BRIGHTNESS, Ledger.Target.Ringer, HEADS_UP, THREE_SCREENSHOT,
            Ledger.Target.GameDnd, Ledger.Target.Dnd,
        )

        const val K_ACTIVE = "active"
        const val K_AUTO_BRIGHTNESS = "auto_brightness"
        const val K_RINGER = "ringer"
        const val K_DND = "dnd"
        const val K_THREE_SCREENSHOT = "three_screenshot"
        const val K_HEADS_UP = "heads_up"
    }
}
