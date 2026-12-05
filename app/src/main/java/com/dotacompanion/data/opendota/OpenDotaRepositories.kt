package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.model.PlayerDetails
import com.dotacompanion.domain.model.PlayerSummary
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

@Singleton
class OpenDotaTournamentRepository @Inject constructor(
    private val api: OpenDotaApi,
) {
    /**
     * Avoid /leagues (10k+ rows, often OOMs on device). Build tournament lists from /proMatches.
     */
    suspend fun getLeaguesAsTournaments(status: TournamentStatus): Result<List<Tournament>> =
        runCatchingApi {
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
                    // Without Liquipedia calendar, surface newest leagues as "watch next"
                    tournaments.take(20).map { it.copy(status = TournamentStatus.UPCOMING) }
                }
                TournamentStatus.PAST -> tournaments.filter { it.status == TournamentStatus.PAST }
                    .ifEmpty { tournaments.drop(5) }
                TournamentStatus.UNKNOWN -> tournaments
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
                        )
                    }
                }
            }
            val teams = async { runCatching { api.getLeagueTeams(leagueId) }.getOrDefault(emptyList()) }
            val l = league.await()
            val matchList = matches.await()
            TournamentDetails(
                tournament = l?.toTournament(TournamentStatus.UNKNOWN)
                    ?: Tournament(
                        id = id,
                        name = matchList.firstOrNull()?.leagueName ?: "League $id",
                        status = TournamentStatus.UNKNOWN,
                        source = DataSource.OPENDOTA,
                    ),
                teams = teams.await().map { it.toSummary() }.ifEmpty {
                    matchList.flatMap {
                        listOfNotNull(
                            it.radiantTeamId?.let { tid ->
                                TeamSummary(id = tid, name = it.radiantName ?: "Team $tid")
                            },
                            it.direTeamId?.let { tid ->
                                TeamSummary(id = tid, name = it.direName ?: "Team $tid")
                            },
                        )
                    }.distinctBy { it.id }
                },
                matches = matchList.take(50).map { it.toSummary() },
                bracketNote = "Bracket data requires Liquipedia API key.",
            )
        }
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
        if (liquipedia.isAvailable() && !id.all { it.isDigit() }) {
            val lp = liquipedia.getTournamentDetails(id)
            if (lp.isSuccess) return lp
        }
        return openDota.getLeagueDetails(id)
    }
}

@Singleton
class OpenDotaTeamRepository @Inject constructor(
    private val api: OpenDotaApi,
) : TeamRepository {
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
            val players = async { runCatching { api.getTeamPlayers(teamId) }.getOrDefault(emptyList()) }
            val matches = async { runCatching { api.getTeamMatches(teamId) }.getOrDefault(emptyList()) }
            val heroes = async { runCatching { api.getTeamHeroes(teamId) }.getOrDefault(emptyList()) }
            val team = teamDeferred.await()
            TeamDetails(
                summary = team.toSummary(),
                players = players.await().filter { it.isCurrent != false }.map { it.toSummary() },
                recentMatches = matches.await().take(20).map {
                    it.toSummary(team.name ?: "Team")
                },
                heroes = heroes.await().take(15).map { it.toStat() },
            )
        }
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
            val matches = async { runCatching { api.getPlayerRecentMatches(accountId) }.getOrDefault(emptyList()) }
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
}

@Singleton
class OpenDotaMatchRepository @Inject constructor(
    private val api: OpenDotaApi,
) : MatchRepository {
    override suspend fun getMatch(matchId: Long): Result<MatchDetails> = runCatchingApi {
        api.getMatch(matchId).toDetails()
    }

    override suspend fun getLiveGames(): Result<List<com.dotacompanion.domain.model.LiveGame>> =
        runCatchingApi {
            coroutineScope {
                val liveDeferred = async { api.getLive() }
                val proDeferred = async { runCatching { api.getProMatches() }.getOrDefault(emptyList()) }
                val live = liveDeferred.await()
                val pro = proDeferred.await()
                val leagueNames = pro
                    .mapNotNull { m -> m.leagueid?.let { id -> id to (m.leagueName ?: return@mapNotNull null) } }
                    .toMap()
                val seriesWins = pro
                    .filter { (it.seriesId ?: 0L) > 0L }
                    .groupBy { it.seriesId!! }
                    .mapValues { (_, games) ->
                        var radiant = 0
                        var dire = 0
                        // Approximate: count radiant_win vs team orientation of first game
                        games.forEach { g ->
                            if (g.radiantWin == true) radiant++ else if (g.radiantWin == false) dire++
                        }
                        radiant to dire
                    }

                live
                    .filter {
                        (it.teamIdRadiant ?: 0) > 0 ||
                            (it.teamIdDire ?: 0) > 0 ||
                            !it.teamNameRadiant.isNullOrBlank() ||
                            !it.teamNameDire.isNullOrBlank() ||
                            (it.spectators ?: 0) > 50
                    }
                    .map { dto ->
                        val series = dto.seriesId?.let { seriesWins[it] }
                        // Recompute series wins for matching team ids when possible
                        val seriesPair = dto.seriesId?.let { sid ->
                            val games = pro.filter { it.seriesId == sid }
                            if (games.isEmpty()) return@let series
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
                        } ?: series
                        dto.toDomain(
                            leagueName = dto.leagueId?.let { leagueNames[it] },
                            seriesRadiantWins = seriesPair?.first,
                            seriesDireWins = seriesPair?.second,
                        )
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
