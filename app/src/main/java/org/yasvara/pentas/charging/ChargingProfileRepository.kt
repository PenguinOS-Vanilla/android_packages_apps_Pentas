/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.charging

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import org.yasvara.pentas.profile.ChunkedPropPublisher
import org.yasvara.pentas.profile.DaemonContract
import android.util.Log
import org.yasvara.pentas.profile.DaemonProfileRepository
import org.yasvara.pentas.thermal.ThermalProfiles
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import org.yasvara.pentas.device.DeviceSupport

/** Charging profiles: SIC tier payload, band snapping and selection on top of [DaemonProfileRepository]. */
@Singleton
class ChargingProfileRepository @Inject constructor(
    @ApplicationContext context: Context,
    propPublisher: ChunkedPropPublisher,
) : DaemonProfileRepository<CustomChargingProfile>(
    context = context,
    propPublisher = propPublisher,
    storageKey = ChargingProfiles.KEY_CUSTOM_PROFILES,
    contract = DaemonContract(
        seqProp = ChargingProfiles.PROP_SEQ,
        countProp = ChargingProfiles.PROP_COUNT,
        chunkPrefix = ChargingProfiles.PROP_CHUNK_PREFIX,
        chunkSize = ChargingProfiles.PROP_CHUNK_SIZE,
        maxChunks = ChargingProfiles.PROP_CHUNK_MAX,
        modeProp = ChargingProfiles.PROP_MODE,
        globalModeValue = "global",
    ),
) {
    override val tag = "ChargingProfileRepo"

    override fun serialize(profile: CustomChargingProfile) = profile.toJson()
    override fun deserialize(json: JSONObject): CustomChargingProfile? =
        runCatching { CustomChargingProfile.fromJson(json) }.getOrNull()
    override fun daemonPayload(profile: CustomChargingProfile): String =
        profile.copy(policy = supportedPolicy(profile.policy)).toDaemonJson().toString()

    /** Sensor roles and loop dynamics, written before the payload. */
    override fun preCommitProps(profile: CustomChargingProfile): Map<String, String> {
        // Custom tiers ignore config.max_fcc (sic.rs clamps custom to ABS), but
        // keep the prop consistent with the requested envelope so GLOBAL fallback
        // and logs agree. No envelope = vendor policy default 20 A, not ABS.
        val policy = supportedPolicy(profile.policy)
        val ceilUa = policy.envelope.fccMaxMa?.let { it * 1000L }
            ?: (ChargingEnvelope.POLICY_FCC_DEFAULT_MA * 1000L)
        return mapOf(
            ChargingProfiles.PROP_MODE to "custom",
            ThermalProfiles.PROP_MAX_FCC to ceilUa.toString(),
        ) + policy.dynamics.toProps()
    }

    /** A saved profile keeps its bypass settings; the daemon only gets them where they can apply. */
    private fun supportedPolicy(policy: ChargingPolicy): ChargingPolicy =
        if (DeviceSupport.bypassCharging) policy else ChargingPolicyPresets.withoutBypass(policy)

    /** Rejects what the daemon would reject, so a profile never applies partially. */
    private fun validatePolicy(policy: ChargingPolicy): List<String> {
        if (policy.isEmpty) return emptyList()
        val errors = mutableListOf<String>()

        listOf("Normal" to policy.jeitaNormal, "Fast-charge" to policy.jeitaFfc)
            .forEach { (label, bands) ->
                bands.forEachIndexed { i, b ->
                    val where = "$label band ${i + 1}"
                    if (b.tHiC <= b.tLoC) {
                        errors.add("$where: upper temperature must exceed lower")
                    }
                    listOf("lower" to b.tLoC, "upper" to b.tHiC).forEach { (which, t) ->
                        if (!ChargingEnvelope.isSentinel(t) &&
                            t !in ChargingEnvelope.TEMP_MIN_C..ChargingEnvelope.TEMP_MAX_C
                        ) {
                            errors.add(
                                "$where: $which bound ${t}°C is outside the safety " +
                                    "envelope (${ChargingEnvelope.TEMP_MIN_C}.." +
                                    "${ChargingEnvelope.TEMP_MAX_C}°C)"
                            )
                        }
                    }
                    if (b.fvMv != 0 &&
                        b.fvMv !in ChargingEnvelope.FV_MIN_MV..ChargingEnvelope.FV_MAX_MV
                    ) {
                        errors.add(
                            "$where: ${b.fvMv} mV exceeds the ${ChargingEnvelope.FV_MAX_MV} mV " +
                                "float-voltage limit"
                        )
                    }
                    if (b.fccMa !in 0..ChargingEnvelope.FCC_MAX_MA) {
                        errors.add("$where: ${b.fccMa} mA exceeds the pack limit")
                    }
                }
                // A table with a gap silently falls back to "no band matched",
                // which the driver treats as do-not-charge.
                bands.zipWithNext().forEachIndexed { i, (a, b) ->
                    if (b.tLoC != a.tHiC) {
                        errors.add(
                            "$label bands ${i + 1}-${i + 2}: gap between ${a.tHiC}°C " +
                                "and ${b.tLoC}°C leaves that range unable to charge"
                        )
                    }
                }
            }

        policy.hotFvGateMv?.let {
            if (it !in ChargingEnvelope.FV_MIN_MV..ChargingEnvelope.FV_MAX_MV) {
                errors.add("Hot-band gate ${it} mV is outside the float-voltage envelope")
            }
        }
        policy.caps.inputMa.forEach { (k, v) ->
            if (v !in 0..ChargingEnvelope.IIN_MAX_MA) {
                errors.add("Input cap $k: ${v} mA exceeds ${ChargingEnvelope.IIN_MAX_MA} mA")
            }
        }
        policy.caps.chargeMa.forEach { (k, v) ->
            if (v !in 0..ChargingEnvelope.FCC_MAX_MA) {
                errors.add("Charge cap $k: ${v} mA exceeds ${ChargingEnvelope.FCC_MAX_MA} mA")
            }
        }
        policy.ladder.forEach { row ->
            if (row.level !in 1..15) errors.add("Ladder level ${row.level} is out of range")
            if (row.currentsMa.size != ThermalLadderRow.COLS) {
                errors.add("Ladder level ${row.level}: expected ${ThermalLadderRow.COLS} currents")
            }
        }
        policy.bypass?.let { b ->
            if (b.cpEnterMw !in ChargingEnvelope.CP_ENTER_MIN_MW..ChargingEnvelope.CP_ENTER_MAX_MW) {
                errors.add(
                    "CP-Bypass threshold ${b.cpEnterMw} mW outside " +
                        "${ChargingEnvelope.CP_ENTER_MIN_MW}..${ChargingEnvelope.CP_ENTER_MAX_MW} mW"
                )
            }
            if (b.cpVbatMaxMv !in ChargingEnvelope.CP_VBAT_MIN_MV..ChargingEnvelope.CP_VBAT_MAX_MV) {
                errors.add(
                    "CP-Bypass max Vbat ${b.cpVbatMaxMv} mV outside " +
                        "${ChargingEnvelope.CP_VBAT_MIN_MV}..${ChargingEnvelope.CP_VBAT_MAX_MV} mV"
                )
            }
            if (b.deadbandMa !in 0..500) errors.add("Bypass deadband ${b.deadbandMa} mA outside 0..500")
            if (b.stepMa !in 1..1000) errors.add("Bypass step ${b.stepMa} mA outside 1..1000")
            if (b.in9vMa !in 0..ChargingEnvelope.IIN_MAX_MA) {
                errors.add("Bypass 9V input ${b.in9vMa} mA exceeds ${ChargingEnvelope.IIN_MAX_MA} mA")
            }
            if (b.in5vMa !in 0..ChargingEnvelope.IIN_MAX_MA) {
                errors.add("Bypass 5V input ${b.in5vMa} mA exceeds ${ChargingEnvelope.IIN_MAX_MA} mA")
            }
        }
        return errors
    }

    /** Clear dangling references so we never point at a deleted profile. */
    override fun onDeleted(id: String) {
        if (getGlobalProfileId() == id) setGlobalProfileId(null)
        writeAppProfiles(readAppProfiles().filterValues { it != id })
    }

    fun validate(profile: CustomChargingProfile): List<String> {
        val errors = mutableListOf<String>()
        if (profile.name.isBlank()) errors.add("Profile name is required")
        if (profile.tiers.isEmpty()) errors.add("At least one tier is required")
        if (profile.emergencyResumeMc >= profile.emergencySuspendMc) {
            errors.add("Emergency resume temp must be below suspend temp")
        }
        errors += validatePolicy(profile.policy)
        profile.tiers.forEachIndexed { i, t ->
            val label = "Tier ${i + 1}"
            if (t.trigMc <= 0) errors.add("$label: trigger must be > 0")
            if (t.maxUa <= 0) errors.add("$label: max current must be > 0")
            if (t.clrMc >= t.trigMc) errors.add("$label: clear must be below trigger")
            if (t.minUa > t.maxUa) errors.add("$label: min current exceeds max")
            if (i > 0 && t.trigMc <= profile.tiers[i - 1].trigMc) {
                errors.add("$label: trigger must increase from previous tier")
            }
        }
        return errors
    }

    /**
     * Snap currents to the hardware band, repair hysteresis and order tiers by
     * trigger. Pure and idempotent — returns the corrected profile.
     */
    override fun normalize(profile: CustomChargingProfile): CustomChargingProfile {
        val tiers = profile.tiers
            .sortedBy { it.trigMc }
            .take(ChargingProfiles.MAX_TIERS)
            .map { t ->
                val maxUa = t.maxUa.coerceIn(
                    ChargingProfiles.FCC_HARD_MIN_UA, ChargingProfiles.FCC_HARD_MAX_UA
                )
                t.copy(
                    maxUa = maxUa,
                    minUa = t.minUa.coerceIn(ChargingProfiles.FCC_HARD_MIN_UA, maxUa),
                    clrMc = when {
                        t.clrMc >= t.trigMc -> t.trigMc - 1_000L
                        t.clrMc <= 0L -> t.trigMc - 2_000L
                        else -> t.clrMc
                    },
                    ks = t.ks.coerceAtLeast(0L),
                    ki = t.ki.coerceAtLeast(0L),
                    kc = t.kc.coerceAtLeast(0L),
                )
            }
        return profile.copy(
            name = profile.name.trim(),
            tiers = tiers,
            policy = profile.policy.normalized(),
            emergencyResumeMc =
                if (profile.emergencyResumeMc >= profile.emergencySuspendMc)
                    profile.emergencySuspendMc - 3_000L
                else profile.emergencyResumeMc,
        )
    }

    // ---- Selection ----

    fun getGlobalProfileId(): String? =
        Settings.System.getStringForUser(
            context.contentResolver, ChargingProfiles.KEY_GLOBAL_PROFILE, UserHandle.USER_CURRENT
        )?.takeIf { it.isNotEmpty() }

    fun setGlobalProfileId(id: String?) {
        Settings.System.putStringForUser(
            context.contentResolver, ChargingProfiles.KEY_GLOBAL_PROFILE,
            id ?: "", UserHandle.USER_CURRENT
        )
    }

    fun getAppProfileId(pkg: String): String? = readAppProfiles()[pkg]

    fun setAppProfileId(pkg: String, id: String?) {
        val map = readAppProfiles().toMutableMap()
        if (id == null) map.remove(pkg) else map[pkg] = id
        writeAppProfiles(map)
    }

    /** per-app override → global → null (= vendor GLOBAL). */
    fun resolveActiveProfileId(foregroundPkg: String?): String? {
        foregroundPkg?.let { getAppProfileId(it)?.let { id -> return id } }
        return getGlobalProfileId()
    }

    private fun readAppProfiles(): Map<String, String> {
        val raw = Settings.System.getStringForUser(
            context.contentResolver, ChargingProfiles.KEY_APP_PROFILES, UserHandle.USER_CURRENT
        ) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            val m = mutableMapOf<String, String>()
            o.keys().forEach { k -> m[k] = o.getString(k) }
            m
        } catch (e: Exception) { emptyMap() }
    }

    private fun writeAppProfiles(map: Map<String, String>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        Settings.System.putStringForUser(
            context.contentResolver, ChargingProfiles.KEY_APP_PROFILES,
            o.toString(), UserHandle.USER_CURRENT
        )
    }

    /** Convenience: resolve + load + apply for the current foreground app. */
    fun applyActiveProfile(foregroundPkg: String?) {
        val id = resolveActiveProfileId(foregroundPkg)
        applyToDaemon(id?.let { getById(it) })
    }

    /**
     * Keep `Settings.System` bypass toggle in sync when the user activates a profile
     * that explicitly defines a bypass mode, so Settings, Overlay and List UI agree.
     */
    fun syncBypassSetting(profile: CustomChargingProfile?) {
        val mode = profile?.policy?.bypass?.mode?.wire ?: return
        Settings.System.putIntForUser(
            context.contentResolver, ThermalProfiles.KEY_BYPASS_CHARGING,
            mode, UserHandle.USER_CURRENT,
        )
    }

    /**
     * Wipe every persisted charging profile and the selections pointing at them.
     * Exposed for the list screen's reset action — with the daemon returning
     * to its vendor GLOBAL table, this is the clean way out of a bad profile.
     */
    fun resetAll() {
        deleteAll()
        setGlobalProfileId(null)
        writeAppProfiles(emptyMap())
        applyToDaemon(null) // hands the daemon back to the vendor GLOBAL table
        Log.i(tag, "All charging profiles reset; daemon on vendor GLOBAL")
    }
}