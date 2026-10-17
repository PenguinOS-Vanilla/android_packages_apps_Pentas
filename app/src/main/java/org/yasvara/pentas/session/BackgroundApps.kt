/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.session

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserHandle
import android.provider.Settings

/** The one place Pentas stops background apps, for the launch cleanup and the theme panels. */
object BackgroundApps {
    /**
     * Asks every background app but [keep], Pentas, the launcher and the keyboard to stop.
     * [cachedOnly] limits it to cached processes; otherwise anything below foreground goes.
     * killBackgroundProcesses reaches down to SERVICE_ADJ, which includes the launcher; killing
     * it or the keyboard only buys a cold start when the game is left or a text field opens.
     */
    fun kill(context: Context, keep: String?, cachedOnly: Boolean) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val floor = if (cachedOnly) {
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED - 1
        } else {
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
        val spared = setOfNotNull(keep, context.packageName, "android", homePackage(context), imePackage(context))
        runCatching { am.runningAppProcesses }.getOrNull().orEmpty()
            .filter { it.importance > floor }
            .flatMap { it.pkgList.asList() }
            .distinct()
            .filter { it !in spared }
            .forEach { runCatching { am.killBackgroundProcesses(it) } }
    }

    private fun homePackage(context: Context): String? = runCatching {
        context.packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }.getOrNull()

    private fun imePackage(context: Context): String? =
        Settings.Secure.getStringForUser(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, UserHandle.USER_CURRENT)
            ?.let(ComponentName::unflattenFromString)?.packageName
}
