package com.dotacompanion.data.opendota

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
    suspend fun getLeaguesAsTournaments(status: TournamentStatus): Result<List<Tournament>> =
        runCatchingApi {
            val leagues = api.getLeagues()
            val sorted = leagues
                .filter { !it.name.isNullOrBlank() }
                .sortedByDescending { it.leagueid ?: 0 }
            when (status) {
                TournamentStatus.RUNNING -> sorted.take(40).map {
                    it.toTournament(TournamentStatus.RUNNING)
                }
                TournamentStatus.UPCOMING -> sorted.drop(40).take(40).map {
                    it.toTournament(TournamentStatus.UPCOMING)
                }
                TournamentStatus.PAST -> sorted.drop(80).take(80).map {
                    it.toTournament(TournamentStatus.PAST)
                }
                TournamentStatus.UNKNOWN -> sorted.take(100).map {
                    it.toTournament(TournamentStatus.UNKNOWN)
                }
            }
        }

    suspend fun getLeagueDetails(id: String): Result<TournamentDetails> = runCatchingApi {
        val leagueId = id.toInt()
        coroutineScope {
            val league = async { api.getLeague(leagueId) }
            val matches = async { runCatching { api.getLeagueMatches(leagueId) }.getOrDefault(emptyList()) }
            val teams = async { runCatching { api.getLeagueTeams(leagueId) }.getOrDefault(emptyList()) }
            val l = league.await()
            TournamentDetails(
                tournament = l.toTournament(TournamentStatus.UNKNOWN),
                teams = teams.await().map { it.toSummary() },
                matches = matches.await().take(50).map { it.toSummary() },
                bracketNote = "Bracket data requires Liquipedia API key.",
            )
        }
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
            api.getLive().map { it.toDomain() }
                .sortedByDescending { it.spectators ?: 0 }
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
