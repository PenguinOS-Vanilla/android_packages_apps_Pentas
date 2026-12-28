/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.dock

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.yasvara.pentas.data.model.AppRef
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HyperOS-style rail partition:
 * - [recent]: 1–2 most recently opened apps shown at the very top of the rail.
 * - [pinned]: user's pinned apps in custom order (excluding any already shown in [recent]).
 * - [overflow]: remaining recent apps filling free slots after [pinned].
 */
data class RailShortcuts(
    val recent: List<AppRef> = emptyList(),
    val pinned: List<AppRef> = emptyList(),
    val overflow: List<AppRef> = emptyList(),
)

/**
 * App shortcuts on the rail: supports both HyperOS-style recent-on-top rail loading ([loadRail])
 * and flat pinned-first loading ([load]) for other themes.
 */
@Singleton
class Shortcuts @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val pm = context.packageManager
    private val prefs = context.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)
    private val launchLock = Any()

    /** What [loadRail] loaded last, for [lastRail]. */
    @Volatile private var last: Last? = null
    private class Last(val mode: Int, val exclude: String?, val rail: RailShortcuts)

    private val _revision = MutableStateFlow(0L)

    /** Monotonic revision bumped on pin, unpin, or recorded floating-window launch. */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun key(mode: Int) = "pinned_$mode"

    fun pinned(mode: Int): List<String> =
        prefs.getString(key(mode), "").orEmpty().split(',').filter { it.isNotEmpty() }

    fun pin(mode: Int, pkg: String) {
        prefs.edit { putString(key(mode), (pinned(mode) - pkg + pkg).joinToString(",")) }
        _revision.value++
    }

    fun unpin(mode: Int, pkg: String) {
        prefs.edit { putString(key(mode), (pinned(mode) - pkg).joinToString(",")) }
        _revision.value++
    }

    /** Persists a drag-and-drop reordered shortcut list as the pinned order for [mode]. */
    fun setOrder(mode: Int, pkgs: List<String>) {
        prefs.edit { putString(key(mode), pkgs.distinct().joinToString(",")) }
    }

    /**
     * Reorders the visible subset of pinned apps while preserving any pinned packages
     * temporarily promoted to the top recent section or excluded as the active game.
     */
    fun reorderPinned(mode: Int, orderedVisible: List<String>) {
        val visibleSet = orderedVisible.toSet()
        val preserved = pinned(mode).filter { it !in visibleSet }
        prefs.edit { putString(key(mode), (preserved + orderedVisible).distinct().joinToString(",")) }
        last = last?.let { was ->
            val pinned = was.rail.pinned.sortedBy { orderedVisible.indexOf(it.packageName) }
            Last(was.mode, was.exclude, was.rail.copy(pinned = pinned))
        }
    }

    /**
     * Records a local floating-window launch timestamp in SharedPreferences so Layang launches
     * immediately surface at the top of the rail before UsageStatsManager updates.
     */
    fun recordLaunch(pkg: String) {
        if (pkg.isBlank() || pkg == context.packageName) return
        val now = System.currentTimeMillis()
        synchronized(launchLock) {
            val entries = readRecorded().toMutableMap()
            entries[pkg] = now
            val serialized = entries.entries
                .sortedByDescending { it.value }
                .take(MAX_RECORDED)
                .joinToString(",") { "${it.key}:${it.value}" }
            prefs.edit { putString(KEY_RECENT_LAUNCHED, serialized) }
        }
        _revision.value++
    }

    /**
     * The rail as it was last loaded, or empty for another game. The panel drops its content when it
     * closes, so each opening starts from this instead of racing [loadRail] against its animation.
     */
    fun lastRail(mode: Int, exclude: String?): RailShortcuts =
        last?.takeIf { it.mode == mode && it.exclude == exclude }?.rail ?: RailShortcuts()

    suspend fun load(mode: Int, exclude: String?, slots: Int): List<AppRef> = flat(loadRail(mode, exclude), mode, slots)

    /** [lastRail] for [load]. */
    fun last(mode: Int, exclude: String?, slots: Int): List<AppRef> = flat(lastRail(mode, exclude), mode, slots)

    /** Pinned apps in their order, then the rest by last use. */
    private fun flat(rail: RailShortcuts, mode: Int, slots: Int): List<AppRef> {
        val pins = pinned(mode)
        val (pinned, others) = (rail.recent + rail.pinned + rail.overflow).partition { it.packageName in pins }
        return (pinned.sortedBy { pins.indexOf(it.packageName) } + others).take(slots)
    }

    /**
     * Loads the HyperOS-style rail layout: up to [topRecent] most recently opened apps at the top
     * (merging local [recordLaunch] timestamps with [UsageStatsManager]), followed by the user's
     * pinned apps (deduped), then remaining recents up to [slots] total items.
     */
    suspend fun loadRail(
        mode: Int,
        exclude: String?,
        topRecent: Int = 2,
        slots: Int = 20,
    ): RailShortcuts = withContext(Dispatchers.IO) {
        val skip = setOfNotNull(exclude, context.packageName)
        val recents = recent().filter { it !in skip }
        val topPkgs = recents.take(topRecent.coerceAtLeast(0).coerceAtMost(slots))
        val topSet = topPkgs.toSet()

        val maxPinned = (slots - topPkgs.size).coerceAtLeast(0)
        val pinnedPkgs = pinned(mode).filter { it !in skip && it !in topSet }.take(maxPinned)
        val used = topSet + pinnedPkgs
        val remaining = (slots - topPkgs.size - pinnedPkgs.size).coerceAtLeast(0)
        val overflowPkgs = if (remaining == 0) emptyList() else recents.filter { it !in used }.take(remaining)

        RailShortcuts(
            recent = topPkgs.mapNotNull(::railRef),
            pinned = pinnedPkgs.mapNotNull(::railRef),
            overflow = overflowPkgs.mapNotNull(::railRef),
        ).also { last = Last(mode, exclude, it) }
    }

    /** Every launchable app, for the add picker. */
    suspend fun launchable(): List<AppRef> = withContext(Dispatchers.IO) {
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.distinct()
            .filter { it != context.packageName }
            .mapNotNull(::ref).sortedBy { it.label.lowercase() }
    }

    private fun readRecorded(): Map<String, Long> {
        val raw = prefs.getString(KEY_RECENT_LAUNCHED, "").orEmpty()
        if (raw.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (token in raw.split(',')) {
            val sep = token.lastIndexOf(':')
            if (sep <= 0) continue
            val pkg = token.substring(0, sep)
            val ts = token.substring(sep + 1).toLongOrNull() ?: continue
            if (pkg.isNotEmpty() && ts > 0L) out[pkg] = ts
        }
        return out
    }

    private fun recent(): List<String> {
        val merged = LinkedHashMap<String, Long>()
        val recorded = synchronized(launchLock) { readRecorded() }
        for ((pkg, ts) in recorded) {
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                merged[pkg] = ts
            }
        }
        val usm = context.getSystemService(UsageStatsManager::class.java)
        if (usm != null) {
            val now = System.currentTimeMillis()
            val stats = runCatching {
                usm.queryAndAggregateUsageStats(now - WINDOW_MS, now)
            }.getOrNull()
            if (stats != null) {
                for (stat in stats.values) {
                    val ts = stat.lastTimeUsed
                    if (ts <= 0L) continue
                    val prev = merged[stat.packageName]
                    if (prev != null) {
                        if (ts > prev) merged[stat.packageName] = ts
                    } else if (pm.getLaunchIntentForPackage(stat.packageName) != null) {
                        merged[stat.packageName] = ts
                    }
                }
            }
        }
        return merged.entries
            .sortedByDescending { it.value }
            .map { it.key }
    }

    private fun ref(pkg: String): AppRef? = runCatching {
        val info = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        AppRef(pkg, pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info))
    }.getOrNull()

    /** [ref] with its icon already drawn at rail size: drawing it while composing stalls the panel as it opens. */
    private fun railRef(pkg: String): AppRef? = ref(pkg)?.let { app ->
        app.copy(icon = runCatching { app.icon?.toBitmap(RAIL_ICON_PX, RAIL_ICON_PX)?.toDrawable(context.resources) }.getOrNull())
    }

    private companion object {
        const val WINDOW_MS = 14L * 24 * 60 * 60 * 1000
        const val KEY_RECENT_LAUNCHED = "recent_launched"
        const val MAX_RECORDED = 20

        /** The size the rails ask for, so toBitmap there hands this bitmap back as it is. */
        const val RAIL_ICON_PX = 96
    }
}
