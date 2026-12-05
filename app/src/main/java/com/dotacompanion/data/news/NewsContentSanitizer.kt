package com.dotacompanion.data.news

import androidx.core.text.HtmlCompat

/**
 * Steam / RSS news often mix HTML entities, HTML tags and BBCode ([img], [url], …).
 * Normalize for readable list summaries and WebView body HTML.
 */
object NewsContentSanitizer {

    private val imgBb = Regex(
        """\[img(?:\s+[^\]]*)?]\s*(.*?)\s*\[/img]""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val urlBbNamed = Regex(
        """\[url=(.*?)]\s*(.*?)\s*\[/url]""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val urlBbPlain = Regex(
        """\[url]\s*(.*?)\s*\[/url]""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val youtubeBb = Regex(
        """\[previewyoutube=([^;\]]+)[^\]]*]\s*\[/previewyoutube]""",
        RegexOption.IGNORE_CASE,
    )
    private val leftoverBb = Regex(
        """\[/?[a-zA-Z*][^\]]*?]""",
        RegexOption.IGNORE_CASE,
    )
    private val htmlTag = Regex("""<[^>]+>""")
    private val numericEntity = Regex("""&#(\d+);""")
    private val hexEntity = Regex("""&#x([0-9a-fA-F]+);""", RegexOption.IGNORE_CASE)

    private val namedEntities = mapOf(
        "&nbsp;" to " ",
        "&ensp;" to " ",
        "&emsp;" to " ",
        "&thinsp;" to " ",
        "&amp;" to "&",
        "&quot;" to "\"",
        "&apos;" to "'",
        "&#39;" to "'",
        "&lt;" to "<",
        "&gt;" to ">",
        "&mdash;" to "—",
        "&ndash;" to "–",
        "&hellip;" to "…",
        "&rsquo;" to "’",
        "&lsquo;" to "‘",
        "&rdquo;" to "”",
        "&ldquo;" to "“",
        "&bull;" to "•",
        "&middot;" to "·",
        "&trade;" to "™",
        "&copy;" to "©",
        "&reg;" to "®",
        "&euro;" to "€",
        "&pound;" to "£",
        "&yen;" to "¥",
        "&sect;" to "§",
        "&para;" to "¶",
        "&deg;" to "°",
        "&plusmn;" to "±",
        "&times;" to "×",
        "&divide;" to "÷",
        "&frac12;" to "½",
        "&frac14;" to "¼",
        "&frac34;" to "¾",
        "&laquo;" to "«",
        "&raquo;" to "»",
        "&sbquo;" to "‚",
        "&bdquo;" to "„",
        "&lsaquo;" to "‹",
        "&rsaquo;" to "›",
        "&circ;" to "∼",
        "&asymp;" to "≈",
        "&ne;" to "≠",
        "&le;" to "≤",
        "&ge;" to "≥",
        "&mdash" to "—", // sometimes missing trailing ;
        "&nbsp" to " ",
    )

    fun toHtml(raw: String): String {
        if (raw.isBlank()) return raw
        var s = expandSteamPlaceholders(raw.trim())
        s = convertBbCodeToHtml(s)
        // Soft-break plain newlines when content is mostly BBCode-converted text.
        if (!s.contains(Regex("""<(?:p|br|div|li)\b""", RegexOption.IGNORE_CASE))) {
            s = s.replace("\r\n", "\n").replace("\n", "<br/>")
        }
        return s
    }

    fun toPlainText(raw: String): String {
        if (raw.isBlank()) return ""
        var s = expandSteamPlaceholders(raw.trim())
        // Soft-decode entities first so &nbsp; / &#160; don't stick in summaries.
        s = decodeEntities(s)
        // Drop leading image BBCode / HTML so summaries start with readable text.
        s = stripLeadingMedia(s)
        s = convertBbCodeToHtml(s)
        s = leftoverBb.replace(s, " ")
        s = HtmlCompat.fromHtml(s, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
        s = decodeEntities(s)
        s = s.replace('\u00A0', ' ')
            .replace(Regex("""[ \t\x0B\f\r]+"""), " ")
            .replace(Regex("""\n{2,}"""), "\n")
            .trim()
        return s
    }

    fun extractFirstImageUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val expanded = expandSteamPlaceholders(raw)
        imgBb.find(expanded)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?.let { return it }
        val htmlImg = Regex(
            """<img[^>]+src\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        ).find(expanded)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return htmlImg.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    private fun expandSteamPlaceholders(raw: String): String =
        raw
            .replace("{STEAM_CLAN_IMAGE}", "https://clan.akamai.steamstatic.com/images")
            .replace("{STEAM_CLAN_LOC_IMAGE}", "https://cdn.cloudflare.steamstatic.com/steamcommunity/public/images/clans")

    private fun convertBbCodeToHtml(input: String): String {
        var s = input
        s = imgBb.replace(s) { match ->
            val src = match.groupValues[1].trim()
            if (src.startsWith("http", ignoreCase = true)) {
                """<img src="$src" alt=""/>"""
            } else {
                ""
            }
        }
        s = youtubeBb.replace(s) { match ->
            val id = match.groupValues[1].trim()
            if (id.isNotBlank()) {
                """<p><a href="https://www.youtube.com/watch?v=$id">YouTube</a></p>"""
            } else {
                ""
            }
        }
        s = urlBbNamed.replace(s) { match ->
            val href = match.groupValues[1].trim().trim('"', '\'')
            val text = match.groupValues[2].trim().ifBlank { href }
            """<a href="$href">$text</a>"""
        }
        s = urlBbPlain.replace(s) { match ->
            val href = match.groupValues[1].trim()
            """<a href="$href">$href</a>"""
        }

        val paired = listOf(
            "b" to "b",
            "i" to "i",
            "u" to "u",
            "s" to "s",
            "strike" to "s",
            "h1" to "h1",
            "h2" to "h2",
            "h3" to "h3",
            "code" to "code",
            "spoiler" to "span",
            "quote" to "blockquote",
            "list" to "ul",
            "olist" to "ol",
        )
        for ((bb, html) in paired) {
            s = s.replace("[$bb]", "<$html>", ignoreCase = true)
            s = s.replace("[/$bb]", "</$html>", ignoreCase = true)
        }
        s = s.replace("[*]", "<li>", ignoreCase = true)
        s = leftoverBb.replace(s, "")
        return s
    }

    private fun stripLeadingMedia(raw: String): String {
        var s = raw.trimStart()
        // Repeated leading [img]...[/img] blocks / <img ...>
        repeat(8) {
            s = s.trimStart()
            val imgMatch = imgBb.find(s)
            val next = when {
                imgMatch != null && imgMatch.range.first == 0 ->
                    s.removeRange(0, imgMatch.range.last + 1)
                s.startsWith("<img", ignoreCase = true) ->
                    htmlTag.replaceFirst(s, "")
                else -> return s.trimStart()
            }.trimStart()
            if (next == s) return s
            s = next
        }
        return s.trimStart()
    }

    private fun decodeEntities(text: String): String {
        var s = text
        repeat(3) {
            s = numericEntity.replace(s) { m ->
                m.groupValues[1].toIntOrNull()
                    ?.takeIf { it in 1..0x10FFFF }
                    ?.let { code -> String(Character.toChars(code)) }
                    ?: m.value
            }
            s = hexEntity.replace(s) { m ->
                m.groupValues[1].toIntOrNull(16)
                    ?.takeIf { it in 1..0x10FFFF }
                    ?.let { code -> String(Character.toChars(code)) }
                    ?: m.value
            }
            for ((entity, replacement) in namedEntities) {
                s = s.replace(entity, replacement, ignoreCase = true)
            }
        }
        return s
    }
}

/** Keep call-sites short in the repository. */
internal fun String.stripHtml(): String = NewsContentSanitizer.toPlainText(this)

internal fun String.normalizeNewsHtml(): String = NewsContentSanitizer.toHtml(this)

internal fun String.extractFirstImageUrl(): String? = NewsContentSanitizer.extractFirstImageUrl(this)
