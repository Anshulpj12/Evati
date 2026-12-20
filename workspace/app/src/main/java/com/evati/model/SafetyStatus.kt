package com.evati.model

enum class SafetyState(val label: String, val description: String) {
    IDLE("Monitoring Off", "Activate Journey Mode before starting your trip."),
    JOURNEY_ACTIVE("Journey Monitoring Active", "Speed & location monitoring ready."),
    TIMER_COUNTDOWN("Safety Check Active", "Confirm safety before emergency alert triggers."),
    SOS_DISPATCHED("Emergency Alert Sent", "Nearby hospital and users notified."),
}

/**
 * Snapshot displayed on the Home Dashboard combining driver session state with
 * live GPS/speed monitoring telemetry and offline safety map cache status.
 */
data class SafetyOverview(
    val safetyState: SafetyState = SafetyState.IDLE,
    val activeJourneyId: String? = null,
    val activeJourneyStartedAtMs: Long? = null,
    val currentSpeedKmh: Double = 0.0,
    val gpsReady: Boolean = true,
    val offlineMapCached: Boolean = false,
)
