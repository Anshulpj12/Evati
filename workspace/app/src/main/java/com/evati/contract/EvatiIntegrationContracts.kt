package com.evati.contract

import com.evati.model.AccidentHotspot
import com.evati.model.DriverProfile
import com.evati.model.EmergencyAlert
import com.evati.model.EmergencyProvider
import com.evati.model.HotspotPoint
import com.evati.model.JourneyRecord
import com.evati.model.MapServicePin
import com.evati.model.RecentIncidentPin
import com.evati.model.SafetyState
import com.evati.model.TriggerSource
import com.evati.model.Vehicle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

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

/**
 * Live GPS/speed telemetry snapshot emitted by the foreground monitoring service
 * for the Home Dashboard and Safety Map.
 */
data class JourneyTelemetrySnapshot(
    val journeyId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val bearingDegrees: Float = 0f,
    val speedKmh: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val timestampMs: Long = 0L,
    val safetyState: SafetyState = SafetyState.IDLE,
    val isBackgroundServiceRunning: Boolean = false,
)

interface JourneyTelemetryBridge {
    val currentSpeedKmh: StateFlow<Double>
    val isBackgroundServiceRunning: StateFlow<Boolean>
    val telemetrySnapshot: StateFlow<JourneyTelemetrySnapshot>
}

/**
 * Integration request emitted by crash detection or manual SOS to trigger emergency
 * hospital routing and nearby user proximity fan-out.
 */
data class EmergencyDispatchRequest(
    val driverUid: String,
    val driverName: String,
    val driverPhone: String,
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val vehicleId: String = "",
    val vehicleModel: String = "",
    val vehiclePlate: String = "",
    val vehicleType: String = "",
    val vehicleColor: String = "",
    val triggerSource: TriggerSource = TriggerSource.MANUAL_SOS,
    val speedBeforeDropKmh: Double = 0.0,
    val speedAfterDropKmh: Double = 0.0,
    val latitude: Double,
    val longitude: Double,
)

/**
 * Result returned after dispatching an emergency alert, including nearest assigned hospital
 * and nearby alert count.
 */
data class EmergencyDispatchOutcome(
    val alert: EmergencyAlert,
    val nearestHospital: EmergencyProvider?,
    val nearestHospitalDistanceKm: Double?,
    val nearbyNotifiedUserCount: Int,
    val dispatchedViaCloud: Boolean,
)

fun interface SosDispatchListener {
    suspend fun onSosTriggered(request: EmergencyDispatchRequest): Result<Unit>
}

/**
 * Builds an [EmergencyDispatchRequest] from active driver/vehicle context and crash telemetry.
 */
fun buildEmergencyDispatchRequest(
    driver: DriverProfile?,
    vehicle: Vehicle?,
    triggerSource: TriggerSource,
    speedBeforeDropKmh: Double,
    speedAfterDropKmh: Double,
    latitude: Double,
    longitude: Double,
    fallbackDriverUid: String = "",
): EmergencyDispatchRequest = EmergencyDispatchRequest(
    driverUid = driver?.uid.orEmpty().ifEmpty { fallbackDriverUid },
    driverName = driver?.fullName.orEmpty(),
    driverPhone = driver?.phoneNumber.orEmpty(),
    emergencyContactPhone = driver?.emergencyContactPhone.orEmpty(),
    bloodGroup = driver?.bloodGroup.orEmpty(),
    vehicleId = vehicle?.vehicleId.orEmpty(),
    vehicleModel = vehicle?.model.orEmpty(),
    vehiclePlate = vehicle?.plateNumber.orEmpty(),
    vehicleType = vehicle?.vehicleType?.name.orEmpty(),
    vehicleColor = vehicle?.color.orEmpty(),
    triggerSource = triggerSource,
    speedBeforeDropKmh = speedBeforeDropKmh,
    speedAfterDropKmh = speedAfterDropKmh,
    latitude = latitude,
    longitude = longitude,
)

interface EmergencyDispatchGateway {
    suspend fun dispatchEmergencyAlert(request: EmergencyDispatchRequest): Result<EmergencyDispatchOutcome>
    fun observeActiveAlertsNear(latitude: Double, longitude: Double, radiusKm: Double = 2.0): Flow<List<EmergencyAlert>>
    fun observeHotspotsNear(latitude: Double, longitude: Double, radiusKm: Double = 100.0): Flow<List<AccidentHotspot>>
    fun observeVerifiedProvidersNear(latitude: Double, longitude: Double, radiusKm: Double = 100.0): Flow<List<EmergencyProvider>>
}

interface ProviderDirectoryGateway {
    suspend fun getVerifiedProvidersInRadius(latitude: Double, longitude: Double, radiusKm: Double = 100.0): Result<List<EmergencyProvider>>
}

interface UserLocationSyncGateway {
    suspend fun updateLiveUserLocation(
        uid: String,
        latitude: Double,
        longitude: Double,
        isJourneyActive: Boolean,
        acceptsProximityAlerts: Boolean = true,
        fcmToken: String = "",
    ): Result<Unit>
}

object SafetyMapConstants {
    const val OPENFREEMAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    const val RECENT_ACCIDENT_HIGHLIGHT_KM = 2.0
    const val NEARBY_EMERGENCY_ALERT_KM = 10.0
    const val SAFETY_MAP_COVERAGE_KM = 100.0
}

data class SafetyLocationUpdate(
    val latitude: Double,
    val longitude: Double,
    val bearingDegrees: Float = 0f,
    val speedKmh: Double = 0.0,
    val accuracyMeters: Float = 10f,
    val timestampMs: Long = System.currentTimeMillis(),
)

interface LiveDriverLocationFeed {
    val locationUpdates: StateFlow<SafetyLocationUpdate?>
}

interface SafetyMapDataFeed {
    val verifiedProviders: StateFlow<List<MapServicePin>>
    val hotspots: StateFlow<List<HotspotPoint>>
    val recentIncidents: StateFlow<List<RecentIncidentPin>>
}

interface SafetyMapHostActions {
    fun onBackClick() = Unit
    fun onCallEmergencyProvider(contactNumber: String) = Unit
    fun onTriggerManualSos() = Unit
}
