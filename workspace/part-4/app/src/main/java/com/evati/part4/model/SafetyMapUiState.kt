package com.evati.part4.model

/**
 * Lifecycle state of the 100 km offline MapLibre tile cache.
 */
enum class OfflineCacheStatus {
    IDLE,
    DOWNLOADING,
    READY,
    OFFLINE_MODE,
    ERROR
}

/**
 * Summary of a cached MapLibre offline region persisted on device.
 */
data class CachedRegionSummary(
    val regionId: Long,
    val regionName: String,
    val completedResources: Long,
    val requiredResources: Long,
    val completedBytes: Long,
    val isComplete: Boolean
)

/**
 * Union representing whichever map marker the driver has currently selected.
 */
sealed interface SelectedMapItem {
    data class Service(
        val pin: MapServicePin,
        val distanceKm: Double
    ) : SelectedMapItem

    data class Incident(
        val pin: RecentIncidentPin,
        val distanceKm: Double,
        val isImmediateHazard: Boolean
    ) : SelectedMapItem
}

/**
 * Immutable UI state driving the Evati Part 4 Safety Map screen.
 */
data class SafetyMapUiState(
    val driverLatitude: Double = 12.9716,
    val driverLongitude: Double = 77.5946,
    val driverBearingDeg: Float = 0f,
    val driverSpeedKmh: Double = 0.0,
    val hasLocationPermission: Boolean = false,
    val hasGpsFix: Boolean = false,
    val isTrackingDriver: Boolean = true,
    val is100KmOverviewActive: Boolean = false,
    val isStyleLoaded: Boolean = false,
    val isOfflineFallbackActive: Boolean = false,
    val showHotspots: Boolean = true,
    val showRecentAlerts: Boolean = true,
    val selectedCategories: Set<ServiceCategory> = ServiceCategory.entries.toSet(),
    val servicePins: List<MapServicePin> = emptyList(),
    val hotspots: List<HotspotPoint> = emptyList(),
    val recentIncidents: List<RecentIncidentPin> = emptyList(),
    val immediateHazardCount: Int = 0,
    val nearby10KmAlertCount: Int = 0,
    val nearestHazardKm: Double? = null,
    val selectedItem: SelectedMapItem? = null,
    val offlineStatus: OfflineCacheStatus = OfflineCacheStatus.IDLE,
    val offlineDownloadProgress: Int = 0,
    val offlineMessage: String? = null,
    val cachedRegions: List<CachedRegionSummary> = emptyList(),
    val lastCacheSyncMs: Long = 0L
)
