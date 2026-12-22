/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.theme

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import org.yasvara.pentas.overlay.theme.coloros.ColorOsTheme
import org.yasvara.pentas.overlay.theme.hyperos.HyperOsTheme
import org.yasvara.pentas.overlay.theme.rog.RogGenieTheme
import org.yasvara.pentas.overlay.theme.vivo.VivoCubeTheme
import org.yasvara.pentas.overlay.theme.yasvara.YasvaraTheme

/**
 * Registers all built-in Gamebar theme plugins via Hilt multibinding.
 * Adding a new theme only requires binding another [GamebarTheme] here.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ThemeModule {
    @Binds @IntoSet abstract fun yasvara(impl: YasvaraTheme): GamebarTheme
    @Binds @IntoSet abstract fun hyperOs(impl: HyperOsTheme): GamebarTheme
    @Binds @IntoSet abstract fun colorOs(impl: ColorOsTheme): GamebarTheme
    @Binds @IntoSet abstract fun rogGenie(impl: RogGenieTheme): GamebarTheme
    @Binds @IntoSet abstract fun vivoCube(impl: VivoCubeTheme): GamebarTheme
}
