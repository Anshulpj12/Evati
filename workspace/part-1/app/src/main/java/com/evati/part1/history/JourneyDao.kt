package com.evati.part1.history

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface JourneyDao {
    @Query("SELECT * FROM journey_records WHERE driverUid = :driverUid ORDER BY startedAtEpochMs DESC")
    fun observeJourneys(driverUid: String): Flow<List<JourneyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<JourneyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: JourneyEntity)

    @Query("UPDATE journey_records SET syncedToCloud = 1 WHERE journeyId = :journeyId")
    suspend fun markSynced(journeyId: String)

    @Query("SELECT COUNT(*) FROM journey_records WHERE driverUid = :driverUid")
    suspend fun countForDriver(driverUid: String): Int
}
