/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.session

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.yasvara.pentas.app.SettingsActivity
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.GameDndMode
import org.yasvara.pentas.data.SystemSettings
import javax.inject.Inject
import javax.inject.Singleton

/**
 * System settings a game session borrows (auto brightness, ringer, three-finger screenshot,
 * session-scoped Game DND)
 * and gives back when the game closes.
 *
 * Game DND is strictly isolated from global System DND:
 * - [GameDndMode.NO_BANNER]: suppresses heads-up banners (`HEADS_UP_NOTIFICATIONS_ENABLED=0`),
 *   keeping notification sound/vibration normal.
 * - [GameDndMode.VIBRATE_ONLY]: suppresses heads-up banners + sets ringer to vibrate-only.
 * - [GameDndMode.FULL_SILENT]: suppresses heads-up banners + activates a dedicated
 *   [AutomaticZenRule] ("Pentas Game DND") so global System DND is never clobbered.
 *
 * Originals are persisted in SharedPreferences so even a process crash mid-game restores them
 * cleanly on the next session start.
 */
@Singleton
class SessionTweaks @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AppSettings,
    private val system: SystemSettings,
) {
    private val lock = Any()
    private val saved = context.getSharedPreferences("session_tweaks", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private val _activeGameDndMode = MutableStateFlow(GameDndMode.OFF.value)
    val activeGameDndMode: StateFlow<Int> = _activeGameDndMode.asStateFlow()

    val isSessionActive: Boolean get() = saved.getBoolean(K_ACTIVE, false)

    fun apply() = synchronized(lock) {
        restoreLocked()
        saved.edit {
            putBoolean(K_ACTIVE, true)
            if (settings.noAutoBrightness) {
                putBoolean(K_AUTO_BRIGHTNESS, system.autoBrightness)
                system.autoBrightness = false
            }
            if (settings.ringerMode != RINGER_KEEP) {
                putInt(K_RINGER, audio.ringerModeInternal)
                audio.ringerModeInternal = settings.ringerMode
            }
            if (settings.noThreeScreenshot) {
                putInt(K_THREE_SCREENSHOT, system.threeScreenshot)
                system.threeScreenshot = 0
            }
        }
        applyGameDndLocked(GameDndMode.fromValue(settings.gameDndMode))
    }

    /**
     * Switches the active session's Game DND mode live (e.g. from the sidebar tile) while
     * preserving original pre-game system values for guaranteed restore on game exit.
     */
    fun setSessionGameDndMode(mode: GameDndMode) = synchronized(lock) {
        if (!saved.getBoolean(K_ACTIVE, false)) {
            saved.edit { putBoolean(K_ACTIVE, true) }
        }
        applyGameDndLocked(mode)
    }

    fun restore() = synchronized(lock) {
        restoreLocked()
    }

    private fun applyGameDndLocked(mode: GameDndMode) {
        // 1) Heads-up banner suppression (`NO_BANNER`, `VIBRATE_ONLY`, `FULL_SILENT`).
        val wantHeadsUpOff = mode != GameDndMode.OFF
        if (wantHeadsUpOff) {
            if (!saved.contains(K_HEADS_UP)) {
                val orig = runCatching {
                    Settings.Global.getInt(context.contentResolver, HEADS_UP_SETTING, 1)
                }.getOrDefault(1)
                saved.edit { putInt(K_HEADS_UP, orig) }
            }
            runCatching {
                Settings.Global.putInt(context.contentResolver, HEADS_UP_SETTING, 0)
            }
        } else if (saved.contains(K_HEADS_UP)) {
            val orig = saved.getInt(K_HEADS_UP, 1)
            runCatching {
                Settings.Global.putInt(context.contentResolver, HEADS_UP_SETTING, orig)
            }
        }

        // 2) Vibrate-only ringer override (`VIBRATE_ONLY`).
        if (mode == GameDndMode.VIBRATE_ONLY) {
            if (!saved.contains(K_RINGER)) {
                saved.edit { putInt(K_RINGER, audio.ringerModeInternal) }
            }
            runCatching { audio.ringerModeInternal = AudioManager.RINGER_MODE_VIBRATE }
        } else if (saved.contains(K_RINGER)) {
            val targetRinger = if (settings.ringerMode != RINGER_KEEP) {
                settings.ringerMode
            } else {
                saved.getInt(K_RINGER, AudioManager.RINGER_MODE_NORMAL)
            }
            runCatching { audio.ringerModeInternal = targetRinger }
        }

        // 3) Dedicated AutomaticZenRule (`FULL_SILENT`) — never touches global manual System DND.
        if (mode == GameDndMode.FULL_SILENT) {
            setGameZenRuleActiveLocked(true)
        } else {
            setGameZenRuleActiveLocked(false)
        }

        _activeGameDndMode.value = mode.value
    }

    private fun restoreLocked() {
        if (!saved.getBoolean(K_ACTIVE, false)) {
            // Defensive: ensure stale zen rule from a prior crash is deactivated.
            setGameZenRuleActiveLocked(false)
            _activeGameDndMode.value = GameDndMode.OFF.value
            return
        }
        if (saved.contains(K_AUTO_BRIGHTNESS)) {
            system.autoBrightness = saved.getBoolean(K_AUTO_BRIGHTNESS, true)
        }
        if (saved.contains(K_RINGER)) {
            runCatching {
                audio.ringerModeInternal = saved.getInt(K_RINGER, AudioManager.RINGER_MODE_NORMAL)
            }
        }
        if (saved.contains(K_THREE_SCREENSHOT)) system.threeScreenshot = saved.getInt(K_THREE_SCREENSHOT, 0)
        if (saved.contains(K_HEADS_UP)) {
            runCatching {
                Settings.Global.putInt(
                    context.contentResolver,
                    HEADS_UP_SETTING,
                    saved.getInt(K_HEADS_UP, 1),
                )
            }
        }
        setGameZenRuleActiveLocked(false)
        if (saved.contains(K_DND)) {
            runCatching {
                notifications.setInterruptionFilter(
                    saved.getInt(K_DND, NotificationManager.INTERRUPTION_FILTER_ALL),
                )
            }
        }
        saved.edit { clear() }
        _activeGameDndMode.value = GameDndMode.OFF.value
    }

    private fun setGameZenRuleActiveLocked(active: Boolean) {
        val ruleId = ensureZenRuleIdLocked()
        if (ruleId != null) {
            val state = if (active) Condition.STATE_TRUE else Condition.STATE_FALSE
            val cond = Condition(
                GAME_DND_CONDITION_URI,
                if (active) "Game session active" else "Game session ended",
                state,
            )
            val ok = runCatching {
                notifications.setAutomaticZenRuleState(ruleId, cond)
                true
            }.getOrElse { e ->
                Log.w(TAG, "setAutomaticZenRuleState($active) failed: ${e.message}")
                false
            }
            if (ok) return
        }

        // Fallback if AutomaticZenRule is unavailable on a custom policy configuration.
        if (active) {
            if (!saved.contains(K_DND) &&
                notifications.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
            ) {
                saved.edit { putInt(K_DND, NotificationManager.INTERRUPTION_FILTER_ALL) }
                runCatching {
                    notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                }
            }
        } else if (saved.contains(K_DND)) {
            val prev = saved.getInt(K_DND, NotificationManager.INTERRUPTION_FILTER_ALL)
            runCatching { notifications.setInterruptionFilter(prev) }
            saved.edit { remove(K_DND) }
        }
    }

    private fun ensureZenRuleIdLocked(): String? {
        val existingId = saved.getString(K_ZEN_RULE_ID, null)
        if (existingId != null) {
            val existing = runCatching { notifications.getAutomaticZenRule(existingId) }.getOrNull()
            if (existing != null) return existingId
        }
        // Re-use any previously created Pentas Game DND rule to avoid duplicates.
        val found = runCatching {
            notifications.automaticZenRules.entries
                .firstOrNull { it.value?.conditionId == GAME_DND_CONDITION_URI }
                ?.key
        }.getOrNull()
        if (found != null) {
            saved.edit { putString(K_ZEN_RULE_ID, found) }
            return found
        }
        val policy = ZenPolicy.Builder()
            .allowAlarms(true)
            .allowMedia(true)
            .allowSystem(false)
            .showPeeking(false)
            .showFullScreenIntent(false)
            .showLights(false)
            .build()
        val rule = AutomaticZenRule.Builder(GAME_DND_RULE_NAME, GAME_DND_CONDITION_URI)
            .setConfigurationActivity(ComponentName(context, SettingsActivity::class.java))
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            .setZenPolicy(policy)
            .setEnabled(true)
            .build()
        return runCatching {
            notifications.addAutomaticZenRule(rule)?.also { id ->
                saved.edit { putString(K_ZEN_RULE_ID, id) }
            }
        }.onFailure { e ->
            Log.w(TAG, "addAutomaticZenRule failed: ${e.message}")
        }.getOrNull()
    }

    private companion object {
        const val TAG = "SessionTweaks"
        const val RINGER_KEEP = 3
        const val HEADS_UP_SETTING = "heads_up_notifications_enabled"
        const val GAME_DND_RULE_NAME = "Pentas Game DND"
        val GAME_DND_CONDITION_URI: Uri = Uri.parse("condition://org.yasvara.pentas/game_dnd")

        const val K_ACTIVE = "active"
        const val K_AUTO_BRIGHTNESS = "auto_brightness"
        const val K_RINGER = "ringer"
        const val K_HEADS_UP = "heads_up"
        const val K_ZEN_RULE_ID = "zen_rule_id"
        const val K_DND = "dnd"
        const val K_THREE_SCREENSHOT = "three_screenshot"
    }
}
