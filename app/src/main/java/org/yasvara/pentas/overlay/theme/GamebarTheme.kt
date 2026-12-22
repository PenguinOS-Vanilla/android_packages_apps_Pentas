/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import javax.inject.Inject
import javax.inject.Singleton

/** Where the theme's open overlay docks on screen. */
enum class OverlayAnchor {
    /** Classic side-edge panel (left or right depending on handle side). */
    SIDE_EDGE,

    /** Bottom-center cockpit HUD (ASUS ROG Game Genie 1:1). */
    BOTTOM_CENTER,
}

/**
 * Maintainable plugin contract for every Pentas Gamebar theme.
 * Adding a new OEM or custom theme only requires implementing this interface and binding it via Hilt `@IntoSet`.
 */
interface GamebarTheme {
    val id: String
    val name: String
    val tag: String
    val description: String
    val anchor: OverlayAnchor get() = OverlayAnchor.SIDE_EDGE
    val signatureAccent: Color
    @get:DrawableRes val iconRes: Int
    val sortOrder: Int get() = 100

    /** Optional OEM-authentic panel height in dp (clamped to screen bounds by [Sidebar]). */
    fun preferredHeightDp(isLandscape: Boolean): Int? = null

    /** Renders the theme's Home / Gamebar surface using live [org.yasvara.pentas.overlay.LocalOverlay] state. */
    @Composable
    fun Render(
        mode: Int,
        onLeft: Boolean,
        close: () -> Unit,
    )
}

/** Central registry collecting all [GamebarTheme] plugins via Hilt multibinding. */
@Singleton
class GamebarThemeRegistry @Inject constructor(
    themes: Set<@JvmSuppressWildcards GamebarTheme>,
) {
    val all: List<GamebarTheme> = themes.sortedBy { it.sortOrder }

    fun find(id: String): GamebarTheme {
        val resolvedId = if (id == "oxygenos") "coloros" else id
        return all.firstOrNull { it.id == resolvedId }
            ?: all.firstOrNull { it.id == "yasvara" }
            ?: all.first()
    }
}
