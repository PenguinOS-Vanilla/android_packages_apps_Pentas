/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.thermal

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import org.yasvara.pentas.data.SettingsIO
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.device.Ledger
import org.yasvara.pentas.device.DeviceProfile
import org.yasvara.pentas.device.DeviceProfiles
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-game and global CPU/GPU clock limits, snapped to the kernel's frequency tables.
 *
 * When {@code mi_thermal_engine} is running, user CPU/GPU ceilings are published via
 * {@code persist.sys.mithermal.user_cpu_caps} and {@code persist.sys.mithermal.user_gpu_cap}
 * so the native daemon enforces {@code min(thermal_cap, user_cap)} with zero polling and zero
 * sysfs write races — even across reboots while Pentas stays unloaded at 0 KB.
 */
@Singleton
class PerfTuner @Inject constructor(
    @ApplicationContext context: Context,
    private val ledger: Ledger,
) {

    /**
     * One cpufreq policy. [policyIndex] is the kernel's `policyN`; [slot] is the 0-based
     * position in the thermal daemon's cluster array. Do not mix them up.
     */
    data class CpuCluster(
        val slot: Int,
        val policyIndex: Int,
        val name: String,
        val policyDir: String,
        val availableKhz: List<Long>,
        val governors: List<String>,
        val hwMinKhz: Long,
        val hwMaxKhz: Long,
        val defaultGovernor: String,
    )

    /** Immutable hardware description of the GPU. */
    data class GpuInfo(
        val availableHz: List<Long>,
        val governors: List<String>,
        val hwMinHz: Long,
        val hwMaxHz: Long,
        val defaultGovernor: String,
    )

    /** One cluster's requested tuning; nulls mean "hardware default". */
    data class ClusterTuning(
        val minKhz: Long? = null,
        val maxKhz: Long? = null,
        val governor: String? = null,
    ) {
        val isDefault get() = minKhz == null && maxKhz == null && governor == null
    }

    /** Whether a game runs on its own limits or on the global baseline. */
    object ClockScope {
        /** This app's own profile is the whole truth; unset = hardware default. */
        const val PER_APP = 0

        /** Ignore this app's profile — the global baseline stays in force. */
        const val GLOBAL = 1

        /** New apps tune themselves, not the phone. */
        const val DEFAULT = PER_APP
    }

    /** Full per-game tuning profile. Cluster map is keyed by [CpuCluster.policyIndex]. */
    data class PerfProfile(
        val clusters: Map<Int, ClusterTuning> = emptyMap(),
        val gpuMinHz: Long? = null,
        val gpuMaxHz: Long? = null,
        val gpuGovernor: String? = null,
    ) {
        val isDefault
            get() = clusters.values.all { it.isDefault } &&
                gpuMinHz == null && gpuMaxHz == null && gpuGovernor == null
    }

    /** Lazy: credential-encrypted storage is unavailable until user 0 unlocks. */
    private val prefs by lazy {
        context.getSharedPreferences("perf_tuner", Context.MODE_PRIVATE)
    }
    /** Applies are serialised: they mutate held-node state and order writes against readbacks. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) +
            // An apply that throws must not take the persistent process down with it.
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "Clock apply failed", e) }
    )

    private val deviceProfile: DeviceProfile by lazy { DeviceProfiles.get(context) }

    /** Clusters in policy order, which is also the thermal daemon's slot order. */
    val cpuClusters: List<CpuCluster> by lazy {
        deviceProfile.cpuClusters.mapIndexed { slot, spec ->
            val listedFrequencies = KernelNodeIO
                .readLongList("${spec.policyDir}/scaling_available_frequencies")
                .filter { it > 0L }
                .distinct()
                .sorted()
            val reportedMin = spec.hwMinKhz.takeIf { it > 0L }
                ?: KernelNodeIO.readLong(ThermalNodes.cpuHwMin(spec.policyDir))?.takeIf { it > 0L }
            val reportedMax = spec.hwMaxKhz.takeIf { it > 0L }
                ?: KernelNodeIO.readLong(ThermalNodes.cpuHwMax(spec.policyDir))?.takeIf { it > 0L }
            val frequencies = if (listedFrequencies.size > 1) listedFrequencies else if (
                reportedMin != null && reportedMax != null && reportedMax > reportedMin
            ) {
                listOf(reportedMin, reportedMax)
            } else listedFrequencies
            val fallbackMin = frequencies.firstOrNull() ?: 0L
            val fallbackMax = frequencies.lastOrNull() ?: fallbackMin
            val hwMin = reportedMin?.takeIf { reportedMax == null || it <= reportedMax }
                ?: fallbackMin
            val hwMax = reportedMax?.takeIf { it >= hwMin } ?: fallbackMax
            CpuCluster(
                slot = slot,
                policyIndex = spec.policyIndex,
                name = spec.name,
                policyDir = spec.policyDir,
                availableKhz = frequencies,
                governors = KernelNodeIO
                    .readTokenList("${spec.policyDir}/scaling_available_governors"),
                hwMinKhz = hwMin,
                hwMaxKhz = hwMax,
                defaultGovernor =
                    KernelNodeIO.read("${spec.policyDir}/scaling_governor") ?: "walt",
            )
        }
    }

    /** Detected GPU capabilities — derived from DeviceProfile's kgsl/devfreq node. */
    val gpuInfo: GpuInfo by lazy {
        val gpu = deviceProfile.gpu
        val listedFreqs = gpu?.availableFreqsPath
            ?.let { KernelNodeIO.readLongList(it) }
            ?.filter { it > 0L }
            ?.distinct()
            ?.sorted() ?: emptyList()
        val reportedMin = gpu?.devfreqMinPath?.let { KernelNodeIO.readLong(it)?.takeIf { value -> value > 0L } }
            ?: gpu?.minClockMhzPath?.let { KernelNodeIO.readLong(it)?.takeIf { value -> value > 0L }?.times(1_000_000L) }
        val reportedMax = gpu?.devfreqMaxPath?.let { KernelNodeIO.readLong(it)?.takeIf { value -> value > 0L } }
            ?: gpu?.maxClockMhzPath?.let { KernelNodeIO.readLong(it)?.takeIf { value -> value > 0L }?.times(1_000_000L) }
        val freqs = if (listedFreqs.size > 1) listedFreqs else if (
            reportedMin != null && reportedMax != null && reportedMax > reportedMin
        ) {
            listOf(reportedMin, reportedMax)
        } else listedFreqs
        GpuInfo(
            availableHz = freqs,
            governors = gpu?.availableGovernorsPath
                ?.let { KernelNodeIO.readTokenList(it) } ?: emptyList(),
            hwMinHz = if (listedFreqs.size > 1) freqs.first() else reportedMin ?: freqs.firstOrNull() ?: 0L,
            hwMaxHz = if (listedFreqs.size > 1) freqs.last() else reportedMax ?: freqs.lastOrNull() ?: 0L,
            defaultGovernor =
                gpu?.governorPath?.let { KernelNodeIO.read(it) } ?: "msm-adreno-tz",
        )
    }

    private val _activeProfile = MutableStateFlow<PerfProfile?>(null)
    val activeProfile: StateFlow<PerfProfile?> = _activeProfile.asStateFlow()

    /** [ClockScope] of the running session, so the overlay tuner can show it. */
    private val _activeScope = MutableStateFlow(ClockScope.DEFAULT)
    val activeScope: StateFlow<Int> = _activeScope.asStateFlow()

    private var activePackage: String? = null

    // ── Live telemetry (cheap fd-cached reads, safe at 1 Hz+) ───────────────

    /** The ceiling in force; lower than requested while thermal throttling is active. */
    fun cpuLiveMaxKhz(cluster: CpuCluster): Long =
        KernelNodeIO.readLong(ThermalNodes.cpuScalingMax(cluster.policyDir)) ?: 0L

    fun gpuLiveMaxHz(): Long {
        val gpu = deviceProfile.gpu
        return gpu?.devfreqMaxPath?.let { KernelNodeIO.readLong(it)?.takeIf { value -> value > 0L } }
            ?: gpu?.maxClockMhzPath?.let {
                KernelNodeIO.readLong(it)?.takeIf { value -> value > 0L }?.times(1_000_000L)
            }
            ?: 0L
    }

    /**
     * Clock controls apply only where the ROM lets Pentas write both ends of the range. On a
     * 6.6 kernel cpufreq is system-writable, but devfreq and kgsl stay root-only unless the
     * device tree hands them to system.
     */
    fun canTuneCpuRange(cluster: CpuCluster): Boolean =
        KernelNodeIO.isWritable(ThermalNodes.cpuScalingMin(cluster.policyDir)) &&
            KernelNodeIO.isWritable(ThermalNodes.cpuScalingMax(cluster.policyDir))

    fun canTuneGpuRange(): Boolean = gpuDevfreqRangeWritable() || gpuKgslRangeWritable()

    private fun gpuDevfreqRangeWritable(): Boolean {
        val gpu = deviceProfile.gpu ?: return false
        val minNode = gpu.devfreqMinPath ?: return false
        val maxNode = gpu.devfreqMaxPath ?: return false
        return KernelNodeIO.isWritable(minNode) && KernelNodeIO.isWritable(maxNode)
    }

    private fun gpuKgslRangeWritable(): Boolean {
        val gpu = deviceProfile.gpu ?: return false
        val minNode = gpu.minClockMhzPath ?: return false
        val maxNode = gpu.maxClockMhzPath ?: return false
        return KernelNodeIO.isWritable(minNode) && KernelNodeIO.isWritable(maxNode)
    }

    // ── Application ─────────────────────────────────────────────────────────

    /** Apply the saved tuning profile for [packageName] (game session start). */
    fun applyForGame(packageName: String) {
        scope.launch {
            activePackage = packageName
            val profile = loadProfile(packageName) ?: PerfProfile()
            _activeProfile.value = profile
            _activeScope.value = clockScope(packageName)
            applyProfile(effectiveProfile(packageName), session = true)
            if (!profile.isDefault) Log.i(TAG, "Applied perf profile for $packageName")
        }
    }

    /**
     * Persist a profile for any game (hub/per-app editor). Applied to the
     * kernel immediately only when that game is the active session.
     */
    fun saveProfileFor(packageName: String, profile: PerfProfile) {
        scope.launch {
            saveProfile(packageName, profile)
            if (packageName == activePackage) {
                _activeProfile.value = profile
                applyProfile(effectiveProfile(packageName), session = true)
            }
        }
    }

    // ── Clock scope (per app: own limits, or follow the global baseline) ────

    /** [ClockScope] saved for [packageName]; [ClockScope.DEFAULT] when unset. */
    fun clockScope(packageName: String): Int =
        prefs.getInt(scopeKey(packageName), ClockScope.DEFAULT)

    /** Persist the scope for [packageName], re-applying if it is the live session. */
    fun setClockScope(packageName: String, value: Int) {
        scope.launch {
            prefs.edit().putInt(scopeKey(packageName), value).apply()
            if (packageName == activePackage) {
                _activeScope.value = value
                applyProfile(effectiveProfile(packageName), session = true)
            }
            Log.i(TAG, "Clock scope for $packageName -> " +
                if (value == ClockScope.GLOBAL) "GLOBAL" else "PER_APP")
        }
    }

    /** Per-app scope applies only fields the user set; unset fields release their node. */
    private fun effectiveProfile(packageName: String): PerfProfile =
        if (clockScope(packageName) == ClockScope.GLOBAL) loadGlobalProfile()
        else loadProfile(packageName) ?: PerfProfile()

    private fun scopeKey(packageName: String) = "$SCOPE_PREFIX$packageName"

    // ── Global baseline ─────────────────────────────────────────────────────

    /** The baseline outside sessions and for games following the global scope. */
    fun loadGlobalProfile(): PerfProfile = loadProfile(GLOBAL_KEY) ?: PerfProfile()

    fun saveGlobalProfile(profile: PerfProfile) {
        scope.launch {
            saveProfile(GLOBAL_KEY, profile)
            // Outside a session the baseline *is* the live state; inside one it
            // is live only for a game that follows global, so the re-apply goes
            // through the same resolver the session start used.
            val pkg = activePackage
            applyProfile(if (pkg == null) profile else effectiveProfile(pkg), session = pkg != null)
            Log.i(TAG, "Global perf profile saved (default=${profile.isDefault})")
        }
    }

    /** Apply the global baseline — boot, and whenever a game session ends. */
    fun applyGlobal() {
        scope.launch {
            activePackage = null
            applyProfile(loadGlobalProfile(), session = false)
            _activeProfile.value = null
            _activeScope.value = ClockScope.DEFAULT
            Log.i(TAG, "Perf tuning restored to global baseline")
        }
    }

    /**
     * Writes [profile] in one ledger transaction. [session] marks a game's clocks, which a dead
     * session gets undone; the baseline is what they return to.
     */
    private fun applyProfile(profile: PerfProfile, session: Boolean) = ledger.edit {
        writeProfile(profile, session)
    }

    private fun Ledger.Tx.writeProfile(profile: PerfProfile, session: Boolean) {
        val daemonOwned = DeviceSupport.thermalDaemon

        // Publish ceilings to mi_thermal_engine first so it owns min(thermal, user) race-free
        // and persists global ceilings across reboots with zero persistent Pentas process.
        val cpuCaps = LongArray(4)
        cpuClusters.forEach { cluster ->
            val tuning = profile.clusters[cluster.policyIndex] ?: ClusterTuning()
            val minReq = snap(tuning.minKhz, cluster.availableKhz)
            val maxReq = snap(tuning.maxKhz, cluster.availableKhz)
            if (cluster.slot in 0 until 4) {
                cpuCaps[cluster.slot] = maxReq ?: 0L
            }
            val tunable = cluster.availableKhz.size > 1 && canTuneCpuRange(cluster)
            if (!tunable) {
                // Read-only here: nothing to write, and nothing Pentas could have held.
            } else if (daemonOwned) {
                // Only manage min_freq/governor directly; apply immediate cap-down if above req.
                applyNode(ThermalNodes.cpuScalingMin(cluster.policyDir), minReq, session)
                if (maxReq != null) {
                    val liveMax = KernelNodeIO.readLong(ThermalNodes.cpuScalingMax(cluster.policyDir))
                    if (liveMax != null && liveMax > maxReq) {
                        KernelNodeIO.write(ThermalNodes.cpuScalingMax(cluster.policyDir), maxReq)
                    }
                }
            } else {
                applyRange(
                    minNode = ThermalNodes.cpuScalingMin(cluster.policyDir),
                    maxNode = ThermalNodes.cpuScalingMax(cluster.policyDir),
                    minReq = minReq,
                    maxReq = maxReq,
                    hwMin = cluster.hwMinKhz,
                    hwMax = cluster.hwMaxKhz,
                    session = session,
                )
            }
            // Governors stay with the ROM unless it hands the node to system (H9).
            val governorNode = ThermalNodes.cpuGovernor(cluster.policyDir)
            if (tuning.governor == null || KernelNodeIO.isWritable(governorNode)) {
                applyGovernor(
                    node = governorNode,
                    requested = tuning.governor,
                    supported = cluster.governors,
                    session = session,
                )
            }
        }
        SettingsIO.trySetProp(PROP_USER_CPU_CAPS, cpuCaps.joinToString(","))

        val gpu = deviceProfile.gpu
        if (gpuInfo.availableHz.size > 1) {
            val minHz = snap(profile.gpuMinHz, gpuInfo.availableHz)
            val maxHz = snap(profile.gpuMaxHz, gpuInfo.availableHz)
            SettingsIO.trySetProp(PROP_USER_GPU_CAP, (maxHz ?: 0L).toString())
            val devfreqMin = gpu?.devfreqMinPath
            val devfreqMax = gpu?.devfreqMaxPath
            val kgslMin = gpu?.minClockMhzPath
            val kgslMax = gpu?.maxClockMhzPath
            val devfreqWritable = devfreqMin != null && devfreqMax != null && gpuDevfreqRangeWritable()
            val kgslWritable = kgslMin != null && kgslMax != null && gpuKgslRangeWritable()
            if (daemonOwned) {
                if (devfreqWritable) {
                    applyNode(devfreqMin!!, minHz, session)
                    if (maxHz != null) {
                        val liveMax = KernelNodeIO.readLong(devfreqMax!!)
                        if (liveMax != null && liveMax > maxHz) KernelNodeIO.write(devfreqMax, maxHz)
                    }
                }
                if (kgslWritable) applyNode(kgslMin!!, minHz?.div(1_000_000), session)
            } else {
                if (devfreqWritable) {
                    applyRange(
                        minNode = devfreqMin!!,
                        maxNode = devfreqMax!!,
                        minReq = minHz,
                        maxReq = maxHz,
                        hwMin = gpuInfo.hwMinHz,
                        hwMax = gpuInfo.hwMaxHz,
                        session = session,
                    )
                }
                // kgsl MHz mirrors keep the vendor pwrlevel logic consistent, and some drivers
                // offer only these.
                if (kgslWritable) {
                    applyRange(
                        minNode = kgslMin!!,
                        maxNode = kgslMax!!,
                        minReq = minHz?.div(1_000_000),
                        maxReq = maxHz?.div(1_000_000),
                        hwMin = gpuInfo.hwMinHz / 1_000_000,
                        hwMax = gpuInfo.hwMaxHz / 1_000_000,
                        session = session,
                    )
                }
            }
        } else {
            SettingsIO.trySetProp(PROP_USER_GPU_CAP, "0")
        }
        gpu?.governorPath
            ?.takeIf { profile.gpuGovernor == null || KernelNodeIO.isWritable(it) }
            ?.let { node ->
                applyGovernor(node = node, requested = profile.gpuGovernor, supported = gpuInfo.governors, session = session)
            }
    }

    // ── Node ownership ──────────────────────────────────────────────────────
    // The ledger remembers each node's boot value and Pentas's last write, across processes and
    // restarts: a release gives back the boot value, and only while the node still holds ours.

    /** Writes a floor/ceiling pair in the order cpufreq accepts relative to the live range. */
    private fun Ledger.Tx.applyRange(
        minNode: String,
        maxNode: String,
        minReq: Long?,
        maxReq: Long?,
        hwMin: Long,
        hwMax: Long,
        session: Boolean,
    ) {
        // A ceiling below the floor is not expressible; the ceiling wins because
        // it is the thermally meaningful half.
        val min = minReq?.coerceAtMost(maxReq ?: hwMax)
        val max = maxReq?.coerceAtLeast(minReq ?: hwMin)
        val liveMax = KernelNodeIO.readLong(maxNode) ?: hwMax
        if (min != null && min > liveMax) {
            applyNode(maxNode, max, session)
            applyNode(minNode, min, session)
        } else {
            applyNode(minNode, min, session)
            applyNode(maxNode, max, session)
        }
    }

    /** Reconciles one node; a null request releases it rather than writing a default. */
    private fun Ledger.Tx.applyNode(node: String, requested: Long?, session: Boolean) {
        if (requested == null) release(Ledger.Target.Node(node))
        else hold(Ledger.Target.Node(node), requested.toString(), session)
    }

    /** Same ownership contract as [applyNode], for string-valued nodes. */
    private fun Ledger.Tx.applyGovernor(
        node: String,
        requested: String?,
        supported: List<String>,
        session: Boolean,
    ) {
        when {
            requested == null -> release(Ledger.Target.Node(node))
            requested in supported -> hold(Ledger.Target.Node(node), requested, session)
            else -> Unit // kernel doesn't offer it; nothing to say about this node
        }
    }

    /** Snap a requested frequency to the nearest kernel-supported step. */
    private fun snap(requested: Long?, table: List<Long>): Long? {
        if (requested == null || table.isEmpty()) return requested
        return table.minByOrNull { kotlin.math.abs(it - requested) }
    }

    // ── Persistence (app-private prefs, JSON per package) ───────────────────

    fun loadProfile(packageName: String): PerfProfile? {
        val raw = prefs.getString(packageName, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            PerfProfile(
                clusters = o.optJSONObject("cpu")?.let { cpu ->
                    cpu.keys().asSequence().associate { key ->
                        val c = cpu.getJSONObject(key)
                        key.toInt() to ClusterTuning(
                            minKhz = c.optLong("min").takeIf { it > 0 },
                            maxKhz = c.optLong("max").takeIf { it > 0 },
                            governor = c.optString("gov").takeIf { it.isNotEmpty() },
                        )
                    }
                } ?: emptyMap(),
                gpuMinHz = o.optLong("gpuMin").takeIf { it > 0 },
                gpuMaxHz = o.optLong("gpuMax").takeIf { it > 0 },
                gpuGovernor = o.optString("gpuGov").takeIf { it.isNotEmpty() },
            )
        }.getOrNull()
    }

    private fun saveProfile(packageName: String, profile: PerfProfile) {
        if (profile.isDefault) {
            prefs.edit().remove(packageName).apply()
            return
        }
        val o = JSONObject()
        val cpu = JSONObject()
        profile.clusters.forEach { (idx, t) ->
            if (!t.isDefault) {
                cpu.put(
                    idx.toString(),
                    JSONObject()
                        .put("min", t.minKhz ?: 0)
                        .put("max", t.maxKhz ?: 0)
                        .put("gov", t.governor ?: "")
                )
            }
        }
        o.put("cpu", cpu)
        profile.gpuMinHz?.let { o.put("gpuMin", it) }
        profile.gpuMaxHz?.let { o.put("gpuMax", it) }
        profile.gpuGovernor?.let { o.put("gpuGov", it) }
        prefs.edit().putString(packageName, o.toString()).apply()
    }

    companion object {
        private const val TAG = "PerfTuner"

        /** Per-cluster user CPU ceiling (kHz CSV, 4 slots, 0 = uncapped) owned by mi_thermal_engine. */
        const val PROP_USER_CPU_CAPS = "persist.sys.mithermal.user_cpu_caps"
        /** User GPU ceiling (Hz, 0 = uncapped) owned by mi_thermal_engine. */
        const val PROP_USER_GPU_CAP = "persist.sys.mithermal.user_gpu_cap"

        /**
         * Prefs key for the global baseline. Has no dot, so it can never
         * collide with a real Android package name.
         */
        const val GLOBAL_KEY = "__global__"

        /** Prefix for per-app scope keys; ':' cannot appear in a package name. */
        private const val SCOPE_PREFIX = "scope::"
    }
}
