package com.evati.part1.history

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.evati.part1.model.JourneyOutcome
import com.evati.part1.model.JourneyRecord

@Entity(tableName = "journey_records")
data class JourneyEntity(
    @PrimaryKey val journeyId: String,
    val driverUid: String,
    val vehicleId: String,
    val vehicleLabel: String,
    val startLocationName: String,
    val startLat: Double,
    val startLng: Double,
    val endLocationName: String,
    val endLat: Double,
    val endLng: Double,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val distanceKm: Double,
    val durationMinutes: Long,
    val avgSpeedKmh: Double,
    val maxSpeedKmh: Double,
    val status: String,
    val syncedToCloud: Boolean,
) {
    fun toDomain(): JourneyRecord = JourneyRecord(
        journeyId = journeyId,
        driverUid = driverUid,
        vehicleId = vehicleId,
        vehicleLabel = vehicleLabel,
        startLocationName = startLocationName,
        startLat = startLat,
        startLng = startLng,
        endLocationName = endLocationName,
        endLat = endLat,
        endLng = endLng,
        startedAtEpochMs = startedAtEpochMs,
        endedAtEpochMs = endedAtEpochMs,
        distanceKm = distanceKm,
        durationMinutes = durationMinutes,
        avgSpeedKmh = avgSpeedKmh,
        maxSpeedKmh = maxSpeedKmh,
        status = runCatching { JourneyOutcome.valueOf(status) }.getOrDefault(JourneyOutcome.COMPLETED),
        syncedToCloud = syncedToCloud,
    )

    companion object {
        fun fromDomain(record: JourneyRecord): JourneyEntity = JourneyEntity(
            journeyId = record.journeyId,
            driverUid = record.driverUid,
            vehicleId = record.vehicleId,
            vehicleLabel = record.vehicleLabel,
            startLocationName = record.startLocationName,
            startLat = record.startLat,
            startLng = record.startLng,
            endLocationName = record.endLocationName,
            endLat = record.endLat,
            endLng = record.endLng,
            startedAtEpochMs = record.startedAtEpochMs,
            endedAtEpochMs = record.endedAtEpochMs,
            distanceKm = record.distanceKm,
            durationMinutes = record.durationMinutes,
            avgSpeedKmh = record.avgSpeedKmh,
            maxSpeedKmh = record.maxSpeedKmh,
            status = record.status.name,
            syncedToCloud = record.syncedToCloud,
        )
    }
}
