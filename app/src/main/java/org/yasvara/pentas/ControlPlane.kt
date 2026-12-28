/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import org.yasvara.pentas.device.Ledger
import org.yasvara.pentas.device.PlatformSupport
import org.yasvara.pentas.overlay.Sidebar
import org.yasvara.pentas.session.ForegroundAppTracker
import org.yasvara.pentas.thermal.PerfTuner
import org.yasvara.pentas.thermal.ThermalController
import org.yasvara.pentas.touch.TouchOrientationRelay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the persistent main process runs on PenguinOS, where Yasvara runs it in system_server:
 * thermal profiles, touch orientation and the global clock baseline. It also gives back what a
 * dead game session left behind. All of it runs on its own thread and none of it may throw out:
 * a crash loop of a persistent app escalates through RescueParty.
 */
@Singleton
class ControlPlane @Inject constructor(
    @ApplicationContext private val context: Context,
    private val thermal: dagger.Lazy<ThermalController>,
    private val relay: dagger.Lazy<TouchOrientationRelay>,
    private val perf: dagger.Lazy<PerfTuner>,
    private val foreground: ForegroundAppTracker,
    private val ledger: Ledger,
) {
    private val thread = HandlerThread("PentasControl").apply { start() }
    private val handler = Handler(thread.looper)

    /** Main process only, so cross-process preference caching never applies. */
    private val boot by lazy {
        context.createDeviceProtectedStorageContext().getSharedPreferences("pentas_boot", Context.MODE_PRIVATE)
    }

    fun start() {
        handler.post { guarded("start") { startOnThread() } }
    }

    private fun startOnThread() {
        if (crashLooping()) {
            safeMode()
            return
        }
        PlatformSupport.warm()
        heal()
        // No session can be live at boot, and a lock left from a crash would block edge swipes
        // everywhere: DisplayPolicy applies it with no foreground check.
        if (!ledger.sessionLive()) ledger.edit { reset(Sidebar.GESTURE_LOCK, "0") }
        foreground.addListener { handler.post { guarded("heal") { heal() } } }

        if (PlatformSupport.pentasService) {
            Log.i(TAG, "PentasService runs thermal and touch policy; control plane idle")
            return
        }
        guarded("thermal") { thermal.get().start() }
        guarded("touch orientation") { relay.get().start() }
        guarded("global clocks") { applyGlobalClocks() }
    }

    /** A ":ui" that died mid-game left its changes in the ledger; give them back. */
    private fun heal() {
        ledger.healDeadSession()
        // A session that ended because the phone was locked could not give this back.
        ledger.edit { if (!ledger.sessionLive()) release(Ledger.Target.AutoBrightness) }
    }

    /**
     * Applies the global clock baseline. Two starts in a row that die before [STABLE_MS] drop
     * the baseline, so a bad tuning cannot lock the user out.
     */
    private fun applyGlobalClocks() {
        val tuner = perf.get()
        val attempts = boot.getInt(KEY_PERF_ATTEMPTS, 0)
        if (attempts >= 2) {
            boot.edit(commit = true) { putInt(KEY_PERF_ATTEMPTS, 0) }
            tuner.saveGlobalProfile(PerfTuner.PerfProfile())
            Log.e(TAG, "Global clocks reset after $attempts unstable starts")
            return
        }
        boot.edit(commit = true) { putInt(KEY_PERF_ATTEMPTS, attempts + 1) }
        tuner.applyGlobal()
        handler.postDelayed({ guarded("stable") { boot.edit { putInt(KEY_PERF_ATTEMPTS, 0) } } }, STABLE_MS)
    }

    /** [LOOP_STARTS] starts within [LOOP_WINDOW_MS] of one boot: something here keeps crashing. */
    private fun crashLooping(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val token = ledger.bootToken()
        val earlier = boot.getString(KEY_STARTS, null)
            ?.takeIf { ledger.sameBoot(boot.getString(KEY_BOOT, null), token) }
            ?.split(',')?.mapNotNull { it.toLongOrNull() }
            ?.filter { it in (now - LOOP_WINDOW_MS)..now }
            .orEmpty()
        val starts = earlier + now
        // Committed before anything else runs, so the crash this guards against can't lose it.
        boot.edit(commit = true) {
            putString(KEY_BOOT, token)
            putString(KEY_STARTS, starts.takeLast(LOOP_STARTS).joinToString(","))
        }
        return starts.size >= LOOP_STARTS
    }

    /** Gives back every node and setting Pentas holds, starts nothing, and says so once. */
    private fun safeMode() {
        Log.e(TAG, "Control plane started $LOOP_STARTS times in ${LOOP_WINDOW_MS / 60_000} min; paused until reboot")
        guarded("safe-mode heal") {
            ledger.healDeadSession()
            ledger.releaseBaseline()
        }
        guarded("safe-mode notice") {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Pentas status", NotificationManager.IMPORTANCE_LOW)
            )
            nm.notify(
                NOTIFICATION_ID,
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle("Pentas paused thermal and clock control")
                    .setContentText("It stopped after repeated crashes and resumes after a reboot.")
                    .setStyle(
                        Notification.BigTextStyle().bigText(
                            "It stopped after repeated crashes, and the phone is back on its own " +
                                "thermal and clock settings. It resumes after a reboot."
                        )
                    )
                    .build(),
            )
        }
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.e(TAG, "$what failed", it) }
    }

    private companion object {
        const val TAG = "PentasControl"
        const val STABLE_MS = 90_000L
        const val LOOP_STARTS = 3
        const val LOOP_WINDOW_MS = 10 * 60_000L
        const val KEY_PERF_ATTEMPTS = "perf_apply_attempts"
        const val KEY_BOOT = "boot"
        const val KEY_STARTS = "starts"
        const val CHANNEL = "pentas_status"
        const val NOTIFICATION_ID = 1
    }
}
