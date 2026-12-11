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
    private data class CachedLogo(val url: String?, val cachedAt: Long)

    private val logos = ConcurrentHashMap<Long, CachedLogo>()
    private val locks = ConcurrentHashMap<Long, Mutex>()

    suspend fun get(teamId: Long?): String? {
        val id = teamId?.takeIf { it > 0 } ?: return null
        val now = System.currentTimeMillis()
        logos[id]?.takeIf { !it.isExpired(now) }?.let { return it.url }

        val idLock = locks.computeIfAbsent(id) { Mutex() }
        return idLock.withLock {
            val currentTime = System.currentTimeMillis()
            logos[id]?.takeIf { !it.isExpired(currentTime) }?.let { return@withLock it.url }
            val url = withContext(Dispatchers.IO) {
                runCatching { api.getTeam(id).logoUrl }.getOrNull()
                    ?.takeIf { it.startsWith("http", ignoreCase = true) }
            }
            logos[id] = CachedLogo(url = url, cachedAt = currentTime)
            url
        }
    }

    suspend fun resolveMany(teamIds: Collection<Long>): Map<Long, String> = coroutineScope {
        teamIds.filter { it > 0 }.distinct().map { id ->
            async { id to runCatching { get(id) }.getOrNull() }
        }.awaitAll().mapNotNull { (id, url) -> url?.let { id to it } }.toMap()
    }

    private fun CachedLogo.isExpired(nowMs: Long): Boolean {
        val ttl = if (url != null) HIT_TTL_MS else MISS_TTL_MS
        return nowMs - cachedAt > ttl
    }

    companion object {
        private const val HIT_TTL_MS = 24L * 60 * 60_000
        private const val MISS_TTL_MS = 30L * 60_000
    }
}
