package com.evati.part1.history

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [JourneyEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class EvatiLocalDatabase : RoomDatabase() {
    abstract fun journeyDao(): JourneyDao

    companion object {
        @Volatile
        private var instance: EvatiLocalDatabase? = null

        fun getInstance(context: Context): EvatiLocalDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    EvatiLocalDatabase::class.java,
                    "evati_part1.db",
                ).build().also { instance = it }
            }
    }
}
