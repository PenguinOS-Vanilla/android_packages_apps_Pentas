/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.thermal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalProfilesTest {
    @Test fun everyBuiltinShowsAsAnOfferedPreset() {
        ThermalProfiles.PROFILE_NAMES.indices.forEach { index ->
            val shown = ThermalProfiles.canonicalIndex(index, powerSave = true)
            assertTrue("$index → $shown", shown in ThermalProfiles.UNIQUE_PROFILE_INDICES)
        }
    }

    @Test fun aliasesKeepTheirSconfig() {
        ThermalProfiles.PROFILE_NAMES.indices.forEach { index ->
            assertEquals(ThermalProfiles.PROFILE_SCONFIG[index],
                ThermalProfiles.PROFILE_SCONFIG[ThermalProfiles.canonicalIndex(index, powerSave = true)])
        }
    }

    @Test fun customProfilesPassThrough() {
        val custom = ThermalProfiles.CUSTOM_PROFILE_BASE + 2
        assertEquals(custom, ThermalProfiles.canonicalIndex(custom, powerSave = false))
        assertEquals(custom, ThermalProfiles.effectiveIndex(custom, powerSave = false))
    }

    @Test fun batterySaverWithoutPowerSaveIsDefault() {
        val saver = ThermalProfiles.PROFILE_BATTERY_SAVER
        assertEquals(1, ThermalProfiles.canonicalIndex(saver, powerSave = false))
        assertEquals(1, ThermalProfiles.effectiveIndex(saver, powerSave = false))
        // The node's scene without the node: Default's sconfig.
        assertEquals(0, ThermalProfiles.PROFILE_SCONFIG[ThermalProfiles.effectiveIndex(saver, powerSave = false)])
        assertEquals(saver, ThermalProfiles.canonicalIndex(saver, powerSave = true))
        assertEquals(saver, ThermalProfiles.effectiveIndex(saver, powerSave = true))
    }
}
