/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import android.app.GameManager
import android.app.GameModeConfiguration
import android.content.Context
import android.os.Parcel
import android.os.ServiceManager
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import org.yasvara.pentas.data.settings.TouchSettingsStore
import org.yasvara.pentas.device.PlatformSupport
import org.yasvara.pentas.display.DisplayColorManager
import org.yasvara.pentas.luwes.Luwes
import org.yasvara.pentas.session.ActiveSessionStore
import org.yasvara.pentas.thermal.ThermalProfiles
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Per-game settings stored as `{"<pkg>": value}` maps in Settings.System. Setters apply to the
 * hardware at once when the package is the live session.
 */
@Singleton
class PerAppSettingStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val io: SettingsIO,
    private val session: ActiveSessionStore,
    private val touch: TouchSettingsStore,
    private val luwes: Luwes,
) {
    private val display by lazy { DisplayColorManager.get(context) }
    @Volatile private var appliedGameContrast = false
    @Volatile private var appliedSdr2Hdr = false
    private fun live(pkg: String) = session.currentPackage == pkg

    /**
     * Render scale. Yasvara's PentasService resizes the game's buffers live from [KEY_RESOLUTION]
     * and can supersample. Elsewhere GameManagerService applies it through the game's custom
     * game mode on the next start, and keeps it across reboots; the key is written too, so the
     * choice carries over once PentasService exists.
     */
    fun resolution(pkg: String) = resolutionState(pkg).scale.toString()

    /** Blocking (GameManager binder calls): call off main. */
    fun resolutionState(pkg: String): RenderResolutionState {
        if (PlatformSupport.pentasService) {
            return RenderResolutionState(
                scale = normalizeRenderScale(io.getPerAppString(KEY_RESOLUTION, pkg, "1.0"), SUPERSAMPLE_MAX),
                available = true, live = true, max = SUPERSAMPLE_MAX,
            )
        }
        return runCatching {
            val games = context.getSystemService(GameManager::class.java)
                ?: return@runCatching RenderResolutionState(unavailableReason = "Render resolution is unavailable on this ROM.")
            val info = games.getGameModeInfo(pkg)
                ?: return@runCatching RenderResolutionState(unavailableReason = "Android does not support render resolution for this app.")
            val scale = if (info.activeGameMode == GameManager.GAME_MODE_CUSTOM) {
                info.getGameModeConfiguration(GameManager.GAME_MODE_CUSTOM)?.scalingFactor ?: 1f
            } else 1f
            val available = GameManager.GAME_MODE_CUSTOM in info.availableGameModes && info.isDownscalingAllowed
            RenderResolutionState(
                scale = normalizeRenderScale(scale.toString()),
                available = available,
                unavailableReason = if (available) null else "This game does not allow render resolution changes.",
            )
        }.getOrElse {
            Log.w("Pentas", "Render resolution support for $pkg could not be checked", it)
            RenderResolutionState(unavailableReason = "Render resolution is unavailable on this ROM.")
        }
    }

    /** Blocking: call off main. False when the scale could not be applied. */
    fun setResolution(pkg: String, factor: String): Boolean {
        val state = resolutionState(pkg)
        if (!state.available) return false
        val scale = normalizeRenderScale(factor, state.max)
        if (!state.live && !applyResolution(pkg, scale)) return false
        io.putPerApp(KEY_RESOLUTION, pkg, encodeRenderScale(scale, state.max).takeIf { it != "1.0" })
        return true
    }

    /** Takes effect the next time the game starts; GameManagerService keeps it across reboots. */
    private fun applyResolution(pkg: String, scale: Float): Boolean =
        runCatching {
            val games = context.getSystemService(GameManager::class.java) ?: return@runCatching false
            val safeScale = normalizeRenderScale(scale.toString())
            if (safeScale < 1f) {
                games.updateCustomGameModeConfiguration(
                    pkg, GameModeConfiguration.Builder().setScalingFactor(safeScale).build(),
                )
                games.setGameMode(pkg, GameManager.GAME_MODE_CUSTOM)
            } else if (games.getGameMode(pkg) == GameManager.GAME_MODE_CUSTOM) {
                games.setGameMode(pkg, GameManager.GAME_MODE_STANDARD)
            }
            val applied = resolutionState(pkg)
            applied.available && abs(applied.scale - safeScale) < 0.001f
        }.onFailure { Log.w("Pentas", "Render scale for $pkg not applied", it) }.getOrDefault(false)

    fun displayStyle(pkg: String) = io.getPerAppInt(KEY_DISPLAY_STYLE, pkg, 0)
    fun setDisplayStyle(pkg: String, mode: Int) {
        io.putPerApp(KEY_DISPLAY_STYLE, pkg, mode.takeIf { it > 0 })
        if (live(pkg)) display.applyStyle(mode)
    }

    /** Hardware DSPP GameContrast (zero GPU overhead; applied by DeviceDisplayTouchBridge). */
    fun dfGameContrast(pkg: String) = io.getPerAppInt(KEY_DF_GAME_CONTRAST, pkg, 0) == 1
    fun setDfGameContrast(pkg: String, on: Boolean) {
        io.putPerApp(KEY_DF_GAME_CONTRAST, pkg, if (on) 1 else null)
        if (live(pkg)) {
            putSystemInt(SYS_DF_GAME_CONTRAST, if (on) 1 else 0)
            appliedGameContrast = on
        }
    }

    /** Hardware DSPP SDR-to-HDR tone-mapping (zero GPU overhead; applied by DeviceDisplayTouchBridge). */
    fun dfSdr2Hdr(pkg: String) = io.getPerAppInt(KEY_DF_SDR2HDR, pkg, 0) == 1
    fun setDfSdr2Hdr(pkg: String, on: Boolean) {
        io.putPerApp(KEY_DF_SDR2HDR, pkg, if (on) 1 else null)
        if (live(pkg)) {
            putSystemInt(SYS_DF_SDR2HDR, if (on) 1 else 0)
            appliedSdr2Hdr = on
        }
    }

    private fun putSystemInt(key: String, value: Int) {
        Settings.System.putIntForUser(context.contentResolver, key, value, UserHandle.USER_CURRENT)
    }

    /** Hentak 4D haptics; system_server arms the session game from these keys. */
    fun hentakMode(pkg: String) = io.getPerAppInt(KEY_HENTAK, pkg, HENTAK_OFF)
    fun setHentakMode(pkg: String, mode: Int) = io.putPerApp(KEY_HENTAK, pkg, mode.takeIf { it != HENTAK_OFF })
    /** Where Hentak's hits come from: the mix, the game's engine calls, or those by code patches. */
    fun hentakSource(pkg: String) = io.getPerAppInt(KEY_HENTAK_SOURCE, pkg, defaultHentakSource(pkg))
    fun setHentakSource(pkg: String, source: Int) =
        io.putPerApp(KEY_HENTAK_SOURCE, pkg, source.takeIf { it != defaultHentakSource(pkg) })
    fun hentakSensitivity(pkg: String) = io.getPerAppString(KEY_HENTAK_SENS, pkg, "1.0").toFloatOrNull() ?: 1f
    fun setHentakSensitivity(pkg: String, sens: Float) =
        io.putPerApp(KEY_HENTAK_SENS, pkg, "%.1f".format(java.util.Locale.ROOT, sens).takeIf { it != "1.0" })

    fun thermalProfile(pkg: String): Int = io.getPerAppInt(ThermalProfiles.KEY_APP_PROFILES, pkg, 0)
    fun setThermalProfile(pkg: String, index: Int) =
        io.putPerApp(ThermalProfiles.KEY_APP_PROFILES, pkg, index.takeIf { it > 0 })

    /** Forces GPU (client) composition while the game is in front. */
    fun gpuComposition(pkg: String) = pkg in gpuCompositionApps()
    fun setGpuComposition(pkg: String, on: Boolean) {
        val apps = gpuCompositionApps().toMutableSet().apply { if (on) add(pkg) else remove(pkg) }
        Settings.Secure.putStringForUser(context.contentResolver, KEY_GPU_COMPOSITION, apps.joinToString(","), UserHandle.USER_CURRENT)
        if (live(pkg)) forceClientComposition(on)
    }

    private fun gpuCompositionApps() = Settings.Secure.getStringForUser(
        context.contentResolver, KEY_GPU_COMPOSITION, UserHandle.USER_CURRENT,
    ).orEmpty().split(',').filter { it.isNotEmpty() }.toSet()

    /** Applied at session start, cleared at session end. */
    fun applySession(pkg: String, isGame: Boolean = true) {
        display.applyForGame(displayStyle(pkg))
        if (isGame && dfGameContrast(pkg)) {
            putSystemInt(SYS_DF_GAME_CONTRAST, 1)
            appliedGameContrast = true
        }
        if (dfSdr2Hdr(pkg)) {
            putSystemInt(SYS_DF_SDR2HDR, 1)
            appliedSdr2Hdr = true
        }
        if (isGame && gpuComposition(pkg)) forceClientComposition(true)
    }

    fun clearSession(pkg: String?) {
        display.restore()
        if (appliedGameContrast || (pkg != null && dfGameContrast(pkg))) {
            putSystemInt(SYS_DF_GAME_CONTRAST, 0)
            appliedGameContrast = false
        }
        if (appliedSdr2Hdr || (pkg != null && dfSdr2Hdr(pkg))) {
            putSystemInt(SYS_DF_SDR2HDR, 0)
            appliedSdr2Hdr = false
        }
        if (pkg != null && gpuComposition(pkg)) forceClientComposition(false)
    }

    /** SurfaceFlinger debug transaction 1008: disable hardware overlays. */
    private fun forceClientComposition(on: Boolean) = runCatching {
        val sf = ServiceManager.getService("SurfaceFlinger") ?: return@runCatching
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken("android.ui.ISurfaceComposer")
            data.writeInt(if (on) 1 else 0)
            sf.transact(1008, data, reply, 0)
        } finally {
            data.recycle(); reply.recycle()
        }
    }

    fun removeAllForPackage(pkg: String) {
        listOf(
            KEY_RESOLUTION, KEY_DISPLAY_STYLE, KEY_DF_GAME_CONTRAST, KEY_DF_SDR2HDR,
            ThermalProfiles.KEY_APP_PROFILES, KEY_HENTAK, KEY_HENTAK_SENS, KEY_HENTAK_SOURCE,
        ).forEach { io.putPerApp(it, pkg, null) }
        if (live(pkg)) {
            putSystemInt(SYS_DF_GAME_CONTRAST, 0)
            putSystemInt(SYS_DF_SDR2HDR, 0)
            appliedGameContrast = false
            appliedSdr2Hdr = false
        }
        if (!PlatformSupport.pentasService) applyResolution(pkg, 1f)
        touch.removeAll(pkg)
        setGpuComposition(pkg, false)
        luwes.clear(pkg)
    }

    companion object {
        const val KEY_RESOLUTION = "pentas_game_resolution"

        /** PentasService supersamples up to 2×. */
        private const val SUPERSAMPLE_MAX = 2f
        const val KEY_DISPLAY_STYLE = "pentas_display_style"
        const val KEY_DF_GAME_CONTRAST = "pentas_df_game_contrast"
        const val KEY_DF_SDR2HDR = "pentas_df_sdr2hdr"
        const val SYS_DF_GAME_CONTRAST = "df_game_contrast"
        const val SYS_DF_SDR2HDR = "df_sdr2hdr"
        const val KEY_GPU_COMPOSITION = "disable_hw_overlays_apps"
        const val KEY_HENTAK = "pentas_hentak"
        const val KEY_HENTAK_SENS = "pentas_hentak_sens"
        const val HENTAK_OFF = 0
        const val HENTAK_ON = 1
        const val HENTAK_STRONG = 2
        const val KEY_HENTAK_SOURCE = "pentas_hentak_source"
        const val SOURCE_AUDIO = 0
        const val SOURCE_EVENTS = 1
        const val SOURCE_PATCH = 2
        /** Games whose anti-cheat watches their process closely; HentakService holds the same list. */
        private val AUDIO_ONLY_BY_DEFAULT = setOf("com.garena.game.df", "com.proxima.dfm", "com.tencent.tmgp.dfm")
        fun defaultHentakSource(pkg: String) = if (pkg in AUDIO_ONLY_BY_DEFAULT) SOURCE_AUDIO else SOURCE_EVENTS
    }
}
