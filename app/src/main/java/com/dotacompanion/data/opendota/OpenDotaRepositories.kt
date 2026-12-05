package com.dotacompanion.data.opendota

import com.dotacompanion.data.liquipedia.LiquipediaWikiEnricher
import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.PlayerDetails
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.StandingRow
import com.dotacompanion.domain.model.TeamDetails
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentDetails
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.domain.repository.TournamentRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

@Singleton
class OpenDotaTournamentRepository @Inject constructor(
    private val api: OpenDotaApi,
    private val cache: ApiCacheStore,
) {
    /**
     * Avoid /leagues (10k+ rows, often OOMs on device). Build tournament lists from /proMatches.
     */
    suspend fun getLeaguesAsTournaments(status: TournamentStatus): Result<List<Tournament>> =
        runCatchingApi {
            val cacheKey = "tournaments:${status.name}"
            cache.getOrFetch(cacheKey, CacheTtl.TOURNAMENTS_MS, ListSerializer(Tournament.serializer())) {
                val matches = api.getProMatches()
                val now = System.currentTimeMillis() / 1000
                val byLeague = matches
                    .filter { (it.leagueid ?: 0) > 0 && !it.leagueName.isNullOrBlank() }
                    .groupBy { it.leagueid!! }

                val tournaments = byLeague.map { (leagueId, leagueMatches) ->
                    val latest = leagueMatches.maxByOrNull { it.startTime ?: 0L }
                    val oldest = leagueMatches.minByOrNull { it.startTime ?: 0L }
                    val latestStart = latest?.startTime ?: 0L
                    val ageHours = (now - latestStart) / 3600.0
                    val derivedStatus = when {
                        ageHours <= 36 -> TournamentStatus.RUNNING
                        ageHours <= 24 * 14 -> TournamentStatus.PAST
                        else -> TournamentStatus.PAST
                    }
                    Tournament(
                        id = leagueId.toString(),
                        name = latest?.leagueName ?: "League $leagueId",
                        status = derivedStatus,
                        tier = "professional",
                        startDate = oldest?.startTime?.let { formatEpoch(it) },
                        endDate = latest?.startTime?.let { formatEpoch(it) },
                        source = DataSource.OPENDOTA,
                    )
                }.sortedByDescending { it.id.toIntOrNull() ?: 0 }

                when (status) {
                    TournamentStatus.RUNNING -> {
                        val running = tournaments.filter { it.status == TournamentStatus.RUNNING }
                        running.ifEmpty { tournaments.take(15) }
                    }
                    TournamentStatus.UPCOMING -> {
                        tournaments.take(20).map { it.copy(status = TournamentStatus.UPCOMING) }
                    }
                    TournamentStatus.PAST -> tournaments.filter { it.status == TournamentStatus.PAST }
                        .ifEmpty { tournaments.drop(5) }
                    TournamentStatus.UNKNOWN -> tournaments
                }
            }
        }

    suspend fun getLeagueDetails(id: String): Result<TournamentDetails> = runCatchingApi {
        val leagueId = id.toInt()
        coroutineScope {
            val league = async {
                runCatching { api.getLeague(leagueId) }.getOrNull()
            }
            val matches = async {
                runCatching { api.getLeagueMatches(leagueId) }.getOrElse {
                    api.getProMatches().filter { it.leagueid == leagueId }.map {
                        LeagueMatchDto(
                            matchId = it.matchId,
                            duration = it.duration,
                            startTime = it.startTime,
                            radiantTeamId = it.radiantTeamId,
                            radiantName = it.radiantName,
                            direTeamId = it.direTeamId,
                            direName = it.direName,
                            radiantScore = it.radiantScore,
                            direScore = it.direScore,
                            radiantWin = it.radiantWin,
                            leagueName = it.leagueName,
                            seriesId = it.seriesId,
                        )
                    }
                }
            }
            val teams = async { runCatching { api.getLeagueTeams(leagueId) }.getOrDefault(emptyList()) }
            val live = async {
                runCatching { api.getLive() }.getOrDefault(emptyList())
                    .filter { it.leagueId == leagueId }
            }
            val l = league.await()
            val matchList = matches.await()
            val liveGames = live.await()
            val now = System.currentTimeMillis() / 1000
            val liveIds = liveGames.mapNotNull { it.matchId }.toSet()

            val past = matchList
                .filter { (it.duration ?: 0) > 0 && (it.matchId ?: 0L) !in liveIds }
                .sortedByDescending { it.startTime ?: 0L }
                .map { it.toSummary(MatchLifecycle.PAST) }

            val upcomingFromOd = matchList
                .filter {
                    val mid = it.matchId ?: 0L
                    mid !in liveIds &&
                        ((it.duration ?: 0) == 0 || (it.startTime ?: 0L) > now)
                }
                .sortedBy { it.startTime ?: Long.MAX_VALUE }
                .map { it.toSummary(MatchLifecycle.UPCOMING) }

            val liveSummaries = liveGames.map { g ->
                MatchSummary(
                    matchId = g.matchId ?: 0L,
                    radiantName = g.teamNameRadiant,
                    direName = g.teamNameDire,
                    radiantScore = g.radiantScore,
                    direScore = g.direScore,
                    duration = g.gameTime,
                    lifecycle = MatchLifecycle.LIVE,
                )
            }

            val oldest = matchList.minByOrNull { it.startTime ?: Long.MAX_VALUE }?.startTime
            val newest = matchList.maxByOrNull { it.startTime ?: 0L }?.startTime
            val derivedStatus = when {
                liveSummaries.isNotEmpty() -> TournamentStatus.RUNNING
                newest != null && (now - newest) <= 36 * 3600 -> TournamentStatus.RUNNING
                newest != null && oldest != null && now < oldest -> TournamentStatus.UPCOMING
                else -> TournamentStatus.PAST
            }

            val teamSummaries = teams.await().map { it.toSummary() }.ifEmpty {
                matchList.flatMap {
                    listOfNotNull(
                        it.radiantTeamId?.let { tid ->
                            TeamSummary(
                                id = tid,
                                name = it.radiantName ?: "Team $tid",
                                logoUrl = teamLogoUrl(tid, null),
                            )
                        },
                        it.direTeamId?.let { tid ->
                            TeamSummary(
                                id = tid,
                                name = it.direName ?: "Team $tid",
                                logoUrl = teamLogoUrl(tid, null),
                            )
                        },
                    )
                }.distinctBy { it.id }
            }.map { team ->
                if (team.logoUrl.isNullOrBlank() && team.id != 0L) {
                    team.copy(logoUrl = teamLogoUrl(team.id, null))
                } else {
                    team
                }
            }

            val standings = buildStandings(past)
            val bracket = BracketBuilder.fromLeagueMatches(matchList)

            val baseTournament = l?.toTournament(derivedStatus)
                ?: Tournament(
                    id = id,
                    name = matchList.firstOrNull()?.leagueName ?: "League $id",
                    status = derivedStatus,
                    source = DataSource.OPENDOTA,
                )
            TournamentDetails(
                tournament = baseTournament.copy(
                    status = derivedStatus,
                    tier = baseTournament.tier ?: l?.tier,
                    startDate = baseTournament.startDate ?: oldest?.let { formatEpoch(it) },
                    endDate = baseTournament.endDate ?: newest?.let { formatEpoch(it) },
                    format = baseTournament.format
                        ?: "${teamSummaries.size} teams · ${past.size} played",
                ),
                teams = teamSummaries,
                matches = liveSummaries + upcomingFromOd + past.take(80),
                standings = standings,
                bracket = bracket,
            )
        }
    }

    private fun buildStandings(past: List<MatchSummary>): List<StandingRow> {
        data class Rec(var wins: Int = 0, var losses: Int = 0)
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
        return table.entries
            .sortedWith(compareByDescending<Map.Entry<String, Rec>> { it.value.wins }.thenBy { it.value.losses })
            .mapIndexed { index, (name, rec) ->
                StandingRow(
                    place = (index + 1).toString(),
                    teamName = name,
                    points = "${rec.wins}-${rec.losses}",
                )
            }
            .take(24)
    }

    private fun formatEpoch(epochSec: Long): String {
        val millis = epochSec * 1000
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return fmt.format(java.util.Date(millis))
    }
}

