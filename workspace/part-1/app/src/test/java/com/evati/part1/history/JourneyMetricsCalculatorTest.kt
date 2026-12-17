package com.evati.part1.history

import com.evati.part1.model.JourneyOutcome
import com.evati.part1.model.JourneyRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class JourneyMetricsCalculatorTest {

    @Test
    fun `empty list returns zeroed summary`() {
        val summary = JourneyMetricsCalculator.summarize(emptyList())
        assertEquals(0, summary.totalTrips)
        assertEquals(0.0, summary.totalDistanceKm, 0.001)
        assertEquals(0L, summary.totalDurationMinutes)
        assertEquals(0.0, summary.peakSpeedKmh, 0.001)
    }

    @Test
    fun `summarize aggregates distance, duration, and peak speed`() {
        val trips = listOf(
            JourneyRecord(
                journeyId = "j1",
                distanceKm = 12.5,
                durationMinutes = 25L,
                maxSpeedKmh = 72.0,
                status = JourneyOutcome.COMPLETED,
            ),
            JourneyRecord(
                journeyId = "j2",
                distanceKm = 30.0,
                durationMinutes = 45L,
                maxSpeedKmh = 95.5,
                status = JourneyOutcome.COMPLETED,
            ),
        )

        val summary = JourneyMetricsCalculator.summarize(trips)
        assertEquals(2, summary.totalTrips)
        assertEquals(42.5, summary.totalDistanceKm, 0.001)
        assertEquals(70L, summary.totalDurationMinutes)
        assertEquals(95.5, summary.peakSpeedKmh, 0.001)
    }

    @Test
    fun `entity round-trip preserves journey fields`() {
        val original = JourneyRecord(
            journeyId = "j-roundtrip",
            driverUid = "driver-1",
            vehicleId = "veh-1",
            vehicleLabel = "Car • TN-09-AB-1234",
            startLocationName = "Guindy",
            startLat = 13.0,
            startLng = 80.2,
            endLocationName = "Tambaram",
            endLat = 12.9,
            endLng = 80.1,
            startedAtEpochMs = 1_000L,
            endedAtEpochMs = 601_000L,
            distanceKm = 15.2,
            durationMinutes = 10L,
            avgSpeedKmh = 54.0,
            maxSpeedKmh = 80.0,
            status = JourneyOutcome.SOS_TRIGGERED,
            syncedToCloud = true,
        )

        val restored = JourneyEntity.fromDomain(original).toDomain()
        assertEquals(original, restored)
    }

    @Test
    fun `computeDurationMinutes enforces at least one minute`() {
        assertEquals(1L, JourneyMetricsCalculator.computeDurationMinutes(1000L, 1000L))
        assertEquals(15L, JourneyMetricsCalculator.computeDurationMinutes(0L, 15 * 60_000L))
    }
}
