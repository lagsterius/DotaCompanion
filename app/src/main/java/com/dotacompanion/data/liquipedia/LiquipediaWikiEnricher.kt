package com.dotacompanion.data.liquipedia

import android.net.Uri
import com.dotacompanion.domain.model.BracketLane
import com.dotacompanion.domain.model.BracketMatch
import com.dotacompanion.domain.model.BracketRound
import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.StandingRow
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentDetails
import com.dotacompanion.domain.model.TournamentStatus
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Free Liquipedia MediaWiki enrichment (no LPDB API key).
 * Uses search + page wikitext to fill prize pool, dates, organizer, format, teams and schedule.
 */
@Singleton
class LiquipediaWikiEnricher @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) {
    private val cache = ConcurrentHashMap<String, TournamentDetails>()

    suspend fun enrich(details: TournamentDetails): TournamentDetails = withContext(Dispatchers.IO) {
        val cacheKey = details.tournament.id
        cache[cacheKey]?.let { cached ->
            return@withContext merge(details, cached)
        }
        val wiki = runCatching { fetchWikiOverlay(details.tournament) }.getOrNull()
            ?: return@withContext details
        cache[cacheKey] = wiki
        merge(details, wiki)
    }

    /** Load tournament details directly from a Liquipedia page title (no OpenDota). */
    suspend fun detailsForPage(
        pageTitle: String,
        seed: Tournament? = null,
    ): TournamentDetails = withContext(Dispatchers.IO) {
        val title = normalizePageTitle(pageTitle)
        cache[title]?.takeIf { isUseful(it) }?.let { return@withContext it }
        val stub = (seed ?: Tournament(
            id = title,
            name = title.replace('/', ' ').replace('_', ' '),
            status = TournamentStatus.UNKNOWN,
            liquipediaUrl = "https://liquipedia.net/dota2/${title.replace(' ', '_')}",
            source = DataSource.LIQUIPEDIA,
        )).copy(
            id = title,
            liquipediaUrl = seed?.liquipediaUrl
                ?: "https://liquipedia.net/dota2/${title.replace(' ', '_')}",
            source = DataSource.LIQUIPEDIA,
        )
        val wiki = fetchWikiOverlay(stub, knownPageTitle = title)
        if (isUseful(wiki)) {
            cache[title] = wiki
        } else {
            cache.remove(title)
        }
        wiki
    }

    private fun isUseful(d: TournamentDetails): Boolean {
        val t = d.tournament
        return d.teams.isNotEmpty() ||
            d.matches.isNotEmpty() ||
            d.standings.isNotEmpty() ||
            d.bracket.isNotEmpty() ||
            !t.prizePool.isNullOrBlank() ||
            !t.startDate.isNullOrBlank() ||
            !t.tier.isNullOrBlank() ||
            !t.format.isNullOrBlank()
    }

    private fun normalizePageTitle(raw: String): String =
        raw.trim()
            .replace("%2F", "/", ignoreCase = true)
            .replace("._.", "/")
            .replace("::", "/")
            .replace('+', ' ')
            .replace(Regex("""\s+"""), " ")
            .ifBlank { raw.trim() }

