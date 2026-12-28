/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import android.app.ActivityManager
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.hardware.display.ColorDisplayManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.PowerManager
import android.os.Process
import android.os.ServiceManager
import android.os.SystemClock
import android.os.SystemProperties
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import android.util.Log
import android.view.Display
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import org.yasvara.pentas.app.SettingsActivity
import org.yasvara.pentas.data.SettingsIO
import org.yasvara.pentas.thermal.KernelNodeIO
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * What Pentas changed outside itself, kept on disk so the next process can give it back after a
 * crash. The main process and ":ui" share one file, read fresh under a file lock every time.
 *
 * Each entry is one [Target] and keeps the value it held before Pentas first changed it, the
 * value Pentas last wrote, and whether a game session wrote it. A session change also keeps
 * what it replaced, so healing a dead session returns to the baseline the control plane set
 * rather than to the boot value. A target is only put back while it still holds Pentas's
 * value: whatever changed it since wins. [LedgerBook] does the bookkeeping.
 *
 * Kernel nodes and SurfaceFlinger state reset at reboot, so their entries count only within the
 * boot that made them; settings outlive it.
 */
@Singleton
class Ledger @Inject constructor(@ApplicationContext context: Context) {

    /** Something outside Pentas that it changes; [id] is how the ledger names it. */
    sealed class Target(val id: String, internal val outlivesBoot: Boolean) {
        internal abstract fun read(c: Context): String?
        internal abstract fun write(c: Context, value: String): Boolean

        /** Assumed when [read] fails; null means the value before Pentas is unknown. */
        internal open val fallback: String? = null

        /** See [LedgerBook.Io.canRestore]. */
        internal open fun canRestore(c: Context): Boolean = true

        override fun equals(other: Any?) = other is Target && other.id == id
        override fun hashCode() = id.hashCode()

        class Node(val path: String) : Target("node:$path", outlivesBoot = false) {
            override fun read(c: Context) = KernelNodeIO.read(path)
            override fun write(c: Context, value: String) = KernelNodeIO.write(path, value)
        }

        /** A node that can't be read back; see [LedgerBook.Io.isWriteOnly]. */
        class WriteOnlyNode(val path: String) : Target("wnode:$path", outlivesBoot = false) {
            override fun read(c: Context): String? = null
            override fun write(c: Context, value: String) = KernelNodeIO.write(path, value)
        }

        class SecureSetting(val key: String, override val fallback: String?) :
            Target("secure:$key", outlivesBoot = true) {
            override fun read(c: Context): String? =
                Settings.Secure.getStringForUser(c.contentResolver, key, UserHandle.USER_CURRENT)
            override fun write(c: Context, value: String) =
                Settings.Secure.putStringForUser(c.contentResolver, key, value, UserHandle.USER_CURRENT)
        }

        class SystemSetting(val key: String, override val fallback: String?) :
            Target("system:$key", outlivesBoot = true) {
            override fun read(c: Context): String? =
                Settings.System.getStringForUser(c.contentResolver, key, UserHandle.USER_CURRENT)
            override fun write(c: Context, value: String) =
                Settings.System.putStringForUser(c.contentResolver, key, value, UserHandle.USER_CURRENT)
        }

        class GlobalSetting(val key: String, override val fallback: String?) :
            Target("global:$key", outlivesBoot = true) {
            override fun read(c: Context): String? = Settings.Global.getString(c.contentResolver, key)
            override fun write(c: Context, value: String) = Settings.Global.putString(c.contentResolver, key, value)
        }

        /**
         * Auto brightness. Android forgets the level the user set once this goes off, and coming
         * back on it picks one from the light sensor alone, the darkest in a dark room. So turning
         * it on also sets the current level again, as if the user had dragged the slider there.
         */
        object AutoBrightness : Target("system:${Settings.System.SCREEN_BRIGHTNESS_MODE}", outlivesBoot = true) {
            private val AUTO = Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC.toString()
            private val setting = SystemSetting(Settings.System.SCREEN_BRIGHTNESS_MODE, null)

            // shortcut: a light sensor slower than this loses the level, wait for its reading then
            private const val SENSOR_MS = 300L

