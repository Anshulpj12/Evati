package com.evati.part2.contract

import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Modifier

class ContractParityTest {

    private fun declaredInstanceFieldNames(clazz: Class<*>): List<String> =
        clazz.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }
            .map { it.name }

    @Test
    fun emergencyDispatchRequest_matchesPart3FieldNamesAndOrder() {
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
            "longitude"
        )
        assertEquals(expectedFields, declaredInstanceFieldNames(EmergencyDispatchRequest::class.java))
    }

    @Test
    fun triggerSource_matchesPart3EnumNames() {
        assertEquals(
            listOf("AUTO_TIMER_EXPIRED", "MANUAL_SOS"),
            TriggerSource.entries.map { it.name }
        )
    }

    @Test
    fun part1Mirrors_matchFieldNamesAndOrder() {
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
                "updatedAtEpochMs"
            ),
            declaredInstanceFieldNames(DriverProfile::class.java)
        )
        assertEquals(
            listOf("vehicleId", "driverUid", "model", "plateNumber", "vehicleType", "color", "isActive"),
            declaredInstanceFieldNames(Vehicle::class.java)
        )
        assertEquals(
            listOf(
                "safetyState",
                "activeJourneyId",
                "activeJourneyStartedAtMs",
                "currentSpeedKmh",
                "gpsReady",
                "offlineMapCached"
            ),
            declaredInstanceFieldNames(SafetyOverview::class.java)
        )
    }
}
