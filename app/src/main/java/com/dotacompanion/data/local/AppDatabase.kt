package com.dotacompanion.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ApiCacheEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun apiCacheDao(): ApiCacheDao
}
