package com.evati.part3.alerts

import com.evati.part3.model.EmergencyProvider
import com.evati.part3.model.HotspotRiskLevel
import com.evati.part3.model.ProviderType
import com.evati.part3.model.VerificationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyDispatchCalculatorTest {

    @Test
    fun findNearestVerifiedHospital_selectsClosestVerifiedHospitalOnly() {
        val crashLat = 12.9600
        val crashLon = 77.6400

        val providers = listOf(
            // Closer, but PENDING verification -> must be ignored
            EmergencyProvider(
                providerId = "pending-hosp",
                name = "Pending Clinic",
                providerType = ProviderType.HOSPITAL.name,
                verificationStatus = VerificationStatus.PENDING.name,
                latitude = 12.9605,
                longitude = 77.6405
            ),
            // Closer and VERIFIED, but AMBULANCE (not HOSPITAL) -> must be ignored
            EmergencyProvider(
                providerId = "verified-amb",
                name = "Rapid Ambulance",
                providerType = ProviderType.AMBULANCE.name,
                verificationStatus = VerificationStatus.VERIFIED.name,
                latitude = 12.9602,
                longitude = 77.6402
            ),
            // Farther VERIFIED HOSPITAL
            EmergencyProvider(
                providerId = "far-hosp",
                name = "Far Trauma Hospital",
                providerType = ProviderType.HOSPITAL.name,
                verificationStatus = VerificationStatus.VERIFIED.name,
                latitude = 12.9000,
                longitude = 77.6000
            ),
            // Nearest eligible VERIFIED HOSPITAL
            EmergencyProvider(
                providerId = "near-hosp",
                name = "Nearest Verified Hospital",
                providerType = ProviderType.HOSPITAL.name,
                verificationStatus = VerificationStatus.VERIFIED.name,
                latitude = 12.9592,
                longitude = 77.6480
            )
        )

        val match = EmergencyDispatchCalculator.findNearestVerifiedHospital(
            crashLatitude = crashLat,
            crashLongitude = crashLon,
            providers = providers,
            maxRadiusKm = 100.0
        )

        assertNotNull(match)
        assertEquals("near-hosp", match!!.provider.providerId)
        assertTrue(match.distanceKm in 0.5..1.5)
    }

    @Test
    fun findNearestVerifiedHospital_returnsNullWhenOutsideMaxRadius() {
        val farHospital = EmergencyProvider(
            providerId = "far-hosp",
            name = "Far Hospital",
            providerType = ProviderType.HOSPITAL.name,
            verificationStatus = VerificationStatus.VERIFIED.name,
            latitude = 13.0827,
            longitude = 80.2707
        )

        val match = EmergencyDispatchCalculator.findNearestVerifiedHospital(
            crashLatitude = 12.9716,
            crashLongitude = 77.5946,
            providers = listOf(farHospital),
            maxRadiusKm = 50.0
        )

        assertNull(match)
    }

    @Test
    fun findNearbyUsers_filtersDriverInactiveOptOutAndRadiusAndSortsAscending() {
        val crashLat = 12.9716
        val crashLon = 77.5946

        val candidates = listOf(
            NearbyUserCandidate("driver-self", 12.9716, 77.5946, isJourneyActive = true, acceptsProximityAlerts = true),
            NearbyUserCandidate("inactive-user", 12.9720, 77.5950, isJourneyActive = false, acceptsProximityAlerts = true),
            NearbyUserCandidate("opted-out-user", 12.9720, 77.5950, isJourneyActive = true, acceptsProximityAlerts = false),
            NearbyUserCandidate("far-user", 13.0500, 77.6500, isJourneyActive = true, acceptsProximityAlerts = true),
            NearbyUserCandidate("near-user-2", 12.9800, 77.6000, isJourneyActive = true, acceptsProximityAlerts = true),
            NearbyUserCandidate("near-user-1", 12.9730, 77.5955, isJourneyActive = true, acceptsProximityAlerts = true)
        )

        val matches = EmergencyDispatchCalculator.findNearbyUsers(
            crashLatitude = crashLat,
            crashLongitude = crashLon,
            driverUid = "driver-self",
            users = candidates,
            radiusKm = 2.0
        )

        assertEquals(listOf("near-user-1", "near-user-2"), matches.map { it.user.uid })
        assertTrue(matches[0].distanceKm <= matches[1].distanceKm)
        assertTrue(matches.all { it.distanceKm <= 2.0 })
    }

    @Test
    fun findNearbyUsers_defaultsToTenKilometerProximityRadius() {
        val crashLat = 12.9716
        val crashLon = 77.5946

        // ~1.0 km away, ~8.0 km away, and ~14.0 km away
        val candidates = listOf(
            NearbyUserCandidate("user-1km", 12.9800, 77.5950, isJourneyActive = true, acceptsProximityAlerts = true),
            NearbyUserCandidate("user-8km", 13.0430, 77.5950, isJourneyActive = true, acceptsProximityAlerts = true),
            NearbyUserCandidate("user-14km", 13.1000, 77.5950, isJourneyActive = true, acceptsProximityAlerts = true)
        )

        val matches = EmergencyDispatchCalculator.findNearbyUsers(
            crashLatitude = crashLat,
            crashLongitude = crashLon,
            driverUid = "driver-self",
            users = candidates
        )

        assertEquals(listOf("user-1km", "user-8km"), matches.map { it.user.uid })
        assertTrue(matches.all { it.distanceKm <= 10.0 })
    }

    @Test
    fun obfuscateCoordinates_roundsPrecisionWithinExpectedProximity() {
        val exactLat = 12.971642
        val exactLon = 77.594563

        val obfuscated = EmergencyDispatchCalculator.obfuscateCoordinates(exactLat, exactLon)
        assertEquals(12.972, obfuscated.latitude, 1e-6)
        assertEquals(77.595, obfuscated.longitude, 1e-6)

        val offsetKm = GeoHashHelper.haversineDistanceKm(
            exactLat,
            exactLon,
            obfuscated.latitude,
            obfuscated.longitude
        )
        assertTrue(offsetKm < 0.15)
    }

    @Test
    fun calculateRiskLevel_mapsThresholdsCorrectly() {
        assertEquals(HotspotRiskLevel.LOW, EmergencyDispatchCalculator.calculateRiskLevel(0))
        assertEquals(HotspotRiskLevel.LOW, EmergencyDispatchCalculator.calculateRiskLevel(2))
        assertEquals(HotspotRiskLevel.MODERATE, EmergencyDispatchCalculator.calculateRiskLevel(3))
        assertEquals(HotspotRiskLevel.HIGH, EmergencyDispatchCalculator.calculateRiskLevel(6))
        assertEquals(HotspotRiskLevel.CRITICAL, EmergencyDispatchCalculator.calculateRiskLevel(10))
    }

    @Test
    fun calculateRiskScore_normalizesIncidentCountToUnitInterval() {
        assertEquals(0.0, EmergencyDispatchCalculator.calculateRiskScore(-2), 1e-6)
        assertEquals(0.0, EmergencyDispatchCalculator.calculateRiskScore(0), 1e-6)
        assertEquals(0.2, EmergencyDispatchCalculator.calculateRiskScore(2), 1e-6)
        assertEquals(0.5, EmergencyDispatchCalculator.calculateRiskScore(5), 1e-6)
        assertEquals(1.0, EmergencyDispatchCalculator.calculateRiskScore(10), 1e-6)
        assertEquals(1.0, EmergencyDispatchCalculator.calculateRiskScore(25), 1e-6)
    }
}