@Singleton
class CompositeTournamentRepository @Inject constructor(
    private val openDota: OpenDotaTournamentRepository,
    private val liquipedia: com.dotacompanion.data.liquipedia.LiquipediaTournamentDataSource,
    private val wikiEnricher: LiquipediaWikiEnricher,
    private val cache: ApiCacheStore,
) : TournamentRepository {
    override fun isUsingLiquipedia(): Boolean = liquipedia.isAvailable()

    override suspend fun getTournaments(status: TournamentStatus): Result<List<Tournament>> {
        if (liquipedia.isAvailable()) {
            val lp = liquipedia.getTournaments(status)
            if (lp.isSuccess && lp.getOrNull().orEmpty().isNotEmpty()) return lp
        }
        return openDota.getLeaguesAsTournaments(status)
    }

    override suspend fun getTournamentDetails(id: String): Result<TournamentDetails> {
        val cacheKey = "tournament_detail:$id"
        val detailSer = TournamentDetails.serializer()
        cache.getFresh(cacheKey, CacheTtl.TOURNAMENT_DETAIL_MS, detailSer)?.let {
            return Result.success(it)
        }
        if (liquipedia.isAvailable() && !id.all { it.isDigit() }) {
            val lp = liquipedia.getTournamentDetails(id)
            if (lp.isSuccess) {
                lp.getOrNull()?.let { cache.put(cacheKey, it, detailSer) }
                return lp
            }
        }
        val od = openDota.getLeagueDetails(id)
        return od.mapCatching { details ->
            wikiEnricher.enrich(details).also { cache.put(cacheKey, it, detailSer) }
        }.recoverCatching { e ->
            cache.getStale(cacheKey, detailSer) ?: throw e
        }
    }
}

