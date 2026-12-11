/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.charging

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.thermal.ThermalNodes

/** Warnings shown before charging modes that trade safety margins for speed or heat. */
internal object ChargingCautions {
    const val BYPASS_TITLE = "Caution: Bypass Charging"
    const val BYPASS_TEXT =
        "Bypass charging routes power directly from the charger to the system board without charging the battery.\n\n" +
            "Ensure a stable, high-wattage power supply (PD/QC 30W+ recommended). If disconnected or if power drops " +
            "under peak load, the device may power off instantly."

    const val AGGRESSIVE_TITLE = "Caution: Aggressive Charging"
    private const val HOT_TEXT =
        "This profile raises charge current and the temperature the battery may reach while charging.\n\n" +
            "It charges faster but runs hotter and wears the battery sooner. Use a cool, ventilated spot and " +
            "a charger rated for the power it asks for."
    private const val HYBRID_TEXT =
        "This profile switches to charge-pump bypass while you play and lets the battery run warmer.\n\n" +
            "Bypass needs a stable PD/PPS charger; if power drops under peak load the device may power off."

    /** Quick presets and templates that push current, temperature or bypass. */
    private val HOT_SOURCES = setOf("max_100w", "turbo_48c")
    private val HYBRID_SOURCES = setOf("gaming_bypass", "onyx_gaming")

    /** Sources that are nothing but bypass, hidden where the kernel has no bypass node. */
    private val BYPASS_ONLY_SOURCES = setOf("gaming_bypass", "onyx_gaming")

    fun available(source: ChargingSource): Boolean =
        DeviceSupport.bypassCharging || source.id !in BYPASS_ONLY_SOURCES

    /** The warning for [source], or null when it needs none. */
    fun forSource(source: ChargingSource): String? = when (source.id) {
        in HOT_SOURCES -> HOT_TEXT
        in HYBRID_SOURCES -> if (DeviceSupport.bypassCharging) HYBRID_TEXT else HOT_TEXT
        else -> null
    }

    /** The warning for a policy preset, or null when it needs none. */
    fun forPolicy(preset: ChargingPolicyPresets.Preset): String? = when (preset) {
        ChargingPolicyPresets.Preset.UNRESTRICTED -> HOT_TEXT
        ChargingPolicyPresets.Preset.MARATHON -> if (DeviceSupport.bypassCharging) HYBRID_TEXT else HOT_TEXT
        ChargingPolicyPresets.Preset.BALANCED -> null
    }

    /** Whether going from [current] to [next] turns bypass on, which asks first. */
    fun turnsBypassOn(current: Int, next: Int): Boolean =
        current == ThermalNodes.BYPASS_MODE_OFF && next != ThermalNodes.BYPASS_MODE_OFF
}

@Composable
internal fun ChargingCautionDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "Enable at own risk",
) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = cs.error) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = cs.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
