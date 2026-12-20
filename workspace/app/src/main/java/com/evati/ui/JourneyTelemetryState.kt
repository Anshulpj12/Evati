package com.evati.ui

import com.evati.contract.JourneyTelemetrySnapshot
import com.evati.model.SafetyState
import com.evati.model.TriggerSource

/**
 * Immutable UI state emitted by [com.evati.service.JourneyMonitoringService] and observed
 * by [SafetyCheckPromptActivity], the Home Dashboard, and the Safety Map.
 */
data class JourneyTelemetryState(
    val journeyId: String = "",
    val isServiceRunning: Boolean = false,
    val safetyState: SafetyState = SafetyState.IDLE,
    val currentSpeedKmh: Double = 0.0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val bearingDegrees: Float = 0f,
    val accuracyMeters: Float = 0f,
    val lastFixTimestampMs: Long = 0L,
    val countdownRemainingSeconds: Long = 0L,
    val extensionsUsed: Int = 0,
    val maxExtensions: Int = 3,
    val sosTriggered: Boolean = false,
    val lastSosTriggerSource: TriggerSource? = null,
    val lastErrorMessage: String? = null,
) {
    val extensionsRemaining: Int get() = (maxExtensions - extensionsUsed).coerceAtLeast(0)

    /**
     * Converts this telemetry state into a canonical [JourneyTelemetrySnapshot] for cross-module
     * dashboard and map observers.
     */
    fun toSnapshot(): JourneyTelemetrySnapshot = JourneyTelemetrySnapshot(
        journeyId = journeyId,
        latitude = latitude,
        longitude = longitude,
        bearingDegrees = bearingDegrees,
        speedKmh = currentSpeedKmh,
        accuracyMeters = accuracyMeters,
        timestampMs = lastFixTimestampMs,
        safetyState = safetyState,
        isBackgroundServiceRunning = isServiceRunning,
    )
}
