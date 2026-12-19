package com.evati.part2.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import com.evati.part2.detection.LocationFix
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Wraps [FusedLocationProviderClient] and translates Android Location updates into pure
 * [LocationFix] objects for the crash detection engine.
 */
class LocationUpdatesManager(
    context: Context,
    private val updateIntervalMs: Long = 2_000L,
    private val fastestIntervalMs: Long = 1_000L
) {
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context.applicationContext)

    private var callback: LocationCallback? = null

    @SuppressLint("MissingPermission")
    fun startUpdates(onFix: (LocationFix) -> Unit) {
        if (callback != null) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, updateIntervalMs)
            .setMinUpdateIntervalMillis(fastestIntervalMs)
            .build()

        val locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    val speedMps = if (location.hasSpeed()) location.speed.toDouble() else 0.0
                    val accuracy = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE
                    onFix(
                        LocationFix(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            speedMps = speedMps,
                            accuracyMeters = accuracy,
                            timestampMs = location.time
                        )
                    )
                }
            }
        }

        callback = locationCallback
        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    fun stopUpdates() {
        val active = callback ?: return
        fusedClient.removeLocationUpdates(active)
        callback = null
    }
}
