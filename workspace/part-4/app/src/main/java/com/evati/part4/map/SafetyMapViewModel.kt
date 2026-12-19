package com.evati.part4.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.evati.part4.contract.LiveDriverLocationFeed
import com.evati.part4.contract.Part4Constants
import com.evati.part4.contract.SafetyLocationUpdate
import com.evati.part4.contract.SafetyMapDataFeed
import com.evati.part4.layers.SafetyGeoJsonBuilder
import com.evati.part4.model.HotspotPoint
import com.evati.part4.model.IncidentSeverity
import com.evati.part4.model.MapServicePin
import com.evati.part4.model.OfflineCacheStatus
import com.evati.part4.model.RecentIncidentPin
import com.evati.part4.model.SafetyMapUiState
import com.evati.part4.model.SelectedMapItem
import com.evati.part4.model.ServiceCategory
import com.evati.part4.offline.LocalSafetyDataCache
import com.evati.part4.offline.OfflineMapCacheManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One-shot camera actions dispatched from [SafetyMapViewModel] to [SafetyMapController].
 */
sealed interface SafetyCameraCommand {
    data class RecenterOnDriver(
        val latitude: Double,
        val longitude: Double,
        val zoom: Double = SafetyMapController.DEFAULT_DRIVER_ZOOM
    ) : SafetyCameraCommand

    data class Fit100KmOverview(
        val latitude: Double,
        val longitude: Double
    ) : SafetyCameraCommand
}

/**
 * ViewModel driving the Evati Part 4 100 km Safety Map.
 *
 * Implements offline-first startup from [LocalSafetyDataCache], live telemetry integration via
 * optional [LiveDriverLocationFeed], Firestore/Part 3 sync via optional [SafetyMapDataFeed],
 * 1–2 km / 10 km / 100 km spatial filtering via [SafetyGeoJsonBuilder], and 100 km offline vector
 * tile caching via [OfflineMapCacheManager].
 */
