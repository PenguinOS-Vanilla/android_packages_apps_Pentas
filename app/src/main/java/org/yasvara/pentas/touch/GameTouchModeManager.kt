/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.touch

import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemProperties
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
 * Owns the game touch profile on the vendor / OSS THP touch HAL: game mode for the whole session,
 * scan rate & OSS THP interpolation (60..15360 Hz) with anti-overshoot damping, response level,
 * edge rejection, expert preset and fine tuning modes (2..6 + THP 1051..1055). Orientation comes
 * from [TouchOrientationRelay].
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

    enum class ScanRateOption(
        val hz: Int,
        val shortLabel: String,
        val fullLabel: String,
        val multiplier: Int,
        val experimental: Boolean,
    ) {
        HZ_60(60, "60", "60 Hz", 0, false),
        HZ_120(120, "120", "120 Hz", 0, false),
        HZ_240(240, "240", "240 Hz (Raw)", 1, false),
        HZ_480(480, "480", "480 Hz (2×)", 2, false),
        HZ_720(720, "720", "720 Hz (3×)", 3, true),
        HZ_960(960, "960", "960 Hz (4×)", 4, true),
        HZ_1000(1000, "1000", "1000 Hz", 4, true),
        HZ_1920(1920, "1920", "1920 Hz (8×)", 8, true),
        HZ_3840(3840, "4K", "3840 Hz (16×)", 16, true),
        HZ_7680(7680, "8K", "7680 Hz (32×)", 32, true),
        HZ_15360(15360, "16K", "15360 Hz (64×)", 64, true);

        companion object {
            val standard: List<ScanRateOption> = listOf(HZ_60, HZ_120, HZ_240, HZ_480)
            val experimentalOss: List<ScanRateOption> = listOf(HZ_720, HZ_960, HZ_1000, HZ_1920)
            val ultraExperimentalOss: List<ScanRateOption> = listOf(HZ_3840, HZ_7680, HZ_15360)
            fun fromHz(hz: Int): ScanRateOption =
                entries.firstOrNull { it.hz == hz } ?: HZ_240
        }
    }

    enum class ThpDspProfile(
        val propValue: String,
        val label: String,
        val halCode: Int,
    ) {
        BALANCED("balanced", "Balanced", 0),
        FPS("fps", "FPS", 1),
        MOBA("moba", "MOBA", 2);

        companion object {
            fun fromProp(value: String?): ThpDspProfile =
                entries.firstOrNull { it.propValue.equals(value, ignoreCase = true) } ?: BALANCED
        }
    }

    companion object {
        private const val TAG = "GameTouchModeManager"

        private const val PROP_THP_TRANSPORT = "vendor.thp.transport"
        const val TRANSPORT_SHM = "SHM"
        const val TRANSPORT_EVDEV = "EVDEV"

        const val EDGE_OFF = 0
        const val EDGE_LOW = 1
        const val EDGE_MEDIUM = 2
        const val EDGE_HIGH = 3

        const val EXPERT_CLASSIC = 1
        const val EXPERT_PRO = 2
        const val EXPERT_EXTREME = 3

        /** Panel rate in game mode. */
        const val REPORT_RATE_GAME = 240

        /** Panel rate otherwise — also the NT36532's power-on default. */
        const val REPORT_RATE_NORMAL = 120

        /** Boosted sampling on drivers without the HAL's super report. Reads fail with EINVAL. */
        private const val BUMP_SAMPLE_RATE = "/sys/devices/virtual/touch/touch_dev/bump_sample_rate"
        private val BUMP = Ledger.Target.WriteOnlyNode(BUMP_SAMPLE_RATE)
    }

    private val client = XiaomiTouchFeatureClient
    @Volatile private var currentPackage: String? = null
    @Volatile private var isSessionActive = false

    private val main = Handler(Looper.getMainLooper())
    private val workerThread = HandlerThread("GameTouchWorker").apply { start() }
    private val worker = Handler(workerThread.looper)

    init {
        client.addRestartListener { post { if (isSessionActive) applyUserSettingsSync() } }
        post { refreshTransportSync() }
    }

    /** Touch work runs in order on [worker]; a failing HAL or node must not crash the process. */
    private fun post(block: () -> Unit) {
        worker.post { runCatching(block).onFailure { Log.w(TAG, "Touch update failed", it) } }
    }

    val isAvailable: Boolean get() = client.isAvailable

    private val halSuperReport: Boolean
        get() = isAvailable && client.isModeSupported(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE)

    private val bumpWritable: Boolean by lazy { KernelNodeIO.isWritable(BUMP_SAMPLE_RATE) }

    /** Whether boosted panel sampling is available, through the HAL or the bump node. */
    val supportsSuperReport: Boolean get() = halSuperReport || bumpWritable

    /** The kernel's input-side edge/grip filter. */
    val supportsKernelFilter: Boolean get() = KernelTouchFilterClient.isAvailable

    /** Whether any backend takes an edge rejection level. */
    val supportsEdgeFilter: Boolean get() = supportsKernelFilter || isAvailable

    /** Whether the active HAL implements Yasvara's OSS THP custom interpolation modes (20000/20001). */
    val supportsOssThpInterpolation: Boolean
        get() = client.supportsOssThpInterpolation()

    /** Session mirrors of the per-app values, shared by Tuner and quick controls. */
    val superReportEnabled: MutableState<Boolean> = mutableStateOf(false)
    val targetScanRateHz = mutableIntStateOf(REPORT_RATE_GAME)
    val thpDamping = mutableIntStateOf(TouchSettingsStore.DEFAULT_THP_DAMPING)
    val thpDspProfile: MutableState<ThpDspProfile> = mutableStateOf(ThpDspProfile.BALANCED)
    val activeTransport: MutableState<String> = mutableStateOf(TRANSPORT_EVDEV)
    val ossThpFallbackActive: MutableState<Boolean> = mutableStateOf(false)
    val edgeFilterLevel = mutableIntStateOf(EDGE_OFF)
    val gripSuppressionLevel = mutableIntStateOf(EDGE_OFF)
    val fastResponse: MutableState<Boolean> = mutableStateOf(true)
    val upThresholdLevel = mutableIntStateOf(TouchSettingsStore.DEFAULT_TUNE_LEVEL)
    val toleranceLevel = mutableIntStateOf(TouchSettingsStore.DEFAULT_TUNE_LEVEL)
    val aimSensitivityLevel = mutableIntStateOf(TouchSettingsStore.DEFAULT_TUNE_LEVEL)
    val tapStabilityLevel = mutableIntStateOf(TouchSettingsStore.DEFAULT_TUNE_LEVEL)
    val expertModePreset = mutableIntStateOf(EXPERT_CLASSIC)

    /** The actual panel rate, read from the driver rather than inferred. */
    val reportRateHz = mutableIntStateOf(REPORT_RATE_NORMAL)

    // ──────────────────────────────────────────────────────────────────
    // Session lifecycle
    // ──────────────────────────────────────────────────────────────────

    fun onGameStart(packageName: String) {
        currentPackage = packageName
        isSessionActive = true
        post {
            if (!isSessionActive || currentPackage != packageName) return@post
            if (isAvailable) {
                client.setModePackageName(XiaomiTouchFeatureClient.MODE_GAME_PACKAGE_NAME, packageName)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_START, 1)
            } else {
                Log.w(TAG, "Touch HAL unavailable")
            }
            applyUserSettingsSync()
            Log.i(TAG, "Game touch session started: $packageName")
        }
    }

    fun onGameStop() {
        if (!isSessionActive) return
        currentPackage = null
        isSessionActive = false
        postToMain {
            superReportEnabled.value = false
            targetScanRateHz.intValue = REPORT_RATE_NORMAL
            thpDspProfile.value = ThpDspProfile.BALANCED
            ossThpFallbackActive.value = false
            edgeFilterLevel.intValue = EDGE_OFF
            gripSuppressionLevel.intValue = EDGE_OFF
            fastResponse.value = true
            upThresholdLevel.intValue = TouchSettingsStore.DEFAULT_TUNE_LEVEL
            toleranceLevel.intValue = TouchSettingsStore.DEFAULT_TUNE_LEVEL
            aimSensitivityLevel.intValue = TouchSettingsStore.DEFAULT_TUNE_LEVEL
            tapStabilityLevel.intValue = TouchSettingsStore.DEFAULT_TUNE_LEVEL
            expertModePreset.intValue = EXPERT_CLASSIC
        }
        post {
            pushBump(false)
            if (supportsKernelFilter) {
                KernelTouchFilterClient.apply(KernelTouchFilterClient.Profile(orientation = kernelOrientation()))
            }
            if (isAvailable) {
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_START, 0)
                if (supportsOssThpInterpolation) {
                    client.setTouchMode(XiaomiTouchFeatureClient.MODE_YASVARA_THP_INTERP_RATE, 0)
                    client.setTouchMode(
                        XiaomiTouchFeatureClient.MODE_YASVARA_THP_PROFILE,
                        ThpDspProfile.BALANCED.halCode,
                    )
                }
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_HIGH_REPORT_RATE, 0)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_EDGE_FILTER, EDGE_OFF)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_EDGE_FILTER, EDGE_OFF)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_TOUCH_UP_THRESHOLD, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_UP_THRESHOLD, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_JITTER_TOLERANCE, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_TOLERANCE, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_AIM_SENSITIVITY, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_AIM_SENSITIVITY, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_TAP_STABILITY, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_TAP_STABILITY, TouchSettingsStore.DEFAULT_TUNE_LEVEL)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_EXPERT_PRESET, EXPERT_CLASSIC)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_MOVE_JITTER, 0)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE, 0)
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_MODE, 0)
                refreshReportRateSync()
            }
            Log.i(TAG, "Game touch session stopped")
        }
    }

    /** Re-arm the HAL after the panel resumes. */
    fun onScreenOn() {
        if (!isSessionActive) return
        applyUserSettings()
        Log.d(TAG, "Re-armed touch state after resume")
    }

    /**
     * Applies the current package's values asynchronously on the serialized touch worker.
     * Game mode goes first: the HAL lays out its game edge zones only when the edge level
     * or orientation arrives while game mode is on.
     */
    fun applyUserSettings() {
        post { applyUserSettingsSync() }
    }

    private fun applyUserSettingsSync() {
        val pkg = currentPackage ?: return
        if (!isSessionActive) return
        val rate = ScanRateOption.fromHz(touchSettings.scanRateHz(pkg)).hz
        val damping = touchSettings.thpDamping(pkg)
        val profile = thpProfile(pkg)
        val boosted = superReport(pkg)
        val edge = touchSettings.edgeFilter(pkg)
        val grip = touchSettings.gripSuppression(pkg)
        val fast = !touchSettings.stable(pkg)
        val up = touchSettings.upThreshold(pkg)
        val tol = touchSettings.tolerance(pkg)
        val aim = touchSettings.aimSensitivity(pkg)
        val tap = touchSettings.tapStability(pkg)
        val expert = touchSettings.expertMode(pkg)
        postToMain {
            targetScanRateHz.intValue = rate
            superReportEnabled.value = boosted
            thpDamping.intValue = damping
            thpDspProfile.value = profile
            edgeFilterLevel.intValue = edge
            gripSuppressionLevel.intValue = grip
            fastResponse.value = fast
            upThresholdLevel.intValue = up
            toleranceLevel.intValue = tol
            aimSensitivityLevel.intValue = aim
            tapStabilityLevel.intValue = tap
            expertModePreset.intValue = expert
        }
        if (!halSuperReport) pushBump(boosted)
        applyKernelProfile()
        if (!isAvailable) {
            refreshTransportSync()
            return
        }
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_MODE, 1)
        pushScanRate(rate, damping)
        pushThpProfile(profile)
        pushEdgeFilter(edge)
        pushExpertPreset(expert)
        pushUpThreshold(up)
        pushTolerance(tol)
        pushAimSensitivity(aim)
        pushTapStability(tap)
        pushResponse(fast)
        refreshReportRateSync(rate)
    }

    private inline fun postToMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            main.post { block() }
        }
    }

    // ──────────────────────────────────────────────────────────────────
    // Super report & Scan rate / OSS THP interpolation
    // ──────────────────────────────────────────────────────────────────

    /**
     * The HAL's super report follows the stored scan rate, boosted by default. The bump node is
     * the ROM's own switch too, so Pentas sets it only for a game the user turned it on for.
     */
    fun superReport(pkg: String): Boolean =
        if (halSuperReport) touchSettings.scanRateHz(pkg) >= 480 else touchSettings.superReportChosen(pkg)

    /** Quick-toggle entry point — applies to whichever game is in session. */
    fun toggleSuperReport(enabled: Boolean) {
        val pkg = currentPackage ?: run {
            Log.w(TAG, "toggleSuperReport with no active session")
            return
        }
        setSuperReport(pkg, enabled)
    }

    fun setSuperReport(pkg: String, enabled: Boolean) {
        val current = touchSettings.scanRateHz(pkg)
        val nextRate = when {
            enabled && current < 480 -> 480
            !enabled && current >= 480 -> 240
            else -> current
        }
        setScanRateHz(pkg, nextRate)
    }

    /**
     * The bump node can't be read back, so the ledger tracks it: "1" only while a game the user
     * turned it on for is in session, and "0" only to undo Pentas's own "1".
     */
    private fun pushBump(enabled: Boolean) {
        if (!bumpWritable) return
        ledger.edit { if (enabled) hold(BUMP, "1", session = true, orig = "0") else release(BUMP) }
    }

    fun scanRateHz(pkg: String): Int = ScanRateOption.fromHz(touchSettings.scanRateHz(pkg)).hz

    fun setScanRateHz(pkg: String, hz: Int) {
        val normalized = ScanRateOption.fromHz(hz).hz
        val activeForPkg = pkg == currentPackage && isSessionActive
        if (activeForPkg) {
            targetScanRateHz.intValue = normalized
            superReportEnabled.value = normalized >= 480
        }
        post {
            touchSettings.setScanRateHz(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (!halSuperReport) pushBump(normalized >= 480)
            if (isAvailable) {
                val damping = touchSettings.thpDamping(pkg)
                pushScanRate(normalized, damping)
                val active = refreshReportRateSync(normalized)
                Log.i(TAG, "Scan rate set to ${normalized}Hz for $pkg -> active ${active}Hz")
            }
        }
    }

    fun thpDamping(pkg: String): Int = touchSettings.thpDamping(pkg)

    fun setThpDamping(pkg: String, damping: Int) {
        val normalized = damping.coerceIn(0, 100)
        val activeForPkg = pkg == currentPackage && isSessionActive
        if (activeForPkg) {
            thpDamping.intValue = normalized
        }
        post {
            touchSettings.setThpDamping(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable && supportsOssThpInterpolation) {
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_YASVARA_THP_DAMPING, normalized)
            }
        }
    }

    fun thpProfile(pkg: String): ThpDspProfile =
        ThpDspProfile.fromProp(touchSettings.thpProfile(pkg))

    fun setThpProfile(pkg: String, profile: ThpDspProfile) {
        val activeForPkg = pkg == currentPackage && isSessionActive
        if (activeForPkg) {
            thpDspProfile.value = profile
        }
        post {
            touchSettings.setThpProfile(pkg, profile.propValue)
            if (pkg != currentPackage || !isSessionActive) return@post
            pushThpProfile(profile)
            refreshTransportSync()
        }
    }

    private fun pushThpProfile(profile: ThpDspProfile) {
        if (isAvailable && supportsOssThpInterpolation) {
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_YASVARA_THP_PROFILE, profile.halCode)
        }
    }

    /** Applies a live OSS THP DSP profile from Touch Lab off the UI thread. */
    fun applyLabThpProfile(profile: ThpDspProfile, pkg: String? = null) {
        postToMain { thpDspProfile.value = profile }
        post {
            if (pkg != null) {
                touchSettings.setThpProfile(pkg, profile.propValue)
            }
            pushThpProfile(profile)
            refreshTransportSync()
            Log.i(TAG, "Touch Lab DSP profile set to ${profile.propValue}")
        }
    }

    /** Reads `vendor.thp.transport` on [workerThread] into [activeTransport]. */
    fun refreshTransport() {
        post { refreshTransportSync() }
    }

    private fun refreshTransportSync(): String {
        val raw = runCatching { SystemProperties.get(PROP_THP_TRANSPORT, "") }.getOrDefault("")
        val resolved = if (raw.equals("shm", ignoreCase = true)) TRANSPORT_SHM else TRANSPORT_EVDEV
        postToMain { activeTransport.value = resolved }
        return resolved
    }

    private fun pushScanRate(targetHz: Int, damping: Int): Boolean {
        val boost = targetHz >= 480
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE, if (boost) 1 else 0)
        client.setTouchMode(
            XiaomiTouchFeatureClient.MODE_THP_HIGH_REPORT_RATE,
            if (targetHz >= 240) 1 else 0,
        )
        val ossSupported = supportsOssThpInterpolation
        val fallback: Boolean
        if (targetHz > 480) {
            if (ossSupported) {
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_HAL_REPORT_RATE, targetHz)
                val applied = client.setTouchMode(
                    XiaomiTouchFeatureClient.MODE_YASVARA_THP_INTERP_RATE,
                    targetHz,
                )
                client.setTouchMode(
                    XiaomiTouchFeatureClient.MODE_YASVARA_THP_DAMPING,
                    damping.coerceIn(0, 100),
                )
                fallback = !applied
                if (!applied) {
                    client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_HAL_REPORT_RATE, 480)
                }
            } else {
                // Graceful fallback on stock vendor blob: cap at stock 480 Hz super-report boost.
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_HAL_REPORT_RATE, 480)
                fallback = true
                Log.d(TAG, "OSS THP mode 20000 unavailable on stock HAL; falling back to 480 Hz")
            }
        } else {
            fallback = false
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_HAL_REPORT_RATE, targetHz)
            if (ossSupported) {
                client.setTouchMode(
                    XiaomiTouchFeatureClient.MODE_YASVARA_THP_INTERP_RATE,
                    if (targetHz == 480) 480 else 0,
                )
                if (targetHz == 480) {
                    client.setTouchMode(
                        XiaomiTouchFeatureClient.MODE_YASVARA_THP_DAMPING,
                        damping.coerceIn(0, 100),
                    )
                }
            }
        }
        postToMain { ossThpFallbackActive.value = fallback }
        return fallback
    }

    /**
     * Applies a live scan rate for the full-screen Touch Lab debugger off the UI thread.
     * Arms `MODE_GAME_MODE` so high scan rates and OSS THP mode 20000 work even outside
     * an active game session. When [pkg] is provided, persists the chosen rate too.
     */
    fun applyLabScanRate(hz: Int, pkg: String? = null) {
        val normalized = ScanRateOption.fromHz(hz).hz
        postToMain {
            targetScanRateHz.intValue = normalized
            superReportEnabled.value = normalized >= 480
        }
        post {
            if (pkg != null) {
                touchSettings.setScanRateHz(pkg, normalized)
            }
            if (!isAvailable) return@post
            val damping = pkg?.let { touchSettings.thpDamping(it) } ?: thpDamping.intValue
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_MODE, 1)
            pushScanRate(normalized, damping)
            val active = refreshReportRateSync(normalized)
            Log.i(TAG, "Touch Lab scan rate set to ${normalized}Hz -> active ${active}Hz")
        }
    }

    /**
     * Restores the touch HAL after leaving the full-screen Touch Lab:
     * re-applies the active game session if one is running, otherwise returns to normal mode.
     */
    fun releaseLabOverride() {
        post {
            if (isSessionActive) {
                applyUserSettingsSync()
                return@post
            }
            if (!isAvailable) return@post
            if (supportsOssThpInterpolation) {
                client.setTouchMode(XiaomiTouchFeatureClient.MODE_YASVARA_THP_INTERP_RATE, 0)
            }
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_HIGH_REPORT_RATE, 0)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_SUPER_REPORT_RATE, 0)
            client.setTouchMode(XiaomiTouchFeatureClient.MODE_GAME_MODE, 0)
            postToMain {
                superReportEnabled.value = false
                ossThpFallbackActive.value = false
                targetScanRateHz.intValue = REPORT_RATE_NORMAL
            }
            refreshReportRateSync(REPORT_RATE_NORMAL)
            Log.i(TAG, "Touch Lab override released")
        }
    }

    /** Publish the panel's real scan rate asynchronously off the main thread. */
    fun refreshReportRate() {
        post { refreshReportRateSync() }
    }

    private fun refreshReportRateSync(expectedTargetHz: Int = targetScanRateHz.intValue): Int {
        if (!isAvailable) {
            postToMain { reportRateHz.intValue = REPORT_RATE_NORMAL }
            return REPORT_RATE_NORMAL
        }
        val reported = client.getModeCurValue(XiaomiTouchFeatureClient.MODE_THP_HAL_REPORT_RATE)
        val resolved = when {
            reported > 0 -> reported
            isSessionActive -> if (ossThpFallbackActive.value) 480 else expectedTargetHz
            else -> REPORT_RATE_NORMAL
        }
        postToMain { reportRateHz.intValue = resolved }
        refreshTransportSync()
        return resolved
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
        val fast = !stable
        if (pkg == currentPackage && isSessionActive) {
            fastResponse.value = fast
        }
        post {
            touchSettings.setStable(pkg, stable)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushResponse(fast)
            }
        }
    }

    /** The fast locks live in the panel config; the HAL's level 1 widens them to the stock distances. */
    private fun pushResponse(fast: Boolean) {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_MOVE_JITTER, if (fast) 0 else 1)
    }

    // ──────────────────────────────────────────────────────────────────
    // Edge rejection (Mode 7 + THP 1055)
    // ──────────────────────────────────────────────────────────────────

    fun edgeFilter(pkg: String): Int = touchSettings.edgeFilter(pkg)

    fun setEdgeFilter(pkg: String, level: Int) {
        val normalized = level.coerceIn(EDGE_OFF, EDGE_HIGH)
        if (pkg == currentPackage && isSessionActive) {
            edgeFilterLevel.intValue = normalized
        }
        post {
            touchSettings.setEdgeFilter(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) pushEdgeFilter(normalized)
            applyKernelProfile()
        }
    }

    fun gripSuppression(pkg: String): Int = touchSettings.gripSuppression(pkg)

    fun setGripSuppression(pkg: String, level: Int) {
        val normalized = level.coerceIn(EDGE_OFF, EDGE_HIGH)
        if (pkg == currentPackage && isSessionActive) gripSuppressionLevel.intValue = normalized
        post {
            touchSettings.setGripSuppression(pkg, normalized)
            if (pkg == currentPackage && isSessionActive) applyKernelProfile()
        }
    }

    /** Keeps the kernel filter's grip edges on the long sides the game is held by. */
    fun onConfigurationChanged() = post { if (isSessionActive) applyKernelProfile() }

    private fun applyKernelProfile() {
        val pkg = currentPackage ?: return
        if (!supportsKernelFilter) return
        val profile = KernelTouchFilterClient.Profile(
            edgeFilter = touchSettings.edgeFilter(pkg),
            gripSuppression = touchSettings.gripSuppression(pkg),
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

    /** The HAL's game edge zones stay off where the kernel filter does edge rejection. */
    private fun pushEdgeFilter(requested: Int) {
        val level = if (supportsKernelFilter) EDGE_OFF else requested
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_EDGE_FILTER, level)
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_EDGE_FILTER, level)
    }

    // ──────────────────────────────────────────────────────────────────
    // Full Xiaomi TouchFeature tuning modes (2..6 + THP 1051..1054)
    // ──────────────────────────────────────────────────────────────────

    fun upThreshold(pkg: String): Int = touchSettings.upThreshold(pkg)

    fun setUpThreshold(pkg: String, level: Int) {
        val normalized = level.coerceIn(TouchSettingsStore.MIN_TUNE_LEVEL, TouchSettingsStore.MAX_TUNE_LEVEL)
        if (pkg == currentPackage && isSessionActive) {
            upThresholdLevel.intValue = normalized
        }
        post {
            touchSettings.setUpThreshold(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushUpThreshold(normalized)
            }
        }
    }

    private fun pushUpThreshold(level: Int) {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_TOUCH_UP_THRESHOLD, level)
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_UP_THRESHOLD, level)
    }

    fun tolerance(pkg: String): Int = touchSettings.tolerance(pkg)

    fun setTolerance(pkg: String, level: Int) {
        val normalized = level.coerceIn(TouchSettingsStore.MIN_TUNE_LEVEL, TouchSettingsStore.MAX_TUNE_LEVEL)
        if (pkg == currentPackage && isSessionActive) {
            toleranceLevel.intValue = normalized
        }
        post {
            touchSettings.setTolerance(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushTolerance(normalized)
            }
        }
    }

    private fun pushTolerance(level: Int) {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_JITTER_TOLERANCE, level)
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_TOLERANCE, level)
    }

    fun aimSensitivity(pkg: String): Int = touchSettings.aimSensitivity(pkg)

    fun setAimSensitivity(pkg: String, level: Int) {
        val normalized = level.coerceIn(TouchSettingsStore.MIN_TUNE_LEVEL, TouchSettingsStore.MAX_TUNE_LEVEL)
        if (pkg == currentPackage && isSessionActive) {
            aimSensitivityLevel.intValue = normalized
        }
        post {
            touchSettings.setAimSensitivity(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushAimSensitivity(normalized)
            }
        }
    }

    private fun pushAimSensitivity(level: Int) {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_AIM_SENSITIVITY, level)
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_AIM_SENSITIVITY, level)
    }

    fun tapStability(pkg: String): Int = touchSettings.tapStability(pkg)

    fun setTapStability(pkg: String, level: Int) {
        val normalized = level.coerceIn(TouchSettingsStore.MIN_TUNE_LEVEL, TouchSettingsStore.MAX_TUNE_LEVEL)
        if (pkg == currentPackage && isSessionActive) {
            tapStabilityLevel.intValue = normalized
        }
        post {
            touchSettings.setTapStability(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushTapStability(normalized)
            }
        }
    }

    private fun pushTapStability(level: Int) {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_TUNE_TAP_STABILITY, level)
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_THP_FINE_TAP_STABILITY, level)
    }

    fun expertMode(pkg: String): Int = touchSettings.expertMode(pkg)

    fun setExpertMode(pkg: String, preset: Int) {
        val normalized = preset.coerceIn(EXPERT_CLASSIC, EXPERT_EXTREME)
        if (pkg == currentPackage && isSessionActive) {
            expertModePreset.intValue = normalized
        }
        post {
            touchSettings.setExpertMode(pkg, normalized)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushExpertPreset(normalized)
            }
        }
    }

    private fun pushExpertPreset(preset: Int) {
        client.setTouchMode(XiaomiTouchFeatureClient.MODE_EXPERT_PRESET, preset)
    }

    /** Resets expert preset and fine tuning sliders (modes 2..6) back to hardware defaults. */
    fun resetFineTuning(pkg: String) {
        val def = TouchSettingsStore.DEFAULT_TUNE_LEVEL
        if (pkg == currentPackage && isSessionActive) {
            expertModePreset.intValue = EXPERT_CLASSIC
            upThresholdLevel.intValue = def
            toleranceLevel.intValue = def
            aimSensitivityLevel.intValue = def
            tapStabilityLevel.intValue = def
        }
        post {
            touchSettings.setExpertMode(pkg, EXPERT_CLASSIC)
            touchSettings.setUpThreshold(pkg, def)
            touchSettings.setTolerance(pkg, def)
            touchSettings.setAimSensitivity(pkg, def)
            touchSettings.setTapStability(pkg, def)
            if (pkg != currentPackage || !isSessionActive) return@post
            if (isAvailable) {
                pushExpertPreset(EXPERT_CLASSIC)
                pushUpThreshold(def)
                pushTolerance(def)
                pushAimSensitivity(def)
                pushTapStability(def)
            }
        }
    }

    fun setPanelOrientation(rotation: Int): Boolean =
        isAvailable && client.setTouchMode(XiaomiTouchFeatureClient.MODE_PANEL_ORIENTATION, rotation)

    fun queryModeBounds(modeId: Int): XiaomiTouchFeatureClient.ModeBounds =
        client.getModeBounds(modeId)

    fun queryModeWhitelist(vararg modeIds: Int): String? =
        client.getModeWhitelist(*modeIds)
}
