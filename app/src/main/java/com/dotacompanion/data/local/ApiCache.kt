package com.dotacompanion.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Entity(tableName = "api_cache")
data class ApiCacheEntity(
    @PrimaryKey val cacheKey: String,
    val payload: String,
    val updatedAt: Long,
)

@Dao
interface ApiCacheDao {
    @Query("SELECT * FROM api_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): ApiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ApiCacheEntity)

    @Query("DELETE FROM api_cache WHERE updatedAt < :threshold")
    suspend fun clearOlderThan(threshold: Long)

    @Query("DELETE FROM api_cache")
    suspend fun clearAll()
}

object CacheTtl {
    const val TOURNAMENTS_MS = 30L * 60_000
    const val TOURNAMENT_DETAIL_MS = 15L * 60_000
    const val LIVE_MS = 90_000L
    const val NEWS_MS = 20L * 60_000
    const val HEROES_MS = 24L * 60 * 60_000
    const val PRO_PLAYERS_MS = 6L * 60 * 60_000
}

@Singleton
class ApiCacheStore @Inject constructor(
    private val dao: ApiCacheDao,
    private val json: Json,
) {
    suspend fun <T> getFresh(key: String, ttlMs: Long, serializer: KSerializer<T>): T? {
        val row = dao.get(key) ?: return null
        if (System.currentTimeMillis() - row.updatedAt > ttlMs) return null
        return runCatching { json.decodeFromString(serializer, row.payload) }.getOrNull()
    }

    suspend fun <T> getStale(key: String, serializer: KSerializer<T>): T? {
        val row = dao.get(key) ?: return null
        return runCatching { json.decodeFromString(serializer, row.payload) }.getOrNull()
    }

    suspend fun <T> put(key: String, value: T, serializer: KSerializer<T>) {
        dao.upsert(
            ApiCacheEntity(
                cacheKey = key,
                payload = json.encodeToString(serializer, value),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun <T> getOrFetch(
        key: String,
        ttlMs: Long,
        serializer: KSerializer<T>,
        forceRefresh: Boolean = false,
        fetcher: suspend () -> T,
    ): T {
        if (!forceRefresh) {
            getFresh(key, ttlMs, serializer)?.let { return it }
        }
        return try {
            val fresh = fetcher()
            put(key, fresh, serializer)
            fresh
        } catch (e: Exception) {
            getStale(key, serializer) ?: throw e
        }
    }

    suspend fun prune(maxAgeMs: Long = 7L * 24 * 60 * 60_000) {
        dao.clearOlderThan(System.currentTimeMillis() - maxAgeMs)
    }
}

fun <T> listSerializer(item: KSerializer<T>): KSerializer<List<T>> = ListSerializer(item)
