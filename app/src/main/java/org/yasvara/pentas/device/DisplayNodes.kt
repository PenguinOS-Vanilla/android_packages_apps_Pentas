/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import android.os.SystemProperties
import org.yasvara.pentas.thermal.KernelNodeIO
import org.yasvara.pentas.thermal.ThermalNodes

/**
 * The panel's HBM and DC dimming switches.
 *
 * Kernels with Xiaomi's mi_display driver take both through its `disp_param` node. A kernel
 * without it (6.6) has no common node, so the device tree names one per switch:
 *
 *     ro.pentas.display.hbm_node / hbm_on / hbm_off
 *     ro.pentas.display.dc_node  / dc_on  / dc_off
 *
 * A switch with no node Pentas can write is null, and nothing reads or overrides brightness
 * on its behalf.
 */
object DisplayNodes {
    class Switch(val path: String, val on: String, val off: String) {
        fun value(enabled: Boolean) = if (enabled) on else off
    }

    val hbm: Switch? by lazy {
        resolve("hbm", ThermalNodes.DISP_PARAM_HBM_ON, ThermalNodes.DISP_PARAM_HBM_OFF)
    }

    val dc: Switch? by lazy {
        resolve("dc", ThermalNodes.DISP_PARAM_DC_ON, ThermalNodes.DISP_PARAM_DC_OFF)
    }

    private fun resolve(name: String, legacyOn: String, legacyOff: String): Switch? {
        val node = SystemProperties.get("ro.pentas.display.${name}_node")
        val switch = if (node.isNotEmpty()) {
            Switch(
                node,
                SystemProperties.get("ro.pentas.display.${name}_on", "1"),
                SystemProperties.get("ro.pentas.display.${name}_off", "0"),
            )
        } else {
            Switch(ThermalNodes.DISP_PARAM, legacyOn, legacyOff)
        }
        return switch.takeIf { KernelNodeIO.isWritable(it.path) }
    }
}
