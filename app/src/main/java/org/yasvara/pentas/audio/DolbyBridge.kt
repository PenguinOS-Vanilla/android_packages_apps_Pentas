/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import com.android.server.yasvara.nada.Nada
import kotlin.math.roundToInt

/**
 * Dolby through whichever backend the ROM has, without attaching to the effect.
 *
 * - [Backend.NADA]: Yasvara's Nada service, the Dolby settings of the device that is playing.
 *   A game's own Dolby settings live in its Nada profile.
 * - [Backend.XIAOMI]: a Dolby app serving the control provider contract, XiaomiDolby first,
 *   then LunarisDolby. Per-app profiles go through [DolbyProfileClient].
 * - [Backend.LUNARIS]: LunarisDolby's legacy broadcasts, when it has no control provider.
 */
object DolbyBridge {
    private const val TAG = "DolbyBridge"
    /** XiaomiDolby first, then LunarisDolby; both speak the same control contract. */
    private val CONTROL_AUTHORITIES = listOf("co.aospa.dolby.xiaomi.control", "org.lunaris.dolby.control")
    private const val LUNARIS_PACKAGE = "org.lunaris.dolby"
    private const val LUNARIS_RECEIVER = "org.lunaris.dolby.receiver.DolbyControlReceiver"
    private const val LUNARIS_SET_ENABLED = "org.lunaris.dolby.action.SET_ENABLED"
    private const val LUNARIS_SET_PROFILE = "org.lunaris.dolby.action.SET_PROFILE"
    const val SETTINGS_DAP_ACTIVE = "dolby_dap_active"
    const val SETTINGS_PROFILE_ACTIVE = "dolby_profile_active"

    private const val NADA_ON = "dolby.on"
    private const val NADA_PROFILE = "dolby.profile"

    /** Resolved once per process; cleared when a call fails so the next one looks again. */
    @Volatile private var authority: String? = null

    /** The profile list the provider reports, when it reports one; see [DolbyProfileClient.optionsFor]. */
    @Volatile var providerProfiles: List<Pair<String, Int>>? = null
        private set

    enum class Backend { NONE, NADA, XIAOMI, LUNARIS }

    const val PROFILE_DYNAMIC = 0
    const val PROFILE_MOVIE = 1
    const val PROFILE_MUSIC = 2
    const val PROFILE_VOICE = 8
    const val PROFILE_CUSTOM = 3
    const val PROFILE_GAME = 3

    data class Status(
        val available: Boolean = false,
        val ready: Boolean = false,
        val enabled: Boolean = false,
        val profile: Int = PROFILE_DYNAMIC,
        val homeProfile: Int = PROFILE_DYNAMIC,
        val appProfilesEnabled: Boolean = false,
        val backend: Backend = Backend.NONE,
    )

    fun backend(context: Context): Backend {
        if (nadaHasDolby()) return Backend.NADA
        if (controlAuthority(context) != null) return Backend.XIAOMI
        return try {
            context.packageManager.getPackageInfo(LUNARIS_PACKAGE, 0)
            Backend.LUNARIS
        } catch (_: PackageManager.NameNotFoundException) {
            Backend.NONE
        }
    }

    fun isAvailable(context: Context): Boolean = backend(context) != Backend.NONE

    fun status(context: Context): Status = when (val backend = backend(context)) {
        Backend.NADA -> {
            val values = nadaValues()
            val profile = values[NADA_PROFILE]?.toFloatOrNull()?.roundToInt() ?: PROFILE_DYNAMIC
            Status(
                available = true, ready = true, enabled = values[NADA_ON] != "0",
                profile = profile, homeProfile = profile, backend = backend,
            )
        }
        Backend.XIAOMI -> {
            val reply = call(context, "get_state")
            if (reply == null) {
                Status(available = true, backend = backend)
            } else {
                val values = reply.getIntArray("profile_values")
                val names = reply.getStringArray("profile_names")
                if (values != null && names != null && values.size == names.size && values.isNotEmpty()) {
                    providerProfiles = names.zip(values.toList())
                }
                Status(
                    available = true,
                    ready = reply.getBoolean("ready"),
                    enabled = reply.getBoolean("enabled"),
                    profile = reply.getInt("profile", PROFILE_DYNAMIC),
                    homeProfile = reply.getInt("home_profile", PROFILE_DYNAMIC),
                    appProfilesEnabled = reply.getBoolean("app_profiles_enabled"),
                    backend = backend,
                )
            }
        }
        Backend.LUNARIS -> {
            val profile = Settings.Global.getInt(context.contentResolver, SETTINGS_PROFILE_ACTIVE, PROFILE_DYNAMIC)
            Status(
                available = true,
                ready = true,
                enabled = Settings.Global.getInt(context.contentResolver, SETTINGS_DAP_ACTIVE, 0) != 0,
                profile = profile,
                homeProfile = profile,
                backend = backend,
            )
        }
        Backend.NONE -> Status()
    }

