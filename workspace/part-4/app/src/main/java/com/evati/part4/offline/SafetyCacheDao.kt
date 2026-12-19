package com.evati.part4.offline

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Room entity persisting a verified safety/emergency service pin for offline use.
 */
@Entity(tableName = "cached_services")
data class CachedServiceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val contactNumber: String,
    val servicesOfferedSerialized: String,
    val address: String,
    val verified: Boolean,
    val syncedAtMs: Long
)

/**
 * Room entity persisting an accident-prone hotspot point for offline heatmap rendering.
 */
@Entity(tableName = "cached_hotspots")
data class CachedHotspotEntity(
    @PrimaryKey val id: String,
    val latitude: Double,
    val longitude: Double,
    val incidentCount: Int,
    val riskScore: Double,
    val areaLabel: String,
    val lastUpdatedMs: Long,
    val syncedAtMs: Long
)

/**
 * Room entity persisting a recent road incident or hazard alert for offline fallback.
 */
@Entity(tableName = "cached_incidents")
data class CachedIncidentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    val reportedAtMs: Long,
    val severity: String,
    val syncedAtMs: Long
)

/**
 * Room entity recording metadata for cached 100 km MapLibre offline tile regions.
 */
@Entity(tableName = "offline_region_meta")
data class OfflineRegionMetaEntity(
    @PrimaryKey val regionId: Long,
    val regionName: String,
    val centerLatitude: Double,
    val centerLongitude: Double,
    val radiusKm: Double,
    val minZoom: Double,
    val maxZoom: Double,
    val completedResources: Long,
    val requiredResources: Long,
    val completedBytes: Long,
    val isComplete: Boolean,
    val updatedAtMs: Long
)

/**
 * Room DAO managing offline safety markers, hotspots, recent incidents, and tile region metadata.
 */
@Dao
interface SafetyCacheDao {

    @Query("SELECT * FROM cached_services")
    suspend fun getAllServices(): List<CachedServiceEntity>

    @Query("SELECT * FROM cached_services")
    fun observeServices(): Flow<List<CachedServiceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertServices(items: List<CachedServiceEntity>)

    @Query("DELETE FROM cached_services")
    suspend fun clearServices()

    @Query("SELECT * FROM cached_hotspots")
    suspend fun getAllHotspots(): List<CachedHotspotEntity>

    @Query("SELECT * FROM cached_hotspots")
    fun observeHotspots(): Flow<List<CachedHotspotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHotspots(items: List<CachedHotspotEntity>)

    @Query("DELETE FROM cached_hotspots")
    suspend fun clearHotspots()

    @Query("SELECT * FROM cached_incidents ORDER BY reportedAtMs DESC")
    suspend fun getAllIncidents(): List<CachedIncidentEntity>

    @Query("SELECT * FROM cached_incidents ORDER BY reportedAtMs DESC")
    fun observeIncidents(): Flow<List<CachedIncidentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIncidents(items: List<CachedIncidentEntity>)

    @Query("DELETE FROM cached_incidents")
    suspend fun clearIncidents()

    @Query("SELECT * FROM offline_region_meta ORDER BY updatedAtMs DESC")
    suspend fun getAllRegionMeta(): List<OfflineRegionMetaEntity>

    @Query("SELECT * FROM offline_region_meta ORDER BY updatedAtMs DESC")
    fun observeRegionMeta(): Flow<List<OfflineRegionMetaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegionMeta(meta: OfflineRegionMetaEntity)

    @Query("DELETE FROM offline_region_meta WHERE regionId = :regionId")
    suspend fun deleteRegionMeta(regionId: Long)

    @Query("DELETE FROM offline_region_meta")
    suspend fun clearRegionMeta()

    @Transaction
    suspend fun replaceSafetySnapshot(
        services: List<CachedServiceEntity>,
        hotspots: List<CachedHotspotEntity>,
        incidents: List<CachedIncidentEntity>
    ) {
        clearServices()
        clearHotspots()
        clearIncidents()
        if (services.isNotEmpty()) insertServices(services)
        if (hotspots.isNotEmpty()) insertHotspots(hotspots)
        if (incidents.isNotEmpty()) insertIncidents(incidents)
    }

    @Transaction
    suspend fun clearAllSafetyData() {
        clearServices()
        clearHotspots()
        clearIncidents()
        clearRegionMeta()
    }
}
