package com.evati.part4.map

import android.content.Context
import android.graphics.RectF
import com.evati.part4.contract.Part4Constants
import com.evati.part4.contract.SafetyLocationUpdate
import com.evati.part4.layers.HotspotHeatmapLayer
import com.evati.part4.layers.RecentAccidentLayer
import com.evati.part4.layers.SafetyGeoJsonBuilder
import com.evati.part4.layers.ServiceMarkersLayer
import com.evati.part4.model.SafetyMapUiState
import kotlin.math.cos
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * Coordinates the MapLibre map instance, OpenFreeMap style loading, safety overlay layers,
 * marker hit-testing, live driver puck binding, and 100 km / driver-focused camera movements.
 *
 * Intentionally omits turn-by-turn routing overlays to stay aligned with Evati Part 4 scope.
 */
class SafetyMapController(
    private val context: Context,
    private val onServiceTapped: (String) -> Unit,
    private val onIncidentTapped: (String) -> Unit,
    private val onStyleLoadedCallback: () -> Unit = {},
    private val onUserPanMap: () -> Unit = {}
) {

    private val appContext = context.applicationContext
    val liveLocationBinder = LiveLocationBinder(appContext)

    private var mapLibreMap: MapLibreMap? = null
    private var loadedStyle: Style? = null
    private var latestState: SafetyMapUiState? = null
    private var listenersRegistered: Boolean = false
    private var hasActivatedLocationOnStyle: Boolean = false

    private val mapClickListener = MapLibreMap.OnMapClickListener { latLng ->
        val map = mapLibreMap ?: return@OnMapClickListener false
        val screenPoint = map.projection.toScreenLocation(latLng)
        val tapRect = RectF(
            screenPoint.x - TOUCH_TOLERANCE_PX,
            screenPoint.y - TOUCH_TOLERANCE_PX,
            screenPoint.x + TOUCH_TOLERANCE_PX,
            screenPoint.y + TOUCH_TOLERANCE_PX
        )

        val serviceFeatures = map.queryRenderedFeatures(tapRect, ServiceMarkersLayer.LAYER_ID)
        val serviceId = serviceFeatures.firstOrNull()?.getStringProperty("id")
        if (!serviceId.isNullOrBlank()) {
            onServiceTapped(serviceId)
            return@OnMapClickListener true
        }

        val immediateFeatures = map.queryRenderedFeatures(
            tapRect,
            RecentAccidentLayer.RECENT_CIRCLE_LAYER_ID
        )
        val immediateId = immediateFeatures.firstOrNull()?.getStringProperty("id")
        if (!immediateId.isNullOrBlank()) {
            onIncidentTapped(immediateId)
            return@OnMapClickListener true
        }

        val nearbyFeatures = map.queryRenderedFeatures(
            tapRect,
            RecentAccidentLayer.NEARBY_ALERT_CIRCLE_LAYER_ID
        )
        val nearbyId = nearbyFeatures.firstOrNull()?.getStringProperty("id")
        if (!nearbyId.isNullOrBlank()) {
            onIncidentTapped(nearbyId)
            return@OnMapClickListener true
        }

        false
    }

    private val cameraMoveStartedListener = MapLibreMap.OnCameraMoveStartedListener { reason ->
        if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
            liveLocationBinder.setCameraTracking(false)
            onUserPanMap()
        }
    }

    /**
     * Binds the [MapLibreMap] once inside `MapView.getMapAsync`, loads the OpenFreeMap style,
     * attaches safety layers on style load, and registers tap/gesture listeners.
     */
    fun attachMap(map: MapLibreMap, initialState: SafetyMapUiState) {
        mapLibreMap = map
        val effectiveInitial = latestState ?: initialState
        latestState = effectiveInitial
        hasActivatedLocationOnStyle = false

        map.uiSettings.apply {
            isCompassEnabled = true
            isLogoEnabled = true
            isAttributionEnabled = true
            isTiltGesturesEnabled = false
        }

        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(effectiveInitial.driverLatitude, effectiveInitial.driverLongitude))
                    .zoom(DEFAULT_DRIVER_ZOOM)
                    .build()
            )
        )

        if (!listenersRegistered) {
            map.addOnMapClickListener(mapClickListener)
            map.addOnCameraMoveStartedListener(cameraMoveStartedListener)
            listenersRegistered = true
        }

        map.setStyle(Style.Builder().fromUri(Part4Constants.OPENFREEMAP_STYLE_URL)) { style ->
            loadedStyle = style
            hasActivatedLocationOnStyle = false
            latestState?.let { applyStateToStyle(it, map, style) }
            onStyleLoadedCallback()
        }
    }

    /**
     * Updates map GeoJSON sources, layer visibility, and live driver location puck from [state].
     */
    fun renderState(state: SafetyMapUiState) {
        latestState = state
        val map = mapLibreMap ?: return
        val style = loadedStyle ?: return
        if (!style.isFullyLoaded) return
        applyStateToStyle(state, map, style)
    }

    /**
     * Smoothly animates the camera back onto the driver's position and re-enables puck tracking.
     */
    fun recenterOnDriver(lat: Double, lng: Double, zoom: Double = DEFAULT_DRIVER_ZOOM) {
        val map = mapLibreMap ?: return
        val position = CameraPosition.Builder()
            .target(LatLng(lat, lng))
            .zoom(zoom)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(position), CAMERA_ANIMATION_MS)
        liveLocationBinder.setCameraTracking(true)
    }

    /**
     * Fits the camera to an overview covering approximately 100 km around ([lat], [lng]).
     */
    fun fit100KmOverview(lat: Double, lng: Double) {
        val map = mapLibreMap ?: return
        liveLocationBinder.setCameraTracking(false)
        val bounds = compute100KmBounds(lat, lng, Part4Constants.SAFETY_MAP_COVERAGE_KM)
        val paddingPx = (OVERVIEW_PADDING_DP * appContext.resources.displayMetrics.density).toInt()
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx), CAMERA_ANIMATION_MS)
    }

    /**
     * Releases map callbacks and standalone location listeners when the MapView is destroyed.
     */
    fun cleanup() {
        val map = mapLibreMap
        if (map != null && listenersRegistered) {
            map.removeOnMapClickListener(mapClickListener)
            map.removeOnCameraMoveStartedListener(cameraMoveStartedListener)
        }
        listenersRegistered = false
        hasActivatedLocationOnStyle = false
        loadedStyle = null
        mapLibreMap = null
        liveLocationBinder.release()
    }

    private fun applyStateToStyle(
        state: SafetyMapUiState,
        map: MapLibreMap,
        style: Style
    ) {
        val hotspotsFc = SafetyGeoJsonBuilder.buildHotspotsFeatureCollection(
            hotspots = state.hotspots,
            centerLat = state.driverLatitude,
            centerLng = state.driverLongitude
        )
        HotspotHeatmapLayer.attachOrUpdate(
            style = style,
            featureCollection = hotspotsFc,
            visible = state.showHotspots
        )

        val incidentsFc = SafetyGeoJsonBuilder.buildRecentIncidentsFeatureCollection(
            incidents = state.recentIncidents,
            centerLat = state.driverLatitude,
            centerLng = state.driverLongitude,
            immediateHazardKm = Part4Constants.RECENT_ACCIDENT_HIGHLIGHT_KM
        )
        RecentAccidentLayer.attachOrUpdate(
            style = style,
            featureCollection = incidentsFc,
            visible = state.showRecentAlerts
        )

        val filteredServices = state.servicePins.filter { it.category in state.selectedCategories }
        val servicesFc = SafetyGeoJsonBuilder.buildServicesFeatureCollection(
            services = filteredServices,
            centerLat = state.driverLatitude,
            centerLng = state.driverLongitude
        )
        ServiceMarkersLayer.attachOrUpdate(
            context = appContext,
            style = style,
            featureCollection = servicesFc,
            visible = true
        )

        val shouldTrack = state.isTrackingDriver && !state.is100KmOverviewActive
        if (state.hasLocationPermission && !hasActivatedLocationOnStyle) {
            hasActivatedLocationOnStyle = liveLocationBinder.activate(
                map = map,
                style = style,
                tracking = shouldTrack
            )
        }
        liveLocationBinder.setCameraTracking(shouldTrack)
        liveLocationBinder.pushDriverLocation(
            SafetyLocationUpdate(
                latitude = state.driverLatitude,
                longitude = state.driverLongitude,
                bearingDegrees = state.driverBearingDeg,
                speedKmh = state.driverSpeedKmh
            )
        )
    }

    private fun compute100KmBounds(
        centerLat: Double,
        centerLng: Double,
        radiusKm: Double
    ): LatLngBounds {
        val clampedLat = centerLat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val latDelta = Math.toDegrees(radiusKm / EARTH_RADIUS_KM)
        val cosLat = cos(Math.toRadians(clampedLat)).coerceAtLeast(0.01)
        val lngDelta = Math.toDegrees(radiusKm / (EARTH_RADIUS_KM * cosLat))

        val north = (clampedLat + latDelta).coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val south = (clampedLat - latDelta).coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val east = (centerLng + lngDelta).coerceIn(-180.0, 180.0)
        val west = (centerLng - lngDelta).coerceIn(-180.0, 180.0)

        return LatLngBounds.Builder()
            .include(LatLng(north, east))
            .include(LatLng(south, west))
            .build()
    }

    companion object {
        const val DEFAULT_DRIVER_ZOOM = 11.5
        private const val TOUCH_TOLERANCE_PX = 24f
        private const val CAMERA_ANIMATION_MS = 650
        private const val OVERVIEW_PADDING_DP = 44f
        private const val EARTH_RADIUS_KM = 6371.0088
        private const val MAX_MERCATOR_LAT = 85.0511
    }
}
