package com.evati.part4.layers

import com.evati.part4.model.HotspotPoint
import com.evati.part4.model.IncidentSeverity
import com.evati.part4.model.MapServicePin
import com.evati.part4.model.RecentIncidentPin
import com.evati.part4.model.ServiceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.geojson.Point

/**
 * Unit tests verifying GeoJSON coordinate ordering (`[lng, lat]`), `riskScore` normalization,
 * `isImmediateHazard` flagging, and service metadata properties in [SafetyGeoJsonBuilder].
 */
class SafetyGeoJsonBuilderTest {

    private val centerLat = 19.0760
    private val centerLng = 72.8777

    @Test
    fun `buildHotspotsFeatureCollection writes lng-lat order and normalized riskScore`() {
        val lowRisk = HotspotPoint(
            id = "hs-low",
            latitude = 19.0850,
            longitude = 72.8850,
            incidentCount = 1,
            riskScore = 0.02, // normalizedWeight() clamps up to 0.15
            areaLabel = "Western Express Flyover"
        )
        val criticalRisk = HotspotPoint(
            id = "hs-crit",
            latitude = 19.1200,
            longitude = 72.9100,
            incidentCount = 14,
            riskScore = 1.45, // normalizedWeight() clamps down to 1.0
            areaLabel = "Sion Junction"
        )

        val fc = SafetyGeoJsonBuilder.buildHotspotsFeatureCollection(
            hotspots = listOf(lowRisk, criticalRisk),
            centerLat = centerLat,
            centerLng = centerLng
        )

        val features = fc.features().orEmpty()
        assertEquals(2, features.size)

        val first = features[0]
        val firstPoint = first.geometry() as? Point
        assertNotNull(firstPoint)
        assertEquals(72.8850, firstPoint!!.longitude(), 1e-6)
        assertEquals(19.0850, firstPoint.latitude(), 1e-6)
        assertEquals(listOf(72.8850, 19.0850), firstPoint.coordinates().take(2))

        assertEquals("hs-low", first.getStringProperty("id"))
        assertEquals(1, first.getNumberProperty("incidentCount").toInt())
        assertEquals(0.15, first.getNumberProperty("riskScore").toDouble(), 1e-6)
        assertEquals("Western Express Flyover", first.getStringProperty("areaLabel"))
        assertEquals(
            SafetyGeoJsonBuilder.haversineDistanceKm(centerLat, centerLng, 19.0850, 72.8850),
            first.getNumberProperty("distanceKm").toDouble(),
            1e-6
        )

        val second = features[1]
        assertEquals("hs-crit", second.getStringProperty("id"))
        assertEquals(14, second.getNumberProperty("incidentCount").toInt())
        assertEquals(1.0, second.getNumberProperty("riskScore").toDouble(), 1e-6)
        assertEquals("Sion Junction", second.getStringProperty("areaLabel"))
    }

    @Test
    fun `buildRecentIncidentsFeatureCollection sets isImmediateHazard and severity metadata`() {
        val immediatePin = RecentIncidentPin(
            id = "inc-immediate",
            title = "Rear-end collision",
            description = "Two cars stopped on left lane",
            latitude = centerLat + 0.010, // ~1.11 km
            longitude = centerLng,
            reportedAtMs = 1_734_620_000_000L,
            severity = IncidentSeverity.CRITICAL
        )
        val nearbyAlertPin = RecentIncidentPin(
            id = "inc-5km",
            title = "Road debris",
            description = "Fallen barrier ahead",
            latitude = centerLat + 0.045, // ~5.0 km
            longitude = centerLng,
            reportedAtMs = 1_734_619_500_000L,
            severity = IncidentSeverity.MODERATE
        )

        val fc = SafetyGeoJsonBuilder.buildRecentIncidentsFeatureCollection(
            incidents = listOf(immediatePin, nearbyAlertPin),
            centerLat = centerLat,
            centerLng = centerLng,
            immediateHazardKm = 2.0
        )

        val features = fc.features().orEmpty()
        assertEquals(2, features.size)

        val f0 = features[0]
        val p0 = f0.geometry() as Point
        assertEquals(centerLng, p0.longitude(), 1e-6)
        assertEquals(centerLat + 0.010, p0.latitude(), 1e-6)
        assertEquals("inc-immediate", f0.getStringProperty("id"))
        assertEquals("Rear-end collision", f0.getStringProperty("title"))
        assertEquals("Two cars stopped on left lane", f0.getStringProperty("description"))
        assertEquals(1_734_620_000_000L, f0.getNumberProperty("reportedAtMs").toLong())
        assertTrue(f0.getBooleanProperty("isImmediateHazard"))
        assertEquals("CRITICAL", f0.getStringProperty("severity"))
        assertTrue(f0.getNumberProperty("distanceKm").toDouble() <= 2.0)

        val f1 = features[1]
        assertEquals("inc-5km", f1.getStringProperty("id"))
        assertFalse(f1.getBooleanProperty("isImmediateHazard"))
        assertEquals("MODERATE", f1.getStringProperty("severity"))
        assertTrue(f1.getNumberProperty("distanceKm").toDouble() > 2.0)
    }