class SafetyMapViewModel(
    application: Application,
    private val localSafetyDataCache: LocalSafetyDataCache,
    private val offlineMapCacheManager: OfflineMapCacheManager,
    private val liveDriverLocationFeed: LiveDriverLocationFeed? = null,
    private val safetyMapDataFeed: SafetyMapDataFeed? = null
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SafetyMapUiState())
    val uiState: StateFlow<SafetyMapUiState> = _uiState.asStateFlow()

    private val _cameraCommands = MutableSharedFlow<SafetyCameraCommand>(extraBufferCapacity = 8)
    val cameraCommands: SharedFlow<SafetyCameraCommand> = _cameraCommands.asSharedFlow()

    private var rawServices: List<MapServicePin> = emptyList()
    private var rawHotspots: List<HotspotPoint> = emptyList()
    private var rawIncidents: List<RecentIncidentPin> = emptyList()
    private var demoStepIndex: Int = 0

    init {
        loadInitialCacheOrSeedDemo()
        observeOfflineCacheManager()
        observeLiveLocationFeed()
        observeRemoteSafetyFeed()
        offlineMapCacheManager.refreshCachedRegions()
    }

    private fun loadInitialCacheOrSeedDemo() {
        viewModelScope.launch {
            val snapshot = localSafetyDataCache.loadSnapshot()
            if (snapshot.services.isEmpty() &&
                snapshot.hotspots.isEmpty() &&
                snapshot.incidents.isEmpty()
            ) {
                val seeded = buildSeededDemoData()
                rawServices = seeded.services
                rawHotspots = seeded.hotspots
                rawIncidents = seeded.incidents
                val now = System.currentTimeMillis()
                localSafetyDataCache.saveSnapshot(
                    services = rawServices,
                    hotspots = rawHotspots,
                    incidents = rawIncidents,
                    syncedAtMs = now
                )
                recomputeFilteredState(syncedAtMs = now)
            } else {
                rawServices = snapshot.services
                rawHotspots = snapshot.hotspots
                rawIncidents = snapshot.incidents
                recomputeFilteredState(syncedAtMs = snapshot.syncedAtMs)
            }
        }
    }

    private fun observeOfflineCacheManager() {
        viewModelScope.launch {
            combine(
                offlineMapCacheManager.cacheState,
                offlineMapCacheManager.downloadProgress,
                offlineMapCacheManager.statusMessage,
                offlineMapCacheManager.cachedRegions
            ) { cacheState, progress, message, regions ->
                Quad(cacheState, progress, message, regions)
            }.collect { (cacheState, progress, message, regions) ->
                _uiState.update { current ->
                    val effectiveStatus = if (current.isOfflineFallbackActive) {
                        OfflineCacheStatus.OFFLINE_MODE
                    } else {
                        cacheState
                    }
                    current.copy(
                        offlineStatus = effectiveStatus,
                        offlineDownloadProgress = progress,
                        offlineMessage = if (current.isOfflineFallbackActive) {
                            "Offline preview active using Room safety cache"
                        } else {
                            message
                        },
                        cachedRegions = regions
                    )
                }
            }
        }
    }

    private fun observeLiveLocationFeed() {
        val feed = liveDriverLocationFeed ?: return
        viewModelScope.launch {
            feed.locationUpdates.filterNotNull().collect { update ->
                applyDriverLocation(update)
            }
        }
    }

    private fun observeRemoteSafetyFeed() {
        val feed = safetyMapDataFeed ?: return
        viewModelScope.launch {
            combine(
                feed.verifiedProviders,
                feed.hotspots,
                feed.recentIncidents
            ) { providers, hotspots, incidents ->
                Triple(providers, hotspots, incidents)
            }.collect { (providers, hotspots, incidents) ->
                if (_uiState.value.isOfflineFallbackActive) return@collect
                if (providers.isEmpty() && hotspots.isEmpty() && incidents.isEmpty()) return@collect

                rawServices = providers
                rawHotspots = hotspots
                rawIncidents = incidents
                val now = System.currentTimeMillis()
                localSafetyDataCache.saveSnapshot(
                    services = providers,
                    hotspots = hotspots,
                    incidents = incidents,
                    syncedAtMs = now
                )
                recomputeFilteredState(syncedAtMs = now)
            }
        }
    }

    /**
     * Toggles visibility of a provider category filter chip on the 100 km safety map.
     */
    fun selectCategoryFilter(category: ServiceCategory) {
        _uiState.update { current ->
            val updated = if (category in current.selectedCategories) {
                current.selectedCategories - category
            } else {
                current.selectedCategories + category
            }
            current.copy(selectedCategories = updated)
        }
    }

    /**
     * Toggles visibility of the accident-prone heatmap layer.
     */
    fun toggleHotspots() {
        _uiState.update { it.copy(showHotspots = !it.showHotspots) }
    }

    /**
     * Toggles visibility of the 1–2 km immediate accident and 10 km nearby alert layers.
     */
    fun toggleRecentAlerts() {
        _uiState.update { it.copy(showRecentAlerts = !it.showRecentAlerts) }
    }

    /**
     * Opens the bottom detail sheet for the tapped service marker [serviceId].
     */
    fun onServiceTapped(serviceId: String) {
        val state = _uiState.value
        val pin = state.servicePins.firstOrNull { it.id == serviceId } ?: return
        val distanceKm = SafetyGeoJsonBuilder.haversineDistanceKm(
            state.driverLatitude,
            state.driverLongitude,
            pin.latitude,
            pin.longitude
        )
        _uiState.update {
            it.copy(selectedItem = SelectedMapItem.Service(pin = pin, distanceKm = distanceKm))
        }
    }

    /**
     * Opens the bottom detail sheet for the tapped recent incident or 10 km alert [incidentId].
     */
    fun onIncidentTapped(incidentId: String) {
        val state = _uiState.value
        val pin = state.recentIncidents.firstOrNull { it.id == incidentId } ?: return
        val distanceKm = SafetyGeoJsonBuilder.haversineDistanceKm(
            state.driverLatitude,
            state.driverLongitude,
            pin.latitude,
            pin.longitude
        )
        _uiState.update {
            it.copy(
                selectedItem = SelectedMapItem.Incident(
                    pin = pin,
                    distanceKm = distanceKm,
                    isImmediateHazard = distanceKm <= Part4Constants.RECENT_ACCIDENT_HIGHLIGHT_KM
                )
            )
        }
    }

    /**
     * Dismisses the currently open service or incident bottom sheet.
     */
    fun dismissSelection() {
        _uiState.update { it.copy(selectedItem = null) }
    }

    /**
     * Re-centers the map camera onto the driver's live puck and re-enables camera tracking.
     */
    fun recenterOnDriver() {
        val state = _uiState.value
        _uiState.update {
            it.copy(
                isTrackingDriver = true,
                is100KmOverviewActive = false
            )
        }
        _cameraCommands.tryEmit(
            SafetyCameraCommand.RecenterOnDriver(
                latitude = state.driverLatitude,
                longitude = state.driverLongitude
            )
        )
    }

    /**
     * Toggles between driver-focused tracking and the 100 km safety coverage overview bounds.
     */
    fun toggle100KmOverview() {
        val state = _uiState.value
        val nextOverview = !state.is100KmOverviewActive
        _uiState.update {
            it.copy(
                is100KmOverviewActive = nextOverview,
                isTrackingDriver = !nextOverview
            )
        }
        val command = if (nextOverview) {
            SafetyCameraCommand.Fit100KmOverview(
                latitude = state.driverLatitude,
                longitude = state.driverLongitude
            )
        } else {
            SafetyCameraCommand.RecenterOnDriver(
                latitude = state.driverLatitude,
                longitude = state.driverLongitude
            )
        }
        _cameraCommands.tryEmit(command)
    }

    /**
     * Triggers an offline MapLibre vector tile download covering 100 km around the driver.
     */
    fun download100KmOfflineCache() {
        val state = _uiState.value
        offlineMapCacheManager.cache100KmSafetyRegion(
            centerLat = state.driverLatitude,
            centerLng = state.driverLongitude
        )
    }

    /**
     * Toggles simulated offline fallback mode so the Room snapshot can be verified without network.
     */
    fun toggleOfflinePreviewMode() {
        val nextOffline = !_uiState.value.isOfflineFallbackActive
        if (nextOffline) {
            viewModelScope.launch {
                val cached = localSafetyDataCache.loadSnapshot()
                rawServices = cached.services
                rawHotspots = cached.hotspots
                rawIncidents = cached.incidents
                _uiState.update {
                    it.copy(
                        isOfflineFallbackActive = true,
                        offlineStatus = OfflineCacheStatus.OFFLINE_MODE,
                        offlineMessage = "Offline preview active using Room safety cache"
                    )
                }
                recomputeFilteredState(syncedAtMs = cached.syncedAtMs)
            }
        } else {
            _uiState.update {
                it.copy(
                    isOfflineFallbackActive = false,
                    offlineStatus = offlineMapCacheManager.cacheState.value,
                    offlineMessage = offlineMapCacheManager.statusMessage.value
                )
            }
            safetyMapDataFeed?.let { feed ->
                val providers = feed.verifiedProviders.value
                val hotspots = feed.hotspots.value
                val incidents = feed.recentIncidents.value
                if (providers.isNotEmpty() || hotspots.isNotEmpty() || incidents.isNotEmpty()) {
                    rawServices = providers
                    rawHotspots = hotspots
                    rawIncidents = incidents
                    recomputeFilteredState()
                }
            }
        }
    }

    /**
     * Records runtime location permission approval/denial.
     */
    fun onLocationPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasLocationPermission = granted) }
    }

    /**
     * Marks the MapLibre OpenFreeMap style as loaded and ready for layer rendering.
     */
    fun onStyleLoaded() {
        _uiState.update { it.copy(isStyleLoaded = true) }
    }

    /**
     * Disables auto-tracking when the driver manually pans or zooms the map.
     */
    fun onUserPanMap() {
        _uiState.update {
            it.copy(
                isTrackingDriver = false,
                is100KmOverviewActive = false
            )
        }
    }

    /**
     * Applies a GPS update from standalone [android.location.LocationManager] when no external
     * Part 2 [LiveDriverLocationFeed] is attached.
     */
    fun onExternalLocationUpdate(update: SafetyLocationUpdate) {
        if (liveDriverLocationFeed == null) {
            applyDriverLocation(update)
        }
    }

    /**
     * Advances the simulated driver along a corridor to test the live puck and dynamic
     * 1–2 km immediate hazard / 10 km nearby alert proximity calculations.
     */
    fun simulateDriverStep() {
        demoStepIndex = (demoStepIndex + 1) % DEMO_CORRIDOR.size
        val waypoint = DEMO_CORRIDOR[demoStepIndex]
        applyDriverLocation(
            SafetyLocationUpdate(
                latitude = waypoint.latitude,
                longitude = waypoint.longitude,
                bearingDegrees = waypoint.bearingDeg,
                speedKmh = waypoint.speedKmh,
                accuracyMeters = 6f,
                timestampMs = System.currentTimeMillis()
            )
        )
        if (_uiState.value.isTrackingDriver && !_uiState.value.is100KmOverviewActive) {
            _cameraCommands.tryEmit(
                SafetyCameraCommand.RecenterOnDriver(
                    latitude = waypoint.latitude,
                    longitude = waypoint.longitude
                )
            )
        }
    }

    private fun applyDriverLocation(update: SafetyLocationUpdate) {
        _uiState.update {
            it.copy(
                driverLatitude = update.latitude,
                driverLongitude = update.longitude,
                driverBearingDeg = update.bearingDegrees,
                driverSpeedKmh = update.speedKmh,
                hasGpsFix = true
            )
        }
        recomputeFilteredState()
    }

    private fun recomputeFilteredState(syncedAtMs: Long? = null) {
        _uiState.update { current ->
            val lat = current.driverLatitude
            val lng = current.driverLongitude

            val servicesIn100Km = SafetyGeoJsonBuilder.filterServicesWithinRadius(
                pins = rawServices,
                centerLat = lat,
                centerLng = lng,
                radiusKm = Part4Constants.SAFETY_MAP_COVERAGE_KM
            )
            val hotspotsIn100Km = SafetyGeoJsonBuilder.filterHotspotsWithinRadius(
                hotspots = rawHotspots,
                centerLat = lat,
                centerLng = lng,
                radiusKm = Part4Constants.SAFETY_MAP_COVERAGE_KM
            )
            val incidentsIn100Km = SafetyGeoJsonBuilder.filterRecentIncidentsWithinRadius(
                incidents = rawIncidents,
                centerLat = lat,
                centerLng = lng,
                radiusKm = Part4Constants.SAFETY_MAP_COVERAGE_KM
            )

            val immediateHazards = SafetyGeoJsonBuilder.findImmediateHazards1To2Km(
                incidents = incidentsIn100Km,
                centerLat = lat,
                centerLng = lng,
                maxKm = Part4Constants.RECENT_ACCIDENT_HIGHLIGHT_KM
            )
            val nearbyAlerts = SafetyGeoJsonBuilder.findNearbyAlerts10Km(
                incidents = incidentsIn100Km,
                centerLat = lat,
                centerLng = lng,
                maxKm = Part4Constants.NEARBY_EMERGENCY_ALERT_KM
            )
            val nearestHazardKm = incidentsIn100Km.minOfOrNull { incident ->
                SafetyGeoJsonBuilder.haversineDistanceKm(
                    lat,
                    lng,
                    incident.latitude,
                    incident.longitude
                )
            }

            val updatedSelection = when (val selected = current.selectedItem) {
                is SelectedMapItem.Service -> {
                    val dist = SafetyGeoJsonBuilder.haversineDistanceKm(
                        lat,
                        lng,
                        selected.pin.latitude,
                        selected.pin.longitude
                    )
                    selected.copy(distanceKm = dist)
                }

                is SelectedMapItem.Incident -> {
                    val dist = SafetyGeoJsonBuilder.haversineDistanceKm(
                        lat,
                        lng,
                        selected.pin.latitude,
                        selected.pin.longitude
                    )
                    selected.copy(
                        distanceKm = dist,
                        isImmediateHazard = dist <= Part4Constants.RECENT_ACCIDENT_HIGHLIGHT_KM
                    )
                }

                null -> null
            }

            current.copy(
                servicePins = servicesIn100Km,
                hotspots = hotspotsIn100Km,
                recentIncidents = incidentsIn100Km,
                immediateHazardCount = immediateHazards.size,
                nearby10KmAlertCount = nearbyAlerts.size,
                nearestHazardKm = nearestHazardKm,
                selectedItem = updatedSelection,
                lastCacheSyncMs = syncedAtMs ?: current.lastCacheSyncMs
            )
        }
    }

    private fun buildSeededDemoData(): SeededSafetyDataset {
        val now = System.currentTimeMillis()
        val services = listOf(
            MapServicePin(
                id = "hosp-st-marthas",
                name = "St. Martha's Trauma Center",
                category = ServiceCategory.HOSPITAL,
                latitude = 12.9672,
                longitude = 77.5868,
                contactNumber = "+918022275081",
                servicesOffered = listOf("TRAUMA_CARE", "ICU", "24X7_ER", "ORTHOPEDIC"),
                address = "Nrupathunga Rd, Sampangi Rama Nagar, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "hosp-manipal-hal",
                name = "Manipal Emergency & Trauma Hospital",
                category = ServiceCategory.HOSPITAL,
                latitude = 12.9585,
                longitude = 77.6488,
                contactNumber = "+918025024444",
                servicesOffered = listOf("LEVEL1_TRAUMA", "CARDIAC_ICU", "BLOOD_BANK"),
                address = "98 HAL Old Airport Rd, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "hosp-aster-hebbal",
                name = "Aster CMI Trauma & Critical Care",
                category = ServiceCategory.HOSPITAL,
                latitude = 13.0542,
                longitude = 77.5919,
                contactNumber = "+918043420100",
                servicesOffered = listOf("TRAUMA_CARE", "NEURO_ER", "AMBULANCE_BAY"),
                address = "NH-44 Sahakara Nagar, Hebbal, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "amb-als-108",
                name = "Evati Rapid ALS Ambulance 108",
                category = ServiceCategory.AMBULANCE,
                latitude = 12.9768,
                longitude = 77.6032,
                contactNumber = "108",
                servicesOffered = listOf("ALS_VENTILATOR", "DEFIBRILLATOR", "PARAMEDIC_CREW"),
                address = "MG Road Dispatch Bay, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "amb-st-johns",
                name = "St. John's Cardiac Ambulance",
                category = ServiceCategory.AMBULANCE,
                latitude = 12.9296,
                longitude = 77.6212,
                contactNumber = "+918022065000",
                servicesOffered = listOf("CARDIAC_SUPPORT", "BLS_RAPID", "24X7_DISPATCH"),
                address = "Sarjapur Main Rd, Koramangala, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "shop-highway-towing",
                name = "Highway 24x7 Towing & Tyre Repair",
                category = ServiceCategory.SHOP,
                latitude = 12.9912,
                longitude = 77.5718,
                contactNumber = "+919845011223",
                servicesOffered = listOf("FLATBED_TOW", "TYRE_RECOVERY", "BATTERY_JUMP"),
                address = "Sankey Rd Service Lane, Malleswaram, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "shop-metro-ev-assist",
                name = "Metro EV & Mechanical Roadside Aid",
                category = ServiceCategory.SHOP,
                latitude = 12.9445,
                longitude = 77.6125,
                contactNumber = "+919900144556",
                servicesOffered = listOf("EV_TOW", "BRAKE_REPAIR", "ACCIDENT_RECOVERY"),
                address = "Hosur Main Rd, Adugodi, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "svc-fire-rescue",
                name = "Central Fire & Crash Rescue Unit",
                category = ServiceCategory.EMERGENCY_SERVICE,
                latitude = 12.9789,
                longitude = 77.5891,
                contactNumber = "101",
                servicesOffered = listOf("HYDRAULIC_EXTRACTION", "HAZMAT", "FIRE_RESCUE"),
                address = "Cubbon Park Perimeter Rd, Bengaluru",
                verified = true
            ),
            MapServicePin(
                id = "svc-nhai-patrol",
                name = "NHAI Highway Safety Patrol",
                category = ServiceCategory.EMERGENCY_SERVICE,
                latitude = 13.0915,
                longitude = 77.5964,
                contactNumber = "1033",
                servicesOffered = listOf("HIGHWAY_PATROL", "TRAFFIC_CONES", "TOW_COORDINATION"),
                address = "NH-44 Yelahanka Toll Plaza, Bengaluru",
                verified = true
            )
        )

        val hotspots = listOf(
            HotspotPoint(
                id = "hs-silk-board",
                latitude = 12.9177,
                longitude = 77.6238,
                incidentCount = 45,
                riskScore = 1.00,
                areaLabel = "Silk Board Junction",
                lastUpdatedMs = now - 35 * 60_000L
            ),
            HotspotPoint(
                id = "hs-hebbal-flyover",
                latitude = 13.0358,
                longitude = 77.5970,
                incidentCount = 34,
                riskScore = 0.88,
                areaLabel = "Hebbal Flyover Merge",
                lastUpdatedMs = now - 70 * 60_000L
            ),
            HotspotPoint(
                id = "hs-kr-puram",
                latitude = 13.0012,
                longitude = 77.6950,
                incidentCount = 22,
                riskScore = 0.68,
                areaLabel = "KR Puram Hanging Bridge",
                lastUpdatedMs = now - 2 * 3_600_000L
            ),
            HotspotPoint(
                id = "hs-tin-factory",
                latitude = 12.9965,
                longitude = 77.6691,
                incidentCount = 12,
                riskScore = 0.48,
                areaLabel = "Tin Factory Ring Rd",
                lastUpdatedMs = now - 4 * 3_600_000L
            ),
            HotspotPoint(
                id = "hs-yeshwanthpur",
                latitude = 13.0285,
                longitude = 77.5409,
                incidentCount = 6,
                riskScore = 0.30,
                areaLabel = "Yeshwanthpur Circle",
                lastUpdatedMs = now - 6 * 3_600_000L
            ),
            HotspotPoint(
                id = "hs-cubbon-curve",
                latitude = 12.9762,
                longitude = 77.5924,
                incidentCount = 2,
                riskScore = 0.18,
                areaLabel = "Queen's Statue Junction",
                lastUpdatedMs = now - 9 * 3_600_000L
            )
        )

        val incidents = listOf(
            // ~1.10 km from default (12.9716, 77.5946) -> triggers 1–2 km Immediate Hazard banner
            RecentIncidentPin(
                id = "inc-immediate-mg-flyover",
                title = "Multi-vehicle collision on Queens Rd Junction",
                description = "Two cars and a scooter involved near traffic island; right lane blocked. Ambulance dispatched.",
                latitude = 12.9815,
                longitude = 77.5946,
                reportedAtMs = now - 4 * 60_000L,
                severity = IncidentSeverity.CRITICAL
            ),
            // ~6.49 km from default (12.9716, 77.5946) -> 10 km Nearby Emergency Alert
            RecentIncidentPin(
                id = "inc-nearby-orr-spill",
                title = "Stalled truck & oil spill on Outer Ring Rd",
                description = "Heavy cargo vehicle stalled before Hebbal ramp; slippery left lane reported by nearby drivers.",
                latitude = 13.0300,
                longitude = 77.5946,
                reportedAtMs = now - 14 * 60_000L,
                severity = IncidentSeverity.HIGH
            ),
            // ~4.1 km from default -> second 10 km Nearby Emergency Alert
            RecentIncidentPin(
                id = "inc-nearby-koramangala",
                title = "Waterlogging & signal outage at Diary Circle",
                description = "Reduced braking grip and unlit intersection; proceed at low speed.",
                latitude = 12.9380,
                longitude = 77.6100,
                reportedAtMs = now - 26 * 60_000L,
                severity = IncidentSeverity.MODERATE
            ),
            // ~18.9 km from default -> inside 100 km safety map, outside 10 km proximity alert ring
            RecentIncidentPin(
                id = "inc-outer-yelahanka",
                title = "Median barrier repair work on NH-44",
                description = "Single lane taper near Yelahanka bypass.",
                latitude = 13.1400,
                longitude = 77.6200,
                reportedAtMs = now - 48 * 60_000L,
                severity = IncidentSeverity.MODERATE
            )
        )

        return SeededSafetyDataset(services = services, hotspots = hotspots, incidents = incidents)
    }

    /**
     * Factory wiring [SafetyMapViewModel] with Room cache, offline tile manager, and optional
     * Part 2 / Part 3 live data streams.
     */
    class Factory(
        private val application: Application,
        private val localSafetyDataCache: LocalSafetyDataCache,
        private val offlineMapCacheManager: OfflineMapCacheManager,
        private val liveDriverLocationFeed: LiveDriverLocationFeed? = null,
        private val safetyMapDataFeed: SafetyMapDataFeed? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SafetyMapViewModel::class.java)) {
                return SafetyMapViewModel(
                    application = application,
                    localSafetyDataCache = localSafetyDataCache,
                    offlineMapCacheManager = offlineMapCacheManager,
                    liveDriverLocationFeed = liveDriverLocationFeed,
                    safetyMapDataFeed = safetyMapDataFeed
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    private data class SeededSafetyDataset(
        val services: List<MapServicePin>,
        val hotspots: List<HotspotPoint>,
        val incidents: List<RecentIncidentPin>
    )

    private data class DemoWaypoint(
        val latitude: Double,
        val longitude: Double,
        val bearingDeg: Float,
        val speedKmh: Double
    )

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private companion object {
        val DEMO_CORRIDOR = listOf(
            DemoWaypoint(12.9716, 77.5946, 0f, 36.0),
            DemoWaypoint(12.9800, 77.5946, 5f, 28.0),
            DemoWaypoint(13.0050, 77.5946, 2f, 48.0),
            DemoWaypoint(13.0210, 77.5946, 0f, 42.0),
            DemoWaypoint(13.0480, 77.5946, 355f, 54.0)
        )
    }
}
