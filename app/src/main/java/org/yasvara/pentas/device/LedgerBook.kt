/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import org.json.JSONObject

/**
 * The bookkeeping behind [Ledger], free of Android so it can be tested on its own. Targets are
 * plain ids; [Io] reads and writes them.
 */
internal class LedgerBook(private val boot: String) {

    interface Io {
        /** The live value, or the target's fallback when it can't be read. */
        fun read(id: String): String?
        fun write(id: String, value: String): Boolean

        /**
         * A node that can be written but not read back (`touch_dev/bump_sample_rate` answers a
         * read with EINVAL). It is taken to hold what Pentas last wrote, and every hold writes.
         */
        fun isWriteOnly(id: String): Boolean = false

        /** False while [id] can't be given back yet; its entry then stays for a later [release]. */
        fun canRestore(id: String): Boolean = true
    }

    /** What [id] holds now; a write-only target is taken to hold what Pentas last wrote. */
    private fun live(io: Io, id: String): String? =
        if (io.isWriteOnly(id)) entries[id]?.last else io.read(id)

    class Entry(
        val orig: String,
        var last: String,
        var base: String,
        var session: Boolean,
        val boot: String,
    )

    val entries = LinkedHashMap<String, Entry>()

    /** The pid holding a game session, and its boot. */
    var session: Pair<Int, String>? = null
        set(value) { field = value; dirty = true }

    var dirty = false
        private set

    fun hold(io: Io, id: String, value: String, session: Boolean, orig: String?): Boolean {
        val live = live(io, id)
        if ((live != value || io.isWriteOnly(id)) && !io.write(id, value)) return false
        val e = entries[id]
        if (e == null) {
            // Without a known value from before Pentas there is nothing to give back.
            val before = orig ?: live ?: return true
            if (before != value) {
                entries[id] = Entry(before, value, before, session, boot)
                dirty = true
            }
            return true
        }
        // A session's first change remembers the baseline it replaces.
        if (session && !e.session) e.base = live ?: e.last
        if (!session) e.base = e.orig
        e.last = value
        e.session = session
        if (!session && value == e.orig) entries.remove(id)
        dirty = true
        return true
    }

    fun release(io: Io, id: String): Boolean {
        val e = entries[id] ?: return false
        val ours = live(io, id) == e.last
        if (ours && !io.canRestore(id)) return false
        entries.remove(id)
        dirty = true
        return ours && io.write(id, e.orig)
    }

    fun reset(io: Io, id: String, value: String) {
        if (entries.remove(id) != null) dirty = true
        if (io.isWriteOnly(id) || io.read(id) != value) io.write(id, value)
    }

    fun holds(io: Io, id: String): Boolean = entries[id]?.let { live(io, id) == it.last } == true

    /** Session changes go back to what they replaced, and the session marker goes. */
    fun heal(io: Io) {
        for ((id, e) in entries.toList()) {
            if (!e.session) continue
            if (live(io, id) == e.last) {
                if (!io.canRestore(id)) continue
                io.write(id, e.base)
                if (e.base != e.orig) {
                    e.last = e.base
                    e.session = false
                    continue
                }
            }
            entries.remove(id)
        }
        session = null
    }

    /** Everything outside a session goes back to its value from before Pentas. */
    fun releaseBaseline(io: Io) {
        entries.filterValues { !it.session }.keys.toList().forEach { release(io, it) }
    }

    fun toJson(): JSONObject? {
        if (entries.isEmpty() && session == null) return null
        val list = JSONObject()
        for ((id, e) in entries) {
            list.put(id, JSONObject().put("o", e.orig).put("l", e.last).put("b", e.base)
                .put("s", e.session).put("boot", e.boot))
        }
        val json = JSONObject().put("entries", list)
        session?.let { (pid, b) -> json.put("session", JSONObject().put("pid", pid).put("boot", b)) }
        return json
    }

    companion object {
        /**
         * Reads a saved book. Entries [known] rejects, and boot-scoped ones ([outlivesBoot]
         * false) from another boot ([sameBoot]), are dropped.
         */
        fun fromJson(
            json: JSONObject?,
            boot: String,
            known: (String) -> Boolean,
            outlivesBoot: (String) -> Boolean,
            sameBoot: (String, String) -> Boolean,
        ): LedgerBook {
            val book = LedgerBook(boot)
            if (json == null) return book
            var dropped = false
            val list = json.optJSONObject("entries") ?: JSONObject()
            for (id in list.keys()) {
                val o = list.optJSONObject(id) ?: continue
                val e = Entry(
                    orig = o.optString("o"),
                    last = o.optString("l"),
                    base = o.optString("b", o.optString("o")),
                    session = o.optBoolean("s"),
                    boot = o.optString("boot"),
                )
                if (!known(id) || (!outlivesBoot(id) && !sameBoot(e.boot, boot))) {
                    dropped = true
                    continue
                }
                book.entries[id] = e
            }
            json.optJSONObject("session")?.let { book.session = it.optInt("pid") to it.optString("boot") }
            book.dirty = dropped
            return book
        }
    }
}
