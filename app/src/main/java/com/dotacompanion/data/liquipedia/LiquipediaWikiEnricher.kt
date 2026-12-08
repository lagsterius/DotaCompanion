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
        cache[title]?.takeIf { isRich(it) }?.let { return@withContext it }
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
        if (isRich(wiki)) {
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
            !t.description.isNullOrBlank() ||
            !t.prizePool.isNullOrBlank() ||
            !t.startDate.isNullOrBlank() ||
            !t.tier.isNullOrBlank() ||
            !t.format.isNullOrBlank()
    }

    /** Prefer caching only when we have schedule/roster content, not meta alone. */
    fun isRich(d: TournamentDetails): Boolean =
        d.teams.isNotEmpty() ||
            d.matches.isNotEmpty() ||
            d.standings.isNotEmpty() ||
            d.bracket.isNotEmpty()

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
            val searched = pickSearchTitle(
                query = tournament.name.replace('_', ' '),
                preferred = pageTitle,
            )
            if (!searched.isNullOrBlank()) {
                pageTitle = searched
                wikitext = parseWikitextWithFallback(searched)
            }
        }
        val info = if (wikitext.isNotBlank()) {
            parseInfobox(wikitext, "Infobox league")
                .ifEmpty { parseInfobox(wikitext, "Infobox Tournament") }
        } else {
            emptyMap()
        }

        val prize = info["prizepoolusd"]?.let { "$$it" }
            ?: info["prizepool"]?.takeIf { it.isNotBlank() && it != "0" }
            ?: (if (wikitext.isNotBlank()) extractPrizeFromSection(wikitext) else null)
        val tier = info["liquipediatier"]?.let { "Tier $it" } ?: info["liquipediatiertype"]
        val status = deriveStatus(info["sdate"], info["edate"], tournament.status)
        val description = (if (wikitext.isNotBlank()) extractEventDescription(wikitext) else null)
            ?: tournament.description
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
            description = description,
            liquipediaUrl = "https://liquipedia.net/dota2/${pageTitle.replace(' ', '_')}",
            source = DataSource.LIQUIPEDIA,
        )

        var teams = if (wikitext.isNotBlank()) {
            runCatching { parseParticipants(wikitext) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        var scheduled = if (wikitext.isNotBlank()) {
            runCatching { parseMatches(wikitext) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        var bracket = if (wikitext.isNotBlank()) {
            runCatching { parseBracketRounds(wikitext) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        // Modern LP pages leave {{Match}} empty in wikitext; results live in rendered HTML / subpages.
        // Also used when wikitext fetch fails but the page title is known.
        if (scheduled.isEmpty() || bracket.isEmpty() || teams.isEmpty()) {
            val htmlPages = linkedSetOf(pageTitle).apply {
                if (wikitext.isNotBlank()) {
                    addAll(findContentSubpages(pageTitle).take(4))
                }
            }
            htmlPages.forEach { sub ->
                val html = runCatching { parseHtml(sub) }.getOrDefault("")
                if (html.isBlank()) return@forEach
                if (teams.isEmpty()) {
                    teams = parseParticipantsFromHtml(html).ifEmpty { teams }
                }
                val fromHtml = parseMatchesFromHtml(html)
                if (fromHtml.isNotEmpty()) {
                    scheduled = (scheduled + fromHtml)
                        .distinctBy { "${it.radiantName}|${it.direName}|${it.startTime}|${it.radiantScore}|${it.direScore}" }
                }
                if (bracket.isEmpty()) {
                    bracket = parseBracketRoundsFromHtml(html)
                }
            }
        }

        if (bracket.isEmpty()) {
            bracket = com.dotacompanion.data.opendota.BracketBuilder.fromMatchSummaries(scheduled)
        }
        val standings = runCatching { buildStandingsFromMatches(scheduled) }.getOrDefault(emptyList())
            .ifEmpty {
                if (wikitext.isNotBlank()) parsePrizePoolStandings(wikitext) else emptyList()
            }

        // Still open with list-card meta when Liquipedia returns nothing usable.
        return TournamentDetails(
            tournament = enrichedTournament,
            teams = teams.ifEmpty {
                scheduled.flatMap { listOfNotNull(it.radiantName, it.direName) }
                    .distinct()
                    .map { name ->
                        TeamSummary(
                            id = name.lowercase(Locale.US).hashCode().toLong() and 0x7fffffff,
                            name = name,
                        )
                    }
            },
            matches = scheduled.sortedWith(
                compareBy<MatchSummary> {
                    when (it.lifecycle) {
                        MatchLifecycle.LIVE -> 0
                        MatchLifecycle.UPCOMING -> 1
                        MatchLifecycle.PAST -> 2
                    }
                }.thenByDescending { it.startTime ?: 0L },
            ),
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
            description = w.description ?: t.description,
            liquipediaUrl = w.liquipediaUrl ?: t.liquipediaUrl,
            source = if (w.prizePool != null || w.organizer != null || w.format != null ||
                w.description != null
            ) {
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
        return pickSearchTitle(name, preferred = tournament.liquipediaUrl?.substringAfter("/dota2/"))
            ?: search(name).firstOrNull { it.lowercase(Locale.US) != "main page" }
    }

    private fun search(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        val url = "https://liquipedia.net/dota2/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", query)
            .addQueryParameter("srlimit", "8")
            .addQueryParameter("format", "json")
            .build()
        val body = runCatching { get(url.toString()) }.getOrDefault("")
        if (body.isBlank()) return emptyList()
        val parsed = runCatching {
            json.decodeFromString(MwSearchResponse.serializer(), body)
        }.getOrNull() ?: return emptyList()
        return parsed.query?.search.orEmpty().mapNotNull { it.title }
    }

    /** MediaWiki search often ranks Main Page first for live tournament queries. */
    private fun pickSearchTitle(query: String, preferred: String?): String? {
        val results = search(query).filter { title ->
            val lower = title.lowercase(Locale.US)
            lower != "main page" &&
                !lower.contains("disambiguation") &&
                !lower.contains("/qualifier")
        }
        if (results.isEmpty()) return null
        val prefNorm = preferred?.replace(' ', '_')?.lowercase(Locale.US)
        results.firstOrNull { it.replace(' ', '_').lowercase(Locale.US) == prefNorm }?.let { return it }
        val tokens = query.lowercase(Locale.US)
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 3 }
            .take(4)
        if (tokens.isNotEmpty()) {
            results.firstOrNull { title ->
                val t = title.lowercase(Locale.US)
                tokens.count { token -> t.contains(token) } >= (tokens.size / 2).coerceAtLeast(1)
            }?.let { return it }
        }
        return results.firstOrNull()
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
        var lastError: Exception? = null
        repeat(3) { attempt ->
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
            try {
                client.newCall(request).execute().use { response ->
                    if (response.code == 429 || response.code == 503) {
                        lastError = IllegalStateException("Liquipedia wiki HTTP ${response.code}")
                        Thread.sleep(400L * (attempt + 1))
                        return@use
                    }
                    if (!response.isSuccessful) error("Liquipedia wiki HTTP ${response.code}")
                    val body = response.body?.string().orEmpty()
                    // MediaWiki returns HTTP 200 with {"error":...} for missing pages.
                    if (body.contains("\"error\"") && !body.contains("\"parse\"")) return ""
                    return body
                }
            } catch (e: Exception) {
                lastError = e
                if (attempt < 2) Thread.sleep(350L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("Liquipedia wiki request failed")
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
        // Modern LP: {{Opponent|PARIVISION\n|players=...}} — name ends at newline or |
        return Regex("""\{\{\s*Opponent\|([^\n|{]+)""", RegexOption.IGNORE_CASE)
            .findAll(section)
            .mapNotNull { m ->
                val name = cleanWikiLinks(m.groupValues[1].trim())?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                if (name.equals("TBD", true) || name.startsWith("{{")) return@mapNotNull null
                TeamSummary(id = name.lowercase(Locale.US).hashCode().toLong() and 0x7fffffff, name = name)
            }
            .distinctBy { it.name.lowercase(Locale.US) }
            .toList()
    }

    private fun extractEventDescription(wikitext: String): String? {
        val raw = section(wikitext, "Event")
            ?: section(wikitext, "Format")
            ?: section(wikitext, "Overview")
            ?: return null
        return cleanWikiLinks(
            raw.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("{{") && !it.startsWith("|") && !it.startsWith("!") }
                .take(4)
                .joinToString(" "),
        )?.take(600)?.takeIf { it.length > 24 }
    }

    private fun extractPrizeFromSection(wikitext: String): String? {
        val raw = section(wikitext, "Prize Pool") ?: return null
        Regex("""(?:USD|US\$|\$)\s*([0-9][0-9,]*(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
            .find(raw)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return "$$it" }
        Regex("""\|\s*prizepool\s*=\s*([^\n|]+)""", RegexOption.IGNORE_CASE)
            .find(raw)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "0" }
            ?.let { value ->
                return if (value.startsWith("$")) value else "$$value"
            }
        return null
    }

    private fun findContentSubpages(pageTitle: String): List<String> {
        val prefix = pageTitle.trim().trimEnd('/')
        val url = "https://liquipedia.net/dota2/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "prefixsearch")
            .addQueryParameter("pssearch", "$prefix/")
            .addQueryParameter("pslimit", "30")
            .addQueryParameter("format", "json")
            .build()
        val body = runCatching { get(url.toString()) }.getOrDefault("")
        if (body.isBlank()) return emptyList()
        val titles = runCatching {
            json.decodeFromString(MwPrefixSearchResponse.serializer(), body)
                .query?.prefixsearch.orEmpty().mapNotNull { it.title }
        }.getOrDefault(emptyList())
        return titles.filter { title ->
            val lower = title.lowercase(Locale.US)
            !lower.contains("qualifier") &&
                !lower.contains("statistics") &&
                !lower.contains("transfers") &&
                (
                    lower.contains("group") ||
                        lower.contains("playoff") ||
                        lower.contains("main event") ||
                        lower.contains("final") ||
                        lower.endsWith("/results")
                    )
        }.sortedBy { title ->
            when {
                title.contains("Playoff", true) || title.contains("Main Event", true) -> 0
                title.contains("Group Stage 2", true) -> 1
                title.contains("Group Stage 1", true) -> 2
                else -> 3
            }
        }
    }

    private fun parseHtml(pageTitle: String): String {
        val url = "https://liquipedia.net/dota2/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "parse")
            .addQueryParameter("page", pageTitle)
            .addQueryParameter("prop", "text")
            .addQueryParameter("format", "json")
            .addQueryParameter("redirects", "1")
            .build()
        val body = get(url.toString())
        if (body.isBlank()) return ""
        return runCatching {
            json.decodeFromString(MwHtmlParseResponse.serializer(), body).parse?.text?.html.orEmpty()
        }.getOrDefault("")
    }

    private fun parseParticipantsFromHtml(html: String): List<TeamSummary> =
        Regex("""class="[^"]*team-template-text[^"]*"[^>]*>([^<]+)""")
            .findAll(html)
            .mapNotNull { cleanWikiLinks(it.groupValues[1].trim()) }
            .filter { it.length in 2..40 && !it.equals("TBD", true) }
            .distinctBy { it.lowercase(Locale.US) }
            .take(32)
            .map { name ->
                TeamSummary(id = name.lowercase(Locale.US).hashCode().toLong() and 0x7fffffff, name = name)
            }
            .toList()

    private fun parseMatchesFromHtml(html: String): List<MatchSummary> {
        val results = mutableListOf<MatchSummary>()
        // Capture nearby matchlist title dates (e.g. "May 19-A") for upcoming timing.
        val titleHits = Regex(
            """brkts-matchlist-title[^>]*>.*?<b[^>]*>([^<]+)</b>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        ).findAll(html).map { it.range.first to it.groupValues[1].trim() }.toList()
        val marker = "brkts-matchlist-match"
        var from = 0
        while (true) {
            val start = html.indexOf(marker, from)
            if (start < 0) break
            val block = html.substring(start, (start + 2200).coerceAtMost(html.length))
            from = start + marker.length
            val opponents = Regex("""brkts-matchlist-opponent[^>]*aria-label="([^"]+)"""")
                .findAll(block)
                .map { it.groupValues[1].trim() }
                .filter { it.isNotBlank() && !it.equals("TBD", true) }
                .distinct()
                .toList()
            if (opponents.size < 2) continue
            val scores = Regex(
                """brkts-matchlist-score[^>]*>\s*<div class="brkts-matchlist-cell-content">(\d+)</div>""",
            ).findAll(block).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
            val team1 = opponents[0]
            val team2 = opponents[1]
            val score1 = scores.getOrNull(0)
            val score2 = scores.getOrNull(1)
            val finished = score1 != null && score2 != null && (score1 > 0 || score2 > 0)
            val lifecycle = if (finished) MatchLifecycle.PAST else MatchLifecycle.UPCOMING
            val nearestTitle = titleHits.lastOrNull { it.first < start }?.second
            val startTime = nearestTitle?.let { parseLooseMatchlistTitle(it) }
            results += MatchSummary(
                matchId = 0L,
                radiantName = team1,
                direName = team2,
                radiantScore = score1,
                direScore = score2,
                radiantWin = when {
                    !finished -> null
                    score1!! > score2!! -> true
                    score2 > score1 -> false
                    else -> null
                },
                startTime = startTime,
                lifecycle = lifecycle,
            )
        }
        return results
    }

    private fun parseLooseMatchlistTitle(title: String): Long? {
        // "May 19-A", "June 2", "2026-05-19"
        val cleaned = title.replace(Regex("""[-–].*$"""), "").trim()
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        return parseLooseDateToEpoch(cleaned)
            ?: parseLooseDateToEpoch("$cleaned, $year")
    }

    private fun parseBracketRoundsFromHtml(html: String): List<BracketRound> {
        // Reuse matchlist rows as a flat playoff board when classic R#M# wikitext is empty.
        val matches = parseMatchesFromHtml(html)
            .filter { it.lifecycle == MatchLifecycle.PAST || (it.radiantScore != null && it.direScore != null) }
            .takeLast(16)
        if (matches.size < 2) return emptyList()
        return com.dotacompanion.data.opendota.BracketBuilder.fromMatchSummaries(matches)
    }

    private fun parsePrizePoolStandings(wikitext: String): List<StandingRow> {
        val scope = section(wikitext, "Prize Pool") ?: wikitext.take(12_000)
        val rows = mutableListOf<StandingRow>()
        Regex(
            """\{\{\s*Slot[^|]*\|place=([^\n|]+)\|[^|]*\|[^|]*\|[^|]*\|participant=([^\n|]+)""",
            RegexOption.IGNORE_CASE,
        ).findAll(scope).forEach { m ->
            val place = m.groupValues[1].trim()
            val team = cleanWikiLinks(m.groupValues[2].trim()) ?: return@forEach
            rows += StandingRow(place = place, teamName = team)
        }
        if (rows.isNotEmpty()) return rows.distinctBy { it.teamName.lowercase(Locale.US) }
        Regex(
            """\|\s*place\s*=\s*([^\n|]+)\n\|\s*participant\s*=\s*([^\n|]+)""",
            RegexOption.IGNORE_CASE,
        ).findAll(scope).take(24).forEach { m ->
            val place = m.groupValues[1].trim()
            val team = cleanWikiLinks(m.groupValues[2].trim()) ?: return@forEach
            rows += StandingRow(place = place, teamName = team)
        }
        return rows.distinctBy { it.teamName.lowercase(Locale.US) }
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
            val start = findMatchTemplateStart(wikitext, idx) ?: break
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

    /** Skip {{Matchlist}} / {{Matchmaps}} / {{Matches}} — only real {{Match}} templates. */
    private fun findMatchTemplateStart(wikitext: String, from: Int): Int? {
        var idx = from
        while (true) {
            val start = wikitext.indexOf("{{Match", idx, ignoreCase = true)
            if (start < 0) return null
            val after = start + "{{Match".length
            if (after >= wikitext.length || !wikitext[after].isLetter()) return start
            idx = after
        }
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

@Serializable
private data class MwPrefixSearchResponse(val query: MwPrefixSearchQuery? = null)

@Serializable
private data class MwPrefixSearchQuery(val prefixsearch: List<MwPrefixHit> = emptyList())

@Serializable
private data class MwPrefixHit(val title: String? = null)
