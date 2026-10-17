/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.yasvara.pentas.utils.ObservablePreferences

/**
 * Session-scoped Game DND mode (completely separate from global System DND;
 * automatically restored when the game closes).
 */
enum class GameDndMode(val value: Int, val label: String) {
    OFF(0, "Off"),
    NO_BANNER(1, "No Banner"),
    VIBRATE_ONLY(2, "Vibrate"),
    FULL_SILENT(3, "Silent");

    companion object {
        fun fromValue(v: Int): GameDndMode = entries.firstOrNull { it.value == v } ?: OFF
    }
}

/** App preferences. Session switches and studio customization are observable so the sidebar follows edits live. */
class AppSettings(context: Context) {
    private val db: SharedPreferences =
        context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)

    init {
        // One-time migration from legacy binary `pentas_auto_dnd` to 4-mode `pentas_game_dnd_mode`.
        if (!db.contains(KEY_GAME_DND_MODE) && db.getBoolean(KEY_AUTO_DND, false)) {
            db.edit { putString(KEY_GAME_DND_MODE, GameDndMode.FULL_SILENT.value.toString()) }
        }
    }

    val observable by lazy { ObservablePreferences(db) }

    /** Handle side (negative = left) and height. */
    var x by observable.int("offset_x", 1)
    var y by observable.int("offset_y", 200)

    var stayAwake by observable.boolean(KEY_STAY_AWAKE, false)
    val stayAwakeState get() = observable.booleanState(KEY_STAY_AWAKE, false)
    var noAutoBrightness by observable.boolean(KEY_AUTO_BRIGHTNESS_DISABLE, true)
    var autoDnd by observable.boolean(KEY_AUTO_DND, false)
    /** Session-scoped Game DND mode (0=Off, 1=No Banner, 2=Vibrate, 3=Silent). */
    var gameDndMode by observable.stringInt(KEY_GAME_DND_MODE, GameDndMode.OFF.value)
    var danmaku by observable.boolean(KEY_DANMAKU, true)
    var lockBottomGesture by observable.boolean(KEY_LOCK_BOTTOM_GESTURE, false)
    val lockBottomGestureState get() = observable.booleanState(KEY_LOCK_BOTTOM_GESTURE, false)
    var noThreeScreenshot by observable.boolean(KEY_NO_THREE_SCREENSHOT, true)
    var callsMode by observable.stringInt(KEY_CALLS_MODE, 0)
    var callOverlay by observable.boolean(KEY_CALL_OVERLAY, true)
    var memoryManagement by observable.boolean(KEY_MEMORY_MANAGEMENT, false)
    var cacheManagement by observable.boolean(KEY_CACHE_MANAGEMENT, false)
    /** AudioManager ringer mode for the session; 3 keeps the current one. */
    var ringerMode by observable.stringInt(KEY_RINGER_MODE, 3)

    var bannerSource by observable.string(KEY_BANNER_SOURCE, org.yasvara.pentas.data.banner.BannerSource.DEFAULT.key)
    var bannerAutoFetch by observable.boolean(KEY_BANNER_AUTO_FETCH, true)

    var libraryCompact by observable.boolean(KEY_LIBRARY_COMPACT, false)
    val libraryCompactState get() = observable.booleanState(KEY_LIBRARY_COMPACT, false)

    // ── Theme & Surface Studio ──────────────────────────────────────────────

    var themeId by observable.string(KEY_THEME_ID, "yasvara")
    val themeIdState get() = observable.stringState(KEY_THEME_ID, "yasvara")

    var quickThemeSwitcher by observable.boolean(KEY_QUICK_THEME_SWITCHER, true)
    val quickThemeSwitcherState get() = observable.booleanState(KEY_QUICK_THEME_SWITCHER, true)

    var surfaceMode by observable.string(KEY_SURFACE_MODE, "amoled")
    val surfaceModeState get() = observable.stringState(KEY_SURFACE_MODE, "amoled")

    var panelAlpha by observable.intClamped(KEY_PANEL_ALPHA, 95, 65..100)
    val panelAlphaState get() = observable.intClampedState(KEY_PANEL_ALPHA, 95, 65..100)

    var enableWindowBlur by observable.boolean(KEY_ENABLE_WINDOW_BLUR, false)
    val enableWindowBlurState get() = observable.booleanState(KEY_ENABLE_WINDOW_BLUR, false)

    // ── Material You & Color Engine ─────────────────────────────────────────

    var colorSource by observable.string(KEY_COLOR_SOURCE, "monet")
    val colorSourceState get() = observable.stringState(KEY_COLOR_SOURCE, "monet")

    var customSeedColor by observable.int(KEY_CUSTOM_SEED_COLOR, 0xFF7DD3FC.toInt())
    val customSeedColorState get() = observable.intState(KEY_CUSTOM_SEED_COLOR, 0xFF7DD3FC.toInt())

    var applyColorToApp by observable.boolean(KEY_APPLY_COLOR_TO_APP, true)
    val applyColorToAppState get() = observable.booleanState(KEY_APPLY_COLOR_TO_APP, true)

    // ── 20-Style Edge Pill & Advanced Handle Config ─────────────────────────

    var handleStyle by observable.string(KEY_HANDLE_STYLE, "classic")
    val handleStyleState get() = observable.stringState(KEY_HANDLE_STYLE, "classic")

    var handleIdleAlpha by observable.intClamped(KEY_HANDLE_IDLE_ALPHA, 45, 10..100)
    val handleIdleAlphaState get() = observable.intClampedState(KEY_HANDLE_IDLE_ALPHA, 45, 10..100)

    var handleActiveAlpha by observable.intClamped(KEY_HANDLE_ACTIVE_ALPHA, 95, 50..100)
    val handleActiveAlphaState get() = observable.intClampedState(KEY_HANDLE_ACTIVE_ALPHA, 95, 50..100)

    var handleScale by observable.intClamped(KEY_HANDLE_SCALE, 100, 75..140)
    val handleScaleState get() = observable.intClampedState(KEY_HANDLE_SCALE, 100, 75..140)

    var handleEdgeMarginDp by observable.intClamped(KEY_HANDLE_EDGE_MARGIN, 4, 0..12)
    val handleEdgeMarginDpState get() = observable.intClampedState(KEY_HANDLE_EDGE_MARGIN, 4, 0..12)

    var handleAutoHideSec by observable.intClamped(KEY_HANDLE_AUTO_HIDE_SEC, 3, 0..10)
    val handleAutoHideSecState get() = observable.intClampedState(KEY_HANDLE_AUTO_HIDE_SEC, 3, 0..10)

    var handleGlowEnabled by observable.boolean(KEY_HANDLE_GLOW, true)
    val handleGlowEnabledState get() = observable.booleanState(KEY_HANDLE_GLOW, true)

    var handleHaptics by observable.boolean(KEY_HANDLE_HAPTICS, true)
    val handleHapticsState get() = observable.booleanState(KEY_HANDLE_HAPTICS, true)

    var handleSwipeUpAction by observable.string(KEY_HANDLE_SWIPE_UP, "none")
    val handleSwipeUpActionState get() = observable.stringState(KEY_HANDLE_SWIPE_UP, "none")

    var handleSwipeDownAction by observable.string(KEY_HANDLE_SWIPE_DOWN, "none")
    val handleSwipeDownActionState get() = observable.stringState(KEY_HANDLE_SWIPE_DOWN, "none")

    // ── Dual-Mode Game Library (Vertical & Horizontal) ──────────────────────

    /** "auto" | "portrait" | "landscape" */
    var libraryOrientation by observable.string(KEY_LIBRARY_ORIENTATION, "auto")
    val libraryOrientationState get() = observable.stringState(KEY_LIBRARY_ORIENTATION, "auto")

    /** "hero_grid" | "compact_list" | "arcade_3col" | "full_banner" */
    var libraryPortraitStyle by observable.string(KEY_LIBRARY_PORTRAIT_STYLE, "hero_grid")
    val libraryPortraitStyleState get() = observable.stringState(KEY_LIBRARY_PORTRAIT_STYLE, "hero_grid")

    /** "carousel" | "console_dock" | "split_grid" */
    var libraryLandscapeStyle by observable.string(KEY_LIBRARY_LANDSCAPE_STYLE, "carousel")
    val libraryLandscapeStyleState get() = observable.stringState(KEY_LIBRARY_LANDSCAPE_STYLE, "carousel")

    var libraryShowHero by observable.boolean(KEY_LIBRARY_SHOW_HERO, true)
    val libraryShowHeroState get() = observable.booleanState(KEY_LIBRARY_SHOW_HERO, true)

    var libraryShowBadges by observable.boolean(KEY_LIBRARY_SHOW_BADGES, true)
    val libraryShowBadgesState get() = observable.booleanState(KEY_LIBRARY_SHOW_BADGES, true)

    var libraryBackdropBlur by observable.boolean(KEY_LIBRARY_BACKDROP_BLUR, true)
    val libraryBackdropBlurState get() = observable.booleanState(KEY_LIBRARY_BACKDROP_BLUR, true)

    var tileOrder: List<String>
        get() = list(KEY_TILE_ORDER)
        set(v) = db.edit { putString(KEY_TILE_ORDER, v.joinToString(",")) }

    var quickToggleOrder: List<String>
        get() = list(KEY_QUICK_TOGGLE_ORDER)
        set(v) = db.edit { putString(KEY_QUICK_TOGGLE_ORDER, v.joinToString(",")) }

    private fun list(key: String) = db.getString(key, "").orEmpty().split(',').filter { it.isNotEmpty() }

    fun getString(key: String, default: String): String = db.getString(key, default) ?: default
    fun putString(key: String, value: String) = db.edit { putString(key, value) }

    companion object {
        const val KEY_AUTO_BRIGHTNESS_DISABLE = "pentas_auto_brightness_disabled"
        const val KEY_STAY_AWAKE = "pentas_stay_awake"
        const val KEY_CALLS_MODE = "pentas_calls_mode"
        const val KEY_RINGER_MODE = "pentas_ringer_mode"
        const val KEY_LOCK_BOTTOM_GESTURE = "pentas_lock_bottom_gesture"
        const val KEY_NO_THREE_SCREENSHOT = "pentas_no_three_screenshot"
        const val KEY_AUTO_DND = "pentas_auto_dnd"
        const val KEY_GAME_DND_MODE = "pentas_game_dnd_mode"
        const val KEY_DANMAKU = "pentas_danmaku"
        const val KEY_CALL_OVERLAY = "pentas_call_overlay"
        const val KEY_MEMORY_MANAGEMENT = "pentas_memory_management"
        const val KEY_CACHE_MANAGEMENT = "pentas_cache_management"
        const val KEY_BANNER_SOURCE = "pentas_banner_source"
        const val KEY_BANNER_AUTO_FETCH = "pentas_banner_auto_fetch"
        const val KEY_LIBRARY_COMPACT = "pentas_library_compact"

        const val KEY_THEME_ID = "pentas_theme_id"
        const val KEY_QUICK_THEME_SWITCHER = "pentas_quick_theme_switcher"
        const val KEY_SURFACE_MODE = "pentas_surface_mode"
        const val KEY_PANEL_ALPHA = "pentas_panel_alpha"
        const val KEY_ENABLE_WINDOW_BLUR = "pentas_enable_window_blur"

        const val KEY_COLOR_SOURCE = "pentas_color_source"
        const val KEY_CUSTOM_SEED_COLOR = "pentas_custom_seed_color"
        const val KEY_APPLY_COLOR_TO_APP = "pentas_apply_color_to_app"

        const val KEY_HANDLE_STYLE = "pentas_handle_style"
        const val KEY_HANDLE_IDLE_ALPHA = "pentas_handle_idle_alpha"
        const val KEY_HANDLE_ACTIVE_ALPHA = "pentas_handle_active_alpha"
        const val KEY_HANDLE_SCALE = "pentas_handle_scale"
        const val KEY_HANDLE_EDGE_MARGIN = "pentas_handle_edge_margin"
        const val KEY_HANDLE_AUTO_HIDE_SEC = "pentas_handle_auto_hide_sec"
        const val KEY_HANDLE_GLOW = "pentas_handle_glow"
        const val KEY_HANDLE_HAPTICS = "pentas_handle_haptics"
        const val KEY_HANDLE_SWIPE_UP = "pentas_handle_swipe_up"
        const val KEY_HANDLE_SWIPE_DOWN = "pentas_handle_swipe_down"

        const val KEY_LIBRARY_ORIENTATION = "pentas_library_orientation"
        const val KEY_LIBRARY_PORTRAIT_STYLE = "pentas_library_portrait_style"
        const val KEY_LIBRARY_LANDSCAPE_STYLE = "pentas_library_landscape_style"
        const val KEY_LIBRARY_SHOW_HERO = "pentas_library_show_hero"
        const val KEY_LIBRARY_SHOW_BADGES = "pentas_library_show_badges"
        const val KEY_LIBRARY_BACKDROP_BLUR = "pentas_library_backdrop_blur"

        private const val KEY_TILE_ORDER = "tile_order"
        private const val KEY_QUICK_TOGGLE_ORDER = "quick_toggle_order"
    }
}
