package com.evati.part4.offline

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Room database backing Evati Part 4's offline safety map markers and region metadata.
 */
@Database(
    entities = [
        CachedServiceEntity::class,
        CachedHotspotEntity::class,
        CachedIncidentEntity::class,
        OfflineRegionMetaEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SafetyCacheDatabase : RoomDatabase() {

    abstract fun safetyCacheDao(): SafetyCacheDao

    companion object {
        private const val DATABASE_NAME = "evati_part4_safety_cache.db"

        @Volatile
        private var instance: SafetyCacheDatabase? = null

        fun getInstance(context: Context): SafetyCacheDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SafetyCacheDatabase::class.java,
                    DATABASE_NAME
                ).build().also { instance = it }
            }
        }
    }
}
