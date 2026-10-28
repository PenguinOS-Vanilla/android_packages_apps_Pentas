/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.telemetry.network

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.yasvara.pentas.telemetry.NetSnapshot
import org.yasvara.pentas.telemetry.TelemetryBus
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Network telemetry for the sidebar. `pantaud` samples traffic and passive TCP RTT on its own
 * (`TelemetryBus.netSnapshot`). Without it, a game session pings the game's servers with
 * [NetworkPingMonitor] and samples device traffic once a second into the same snapshot.
 */
@Singleton
class NetworkTelemetry @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bus: TelemetryBus,
) {
    val snapshot: StateFlow<NetSnapshot> get() = bus.netSnapshot

    private val ping = NetworkPingMonitor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var feed: Job? = null

    /** [gameUid] picks whose servers are pinged; 0 measures the network route instead. */
    fun start(gameUid: Int = 0) {
        if (bus.isNativeDaemonInstalled || feed != null) return
        ping.start(context, gameUid)
        feed = scope.launch { FallbackNetSampler(context).run(ping, bus::publishFallbackNet) }
    }

    /**
     * What the fallback's latency measures, or null when pantaud reports it. Read in a
     * composition to follow it.
     */
    val pingSource: PingSource? get() = if (bus.isNativeDaemonInstalled) null else ping.source.value

    fun stop() {
        val running = feed ?: return
        running.cancel()
        feed = null
        ping.stop()
        bus.publishFallbackNet(NetSnapshot())
    }
}