    private fun fetchWikiOverlay(
        tournament: Tournament,
        knownPageTitle: String? = null,
    ): TournamentDetails {
        var pageTitle = knownPageTitle
            ?: findPageTitle(tournament)
            ?: tournament.liquipediaUrl
                ?.substringAfter("/dota2/")
                ?.substringBefore('?')
                ?.let { Uri.decode(it) }
            ?: error("no wiki page")
        var wikitext = parseWikitextWithFallback(pageTitle)
        if (wikitext.isBlank()) {
            // Listing titles can differ from canonical LP page (e.g. Season_26 → /26).
            val searched = search(tournament.name.replace('_', ' '))
                .firstOrNull { title ->
                    !title.contains("/Qualifier", ignoreCase = true) &&
                        !title.contains("Disambiguation", ignoreCase = true)
                }
            if (!searched.isNullOrBlank()) {
                pageTitle = searched
                wikitext = parseWikitextWithFallback(searched)
            }
        }
        if (wikitext.isBlank()) {
            // Still open the screen with metadata we already know (from the list card).
            return TournamentDetails(tournament = tournament.copy(source = DataSource.LIQUIPEDIA))
        }
        val info = parseInfobox(wikitext, "Infobox league")
            .ifEmpty { parseInfobox(wikitext, "Infobox Tournament") }

        val prize = info["prizepoolusd"]?.let { "$$it" }
            ?: info["prizepool"]
        val tier = info["liquipediatier"]?.let { "Tier $it" } ?: info["liquipediatiertype"]
        val status = deriveStatus(info["sdate"], info["edate"], tournament.status)
        val enrichedTournament = tournament.copy(
            name = info["name"]?.takeIf { it.isNotBlank() } ?: tournament.name,
            status = status,
            tier = tier ?: tournament.tier,
            startDate = info["sdate"] ?: tournament.startDate,
            endDate = info["edate"] ?: tournament.endDate,
            prizePool = prize ?: tournament.prizePool,
            organizer = cleanWikiLinks(info["organizer"]) ?: tournament.organizer,
            location = info["country"] ?: info["location"] ?: tournament.location,
            format = cleanWikiLinks(info["format"])?.replace("<br>", " · ")
                ?: tournament.format,
            series = info["series"] ?: tournament.series,
            liquipediaUrl = "https://liquipedia.net/dota2/${pageTitle.replace(' ', '_')}",
            source = DataSource.LIQUIPEDIA,
        )

        val teams = runCatching { parseParticipants(wikitext) }.getOrDefault(emptyList())
        val scheduled = runCatching { parseMatches(wikitext) }.getOrDefault(emptyList())
        val bracket = runCatching {
            parseBracketRounds(wikitext).ifEmpty {
                com.dotacompanion.data.opendota.BracketBuilder.fromMatchSummaries(scheduled)
            }
        }.getOrDefault(emptyList())
        val standings = runCatching { buildStandingsFromMatches(scheduled) }.getOrDefault(emptyList())

        return TournamentDetails(
            tournament = enrichedTournament,
            teams = teams,
            matches = scheduled,
            standings = standings,
            bracket = bracket,
            bracketNote = info["type"],
        )
    }

    private fun merge(base: TournamentDetails, wiki: TournamentDetails): TournamentDetails {
        val t = base.tournament
        val w = wiki.tournament
        val mergedTournament = t.copy(
            name = w.name.takeIf { it.isNotBlank() && it != t.name } ?: t.name,
            status = if (w.status != TournamentStatus.UNKNOWN) w.status else t.status,
            tier = w.tier ?: t.tier,
            startDate = w.startDate ?: t.startDate,
            endDate = w.endDate ?: t.endDate,
            prizePool = w.prizePool ?: t.prizePool,
            organizer = w.organizer ?: t.organizer,
            location = w.location ?: t.location,
            format = w.format ?: t.format,
            series = w.series ?: t.series,
            liquipediaUrl = w.liquipediaUrl ?: t.liquipediaUrl,
            source = if (w.prizePool != null || w.organizer != null || w.format != null) {
                DataSource.LIQUIPEDIA
            } else {
                t.source
            },
        )
        val teams = when {
            wiki.teams.isNotEmpty() && (base.teams.isEmpty() || base.teams.all { it.logoUrl == null && it.id == 0L }) ->
                wiki.teams
            wiki.teams.isNotEmpty() && base.teams.isEmpty() -> wiki.teams
            else -> base.teams.ifEmpty { wiki.teams }
        }
        val matches = mergeMatches(base.matches, wiki.matches)
        val bracket = when {
            wiki.bracket.isNotEmpty() -> wiki.bracket
            base.bracket.isNotEmpty() -> base.bracket
            else -> com.dotacompanion.data.opendota.BracketBuilder.fromMatchSummaries(matches)
        }
        val standings = base.standings.ifEmpty { wiki.standings }
            .ifEmpty { buildStandingsFromMatches(matches) }
        return TournamentDetails(
            tournament = mergedTournament,
            teams = teams,
            matches = matches,
            standings = standings,
            bracket = bracket,
            bracketNote = wiki.bracketNote ?: base.bracketNote,
        )
    }

