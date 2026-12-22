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
import androidx.core.content.edit
import dagger.hilt.android.HiltAndroidApp
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.cache.BannerBitmapCache
import javax.inject.Inject

/**
 * On-demand Pentas UI and game-session process. Thermal policy and touch orientation live in
 * system_server, and user clock caps are persisted to mi_thermal_engine via system properties,
 * so this process stays unloaded when no game/video session or Pentas screen is open.
 */
@HiltAndroidApp(Application::class)
class Pentas : Hilt_Pentas() {
    @Inject lateinit var banners: BannerBitmapCache
    @Inject lateinit var icons: AppIconCache

    private val recovery by lazy { getSharedPreferences("pentas_recovery", MODE_PRIVATE) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var startedActivities = 0
    private var sessionActive = false

    private val idleExitRunnable = Runnable {
        if (!sessionActive && startedActivities == 0) {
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
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                cancelIdleExit()
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                scheduleIdleExitIfIdle()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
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
        if (!sessionActive && startedActivities == 0) {
            mainHandler.postDelayed(idleExitRunnable, IDLE_EXIT_DELAY_MS)
        }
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
        const val KEY_RESTARTS = "restart_attempts"
        // Exit before Android's 10s cached-app freezer so idle Pentas occupies 0 KB RAM.
        const val IDLE_EXIT_DELAY_MS = 5_000L
    }
}
