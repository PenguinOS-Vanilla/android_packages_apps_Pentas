/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.yasvara.pentas.data.AppSettings

/** Where Pentas derives its primary/container accent palette from. */
enum class ColorSource(val key: String, val label: String) {
    MONET("monet", "Material You"),
    CUSTOM("custom", "Custom"),
    SIGNATURE("signature", "Theme Native");

    companion object {
        fun fromKey(key: String): ColorSource = entries.firstOrNull { it.key == key } ?: MONET
    }
}

/** Surface backing style for the in-game overlay and app dark mode. */
enum class SurfaceMode(val key: String, val label: String) {
    AMOLED("amoled", "AMOLED Black"),
    ELEVATED("elevated", "Dark Elevated"),
    GLASS("glass", "Frosted Glass");

    companion object {
        fun fromKey(key: String): SurfaceMode = entries.firstOrNull { it.key == key } ?: AMOLED
    }
}

/** Curated M3 Expressive seed presets for quick picking in Settings Studio. */
data class SeedPreset(val name: String, val argb: Int)

object PentasColorResolver {
    val presets: List<SeedPreset> = listOf(
        SeedPreset("Ocean Sky", 0xFF7DD3FC.toInt()),
        SeedPreset("Violet Dusk", 0xFFC4B5FD.toInt()),
        SeedPreset("Forest Sage", 0xFF6EE7B7.toInt()),
        SeedPreset("Hyper Gold", 0xFFE8B96A.toInt()),
        SeedPreset("Crimson ROG", 0xFFFF1E42.toInt()),
        SeedPreset("OnePlus Red", 0xFFEB0028.toInt()),
        SeedPreset("Cyber Cyan", 0xFF22D3EE.toInt()),
        SeedPreset("Vivo Ember", 0xFFFFB020.toInt()),
    )

    /** Signature seed per overlay theme when [ColorSource.SIGNATURE] is selected. */
    fun signatureSeedFor(themeId: String): Color = when (themeId) {
        "hyperos" -> Color(0xFF3482FF)
        "coloros" -> Color(0xFF64BD0B)
        "rog" -> Color(0xFFFF0029)
        "vivo" -> Color(0xFFFFCF44)
        else -> Color(0xFF7DD3FC)
    }

    /**
     * Resolves a complete Material 3 [ColorScheme] without external color-utilities jars,
     * deriving high-contrast tonal primary/secondary/tertiary containers from the active seed.
     */
    fun resolve(
        context: Context,
        darkTheme: Boolean,
        colorSource: ColorSource,
        customSeedArgb: Int,
        themeId: String,
        surfaceMode: SurfaceMode,
        forOverlay: Boolean,
    ): ColorScheme {
        val base = if (darkTheme || forOverlay) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }

        val withSurface = if (darkTheme || forOverlay) {
            when (surfaceMode) {
                SurfaceMode.AMOLED -> base.copy(
                    background = Color.Black,
                    surface = if (forOverlay) Color(0xFF0A0B0F) else Color.Black,
                    surfaceContainerLow = Color(0xFF0E1015),
                    surfaceContainer = Color(0xFF13151C),
                    surfaceContainerHigh = Color(0xFF1C1F28),
                    surfaceContainerHighest = Color(0xFF262A36),
                )
                SurfaceMode.ELEVATED -> base.copy(
                    background = Color(0xFF0B0D13),
                    surface = Color(0xFF131620),
                    surfaceContainerLow = Color(0xFF161A26),
                    surfaceContainer = Color(0xFF1C2130),
                    surfaceContainerHigh = Color(0xFF242A3C),
                    surfaceContainerHighest = Color(0xFF2F364C),
                )
                SurfaceMode.GLASS -> base.copy(
                    background = Color(0xFF06080F),
                    surface = Color(0xFF101522),
                    surfaceContainerLow = Color(0xFF141B2B),
                    surfaceContainer = Color(0xFF1A2236),
                    surfaceContainerHigh = Color(0xFF222D45),
                    surfaceContainerHighest = Color(0xFF2C3A57),
                )
            }
        } else {
            base
        }

        if (colorSource == ColorSource.MONET) return withSurface

        val seed = when (colorSource) {
            ColorSource.CUSTOM -> Color(customSeedArgb)
            ColorSource.SIGNATURE -> signatureSeedFor(themeId)
            ColorSource.MONET -> return withSurface
        }

        return applySeed(withSurface, seed, darkTheme || forOverlay)
    }

    fun resolveFromSettings(
        context: Context,
        settings: AppSettings,
        darkTheme: Boolean,
        forOverlay: Boolean,
    ): ColorScheme {
        val src = if (!forOverlay && !settings.applyColorToAppState.value) {
            ColorSource.MONET
        } else {
            ColorSource.fromKey(settings.colorSourceState.value)
        }
        return resolve(
            context = context,
            darkTheme = darkTheme,
            colorSource = src,
            customSeedArgb = settings.customSeedColorState.value,
            themeId = settings.themeIdState.value,
            surfaceMode = SurfaceMode.fromKey(settings.surfaceModeState.value),
            forOverlay = forOverlay,
        )
    }

    private fun applySeed(base: ColorScheme, seed: Color, dark: Boolean): ColorScheme {
        return if (dark) {
            val primary = lerp(seed, Color.White, 0.22f)
            val onPrimary = if (primary.luminance() > 0.45f) Color(0xFF090B10) else Color.White
            val primaryContainer = lerp(seed, Color(0xFF0B0D12), 0.68f)
            val onPrimaryContainer = lerp(seed, Color.White, 0.78f)
            val secondary = lerp(seed, Color(0xFFB4C0D4), 0.45f)
            val secondaryContainer = lerp(seed, Color(0xFF141822), 0.76f)
            val onSecondaryContainer = lerp(seed, Color.White, 0.82f)
            val tertiary = hueShift(primary, 35f)
            val tertiaryContainer = lerp(tertiary, Color(0xFF0B0D12), 0.68f)
            val onTertiary = if (tertiary.luminance() > 0.45f) Color(0xFF090B10) else Color.White
            val onTertiaryContainer = lerp(tertiary, Color.White, 0.78f)
            base.copy(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                inversePrimary = lerp(seed, Color.Black, 0.35f),
                secondary = secondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                surfaceTint = primary,
            )
        } else {
            val primary = lerp(seed, Color.Black, 0.28f)
            val onPrimary = Color.White
            val primaryContainer = lerp(seed, Color.White, 0.76f)
            val onPrimaryContainer = lerp(seed, Color.Black, 0.72f)
            val secondaryContainer = lerp(seed, Color.White, 0.84f)
            val onSecondaryContainer = lerp(seed, Color.Black, 0.68f)
            val tertiary = hueShift(primary, 35f)
            val tertiaryContainer = lerp(tertiary, Color.White, 0.76f)
            val onTertiaryContainer = lerp(tertiary, Color.Black, 0.72f)
            base.copy(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                inversePrimary = lerp(seed, Color.White, 0.4f),
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = Color.White,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                surfaceTint = primary,
            )
        }
    }

    /** Tertiary accents follow the seed, a third of the wheel away, so sliders and badges match it. */
    private fun hueShift(color: Color, degrees: Float): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        hsv[0] = (hsv[0] + degrees) % 360f
        if (hsv[0] < 0f) hsv[0] += 360f
        return Color.hsv(hsv[0], hsv[1].coerceAtLeast(0.45f), hsv[2].coerceIn(0.55f, 1f))
    }
}
