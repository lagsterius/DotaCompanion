package com.dotacompanion.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Entity(tableName = "api_cache")
data class ApiCacheEntity(
    @PrimaryKey val cacheKey: String,
    val payload: String,
    val updatedAt: Long,
    val immutable: Boolean = false,
)

@Dao
interface ApiCacheDao {
    @Query("SELECT * FROM api_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): ApiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ApiCacheEntity)

    @Query("DELETE FROM api_cache WHERE immutable = 0 AND updatedAt < :threshold")
    suspend fun clearOlderThan(threshold: Long)

    @Query("DELETE FROM api_cache")
    suspend fun clearAll()
}

object CacheTtl {
    const val TOURNAMENTS_MS = 30L * 60_000
    const val TOURNAMENT_DETAIL_MS = 15L * 60_000
    /** Finished / immutable payloads — keep indefinitely (prune skips these rows). */
    const val IMMUTABLE_MS = 3650L * 24 * 60 * 60_000
    const val LIVE_MS = 90_000L
    const val NEWS_MS = 20L * 60_000
    const val HEROES_MS = 7L * 24 * 60 * 60_000
    const val ITEMS_MS = 7L * 24 * 60 * 60_000
    const val PATCHES_MS = 7L * 24 * 60 * 60_000
    const val LEADERBOARD_MS = 6L * 60 * 60_000
    const val PRO_MATCHES_MS = 30L * 60_000
    const val PRO_PLAYERS_MS = 6L * 60 * 60_000
    const val PRO_TEAMS_MS = 6L * 60 * 60_000
    const val MATCH_DETAIL_MS = 15L * 60_000
    const val TEAM_DETAIL_MS = 45L * 60_000
    const val PLAYER_DETAIL_MS = 45L * 60_000
    const val LOGO_MAP_MS = 7L * 24 * 60 * 60_000
    const val TRANSLATIONS_MS = 30L * 24 * 60 * 60_000
}

@Singleton
class ApiCacheStore @Inject constructor(
    private val dao: ApiCacheDao,
    private val json: Json,
) {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, Deferred<Any?>>()

    suspend fun <T> getFresh(key: String, ttlMs: Long, serializer: KSerializer<T>): T? {
        val row = dao.get(key) ?: return null
        if (!row.immutable && System.currentTimeMillis() - row.updatedAt > ttlMs) return null
        return runCatching { json.decodeFromString(serializer, row.payload) }.getOrNull()
    }

    suspend fun <T> getStale(key: String, serializer: KSerializer<T>): T? {
        val row = dao.get(key) ?: return null
        return runCatching { json.decodeFromString(serializer, row.payload) }.getOrNull()
    }

    suspend fun <T> put(
        key: String,
        value: T,
        serializer: KSerializer<T>,
        immutable: Boolean = false,
    ) {
        dao.upsert(
            ApiCacheEntity(
                cacheKey = key,
                payload = json.encodeToString(serializer, value),
                updatedAt = System.currentTimeMillis(),
                immutable = immutable,
            ),
        )
    }

    /**
     * Fetches with in-flight coalescing so parallel callers for the same [key]
     * share a single network call. Falls back to stale cache on failure.
     */
    suspend fun <T> getOrFetch(
        key: String,
        ttlMs: Long,
        serializer: KSerializer<T>,
        forceRefresh: Boolean = false,
        immutable: Boolean = false,
        fetcher: suspend () -> T,
    ): T {
        if (!forceRefresh) {
            getFresh(key, ttlMs, serializer)?.let { return it }
        }
        return try {
            coalescedFetch(key, serializer, immutable, fetcher)
        } catch (e: Exception) {
            getStale(key, serializer) ?: throw e
        }
    }

    /**
     * Stale-While-Revalidate: returns fresh data if valid; if expired but stale data exists,
     * returns stale immediately and refreshes in the background (deduplicated by [key]).
     */
    suspend fun <T> getStaleOrFetch(
        key: String,
        ttlMs: Long,
        serializer: KSerializer<T>,
        forceRefresh: Boolean = false,
        immutable: Boolean = false,
        fetcher: suspend () -> T,
    ): T {
        if (!forceRefresh) {
            getFresh(key, ttlMs, serializer)?.let { return it }
            getStale(key, serializer)?.let { stale ->
                if (!inFlight.containsKey(key)) {
                    bgScope.launch {
                        runCatching { coalescedFetch(key, serializer, immutable, fetcher) }
                    }
                }
                return stale
            }
        }
        return getOrFetch(key, ttlMs, serializer, forceRefresh, immutable, fetcher)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> coalescedFetch(
        key: String,
        serializer: KSerializer<T>,
        immutable: Boolean,
        fetcher: suspend () -> T,
    ): T {
        val deferred = inFlight.computeIfAbsent(key) {
            bgScope.async {
                try {
                    val fresh = fetcher()
                    put(key, fresh, serializer, immutable = immutable)
                    fresh
                } finally {
                    inFlight.remove(key)
                }
            }
        }
        return deferred.await() as T
    }

    suspend fun prune(maxAgeMs: Long = 90L * 24 * 60 * 60_000) {
        // Keep immutable/past payloads; only drop old ephemeral rows.
        dao.clearOlderThan(System.currentTimeMillis() - maxAgeMs)
    }

    /** Never-expiring read for past/immutable data (falls back to any stored row). */
    suspend fun <T> getImmutable(key: String, serializer: KSerializer<T>): T? = getStale(key, serializer)
}

fun <T> listSerializer(item: KSerializer<T>): KSerializer<List<T>> = ListSerializer(item)
