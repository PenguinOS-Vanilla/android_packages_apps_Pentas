/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerBookTest {

    /** Targets as a map; ids in [readOnly] refuse writes, ids in [writeOnly] can't be read. */
    private class FakeIo(
        vararg values: Pair<String, String>,
        val readOnly: Set<String> = emptySet(),
        val writeOnly: Set<String> = emptySet(),
    ) : LedgerBook.Io {
        val notYet = mutableSetOf<String>()
        override fun canRestore(id: String) = id !in notYet
        val live = mutableMapOf(*values)
        val writes = mutableListOf<Pair<String, String>>()
        override fun read(id: String) = if (id in writeOnly) null else live[id]
        override fun isWriteOnly(id: String) = id in writeOnly
        override fun write(id: String, value: String): Boolean {
            if (id in readOnly) return false
            live[id] = value
            writes += id to value
            return true
        }
    }

    private val floor = "node:/sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq"

    @Test
    fun releaseGivesBackTheBootValueOnlyWhileTheNodeHoldsOurs() {
        val io = FakeIo(floor to "556800")
        val book = LedgerBook("b1")
        assertTrue(book.hold(io, floor, "1804800", session = false, orig = null))
        assertEquals("1804800", io.live[floor])
        assertTrue(book.release(io, floor))
        assertEquals("556800", io.live[floor])

        // Someone else moved it after our write: theirs wins and we forget the node.
        book.hold(io, floor, "1804800", session = false, orig = null)
        io.live[floor] = "300000"
        assertFalse(book.release(io, floor))
        assertEquals("300000", io.live[floor])
        assertTrue(book.entries.isEmpty())
    }

    @Test
    fun aDeadSessionReturnsToTheBaselineNotTheBootValue() {
        val io = FakeIo(floor to "556800")
        val book = LedgerBook("b1")
        book.hold(io, floor, "1000000", session = false, orig = null) // global baseline
        book.hold(io, floor, "1804800", session = true, orig = null) // the game's floor
        book.heal(io)
        assertEquals("1000000", io.live[floor])
        // Still ours as baseline, so releasing it later gives back the boot value.
        assertFalse(book.entries.getValue(floor).session)
        assertTrue(book.release(io, floor))
        assertEquals("556800", io.live[floor])
    }

    @Test
    fun healingASessionOverNoBaselineGivesBackTheBootValue() {
        val io = FakeIo(floor to "556800", "secure:ax_gaming_gesture_lock" to "0", "dnd" to "1")
        val book = LedgerBook("b1")
        book.session = 42 to "b1"
        book.hold(io, floor, "1804800", session = true, orig = null)
        book.hold(io, "secure:ax_gaming_gesture_lock", "1", session = true, orig = "0")
        book.hold(io, "dnd", "2", session = true, orig = null)
        io.live["dnd"] = "3" // the user changed DND mid-game: left alone
        book.heal(io)
        assertEquals("556800", io.live[floor])
        assertEquals("0", io.live["secure:ax_gaming_gesture_lock"])
        assertEquals("3", io.live["dnd"])
        assertTrue(book.entries.isEmpty())
        assertNull(book.session)
    }

    @Test
    fun theBaselineTakingOverEndsTheSessionClaim() {
        val io = FakeIo(floor to "556800")
        val book = LedgerBook("b1")
        book.hold(io, floor, "1804800", session = true, orig = null)
        book.hold(io, floor, "1000000", session = false, orig = null) // applyGlobal at session end
        book.heal(io)
        assertEquals("1000000", io.live[floor])
        // Holding the boot value again needs no entry.
        book.hold(io, floor, "556800", session = false, orig = null)
        assertTrue(book.entries.isEmpty())
    }

    @Test
    fun nothingIsRecordedWithoutAKnownOriginalOrAChange() {
        val io = FakeIo(floor to "556800", writeOnly = setOf("node:/bump"))
        val book = LedgerBook("b1")
        assertTrue(book.hold(io, floor, "556800", session = true, orig = null))
        assertTrue(io.writes.isEmpty())
        assertTrue(book.hold(io, "node:/bump", "1", session = false, orig = null))
        assertEquals(listOf("node:/bump" to "1"), io.writes)
        assertTrue(book.entries.isEmpty())
    }

    @Test
    fun aWriteOnlyNodeIsUndoneOnlyWhenPentasSetIt() {
        val bump = "wnode:/bump"
        val io = FakeIo(writeOnly = setOf(bump))
        val book = LedgerBook("b1")
        // Never enabled: nothing to give back, and no blind "0".
        assertFalse(book.release(io, bump))
        assertTrue(io.writes.isEmpty())

        book.session = 7 to "b1"
        assertTrue(book.hold(io, bump, "1", session = true, orig = "0"))
        assertTrue(book.holds(io, bump))
        // Re-arming after the panel resumes writes again: the driver may have reset it.
        assertTrue(book.hold(io, bump, "1", session = true, orig = "0"))
        assertEquals(listOf(bump to "1", bump to "1"), io.writes)

        // A dead session gets its "0" back.
        book.heal(io)
        assertEquals(bump to "0", io.writes.last())
        assertTrue(book.entries.isEmpty())

        book.hold(io, bump, "1", session = true, orig = "0")
        assertTrue(book.release(io, bump))
        assertEquals(bump to "0", io.writes.last())
    }

    @Test
    fun whatCantBeGivenBackYetStaysHeldUntilItCan() {
        val auto = "system:screen_brightness_mode"
        val io = FakeIo(auto to "1")
        val book = LedgerBook("b1")
        book.session = 42 to "b1"
        book.hold(io, auto, "0", session = true, orig = null)

        // Locked mid-game: the session ends, the setting waits.
        io.notYet += auto
        assertFalse(book.release(io, auto))
        book.heal(io)
        assertNull(book.session)
        assertEquals("0", io.live[auto])

        io.notYet.clear()
        assertTrue(book.release(io, auto))
        assertEquals("1", io.live[auto])
        assertTrue(book.entries.isEmpty())

        // Changed by the user meanwhile: theirs wins, and nothing is left waiting.
        book.hold(io, auto, "0", session = true, orig = null)
        io.notYet += auto
        io.live[auto] = "1"
        book.heal(io)
        assertTrue(book.entries.isEmpty())
    }

    @Test
    fun aRefusedWriteIsNotRecorded() {
        val io = FakeIo(floor to "556800", readOnly = setOf(floor))
        val book = LedgerBook("b1")
        assertFalse(book.hold(io, floor, "1804800", session = false, orig = null))
        assertTrue(book.entries.isEmpty())
        assertFalse(book.dirty)
    }

    @Test
    fun resetWritesAndForgets() {
        val io = FakeIo("secure:ax_gaming_gesture_lock" to "1")
        val book = LedgerBook("b1")
        book.hold(io, "secure:ax_gaming_gesture_lock", "1", session = true, orig = "0")
        book.reset(io, "secure:ax_gaming_gesture_lock", "0")
        assertEquals("0", io.live["secure:ax_gaming_gesture_lock"])
        assertTrue(book.entries.isEmpty())
        book.reset(io, "secure:ax_gaming_gesture_lock", "0")
        assertEquals(1, io.writes.count { it.second == "0" })
    }

    @Test
    fun releaseBaselineLeavesALiveSessionAlone() {
        val io = FakeIo(floor to "556800", "node:/sconfig" to "0", "dnd" to "1")
        val book = LedgerBook("b1")
        book.hold(io, "node:/sconfig", "10", session = false, orig = null)
        book.hold(io, "dnd", "2", session = true, orig = null)
        book.releaseBaseline(io)
        assertEquals("0", io.live["node:/sconfig"])
        assertEquals("2", io.live["dnd"])
        assertTrue(book.entries.containsKey("dnd"))
    }

    @Test
    fun savedBooksDropOnlyBootScopedEntriesFromAnotherBoot() {
        val io = FakeIo(floor to "556800", "system:three_finger_gesture" to "1", "unknown" to "x")
        val book = LedgerBook("b1")
        book.session = 7 to "b1"
        book.hold(io, floor, "1804800", session = true, orig = null)
        book.hold(io, "system:three_finger_gesture", "0", session = true, orig = null)
        book.hold(io, "unknown", "y", session = false, orig = null)
        val json = book.toJson()!!

        fun load(boot: String) = LedgerBook.fromJson(
            org.json.JSONObject(json.toString()), boot,
            known = { it != "unknown" },
            outlivesBoot = { it.startsWith("system:") },
            sameBoot = { a, b -> a == b },
        )
        val same = load("b1")
        assertEquals(setOf(floor, "system:three_finger_gesture"), same.entries.keys)
        assertEquals(7 to "b1", same.session)
        assertEquals("1", same.entries.getValue("system:three_finger_gesture").orig)
        assertTrue(same.entries.getValue(floor).session)

        val next = load("b2")
        assertEquals(setOf("system:three_finger_gesture"), next.entries.keys)
        assertTrue(next.dirty)
    }

    @Test
    fun anEmptyBookSavesNothing() {
        val io = FakeIo(floor to "556800")
        val book = LedgerBook("b1")
        assertNull(book.toJson())
        book.session = 1 to "b1"
        book.hold(io, floor, "1804800", session = true, orig = null)
        book.heal(io)
        assertNull(book.toJson())
    }

    @Test
    fun wallClockBootTokensAllowForClockAdjustment() {
        assertTrue(Ledger.sameBootToken("w1000", "w1020"))
        assertFalse(Ledger.sameBootToken("w1000", "w1100"))
        assertTrue(Ledger.sameBootToken("uuid-a", "uuid-a"))
        assertFalse(Ledger.sameBootToken("uuid-a", "w1000"))
        assertFalse(Ledger.sameBootToken(null, "uuid-a"))
    }
}
