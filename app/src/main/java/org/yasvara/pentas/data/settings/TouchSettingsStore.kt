/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data.settings

import org.yasvara.pentas.data.SettingsIO
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-game touch settings for the vendor touch HAL: scan rate / OSS THP interpolation,
 * anti-overshoot damping, response, edge rejection, expert preset, and fine tuning modes (2..6).
 */
@Singleton
class TouchSettingsStore @Inject constructor(private val io: SettingsIO) {

    companion object {
        const val KEY_TOUCH_SUPER_REPORT = "pentas_touch_super_report"
        const val KEY_TOUCH_EDGE_FILTER_V2 = "pentas_touch_edge_filter"
        const val KEY_TOUCH_STABLE = "pentas_touch_stable"
        const val KEY_TOUCH_GRIP_SUPPRESSION = "pentas_touch_grip_suppression"
        const val KEY_TOUCH_SCAN_RATE = "pentas_touch_scan_rate"
        const val KEY_TOUCH_THP_DAMPING = "pentas_touch_thp_damping"
        const val KEY_TOUCH_THP_PROFILE = "pentas_touch_thp_profile"
        const val KEY_TOUCH_UP_THRESHOLD = "pentas_touch_up_threshold"
        const val KEY_TOUCH_TOLERANCE = "pentas_touch_tolerance"
        const val KEY_TOUCH_AIM_SENSITIVITY = "pentas_touch_aim_sensitivity"
        const val KEY_TOUCH_TAP_STABILITY = "pentas_touch_tap_stability"
        const val KEY_TOUCH_EXPERT_MODE = "pentas_touch_expert_mode"

        const val DEFAULT_TUNE_LEVEL = 2
        const val MIN_TUNE_LEVEL = 0
        const val MAX_TUNE_LEVEL = 4

        const val DEFAULT_EXPERT_MODE = 1
        const val MIN_EXPERT_MODE = 1
        const val MAX_EXPERT_MODE = 3

        const val DEFAULT_THP_DAMPING = 35
        const val DEFAULT_THP_PROFILE = "balanced"
    }

    fun superReport(pkg: String) = io.getPerAppBoolean(KEY_TOUCH_SUPER_REPORT, pkg, true)

    /** Super report only where the user turned it on, for backends that must not default to on. */
    fun superReportChosen(pkg: String) = io.getPerAppBoolean(KEY_TOUCH_SUPER_REPORT, pkg, false)
    fun setSuperReport(pkg: String, v: Boolean) = io.putPerApp(KEY_TOUCH_SUPER_REPORT, pkg, v)

    /** Target scan / interpolation rate in Hz. Falls back to legacy [superReport] when unset. */
    fun scanRateHz(pkg: String): Int {
        val stored = io.getPerAppInt(KEY_TOUCH_SCAN_RATE, pkg, 0)
        return if (stored > 0) stored else if (superReport(pkg)) 480 else 240
    }

    fun setScanRateHz(pkg: String, hz: Int) {
        io.putPerApp(KEY_TOUCH_SCAN_RATE, pkg, hz)
        io.putPerApp(KEY_TOUCH_SUPER_REPORT, pkg, hz >= 480)
    }

    /** OSS THP anti-overshoot damping (0..100). */
    fun thpDamping(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_THP_DAMPING, pkg, DEFAULT_THP_DAMPING).coerceIn(0, 100)

    fun setThpDamping(pkg: String, damping: Int) =
        io.putPerApp(KEY_TOUCH_THP_DAMPING, pkg, damping.coerceIn(0, 100))

    /** OSS THP DSP profile (`"balanced"`, `"fps"`, `"moba"`). */
    fun thpProfile(pkg: String): String =
        io.getPerAppString(KEY_TOUCH_THP_PROFILE, pkg, DEFAULT_THP_PROFILE)

    fun setThpProfile(pkg: String, profile: String) =
        io.putPerApp(KEY_TOUCH_THP_PROFILE, pkg, profile)

    fun stable(pkg: String) = io.getPerAppBoolean(KEY_TOUCH_STABLE, pkg, false)
    fun setStable(pkg: String, v: Boolean) = io.putPerApp(KEY_TOUCH_STABLE, pkg, v)

    fun edgeFilter(pkg: String) =
        io.getPerAppInt(KEY_TOUCH_EDGE_FILTER_V2, pkg, 0).coerceIn(0, 3)

    fun setEdgeFilter(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_EDGE_FILTER_V2, pkg, level.coerceIn(0, 3))

    fun gripSuppression(pkg: String) =
        io.getPerAppInt(KEY_TOUCH_GRIP_SUPPRESSION, pkg, 0).coerceIn(0, 3)

    fun setGripSuppression(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_GRIP_SUPPRESSION, pkg, level.coerceIn(0, 3))

    fun upThreshold(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_UP_THRESHOLD, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setUpThreshold(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_UP_THRESHOLD, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun tolerance(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_TOLERANCE, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setTolerance(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_TOLERANCE, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun aimSensitivity(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_AIM_SENSITIVITY, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setAimSensitivity(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_AIM_SENSITIVITY, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun tapStability(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_TAP_STABILITY, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setTapStability(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_TAP_STABILITY, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun expertMode(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_EXPERT_MODE, pkg, DEFAULT_EXPERT_MODE)
            .coerceIn(MIN_EXPERT_MODE, MAX_EXPERT_MODE)

    fun setExpertMode(pkg: String, preset: Int) =
        io.putPerApp(KEY_TOUCH_EXPERT_MODE, pkg, preset.coerceIn(MIN_EXPERT_MODE, MAX_EXPERT_MODE))

    fun removeAll(pkg: String) = listOf(
        KEY_TOUCH_SUPER_REPORT,
        KEY_TOUCH_EDGE_FILTER_V2,
        KEY_TOUCH_STABLE,
        KEY_TOUCH_GRIP_SUPPRESSION,
        KEY_TOUCH_SCAN_RATE,
        KEY_TOUCH_THP_DAMPING,
        KEY_TOUCH_THP_PROFILE,
        KEY_TOUCH_UP_THRESHOLD,
        KEY_TOUCH_TOLERANCE,
        KEY_TOUCH_AIM_SENSITIVITY,
        KEY_TOUCH_TAP_STABILITY,
        KEY_TOUCH_EXPERT_MODE,
    ).forEach { io.putPerApp(it, pkg, null) }
}
