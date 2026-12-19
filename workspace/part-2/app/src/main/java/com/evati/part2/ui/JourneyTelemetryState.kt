package com.evati.part2.ui

import com.evati.part2.contract.SafetyState
import com.evati.part2.contract.TriggerSource

/**
 * Immutable UI state emitted by [com.evati.part2.service.JourneyMonitoringService] and observed
 * by [SafetyCheckPromptActivity], Part 1's dashboard, and Part 4's live map.
 */
data class JourneyTelemetryState(
    val journeyId: String = "",
    val isServiceRunning: Boolean = false,
    val safetyState: SafetyState = SafetyState.IDLE,
    val currentSpeedKmh: Double = 0.0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val lastFixTimestampMs: Long = 0L,
    val countdownRemainingSeconds: Long = 0L,
    val extensionsUsed: Int = 0,
    val maxExtensions: Int = 3,
    val sosTriggered: Boolean = false,
    val lastSosTriggerSource: TriggerSource? = null,
    val lastErrorMessage: String? = null
) {
    val extensionsRemaining: Int get() = (maxExtensions - extensionsUsed).coerceAtLeast(0)
}