            override fun read(c: Context) = setting.read(c)

            /** The sensor is off with the screen, and Android ignores a level set without a reading. */
            override fun canRestore(c: Context) =
                c.getSystemService(PowerManager::class.java)?.isInteractive != false

            override fun write(c: Context, value: String): Boolean {
                if (value == AUTO) runCatching { keepLevel(c.getSystemService(DisplayManager::class.java)) }
                    .onFailure { Log.w(TAG, "Brightness level not kept", it) }
                return setting.write(c, value)
            }

            private fun keepLevel(dm: DisplayManager) {
                val level = dm.getBrightness(Display.DEFAULT_DISPLAY)
                // Holds the screen there until the sensor has a reading.
                dm.setTemporaryBrightness(Display.DEFAULT_DISPLAY, level)
                // Android ignores a level equal to the current one, so set its neighbour.
                val set = if (level < 1f) Math.nextUp(level) else Math.nextDown(level)
                Handler(Looper.getMainLooper()).postDelayed(
                    { runCatching { dm.setBrightness(Display.DEFAULT_DISPLAY, set) } }, SENSOR_MS,
                )
            }
        }

        object Ringer : Target("ringer", outlivesBoot = true) {
            override fun read(c: Context) =
                c.getSystemService(AudioManager::class.java)?.ringerModeInternal?.toString()
            override fun write(c: Context, value: String): Boolean {
                val audio = c.getSystemService(AudioManager::class.java) ?: return false
                audio.ringerModeInternal = value.toInt()
                return true
            }
        }

        object Dnd : Target("dnd", outlivesBoot = true) {
            override fun read(c: Context) =
                c.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter?.toString()
            override fun write(c: Context, value: String): Boolean {
                val nm = c.getSystemService(NotificationManager::class.java) ?: return false
                nm.setInterruptionFilter(value.toInt())
                return true
            }
        }

        /**
         * Pentas's own mode for a silent game, "1" while it is on; the user's DND stays theirs.
         * It is created the first time it is turned on, so Settings lists it only for users who
         * picked Silent.
         */
        object GameDnd : Target("game_dnd", outlivesBoot = true) {
            override val fallback = "0"

            override fun read(c: Context): String? {
                val nm = c.getSystemService(NotificationManager::class.java) ?: return null
                val id = ruleId(nm) ?: return "0"
                return if (nm.getAutomaticZenRuleState(id) == Condition.STATE_TRUE) "1" else "0"
            }

            override fun write(c: Context, value: String): Boolean {
                val nm = c.getSystemService(NotificationManager::class.java) ?: return false
                val on = value == "1"
                val id = ruleId(nm) ?: if (on) nm.addAutomaticZenRule(rule(c)) else return true
                nm.setAutomaticZenRuleState(
                    id,
                    Condition(
                        CONDITION, if (on) "Game session active" else "Game session ended",
                        if (on) Condition.STATE_TRUE else Condition.STATE_FALSE,
                    ),
                )
                return true
            }

            private fun ruleId(nm: NotificationManager): String? =
                nm.automaticZenRules.entries.firstOrNull { it.value?.conditionId == CONDITION }?.key

            private fun rule(c: Context) = AutomaticZenRule.Builder("Pentas Game DND", CONDITION)
                .setConfigurationActivity(ComponentName(c, SettingsActivity::class.java))
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                .setZenPolicy(
                    ZenPolicy.Builder()
                        .allowAlarms(true).allowMedia(true).allowSystem(false)
                        .showPeeking(false).showFullScreenIntent(false).showLights(false)
                        .build(),
                )
                .setEnabled(true)
                .build()

            private val CONDITION: Uri by lazy { Uri.parse("condition://org.yasvara.pentas/game_dnd") }
        }

        object ColorMode : Target("color_mode", outlivesBoot = true) {
            override fun read(c: Context) =
                c.getSystemService(ColorDisplayManager::class.java)?.colorMode?.toString()
            override fun write(c: Context, value: String): Boolean {
                val cdm = c.getSystemService(ColorDisplayManager::class.java) ?: return false
                cdm.setColorMode(value.toInt())
                return true
            }
        }

