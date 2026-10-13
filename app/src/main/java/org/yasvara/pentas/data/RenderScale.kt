/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import java.util.Locale

data class RenderResolutionState(
    val scale: Float = 1f,
    val available: Boolean = false,
    val unavailableReason: String? = null,
    /** Whether the change shows while the game runs (Yasvara's PentasService) or on its next start. */
    val live: Boolean = false,
    /** The largest scale offered: above 1 is supersampling, which only PentasService can do. */
    val max: Float = 1f,
)

/** Values persisted outside the slider can be stale or malformed; keep them safe for Compose and GameManager. */
internal fun normalizeRenderScale(value: String?, max: Float = 1f): Float =
    value?.toFloatOrNull()
        ?.takeIf { it.isFinite() }
        ?.coerceIn(MIN_RENDER_SCALE, max)
        ?: 1f

/** Settings values must keep a decimal point even when the display locale uses a comma. */
internal fun encodeRenderScale(value: Float, max: Float = 1f): String =
    "%.2f".format(Locale.ROOT, normalizeRenderScale(value.toString(), max))
        .trimEnd('0').trimEnd('.')
        .let { if ('.' in it) it else "$it.0" }

private const val MIN_RENDER_SCALE = 0.25f
