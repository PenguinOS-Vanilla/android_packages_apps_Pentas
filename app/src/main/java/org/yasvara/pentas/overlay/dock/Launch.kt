/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.dock

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.UserHandle
import android.util.Log
import android.view.View
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import kotlin.math.roundToInt

/** Computes display-space screen bounds of a Compose node inside an overlay [view]. */
fun screenBoundsOf(view: View, coords: LayoutCoordinates): Rect? {
    if (!coords.isAttached) return null
    val loc = IntArray(2)
    view.getLocationOnScreen(loc)
    val b = coords.boundsInRoot()
    val l = loc[0] + b.left.roundToInt()
    val t = loc[1] + b.top.roundToInt()
    val r = loc[0] + b.right.roundToInt()
    val bot = loc[1] + b.bottom.roundToInt()
    return if (r > l && bot > t) Rect(l, t, r, bot) else null
}

private const val FREEFORM_PACKAGE = "com.libremobileos.freeform"
private const val ACTION_START_FREEFORM = "com.libremobileos.freeform.START_FREEFORM"

/** Whether LMOFreeform, which opens apps in floating windows on PenguinOS, is installed. */
fun freeformAvailable(context: Context): Boolean =
    runCatching { context.packageManager.getApplicationInfo(FREEFORM_PACKAGE, 0).enabled }.getOrDefault(false)

/**
 * Opens [pkg] as an LMOFreeform floating window; LMOFreeform owns size and position.
 * [sourceBounds] is accepted for parity with Yasvara's Layang launcher, which morphs the window
 * out of the tapped icon; LMOFreeform has no such transition, so it is unused here.
 */
@Suppress("UNUSED_PARAMETER")
fun openInWindow(context: Context, pkg: String, sourceBounds: Rect? = null) {
    val activity = runCatching {
        context.packageManager.getLaunchIntentForPackage(pkg)?.component?.className
    }.getOrNull()
    if (activity == null) {
        Log.w("Pentas", "No launcher activity for $pkg")
        return
    }
    runCatching {
        context.sendBroadcast(
            Intent(ACTION_START_FREEFORM).setPackage(FREEFORM_PACKAGE)
                .putExtra("packageName", pkg)
                .putExtra("activityName", activity)
                .putExtra("userId", UserHandle.myUserId()),
        )
    }.onFailure { Log.w("Pentas", "Freeform launch of $pkg failed", it) }
}
