package com.dotacompanion.data.pandascore

import com.dotacompanion.BuildConfig
import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import com.dotacompanion.data.opendota.BracketBuilder
import com.dotacompanion.data.opendota.LeagueMatchDto
import com.dotacompanion.data.opendota.OpenDotaReferenceCache
import com.dotacompanion.data.opendota.OpenDotaTournamentRepository
import com.dotacompanion.data.opendota.runCatchingApi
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
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.builtins.ListSerializer

@Singleton
class PandaScoreTournamentDataSource @Inject constructor(
    private val api: PandaScoreApi,
    private val cache: ApiCacheStore,
    private val referenceCache: OpenDotaReferenceCache,
) {
    fun isEnabled(): Boolean = BuildConfig.PANDASCORE_API_KEY.isNotBlank()

    suspend fun getTournaments(
        status: TournamentStatus,
        pastLookbackDays: Int = 30,
    ): Result<List<Tournament>> = runCatchingApi {
        val cacheKey = "tournaments:ps:v1:${status.name}:$pastLookbackDays"
        val ser = ListSerializer(Tournament.serializer())
        val ttl = if (status == TournamentStatus.PAST) CacheTtl.TOURNAMENTS_MS else CacheTtl.TOURNAMENTS_MS
        cache.getStaleOrFetch(cacheKey, ttl, ser) {
            val raw = when (status) {
                TournamentStatus.RUNNING -> api.getRunningSeries(perPage = 30)
                TournamentStatus.UPCOMING -> api.getUpcomingSeries(perPage = 30)
                TournamentStatus.PAST, TournamentStatus.UNKNOWN -> api.getPastSeries(perPage = 30)
            }
            val nowMs = System.currentTimeMillis()
            val lookbackMs = pastLookbackDays.coerceIn(7, 180) * 24L * 3600_000L
            raw
                .filter { serie ->
                    if (status != TournamentStatus.PAST) return@filter true
                    val endMs = parseIsoEpochSec(serie.endAt ?: serie.beginAt)?.times(1000L) ?: return@filter true
                    nowMs - endMs <= lookbackMs
                }
                .map { it.toDomain(status) }
        }
    }

    suspend fun getTournamentDetails(serieId: Long): Result<TournamentDetails> = runCatchingApi {
        coroutineScope {
            val serieDeferred = async { runCatching { api.getSerie(serieId) }.getOrNull() }
            val stagesDeferred = async { runCatching { api.getSerieTournaments(serieId) }.getOrDefault(emptyList()) }
            val matchesDeferred = async { runCatching { api.getSerieMatches(serieId) }.getOrDefault(emptyList()) }
            val odTeamsDeferred = async { runCatching { referenceCache.getProTeams() }.getOrDefault(emptyList()) }

            val serie = serieDeferred.await()
            val stages = stagesDeferred.await()
            val rawMatches = matchesDeferred.await()
            val odTeams = odTeamsDeferred.await()

            val odTeamIdByName = buildMap<String, Long> {
                odTeams.forEach { t ->
                    val tid = t.teamId?.takeIf { it > 0 } ?: return@forEach
                    t.name?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { putIfAbsent(it, tid) }
                    t.tag?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { putIfAbsent(it, tid) }
                }
            }

            fun resolveOdTeamId(team: PsTeamDto?): Long? {
                if (team == null) return null
                val byName = team.name?.trim()?.lowercase(Locale.US)?.let { odTeamIdByName[it] }
                if (byName != null) return byName
                return team.acronym?.trim()?.lowercase(Locale.US)?.let { odTeamIdByName[it] }
            }

            val groupStages = stages.filter { stage ->
                val n = stage.name.orEmpty().lowercase(Locale.US)
                stage.hasBracket == false || n.contains("group") || n.contains("swiss") || n.contains("round")
            }
            val playoffStages = stages.filter { stage ->
                val n = stage.name.orEmpty().lowercase(Locale.US)
                stage.hasBracket == true || n.contains("playoff") || n.contains("final") || n.contains("bracket")
            }

            // Fetch official standings from PandaScore for group stages
            val rawStandings = groupStages.take(4).map { st ->
                async { runCatching { api.getTournamentStandings(st.id) }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()

            val allTeams = (stages.flatMap { it.teams } + rawMatches.flatMap { m -> m.opponents.mapNotNull { it.opponent } })
                .distinctBy { it.id }
                .map { t ->
                    TeamSummary(
                        id = resolveOdTeamId(t) ?: 0L,
                        name = t.name?.trim().orEmpty().ifBlank { "Team ${t.id}" },
                        tag = t.acronym,
                        logoUrl = t.imageUrl,
                    )
                }

            val logoByPsId = stages.flatMap { it.teams }
                .plus(rawMatches.flatMap { m -> m.opponents.mapNotNull { it.opponent } })
                .mapNotNull { t -> t.imageUrl?.takeIf { it.startsWith("http") }?.let { t.id to it } }
                .toMap()

            val matchSummaries = rawMatches
                .filter { it.status != "canceled" }
                .map { m -> m.toMatchSummary(::resolveOdTeamId) }

            val live = matchSummaries.filter { it.lifecycle == MatchLifecycle.LIVE }
            val upcoming = matchSummaries
                .filter { it.lifecycle == MatchLifecycle.UPCOMING }
                .sortedBy { it.startTime ?: Long.MAX_VALUE }
            val past = matchSummaries
                .filter { it.lifecycle == MatchLifecycle.PAST }
                .sortedByDescending { it.startTime ?: 0L }

            val derivedStatus = when {
                live.isNotEmpty() -> TournamentStatus.RUNNING
                upcoming.isNotEmpty() && past.isNotEmpty() -> TournamentStatus.RUNNING
                upcoming.isNotEmpty() -> TournamentStatus.UPCOMING
                else -> TournamentStatus.PAST
            }

            // Build Playoff bracket strictly from playoff stage matches (including upcoming & TBD slots)
            val playoffStageIds = playoffStages.map { it.id }.toSet()
            val playoffMatches = rawMatches
                .filter { it.status != "canceled" && (playoffStageIds.isEmpty() || it.tournamentId in playoffStageIds) }

            val bracketRounds = if (playoffStageIds.isNotEmpty() || stages.size == 1) {
                buildPandaScoreBracket(playoffMatches, logoByPsId, ::resolveOdTeamId)
            } else {
                emptyList()
            }

            // Standings: prefer PandaScore official standings; fall back to group-stage match calculation
            val standings: List<StandingRow> = if (rawStandings.isNotEmpty()) {
                val baseRows = rawStandings
                    .sortedWith(compareBy<PsStandingDto> { it.rank ?: Int.MAX_VALUE }.thenByDescending { it.wins ?: 0 })
                    .mapIndexed { idx, st ->
                        val wins = st.wins ?: 0
                        val losses = st.losses ?: 0
                        val ties = st.ties ?: 0
                        val played = st.total ?: (wins + losses + ties)
                        val pts = if (ties > 0) wins * 2 + ties else wins
                        StandingRow(
                            place = (st.rank ?: (idx + 1)).toString(),
                            teamName = st.team?.name?.trim().orEmpty().ifBlank { "Team" },
                            teamId = resolveOdTeamId(st.team)?.toString(),
                            logoUrl = st.team?.imageUrl,
                            matchesPlayed = played,
                            wins = wins,
                            losses = losses,
                            points = pts.toString(),
                        )
                    }
                val isGroupDone = derivedStatus == TournamentStatus.PAST ||
                    (playoffStages.isNotEmpty() && playoffMatches.any { it.status == "finished" || it.status == "running" })
                OpenDotaTournamentRepository.assignStandingZones(
                    rows = baseRows,
                    isGroupFinished = isGroupDone,
                    gamesPerSeries = 1,
                )
            } else {
                emptyList()
            }

            val prizepool = stages.firstNotNullOfOrNull { it.prizepool?.takeIf { p -> p.isNotBlank() } }
                ?: serie?.tournaments?.firstNotNullOfOrNull { it.prizepool?.takeIf { p -> p.isNotBlank() } }
            val title = buildSerieTitle(serie?.league?.name, serie?.fullName ?: serie?.name)
                .ifBlank { "Tournament $serieId" }
            val tier = stages.firstNotNullOfOrNull { it.tier } ?: serie?.tier

            TournamentDetails(
                tournament = Tournament(
                    id = "$ID_PREFIX$serieId",
                    name = title,
                    status = derivedStatus,
                    tier = tier?.uppercase(Locale.US),
                    startDate = formatIsoDate(serie?.beginAt ?: stages.firstOrNull()?.beginAt),
                    endDate = formatIsoDate(serie?.endAt ?: stages.lastOrNull()?.endAt),
                    prizePool = prizepool,
                    imageUrl = serie?.league?.imageUrl,
                    source = DataSource.PANDASCORE,
                ),
                teams = allTeams,
                matches = live + upcoming + past.take(80),
                standings = standings,
                bracket = bracketRounds,
            )
        }
    }

    suspend fun getUpcomingMatches(): Result<List<MatchSummary>> = runCatchingApi {
        val cacheKey = "upcoming_matches:ps:v1"
        val ser = ListSerializer(MatchSummary.serializer())
        cache.getStaleOrFetch(cacheKey, CacheTtl.TOURNAMENT_DETAIL_MS, ser) {
            val odTeams = runCatching { referenceCache.getProTeams() }.getOrDefault(emptyList())
            val odTeamIdByName = buildMap<String, Long> {
                odTeams.forEach { t ->
                    val tid = t.teamId?.takeIf { it > 0 } ?: return@forEach
                    t.name?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { putIfAbsent(it, tid) }
                }
            }
            api.getUpcomingMatches(perPage = 40)
                .filter { it.status != "canceled" }
                .map { m ->
                    m.toMatchSummary { t ->
                        t?.name?.trim()?.lowercase(Locale.US)?.let { odTeamIdByName[it] }
                    }
                }
        }
    }

    private fun PsSerieDto.toDomain(status: TournamentStatus): Tournament {
        val title = buildSerieTitle(league?.name, fullName ?: name).ifBlank { "Tournament $id" }
        val prizepool = tournaments.firstNotNullOfOrNull { it.prizepool?.takeIf { p -> p.isNotBlank() } }
        val tierLabel = (tier ?: tournaments.firstNotNullOfOrNull { it.tier })?.uppercase(Locale.US)
        return Tournament(
            id = "$ID_PREFIX$id",
            name = title,
            status = status,
            tier = tierLabel,
            startDate = formatIsoDate(beginAt),
            endDate = formatIsoDate(endAt),
            prizePool = prizepool,
            imageUrl = league?.imageUrl,
            source = DataSource.PANDASCORE,
        )
    }

    private fun PsMatchDto.toMatchSummary(resolveOdTeamId: (PsTeamDto?) -> Long?): MatchSummary {
        val t1 = opponents.getOrNull(0)?.opponent
        val t2 = opponents.getOrNull(1)?.opponent
        val s1 = results.firstOrNull { it.teamId == t1?.id }?.score
        val s2 = results.firstOrNull { it.teamId == t2?.id }?.score
        val lifecycle = when (status) {
            "running" -> MatchLifecycle.LIVE
            "finished" -> MatchLifecycle.PAST
            else -> MatchLifecycle.UPCOMING
        }
        val rWin = when {
            winnerId != null && t1?.id != null -> winnerId == t1.id
            s1 != null && s2 != null && s1 != s2 -> s1 > s2
            else -> null
        }
        val eventName = buildSerieTitle(league?.name, serie?.fullName)
            .ifBlank { tournament?.name.orEmpty() }
            .ifBlank { null }
        return MatchSummary(
            matchId = 0L, // PandaScore match id is not an OpenDota match_id
            radiantName = t1?.name,
            direName = t2?.name,
            radiantTeamId = resolveOdTeamId(t1),
            direTeamId = resolveOdTeamId(t2),
            radiantLogoUrl = t1?.imageUrl,
            direLogoUrl = t2?.imageUrl,
            radiantScore = s1,
            direScore = s2,
            radiantWin = rWin,
            startTime = parseIsoEpochSec(beginAt ?: scheduledAt),
            leagueName = eventName,
            seriesId = id,
            seriesRadiantWins = if (lifecycle != MatchLifecycle.UPCOMING) s1 else null,
            seriesDireWins = if (lifecycle != MatchLifecycle.UPCOMING) s2 else null,
            lifecycle = lifecycle,
        )
    }

    private fun buildPandaScoreBracket(
        playoffMatches: List<PsMatchDto>,
        logoByPsId: Map<Long, String>,
        resolveOdTeamId: (PsTeamDto?) -> Long?,
    ): List<BracketRound> {
        if (playoffMatches.isEmpty()) return emptyList()

        data class ParsedSlot(
            val lane: BracketLane,
            val roundOrder: Int,
            val roundLabel: String,
            val match: BracketMatch,
        )

        val parsed = playoffMatches.mapNotNull { m ->
            val prefix = m.name?.substringBefore(':')?.trim().orEmpty()
            val lower = prefix.lowercase(Locale.US)
            val lane = when {
                lower.contains("grand final") || lower == "grand-final" -> BracketLane.GRAND_FINAL
                lower.contains("lower") || lower.contains("loser") || lower.startsWith("lb ") -> BracketLane.LOWER
                lower.contains("upper") || lower.contains("winner") || lower.startsWith("ub ") -> BracketLane.UPPER
                else -> null
            } ?: return@mapNotNull null

            val (order, label) = when (lane) {
                BracketLane.GRAND_FINAL -> 100 to "Grand Final"
                BracketLane.UPPER -> when {
                    lower.contains("round of 16") || lower.contains("round 1") -> 1 to "Round of 16"
                    lower.contains("quarter") -> 2 to "Quarterfinals"
                    lower.contains("semi") -> 3 to "Semifinals"
                    lower.contains("final") -> 4 to "Upper Final"
                    else -> 2 to prefix.replace(Regex("""\s+\d+$"""), "").ifBlank { "Upper Bracket" }
                }
                BracketLane.LOWER -> when {
                    lower.contains("final") && !lower.contains("semi") && !lower.contains("quarter") -> 9 to "Lower Final"
                    lower.contains("semi") -> 8 to "Lower Semifinal"
                    lower.contains("quarter") -> 7 to "Lower Round 3"
                    Regex("""round\s*(\d+)""").containsMatchIn(lower) -> {
                        val num = Regex("""round\s*(\d+)""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                        num to "Lower Round $num"
                    }
                    else -> 5 to prefix.replace(Regex("""\s+\d+$"""), "").ifBlank { "Lower Bracket" }
                }
                BracketLane.MAIN -> 0 to "Playoffs"
            }

            val t1 = m.opponents.getOrNull(0)?.opponent
            val t2 = m.opponents.getOrNull(1)?.opponent
            val s1 = m.results.firstOrNull { it.teamId == t1?.id }?.score
            val s2 = m.results.firstOrNull { it.teamId == t2?.id }?.score
            val winner = when {
                m.winnerId != null && t1?.id != null && m.winnerId == t1.id -> 1
                m.winnerId != null && t2?.id != null && m.winnerId == t2.id -> 2
                m.status == "finished" && s1 != null && s2 != null && s1 != s2 -> if (s1 > s2) 1 else 2
                else -> null
            }
            val bm = BracketMatch(
                id = "ps-${m.id}",
                team1Id = resolveOdTeamId(t1) ?: t1?.id,
                team2Id = resolveOdTeamId(t2) ?: t2?.id,
                team1Name = t1?.name,
                team2Name = t2?.name,
                team1LogoUrl = t1?.imageUrl ?: t1?.id?.let { logoByPsId[it] },
                team2LogoUrl = t2?.imageUrl ?: t2?.id?.let { logoByPsId[it] },
                team1Score = if (m.status == "not_started") null else s1,
                team2Score = if (m.status == "not_started") null else s2,
                winner = winner,
                matchId = 0L,
                startTime = parseIsoEpochSec(m.beginAt ?: m.scheduledAt),
            )
            ParsedSlot(lane = lane, roundOrder = order, roundLabel = label, match = bm)
        }

        // Use explicit PandaScore bracket structure whenever Upper/Lower/Grand Final labels are present.
        if (parsed.size >= playoffMatches.size / 2 && parsed.isNotEmpty()) {
            val laneOrder = mapOf(
                BracketLane.UPPER to 0,
                BracketLane.LOWER to 1,
                BracketLane.GRAND_FINAL to 2,
                BracketLane.MAIN to 3,
            )
            return parsed
                .groupBy { Triple(it.lane, it.roundOrder, it.roundLabel) }
                .entries
                .sortedWith(
                    compareBy<Map.Entry<Triple<BracketLane, Int, String>, List<ParsedSlot>>> {
                        laneOrder[it.key.first] ?: 9
                    }.thenBy { it.key.second },
                )
                .map { (key, slots) ->
                    BracketRound(
                        name = key.third,
                        matches = slots.sortedBy { it.match.startTime ?: Long.MAX_VALUE }.map { it.match },
                        lane = key.first,
                    )
                }
        }

        // Fallback to BracketBuilder when match names don't contain bracket labels.
        val bracketDtos = playoffMatches
            .filter { it.opponents.size >= 2 }
            .map { m ->
                val t1 = m.opponents.getOrNull(0)?.opponent
                val t2 = m.opponents.getOrNull(1)?.opponent
                val s1 = m.results.firstOrNull { it.teamId == t1?.id }?.score
                val s2 = m.results.firstOrNull { it.teamId == t2?.id }?.score
                val rWin = when {
                    m.winnerId != null && t1?.id != null -> m.winnerId == t1.id
                    s1 != null && s2 != null && s1 != s2 -> s1 > s2
                    else -> null
                }
                LeagueMatchDto(
                    matchId = m.id,
                    duration = 1800, // Keep upcoming/running playoff matches in bracket
                    startTime = parseIsoEpochSec(m.beginAt ?: m.scheduledAt),
                    radiantTeamId = t1?.id,
                    radiantName = t1?.name,
                    direTeamId = t2?.id,
                    direName = t2?.name,
                    radiantScore = s1,
                    direScore = s2,
                    radiantWin = rWin,
                    seriesId = m.id,
                )
            }
        return BracketBuilder.analyzeLeagueMatches(bracketDtos, logoByPsId).rounds
    }

    private fun buildSerieTitle(leagueName: String?, serieName: String?): String {
        val l = leagueName?.trim().orEmpty()
        val s = serieName?.trim().orEmpty()
        return when {
            l.isBlank() -> s
            s.isBlank() -> l
            s.contains(l, ignoreCase = true) -> s
            else -> "$l — $s"
        }
    }

    private fun parseIsoEpochSec(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return runCatching { Instant.parse(iso).epochSecond }.getOrNull()
    }

    private fun formatIsoDate(iso: String?): String? =
        iso?.takeIf { it.length >= 10 }?.substring(0, 10)

    companion object {
        const val ID_PREFIX = "ps:"

        fun parseSerieId(rawId: String): Long? =
            rawId.removePrefix(ID_PREFIX).takeIf { rawId.startsWith(ID_PREFIX) }?.toLongOrNull()
    }
}
