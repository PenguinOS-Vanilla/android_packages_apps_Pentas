/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.luwes

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Luwes, per game: how extra frames are scheduled (pure multiplier or target FPS), how they are
 * generated (extrapolate, interpolate, or dynamic), whether screen-fixed HUD is kept out of them,
 * and whose motion estimation makes them.
 *
 * On the wire this is the Luwes section of the game's framefx channel
 * (frameworks/libs/framefx/include/framefx/channel.h, "Luwes section v1"). Off is no section,
 * so a game with nothing else on is not armed at all.
 */
data class LuwesSettings(
    val multiplier: Int = OFF,
    val mode: Mode = Mode.EXTRAPOLATE,
    val hudProtection: Boolean = true,
    val engine: Engine = Engine.QUALCOMM,
    val pacing: PacingMode = PacingMode.MULTIPLIER,
    val targetFps: Int = 0,
    val capReal: Boolean = false,
) {
    enum class Mode(val wire: Int) {
        /** The real frame first, generated ones projected past it: no added latency. */
        EXTRAPOLATE(0),

        /** Generated frames between the last two real ones: smoother, one interval later. */
        INTERPOLATE(1),

        /** Switches cleanly between Interpolate and Extrapolate with 1-frame real-only bridges. */
        DYNAMIC(2),
    }

    enum class Engine {
        /** Qualcomm's AFME on Adreno's optical flow hardware, where the device has it. */
        QUALCOMM,

        /** Luwes's own block search, on any GPU. */
        LUWES,
    }

    enum class PacingMode {
        /** Pure frame insertion (2×–4×) without capping the game's real render rate. */
        MULTIPLIER,

        /** Generate frames to fill up to a target display FPS, with optional real-FPS cap. */
        TARGET_FPS,
    }

    val on: Boolean
        get() = when (pacing) {
            PacingMode.MULTIPLIER -> multiplier in MIN..MAX
            PacingMode.TARGET_FPS -> targetFps in MIN_TARGET_FPS..MAX_TARGET_FPS
        }

    /** The channel section; empty removes it. */
    fun encode(): ByteArray {
        if (!on) return ByteArray(0)
        val isTarget = pacing == PacingMode.TARGET_FPS
        val flags = (if (hudProtection) FLAG_HUD else 0) or
            (if (engine == Engine.LUWES) FLAG_OWN else 0) or
            (if (isTarget) FLAG_PACING_TARGET else 0) or
            (if (isTarget && capReal) FLAG_CAP_REAL else 0)
        return byteArrayOf(
            MAJOR.toByte(),
            (if (isTarget) 0 else multiplier).toByte(),
            mode.wire.toByte(),
            flags.toByte(),
            (if (isTarget) targetFps else 0).toByte(),
            0, 0, 0,
        )
    }

    companion object {
        const val SECTION_ID = 1
        const val OFF = 0
        const val MIN = 2
        const val MAX = 4
        const val MIN_TARGET_FPS = 30
        const val MAX_TARGET_FPS = 240

        /** Lowest real frame rate generation runs from. */
        const val MIN_BASE_FPS = 30f

        private const val SIZE = 8
        private const val MAJOR = 1
        private const val FLAG_HUD = 1
        private const val FLAG_OWN = 2
        private const val FLAG_PACING_TARGET = 4
        private const val FLAG_CAP_REAL = 8
        private const val ALL_FLAGS = FLAG_HUD or FLAG_OWN or FLAG_PACING_TARGET or FLAG_CAP_REAL

        /** Strict, like the engine: anything but a well-formed section reads as off. */
        fun decode(bytes: ByteArray?): LuwesSettings {
            if (bytes == null || bytes.size != SIZE || bytes[0].toInt() != MAJOR) return LuwesSettings()
            val multiplier = bytes[1].toInt() and 0xff
            val mode = Mode.entries.firstOrNull { it.wire == (bytes[2].toInt() and 0xff) }
            val flags = bytes[3].toInt() and 0xff
            val targetFps = bytes[4].toInt() and 0xff
            if (mode == null || (flags and ALL_FLAGS.inv()) != 0 || (5 until SIZE).any { bytes[it].toInt() != 0 }) {
                return LuwesSettings()
            }
            val isTarget = (flags and FLAG_PACING_TARGET) != 0
            val capReal = (flags and FLAG_CAP_REAL) != 0
            if (isTarget) {
                if (multiplier != 0 || targetFps !in MIN_TARGET_FPS..MAX_TARGET_FPS) return LuwesSettings()
            } else {
                if (multiplier !in MIN..MAX || targetFps != 0 || capReal) return LuwesSettings()
            }
            return LuwesSettings(
                multiplier = if (isTarget) OFF else multiplier,
                mode = mode,
                hudProtection = (flags and FLAG_HUD) != 0,
                engine = if ((flags and FLAG_OWN) != 0) Engine.LUWES else Engine.QUALCOMM,
                pacing = if (isTarget) PacingMode.TARGET_FPS else PacingMode.MULTIPLIER,
                targetFps = if (isTarget) targetFps else 0,
                capReal = capReal,
            )
        }

        /** Multipliers worth offering on a [hz] panel: the base never drops under 30 fps. */
        fun multipliers(hz: Float): List<Int> = (MIN..MAX).filter { hz / it >= MIN_BASE_FPS - 1e-3f }

        /** Target FPS presets supported by a [hz] panel. */
        fun targetFpsPresets(hz: Float): List<Int> {
            val ceiling = hz.roundToInt().coerceIn(MIN_TARGET_FPS, MAX_TARGET_FPS)
            val base = listOf(60, 90, 120, 144).filter { it <= ceiling }
            return if (base.isEmpty() || base.last() < ceiling) (base + ceiling).distinct() else base
        }

        /** What the engine runs for [multiplier] on a [hz] panel; 1 means none. */
        fun effective(multiplier: Int, hz: Float): Int {
            var m = multiplier.coerceIn(1, MAX)
            while (m > 1 && hz / m < MIN_BASE_FPS - 1e-3f) m--
            return m
        }

        /** "45 → 135": the game's held rate and what reaches the panel. */
        fun cadence(multiplier: Int, hz: Float): String = "${fps(hz / multiplier)} → ${fps(hz)}"

        /** A frame rate as short as it is exact: 135, 67.5, 33.75. */
        fun fps(value: Float): String =
            String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}