    @Test
    fun `buildServicesFeatureCollection writes category, contact, servicesOffered, and verified`() {
        val hospital = MapServicePin(
            id = "prov-1",
            name = "KEM Trauma Hospital",
            category = ServiceCategory.HOSPITAL,
            latitude = 19.0022,
            longitude = 72.8414,
            contactNumber = "+91-22-24107000",
            servicesOffered = listOf("TRAUMA_CARE", "ICU", "BLOOD_BANK"),
            address = "Acharya Donde Marg, Parel",
            verified = true
        )
        val shop = MapServicePin(
            id = "prov-2",
            name = "Highway Towing & Tyre Care",
            category = ServiceCategory.SHOP,
            latitude = 19.1500,
            longitude = 72.9300,
            contactNumber = "+91-9820011223",
            servicesOffered = emptyList(),
            address = "NH-48 Km 14",
            verified = false
        )

        val fc = SafetyGeoJsonBuilder.buildServicesFeatureCollection(
            services = listOf(hospital, shop),
            centerLat = centerLat,
            centerLng = centerLng
        )

        val features = fc.features().orEmpty()
        assertEquals(2, features.size)

        val f0 = features[0]
        val p0 = f0.geometry() as Point
        assertEquals(72.8414, p0.longitude(), 1e-6)
        assertEquals(19.0022, p0.latitude(), 1e-6)
        assertEquals("prov-1", f0.getStringProperty("id"))
        assertEquals("KEM Trauma Hospital", f0.getStringProperty("name"))
        assertEquals("HOSPITAL", f0.getStringProperty("category"))
        assertEquals("+91-22-24107000", f0.getStringProperty("contactNumber"))
        assertEquals("TRAUMA_CARE, ICU, BLOOD_BANK", f0.getStringProperty("servicesOffered"))
        assertEquals("Acharya Donde Marg, Parel", f0.getStringProperty("address"))
        assertTrue(f0.getBooleanProperty("verified"))
        assertEquals(
            SafetyGeoJsonBuilder.haversineDistanceKm(centerLat, centerLng, 19.0022, 72.8414),
            f0.getNumberProperty("distanceKm").toDouble(),
            1e-6
        )

        val f1 = features[1]
        assertEquals("SHOP", f1.getStringProperty("category"))
        assertEquals("", f1.getStringProperty("servicesOffered"))
        assertFalse(f1.getBooleanProperty("verified"))
    }

    @Test
    fun `builders handle empty collections cleanly`() {
        assertTrue(
            SafetyGeoJsonBuilder.buildHotspotsFeatureCollection(emptyList(), centerLat, centerLng)
                .features().orEmpty().isEmpty()
        )
        assertTrue(
            SafetyGeoJsonBuilder.buildRecentIncidentsFeatureCollection(emptyList(), centerLat, centerLng)
                .features().orEmpty().isEmpty()
        )
        assertTrue(
            SafetyGeoJsonBuilder.buildServicesFeatureCollection(emptyList(), centerLat, centerLng)
                .features().orEmpty().isEmpty()
        )
    }
}
