package com.dotacompanion.data.opendota

import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer

/**
 * Shared RAM + Room cache for OpenDota reference datasets (/proPlayers, /teams)
 * so multiple repositories do not re-download the same lists independently.
 */
@Singleton
class OpenDotaReferenceCache @Inject constructor(
    private val api: OpenDotaApi,
    private val cache: ApiCacheStore,
) {
    private val proPlayersMutex = Mutex()
    private val proTeamsMutex = Mutex()

    @Volatile private var proPlayersMem: List<ProPlayerDto>? = null
    @Volatile private var proPlayersLoadedAt: Long = 0L

    @Volatile private var proTeamsMem: List<TeamDto>? = null
    @Volatile private var proTeamsLoadedAt: Long = 0L

    suspend fun getProPlayers(): List<ProPlayerDto> {
        val now = System.currentTimeMillis()
        proPlayersMem?.takeIf { now - proPlayersLoadedAt <= CacheTtl.PRO_PLAYERS_MS }?.let { return it }
        return proPlayersMutex.withLock {
            val ts = System.currentTimeMillis()
            proPlayersMem?.takeIf { ts - proPlayersLoadedAt <= CacheTtl.PRO_PLAYERS_MS }
                ?.let { return@withLock it }
            val ser = ListSerializer(ProPlayerDto.serializer())
            val list = runCatching {
                cache.getOrFetch(KEY_PRO_PLAYERS, CacheTtl.PRO_PLAYERS_MS, ser) {
                    api.getProPlayers()
                }
            }.getOrDefault(proPlayersMem.orEmpty())
            if (list.isNotEmpty()) {
                proPlayersMem = list
                proPlayersLoadedAt = ts
            }
            list
        }
    }

    suspend fun getProPlayersById(): Map<Long, ProPlayerDto> =
        getProPlayers()
            .mapNotNull { dto -> dto.accountId?.let { it to dto } }
            .toMap()

    suspend fun getProNamesByAccount(): Map<Long, String> =
        getProPlayers()
            .mapNotNull { dto ->
                val id = dto.accountId ?: return@mapNotNull null
                val nick = dto.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                id to nick
            }
            .toMap()

    suspend fun getProTeams(): List<TeamDto> {
        val now = System.currentTimeMillis()
        proTeamsMem?.takeIf { now - proTeamsLoadedAt <= CacheTtl.PRO_TEAMS_MS }?.let { return it }
        return proTeamsMutex.withLock {
            val ts = System.currentTimeMillis()
            proTeamsMem?.takeIf { ts - proTeamsLoadedAt <= CacheTtl.PRO_TEAMS_MS }
                ?.let { return@withLock it }
            val ser = ListSerializer(TeamDto.serializer())
            val list = runCatching {
                cache.getOrFetch(KEY_PRO_TEAMS, CacheTtl.PRO_TEAMS_MS, ser) {
                    api.getTeams(0)
                }
            }.getOrDefault(proTeamsMem.orEmpty())
            if (list.isNotEmpty()) {
                proTeamsMem = list
                proTeamsLoadedAt = ts
            }
            list
        }
    }

    companion object {
        private const val KEY_PRO_PLAYERS = "ref:pro_players:v1"
        private const val KEY_PRO_TEAMS = "ref:pro_teams:v1"
    }
}
