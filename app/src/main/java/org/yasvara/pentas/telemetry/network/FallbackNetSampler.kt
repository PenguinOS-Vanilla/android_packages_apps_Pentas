/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.telemetry.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.yasvara.pentas.telemetry.NetSnapshot
import kotlin.math.abs

/**
 * Device traffic, the active link and the latest ping, built into a [NetSnapshot] once a second
 * for ROMs without `pantaud`. Cellular traffic is TrafficStats' mobile count and the rest is
 * counted as Wi-Fi, which is what the sidebar splits it into.
 */
internal class FallbackNetSampler(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)

    private val wifiRxHist = ArrayDeque<Int>(HIST)
    private val cellRxHist = ArrayDeque<Int>(HIST)
    private val txHist = ArrayDeque<Int>(HIST)
    private val rttHist = ArrayDeque<Int>(HIST)

    suspend fun run(ping: NetworkPingMonitor, publish: (NetSnapshot) -> Unit) {
        var last = Counters.read()
        var lastAt = SystemClock.elapsedRealtime()
        var wifiSession = 0L
        var cellSession = 0L
        var lastRtt = -1
        var jitter = 0
        while (currentCoroutineContext().isActive) {
            delay(INTERVAL_MS)
            val now = SystemClock.elapsedRealtime()
            val cur = Counters.read()
            val sec = (now - lastAt).coerceAtLeast(1L) / 1000f
            val rx = delta(cur.totalRx, last.totalRx)
            val tx = delta(cur.totalTx, last.totalTx)
            val cellRx = delta(cur.mobileRx, last.mobileRx).coerceAtMost(rx)
            val cellTx = delta(cur.mobileTx, last.mobileTx).coerceAtMost(tx)
            val wifiRx = rx - cellRx
            val wifiTx = tx - cellTx
            wifiSession += wifiRx + wifiTx
            cellSession += cellRx + cellTx
            last = cur
            lastAt = now

            val caps = runCatching { cm?.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
            val mask = (if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) 1 else 0) or
                (if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) 2 else 0) or
                (if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) 4 else 0) or
                (if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) 8 else 0)
            @Suppress("DEPRECATION")
            val info = if (mask and 1 != 0) runCatching { wifi?.connectionInfo }.getOrNull() else null

            val rtt = ping.latencyMs.value
            if (rtt > 0 && rtt != lastRtt) {
                if (lastRtt > 0) jitter = abs(rtt - lastRtt)
                lastRtt = rtt
            }
            push(wifiRxHist, (wifiRx / 1024f / sec).toInt())
            push(cellRxHist, (cellRx / 1024f / sec).toInt())
            push(txHist, (tx / 1024f / sec).toInt())
            push(rttHist, rtt.coerceAtLeast(0))

            publish(
                NetSnapshot(
                    rxBps = (rx / sec).toLong(),
                    txBps = (tx / sec).toLong(),
                    wifiRxBps = (wifiRx / sec).toLong(),
                    wifiTxBps = (wifiTx / sec).toLong(),
                    cellRxBps = (cellRx / sec).toLong(),
                    cellTxBps = (cellTx / sec).toLong(),
                    wifiSessionKb = wifiSession / 1024L,
                    cellSessionKb = cellSession / 1024L,
                    rttMs = rtt.coerceAtLeast(0),
                    jitterMs = if (rtt > 0) jitter else 0,
                    wifiLinkMbps = info?.linkSpeed?.coerceAtLeast(0) ?: 0,
                    wifiFreqMhz = info?.frequency?.coerceAtLeast(0) ?: 0,
                    wifiRssiDbm = info?.rssi?.takeIf { it < 0 } ?: 0,
                    linkMask = mask,
                    wifiRxHistKbps = wifiRxHist.toList(),
                    cellRxHistKbps = cellRxHist.toList(),
                    txHistKbps = txHist.toList(),
                    rttHistMs = rttHist.toList(),
                ),
            )
        }
    }

    private class Counters(val totalRx: Long, val totalTx: Long, val mobileRx: Long, val mobileTx: Long) {
        companion object {
            fun read() = Counters(
                TrafficStats.getTotalRxBytes(), TrafficStats.getTotalTxBytes(),
                TrafficStats.getMobileRxBytes(), TrafficStats.getMobileTxBytes(),
            )
        }
    }

    /** A counter that is unsupported (-1) or went backwards (interface reset) counts as 0. */
    private fun delta(now: Long, before: Long): Long =
        if (now < 0L || before < 0L) 0L else (now - before).coerceAtLeast(0L)

    private fun push(hist: ArrayDeque<Int>, value: Int) {
        hist.addLast(value)
        while (hist.size > HIST) hist.removeFirst()
    }

    private companion object {
        const val INTERVAL_MS = 1000L
        const val HIST = 30
    }
}
