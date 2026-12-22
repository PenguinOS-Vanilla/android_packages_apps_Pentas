/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.handle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import org.yasvara.pentas.data.AppSettings

/** All 20 creative edge-handle visual presets for the Pentas in-game sidebar. */
enum class HandleStyle(
    val id: String,
    val label: String,
    val category: String,
) {
    CLASSIC("classic", "Classic Pill", "Minimal"),
    CHEVRON("chevron", "Chevron Tab", "Minimal"),
    NEON_STRIP("neon_strip", "Neon Edge Strip", "Gaming"),
    FLOATING_ORB("floating_orb", "Floating Orb", "Floating"),
    NOTCH_WING("notch_wing", "Notch Wing", "Ergonomic"),
    FPS_BADGE("fps_badge", "FPS Live Badge", "Telemetry"),
    TRIPLE_DOT("dual_dot", "Triple-Dot Grip", "Minimal"),
    ROG_BLADE("rog_blade", "ROG Blade", "Gaming"),
    HYPER_GLASS("hyper_glass", "HyperOS Glass", "OS Style"),
    LIQUID_DROP("liquid_drop", "Liquid Drop", "Expressive"),
    THERMAL_PULSE("thermal_pulse", "Thermal Pulse", "Telemetry"),
    DUAL_SPLIT("dual_split", "Dual-Action Split", "Smart"),
    HEX_TRIGGER("hex_latch", "Hex Trigger", "Gaming"),
    STEALTH_LINE("stealth_line", "Stealth Hairline", "Invisible"),
    CYBER_BRACKET("cyber_bracket", "Cyber Bracket", "Gaming"),
    RING_HALO("ring_halo", "Ring Halo", "Floating"),
    BATTERY_ARC("battery_arc", "Battery Arc Bar", "Telemetry"),
    MINI_ISLAND("mini_island", "Mini Island HUD", "Telemetry"),
    SWIPE_RIBBON("swipe_ribbon", "Swipe Ribbon", "Expressive"),
    GESTURE_ONLY("gesture_only", "Gesture Only", "Invisible");

    companion object {
        private val byId: Map<String, HandleStyle> = entries.associateBy { it.id }

        fun fromId(id: String): HandleStyle = byId[id] ?: CLASSIC
    }
}

/** Optional quick gesture action triggered on deliberate swipe up/down on the edge handle. */
enum class HandleQuickAction(val key: String, val label: String) {
    NONE("none", "Off"),
    SCREENSHOT("screenshot", "Screenshot"),
    TOGGLE_BYPASS("toggle_bypass", "Toggle Bypass"),
    NEXT_THERMAL("next_thermal", "Next Thermal");

    companion object {
        private val byKey: Map<String, HandleQuickAction> = entries.associateBy { it.key }

        fun fromKey(key: String): HandleQuickAction = byKey[key] ?: NONE
    }
}

/** Snapshot of basic + advanced edge-handle settings. */
@Immutable
data class HandleConfig(
    val style: HandleStyle,
    val idleAlpha: Float,
    val activeAlpha: Float,
    val scale: Float,
    val edgeMarginDp: Int,
    val autoHideMs: Long,
    val glowEnabled: Boolean,
    val hapticsEnabled: Boolean,
    val swipeUpAction: HandleQuickAction,
    val swipeDownAction: HandleQuickAction,
)

@Composable
fun rememberHandleConfig(settings: AppSettings): HandleConfig {
    val styleId = settings.handleStyleState.value
    val idleAlphaPct = settings.handleIdleAlphaState.value
    val activeAlphaPct = settings.handleActiveAlphaState.value
    val scalePct = settings.handleScaleState.value
    val edgeMarginDp = settings.handleEdgeMarginDpState.value
    val autoHideSec = settings.handleAutoHideSecState.value
    val glowEnabled = settings.handleGlowEnabledState.value
    val hapticsEnabled = settings.handleHapticsState.value
    val swipeUpKey = settings.handleSwipeUpActionState.value
    val swipeDownKey = settings.handleSwipeDownActionState.value

    return remember(
        styleId,
        idleAlphaPct,
        activeAlphaPct,
        scalePct,
        edgeMarginDp,
        autoHideSec,
        glowEnabled,
        hapticsEnabled,
        swipeUpKey,
        swipeDownKey,
    ) {
        HandleConfig(
            style = HandleStyle.fromId(styleId),
            idleAlpha = idleAlphaPct / 100f,
            activeAlpha = activeAlphaPct / 100f,
            scale = scalePct / 100f,
            edgeMarginDp = edgeMarginDp,
            autoHideMs = autoHideSec * 1000L,
            glowEnabled = glowEnabled,
            hapticsEnabled = hapticsEnabled,
            swipeUpAction = HandleQuickAction.fromKey(swipeUpKey),
            swipeDownAction = HandleQuickAction.fromKey(swipeDownKey),
        )
    }
}
