/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.session

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.yasvara.pentas.Pentas
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.charging.ChargingProfileRepository
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.SettingsIO
import org.yasvara.pentas.data.fpsstats.FpsStatsCollector
import org.yasvara.pentas.data.fpsstats.FpsStatsRepository
import org.yasvara.pentas.luwes.Luwes
import org.yasvara.pentas.overlay.OverlayState
import org.yasvara.pentas.overlay.Sidebar
import org.yasvara.pentas.overlay.monitor.WidgetOverlay
import org.yasvara.pentas.overlay.tiles.TileRegistry
import org.yasvara.pentas.telemetry.FpsInteractor
import org.yasvara.pentas.telemetry.network.NetworkTelemetry
import org.yasvara.pentas.telemetry.network.WifiLowLatencyLock
import org.yasvara.pentas.thermal.PerfTuner
import org.yasvara.pentas.touch.GameTouchModeManager
import javax.inject.Inject

/**
 * One bound session per foreground game or video app. system_server's PentasService binds
 * `pentas://session/<package>?mode=<n>`; the bind keeps this process at foreground priority
 * with no notification, and unbinding ends the session.
 */
@AndroidEntryPoint(Service::class)
class SessionService : Hilt_SessionService() {
    @Inject lateinit var session: ActiveSessionStore
    @Inject lateinit var state: OverlayState
    @Inject lateinit var sidebar: Sidebar
    @Inject lateinit var luwes: Luwes
    @Inject lateinit var tiles: TileRegistry
    @Inject lateinit var widgets: WidgetOverlay
    @Inject lateinit var tweaks: SessionTweaks
    @Inject lateinit var calls: CallPolicy
    @Inject lateinit var perApp: PerAppSettingStore
    @Inject lateinit var perf: PerfTuner
    @Inject lateinit var touch: GameTouchModeManager
    @Inject lateinit var network: NetworkTelemetry
    @Inject lateinit var fps: FpsInteractor
    @Inject lateinit var charging: ChargingProfileRepository
    @Inject lateinit var stats: FpsStatsCollector
    @Inject lateinit var statsRepo: FpsStatsRepository
    @Inject lateinit var io: SettingsIO
    @Inject lateinit var banners: BannerBitmapCache
    @Inject lateinit var icons: AppIconCache

