package com.evati.part1.model

enum class JourneyOutcome(val label: String) {
    ACTIVE("Active"),
    COMPLETED("Completed"),
    SOS_TRIGGERED("SOS Triggered"),
}

/**
 * Completed or active driver journey stored locally in Room and synced to
 * Cloud Firestore under `journeys/{journeyId}`.
 */
data class JourneyRecord(
    val journeyId: String = "",
    val driverUid: String = "",
    val vehicleId: String = "",
    val vehicleLabel: String = "",
    val startLocationName: String = "",
    val startLat: Double = 0.0,
    val startLng: Double = 0.0,
    val endLocationName: String = "",
    val endLat: Double = 0.0,
    val endLng: Double = 0.0,
    val startedAtEpochMs: Long = 0L,
    val endedAtEpochMs: Long = 0L,
    val distanceKm: Double = 0.0,
    val durationMinutes: Long = 0L,
    val avgSpeedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val status: JourneyOutcome = JourneyOutcome.COMPLETED,
    val syncedToCloud: Boolean = false,
)