@Singleton
class OpenDotaTeamRepository @Inject constructor(
    private val api: OpenDotaApi,
) : TeamRepository {
    @Volatile
    private var proPlayersById: Map<Long, ProPlayerDto>? = null

    private suspend fun proPlayers(): Map<Long, ProPlayerDto> {
        proPlayersById?.let { return it }
        val map = runCatching { api.getProPlayers() }
            .getOrDefault(emptyList())
            .mapNotNull { dto -> dto.accountId?.let { it to dto } }
            .toMap()
        proPlayersById = map
        return map
    }

    override suspend fun getProTeams(): Result<List<TeamSummary>> = runCatchingApi {
        api.getTeams(0)
            .filter { (it.rating ?: 0.0) > 0 }
            .sortedByDescending { it.rating ?: 0.0 }
            .take(100)
            .map { it.toSummary() }
    }

    override suspend fun searchTeams(query: String): Result<List<TeamSummary>> = runCatchingApi {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return@runCatchingApi emptyList()
        api.getTeams(0)
            .filter {
                it.name?.lowercase()?.contains(q) == true ||
                    it.tag?.lowercase()?.contains(q) == true
            }
            .take(30)
            .map { it.toSummary() }
    }

    override suspend fun getTeam(teamId: Long): Result<TeamDetails> = runCatchingApi {
        coroutineScope {
            val teamDeferred = async { api.getTeam(teamId) }
            val playersDeferred = async { runCatching { api.getTeamPlayers(teamId) }.getOrDefault(emptyList()) }
            val matches = async { runCatching { api.getTeamMatches(teamId) }.getOrDefault(emptyList()) }
            val heroes = async { runCatching { api.getTeamHeroes(teamId) }.getOrDefault(emptyList()) }
            val prosDeferred = async { proPlayers() }
            val team = teamDeferred.await()
            val rawPlayers = playersDeferred.await()
            val pros = prosDeferred.await()

            val currentRaw = rawPlayers
                .filter { it.isCurrent == true }
                .sortedByDescending { it.gamesPlayed ?: 0 }
            val formerRaw = rawPlayers
                .filter { it.isCurrent == false }
                .sortedByDescending { it.gamesPlayed ?: 0 }
                .take(25)

            // Enrich current roster with full profiles so names/avatars match player cards.
            val current = currentRaw.map { tp ->
                async {
                    enrichTeamPlayer(tp, isCurrent = true, pros = pros, fetchProfile = true)
                }
            }.map { it.await() }

            val former = formerRaw.map { tp ->
                enrichTeamPlayer(tp, isCurrent = false, pros = pros, fetchProfile = false)
            }

            TeamDetails(
                summary = team.toSummary(),
                players = current + former,
                recentMatches = matches.await().take(20).map {
                    it.toSummary(team.name ?: "Team")
                },
                heroes = heroes.await().take(15).map { it.toStat() },
            )
        }
    }

    private suspend fun enrichTeamPlayer(
        tp: TeamPlayerDto,
        isCurrent: Boolean,
        pros: Map<Long, ProPlayerDto>,
        fetchProfile: Boolean,
    ): PlayerSummary {
        val accountId = tp.accountId ?: 0L
        val pro = pros[accountId]
        val profile = if (fetchProfile && accountId > 0L) {
            runCatching { api.getPlayer(accountId).profile }.getOrNull()
        } else {
            null
        }
        val officialName = profile?.name ?: pro?.name ?: tp.name
        val persona = profile?.personaname ?: pro?.personaname
        return PlayerSummary(
            accountId = accountId,
            name = playerDisplayName(officialName, persona, "Player $accountId"),
            avatarUrl = profile?.avatarfull ?: pro?.avatarfull ?: pro?.avatar,
            personaname = persona,
            countryCode = profile?.countryCode ?: pro?.countryCode,
            isCurrent = isCurrent,
            role = fantasyRoleLabel(pro?.fantasyRole),
            gamesPlayed = tp.gamesPlayed,
            wins = tp.wins,
        )
    }
}

