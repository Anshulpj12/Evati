package com.evati.part2.contract

import kotlinx.coroutines.flow.StateFlow

/**
 * Isolated mirror of Part 1 models and integration contracts (`com.evati.part1.model` and
 * `com.evati.part1.contract`). Kept inside `workspace/part-2` with identical names, types,
 * default values, and field ordering so Part 2 compiles standalone and swaps cleanly at merge.
 */
data class DriverProfile(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val licenseNumber: String = "",
    val activeVehicleId: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

enum class VehicleType(val displayName: String) {
    CAR("Car"),
    BIKE("Motorcycle / Scooter"),
    TRUCK("Truck / Commercial"),
    OTHER("Other"),
}

data class Vehicle(
    val vehicleId: String = "",
    val driverUid: String = "",
    val model: String = "",
    val plateNumber: String = "",
    val vehicleType: VehicleType = VehicleType.CAR,
    val color: String = "",
    val isActive: Boolean = false,
)

enum class JourneyOutcome(val label: String) {
    ACTIVE("Active"),
    COMPLETED("Completed"),
    SOS_TRIGGERED("SOS Triggered"),
}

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

enum class SafetyState(val label: String, val description: String) {
    IDLE("Monitoring Off", "Activate Journey Mode before starting your trip."),
    JOURNEY_ACTIVE("Journey Monitoring Active", "Speed & location monitoring ready."),
    TIMER_COUNTDOWN("Safety Check Active", "Confirm safety before emergency alert triggers."),
    SOS_DISPATCHED("Emergency Alert Sent", "Nearby hospital and users notified."),
}

data class SafetyOverview(
    val safetyState: SafetyState = SafetyState.IDLE,
    val activeJourneyId: String? = null,
    val activeJourneyStartedAtMs: Long? = null,
    val currentSpeedKmh: Double = 0.0,
    val gpsReady: Boolean = true,
    val offlineMapCached: Boolean = false,
)

interface JourneyLifecycleListener {
    fun onJourneyModeActivated(journeyId: String, driverUid: String, vehicleId: String)
    fun onJourneyModeStopped(journeyId: String)
}

interface DriverAlertContextProvider {
    fun getActiveDriverProfile(): DriverProfile?
    fun getActiveVehicle(): Vehicle?
}

interface JourneyHistorySink {
    suspend fun saveCompletedJourney(record: JourneyRecord)
}

interface JourneyTelemetryBridge {
    val currentSpeedKmh: StateFlow<Double>
    val isBackgroundServiceRunning: StateFlow<Boolean>
}
