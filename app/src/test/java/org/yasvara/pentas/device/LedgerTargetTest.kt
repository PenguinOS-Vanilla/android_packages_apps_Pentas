/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import org.junit.Assert.assertEquals
import org.junit.Test
import org.yasvara.pentas.device.Ledger.Target

class LedgerTargetTest {
    /** The ledger keeps only ids: a target `of` can't rebuild is never written or given back. */
    @Test
    fun everyTargetResolvesFromItsId() {
        listOf(
            Target.Node("/sys/a"), Target.WriteOnlyNode("/sys/b"), Target.SecureSetting("s", null),
            Target.SystemSetting("y", null), Target.GlobalSetting("g", null), Target.Ringer, Target.Dnd,
            Target.AutoBrightness, Target.GameDnd, Target.ColorMode, Target.HwOverlays,
        ).forEach { target ->
            val resolved = Target.of(target.id)
            assertEquals(target, resolved)
            assertEquals(target.javaClass, resolved?.javaClass)
        }
    }
}