        /**
         * SurfaceFlinger's "disable HW overlays" debug switch (transaction 1008, read back with
         * 1010 like Developer options does). It lasts until SurfaceFlinger restarts.
         */
        object HwOverlays : Target("sf_hw_overlays", outlivesBoot = false) {
            override val fallback = "0"
            override fun read(c: Context): String? = flinger(READ) { reply ->
                repeat(4) { reply.readInt() }
                reply.readInt().toString()
            }
            override fun write(c: Context, value: String) =
                flinger(WRITE, value.toInt()) { true } == true

            private inline fun <T> flinger(code: Int, arg: Int? = null, read: (Parcel) -> T): T? {
                val sf = ServiceManager.getService("SurfaceFlinger") ?: return null
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                return try {
                    data.writeInterfaceToken("android.ui.ISurfaceComposer")
                    arg?.let(data::writeInt)
                    sf.transact(code, data, reply, 0)
                    read(reply)
                } finally {
                    data.recycle(); reply.recycle()
                }
            }

            private const val WRITE = 1008
            private const val READ = 1010
        }

        companion object {
            internal fun of(id: String): Target? = when {
                id.startsWith("node:") -> Node(id.removePrefix("node:"))
                id.startsWith("wnode:") -> WriteOnlyNode(id.removePrefix("wnode:"))
                id == AutoBrightness.id -> AutoBrightness
                id.startsWith("secure:") -> SecureSetting(id.removePrefix("secure:"), null)
                id.startsWith("system:") -> SystemSetting(id.removePrefix("system:"), null)
                id.startsWith("global:") -> GlobalSetting(id.removePrefix("global:"), null)
                id == Ringer.id -> Ringer
                id == Dnd.id -> Dnd
                id == GameDnd.id -> GameDnd
                id == ColorMode.id -> ColorMode
                id == HwOverlays.id -> HwOverlays
                else -> null
            }
        }
    }

    /** One read-modify-write of the ledger, under its lock. */
    inner class Tx internal constructor(internal val book: LedgerBook) {

        /**
         * Drives [target] to [value] and records it. [session] marks a game session's change,
         * which a dead session gets undone; [orig] stands in for the value before Pentas when
         * it is known better than the live one.
         */
        fun hold(target: Target, value: String, session: Boolean = false, orig: String? = null): Boolean =
            book.hold(io, target.id, value, session, orig)

        /**
         * Gives [target] back its value from before Pentas, if it still holds Pentas's. One that
         * can't be given back yet stays held.
         */
        fun release(target: Target): Boolean = book.release(io, target.id)

        /** Sets [target] to [value] and stops tracking it. */
        fun reset(target: Target, value: String) = book.reset(io, target.id, value)

        /** Whether [target] still holds the value Pentas last wrote. */
        fun holds(target: Target): Boolean = book.holds(io, target.id)
    }

    private val app = context.applicationContext
    private val dir = context.createDeviceProtectedStorageContext().filesDir
    private val file = File(dir, "ledger.json")
    private val lockFile = File(dir, "ledger.lock")
    private val uiProcess = "${app.packageName}:ui"
    private val inProcess = ThreadLocal<Tx?>()

    private val io = object : LedgerBook.Io {
        override fun read(id: String): String? {
            val target = Target.of(id) ?: return null
            return runCatching { target.read(app) }.getOrNull() ?: target.fallback
        }

        override fun isWriteOnly(id: String) = Target.of(id) is Target.WriteOnlyNode

        override fun canRestore(id: String) = Target.of(id)?.canRestore(app) != false

        override fun write(id: String, value: String): Boolean {
            val target = Target.of(id) ?: return false
            return runCatching { target.write(app, value) }
                .onFailure { Log.w(TAG, "Writing $id = $value failed", it) }
                .getOrDefault(false)
        }
    }

