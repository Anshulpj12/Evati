package com.evati.map

import com.evati.contract.JourneyTelemetrySnapshot
import com.evati.contract.LiveDriverLocationFeed
import com.evati.contract.SafetyLocationUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Adapts the background monitoring service's [JourneyTelemetrySnapshot] stream into
 * [LiveDriverLocationFeed] for the 100 km Safety Map.
 *
 * Emits `null` until a real GPS fix is available (`timestampMs > 0L` and non-zero coordinates).
 */
class LiveDriverLocationAdapter(
    telemetryFlow: StateFlow<JourneyTelemetrySnapshot>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : LiveDriverLocationFeed {

    override val locationUpdates: StateFlow<SafetyLocationUpdate?> = telemetryFlow
        .map { snapshot -> snapshot.toSafetyLocationUpdateOrNull() }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = telemetryFlow.value.toSafetyLocationUpdateOrNull(),
        )

    private fun JourneyTelemetrySnapshot.toSafetyLocationUpdateOrNull(): SafetyLocationUpdate? {
        if (timestampMs <= 0L || (latitude == 0.0 && longitude == 0.0)) return null
        return SafetyLocationUpdate(
            latitude = latitude,
            longitude = longitude,
            bearingDegrees = bearingDegrees,
            speedKmh = speedKmh,
            accuracyMeters = accuracyMeters.coerceAtLeast(1f),
            timestampMs = timestampMs,
        )
    }
}
