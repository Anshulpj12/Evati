package com.evati.part4.layers

import com.evati.part4.model.HotspotPoint
import com.evati.part4.model.IncidentSeverity
import com.evati.part4.model.MapServicePin
import com.evati.part4.model.RecentIncidentPin
import com.evati.part4.model.ServiceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for Haversine distance calculation and 1–2 km, 10 km, and 100 km spatial
 * filtering in [SafetyGeoJsonBuilder].
 */
class RadiusFilterTest {

    private val centerLat = 28.6139
    private val centerLng = 77.2090

    @Test
    fun `haversineDistanceKm returns zero for identical coordinates and accurate equatorial degree`() {
        assertEquals(
            0.0,
            SafetyGeoJsonBuilder.haversineDistanceKm(centerLat, centerLng, centerLat, centerLng),
            1e-6
        )

        // Along the equator, 1 degree of longitude equals EARTH_RADIUS_KM * pi / 180 (~111.195 km).
        val oneDegreeEquatorialKm = SafetyGeoJsonBuilder.haversineDistanceKm(0.0, 0.0, 0.0, 1.0)
        assertEquals(111.1949, oneDegreeEquatorialKm, 0.01)
    }

    @Test
    fun `filterServicesWithinRadius enforces 100 km cutoff and inclusive boundary`() {
        val inside1Km = MapServicePin(
            id = "svc-near",
            name = "City Trauma Center",
            category = ServiceCategory.HOSPITAL,
            latitude = centerLat + 0.009, // ~1.0 km
            longitude = centerLng,
            contactNumber = "108"
        )
        val inside95Km = MapServicePin(
            id = "svc-95km",
            name = "Highway Ambulance Hub",
            category = ServiceCategory.AMBULANCE,
            latitude = centerLat + 0.854, // ~95.0 km
            longitude = centerLng,
            contactNumber = "102"
        )
        val outside105Km = MapServicePin(
            id = "svc-105km",
            name = "Far District Repair Shop",
            category = ServiceCategory.SHOP,
            latitude = centerLat + 0.945, // ~105.1 km
            longitude = centerLng,
            contactNumber = "9999999999"
        )

        val filtered = SafetyGeoJsonBuilder.filterServicesWithinRadius(
            pins = listOf(inside1Km, inside95Km, outside105Km),
            centerLat = centerLat,
            centerLng = centerLng
        )

        assertEquals(listOf("svc-near", "svc-95km"), filtered.map { it.id })

        // Exact boundary distance should be included (<= radiusKm).
        val exactDistance = SafetyGeoJsonBuilder.haversineDistanceKm(
            centerLat,
            centerLng,
            outside105Km.latitude,
            outside105Km.longitude
        )
        val boundaryFiltered = SafetyGeoJsonBuilder.filterServicesWithinRadius(
            pins = listOf(outside105Km),
            centerLat = centerLat,
            centerLng = centerLng,
            radiusKm = exactDistance
        )
        assertEquals(1, boundaryFiltered.size)
    }

    @Test
    fun `filterHotspotsWithinRadius filters hotspots outside 100 km`() {
        val hotspots = listOf(
            HotspotPoint(
                id = "hs-5km",
                latitude = centerLat + 0.045, // ~5 km
                longitude = centerLng,
                incidentCount = 8,
                riskScore = 0.8
            ),
            HotspotPoint(
                id = "hs-99km",
                latitude = centerLat + 0.890, // ~99 km
                longitude = centerLng,
                incidentCount = 3,
                riskScore = 0.3
            ),
            HotspotPoint(
                id = "hs-120km",
                latitude = centerLat + 1.080, // ~120 km
                longitude = centerLng,
                incidentCount = 12,
                riskScore = 1.0
            )
        )

        val filtered = SafetyGeoJsonBuilder.filterHotspotsWithinRadius(
            hotspots = hotspots,
            centerLat = centerLat,
            centerLng = centerLng
        )

        assertEquals(listOf("hs-5km", "hs-99km"), filtered.map { it.id })
    }

    @Test
    fun `findImmediateHazards1To2Km and findNearbyAlerts10Km apply 2 km and 10 km cutoffs`() {
        val hazard1Km = RecentIncidentPin(
            id = "inc-1km",
            title = "Multi-vehicle collision",
            description = "Right lane blocked",
            latitude = centerLat + 0.009, // ~1.0 km
            longitude = centerLng,
            reportedAtMs = 1_700_000_000_000L,
            severity = IncidentSeverity.CRITICAL
        )
        val hazard1_8Km = RecentIncidentPin(
            id = "inc-1.8km",
            title = "Skid hazard",
            description = "Oil spill near junction",
            latitude = centerLat + 0.016, // ~1.78 km
            longitude = centerLng,
            reportedAtMs = 1_700_000_100_000L,
            severity = IncidentSeverity.HIGH
        )
        val alert3Km = RecentIncidentPin(
            id = "inc-3km",
            title = "Disabled truck",
            description = "Shoulder obstruction",
            latitude = centerLat + 0.027, // ~3.0 km
            longitude = centerLng,
            reportedAtMs = 1_700_000_200_000L,
            severity = IncidentSeverity.MODERATE
        )
        val alert9Km = RecentIncidentPin(
            id = "inc-9km",
            title = "Fog pileup alert",
            description = "Reduced visibility",
            latitude = centerLat + 0.081, // ~9.0 km
            longitude = centerLng,
            reportedAtMs = 1_700_000_300_000L,
            severity = IncidentSeverity.HIGH
        )
        val far15Km = RecentIncidentPin(
            id = "inc-15km",
            title = "Distant breakdown",
            description = "Beyond 10 km alert ring",
            latitude = centerLat + 0.135, // ~15.0 km
            longitude = centerLng,
            reportedAtMs = 1_700_000_400_000L,
            severity = IncidentSeverity.MODERATE
        )
        val far110Km = RecentIncidentPin(
            id = "inc-110km",
            title = "Outside 100 km map",
            description = "Out of range",
            latitude = centerLat + 0.990, // ~110 km
            longitude = centerLng,
            reportedAtMs = 1_700_000_500_000L,
            severity = IncidentSeverity.CRITICAL
        )

        val all = listOf(hazard1Km, hazard1_8Km, alert3Km, alert9Km, far15Km, far110Km)

        val immediate = SafetyGeoJsonBuilder.findImmediateHazards1To2Km(all, centerLat, centerLng)
        assertEquals(listOf("inc-1km", "inc-1.8km"), immediate.map { it.id })

        val nearby10Km = SafetyGeoJsonBuilder.findNearbyAlerts10Km(all, centerLat, centerLng)
        assertEquals(listOf("inc-1km", "inc-1.8km", "inc-3km", "inc-9km"), nearby10Km.map { it.id })

        val within100Km = SafetyGeoJsonBuilder.filterRecentIncidentsWithinRadius(all, centerLat, centerLng)
        assertEquals(listOf("inc-1km", "inc-1.8km", "inc-3km", "inc-9km", "inc-15km"), within100Km.map { it.id })
    }

    @Test
    fun `negative radius returns empty list safely`() {
        val pin = MapServicePin(
            id = "svc-1",
            name = "Apex Clinic",
            category = ServiceCategory.HOSPITAL,
            latitude = centerLat,
            longitude = centerLng,
            contactNumber = "108"
        )
        assertTrue(
            SafetyGeoJsonBuilder.filterServicesWithinRadius(
                pins = listOf(pin),
                centerLat = centerLat,
                centerLng = centerLng,
                radiusKm = -1.0
            ).isEmpty()
        )
    }
}