@Singleton
class OpenDotaPlayerRepository @Inject constructor(
    private val api: OpenDotaApi,
) : PlayerRepository {
    override suspend fun searchPlayers(query: String): Result<List<PlayerSummary>> = runCatchingApi {
        api.search(query).map {
            PlayerSummary(
                accountId = it.accountId ?: 0L,
                name = it.personaname ?: "Player",
                avatarUrl = it.avatarfull,
                personaname = it.personaname,
            )
        }
    }

    override suspend fun getPlayer(accountId: Long): Result<PlayerDetails> = runCatchingApi {
        coroutineScope {
            val player = async { api.getPlayer(accountId) }
            val wl = async { runCatching { api.getPlayerWl(accountId) }.getOrNull() }
            val matches = async {
                runCatching { api.getPlayerMatches(accountId, limit = 20, offset = 0) }
                    .getOrElse { api.getPlayerRecentMatches(accountId) }
            }
            val heroes = async { runCatching { api.getPlayerHeroes(accountId) }.getOrDefault(emptyList()) }
            val peers = async { runCatching { api.getPlayerPeers(accountId) }.getOrDefault(emptyList()) }
            PlayerDetails(
                summary = player.await().toSummary().let {
                    if (it.accountId == 0L) it.copy(accountId = accountId) else it
                },
                wins = wl.await()?.win,
                losses = wl.await()?.lose,
                rankTier = player.await().rankTier,
                recentMatches = matches.await().take(20).map { it.toSummary() },
                heroes = heroes.await().take(20).map { it.toStat() },
                peers = peers.await().take(15).map { it.toStat() },
            )
        }
    }

    override suspend fun getPlayerMatches(
        accountId: Long,
        offset: Int,
        limit: Int,
    ): Result<List<MatchSummary>> = runCatchingApi {
        api.getPlayerMatches(accountId, limit = limit, offset = offset).map { it.toSummary() }
    }
}

