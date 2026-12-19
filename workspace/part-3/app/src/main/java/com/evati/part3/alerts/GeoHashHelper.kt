package com.evati.part3.alerts

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geographic bounding box decoded from a geohash prefix.
 */
data class GeoBounds(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLon: Double get() = (minLon + maxLon) / 2.0
}

/**
 * Base-32 Geohash encoder, decoder, Haversine distance calculator, and Firestore range-bound
 * generator with antimeridian handling and contiguous prefix merging.
 */
object GeoHashHelper {
    private const val BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz"
    private const val EARTH_RADIUS_KM = 6371.0
    private const val MAX_GRID_CELLS = 64
    private val BITS = intArrayOf(16, 8, 4, 2, 1)

    /**
     * Encodes ([latitude], [longitude]) into a base-32 geohash string of length [precision] (1..12).
     */
    fun encode(latitude: Double, longitude: Double, precision: Int = 9): String {
        require(precision in 1..12) { "Geohash precision must be between 1 and 12, got $precision" }
        val clampedLat = latitude.coerceIn(-90.0, 90.0)
        val normLon = normalizeLongitude(longitude)

        var latMin = -90.0
        var latMax = 90.0
        var lonMin = -180.0
        var lonMax = 180.0

        var isEvenBit = true
        var bit = 0
        var ch = 0
        val result = StringBuilder(precision)

        while (result.length < precision) {
            if (isEvenBit) {
                val mid = (lonMin + lonMax) / 2.0
                if (normLon >= mid) {
                    ch = ch or BITS[bit]
                    lonMin = mid
                } else {
                    lonMax = mid
                }
            } else {
                val mid = (latMin + latMax) / 2.0
                if (clampedLat >= mid) {
                    ch = ch or BITS[bit]
                    latMin = mid
                } else {
                    latMax = mid
                }
            }

            isEvenBit = !isEvenBit
            if (bit < 4) {
                bit++
            } else {
                result.append(BASE32[ch])
                bit = 0
                ch = 0
            }
        }

        return result.toString()
    }

    /**
     * Decodes a base-32 [geohash] into its [GeoBounds] bounding box.
     */
    fun decodeBounds(geohash: String): GeoBounds {
        require(geohash.isNotEmpty()) { "Geohash cannot be empty" }
        val normalized = geohash.lowercase()

        var latMin = -90.0
        var latMax = 90.0
        var lonMin = -180.0
        var lonMax = 180.0
        var isEvenBit = true

        for (char in normalized) {
            val charIndex = BASE32.indexOf(char)
            require(charIndex >= 0) { "Invalid geohash character '$char' in '$geohash'" }

            for (mask in BITS) {
                if (isEvenBit) {
                    val mid = (lonMin + lonMax) / 2.0
                    if ((charIndex and mask) != 0) {
                        lonMin = mid
                    } else {
                        lonMax = mid
                    }
                } else {
                    val mid = (latMin + latMax) / 2.0
                    if ((charIndex and mask) != 0) {
                        latMin = mid
                    } else {
                        latMax = mid
                    }
                }
                isEvenBit = !isEvenBit
            }
        }

        return GeoBounds(
            minLat = latMin,
            maxLat = latMax,
            minLon = lonMin,
            maxLon = lonMax
        )
    }

    /**
     * Computes great-circle distance in kilometers between two WGS84 coordinates.
     */
    fun haversineDistanceKm(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)

