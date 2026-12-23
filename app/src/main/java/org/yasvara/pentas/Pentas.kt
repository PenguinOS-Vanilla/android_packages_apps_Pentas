/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
 * Screens and game sessions live in ":ui", which exits when neither is left.
 */
@HiltAndroidApp(Application::class)
class Pentas : Hilt_Pentas() {
    @Inject lateinit var control: dagger.Lazy<ControlPlane>
    @Inject lateinit var banners: BannerBitmapCache
    @Inject lateinit var icons: AppIconCache

    private val recovery by lazy { getSharedPreferences("pentas_recovery", MODE_PRIVATE) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var openActivities = 0
    private var startedActivities = 0
    private var sessionActive = false

    private val idleExitRunnable = Runnable {
        if (!sessionActive && openActivities == 0) {
            banners.evictAll()
            icons.clear()
            Process.killProcess(Process.myPid())
        }
    }

    /** A stale resource table after an in-place update shows up here; respawn once to reload it. */
    override fun attachBaseContext(base: Context) {
        val ok = runCatching { super.attachBaseContext(base); resources.getString(android.R.string.ok) }.isSuccess
        if (!ok) respawn()
    }

    override fun onCreate() {
        super.onCreate()
        recovery.edit { putInt(KEY_RESTARTS, 0) }
        if (getProcessName() == packageName) {
            // The control plane must never take the persistent process down with it.
            runCatching { control.get().start() }.onFailure { Log.e(TAG, "Control plane failed to start", it) }
            return
        }
        // Only ":ui" exits when idle: the main process has to stay up.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            // Created, not started: a screen in the background can hold unsaved edits.
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                openActivities++
                cancelIdleExit()
            }

            override fun onActivityDestroyed(activity: Activity) {
                openActivities = (openActivities - 1).coerceAtLeast(0)
                scheduleIdleExitIfIdle()
            }

            override fun onActivityStarted(activity: Activity) {
                startedActivities++
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
            }

            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    fun onSessionBound() {
        sessionActive = true
        cancelIdleExit()
    }

    fun onSessionEnded() {
        sessionActive = false
        scheduleIdleExitIfIdle()
    }

    private fun cancelIdleExit() {
        mainHandler.removeCallbacks(idleExitRunnable)
    }

    private fun scheduleIdleExitIfIdle() {
        mainHandler.removeCallbacks(idleExitRunnable)
        if (!sessionActive && openActivities == 0) {
            mainHandler.postDelayed(idleExitRunnable, IDLE_EXIT_DELAY_MS)
        }
    }

    fun evictCachesIfNoUi() {
        if (startedActivities == 0) {
            banners.evictAll()
            icons.clear()
        }
    }

    fun evictBannersIfNoUi() {
        if (startedActivities == 0) {
            banners.evictAll()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN ||
            (startedActivities == 0 && level >= TRIM_MEMORY_RUNNING_LOW)
        ) {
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
        // Exit before Android's 10s cached-app freezer so an idle ":ui" occupies 0 KB RAM.
        const val IDLE_EXIT_DELAY_MS = 5_000L
    }
}