@Singleton
class OpenDotaMatchRepository @Inject constructor(
    private val api: OpenDotaApi,
) : MatchRepository {
    override suspend fun getMatch(matchId: Long): Result<MatchDetails> = runCatchingApi {
        api.getMatch(matchId).toDetails()
    }

    override suspend fun getLiveGames(): Result<List<LiveGame>> =
        runCatchingApi {
            coroutineScope {
                val liveDeferred = async { api.getLive() }
                val proDeferred = async { runCatching { api.getProMatches() }.getOrDefault(emptyList()) }
                val proPlayersDeferred = async { runCatching { api.getProPlayers() }.getOrDefault(emptyList()) }
                val live = liveDeferred.await()
                val pro = proDeferred.await()
                val proPlayers = proPlayersDeferred.await()
                val leagueNames = pro
                    .mapNotNull { m -> m.leagueid?.let { id -> id to (m.leagueName ?: return@mapNotNull null) } }
                    .toMap()
                    .toMutableMap()

                // Resolve missing league titles for live cards (avoid generic "Live").
                live.mapNotNull { it.leagueId }
                    .filter { it > 0 && it !in leagueNames }
                    .distinct()
                    .take(12)
                    .map { id ->
                        async {
                            id to runCatching { api.getLeague(id).name }.getOrNull()
                        }
                    }
                    .mapNotNull { deferred ->
                        val (id, name) = deferred.await()
                        name?.takeIf { it.isNotBlank() }?.let { id to it }
                    }
                    .forEach { (id, name) -> leagueNames[id] = name }

                val teamNameHints = mutableMapOf<Long, String>()
                pro.forEach { m ->
                    m.radiantTeamId?.takeIf { it > 0 }?.let { id ->
                        m.radiantName?.takeIf { it.isNotBlank() }?.let { teamNameHints[id] = it }
                    }
                    m.direTeamId?.takeIf { it > 0 }?.let { id ->
                        m.direName?.takeIf { it.isNotBlank() }?.let { teamNameHints[id] = it }
                    }
                }
                proPlayers.forEach { p ->
                    val tid = p.teamId?.takeIf { it > 0 } ?: return@forEach
                    p.teamName?.takeIf { it.isNotBlank() }?.let { teamNameHints.putIfAbsent(tid, it) }
                }
                val proByAccount = proPlayers.mapNotNull { p -> p.accountId?.let { it to p } }.toMap()

                live.flatMap { listOfNotNull(it.teamIdRadiant, it.teamIdDire) }
                    .filter { it > 0 && it !in teamNameHints }
                    .distinct()
                    .take(20)
                    .map { id ->
                        async {
                            id to runCatching { api.getTeam(id).name }.getOrNull()
                        }
                    }
                    .forEach { deferred ->
                        val (id, name) = deferred.await()
                        name?.takeIf { it.isNotBlank() }?.let { teamNameHints[id] = it }
                    }

                fun teamNameFromPlayers(dto: LiveGameDto, side: Int): String? {
                    val accounts = dto.players.filter { it.team == side }.mapNotNull { it.accountId }
                    for (accountId in accounts) {
                        val proPlayer = proByAccount[accountId] ?: continue
                        proPlayer.teamName?.takeIf { it.isNotBlank() }?.let { return it }
                        proPlayer.teamId?.let { teamNameHints[it] }?.let { return it }
                    }
                    return null
                }

                live
                    .map { dto ->
                        val radiantId = dto.teamIdRadiant?.takeIf { it > 0 }
                        val direId = dto.teamIdDire?.takeIf { it > 0 }
                        val radiantName = dto.teamNameRadiant?.takeIf { it.isNotBlank() }
                            ?: radiantId?.let { teamNameHints[it] }
                            ?: teamNameFromPlayers(dto, side = 0)
                        val direName = dto.teamNameDire?.takeIf { it.isNotBlank() }
                            ?: direId?.let { teamNameHints[it] }
                            ?: teamNameFromPlayers(dto, side = 1)
                        val leagueName = dto.leagueId?.let { leagueNames[it] }
                            ?.takeIf { it.isNotBlank() }

                        val seriesPair = dto.seriesId?.takeIf { it > 0 }?.let { sid ->
                            val games = pro.filter { it.seriesId == sid }
                            if (games.isEmpty()) return@let null
                            var a = 0
                            var b = 0
                            games.forEach { g ->
                                val radiantIsA = g.radiantTeamId == dto.teamIdRadiant
                                when {
                                    g.radiantWin == true && radiantIsA -> a++
                                    g.radiantWin == true && !radiantIsA -> b++
                                    g.radiantWin == false && radiantIsA -> b++
                                    g.radiantWin == false && !radiantIsA -> a++
                                }
                            }
                            a to b
                        }

                        dto.toDomain(
                            leagueName = leagueName,
                            seriesRadiantWins = seriesPair?.first,
                            seriesDireWins = seriesPair?.second,
                        ).copy(
                            radiantTeamName = radiantName,
                            direTeamName = direName,
                        )
                    }
                    // Keep only identifiable pro/team games — skip anonymous pubs.
                    .filter { game ->
                        val namedTeams = !game.radiantTeamName.isNullOrBlank() &&
                            !game.direTeamName.isNullOrBlank()
                        val hasLeague = !game.leagueName.isNullOrBlank()
                        namedTeams && (hasLeague || (game.spectators ?: 0) >= 200)
                    }
                    .sortedByDescending { it.spectators ?: 0 }
            }
        }
}

suspend fun <T> runCatchingApi(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
    try {
        Result.success(block())
    } catch (e: retrofit2.HttpException) {
        if (e.code() == 429) Result.failure(RateLimitException(e))
        else Result.failure(e)
    } catch (e: java.io.IOException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
}

class RateLimitException(cause: Throwable) : Exception("Rate limit", cause)
