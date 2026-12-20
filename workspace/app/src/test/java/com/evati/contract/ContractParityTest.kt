package com.evati.contract

import com.evati.model.DriverProfile
import com.evati.model.SafetyOverview
import com.evati.model.SafetyState
import com.evati.model.TriggerSource
import com.evati.model.Vehicle
import com.evati.model.VehicleType
import com.evati.ui.JourneyTelemetryState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Modifier

class ContractParityTest {

    private fun declaredInstanceFieldNames(clazz: Class<*>): List<String> =
        clazz.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }
            .map { it.name }

    @Test
    fun emergencyDispatchRequest_matchesCanonicalFieldsAndOrder() {
        val expectedFields = listOf(
            "driverUid",
            "driverName",
            "driverPhone",
            "emergencyContactPhone",
            "bloodGroup",
            "vehicleId",
            "vehicleModel",
            "vehiclePlate",
            "vehicleType",
            "vehicleColor",
            "triggerSource",
            "speedBeforeDropKmh",
            "speedAfterDropKmh",
            "latitude",
            "longitude",
        )
        assertEquals(expectedFields, declaredInstanceFieldNames(EmergencyDispatchRequest::class.java))
    }

    @Test
    fun triggerSource_andSafetyState_matchCanonicalEnumNames() {
        assertEquals(
            listOf("AUTO_TIMER_EXPIRED", "MANUAL_SOS"),
            TriggerSource.entries.map { it.name },
        )
        assertEquals(
            listOf("IDLE", "JOURNEY_ACTIVE", "TIMER_COUNTDOWN", "SOS_DISPATCHED"),
            SafetyState.entries.map { it.name },
        )
    }

    @Test
    fun journeyTelemetrySnapshot_matchesCanonicalFieldsAndMapping() {
        val expectedFields = listOf(
            "journeyId",
            "latitude",
            "longitude",
            "bearingDegrees",
            "speedKmh",
            "accuracyMeters",
            "timestampMs",
            "safetyState",
            "isBackgroundServiceRunning",
        )
        assertEquals(expectedFields, declaredInstanceFieldNames(JourneyTelemetrySnapshot::class.java))

        val uiState = JourneyTelemetryState(
            journeyId = "jny-42",
            isServiceRunning = true,
            safetyState = SafetyState.JOURNEY_ACTIVE,
            currentSpeedKmh = 64.5,
            latitude = 13.0827,
            longitude = 80.2707,
            bearingDegrees = 135f,
            accuracyMeters = 6.2f,
            lastFixTimestampMs = 123_456L,
        )
        val snapshot = uiState.toSnapshot()
        assertEquals("jny-42", snapshot.journeyId)
        assertEquals(13.0827, snapshot.latitude, 0.0)
        assertEquals(80.2707, snapshot.longitude, 0.0)
        assertEquals(135f, snapshot.bearingDegrees, 0.0f)
        assertEquals(64.5, snapshot.speedKmh, 0.0)
        assertEquals(6.2f, snapshot.accuracyMeters, 0.0f)
        assertEquals(123_456L, snapshot.timestampMs)
        assertEquals(SafetyState.JOURNEY_ACTIVE, snapshot.safetyState)
        assertEquals(true, snapshot.isBackgroundServiceRunning)
    }

    @Test
    fun unifiedModels_matchCanonicalFieldsAndOrder() {
        assertEquals(
            listOf(
                "uid",
                "fullName",
                "email",
                "phoneNumber",
                "emergencyContactName",
                "emergencyContactPhone",
                "bloodGroup",
                "licenseNumber",
                "activeVehicleId",
                "createdAtEpochMs",
                "updatedAtEpochMs",
            ),
            declaredInstanceFieldNames(DriverProfile::class.java),
        )
        assertEquals(
            listOf("vehicleId", "driverUid", "model", "plateNumber", "vehicleType", "color", "isActive"),
            declaredInstanceFieldNames(Vehicle::class.java),
        )
        assertEquals(
            listOf(
                "safetyState",
                "activeJourneyId",
                "activeJourneyStartedAtMs",
                "currentSpeedKmh",
                "gpsReady",
                "offlineMapCached",
            ),
            declaredInstanceFieldNames(SafetyOverview::class.java),
        )
    }

    @Test
    fun buildEmergencyDispatchRequest_usesFallbackUidWhenProfileMissing() {
        val request = buildEmergencyDispatchRequest(
            driver = null,
            vehicle = Vehicle(
                vehicleId = "veh-1",
                model = "Honda City",
                plateNumber = "TN01AB1234",
                vehicleType = VehicleType.CAR,
                color = "Silver",
            ),
            triggerSource = TriggerSource.MANUAL_SOS,
            speedBeforeDropKmh = 55.0,
            speedAfterDropKmh = 0.0,
            latitude = 13.0,
            longitude = 80.2,
            fallbackDriverUid = "uid-fallback",
        )
        assertEquals("uid-fallback", request.driverUid)
        assertEquals("veh-1", request.vehicleId)
        assertEquals("CAR", request.vehicleType)
        assertEquals(TriggerSource.MANUAL_SOS, request.triggerSource)
    }
}
