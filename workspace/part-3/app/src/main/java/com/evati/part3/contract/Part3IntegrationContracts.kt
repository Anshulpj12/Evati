package com.evati.part3.contract

import com.evati.part3.model.AccidentHotspot
import com.evati.part3.model.EmergencyAlert
import com.evati.part3.model.EmergencyProvider
import com.evati.part3.model.TriggerSource
import kotlinx.coroutines.flow.Flow

/**
 * Integration request emitted by Part 2 (Crash Detection / Manual SOS) to trigger emergency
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
    val longitude: Double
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
    val dispatchedViaCloud: Boolean
)

/**
 * Contract exposed by Part 3 for Part 2 (Live Journey & Crash Detection) and Part 4 (MapLibre)
 * to trigger alerts and observe nearby active alerts, accident hotspots, and verified providers.
 */
interface EmergencyDispatchGateway {
    /**
     * Dispatches an emergency alert for the given [request].
     */
    suspend fun dispatchEmergencyAlert(request: EmergencyDispatchRequest): Result<EmergencyDispatchOutcome>

    /**
     * Streams active emergency alerts within [radiusKm] of ([latitude], [longitude]).
     */
    fun observeActiveAlertsNear(
        latitude: Double,
        longitude: Double,
        radiusKm: Double = 2.0
    ): Flow<List<EmergencyAlert>>

    /**
     * Streams known accident hotspots within [radiusKm] of ([latitude], [longitude]).
     */
    fun observeHotspotsNear(
        latitude: Double,
        longitude: Double,
        radiusKm: Double = 100.0
    ): Flow<List<AccidentHotspot>>

    /**
     * Streams verified emergency providers within [radiusKm] of ([latitude], [longitude]).
     */
    fun observeVerifiedProvidersNear(
        latitude: Double,
        longitude: Double,
        radiusKm: Double = 100.0
    ): Flow<List<EmergencyProvider>>
}

/**
 * Contract for querying verified emergency providers around a given coordinate.
 */
interface ProviderDirectoryGateway {
    /**
     * Returns verified emergency providers within [radiusKm], sorted ascending by distance.
     */
    suspend fun getVerifiedProvidersInRadius(
        latitude: Double,
        longitude: Double,
        radiusKm: Double = 100.0
    ): Result<List<EmergencyProvider>>
}

/**
 * Contract for synchronizing live driver location and FCM push readiness during active journeys.
 */
interface UserLocationSyncGateway {
    /**
     * Updates the user's live geohashed coordinates, journey activity flag, and optional FCM token.
     */
    suspend fun updateLiveUserLocation(
        uid: String,
        latitude: Double,
        longitude: Double,
        isJourneyActive: Boolean,
        acceptsProximityAlerts: Boolean = true,
        fcmToken: String = ""
    ): Result<Unit>
}
