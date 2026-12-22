/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.touch

import kotlin.math.sqrt

/**
 * Windowed touch sample rate, interval jitter (std-dev in ms), and max spike telemetry.
 * Feed every sample time (history included) via [addSample] or sub-ms [addSampleNanos], then [update].
 */
class RateMeter {
    private companion object {
        const val WINDOW_NS = 1_000_000_000L
        const val MIN_WINDOW_NS = 100_000_000L
        const val INSTANT_DEPTH = 48
        const val MAX_DELTA_NS = 101_000_000L
        const val NS_PER_MS = 1_000_000L
        const val NS_PER_MS_D = 1_000_000.0
    }

    private val windowSamplesNs = ArrayDeque<Long>()
    private val dispatchSamplesNs = ArrayDeque<Long>()
    private val recentDeltasNs = ArrayDeque<Long>()
    private var lastSampleNs = -1L

    var averageHz: Int = 0; private set
    var instantHz: Int = 0; private set
    var dispatchHz: Int = 0; private set
    var peakHz: Int = 0; private set
    var tracking: Boolean = false; private set

    /** Sample standard deviation of recent inter-sample intervals (ms). */
    var jitterMs: Float = 0f; private set
    /** Mean inter-sample interval of the recent window (ms). */
    var meanDeltaMs: Float = 0f; private set
    /** Largest inter-sample interval spike recorded since [reset] (ms, sub-ms precision). */
    var maxSpikeMs: Float = 0f; private set
    var minDeltaMs: Long = 0L; private set
    var maxDeltaMs: Long = 0L; private set
    /** Total samples fed since [reset] (all fingers' timeline). */
    var sampleCount: Int = 0; private set

    fun reset() {
        tracking = true
        windowSamplesNs.clear()
        dispatchSamplesNs.clear()
        recentDeltasNs.clear()
        lastSampleNs = -1L
        averageHz = 0
        instantHz = 0
        dispatchHz = 0
        peakHz = 0
        jitterMs = 0f
        meanDeltaMs = 0f
        maxSpikeMs = 0f
        minDeltaMs = 0L
        maxDeltaMs = 0L
        sampleCount = 0
    }

    fun stop() { tracking = false }

    fun addSample(timeMs: Long) = addSampleNanos(timeMs * NS_PER_MS)

    /** Sub-millisecond sample feed for high-rate (720/960/1920 Hz) benchmarking. */
    fun addSampleNanos(timeNs: Long) {
        sampleCount++
        val last = lastSampleNs
        if (last >= 0L && timeNs >= last) {
            val deltaNs = timeNs - last
            if (deltaNs < MAX_DELTA_NS) {
                recentDeltasNs.addLast(deltaNs)
                while (recentDeltasNs.size > INSTANT_DEPTH) recentDeltasNs.removeFirst()
                val deltaMsFloat = (deltaNs / NS_PER_MS_D).toFloat()
                val deltaMsLong = deltaNs / NS_PER_MS
                if (deltaNs > 0L && (minDeltaMs == 0L || deltaMsLong < minDeltaMs)) {
                    minDeltaMs = deltaMsLong
                }
                if (deltaMsLong > maxDeltaMs) maxDeltaMs = deltaMsLong
                if (deltaMsFloat > maxSpikeMs) maxSpikeMs = deltaMsFloat
            }
        }
        lastSampleNs = timeNs
        windowSamplesNs.addLast(timeNs)
    }

    fun addDispatch(timeMs: Long) = addDispatchNanos(timeMs * NS_PER_MS)

    fun addDispatchNanos(timeNs: Long) {
        dispatchSamplesNs.addLast(timeNs)
    }

    fun update(nowMs: Long) = updateNanos(nowMs * NS_PER_MS)

    fun updateNanos(nowNs: Long) {
        averageHz = windowedRate(windowSamplesNs, nowNs)
        dispatchHz = windowedRate(dispatchSamplesNs, nowNs)
        val n = recentDeltasNs.size
        var sumNs = 0L
        for (d in recentDeltasNs) sumNs += d
        instantHz = if (sumNs > 0L) ((n * 1_000_000_000L) / sumNs).toInt() else 0
        meanDeltaMs = if (n > 0) (sumNs.toDouble() / n / NS_PER_MS_D).toFloat() else 0f
        if (tracking && instantHz > peakHz) peakHz = instantHz
        jitterMs = if (n > 1) {
            val meanMs = sumNs.toDouble() / n / NS_PER_MS_D
            var variance = 0.0
            for (d in recentDeltasNs) {
                val diff = (d / NS_PER_MS_D) - meanMs
                variance += diff * diff
            }
            sqrt(variance / (n - 1)).toFloat()
        } else {
            0f
        }
    }

    private fun windowedRate(samples: ArrayDeque<Long>, nowNs: Long): Int {
        while (samples.isNotEmpty() && nowNs - samples.first() > WINDOW_NS) samples.removeFirst()
        if (samples.isEmpty()) return 0
        val durationNs = nowNs - samples.first()
        return if (durationNs > MIN_WINDOW_NS) {
            ((samples.size * 1_000_000_000L) / durationNs).toInt()
        } else {
            samples.size
        }
    }
}