    fun setEnabled(context: Context, enabled: Boolean): Status = when (backend(context)) {
        Backend.NADA -> {
            nadaPut(NADA_ON to if (enabled) "1" else "0")
            status(context)
        }
        Backend.XIAOMI -> {
            call(context, "set_enabled", extras = Bundle().apply { putBoolean("enabled", enabled) })
            status(context)
        }
        Backend.LUNARIS -> {
            val sent = sendLunaris(context, LUNARIS_SET_ENABLED) { putExtra("enabled", enabled) }
            status(context).let { if (sent) it.copy(enabled = enabled) else it }
        }
        Backend.NONE -> Status()
    }

    /** Selecting a profile also turns Dolby on. */
    fun setProfile(context: Context, profile: Int): Status = when (backend(context)) {
        Backend.NADA -> {
            nadaPut(NADA_ON to "1", NADA_PROFILE to profile.toString())
            status(context)
        }
        Backend.XIAOMI -> {
            call(context, "set_profile", extras = Bundle().apply { putInt("profile", profile) })
            status(context)
        }
        Backend.LUNARIS -> {
            val sent = sendLunaris(context, LUNARIS_SET_PROFILE) { putExtra("profile", profile) }
            status(context).let {
                if (sent) it.copy(enabled = true, profile = profile, homeProfile = profile) else it
            }
        }
        Backend.NONE -> Status()
    }

    /** Opens the Dolby app's own settings; Nada has none of its own. */
    fun openSettings(context: Context) {
        val packageName = when (backend(context)) {
            Backend.XIAOMI -> controlAuthority(context)?.let { controlProvider(context, it) }?.packageName
            Backend.LUNARIS -> LUNARIS_PACKAGE
            Backend.NADA, Backend.NONE -> null
        } ?: return
        val packageManager = context.packageManager
        val audioPanelIntent = Intent("android.media.action.DISPLAY_AUDIO_EFFECT_CONTROL_PANEL")
            .setPackage(packageName)
        val intent = packageManager.getLaunchIntentForPackage(packageName)
            ?: audioPanelIntent.takeIf {
                packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) != null
            }
            ?: return
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Unable to open Dolby settings", exception)
        }
    }

    fun controlUri(context: Context): Uri? = controlAuthority(context)?.let { Uri.parse("content://$it") }

    internal fun call(
        context: Context, method: String, arg: String? = null, extras: Bundle? = null,
    ): Bundle? = try {
        controlUri(context)?.let { uri ->
            context.contentResolver.call(uri, method, arg, extras)?.takeIf { it.getBoolean("success", false) }
        }
    } catch (exception: RuntimeException) {
        Log.w(TAG, "Dolby $method failed", exception)
        authority = null
        null
    }

    @Suppress("DEPRECATION")
    private fun controlProvider(context: Context, authority: String) =
        context.packageManager.resolveContentProvider(authority, 0)

    private fun controlAuthority(context: Context): String? {
        authority?.let { return it }
        return CONTROL_AUTHORITIES.firstOrNull { controlProvider(context, it) != null }
            .also { authority = it }
    }

    private inline fun sendLunaris(context: Context, action: String, build: Intent.() -> Unit): Boolean =
        try {
            context.sendBroadcast(Intent(action).apply {
                component = ComponentName(LUNARIS_PACKAGE, LUNARIS_RECEIVER)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                build()
            })
            true
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Dolby $action failed", exception)
            false
        }

    // ── Nada ──────────────────────────────────────────────────────────────────────────────

    private fun nada() = runCatching { Nada.get() }.getOrNull()

    /** False without Nada, or on a phone whose Nada schema has no Dolby effect. */
    private fun nadaHasDolby(): Boolean =
        runCatching { Nada.Schema.parse(nada()?.schema).params.containsKey(NADA_ON) }.getOrDefault(false)

    private fun nadaValues(): Map<String, String> =
        runCatching { nada()?.let { Nada.decode(it.getProfile(it.route)) } }.getOrNull() ?: emptyMap()

    private fun nadaPut(vararg kv: Pair<String, String>) {
        runCatching {
            val n = nada() ?: return
            val route = n.route
            n.setProfile(route, Nada.encode(Nada.decode(n.getProfile(route)) + kv))
        }
    }
}
