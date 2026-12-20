package com.evati.permissions

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Android wrapper around [PermissionPolicy] for checking runtime location and notification
 * permissions cleanly.
 */
object LocationPermissionHelper {

    fun currentStatus(context: Context): PermissionPolicy.Status {
        val fine = isGranted(context, PermissionPolicy.ACCESS_FINE_LOCATION)
        val coarse = isGranted(context, PermissionPolicy.ACCESS_COARSE_LOCATION)
        val background = if (Build.VERSION.SDK_INT >= PermissionPolicy.API_BACKGROUND_LOCATION) {
            isGranted(context, PermissionPolicy.ACCESS_BACKGROUND_LOCATION)
        } else {
            true
        }
        val notifications = if (Build.VERSION.SDK_INT >= PermissionPolicy.API_POST_NOTIFICATIONS) {
            isGranted(context, PermissionPolicy.POST_NOTIFICATIONS)
        } else {
            true
        }
        return PermissionPolicy.Status(
            fineLocationGranted = fine,
            coarseLocationGranted = coarse,
            backgroundLocationGranted = background,
            notificationsGranted = notifications,
        )
    }

    fun nextDecision(context: Context): PermissionPolicy.Decision =
        PermissionPolicy.evaluate(
            sdkInt = Build.VERSION.SDK_INT,
            status = currentStatus(context),
        )

    fun hasLocationForegroundPermission(context: Context): Boolean =
        currentStatus(context).foregroundLocationGranted

    fun hasBackgroundLocationPermission(context: Context): Boolean =
        currentStatus(context).backgroundLocationGranted

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
