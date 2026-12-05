package com.dotacompanion.data.liquipedia

import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Tournament lists via free MediaWiki parse of {{TournamentsList}} (no LPDB API key).
 */
@Singleton
class LiquipediaWikiTournamentList @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) {
    suspend fun getTournaments(
        status: TournamentStatus,
        pastLookbackDays: Int = 30,
    ): Result<List<Tournament>> = withContext(Dispatchers.IO) {
        runCatching {
            val wikitext = templateFor(status, pastLookbackDays)
            val html = parseHtml(wikitext)
            val parsed = parseListingHtml(html, status)
            when (status) {
                TournamentStatus.PAST -> parsed.filter { withinLookback(it, pastLookbackDays) }
                else -> parsed
            }
        }
    }

    private fun templateFor(status: TournamentStatus, pastLookbackDays: Int): String =
        when (status) {
            TournamentStatus.RUNNING ->
                "{{TournamentsList|showTier=true|limit=40|" +
                    "additionalConditions=AND [[startdate::>{{#time: Y-m-d|now -365 day}}]] " +
                    "AND [[startdate::<{{#time: Y-m-d|now +1 day}}]] " +
                    "AND ([[enddate::>{{#time: Y-m-d|now -1 day}}]] OR [[enddate::1970-01-01]])|" +
                    "order=startdate desc|onlyTierTypeIfBoth=false}}"
            TournamentStatus.UPCOMING ->
                "{{TournamentsList|showTier=true|limit=40|" +
                    "startdate={{#time: Y-m-d|now +1 day}}|" +
                    "edate={{#time: Y-m-d|now +180 day}}|" +
                    "order=startdate asc|onlyTierTypeIfBoth=false}}"
            TournamentStatus.PAST ->
                // recent=1 = finished events; client filters by [pastLookbackDays]
                "{{TournamentsList|showTier=true|limit=80|recent=1|onlyTierTypeIfBoth=false}}"
            TournamentStatus.UNKNOWN ->
                "{{TournamentsList|showTier=true|limit=40|recent=1|onlyTierTypeIfBoth=false}}"
        }

    private fun parseHtml(wikitext: String): String {
        val url = "https://liquipedia.net/dota2/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "parse")
            .addQueryParameter("text", wikitext)
            .addQueryParameter("contentmodel", "wikitext")
            .addQueryParameter("prop", "text")
            .addQueryParameter("format", "json")
            .addQueryParameter("disablelimitreport", "1")
            .build()
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "DotaCompanion/1.0 (personal; non-commercial; https://github.com/lagsterius/DotaCompanion)",
            )
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Liquipedia wiki HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            return json.decodeFromString(MwHtmlParseResponse.serializer(), body)
                .parse?.text?.html.orEmpty()
        }
    }

    private fun parseListingHtml(html: String, status: TournamentStatus): List<Tournament> {
        if (html.isBlank()) return emptyList()
        val normalized = decodeHtmlEntities(html)
        val rowRegex = Regex(
            """<tr[^>]*class="[^"]*table2__row--body[^"]*"[^>]*>(.*?)</tr>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        return rowRegex.findAll(normalized).mapNotNull { rowMatch ->
            val row = rowMatch.groupValues[1]
            val tournamentCell = Regex(
                """class="[^"]*column__tournament[^"]*"[^>]*>.*?<a[^>]+href="/dota2/([^"]+)"[^>]*>(.*?)</a>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).find(row) ?: return@mapNotNull null
            val page = tournamentCell.groupValues[1]
                .replace("%27", "'")
                .replace("%28", "(")
                .replace("%29", ")")
            val name = stripTags(tournamentCell.groupValues[2]).ifBlank { page.replace('/', ' ') }
            if (name.isBlank()) return@mapNotNull null

            val tier = Regex(
                """title="Tier\s+(\d+)\s+Tournaments"|>(Tier\s+\d+)<""",
                RegexOption.IGNORE_CASE,
            ).find(row)?.let { m ->
                m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: m.groupValues.getOrNull(2)
            }

            val cells = Regex("""<td\b[^>]*>(.*?)</td>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .findAll(row)
                .map { stripTags(it.groupValues[1]) }
                .toList()
            // Typical: Tier | (icon) | Tournament | Date | Prize | Location | P# | ...
            val dateRaw = cells.getOrNull(3).orEmpty()
            val prize = cells.getOrNull(4)?.takeIf { it.startsWith("$") || it.contains("USD", true) }
            val location = cells.getOrNull(5)?.takeIf { it.isNotBlank() }
            val (start, end) = splitDateRange(dateRaw)

            Tournament(
                id = page,
                name = name,
                status = status,
                tier = tier?.replace(Regex("""(?i)tier\s*"""), "")?.let { "Tier $it" } ?: tier,
                startDate = start,
                endDate = end ?: start,
                prizePool = prize,
                location = location,
                liquipediaUrl = "https://liquipedia.net/dota2/$page",
                source = DataSource.LIQUIPEDIA,
            )
        }.distinctBy { it.id }.toList()
    }

    private fun decodeHtmlEntities(raw: String): String =
        raw
            .replace("&#95;", "_")
            .replace("&#160;", " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")

    private fun withinLookback(tournament: Tournament, lookbackDays: Int): Boolean {
        val end = parseListingDate(tournament.endDate)
            ?: parseListingDate(tournament.startDate)
            ?: return true
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(lookbackDays.toLong())
        return end >= cutoff
    }

    private fun splitDateRange(raw: String): Pair<String?, String?> {
        val cleaned = raw
            .replace('\u2013', '-')
            .replace('\u2014', '-')
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isBlank()) return null to null
        // "Nov 20-29, 2026" or "Oct 25 - Nov 16, 2026" or "Nov 14, 2026"
        val year = Regex("""(\d{4})\s*$""").find(cleaned)?.groupValues?.get(1) ?: return null to null
        val withoutYear = cleaned.replace(Regex("""\s*,?\s*\d{4}\s*$"""), "").trim()
        val parts = withoutYear.split(Regex("""\s*-\s*"""), limit = 2)
        return if (parts.size == 1) {
            normalizeDate(parts[0], year) to normalizeDate(parts[0], year)
        } else {
            val startYear = if (parts[0].contains(Regex("""\d{4}"""))) {
                Regex("""\d{4}""").find(parts[0])!!.value
            } else {
                year
            }
            normalizeDate(parts[0], startYear) to normalizeDate(parts[1], year)
        }
    }

    private fun normalizeDate(fragment: String, year: String): String? {
        val f = fragment.replace(Regex("""\d{4}"""), "").trim().trim(',')
        if (f.isBlank()) return null
        val patterns = listOf("MMM d", "MMMM d", "d MMM", "d MMMM")
        for (p in patterns) {
            runCatching {
                val parsed = SimpleDateFormat(p, Locale.US).apply { isLenient = true }.parse(f) ?: return@runCatching
                val cal = Calendar.getInstance().apply {
                    time = parsed
                    set(Calendar.YEAR, year.toInt())
                }
                return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            }
        }
        return null
    }

    private fun parseListingDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(raw)?.time
        }.getOrNull()
    }

    private fun stripTags(html: String): String =
        html
            .replace(Regex("""<[^>]+>"""), " ")
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}

@Serializable
private data class MwHtmlParseResponse(val parse: MwHtmlParse? = null)

@Serializable
private data class MwHtmlParse(val text: MwHtmlText? = null)

@Serializable
private data class MwHtmlText(
    @SerialName("*") val html: String? = null,
)
