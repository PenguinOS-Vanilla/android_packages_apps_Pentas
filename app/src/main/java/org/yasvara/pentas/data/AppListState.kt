/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

/** What Pentas treats an app as. The sidebar session and bypass charging both follow it. */
enum class AppKind { NONE, GAME, VIDEO }

/** What the automatic detection sees in an app ([AppClassifier]). */
data class AppTraits(val pkg: String, val game: Boolean, val video: Boolean)

/**
 * Wire form of a list, `pkg=1;pkg=0`: `=1` (or a bare package) adds the app, `=0` takes out an
 * app the automatic detection picked.
 */
object AppListCodec {
    fun parse(raw: String?): Map<String, Boolean> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Boolean>()
        for (entry in raw.split(';')) {
            val eq = entry.indexOf('=')
            val pkg = (if (eq >= 0) entry.substring(0, eq) else entry).trim()
            if (pkg.isNotEmpty()) out[pkg] = eq < 0 || entry.substring(eq + 1).trim() != "0"
        }
        return out
    }

    fun format(entries: Map<String, Boolean>): String =
        entries.entries.joinToString(";") { (pkg, on) -> "$pkg=${if (on) 1 else 0}" }
}

/**
 * PenguinOS's game lists, which GameSpaceService (GameListManager) owns and the sidebar follows:
 * - `gamespace_game_list`, `pkg=mode;...`: every game, mode 1 (standard) or 2 (performance).
 *   GameListManager adds auto-detected installs as 2 and treats any listed package as a game.
 * - `gamespace_denied_list`, `pkg;...`: games the user took out, which auto-detection skips.
 *
 * A removal is therefore never written as `=0`: it leaves the game list and joins the denied
 * list. Entries GameListManager would reject are dropped, and nothing is written with spaces.
 */
data class GameSpaceLists(
    val games: Map<String, Int> = emptyMap(),
    val denied: Set<String> = emptySet(),
) {
    /** The lists as [AppListState.games] reads them: listed = true, taken out = false. */
    fun entries(): Map<String, Boolean> = LinkedHashMap<String, Boolean>().apply {
        denied.forEach { put(it, false) }
        games.keys.forEach { put(it, true) }
    }

    /**
     * Makes [pkg] a game ([game]) or not. A user-added game is standard; a listed one keeps its
     * mode. Taking out a listed or [detected] game denies it, so auto-detection leaves it out.
     */
    fun withGame(pkg: String, game: Boolean, detected: Boolean): GameSpaceLists = when {
        !GameSpaceCodec.valid(pkg) -> this
        game -> copy(games = games + (pkg to (games[pkg] ?: GameSpaceCodec.MODE_STANDARD)), denied = denied - pkg)
        pkg in games || detected -> copy(games = games - pkg, denied = denied + pkg)
        else -> this
    }

    /** Lists the detected games the user hasn't taken out, the way GameListManager adds them. */
    fun withDetected(pkgs: Collection<String>): GameSpaceLists {
        val fresh = pkgs.filter { GameSpaceCodec.valid(it) && it !in games && it !in denied }
        if (fresh.isEmpty()) return this
        return copy(games = games + fresh.associateWith { GameSpaceCodec.MODE_PERFORMANCE })
    }
}

/** Wire form of [GameSpaceLists], validated exactly as GameListManager parses it. */
object GameSpaceCodec {
    const val MODE_STANDARD = 1
    const val MODE_PERFORMANCE = 2
    private val PKG = Regex("[a-zA-Z0-9_.]+")
    private val MODE = Regex("\\d+")

    fun valid(pkg: String) = PKG.matches(pkg)

    fun parseGames(raw: String?): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        raw?.split(';')?.forEach { entry ->
            val parts = entry.split('=')
            if (parts.size == 2 && PKG.matches(parts[0]) && MODE.matches(parts[1])) {
                out[parts[0]] = parts[1].toIntOrNull() ?: MODE_STANDARD
            }
        }
        return out
    }

    /** Any listed package is a game to GameListManager, so a mode below 1 is written as 1. */
    fun formatGames(games: Map<String, Int>): String =
        games.entries.filter { valid(it.key) }.joinToString(";") { (pkg, mode) -> "$pkg=${mode.coerceAtLeast(MODE_STANDARD)}" }

    fun parseDenied(raw: String?): Set<String> =
        raw?.split(';')?.map { it.trim() }?.filterTo(LinkedHashSet()) { valid(it) } ?: emptySet()

    fun formatDenied(denied: Set<String>): String = denied.filter { valid(it) }.joinToString(";")
}

/** Both lists and the auto-detect switch, classified exactly as PentasService.classify does. */
data class AppListState(
    val games: Map<String, Boolean> = emptyMap(),
    val videos: Map<String, Boolean> = emptyMap(),
    val autoGames: Boolean = true,
) {
    fun kindOf(app: AppTraits): AppKind {
        when (games[app.pkg]) {
            true -> return AppKind.GAME
            false -> Unit
            null -> if (detects(app, AppKind.GAME)) return AppKind.GAME
        }
        return when (videos[app.pkg]) {
            true -> AppKind.VIDEO
            false -> AppKind.NONE
            null -> if (detects(app, AppKind.VIDEO)) AppKind.VIDEO else AppKind.NONE
        }
    }

    /** True when the automatic detection alone puts [app] in [kind]'s list. */
    fun detects(app: AppTraits, kind: AppKind): Boolean = when (kind) {
        AppKind.GAME -> autoGames && app.game
        AppKind.VIDEO -> app.video
        AppKind.NONE -> false
    }

    /** True when the user took [app] out of [kind]'s automatic picks. */
    fun removed(app: AppTraits, kind: AppKind): Boolean {
        val list = if (kind == AppKind.GAME) games else videos
        return list[app.pkg] == false && detects(app, kind)
    }

    /** The fewest entries that make [app] classify as [kind]. */
    fun with(app: AppTraits, kind: AppKind): AppListState {
        fun Map<String, Boolean>.want(on: Boolean, auto: Boolean) =
            toMutableMap().apply { if (on == auto) remove(app.pkg) else put(app.pkg, on) }
        val g = games.want(kind == AppKind.GAME, detects(app, AppKind.GAME))
        // A game classifies before the video list is read, so a game keeps its video entry.
        val v = if (kind == AppKind.GAME) videos
            else videos.want(kind == AppKind.VIDEO, detects(app, AppKind.VIDEO))
        return copy(games = g, videos = v)
    }
}
