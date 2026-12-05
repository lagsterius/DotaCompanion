package com.dotacompanion.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(tableName = "cached_news")
data class NewsCacheEntity(
    @PrimaryKey val id: String,
    val title: String,
    val summary: String?,
    val url: String,
    val publishedAt: Long,
    val sourceId: String,
    val cachedAt: Long,
)

@Dao
interface NewsCacheDao {
    @Query("SELECT * FROM cached_news ORDER BY publishedAt DESC LIMIT 100")
    suspend fun getAll(): List<NewsCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<NewsCacheEntity>)

    @Query("DELETE FROM cached_news WHERE cachedAt < :threshold")
    suspend fun clearOlderThan(threshold: Long)
}

@Database(
    entities = [NewsCacheEntity::class, ApiCacheEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun newsCacheDao(): NewsCacheDao
    abstract fun apiCacheDao(): ApiCacheDao
}
