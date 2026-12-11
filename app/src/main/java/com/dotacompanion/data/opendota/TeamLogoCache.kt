package com.dotacompanion.data.opendota

import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Resolves durable team logo URLs (OpenDota `logo_url` with Steam UGC hash).
 * Persists resolved URLs in [ApiCacheStore] so cold starts do not re-query `/teams/{id}`.
 */
@Singleton
class TeamLogoCache @Inject constructor(
    private val api: OpenDotaApi,
    private val cache: ApiCacheStore,
) {
    private data class CachedLogo(val url: String?, val cachedAt: Long)

    private val logos = ConcurrentHashMap<Long, CachedLogo>()
    private val locks = ConcurrentHashMap<Long, Mutex>()
    private val hydrated = AtomicBoolean(false)
    private val persistLock = Mutex()
    private val mapSerializer = MapSerializer(Long.serializer(), String.serializer())

    private suspend fun ensureHydrated() {
        if (hydrated.get()) return
        persistLock.withLock {
            if (hydrated.get()) return@withLock
            val stored = runCatching {
                cache.getFresh(CACHE_KEY, CacheTtl.LOGO_MAP_MS, mapSerializer)
                    ?: cache.getStale(CACHE_KEY, mapSerializer)
            }.getOrNull().orEmpty()
            val now = System.currentTimeMillis()
            stored.forEach { (id, url) ->
                logos.putIfAbsent(id, CachedLogo(url = url, cachedAt = now))
            }
            hydrated.set(true)
        }
    }

    private suspend fun persistSnapshot() {
        persistLock.withLock {
            val snapshot = logos.entries
                .mapNotNull { (id, entry) -> entry.url?.let { id to it } }
                .toMap()
            if (snapshot.isNotEmpty()) {
                runCatching { cache.put(CACHE_KEY, snapshot, mapSerializer) }
            }
        }
    }

    suspend fun get(teamId: Long?): String? {
        val id = teamId?.takeIf { it > 0 } ?: return null
        ensureHydrated()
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
            if (url != null) {
                persistSnapshot()
            }
            url
        }
    }

    suspend fun resolveMany(teamIds: Collection<Long>): Map<Long, String> = coroutineScope {
        ensureHydrated()
        teamIds.filter { it > 0 }.distinct().map { id ->
            async { id to runCatching { get(id) }.getOrNull() }
        }.awaitAll().mapNotNull { (id, url) -> url?.let { id to it } }.toMap()
    }

    private fun CachedLogo.isExpired(nowMs: Long): Boolean {
        val ttl = if (url != null) HIT_TTL_MS else MISS_TTL_MS
        return nowMs - cachedAt > ttl
    }

    companion object {
        private const val CACHE_KEY = "ref:team_logos:v1"
        private const val HIT_TTL_MS = 24L * 60 * 60_000
        private const val MISS_TTL_MS = 30L * 60_000
    }
}
