/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.touch

import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import dagger.hilt.android.qualifiers.ApplicationContext
import org.yasvara.pentas.data.settings.TouchSettingsStore
import org.yasvara.pentas.device.Ledger
import org.yasvara.pentas.thermal.KernelNodeIO
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the game touch profile on the vendor touch HAL: game mode for the whole session, the
 * super-report boost, the response level and the game edge rejection level. Orientation comes from
 * [TouchOrientationRelay].
 *
 * Kernels without the HAL can still offer two things. The OSS touch_dev filter
 * ([KernelTouchFilterClient]) takes edge and grip rejection, and owns edge rejection wherever it
 * exists, so the HAL's game edge zones stay off rather than rejecting twice. The driver's
 * write-only `bump_sample_rate` node stands in for super report.
 */
@Singleton
class GameTouchModeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val touchSettings: TouchSettingsStore,
    private val ledger: Ledger,
) {

    companion object {
        private const val TAG = "GameTouchModeManager"

        const val EDGE_OFF = 0
        const val EDGE_LOW = 1
        const val EDGE_MEDIUM = 2
        const val EDGE_HIGH = 3

        /** Panel rate in game mode. */
        const val REPORT_RATE_GAME = 240

        /** Panel rate otherwise — also the NT36532's power-on default. */
        const val REPORT_RATE_NORMAL = 120

        /** Boosted sampling on drivers without the HAL's super report. Reads fail with EINVAL. */
        private const val BUMP_SAMPLE_RATE = "/sys/devices/virtual/touch/touch_dev/bump_sample_rate"
        private val BUMP = Ledger.Target.WriteOnlyNode(BUMP_SAMPLE_RATE)
    }

    private val client = XiaomiTouchFeatureClient
    private var currentPackage: String? = null
    private var isSessionActive = false

    private val main = Handler(Looper.getMainLooper())

    init {
        client.addRestartListener { main.post { if (isSessionActive) applyUserSettings() } }
    }

    val isAvailable: Boolean get() = client.isAvailable

    private val halSuperReport: Boolean
        get() = isAvailable && client.isModeSupported(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE)

    private val bumpWritable: Boolean by lazy { KernelNodeIO.isWritable(BUMP_SAMPLE_RATE) }

    /** Whether boosted panel sampling is available, through the HAL or the bump node. */
    val supportsSuperReport: Boolean get() = halSuperReport || bumpWritable

    /** Only the HAL reports the live scan rate. */
    val reportsScanRate: Boolean get() = isAvailable

    /** The kernel's input-side edge/grip filter. */
    val supportsKernelFilter: Boolean get() = KernelTouchFilterClient.isAvailable

    /** Whether any backend takes an edge rejection level. */
    val supportsEdgeFilter: Boolean get() = supportsKernelFilter || isAvailable

    /** Session mirrors of the per-app values, shared by Tuner and quick controls. */
    val superReportEnabled: MutableState<Boolean> = mutableStateOf(false)
    val edgeFilterLevel = mutableIntStateOf(EDGE_OFF)
    val gripSuppressionLevel = mutableIntStateOf(EDGE_OFF)
    val fastResponse: MutableState<Boolean> = mutableStateOf(true)

    /** The actual panel rate, read from the driver rather than inferred. */
    val reportRateHz = mutableIntStateOf(REPORT_RATE_NORMAL)

    // ──────────────────────────────────────────────────────────────────
    // Session lifecycle
    // ──────────────────────────────────────────────────────────────────

    fun onGameStart(packageName: String) {
        currentPackage = packageName
        isSessionActive = true
        if (isAvailable) {
            client.setModePackageName(XiaomiTouchFeatureClient.MODE_GAME_PACKAGE_NAME, packageName)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_START, 1)
        } else {
            Log.w(TAG, "Touch HAL unavailable")
        }
        applyUserSettings()
        Log.i(TAG, "Game touch session started: $packageName")
    }

    fun onGameStop() {
        if (!isSessionActive) return
        if (isAvailable) {
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_START, 0)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_EDGE_FILTER, EDGE_OFF)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_MOVE_JITTER, 0)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE, 0)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_MODE, 0)
        }
        pushBump(false)
        if (supportsKernelFilter) {
            KernelTouchFilterClient.apply(KernelTouchFilterClient.Profile(orientation = kernelOrientation()))
        }
        superReportEnabled.value = false
        edgeFilterLevel.intValue = EDGE_OFF
        gripSuppressionLevel.intValue = EDGE_OFF
        refreshReportRate()
        fastResponse.value = true
        currentPackage = null
        isSessionActive = false
        Log.i(TAG, "Game touch session stopped")
    }

    /** Re-arm the HAL after the panel resumes. */
    fun onScreenOn() {
        if (!isSessionActive) return
        applyUserSettings()
        Log.d(TAG, "Re-armed touch state after resume")
    }

    /**
     * Applies the current package's values. Game mode goes first: the HAL lays out its game edge
     * zones only when the edge level or orientation arrives while game mode is on.
     */
    fun applyUserSettings() {
        val pkg = currentPackage ?: return
        superReportEnabled.value = superReport(pkg)
        edgeFilterLevel.intValue = touchSettings.edgeFilter(pkg)
        gripSuppressionLevel.intValue = touchSettings.gripSuppression(pkg)
        fastResponse.value = !touchSettings.stable(pkg)
        if (isAvailable) {
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_MODE, 1)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE, if (superReportEnabled.value) 1 else 0)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_EDGE_FILTER, halEdgeLevel())
            pushResponse()
        }
        if (!halSuperReport) pushBump(superReportEnabled.value)
        applyKernelProfile()
        refreshReportRate()
    }

    /** Keeps the kernel filter's grip edges on the long sides the game is held by. */
    fun onConfigurationChanged() {
        if (isSessionActive) applyKernelProfile()
    }

    /** The HAL's game edge zones stay off where the kernel filter does edge rejection. */
    private fun halEdgeLevel(): Int = if (supportsKernelFilter) EDGE_OFF else edgeFilterLevel.intValue

    // ──────────────────────────────────────────────────────────────────
    // Super report
    // ──────────────────────────────────────────────────────────────────

    /**
     * The HAL's super report follows the stored choice, on by default. The bump node is the ROM's
     * own switch too, so Pentas sets it only for a game the user turned it on for.
     */
    fun superReport(pkg: String): Boolean =
        if (halSuperReport) touchSettings.superReport(pkg) else touchSettings.superReportChosen(pkg)

    /** Quick-toggle entry point — applies to whichever game is in session. */
    fun toggleSuperReport(enabled: Boolean) {
        val pkg = currentPackage ?: run {
            Log.w(TAG, "toggleSuperReport with no active session")
            return
        }
        setSuperReport(pkg, enabled)
    }

    fun setSuperReport(pkg: String, enabled: Boolean) {
        touchSettings.setSuperReport(pkg, enabled)
        if (pkg != currentPackage || !isSessionActive) return
        superReportEnabled.value = enabled
        if (isAvailable) client.setTouchMode(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE, if (enabled) 1 else 0)
        if (!halSuperReport) pushBump(enabled)
        refreshReportRate()
        Log.i(TAG, "Super report ${if (enabled) "ON" else "OFF"} for $pkg -> ${reportRateHz.intValue}Hz")
    }

    /**
     * The bump node can't be read back, so the ledger tracks it: "1" only while a game the user
     * turned it on for is in session, and "0" only to undo Pentas's own "1".
     */
    private fun pushBump(enabled: Boolean) {
        if (!bumpWritable) return
        ledger.edit { if (enabled) hold(BUMP, "1", session = true, orig = "0") else release(BUMP) }
    }

    /** Publish the panel's real scan rate. */
    fun refreshReportRate() {
        if (!isAvailable) {
            reportRateHz.intValue = REPORT_RATE_NORMAL
            return
        }
        val reported = client.getModeCurValue(XiaomiTouchFeatureClient.MODE_REPORT_RATE)
        reportRateHz.intValue = when {
            reported > 0 -> reported
            isSessionActive -> REPORT_RATE_GAME
            else -> REPORT_RATE_NORMAL
        }
    }

    // ──────────────────────────────────────────────────────────────────
    // Response
    // ──────────────────────────────────────────────────────────────────

    fun stable(pkg: String): Boolean = touchSettings.stable(pkg)

    /** Quick-toggle entry point — applies to whichever game is in session. */
    fun toggleFastResponse(enabled: Boolean) {
        currentPackage?.let { setStable(it, !enabled) }
    }

    fun setStable(pkg: String, stable: Boolean) {
        touchSettings.setStable(pkg, stable)
        if (pkg != currentPackage || !isSessionActive) return
        fastResponse.value = !stable
        if (isAvailable) pushResponse()
    }

    /** The fast locks live in the panel config; the HAL's level 1 widens them to the stock distances. */
    private fun pushResponse() {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_MOVE_JITTER, if (fastResponse.value) 0 else 1)
    }

    // ──────────────────────────────────────────────────────────────────
    // Edge rejection
    // ──────────────────────────────────────────────────────────────────

    fun edgeFilter(pkg: String): Int = touchSettings.edgeFilter(pkg)

    fun setEdgeFilter(pkg: String, level: Int) {
        val normalized = level.coerceIn(EDGE_OFF, EDGE_HIGH)
        touchSettings.setEdgeFilter(pkg, normalized)
        if (pkg != currentPackage || !isSessionActive) return
        edgeFilterLevel.intValue = normalized
        if (isAvailable) client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_EDGE_FILTER, halEdgeLevel())
        applyKernelProfile()
    }

    fun gripSuppression(pkg: String): Int = touchSettings.gripSuppression(pkg)

    fun setGripSuppression(pkg: String, level: Int) {
        val normalized = level.coerceIn(EDGE_OFF, EDGE_HIGH)
        touchSettings.setGripSuppression(pkg, normalized)
        if (pkg != currentPackage || !isSessionActive) return
        gripSuppressionLevel.intValue = normalized
        applyKernelProfile()
    }

    private fun applyKernelProfile() {
        if (!supportsKernelFilter) return
        val profile = KernelTouchFilterClient.Profile(
            edgeFilter = edgeFilterLevel.intValue,
            gripSuppression = gripSuppressionLevel.intValue,
            orientation = kernelOrientation(),
        )
        if (!KernelTouchFilterClient.apply(profile)) Log.w(TAG, "Kernel touch filter refused $profile")
    }

    private fun kernelOrientation(): Int =
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            KernelTouchFilterClient.ORIENTATION_LANDSCAPE
        } else {
            KernelTouchFilterClient.ORIENTATION_PORTRAIT
        }
}
