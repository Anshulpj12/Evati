package com.evati.part3.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GeoHashHelperTest {

    @Test
    fun encode_matchesKnownReferenceVector() {
        val hash = GeoHashHelper.encode(latitude = 57.64911, longitude = 10.40744, precision = 11)
        assertEquals("u4pruydqqvj", hash)
    }

    @Test
    fun encodeAndDecodeBounds_containsOriginalCoordinate() {
        val lat = 12.9716
        val lon = 77.5946
        val hash = GeoHashHelper.encode(lat, lon, precision = 9)
        assertEquals(9, hash.length)

        val bounds = GeoHashHelper.decodeBounds(hash)
        assertTrue(lat in bounds.minLat..bounds.maxLat)
        assertTrue(lon in bounds.minLon..bounds.maxLon)
    }

    @Test(expected = IllegalArgumentException::class)
    fun encode_invalidPrecision_throws() {
        GeoHashHelper.encode(12.9716, 77.5946, precision = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun decodeBounds_invalidCharacter_throws() {
        GeoHashHelper.decodeBounds("tdr1a")
    }

    @Test
    fun haversineDistanceKm_returnsExpectedDistanceAndIsSymmetric() {
        val dZero = GeoHashHelper.haversineDistanceKm(12.9716, 77.5946, 12.9716, 77.5946)
        assertEquals(0.0, dZero, 1e-6)

        // One degree of latitude is ~111.19 km.
        val dLat = GeoHashHelper.haversineDistanceKm(0.0, 0.0, 1.0, 0.0)
        assertTrue(abs(dLat - 111.19) < 0.5)

        val dForward = GeoHashHelper.haversineDistanceKm(12.9592, 77.6480, 12.9296, 77.6203)
        val dReverse = GeoHashHelper.haversineDistanceKm(12.9296, 77.6203, 12.9592, 77.6480)
        assertEquals(dForward, dReverse, 1e-9)
        assertTrue(dForward in 4.0..5.0)
    }

    @Test
    fun queryBoundsForRadius_coversTargetPointsWithinRadius() {
        val centerLat = 12.9716
        val centerLon = 77.5946
        val radiusKm = 5.0
        val bounds = GeoHashHelper.queryBoundsForRadius(centerLat, centerLon, radiusKm)

        assertTrue(bounds.isNotEmpty())
        assertTrue(bounds.all { (start, end) -> start <= end })

        val sampleOffsets = listOf(
            0.0 to 0.0,
            0.03 to 0.0,
            -0.03 to 0.0,
            0.0 to 0.03,
            0.0 to -0.03,
            0.02 to 0.02
        )
        for ((dLat, dLon) in sampleOffsets) {
            val targetLat = centerLat + dLat
            val targetLon = centerLon + dLon
            val dist = GeoHashHelper.haversineDistanceKm(centerLat, centerLon, targetLat, targetLon)
            if (dist <= radiusKm) {
                val targetHash = GeoHashHelper.encode(targetLat, targetLon, precision = 9)
                val covered = bounds.any { (start, end) -> targetHash >= start && targetHash <= end }
                assertTrue("Expected $targetHash to be covered by $bounds", covered)
            }
        }
    }

    @Test
    fun queryBoundsForRadius_handlesAntimeridianWraparound() {
        val bounds = GeoHashHelper.queryBoundsForRadius(
            latitude = 0.0,
            longitude = 179.9,
            radiusKm = 50.0
        )

        val eastSideHash = GeoHashHelper.encode(0.0, 179.95, precision = 9)
        val westSideHash = GeoHashHelper.encode(0.0, -179.95, precision = 9)

        assertTrue(
            "Expected east-side hash $eastSideHash to be covered",
            bounds.any { (start, end) -> eastSideHash >= start && eastSideHash <= end }
        )
        assertTrue(
            "Expected wrapped west-side hash $westSideHash to be covered",
            bounds.any { (start, end) -> westSideHash >= start && westSideHash <= end }
        )
    }
}
