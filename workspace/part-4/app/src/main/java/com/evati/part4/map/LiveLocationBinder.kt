package com.evati.part4.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.evati.part4.contract.SafetyLocationUpdate
import org.maplibre.android.location.LocationComponent
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * Binds live driver coordinates to MapLibre's [LocationComponent] without relying on
 * MapLibre's default internal location engine, and provides an optional Android
 * [LocationManager] fallback for standalone runs.
 */
class LiveLocationBinder(private val context: Context) {

    private val appContext = context.applicationContext
    private var locationComponent: LocationComponent? = null
    private var isActivated: Boolean = false
    private var isTracking: Boolean = true
    private var lastPushedUpdate: SafetyLocationUpdate? = null
    private var standaloneListener: LocationListener? = null

    /**
     * Returns `true` when either fine or coarse location permission has been granted.
     */
    fun hasLocationPermission(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

    /**
     * Activates MapLibre's [LocationComponent] against [style] if location permission is granted.
     * Safe to call repeatedly across style reloads or after runtime permission approval.
     */
    @SuppressLint("MissingPermission")
    fun activate(
        map: MapLibreMap,
        style: Style,
        tracking: Boolean = isTracking
    ): Boolean {
        isTracking = tracking
        if (!hasLocationPermission()) {
            isActivated = false
            return false
        }

        return try {
            val component = map.locationComponent
            val options = LocationComponentActivationOptions.builder(appContext, style)
                .useDefaultLocationEngine(false)
                .build()
            component.activateLocationComponent(options)
            component.isLocationComponentEnabled = true
            component.renderMode = RenderMode.COMPASS
            component.cameraMode = if (tracking) CameraMode.TRACKING else CameraMode.NONE
            locationComponent = component
            isActivated = true
            lastPushedUpdate?.let { pushDriverLocation(it) }
            true
        } catch (_: SecurityException) {
            isActivated = false
            false
        }
    }

    /**
     * Pushes a [SafetyLocationUpdate] into the active [LocationComponent] puck.
     */
    @SuppressLint("MissingPermission")
    fun pushDriverLocation(update: SafetyLocationUpdate) {
        lastPushedUpdate = update
        if (!isActivated || !hasLocationPermission()) return

        val androidLocation = Location(PROVIDER_EVATI_FEED).apply {
            latitude = update.latitude
            longitude = update.longitude
            bearing = update.bearingDegrees
            speed = (update.speedKmh / 3.6).toFloat().coerceAtLeast(0f)
            accuracy = update.accuracyMeters.coerceAtLeast(1f)
            time = update.timestampMs
        }

        try {
            locationComponent?.forceLocationUpdate(androidLocation)
        } catch (_: SecurityException) {
            isActivated = false
        }
    }

    /**
     * Toggles whether the map camera actively follows the driver's live puck.
     */
    @SuppressLint("MissingPermission")
    fun setCameraTracking(tracking: Boolean) {
        isTracking = tracking
        if (!isActivated || !hasLocationPermission()) return
        try {
            locationComponent?.cameraMode =
                if (tracking) CameraMode.TRACKING else CameraMode.NONE
        } catch (_: SecurityException) {
            isActivated = false
        }
    }

    /**
     * Starts an optional [LocationManager] GPS/network listener when standalone mode is used
     * without an external Part 2 [com.evati.part4.contract.LiveDriverLocationFeed].
     */
    @SuppressLint("MissingPermission")
    fun startStandaloneLocationUpdates(onLocationUpdate: (SafetyLocationUpdate) -> Unit) {
        if (!hasLocationPermission()) return
        if (standaloneListener != null) return

        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val update = location.toSafetyUpdate()
                pushDriverLocation(update)
                onLocationUpdate(update)
            }

            @Deprecated("Deprecated in Android API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) = Unit
        }

        try {
            val gpsEnabled = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val networkEnabled = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

            val lastKnown = when {
                gpsEnabled -> manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                networkEnabled -> manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                else -> null
            }
            if (lastKnown != null) {
                val update = lastKnown.toSafetyUpdate()
                pushDriverLocation(update)
                onLocationUpdate(update)
            }

            if (gpsEnabled) {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    MIN_UPDATE_TIME_MS,
                    MIN_UPDATE_DISTANCE_M,
                    listener,
                    Looper.getMainLooper()
                )
            }
            if (networkEnabled) {
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    MIN_UPDATE_TIME_MS,
                    MIN_UPDATE_DISTANCE_M,
                    listener,
                    Looper.getMainLooper()
                )
            }
            standaloneListener = listener
        } catch (_: SecurityException) {
            standaloneListener = null
        }
    }

    /**
     * Stops the standalone [LocationManager] listener if currently registered.
     */
    fun stopStandaloneLocationUpdates() {
        val listener = standaloneListener ?: return
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        try {
            manager?.removeUpdates(listener)
        } catch (_: SecurityException) {
            // Ignore if permission was revoked
        } finally {
            standaloneListener = null
        }
    }

    /**
     * Releases references held by this binder when the hosting map is destroyed.
     */
    fun release() {
        stopStandaloneLocationUpdates()
        locationComponent = null
        isActivated = false
    }

    private fun Location.toSafetyUpdate(): SafetyLocationUpdate {
        return SafetyLocationUpdate(
            latitude = latitude,
            longitude = longitude,
            bearingDegrees = if (hasBearing()) bearing else 0f,
            speedKmh = if (hasSpeed()) speed * 3.6 else 0.0,
            accuracyMeters = if (hasAccuracy()) accuracy else 10f,
            timestampMs = time.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    private companion object {
        const val PROVIDER_EVATI_FEED = "evati-safety-feed"
        const val MIN_UPDATE_TIME_MS = 2000L
        const val MIN_UPDATE_DISTANCE_M = 5f
    }
}
