package com.evati.offline

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Room database backing Evati's offline safety map markers and region metadata.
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
        private const val DATABASE_NAME = "evati_safety_cache.db"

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
