package com.evati.service

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.evati.detection.LocationFix
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Wraps [FusedLocationProviderClient] and translates Android Location updates into pure
 * [LocationFix] objects for the crash detection engine.
 */
class LocationUpdatesManager(
    context: Context,
    private val updateIntervalMs: Long = 2_000L,
    private val fastestIntervalMs: Long = 1_000L,
) {
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context.applicationContext)

    private var callback: LocationCallback? = null

    /**
     * Starts continuous high-accuracy location updates. Fixes lacking a real speed measurement
     * (`!location.hasSpeed()`) are dropped rather than fabricating `0.0` speed, preventing false
     * speed-drop triggers during cruising.
     */
    @SuppressLint("MissingPermission")
    fun startUpdates(onFix: (LocationFix) -> Unit) {
        if (callback != null) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, updateIntervalMs)
            .setMinUpdateIntervalMillis(fastestIntervalMs)
            .build()

        val locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    if (!location.hasSpeed()) continue
                    val accuracy = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE
                    val bearing = if (location.hasBearing()) location.bearing else 0f
                    onFix(
                        LocationFix(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            speedMps = location.speed.toDouble(),
                            accuracyMeters = accuracy,
                            timestampMs = location.time,
                            bearingDegrees = bearing,
                        ),
                    )
                }
            }
        }

        callback = locationCallback
        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    /**
     * Fetches a single fresh location fix (or falls back to last-known location) within
     * [timeoutMs], used as a fallback when Manual SOS is triggered from `IDLE`.
     */
    @SuppressLint("MissingPermission")
    suspend fun getSingleOrLastLocation(timeoutMs: Long = 3_000L): LocationFix? {
        val current = withTimeoutOrNull(timeoutMs) {
            val cts = CancellationTokenSource()
            try {
                suspendCancellableCoroutine<Location?> { cont ->
                    cont.invokeOnCancellation { cts.cancel() }
                    fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                        .addOnSuccessListener { location ->
                            if (cont.isActive) cont.resume(location)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(null)
                        }
                        .addOnCanceledListener {
                            if (cont.isActive) cont.resume(null)
                        }
                }
            } finally {
                cts.cancel()
            }
        }

        val resolved = current ?: withTimeoutOrNull(1_000L) {
            suspendCancellableCoroutine<Location?> { cont ->
                fusedClient.lastLocation
                    .addOnSuccessListener { location ->
                        if (cont.isActive) cont.resume(location)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
                    .addOnCanceledListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }
        }

        return resolved?.let { location ->
            LocationFix(
                latitude = location.latitude,
                longitude = location.longitude,
                speedMps = if (location.hasSpeed()) location.speed.toDouble() else 0.0,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE,
                timestampMs = location.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                bearingDegrees = if (location.hasBearing()) location.bearing else 0f,
            )
        }
    }

    fun stopUpdates() {
        val active = callback ?: return
        fusedClient.removeLocationUpdates(active)
        callback = null
    }
}
