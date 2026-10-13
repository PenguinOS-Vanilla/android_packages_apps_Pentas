/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas

import android.app.Application
import android.content.Context
import android.os.Process
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.HiltAndroidApp
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.cache.BannerBitmapCache
import javax.inject.Inject

/**
 * The persistent main process runs only the control plane ([ControlPlane]): on PenguinOS no
 * system_server service applies thermal profiles, touch orientation or the global clocks.
 * Screens and game sessions live in ":ui".
 */
@HiltAndroidApp(Application::class)
class Pentas : Hilt_Pentas() {
    @Inject lateinit var control: dagger.Lazy<ControlPlane>
    @Inject lateinit var banners: BannerBitmapCache
    @Inject lateinit var icons: AppIconCache

    private val recovery by lazy { getSharedPreferences("pentas_recovery", MODE_PRIVATE) }

    /** A stale resource table after an in-place update shows up here; respawn once to reload it. */
    override fun attachBaseContext(base: Context) {
        val ok = runCatching { super.attachBaseContext(base); resources.getString(android.R.string.ok) }.isSuccess
        if (!ok) respawn()
    }

    override fun onCreate() {
        super.onCreate()
        recovery.edit { putInt(KEY_RESTARTS, 0) }
        if (getProcessName() != packageName) return
        // The control plane must never take the persistent process down with it.
        runCatching { control.get().start() }.onFailure { Log.e(TAG, "Control plane failed to start", it) }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            banners.evictAll()
            icons.clear()
        }
    }

    private fun respawn() = runCatching {
        val n = recovery.getInt(KEY_RESTARTS, 0)
        if (n < 3) {
            recovery.edit(commit = true) { putInt(KEY_RESTARTS, n + 1) }
            Process.killProcess(Process.myPid())
        }
    }

    private companion object {
        const val TAG = "Pentas"
        const val KEY_RESTARTS = "restart_attempts"
    }
}