        val sinHalfLat = sin(dLat / 2.0)
        val sinHalfLon = sin(dLon / 2.0)
        val a = sinHalfLat.pow(2) + cos(radLat1) * cos(radLat2) * sinHalfLon.pow(2)
        val c = 2.0 * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return (EARTH_RADIUS_KM * c).coerceAtLeast(0.0)
    }

    /**
     * Generates merged lexicographical `(startGeohash, endGeohash)` query bounds covering a circle
     * of [radiusKm] centered at ([latitude], [longitude]), including antimeridian wraparound.
     */
    fun queryBoundsForRadius(
        latitude: Double,
        longitude: Double,
        radiusKm: Double
    ): List<Pair<String, String>> {
        val clampedLat = latitude.coerceIn(-90.0, 90.0)
        val normLon = normalizeLongitude(longitude)

        if (radiusKm <= 0.0) {
            val single = encode(clampedLat, normLon, precision = 7)
            return listOf(single to "$single~")
        }

        val latDeltaDeg = Math.toDegrees(radiusKm / EARTH_RADIUS_KM)
        val minLat = (clampedLat - latDeltaDeg).coerceAtLeast(-90.0)
        val maxLat = (clampedLat + latDeltaDeg).coerceAtMost(90.0)

        val cosLat = cos(Math.toRadians(clampedLat)).coerceAtLeast(1e-6)
        val lonDeltaDeg = Math.toDegrees(radiusKm / (EARTH_RADIUS_KM * cosLat))

        val lonIntervals: List<Pair<Double, Double>> = if (lonDeltaDeg >= 180.0) {
            listOf(-180.0 to 180.0)
        } else {
            val rawMinLon = normLon - lonDeltaDeg
            val rawMaxLon = normLon + lonDeltaDeg
            when {
                rawMinLon < -180.0 -> listOf(
                    (rawMinLon + 360.0) to 180.0,
                    -180.0 to rawMaxLon
                )
                rawMaxLon > 180.0 -> listOf(
                    rawMinLon to 180.0,
                    -180.0 to (rawMaxLon - 360.0)
                )
                else -> listOf(rawMinLon to rawMaxLon)
            }
        }

        var precision = precisionForRadius(radiusKm)
        var cells = collectGridCells(minLat, maxLat, lonIntervals, precision)
        while (cells.size > MAX_GRID_CELLS && precision > 1) {
            precision--
            cells = collectGridCells(minLat, maxLat, lonIntervals, precision)
        }

        val collapsed = collapseFullParentGroups(cells)
        return mergeContiguousPrefixes(collapsed)
    }

    private fun collectGridCells(
        minLat: Double,
        maxLat: Double,
        lonIntervals: List<Pair<Double, Double>>,
        precision: Int
    ): Set<String> {
        val cells = LinkedHashSet<String>()
        for ((minLon, maxLon) in lonIntervals) {
            var lat = minLat
            while (lat <= maxLat) {
                val rowBounds = decodeBounds(encode(lat, minLon, precision))
                var lon = minLon
                while (lon <= maxLon) {
                    val cell = encode(lat, lon, precision)
                    cells.add(cell)
                    val cellBounds = decodeBounds(cell)
                    if (cellBounds.maxLon >= maxLon) break
                    val lonEps = ((cellBounds.maxLon - cellBounds.minLon) * 1e-6).coerceAtLeast(1e-12)
                    val nextLon = minOf(cellBounds.maxLon + lonEps, maxLon)
                    if (nextLon <= lon) break
                    lon = nextLon
                }
                if (rowBounds.maxLat >= maxLat) break
                val latEps = ((rowBounds.maxLat - rowBounds.minLat) * 1e-6).coerceAtLeast(1e-12)
                val nextLat = minOf(rowBounds.maxLat + latEps, maxLat)
                if (nextLat <= lat) break
                lat = nextLat
            }
        }
        return cells
    }

    private fun collapseFullParentGroups(initialCells: Set<String>): List<String> {
        var current = initialCells.toMutableSet()
        var changed = true
        while (changed) {
            changed = false
            val byParent = current.filter { it.length > 1 }.groupBy { it.dropLast(1) }
            val next = HashSet<String>(current)
            for ((parent, children) in byParent) {
                if (children.size == BASE32.length) {
                    next.removeAll(children.toSet())
                    next.add(parent)
                    changed = true
                }
            }
            current = next
        }

        // Remove any prefixes already covered by a shorter ancestor prefix.
        val sortedByLength = current.sortedWith(compareBy<String> { it.length }.thenBy { it })
        val pruned = mutableListOf<String>()
        for (prefix in sortedByLength) {
            if (pruned.none { ancestor -> prefix.startsWith(ancestor) }) {
                pruned.add(prefix)
            }
        }
        return pruned.sorted()
    }

    private fun mergeContiguousPrefixes(sortedPrefixes: List<String>): List<Pair<String, String>> {
        if (sortedPrefixes.isEmpty()) return emptyList()

        data class RangeAcc(val start: String, var end: String, var lastPrefix: String)

        val merged = mutableListOf<RangeAcc>()
        for (prefix in sortedPrefixes) {
            val prev = merged.lastOrNull()
            if (prev != null && areContiguousSiblings(prev.lastPrefix, prefix)) {
                prev.end = "$prefix~"
                prev.lastPrefix = prefix
            } else {
                merged.add(RangeAcc(start = prefix, end = "$prefix~", lastPrefix = prefix))
            }
        }
        return merged.map { it.start to it.end }
    }

    private fun areContiguousSiblings(first: String, second: String): Boolean {
        if (first.length != second.length || first.isEmpty()) return false
        if (first.dropLast(1) != second.dropLast(1)) return false
        val idx1 = BASE32.indexOf(first.last())
        val idx2 = BASE32.indexOf(second.last())
        return idx1 >= 0 && idx2 == idx1 + 1
    }

    private fun precisionForRadius(radiusKm: Double): Int = when {
        radiusKm >= 600.0 -> 2
        radiusKm >= 150.0 -> 3
        radiusKm >= 30.0 -> 4
        radiusKm >= 4.0 -> 5
        radiusKm >= 0.8 -> 6
        radiusKm >= 0.15 -> 7
        else -> 8
    }

    private fun normalizeLongitude(longitude: Double): Double {
        if (longitude == 180.0 || longitude == -180.0) return longitude
        val wrapped = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return if (wrapped == -180.0 && longitude > 0.0) 180.0 else wrapped
    }
}
