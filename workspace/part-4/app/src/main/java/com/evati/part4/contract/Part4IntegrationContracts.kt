package com.evati.part4.contract

import com.evati.part4.model.HotspotPoint
import com.evati.part4.model.MapServicePin
import com.evati.part4.model.RecentIncidentPin
import kotlinx.coroutines.flow.StateFlow

/**
 * Shared constants governing MapLibre styling, hazard proximity radii, and 100 km safety coverage.
 */
object Part4Constants {
    const val OPENFREEMAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    const val RECENT_ACCIDENT_HIGHLIGHT_KM = 2.0
    const val NEARBY_EMERGENCY_ALERT_KM = 10.0
    const val SAFETY_MAP_COVERAGE_KM = 100.0
}

/**
 * Real-time driver telemetry snapshot fed into the Safety Map from Part 2 / location services.
 */
data class SafetyLocationUpdate(
    val latitude: Double,
    val longitude: Double,
    val bearingDegrees: Float = 0f,
    val speedKmh: Double = 0.0,
    val accuracyMeters: Float = 10f,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Contract for streaming live driver GPS coordinates into the Part 4 Safety Map.
 */
interface LiveDriverLocationFeed {
    val locationUpdates: StateFlow<SafetyLocationUpdate?>
}

/**
 * Contract for supplying verified providers, accident hotspots, and recent incidents from Part 3 / Firestore.
 */
interface SafetyMapDataFeed {
    val verifiedProviders: StateFlow<List<MapServicePin>>
    val hotspots: StateFlow<List<HotspotPoint>>
    val recentIncidents: StateFlow<List<RecentIncidentPin>>
}

/**
 * Host navigation and emergency action callbacks invoked by the Part 4 Safety Map UI.
 */
interface SafetyMapHostActions {
    fun onBackClick() = Unit
    fun onCallEmergencyProvider(contactNumber: String) = Unit
    fun onTriggerManualSos() = Unit
}
