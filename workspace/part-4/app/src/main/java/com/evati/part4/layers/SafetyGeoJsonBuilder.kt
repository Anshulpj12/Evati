package com.evati.part4.layers

import com.evati.part4.model.HotspotPoint
import com.evati.part4.model.MapServicePin
import com.evati.part4.model.RecentIncidentPin
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin/JVM spatial filtering and GeoJSON builder for the Evati 100 km safety map.
 *
 * Uses the Haversine formula with mean Earth radius `6371.0` km instead of
 * `android.location.Location.distanceBetween` so all radius calculations and GeoJSON builders
 * execute deterministically in plain JVM JUnit tests.
 */
object SafetyGeoJsonBuilder {

    const val EARTH_RADIUS_KM = 6371.0
    const val DEFAULT_SAFETY_RADIUS_KM = 100.0
    const val DEFAULT_IMMEDIATE_HAZARD_KM = 2.0
    const val DEFAULT_NEARBY_ALERT_KM = 10.0

    /**
     * Computes great-circle distance in kilometers between two WGS84 coordinates.
     */
    fun haversineDistanceKm(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2.0).pow(2) +
            cos(rLat1) * cos(rLat2) * sin(dLng / 2.0).pow(2)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Returns emergency service pins within [radiusKm] (default 100 km) of ([centerLat], [centerLng]).
     */
    fun filterServicesWithinRadius(
        pins: List<MapServicePin>,
        centerLat: Double,
        centerLng: Double,
        radiusKm: Double = DEFAULT_SAFETY_RADIUS_KM
    ): List<MapServicePin> = filterWithinRadius(
        items = pins,
        centerLat = centerLat,
        centerLng = centerLng,
        radiusKm = radiusKm,
        latSelector = { it.latitude },
        lngSelector = { it.longitude }
    )

    /**
     * Returns accident hotspot cells within [radiusKm] (default 100 km) of ([centerLat], [centerLng]).
     */
    fun filterHotspotsWithinRadius(
        hotspots: List<HotspotPoint>,
        centerLat: Double,
        centerLng: Double,
        radiusKm: Double = DEFAULT_SAFETY_RADIUS_KM
    ): List<HotspotPoint> = filterWithinRadius(
        items = hotspots,
        centerLat = centerLat,
        centerLng = centerLng,
        radiusKm = radiusKm,
        latSelector = { it.latitude },
        lngSelector = { it.longitude }
    )

    /**
     * Returns recent incident pins within [radiusKm] (default 100 km) of ([centerLat], [centerLng]).
     */
    fun filterRecentIncidentsWithinRadius(
        incidents: List<RecentIncidentPin>,
        centerLat: Double,
        centerLng: Double,
        radiusKm: Double = DEFAULT_SAFETY_RADIUS_KM
    ): List<RecentIncidentPin> = filterWithinRadius(
        items = incidents,
        centerLat = centerLat,
        centerLng = centerLng,
        radiusKm = radiusKm,
        latSelector = { it.latitude },
        lngSelector = { it.longitude }
    )

    /**
     * Returns immediate recent accident hazards within [maxKm] (default 2.0 km) for prominent
     * pulsing circle highlights.
     */
    fun findImmediateHazards1To2Km(
        incidents: List<RecentIncidentPin>,
        centerLat: Double,
        centerLng: Double,
        maxKm: Double = DEFAULT_IMMEDIATE_HAZARD_KM
    ): List<RecentIncidentPin> = filterWithinRadius(
        items = incidents,
        centerLat = centerLat,
        centerLng = centerLng,
        radiusKm = maxKm,
        latSelector = { it.latitude },
        lngSelector = { it.longitude }
    )

    /**
     * Returns nearby incident alerts within [maxKm] (default 10.0 km) matching Part 3's
     * proximity alert broadcast radius.
     */
    fun findNearbyAlerts10Km(
        incidents: List<RecentIncidentPin>,
        centerLat: Double,
        centerLng: Double,
        maxKm: Double = DEFAULT_NEARBY_ALERT_KM
    ): List<RecentIncidentPin> = filterWithinRadius(
        items = incidents,
        centerLat = centerLat,
        centerLng = centerLng,
        radiusKm = maxKm,
        latSelector = { it.latitude },
        lngSelector = { it.longitude }
    )

