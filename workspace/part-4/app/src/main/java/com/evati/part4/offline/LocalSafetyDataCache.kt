package com.evati.part4.offline

import android.content.Context
import com.evati.part4.model.HotspotPoint
import com.evati.part4.model.IncidentSeverity
import com.evati.part4.model.MapServicePin
import com.evati.part4.model.RecentIncidentPin
import com.evati.part4.model.ServiceCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Snapshot of locally cached safety map data and the timestamp of the last successful sync.
 */
data class CachedSafetySnapshot(
    val services: List<MapServicePin>,
    val hotspots: List<HotspotPoint>,
    val incidents: List<RecentIncidentPin>,
    val syncedAtMs: Long
)

/**
 * Repository wrapping [SafetyCacheDao] to persist and observe offline safety pins,
 * accident hotspots, and recent emergency incidents.
 */
class LocalSafetyDataCache(private val dao: SafetyCacheDao) {

    constructor(context: Context) : this(
        SafetyCacheDatabase.getInstance(context).safetyCacheDao()
    )

    /**
     * Atomically replaces the locally cached safety dataset with the latest snapshot.
     */
    suspend fun saveSnapshot(
        services: List<MapServicePin>,
        hotspots: List<HotspotPoint>,
        incidents: List<RecentIncidentPin>,
        syncedAtMs: Long = System.currentTimeMillis()
    ) {
        dao.replaceSafetySnapshot(
            services = services.map { it.toEntity(syncedAtMs) },
            hotspots = hotspots.map { it.toEntity(syncedAtMs) },
            incidents = incidents.map { it.toEntity(syncedAtMs) }
        )
    }

    /**
     * Loads the latest cached safety snapshot from Room for immediate offline fallback.
     */
    suspend fun loadSnapshot(): CachedSafetySnapshot {
        val serviceEntities = dao.getAllServices()
        val hotspotEntities = dao.getAllHotspots()
        val incidentEntities = dao.getAllIncidents()
        return buildSnapshot(serviceEntities, hotspotEntities, incidentEntities)
    }

    /**
     * Emits an updated [CachedSafetySnapshot] whenever any safety cache table changes.
     */
    fun observeSnapshot(): Flow<CachedSafetySnapshot> {
        return combine(
            dao.observeServices(),
            dao.observeHotspots(),
            dao.observeIncidents()
        ) { serviceEntities, hotspotEntities, incidentEntities ->
            buildSnapshot(serviceEntities, hotspotEntities, incidentEntities)
        }
    }

    /**
     * Clears all locally cached safety pins, hotspots, incidents, and offline region records.
     */
    suspend fun clearCache() {
        dao.clearAllSafetyData()
    }

    private fun buildSnapshot(
        serviceEntities: List<CachedServiceEntity>,
        hotspotEntities: List<CachedHotspotEntity>,
        incidentEntities: List<CachedIncidentEntity>
    ): CachedSafetySnapshot {
        val latestSync = maxOf(
            serviceEntities.maxOfOrNull { it.syncedAtMs } ?: 0L,
            hotspotEntities.maxOfOrNull { it.syncedAtMs } ?: 0L,
            incidentEntities.maxOfOrNull { it.syncedAtMs } ?: 0L
        )
        return CachedSafetySnapshot(
            services = serviceEntities.map { it.toDomain() },
            hotspots = hotspotEntities.map { it.toDomain() },
            incidents = incidentEntities.map { it.toDomain() },
            syncedAtMs = latestSync
        )
    }

    private companion object {
        const val LIST_SEPARATOR = "\u001F"

        fun MapServicePin.toEntity(syncedAtMs: Long) = CachedServiceEntity(
            id = id,
            name = name,
            category = category.name,
            latitude = latitude,
            longitude = longitude,
            contactNumber = contactNumber,
            servicesOfferedSerialized = servicesOffered.joinToString(LIST_SEPARATOR),
            address = address,
            verified = verified,
            syncedAtMs = syncedAtMs
        )

        fun CachedServiceEntity.toDomain() = MapServicePin(
            id = id,
            name = name,
            category = ServiceCategory.entries.firstOrNull { it.name == category }
                ?: ServiceCategory.EMERGENCY_SERVICE,
            latitude = latitude,
            longitude = longitude,
            contactNumber = contactNumber,
            servicesOffered = if (servicesOfferedSerialized.isBlank()) {
                emptyList()
            } else {
                servicesOfferedSerialized.split(LIST_SEPARATOR).filter { it.isNotEmpty() }
            },
            address = address,
            verified = verified
        )

        fun HotspotPoint.toEntity(syncedAtMs: Long) = CachedHotspotEntity(
            id = id,
            latitude = latitude,
            longitude = longitude,
            incidentCount = incidentCount,
            riskScore = riskScore,
            areaLabel = areaLabel,
            lastUpdatedMs = lastUpdatedMs,
            syncedAtMs = syncedAtMs
        )

        fun CachedHotspotEntity.toDomain() = HotspotPoint(
            id = id,
            latitude = latitude,
            longitude = longitude,
            incidentCount = incidentCount,
            riskScore = riskScore,
            areaLabel = areaLabel,
            lastUpdatedMs = lastUpdatedMs
        )

        fun RecentIncidentPin.toEntity(syncedAtMs: Long) = CachedIncidentEntity(
            id = id,
            title = title,
            description = description,
            latitude = latitude,
            longitude = longitude,
            reportedAtMs = reportedAtMs,
            severity = severity.name,
            syncedAtMs = syncedAtMs
        )

        fun CachedIncidentEntity.toDomain() = RecentIncidentPin(
            id = id,
            title = title,
            description = description,
            latitude = latitude,
            longitude = longitude,
            reportedAtMs = reportedAtMs,
            severity = IncidentSeverity.entries.firstOrNull { it.name == severity }
                ?: IncidentSeverity.HIGH
        )
    }
}
