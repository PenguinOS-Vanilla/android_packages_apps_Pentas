/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.audio

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Observable, live Dolby state shared by every surface that shows it. */
@Singleton
class DolbyController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val controlLock = Mutex()
    private val initialBackend = DolbyBridge.backend(context)
    private val _state = mutableStateOf(
        DolbyBridge.Status(available = initialBackend != DolbyBridge.Backend.NONE, backend = initialBackend),
    )

    /** Read this in a composition to subscribe; read [isAvailable] elsewhere. */
    val state: DolbyBridge.Status get() = _state.value
    val isAvailable: Boolean get() = _state.value.available
    val enabledState: State<Boolean> = derivedStateOf { _state.value.enabled }

    init {
        // The Dolby apps report their own changes; Nada's are picked up when a surface opens.
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        runCatching {
            when (initialBackend) {
                DolbyBridge.Backend.XIAOMI -> DolbyBridge.controlUri(context)?.let {
                    context.contentResolver.registerContentObserver(it, false, observer)
                }
                DolbyBridge.Backend.LUNARIS -> {
                    context.contentResolver.registerContentObserver(
                        Settings.Global.getUriFor(DolbyBridge.SETTINGS_DAP_ACTIVE), false, observer)
                    context.contentResolver.registerContentObserver(
                        Settings.Global.getUriFor(DolbyBridge.SETTINGS_PROFILE_ACTIVE), false, observer)
                }
                DolbyBridge.Backend.NADA, DolbyBridge.Backend.NONE -> Unit
            }
        }
        if (_state.value.available) refresh()
    }

    /** Settings and the output device change it behind our back; call when a surface opens. */
    fun refresh() = update { DolbyBridge.status(context) }

    fun setEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(enabled = enabled)
        update { DolbyBridge.setEnabled(context, enabled) }
    }

    /** Selecting a profile also turns Dolby on. */
    fun setProfile(profile: Int) {
        _state.value = _state.value.copy(enabled = true, profile = profile, homeProfile = profile)
        update { DolbyBridge.setProfile(context, profile) }
    }

    private fun update(op: () -> DolbyBridge.Status) {
        scope.launch {
            controlLock.withLock {
                val status = runCatching(op).getOrNull() ?: return@withLock
                main.post { _state.value = status }
            }
        }
    }
}