    /**
     * Builds a MapLibre GeoJSON [FeatureCollection] for [HotspotHeatmapLayer].
     *
     * GeoJSON Point coordinates follow `[longitude, latitude]` order and include
     * `"id"`, `"incidentCount"`, `"riskScore"` (`normalizedWeight()`), `"areaLabel"`, and `"distanceKm"`.
     */
    fun buildHotspotsFeatureCollection(
        hotspots: List<HotspotPoint>,
        centerLat: Double,
        centerLng: Double
    ): FeatureCollection {
        val features = hotspots.map { hotspot ->
            val distanceKm = haversineDistanceKm(
                centerLat,
                centerLng,
                hotspot.latitude,
                hotspot.longitude
            )
            Feature.fromGeometry(Point.fromLngLat(hotspot.longitude, hotspot.latitude)).apply {
                addStringProperty("id", hotspot.id)
                addNumberProperty("incidentCount", hotspot.incidentCount)
                addNumberProperty("riskScore", hotspot.normalizedWeight())
                addStringProperty("areaLabel", hotspot.areaLabel)
                addNumberProperty("distanceKm", distanceKm)
            }
        }
        return FeatureCollection.fromFeatures(features)
    }

    /**
     * Builds a MapLibre GeoJSON [FeatureCollection] for [RecentAccidentLayer].
     *
     * GeoJSON Point coordinates follow `[longitude, latitude]` order and include
     * `"id"`, `"title"`, `"description"`, `"reportedAtMs"`, `"distanceKm"`,
     * `"isImmediateHazard"` (`distanceKm <= immediateHazardKm`), and `"severity"`.
     */
    fun buildRecentIncidentsFeatureCollection(
        incidents: List<RecentIncidentPin>,
        centerLat: Double,
        centerLng: Double,
        immediateHazardKm: Double = DEFAULT_IMMEDIATE_HAZARD_KM
    ): FeatureCollection {
        val features = incidents.map { pin ->
            val distanceKm = haversineDistanceKm(
                centerLat,
                centerLng,
                pin.latitude,
                pin.longitude
            )
            Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).apply {
                addStringProperty("id", pin.id)
                addStringProperty("title", pin.title)
                addStringProperty("description", pin.description)
                addNumberProperty("reportedAtMs", pin.reportedAtMs)
                addNumberProperty("distanceKm", distanceKm)
                addBooleanProperty("isImmediateHazard", distanceKm <= immediateHazardKm)
                addStringProperty("severity", pin.severity.name)
            }
        }
        return FeatureCollection.fromFeatures(features)
    }

    /**
     * Builds a MapLibre GeoJSON [FeatureCollection] for [ServiceMarkersLayer].
     *
     * GeoJSON Point coordinates follow `[longitude, latitude]` order and include
     * `"id"`, `"name"`, `"category"`, `"contactNumber"`, `"servicesOffered"`,
     * `"address"`, `"verified"`, and `"distanceKm"`.
     */
    fun buildServicesFeatureCollection(
        services: List<MapServicePin>,
        centerLat: Double,
        centerLng: Double
    ): FeatureCollection {
        val features = services.map { pin ->
            val distanceKm = haversineDistanceKm(
                centerLat,
                centerLng,
                pin.latitude,
                pin.longitude
            )
            Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).apply {
                addStringProperty("id", pin.id)
                addStringProperty("name", pin.name)
                addStringProperty("category", pin.category.name)
                addStringProperty("contactNumber", pin.contactNumber)
                addStringProperty("servicesOffered", pin.servicesOffered.joinToString(", "))
                addStringProperty("address", pin.address)
                addBooleanProperty("verified", pin.verified)
                addNumberProperty("distanceKm", distanceKm)
            }
        }
        return FeatureCollection.fromFeatures(features)
    }

    private inline fun <T> filterWithinRadius(
        items: List<T>,
        centerLat: Double,
        centerLng: Double,
        radiusKm: Double,
        latSelector: (T) -> Double,
        lngSelector: (T) -> Double
    ): List<T> {
        if (radiusKm < 0.0) return emptyList()
        return items.filter { item ->
            haversineDistanceKm(
                centerLat,
                centerLng,
                latSelector(item),
                lngSelector(item)
            ) <= radiusKm
        }
    }
}