    private val binder = Binder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "PentasSessionIO").apply { isDaemon = true }
    }
    private val wifiLock by lazy { WifiLowLatencyLock(this) }
    private var bound: Uri? = null
    private var statsJob: Job? = null

    private val screenOn = object : BroadcastReceiver() {
        // The panel drops back to its base report rate across suspend.
        override fun onReceive(c: Context, i: Intent) = touch.onScreenOn()
    }

    override fun onCreate() {
        super.onCreate()
        tiles.init()
        state.onGestureLock = sidebar::setGestureLock
        state.onStatsRecord = ::recordStats
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
    }

    override fun onBind(intent: Intent): IBinder {
        (application as? Pentas)?.onSessionBound()
        val uri = intent.data
        val pkg = uri?.takeIf { it.scheme == SCHEME && it.host == HOST }?.lastPathSegment
        if (pkg == null) {
            Log.w(TAG, "Bind without a session: $intent")
            return binder
        }
        bound = uri
        val mode = uri.getQueryParameter("mode")?.toIntOrNull() ?: SidebarMode.MODE_GAME
        if (session.currentPackage == pkg) changeMode(mode) else start(pkg, mode)
        return binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        // A newer session binds before the old one is dropped; only the current unbind ends it.
        if (intent.data == bound) {
            bound = null
            stop()
            (application as? Pentas)?.onSessionEnded()
        }
        return false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        sidebar.onConfigurationChanged()
    }

    private fun start(pkg: String, mode: Int) {
        if (session.isLive) stop()
        Log.i(TAG, "Start ${SidebarMode.toString(mode)} $pkg")
        session.start(pkg, mode)
        tweaks.restore()
        if (mode == SidebarMode.MODE_GAME) {
            startGame(pkg)
        } else if (mode == SidebarMode.MODE_VIDEO) {
            ioExecutor.execute { perApp.applySession(pkg, isGame = false) }
        }
        sidebar.start(pkg, mode)
        publish(pkg, mode)
    }

    /** Video and game sessions only touch the hardware for games. */
    private fun startGame(pkg: String) {
        runCatching { luwes.onSessionStart(pkg) }
        setBoost(true)
        tweaks.apply()
        ioExecutor.execute {
            io.setProp(PROP_SCHED_LIB, pkg)
            perApp.applySession(pkg, isGame = true)
            perf.applyForGame(pkg)
            charging.applyActiveProfile(pkg)
        }
        touch.onGameStart(pkg)
        wifiLock.acquire(pkg)
        network.start()
        widgets.start()
        calls.start()
    }

    private fun stopGame(pkg: String?) {
        recordStats(false)
        calls.stop()
        widgets.stop()
        network.stop()
        wifiLock.release()
        touch.onGameStop()
        ioExecutor.execute {
            charging.applyActiveProfile(null)
            perf.applyGlobal()
            perApp.clearSession(pkg)
            io.setProp(PROP_SCHED_LIB, "none")
        }
        // Hide HUD is for one session's footage, never the next start, unless it was asked
        // while the game ran unarmed and waits for that start.
        pkg?.let { runCatching { luwes.onSessionEnd(it) } }
        tweaks.restore()
        setBoost(false)
    }

    /** Playback started or stopped in the same app; a game never changes mode. */
    private fun changeMode(mode: Int) {
        if (session.mode == mode) return
        val pkg = session.currentPackage ?: return
        val wasVideo = session.mode == SidebarMode.MODE_VIDEO
        session.start(pkg, mode)
        if (mode == SidebarMode.MODE_VIDEO && !wasVideo) {
            ioExecutor.execute { perApp.applySession(pkg, isGame = false) }
        } else if (wasVideo && mode != SidebarMode.MODE_VIDEO) {
            ioExecutor.execute { perApp.clearSession(pkg) }
        }
        sidebar.modeChanged(mode)
    }

    private fun stop() {
        val pkg = session.currentPackage ?: return
        Log.i(TAG, "Stop $pkg")
        sidebar.end()
        if (session.isGame) {
            stopGame(pkg)
        } else {
            ioExecutor.execute { perApp.clearSession(pkg) }
        }
        fps.reset()
        session.stop()
        publish(null, SidebarMode.MODE_NONE)
    }

    private fun recordStats(on: Boolean) {
        val pkg = session.currentPackage
        if (on && pkg != null && !stats.isRecording.value) {
            val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            fps.start()
            stats.startRecording(pkg, label)
            state.statsRecording.value = true
            statsJob = scope.launch { stats.elapsedSeconds.collect { state.statsSeconds.intValue = it } }
        } else if (!on && stats.isRecording.value) {
            statsJob?.cancel()
            fps.dispose()
            state.statsRecording.value = false
            state.statsSeconds.intValue = 0
            stats.stopRecording()?.let {
                statsRepo.saveSession(it)
                Toast.makeText(this, "Session saved · ${it.durationSec}s", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * The overlay's main thread runs at display priority during a game. Its cpuset is left to
     * the bind: THREAD_GROUP_SYSTEM would join system-background, and nothing moves it back.
     */
    private fun setBoost(on: Boolean) {
        Process.setThreadPriority(if (on) Process.THREAD_PRIORITY_DISPLAY else Process.THREAD_PRIORITY_DEFAULT)
    }

    /** Read by Laras's Pentas tile: the live app and the last game played. */
    private fun publish(live: String?, mode: Int) = ioExecutor.execute {
        runCatching {
            Settings.System.putString(contentResolver, KEY_SESSION_LIVE, live.orEmpty())
            if (live != null && mode == SidebarMode.MODE_GAME) Settings.System.putString(contentResolver, KEY_LAST_GAME, live)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOn) }
        stop()
        banners.evictAll()
        icons.clear()
        scope.cancel()
        ioExecutor.shutdown()
        (application as? Pentas)?.onSessionEnded()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "Pentas"
        const val SCHEME = "pentas"
        const val HOST = "session"
        const val KEY_SESSION_LIVE = "pentas_session_live"
        const val KEY_LAST_GAME = "pentas_last_game"
        /** Read by init: the game process that gets the extra scheduler library. */
        private const val PROP_SCHED_LIB = "persist.sys.pentas.sched_lib_extra"
    }
}
