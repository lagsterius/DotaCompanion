package com.dotacompanion.ui.navigation

import android.net.Uri
import android.util.Base64
import java.nio.charset.StandardCharsets

/**
 * Liquipedia page ids often contain '/' (e.g. DreamLeague/Season_26).
 * Nav routes cannot carry raw '/', and Uri.encode leaves %2F undecoded — use Base64.
 */
object TournamentNavId {
    fun encode(id: String): String =
        Base64.encodeToString(
            id.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP,
        )

    fun decode(raw: String): String {
        runCatching {
            val bytes = Base64.decode(raw, Base64.URL_SAFE or Base64.NO_WRAP)
            val text = String(bytes, StandardCharsets.UTF_8)
            if (text.isNotBlank() && text.none { it == '\u0000' }) return text
        }
        return Uri.decode(raw)
            .replace("%2F", "/", ignoreCase = true)
            .replace('+', ' ')
            .trim()
    }
}
