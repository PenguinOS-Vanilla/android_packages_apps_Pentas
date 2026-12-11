/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.rememberPentasHaptics
import org.yasvara.pentas.ui.theme.PentasColorResolver
import org.yasvara.pentas.ui.theme.sansTypography

/** A ComposeView ready for an overlay window, reactively themed via [PentasColorResolver]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun overlayView(
    context: Context,
    settings: AppSettings? = null,
    content: @Composable () -> Unit,
): ComposeView {
    val owner = OverlayOwner()
    return ComposeView(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        setContent {
            val resolved = settings ?: remember(context) { AppSettings(context.applicationContext) }
            val haptics = rememberPentasHaptics()
            val scheme = PentasColorResolver.resolveFromSettings(
                context = context,
                settings = resolved,
                darkTheme = true,
                forOverlay = true,
            )
            CompositionLocalProvider(
                LocalOnBackPressedDispatcherOwner provides owner,
                LocalPentasHaptics provides haptics,
                LocalHapticFeedback provides haptics,
            ) {
                MaterialExpressiveTheme(
                    colorScheme = scheme,
                    motionScheme = MotionScheme.expressive(),
                    typography = sansTypography(),
                    content = content,
                )
            }
        }
    }
}

/** Overlay window params: not focusable, laid out over cutouts, minimal post-processing. */
fun overlayParams(
    width: Int = WindowManager.LayoutParams.WRAP_CONTENT,
    height: Int = WindowManager.LayoutParams.WRAP_CONTENT,
    touchable: Boolean = true,
    gravity: Int = Gravity.TOP or Gravity.START,
    blurBehindRadius: Int = 0,
) = WindowManager.LayoutParams(
    width, height,
    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or
        (if (blurBehindRadius > 0) WindowManager.LayoutParams.FLAG_BLUR_BEHIND else 0),
    PixelFormat.TRANSLUCENT,
).apply {
    this.gravity = gravity
    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    preferMinimalPostProcessing = true
    if (blurBehindRadius > 0) {
        this.blurBehindRadius = blurBehindRadius
    }
}
