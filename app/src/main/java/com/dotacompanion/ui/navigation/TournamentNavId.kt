package com.dotacompanion.ui.navigation

import android.net.Uri

/**
 * Liquipedia page ids often contain '/' (e.g. DreamLeague/Season_26).
 * Nav routes cannot carry raw '/'. Colon (`::`) is also unsafe: Navigation
 * treats `a::b` as nested-graph syntax and truncates the argument.
 *
 * Slash stand-in must stay a single path segment (no `/`, `:`, `?`, `#`).
 */
object TournamentNavId {
    private const val SLASH = "._."

    fun encode(id: String): String =
        Uri.encode(id.trim().replace("/", SLASH))

    fun decode(raw: String): String {
        val value = Uri.decode(raw.trim())
            .replace("%2F", "/", ignoreCase = true)
            .trim()
        return value
            .replace(SLASH, "/")
            .replace("::", "/") // legacy builds
    }
}
