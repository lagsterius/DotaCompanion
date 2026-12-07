package com.dotacompanion.data.opendota

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Resolves durable team logo URLs (OpenDota `logo_url` with Steam UGC hash).
 * Bare Valve CDN `/team_logos/{id}.png` 404s for many modern teams.
 */
@Singleton
class TeamLogoCache @Inject constructor(
    private val api: OpenDotaApi,
) {
    private val logos = ConcurrentHashMap<Long, String?>()
    private val lock = Mutex()

    suspend fun get(teamId: Long?): String? {
        val id = teamId?.takeIf { it > 0 } ?: return null
        logos[id]?.let { return it }
        return lock.withLock {
            logos[id]?.let { return@withLock it }
            val url = withContext(Dispatchers.IO) {
                runCatching { api.getTeam(id).logoUrl }.getOrNull()
                    ?.takeIf { it.startsWith("http") }
            }
            logos[id] = url
            url
        }
    }

    suspend fun resolveMany(teamIds: Collection<Long>): Map<Long, String> = coroutineScope {
        teamIds.filter { it > 0 }.distinct().map { id ->
            async { id to get(id) }
        }.awaitAll().mapNotNull { (id, url) -> url?.let { id to it } }.toMap()
    }
}
