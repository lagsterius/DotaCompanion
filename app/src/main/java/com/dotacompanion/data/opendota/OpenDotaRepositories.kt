package com.dotacompanion.data.opendota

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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

@Singleton
class OpenDotaTournamentRepository @Inject constructor(
    private val api: OpenDotaApi,
    private val cache: ApiCacheStore,
    private val referenceCache: OpenDotaReferenceCache,
    private val teamLogoCache: TeamLogoCache,
) {
    /**
     * Avoid /leagues (10k+ rows, often OOMs on device). Build tournament lists from /proMatches.
     */
    suspend fun getLeaguesAsTournaments(
        status: TournamentStatus,
        pastLookbackDays: Int = 30,
    ): Result<List<Tournament>> =
        runCatchingApi {
            val lookback = pastLookbackDays.coerceIn(7, 180)
            val cacheKey = "tournaments:od:${status.name}:$lookback"
            cache.getOrFetch(cacheKey, CacheTtl.TOURNAMENTS_MS, ListSerializer(Tournament.serializer())) {
                // OpenDota has no fixture calendar — UPCOMING tournaments stay empty by design.
                if (status == TournamentStatus.UPCOMING) {
                    return@getOrFetch emptyList()
                }
                val matches = api.getProMatches()
                val liveLeagueIds = runCatching {
                    api.getLive().mapNotNull { it.leagueId?.takeIf { id -> id > 0 } }.toSet()
                }.getOrDefault(emptySet())
                val now = System.currentTimeMillis() / 1000
                val lookbackHours = lookback * 24.0
                val byLeague = matches
                    .filter { (it.leagueid ?: 0) > 0 && !it.leagueName.isNullOrBlank() }
                    .groupBy { it.leagueid!! }

                val tournaments = byLeague.map { (leagueId, leagueMatches) ->
                    val latest = leagueMatches.maxByOrNull { it.startTime ?: 0L }
                    val oldest = leagueMatches.minByOrNull { it.startTime ?: 0L }
                    val latestStart = latest?.startTime ?: 0L
                    val ageHours = (now - latestStart) / 3600.0
                    val derivedStatus = when {
                        leagueId in liveLeagueIds || ageHours <= 48 -> TournamentStatus.RUNNING
                        ageHours <= lookbackHours -> TournamentStatus.PAST
                        else -> TournamentStatus.UNKNOWN
                    }
                    Tournament(
                        id = leagueId.toString(),
                        name = latest?.leagueName?.trim().orEmpty().ifBlank { "League $leagueId" },
                        status = derivedStatus,
                        tier = "professional",
                        startDate = oldest?.startTime?.let { formatEpoch(it) },
                        endDate = latest?.startTime?.let { formatEpoch(it) },
                        source = DataSource.OPENDOTA,
                    )
                }.sortedByDescending { league ->
                    league.endDate ?: league.startDate ?: ""
                }

                when (status) {
                    TournamentStatus.RUNNING -> tournaments.filter { it.status == TournamentStatus.RUNNING }
                    TournamentStatus.UPCOMING -> emptyList()
                    TournamentStatus.PAST -> tournaments.filter { it.status == TournamentStatus.PAST }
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
            val proTeamsDeferred = async { runCatching { referenceCache.getProTeams() }.getOrDefault(emptyList()) }
            val live = async {
                runCatching { api.getLive() }.getOrDefault(emptyList())
                    .filter { it.leagueId == leagueId }
            }
            val l = league.await()
            val rawMatchList = matches.await()
            val leagueTeams = teams.await()
            val proTeams = proTeamsDeferred.await()
            val liveGames = live.await()
            val now = System.currentTimeMillis() / 1000
            val liveIds = liveGames.mapNotNull { it.matchId }.toSet()

            // Hydrate team names & logos from proTeams + /leagues/{id}/teams + /teams/{id} fallback,
            // because OpenDota /leagues/{id}/matches often omits radiant_name / dire_name.
            val teamNameById = mutableMapOf<Long, String>()
            val teamLogoById = mutableMapOf<Long, String>()
            proTeams.forEach { t ->
                val tid = t.teamId?.takeIf { it > 0 } ?: return@forEach
                t.name?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById[tid] = it }
                t.logoUrl?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { teamLogoById[tid] = it }
            }
            leagueTeams.forEach { t ->
                val tid = t.teamId?.takeIf { it > 0 } ?: return@forEach
                t.name?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById[tid] = it }
                t.logoUrl?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { teamLogoById[tid] = it }
            }
            rawMatchList.forEach { m ->
                m.radiantTeamId?.takeIf { it > 0 }?.let { tid ->
                    m.radiantName?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById.putIfAbsent(tid, it) }
                }
                m.direTeamId?.takeIf { it > 0 }?.let { tid ->
                    m.direName?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById.putIfAbsent(tid, it) }
                }
            }
            liveGames.forEach { g ->
                g.teamIdRadiant?.takeIf { it > 0 }?.let { tid ->
                    g.teamNameRadiant?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById.putIfAbsent(tid, it) }
                }
                g.teamIdDire?.takeIf { it > 0 }?.let { tid ->
                    g.teamNameDire?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById.putIfAbsent(tid, it) }
                }
            }

            val allReferencedTeamIds = buildSet {
                leagueTeams.mapNotNull { it.teamId?.takeIf { id -> id > 0 } }.forEach(::add)
                rawMatchList.forEach { m ->
                    m.radiantTeamId?.takeIf { it > 0 }?.let(::add)
                    m.direTeamId?.takeIf { it > 0 }?.let(::add)
                }
                liveGames.forEach { g ->
                    g.teamIdRadiant?.takeIf { it > 0 }?.let(::add)
                    g.teamIdDire?.takeIf { it > 0 }?.let(::add)
                }
            }

            val missingNames = allReferencedTeamIds.filter { it !in teamNameById }.take(16)
            if (missingNames.isNotEmpty()) {
                missingNames.map { tid ->
                    async { tid to runCatching { api.getTeam(tid) }.getOrNull() }
                }.forEach { deferred ->
                    val (tid, dto) = deferred.await()
                    dto?.name?.trim()?.takeIf { it.isNotBlank() }?.let { teamNameById[tid] = it }
                    dto?.logoUrl?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { teamLogoById[tid] = it }
                }
            }

            val missingLogos = allReferencedTeamIds.filter { it !in teamLogoById }.take(24)
            if (missingLogos.isNotEmpty()) {
                teamLogoCache.resolveMany(missingLogos).forEach { (tid, url) ->
                    teamLogoById.putIfAbsent(tid, url)
                }
            }

            val matchList = rawMatchList.map { m ->
                val rId = m.radiantTeamId?.takeIf { it > 0 }
                val dId = m.direTeamId?.takeIf { it > 0 }
                m.copy(
                    radiantName = m.radiantName?.trim()?.takeIf { it.isNotBlank() } ?: rId?.let { teamNameById[it] },
                    direName = m.direName?.trim()?.takeIf { it.isNotBlank() } ?: dId?.let { teamNameById[it] },
                )
            }

            fun resolveLogo(teamId: Long?, fallbackUgc: String? = null): String? =
                teamId?.let { teamLogoById[it] } ?: teamLogoUrl(teamId, fallbackUgc)

            val past = matchList
                .filter { (it.duration ?: 0) > 0 && (it.matchId ?: 0L) !in liveIds }
                .sortedByDescending { it.startTime ?: 0L }
                .map { dto ->
                    val summary = dto.toSummary(MatchLifecycle.PAST)
                    summary.copy(
                        radiantLogoUrl = resolveLogo(summary.radiantTeamId),
                        direLogoUrl = resolveLogo(summary.direTeamId),
                    )
                }

            val upcomingFromOd = matchList
                .filter {
                    val mid = it.matchId ?: 0L
                    mid !in liveIds &&
                        ((it.duration ?: 0) == 0 || (it.startTime ?: 0L) > now)
                }
                .sortedBy { it.startTime ?: Long.MAX_VALUE }
                .map { dto ->
                    val summary = dto.toSummary(MatchLifecycle.UPCOMING)
                    summary.copy(
                        radiantLogoUrl = resolveLogo(summary.radiantTeamId),
                        direLogoUrl = resolveLogo(summary.direTeamId),
                    )
                }

            val liveSummaries = liveGames.map { g ->
                val radiantId = g.teamIdRadiant?.takeIf { it > 0 }
                val direId = g.teamIdDire?.takeIf { it > 0 }
                MatchSummary(
                    matchId = g.matchId ?: 0L,
                    radiantName = g.teamNameRadiant?.takeIf { it.isNotBlank() } ?: radiantId?.let { teamNameById[it] },
                    direName = g.teamNameDire?.takeIf { it.isNotBlank() } ?: direId?.let { teamNameById[it] },
                    radiantTeamId = radiantId,
                    direTeamId = direId,
                    radiantLogoUrl = resolveLogo(radiantId, g.teamLogoRadiant),
                    direLogoUrl = resolveLogo(direId, g.teamLogoDire),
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

            val teamSummaries = leagueTeams.map { it.toSummary() }.ifEmpty {
                matchList.flatMap {
                    listOfNotNull(
                        it.radiantTeamId?.takeIf { tid -> tid > 0 }?.let { tid ->
                            TeamSummary(
                                id = tid,
                                name = it.radiantName ?: teamNameById[tid] ?: "Team $tid",
                                logoUrl = resolveLogo(tid),
                            )
                        },
                        it.direTeamId?.takeIf { tid -> tid > 0 }?.let { tid ->
                            TeamSummary(
                                id = tid,
                                name = it.direName ?: teamNameById[tid] ?: "Team $tid",
                                logoUrl = resolveLogo(tid),
                            )
                        },
                    )
                }.distinctBy { it.id }
            }.map { team ->
                val resolvedLogo = teamLogoById[team.id]
                    ?: team.logoUrl?.takeIf { it.isNotBlank() }
                    ?: teamLogoUrl(team.id, null)
                val resolvedName = team.name.takeIf { it.isNotBlank() && !it.startsWith("Team ") }
                    ?: teamNameById[team.id]
                    ?: team.name
                team.copy(name = resolvedName, logoUrl = resolvedLogo)
            }

            val standings = buildStandings(past, teamLogoById)
            val bracket = BracketBuilder.fromLeagueMatches(matchList, teamLogoById)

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

    private fun buildStandings(
        past: List<MatchSummary>,
        teamLogoById: Map<Long, String> = emptyMap(),
    ): List<StandingRow> {
        data class Rec(
            var teamId: Long? = null,
            var name: String,
            var logoUrl: String? = null,
            var wins: Int = 0,
            var losses: Int = 0,
        )
        val table = linkedMapOf<String, Rec>()
        fun upsertTeam(id: Long?, name: String?, logo: String?): Rec? {
            val cleanId = id?.takeIf { it > 0 }
            val cleanName = name?.trim()?.takeIf { it.isNotBlank() }
                ?: cleanId?.let { "Team $it" }
                ?: return null
            val key = cleanId?.let { "id:$it" } ?: "name:${cleanName.lowercase(java.util.Locale.US)}"
            return table.getOrPut(key) {
                Rec(
                    teamId = cleanId,
                    name = cleanName,
                    logoUrl = cleanId?.let { teamLogoById[it] } ?: logo ?: teamLogoUrl(cleanId, null),
                )
            }.also { rec ->
                if (rec.teamId == null && cleanId != null) rec.teamId = cleanId
                if (rec.logoUrl.isNullOrBlank()) {
                    rec.logoUrl = cleanId?.let { teamLogoById[it] } ?: logo ?: teamLogoUrl(cleanId, null)
                }
            }
        }
        past.forEach { m ->
            val a = upsertTeam(m.radiantTeamId, m.radiantName, m.radiantLogoUrl) ?: return@forEach
            val b = upsertTeam(m.direTeamId, m.direName, m.direLogoUrl) ?: return@forEach
            when (m.radiantWin) {
                true -> {
                    a.wins++
                    b.losses++
                }
                false -> {
                    b.wins++
                    a.losses++
                }
                null -> Unit
            }
        }
        val rows = table.values
            .sortedWith(
                compareByDescending<Rec> { it.wins }
                    .thenBy { it.losses },
            )
            .mapIndexed { index, rec ->
                val played = rec.wins + rec.losses
                StandingRow(
                    place = (index + 1).toString(),
                    teamName = rec.name,
                    teamId = rec.teamId?.toString(),
                    logoUrl = rec.logoUrl,
                    matchesPlayed = played,
                    wins = rec.wins,
                    losses = rec.losses,
                    points = (rec.wins * 3).toString(),
                )
            }
            .take(24)
        val qualifyCut = (rows.size / 2).coerceAtLeast(1)
        return rows.mapIndexed { index, row ->
            row.copy(advancing = index < qualifyCut)
        }
    }

    private fun formatEpoch(epochSec: Long): String {
        val millis = epochSec * 1000
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return fmt.format(java.util.Date(millis))
    }
}

/**
 * Single primary source for tournaments: OpenDota leagues + proMatches + live.
 * Liquipedia paths are intentionally unused (fragile / empty in production).
 */
@Singleton
class CompositeTournamentRepository @Inject constructor(
    private val openDota: OpenDotaTournamentRepository,
    private val preferences: com.dotacompanion.domain.repository.PreferencesRepository,
    private val cache: ApiCacheStore,
) : TournamentRepository {
    private val listedById = java.util.concurrent.ConcurrentHashMap<String, Tournament>()

    override fun isUsingLiquipedia(): Boolean = false

    override suspend fun getTournaments(status: TournamentStatus): Result<List<Tournament>> {
        val lookback = preferences.pastTournamentsDays.first()
        val cacheKey = "tournaments:od-primary:v1:${status.name}:$lookback"
        val listTtl = if (status == TournamentStatus.PAST) CacheTtl.IMMUTABLE_MS else CacheTtl.TOURNAMENTS_MS
        cache.getFresh(cacheKey, listTtl, ListSerializer(Tournament.serializer()))
            ?.takeIf { it.isNotEmpty() || status == TournamentStatus.UPCOMING }
            ?.let {
                rememberListed(it)
                return Result.success(it)
            }

        return openDota.getLeaguesAsTournaments(status, lookback).onSuccess { list ->
            rememberListed(list)
            cache.put(cacheKey, list, ListSerializer(Tournament.serializer()))
        }
    }

    override suspend fun getTournamentDetails(id: String): Result<TournamentDetails> {
        val pageId = id
            .replace("%2F", "/", ignoreCase = true)
            .replace("._.", "/")
            .replace("::", "/")
            .replace('+', ' ')
            .trim()
        val cacheKey = "tournament_detail:od-primary:v2:$pageId"
        val detailSer = TournamentDetails.serializer()
        runCatching {
            val stale = cache.getStale(cacheKey, detailSer)
            when {
                stale == null -> null
                isPastTournament(stale) && hasRichDetails(stale) -> stale
                else -> cache.getFresh(cacheKey, CacheTtl.TOURNAMENT_DETAIL_MS, detailSer)
                    ?.takeIf { hasRichDetails(it) }
            }
        }.getOrNull()?.let {
            return Result.success(it)
        }

        // OpenDota league ids are numeric. Non-numeric leftovers (old LP nav) → not found.
        if (!pageId.all { it.isDigit() }) {
            val seed = listedById[pageId]
            return Result.failure(
                IllegalArgumentException(
                    seed?.name?.let { "OpenDota league id required for $it" }
                        ?: "OpenDota league id required",
                ),
            )
        }

        return openDota.getLeagueDetails(pageId).onSuccess { details ->
            val past = isPastTournament(details)
            if (hasRichDetails(details) || past) {
                runCatching { cache.put(cacheKey, details, detailSer, immutable = past) }
            }
        }.recoverCatching { e ->
            cache.getStale(cacheKey, detailSer) ?: throw e
        }
    }

    private fun rememberListed(list: List<Tournament>) {
        list.forEach { listedById[it.id] = it }
    }

    private fun hasRichDetails(d: TournamentDetails): Boolean =
        d.teams.isNotEmpty() ||
            d.matches.isNotEmpty() ||
            d.standings.isNotEmpty() ||
            d.bracket.isNotEmpty()

    private fun isPastTournament(d: TournamentDetails): Boolean =
        d.tournament.status == TournamentStatus.PAST ||
            d.matches.isNotEmpty() && d.matches.all { it.lifecycle == MatchLifecycle.PAST }
}

@Singleton
class OpenDotaTeamRepository @Inject constructor(
    private val api: OpenDotaApi,
    private val referenceCache: OpenDotaReferenceCache,
) : TeamRepository {
    override suspend fun getProTeams(): Result<List<TeamSummary>> = runCatchingApi {
        referenceCache.getProTeams()
            .filter { (it.rating ?: 0.0) > 0 }
            .sortedByDescending { it.rating ?: 0.0 }
            .take(100)
            .map { it.toSummary() }
    }

    override suspend fun searchTeams(query: String): Result<List<TeamSummary>> = runCatchingApi {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return@runCatchingApi emptyList()
        referenceCache.getProTeams()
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
            val prosDeferred = async { referenceCache.getProPlayersById() }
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

            val teamName = team.name ?: "Team"
            val teamSummary = team.toSummary()
            TeamDetails(
                summary = teamSummary,
                players = current + former,
                recentMatches = matches.await().take(20).map {
                    it.toSummary(teamId, teamName)
                },
                heroes = heroes.await().take(15).map { it.toStat() },
            )
        }
    }

    override suspend fun getTeamMatches(
        teamId: Long,
        offset: Int,
        limit: Int,
    ): Result<List<MatchSummary>> = runCatchingApi {
        val team = runCatching { api.getTeam(teamId) }.getOrNull()
        val teamName = team?.name ?: "Team"
        api.getTeamMatches(teamId)
            .drop(offset.coerceAtLeast(0))
            .take(limit.coerceAtLeast(1))
            .map { it.toSummary(teamId, teamName) }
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
    private val referenceCache: OpenDotaReferenceCache,
) : PlayerRepository {
    override suspend fun searchPlayers(query: String): Result<List<PlayerSummary>> = runCatchingApi {
        val proNames = referenceCache.getProNamesByAccount()
        api.search(query).map {
            val id = it.accountId ?: 0L
            PlayerSummary(
                accountId = id,
                name = playerDisplayName(proNames[id], it.personaname, "Player"),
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
            val proNames = async { referenceCache.getProNamesByAccount() }
            val proByAccount = proNames.await()
            val profile = player.await()
            PlayerDetails(
                summary = profile.toSummary().let {
                    if (it.accountId == 0L) it.copy(accountId = accountId) else it
                },
                wins = wl.await()?.win,
                losses = wl.await()?.lose,
                rankTier = profile.rankTier,
                leaderboardRank = profile.leaderboardRank,
                recentMatches = matches.await().take(20).map { it.toSummary() },
                heroes = heroes.await().take(20).map { it.toStat() },
                peers = peers.await().take(15).map { peer ->
                    peer.toStat(officialName = peer.accountId?.let { proByAccount[it] })
                },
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
    private val tournamentRepository: TournamentRepository,
    private val cache: ApiCacheStore,
    private val teamLogoCache: TeamLogoCache,
    private val referenceCache: OpenDotaReferenceCache,
) : MatchRepository {
    override suspend fun getMatch(matchId: Long): Result<MatchDetails> = runCatchingApi {
        if (matchId <= 0L) throw MatchUnavailableException()
        val key = "match_detail:v2:$matchId"
        val ser = MatchDetails.serializer()
        cache.getImmutable(key, ser)?.let { return@runCatchingApi it }
        cache.getFresh(key, CacheTtl.MATCH_DETAIL_MS, ser)?.let { return@runCatchingApi it }
        val dto = try {
            api.getMatch(matchId)
        } catch (e: retrofit2.HttpException) {
            if (e.code() == 404) throw MatchUnavailableException(e)
            throw e
        }
        val proNames = runCatching { referenceCache.getProNamesByAccount() }.getOrDefault(emptyMap())
        val details = dto.toDetails(proNameByAccount = proNames)
        val logos = teamLogoCache.resolveMany(
            listOfNotNull(details.radiantTeamId, details.direTeamId).filter { it > 0 },
        )
        details.copy(
            radiantLogoUrl = details.radiantTeamId?.let { logos[it] } ?: details.radiantLogoUrl,
            direLogoUrl = details.direTeamId?.let { logos[it] } ?: details.direLogoUrl,
        ).also { finished ->
            // Finished games never change — keep forever. Skip caching live/unparsed shells.
            if (finished.summary.radiantWin != null) {
                cache.put(key, finished, ser, immutable = true)
            }
        }
    }

    override suspend fun getRecentProMatches(): Result<List<MatchSummary>> = runCatchingApi {
        val key = "pro_matches:v1"
        val ser = ListSerializer(MatchSummary.serializer())
        cache.getFresh(key, CacheTtl.PRO_MATCHES_MS, ser)?.let {
            return@runCatchingApi enrichLogos(collapseToSeries(it))
        }
        val fresh = api.getProMatches().map { it.toSummary() }
        cache.put(key, fresh, ser)
        enrichLogos(collapseToSeries(fresh))
    }

    override suspend fun getSeriesMatches(seriesId: Long, leagueId: Int?): Result<List<MatchSummary>> =
        runCatchingApi {
            if (seriesId <= 0L) return@runCatchingApi emptyList()
            val fromLeague = leagueId?.takeIf { it > 0 }?.let { lid ->
                runCatching { api.getLeagueMatches(lid) }
                    .getOrDefault(emptyList())
                    .filter { it.seriesId == seriesId }
                    .map { it.toSummary() }
            }.orEmpty()
            if (fromLeague.isNotEmpty()) {
                return@runCatchingApi fromLeague.sortedBy { it.startTime ?: Long.MAX_VALUE }
            }
            api.getProMatches()
                .filter { it.seriesId == seriesId }
                .map { it.toSummary() }
                .sortedBy { it.startTime ?: Long.MAX_VALUE }
        }

    override suspend fun getUpcomingProMatches(): Result<List<MatchSummary>> = runCatchingApi {
        val cacheKey = "upcoming_matches:od-primary:v1"
        val ser = ListSerializer(MatchSummary.serializer())
        cache.getFresh(cacheKey, CacheTtl.TOURNAMENT_DETAIL_MS, ser)?.let {
            return@runCatchingApi enrichLogos(it)
        }
        val nowSec = System.currentTimeMillis() / 1000
        val horizonSec = 14L * 24 * 60 * 60
        // OpenDota-only: unfinished / not-yet-started maps from active leagues.
        val running = tournamentRepository.getTournaments(TournamentStatus.RUNNING)
            .getOrDefault(emptyList())
            .take(6)
        val byId = LinkedHashMap<String, MatchSummary>()
        coroutineScope {
            running.map { tournament ->
                async {
                    tournament to tournamentRepository.getTournamentDetails(tournament.id).getOrNull()
                }
            }.forEach { deferred ->
                val (tournament, details) = deferred.await()
                details ?: return@forEach
                details.matches
                    .filter { match ->
                        match.lifecycle == MatchLifecycle.UPCOMING &&
                            match.radiantName?.isNotBlank() == true &&
                            match.direName?.isNotBlank() == true &&
                            match.radiantWin == null
                    }
                    .filter { match ->
                        val start = match.startTime
                        start == null || start in (nowSec - 7200)..(nowSec + horizonSec)
                    }
                    .forEach { match ->
                        val key = listOfNotNull(
                            match.matchId.takeIf { it > 0 }?.toString(),
                            match.radiantName,
                            match.direName,
                            match.startTime?.toString(),
                        ).joinToString("|")
                        byId.putIfAbsent(
                            key,
                            match.copy(
                                leagueName = match.leagueName ?: tournament.name,
                                lifecycle = MatchLifecycle.UPCOMING,
                            ),
                        )
                    }
            }
        }
        val list = byId.values.sortedBy { it.startTime ?: Long.MAX_VALUE }
        cache.put(cacheKey, list, ser)
        enrichLogos(list)
    }

    private suspend fun enrichLogos(matches: List<MatchSummary>): List<MatchSummary> {
        if (matches.isEmpty()) return matches
        val ids = matches.flatMap { listOfNotNull(it.radiantTeamId, it.direTeamId) }
        val logosById = teamLogoCache.resolveMany(ids)
        val needNameLookup = matches.any { m ->
            (m.radiantLogoUrl.isNullOrBlank() && logosById[m.radiantTeamId ?: -1] == null) ||
                (m.direLogoUrl.isNullOrBlank() && logosById[m.direTeamId ?: -1] == null)
        }
        val logosByName = if (needNameLookup) {
            referenceCache.getProTeams()
                .mapNotNull { t ->
                    val id = t.teamId?.takeIf { it > 0 } ?: return@mapNotNull null
                    val name = t.name?.trim()?.lowercase(java.util.Locale.US)?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val logo = t.logoUrl?.takeIf { it.startsWith("http") }
                        ?: teamLogoCache.get(id)
                    name to logo
                }
                .toMap()
        } else {
            emptyMap()
        }
        return matches.map { m ->
            val radiant = m.radiantTeamId?.let { logosById[it] }
                ?: m.radiantLogoUrl
                ?: m.radiantName?.trim()?.lowercase(java.util.Locale.US)?.let { logosByName[it] }
            val dire = m.direTeamId?.let { logosById[it] }
                ?: m.direLogoUrl
                ?: m.direName?.trim()?.lowercase(java.util.Locale.US)?.let { logosByName[it] }
            m.copy(radiantLogoUrl = radiant, direLogoUrl = dire)
        }
    }

    private fun collapseToSeries(matches: List<MatchSummary>): List<MatchSummary> {
        val grouped = linkedMapOf<Long, MutableList<MatchSummary>>()
        val singles = mutableListOf<MatchSummary>()
        matches.forEach { m ->
            val sid = m.seriesId
            if (sid != null && sid > 0) grouped.getOrPut(sid) { mutableListOf() }.add(m)
            else singles += m
        }
        val seriesRows = grouped.map { (sid, games) ->
            val ordered = games.sortedBy { it.startTime ?: 0L }
            val anchor = ordered.last()
            val radiantId = anchor.radiantTeamId?.takeIf { it > 0 }
            val radiantName = anchor.radiantName?.trim()?.lowercase(java.util.Locale.US)
            var a = 0
            var b = 0
            ordered.forEach { g ->
                val radiantIsA = isRadiantSameTeam(
                    gameRadiantId = g.radiantTeamId,
                    gameRadiantName = g.radiantName,
                    anchorTeamId = radiantId,
                    anchorTeamName = radiantName,
                ) ?: return@forEach
                when {
                    g.radiantWin == true && radiantIsA -> a++
                    g.radiantWin == true && !radiantIsA -> b++
                    g.radiantWin == false && radiantIsA -> b++
                    g.radiantWin == false && !radiantIsA -> a++
                }
            }
            anchor.copy(
                seriesId = sid,
                seriesRadiantWins = a,
                seriesDireWins = b,
                radiantScore = a,
                direScore = b,
            )
        }
        return (seriesRows + singles).sortedByDescending { it.startTime ?: 0L }
    }

    override suspend fun getLiveGames(forceRefresh: Boolean): Result<List<LiveGame>> =
        runCatchingApi {
            val cacheKey = "live_games:v1"
            val ser = ListSerializer(LiveGame.serializer())
            if (!forceRefresh) {
                cache.getFresh(cacheKey, CacheTtl.LIVE_MS, ser)?.let { return@runCatchingApi it }
            }
            coroutineScope {
                val liveDeferred = async { api.getLive() }
                val proDeferred = async { runCatching { api.getProMatches() }.getOrDefault(emptyList()) }
                val proPlayersDeferred = async { referenceCache.getProPlayers() }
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
                val teamLogoHints = mutableMapOf<Long, String>()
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

                val teamIds = live.flatMap { listOfNotNull(it.teamIdRadiant, it.teamIdDire) }
                    .filter { it > 0 }
                    .distinct()
                teamLogoCache.resolveMany(teamIds).forEach { (id, url) -> teamLogoHints[id] = url }
                teamIds.filter { it !in teamNameHints }.take(12).map { id ->
                    async {
                        runCatching { api.getTeam(id).name }.getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { teamNameHints.putIfAbsent(id, it) }
                    }
                }.forEach { it.await() }

                fun teamNameFromPlayers(dto: LiveGameDto, side: Int): String? {
                    val accounts = dto.players.filter { it.team == side }.mapNotNull { it.accountId }
                    for (accountId in accounts) {
                        val proPlayer = proByAccount[accountId] ?: continue
                        proPlayer.teamName?.takeIf { it.isNotBlank() }?.let { return it }
                        proPlayer.teamId?.let { teamNameHints[it] }?.let { return it }
                    }
                    return null
                }

                val finishedIds = pro.mapNotNull { it.matchId }.toSet()
                val nowSec = System.currentTimeMillis() / 1000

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

                        val seriesGames = dto.seriesId?.takeIf { it > 0 }?.let { sid ->
                            pro.filter { it.seriesId == sid }
                        }.orEmpty()
                        val seriesPair = seriesGames.takeIf { it.isNotEmpty() }?.let { games ->
                            val anchorRadiantId = radiantId
                            val anchorRadiantName = radiantName?.trim()?.lowercase(java.util.Locale.US)
                            var a = 0
                            var b = 0
                            games.forEach { g ->
                                val radiantIsA = isRadiantSameTeam(
                                    gameRadiantId = g.radiantTeamId,
                                    gameRadiantName = g.radiantName,
                                    anchorTeamId = anchorRadiantId,
                                    anchorTeamName = anchorRadiantName,
                                ) ?: return@forEach
                                when {
                                    g.radiantWin == true && radiantIsA -> a++
                                    g.radiantWin == true && !radiantIsA -> b++
                                    g.radiantWin == false && radiantIsA -> b++
                                    g.radiantWin == false && !radiantIsA -> a++
                                }
                            }
                            a to b
                        }
                        val seriesStart = seriesGames.mapNotNull { it.startTime }.minOrNull()
                        val mapStart = dto.gameTime?.takeIf { it >= 0 }?.let { nowSec - it }
                        val startedAt = seriesStart ?: mapStart

                        dto.toDomain(
                            leagueName = leagueName,
                            seriesRadiantWins = seriesPair?.first,
                            seriesDireWins = seriesPair?.second,
                            radiantLogoOverride = radiantId?.let { teamLogoHints[it] },
                            direLogoOverride = direId?.let { teamLogoHints[it] },
                            startedAt = startedAt,
                        ).copy(
                            radiantTeamName = radiantName,
                            direTeamName = direName,
                        )
                    }
                    // Drop finished / post-game leftovers from /live.
                    .filter { game ->
                        val mid = game.matchId
                        if (mid != null && mid in finishedIds) return@filter false
                        // OpenDota uses negative game_time after the horn (post-game).
                        val gt = game.gameTime
                        gt == null || gt >= 0
                    }
                    // Keep only identifiable pro/team games — skip anonymous pubs.
                    .filter { game ->
                        val namedTeams = !game.radiantTeamName.isNullOrBlank() &&
                            !game.direTeamName.isNullOrBlank()
                        val hasLeague = !game.leagueName.isNullOrBlank()
                        namedTeams && (hasLeague || (game.spectators ?: 0) >= 200)
                    }
                    .sortedByDescending { it.spectators ?: 0 }
                    .also { result ->
                        runCatching { cache.put(cacheKey, result, ser) }
                    }
            }
        }

    private fun isRadiantSameTeam(
        gameRadiantId: Long?,
        gameRadiantName: String?,
        anchorTeamId: Long?,
        anchorTeamName: String?,
    ): Boolean? {
        val gId = gameRadiantId?.takeIf { it > 0 }
        if (anchorTeamId != null && gId != null) return gId == anchorTeamId
        val gName = gameRadiantName?.trim()?.lowercase(java.util.Locale.US)?.takeIf { it.isNotBlank() }
        if (anchorTeamName != null && gName != null) return gName == anchorTeamName
        return null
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

/** OpenDota has no parsed payload yet (common for live / very fresh games). */
class MatchUnavailableException(cause: Throwable? = null) :
    Exception("Match unavailable", cause)