    private fun buildStandingsFromMatches(matches: List<MatchSummary>): List<StandingRow> {
        data class Rec(var wins: Int = 0, var losses: Int = 0)
        val past = matches.filter { it.lifecycle == MatchLifecycle.PAST }
        if (past.isEmpty()) return emptyList()
        val table = linkedMapOf<String, Rec>()
        past.forEach { m ->
            val a = m.radiantName ?: return@forEach
            val b = m.direName ?: return@forEach
            table.getOrPut(a) { Rec() }
            table.getOrPut(b) { Rec() }
            when (m.radiantWin) {
                true -> {
                    table.getValue(a).wins++
                    table.getValue(b).losses++
                }
                false -> {
                    table.getValue(b).wins++
                    table.getValue(a).losses++
                }
                null -> Unit
            }
        }
        val rows = table.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Rec>> { it.value.wins }
                    .thenBy { it.value.losses },
            )
            .mapIndexed { index, (name, rec) ->
                StandingRow(
                    place = (index + 1).toString(),
                    teamName = name,
                    matchesPlayed = rec.wins + rec.losses,
                    wins = rec.wins,
                    losses = rec.losses,
                    points = (rec.wins * 3).toString(),
                )
            }
        val cut = (rows.size / 2).coerceAtLeast(1)
        return rows.mapIndexed { i, row -> row.copy(advancing = i < cut) }
    }

    private fun mergeMatches(base: List<MatchSummary>, wiki: List<MatchSummary>): List<MatchSummary> {
        val byKey = LinkedHashMap<String, MatchSummary>()
        fun key(m: MatchSummary): String {
            if (m.matchId > 0) return "id:${m.matchId}"
            val a = m.radiantName.orEmpty().lowercase(Locale.US)
            val b = m.direName.orEmpty().lowercase(Locale.US)
            return "pair:$a|$b|${m.startTime ?: 0}"
        }
        base.forEach { byKey[key(it)] = it }
        wiki.forEach { w ->
            val k = key(w)
            val existing = byKey[k]
            if (existing == null) {
                byKey[k] = w
            } else if (existing.lifecycle == MatchLifecycle.PAST && w.lifecycle == MatchLifecycle.UPCOMING) {
                // keep past result
            } else if (existing.radiantName.isNullOrBlank() || existing.direName.isNullOrBlank()) {
                byKey[k] = existing.copy(
                    radiantName = existing.radiantName ?: w.radiantName,
                    direName = existing.direName ?: w.direName,
                    startTime = existing.startTime ?: w.startTime,
                )
            }
        }
        return byKey.values.sortedWith(
            compareBy<MatchSummary> {
                when (it.lifecycle) {
                    MatchLifecycle.LIVE -> 0
                    MatchLifecycle.UPCOMING -> 1
                    MatchLifecycle.PAST -> 2
                }
            }.thenByDescending { it.startTime ?: 0L },
        )
    }

    private fun findPageTitle(tournament: Tournament): String? {
        val leagueId = tournament.id.toIntOrNull()
        if (leagueId != null) {
            val byId = search("leagueid=$leagueId").firstOrNull()
            if (byId != null) {
                val text = runCatching { parseWikitext(byId) }.getOrNull().orEmpty()
                val info = parseInfobox(text, "Infobox league")
                if (info["leagueid"]?.toIntOrNull() == leagueId || text.contains("leagueid=$leagueId")) {
                    return byId
                }
            }
        }
        val name = tournament.name
            .replace(Regex("""\s*\(.*?\)\s*"""), " ")
            .trim()
        if (name.isBlank()) return null
        return search(name).firstOrNull { title ->
            !title.contains("/Qualifier", ignoreCase = true) &&
                !title.contains("Disambiguation", ignoreCase = true)
        } ?: search(name).firstOrNull()
    }

    private fun search(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        val url = "https://liquipedia.net/dota2/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", query)
            .addQueryParameter("srlimit", "5")
            .addQueryParameter("format", "json")
            .build()
        val body = runCatching { get(url.toString()) }.getOrDefault("")
        if (body.isBlank()) return emptyList()
        val parsed = runCatching {
            json.decodeFromString(MwSearchResponse.serializer(), body)
        }.getOrNull() ?: return emptyList()
        return parsed.query?.search.orEmpty().mapNotNull { it.title }
    }

    private fun parseWikitextWithFallback(pageTitle: String): String {
        val candidates = linkedSetOf(
            pageTitle,
            pageTitle.replace(' ', '_'),
            pageTitle.replace('_', ' '),
        )
        for (candidate in candidates) {
            val text = parseWikitext(candidate)
            if (text.isNotBlank()) return text
        }
        return ""
    }

    private fun parseWikitext(pageTitle: String): String {
        val url = "https://liquipedia.net/dota2/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "parse")
            .addQueryParameter("page", pageTitle)
            .addQueryParameter("prop", "wikitext")
            .addQueryParameter("format", "json")
            .addQueryParameter("redirects", "1")
            .build()
        val body = get(url.toString())
        if (body.isBlank()) return ""
        val parsed = runCatching {
            json.decodeFromString(MwParseResponse.serializer(), body)
        }.getOrNull()
        return parsed?.parse?.wikitext?.text.orEmpty()
    }

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header(
                "User-Agent",
                "DotaCompanion/1.0 (personal; non-commercial; https://github.com/lagsterius/DotaCompanion)",
            )
            .header("Accept", "application/json")
            .header("Api-User-Agent", "DotaCompanion/1.0 (https://github.com/lagsterius/DotaCompanion)")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Liquipedia wiki HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            // MediaWiki returns HTTP 200 with {"error":...} for missing pages.
            if (body.contains("\"error\"") && !body.contains("\"parse\"")) return ""
            return body
        }
    }

    private fun parseInfobox(wikitext: String, boxName: String): Map<String, String> {
        val start = Regex("""\{\{\s*$boxName\b""", RegexOption.IGNORE_CASE)
            .find(wikitext)?.range?.first ?: return emptyMap()
        var depth = 0
        var i = start
        while (i < wikitext.length - 1) {
            when {
                wikitext[i] == '{' && wikitext[i + 1] == '{' -> {
                    depth++
                    i += 2
                }
                wikitext[i] == '}' && wikitext[i + 1] == '}' -> {
                    depth--
                    i += 2
                    if (depth == 0) {
                        val block = wikitext.substring(start, i)
                        return Regex("""\|\s*([a-zA-Z0-9_]+)\s*=\s*([^\n|]*)""")
                            .findAll(block)
                            .mapNotNull { m ->
                                val key = m.groupValues[1].lowercase(Locale.US)
                                val value = m.groupValues[2].trim()
                                if (value.isBlank()) null else key to value
                            }
                            .toMap()
                    }
                }
                else -> i++
            }
        }
        return emptyMap()
    }

    private fun parseParticipants(wikitext: String): List<TeamSummary> {
        val section = section(wikitext, "Participants") ?: wikitext
        return Regex("""\{\{\s*Opponent\|([^\n|{]+?)(?:\||}})""")
            .findAll(section)
            .mapNotNull { m ->
                val name = cleanWikiLinks(m.groupValues[1].trim())?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                TeamSummary(id = name.lowercase(Locale.US).hashCode().toLong() and 0x7fffffff, name = name)
            }
            .distinctBy { it.name.lowercase(Locale.US) }
            .toList()
    }

    private fun parseBracketRounds(wikitext: String): List<BracketRound> {
        val byRound = linkedMapOf<Int, MutableList<BracketMatch>>()
        val slotRegex = Regex(
            """\|\s*R(\d+)M(\d+)\s*=\s*(\{\{Match\b)""",
            RegexOption.IGNORE_CASE,
        )
        slotRegex.findAll(wikitext).forEach { m ->
            val round = m.groupValues[1].toIntOrNull() ?: return@forEach
            val start = m.groups[3]?.range?.first ?: return@forEach
            val block = extractBraceBlock(wikitext, start) ?: return@forEach
            val team1 = extractTeamOpponent(block, 1)
            val team2 = extractTeamOpponent(block, 2)
            if (team1.isNullOrBlank() && team2.isNullOrBlank()) return@forEach
            val score1 = Regex("""\|\s*opponent1score\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toIntOrNull()
            val score2 = Regex("""\|\s*opponent2score\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toIntOrNull()
            val winner = Regex("""\|\s*winner\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toIntOrNull()
            val matchId = Regex("""\|\s*matchid1\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toLongOrNull()
            byRound.getOrPut(round) { mutableListOf() } += BracketMatch(
                id = "R${round}M${m.groupValues[2]}",
                team1Name = team1,
                team2Name = team2,
                team1Score = score1,
                team2Score = score2,
                winner = winner,
                matchId = matchId,
            )
        }
        if (byRound.isEmpty()) return emptyList()
        val maxRound = byRound.keys.maxOrNull() ?: 1
        return byRound.toSortedMap().map { (round, matches) ->
            val fromEnd = maxRound - round
            val name = when (fromEnd) {
                0 -> if (maxRound >= 3) "Grand Final" else "Final"
                1 -> if (maxRound >= 4) "Upper Final" else "Semifinals"
                2 -> "Quarterfinals"
                else -> "Round $round"
            }
            val lane = when {
                name.contains("Grand", ignoreCase = true) -> BracketLane.GRAND_FINAL
                name.contains("Upper", ignoreCase = true) -> BracketLane.UPPER
                name.contains("Lower", ignoreCase = true) -> BracketLane.LOWER
                else -> BracketLane.MAIN
            }
            BracketRound(name = name, matches = matches, lane = lane)
        }
    }

    private fun extractBraceBlock(text: String, start: Int): String? {
        if (start < 0 || start >= text.length - 1) return null
        var depth = 0
        var i = start
        while (i < text.length - 1) {
            when {
                text[i] == '{' && text[i + 1] == '{' -> {
                    depth++
                    i += 2
                }
                text[i] == '}' && text[i + 1] == '}' -> {
                    depth--
                    i += 2
                    if (depth == 0) return text.substring(start, i)
                }
                else -> i++
            }
        }
        return null
    }

    private fun parseMatches(wikitext: String): List<MatchSummary> {
        val results = mutableListOf<MatchSummary>()
        var idx = 0
        while (true) {
            val start = wikitext.indexOf("{{Match", idx, ignoreCase = true)
            if (start < 0) break
            var depth = 0
            var i = start
            var end = -1
            while (i < wikitext.length - 1) {
                when {
                    wikitext[i] == '{' && wikitext[i + 1] == '{' -> {
                        depth++
                        i += 2
                    }
                    wikitext[i] == '}' && wikitext[i + 1] == '}' -> {
                        depth--
                        i += 2
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                    else -> i++
                }
            }
            if (end < 0) break
            val block = wikitext.substring(start, end)
            idx = end
            val team1 = extractTeamOpponent(block, 1)
            val team2 = extractTeamOpponent(block, 2)
            if (team1.isNullOrBlank() && team2.isNullOrBlank()) continue
            val dateRaw = Regex("""\|\s*date\s*=\s*([^\n|]+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.trim()
            val score1 = Regex("""\|\s*opponent1score\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toIntOrNull()
            val score2 = Regex("""\|\s*opponent2score\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toIntOrNull()
            val winner = Regex("""\|\s*winner\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)
            val matchId = Regex("""\|\s*matchid1\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val startTime = parseLooseDateToEpoch(dateRaw)
            val finished = score1 != null || score2 != null || winner != null
            val lifecycle = when {
                finished -> MatchLifecycle.PAST
                startTime != null && startTime > System.currentTimeMillis() / 1000 - 3 * 3600 ->
                    MatchLifecycle.UPCOMING
                else -> MatchLifecycle.UPCOMING
            }
            results += MatchSummary(
                matchId = matchId,
                radiantName = team1 ?: "TBD",
                direName = team2 ?: "TBD",
                radiantScore = score1,
                direScore = score2,
                radiantWin = when (winner) {
                    "1" -> true
                    "2" -> false
                    else -> null
                },
                startTime = startTime,
                lifecycle = lifecycle,
            )
        }
        return results
            .filter { it.radiantName != "TBD" || it.direName != "TBD" || it.matchId > 0 }
            .distinctBy { "${it.radiantName}|${it.direName}|${it.startTime}|${it.matchId}" }
    }

    private fun extractTeamOpponent(block: String, n: Int): String? {
        val nested = Regex(
            """\|\s*opponent$n\s*=\s*\{\{\s*TeamOpponent\|([^}|]+)""",
            RegexOption.IGNORE_CASE,
        ).find(block)?.groupValues?.get(1)?.trim()
        if (!nested.isNullOrBlank()) return cleanWikiLinks(nested)
        val plain = Regex("""\|\s*opponent$n\s*=\s*([^\n|{]+)""", RegexOption.IGNORE_CASE)
            .find(block)?.groupValues?.get(1)?.trim()
        return cleanWikiLinks(plain)?.takeIf { it.isNotBlank() && !it.startsWith("{{") }
    }

    private fun section(wikitext: String, title: String): String? {
        val start = Regex("""==+\s*$title\s*==+""", RegexOption.IGNORE_CASE)
            .find(wikitext)?.range?.last?.plus(1) ?: return null
        val next = Regex("""\n==+[^=].*?==+""").find(wikitext, start)?.range?.first ?: wikitext.length
        return wikitext.substring(start, next)
    }

    private fun cleanWikiLinks(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var s = raw
            .replace(Regex("""\[\[(?:[^|\]]*\|)?([^\]]+)]]"""), "$1")
            .replace(Regex("""\[https?://[^ ]+\s+([^\]]+)]"""), "$1")
            .replace(Regex("""\{\{[^}]+}}"""), "")
            .replace(Regex("""<[^>]+>"""), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return s.ifBlank { null }
    }

    private fun deriveStatus(sdate: String?, edate: String?, fallback: TournamentStatus): TournamentStatus {
        val start = parseLooseDateToEpoch(sdate)
        val end = parseLooseDateToEpoch(edate)?.plus(24 * 3600)
        val now = System.currentTimeMillis() / 1000
        return when {
            start != null && end != null && now in start..end -> TournamentStatus.RUNNING
            end != null && now > end -> TournamentStatus.PAST
            start != null && now < start -> TournamentStatus.UPCOMING
            else -> fallback
        }
    }

    private fun parseLooseDateToEpoch(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("""\{\{[^}]+}}"""), "")
            .replace(Regex("""-.*"""), "")
            .trim()
        val patterns = listOf(
            "yyyy-MM-dd",
            "MMMM d, yyyy",
            "MMM d, yyyy",
            "d MMMM yyyy",
        )
        for (p in patterns) {
            runCatching {
                val fmt = java.text.SimpleDateFormat(p, Locale.US)
                fmt.isLenient = true
                return fmt.parse(cleaned)?.time?.div(1000)
            }
        }
        // "December 9, 2026 - 12:00 CET" style
        val m = Regex(
            """([A-Za-z]+)\s+(\d{1,2}),\s+(\d{4})""",
        ).find(raw) ?: return null
        return runCatching {
            val fmt = java.text.SimpleDateFormat("MMMM d, yyyy", Locale.US)
            fmt.parse("${m.groupValues[1]} ${m.groupValues[2]}, ${m.groupValues[3]}")?.time?.div(1000)
        }.getOrNull()
    }
}

@Serializable
private data class MwSearchResponse(val query: MwSearchQuery? = null)

@Serializable
private data class MwSearchQuery(val search: List<MwSearchHit> = emptyList())

@Serializable
private data class MwSearchHit(val title: String? = null)

@Serializable
private data class MwParseResponse(val parse: MwParse? = null)

@Serializable
private data class MwParse(val wikitext: MwWikitext? = null)

@Serializable
private data class MwWikitext(
    @kotlinx.serialization.SerialName("*") val text: String? = null,
)
