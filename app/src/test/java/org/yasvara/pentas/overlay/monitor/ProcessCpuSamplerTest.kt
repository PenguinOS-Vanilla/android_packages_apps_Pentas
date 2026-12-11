/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.monitor

import org.junit.Assert.assertEquals
import org.junit.Test

class ProcessCpuSamplerTest {
    /** The CPU card keys rows by kind, uid and name; LazyColumn throws on a repeated key. */
    @Test
    fun sameNamedProcessesBecomeOneRow() {
        val rows = ProcessCpuSampler.mergeByName(
            listOf(
                ProcessUsage("sh", 1.5f, kind = 1),
                ProcessUsage("com.game", 40f),
                ProcessUsage("sh", 2f, kind = 1),
            ),
        )
        assertEquals(listOf("com.game", "sh"), rows.map { it.name })
        assertEquals(3.5f, rows.last().usagePercent, 0.001f)
        assertEquals(rows.size, rows.distinctBy { "${it.kind}:${it.uid}:${it.name}" }.size)
    }
}