    /** Runs [block] on the ledger. Bookkeeping failures never stop the writes themselves. */
    fun <T> edit(block: Tx.() -> T): T {
        inProcess.get()?.let { return it.block() }
        synchronized(this) {
            val lock = runCatching { RandomAccessFile(lockFile, "rw") }.getOrNull()
            val held = runCatching { lock?.channel?.lock() }.getOrNull()
            val tx = Tx(load())
            inProcess.set(tx)
            try {
                return tx.block()
            } finally {
                inProcess.set(null)
                if (tx.book.dirty) save(tx.book)
                runCatching { held?.release() }
                runCatching { lock?.close() }
            }
        }
    }

    /** Starts a game session in this process: if it dies, its changes get undone. */
    fun beginSession() {
        healDeadSession()
        edit { book.session = Process.myPid() to bootToken() }
    }

    /** Ends this process's session, giving back what it changed and nothing undid. */
    fun endSession() = edit { book.heal(io) }

    /** Undoes a session whose ":ui" process is gone. Returns whether there was one. */
    fun healDeadSession(): Boolean = edit {
        val (pid, boot) = book.session ?: return@edit false
        if (sameBoot(boot, bootToken()) && alive(pid)) return@edit false
        Log.w(TAG, "Session of :ui pid $pid is gone; restoring what it changed")
        book.heal(io)
        true
    }

    /** Whether a live ":ui" process holds a game session. */
    fun sessionLive(): Boolean = edit {
        val (pid, boot) = book.session ?: return@edit false
        sameBoot(boot, bootToken()) && alive(pid)
    }

    /** Gives everything outside a session back to its boot value, for the control plane's safe mode. */
    fun releaseBaseline() = edit { book.releaseBaseline(io) }

    private fun alive(pid: Int): Boolean {
        if (pid == Process.myPid()) return true
        // Unknown means alive: a live session must never be undone under it.
        return runCatching {
            app.getSystemService(ActivityManager::class.java).runningAppProcesses
                ?.any { it.pid == pid && it.processName == uiProcess } == true
        }.getOrDefault(true)
    }

    private fun load(): LedgerBook {
        val json = runCatching { if (file.exists()) JSONObject(file.readText()) else null }
            .onFailure { Log.w(TAG, "Unreadable ledger, starting over", it) }
            .getOrNull()
        val token = bootToken()
        return LedgerBook.fromJson(
            json, token,
            known = { Target.of(it) != null },
            outlivesBoot = { Target.of(it)?.outlivesBoot == true },
            sameBoot = ::sameBootToken,
        )
    }

    private fun save(book: LedgerBook) {
        runCatching {
            val json = book.toJson()
            if (json == null) {
                file.delete()
                return
            }
            // Rename is atomic against a process death; skipping fsync keeps this cheap on the
            // main thread, and only a power cut can cost the bookkeeping.
            val tmp = File(dir, "ledger.json.tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(file)) error("rename failed")
        }.onFailure { Log.w(TAG, "Ledger not saved", it) }
    }

    /** This kernel boot; survives a framework restart, as sysfs does. */
    fun bootToken(): String {
        SystemProperties.get(PROP_BOOT).takeIf { it.isNotEmpty() }?.let { return it }
        SettingsIO.trySetProp(PROP_BOOT, UUID.randomUUID().toString())
        return SystemProperties.get(PROP_BOOT).ifEmpty {
            // No policy for the property: the wall-clock time of the kernel boot.
            "w" + (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 1000
        }
    }

    /** Whether two [bootToken]s name the same boot; wall-clock ones allow for clock adjustment. */
    fun sameBoot(a: String?, b: String?): Boolean = sameBootToken(a, b)

    companion object {
        private const val TAG = "PentasLedger"

        /** Not persistent: cleared by a reboot, kept across a framework restart. */
        private const val PROP_BOOT = "sys.pentas.boot"
        private const val BOOT_SLACK_S = 30

        internal fun sameBootToken(a: String?, b: String?): Boolean {
            if (a.isNullOrEmpty() || b.isNullOrEmpty()) return false
            if (a.startsWith("w") && b.startsWith("w")) {
                val x = a.drop(1).toLongOrNull() ?: return false
                val y = b.drop(1).toLongOrNull() ?: return false
                return abs(x - y) <= BOOT_SLACK_S
            }
            return a == b
        }
    }
}
