package com.dotacompanion.ui.navigation

import android.net.Uri
import android.util.Base64
import java.nio.charset.StandardCharsets

/**
 * Liquipedia page ids often contain '/' (e.g. DreamLeague/Season_26).
 * Nav routes cannot carry raw '/'. We map '/' → '::' (not used in LP titles).
 * Also accepts legacy Base64 / Uri-encoded ids.
 */
object TournamentNavId {
    private const val SLASH = "::"

    fun encode(id: String): String =
        id.trim().replace("/", SLASH)

    fun decode(raw: String): String {
        val value = raw.trim()
        if (value.contains(SLASH)) {
            return value.replace(SLASH, "/")
        }
        // Legacy Base64 (URL_SAFE) from earlier builds.
        if (value.length >= 8 && !value.contains('/') && value.matches(Regex("^[A-Za-z0-9_\\-]+$"))) {
            runCatching {
                val bytes = Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP)
                val text = String(bytes, StandardCharsets.UTF_8)
                if (text.isNotBlank() && text.none { it == '\u0000' } &&
                    (text.contains('/') || text.contains('_') || text.length > 3)
                ) {
                    return text
                }
            }
        }
        return Uri.decode(value)
            .replace("%2F", "/", ignoreCase = true)
            .replace('+', ' ')
            .trim()
    }
}
