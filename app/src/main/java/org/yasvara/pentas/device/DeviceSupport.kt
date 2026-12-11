/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import android.os.SystemProperties
import org.yasvara.pentas.thermal.KernelNodeIO
import org.yasvara.pentas.thermal.ThermalNodes

/** What the device ships beyond the stock vendor thermal stack. */
object DeviceSupport {
    /**
     * Yasvara's mi_thermal_engine reads the custom thermal curves and charging curves Pentas
     * publishes. Without it those controls change nothing, and a custom thermal profile would
     * leave the no-limits vendor config in place with no curve behind it. The stock mi_thermald
     * is not that daemon: it only follows `thermal_message/sconfig`.
     */
    val thermalDaemon: Boolean by lazy {
        SystemProperties.getBoolean("ro.pentas.thermal_daemon", false) ||
            SystemProperties.get("init.svc.mi_thermal_engine") == "running"
    }

    /** A present but inaccessible node must not expose a switch that cannot apply. */
    val bypassCharging: Boolean by lazy { KernelNodeIO.isWritable(ThermalNodes.BYPASS_CHARGE) }

    /**
     * The Battery Saver thermal scene is the Default scene plus `power_save/powersave_mode`.
     * Without that node it is plain Default, and following system Battery Saver changes nothing.
     */
    val powerSave: Boolean by lazy { KernelNodeIO.isWritable(ThermalNodes.POWERSAVE_MODE) }
}
