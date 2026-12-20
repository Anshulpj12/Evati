package com.evati.permissions

/**
 * Pure Kotlin permission decision logic. Contains NO Android imports.
 */
object PermissionPolicy {
    const val ACCESS_FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val ACCESS_COARSE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"
    const val ACCESS_BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
    const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"

    const val API_BACKGROUND_LOCATION = 29
    const val API_POST_NOTIFICATIONS = 33

    enum class Step {
        REQUEST_FOREGROUND_LOCATION,
        REQUEST_BACKGROUND_LOCATION,
        REQUEST_NOTIFICATIONS,
        ALL_GRANTED,
    }

    data class Status(
        val fineLocationGranted: Boolean,
        val coarseLocationGranted: Boolean,
        val backgroundLocationGranted: Boolean,
        val notificationsGranted: Boolean,
    ) {
        val foregroundLocationGranted: Boolean
            get() = fineLocationGranted || coarseLocationGranted
    }

    data class Decision(
        val step: Step,
        val permissionsToRequest: List<String>,
        val canMonitorInForeground: Boolean = step != Step.REQUEST_FOREGROUND_LOCATION,
        val warningMessage: String? = null,
    )

    /**
     * Determines the next runtime permission step in Android's required order:
     * foreground location first (fine OR coarse satisfies foreground access without infinite
     * re-prompts), then background location (API 29+, non-blocking warning if denied because
     * the foreground location service can still run), then notifications (API 33+).
     */
    fun evaluate(sdkInt: Int, status: Status): Decision {
        if (!status.foregroundLocationGranted) {
            return Decision(
                step = Step.REQUEST_FOREGROUND_LOCATION,
                permissionsToRequest = listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION),
                canMonitorInForeground = false,
                warningMessage = "Location permission is required to monitor speed and detect crashes.",
            )
        }
        if (sdkInt >= API_BACKGROUND_LOCATION && !status.backgroundLocationGranted) {
            return Decision(
                step = Step.REQUEST_BACKGROUND_LOCATION,
                permissionsToRequest = listOf(ACCESS_BACKGROUND_LOCATION),
                canMonitorInForeground = true,
                warningMessage = "Background location permission not granted. Monitoring will continue while the foreground service is active.",
            )
        }
        if (sdkInt >= API_POST_NOTIFICATIONS && !status.notificationsGranted) {
            return Decision(
                step = Step.REQUEST_NOTIFICATIONS,
                permissionsToRequest = listOf(POST_NOTIFICATIONS),
                canMonitorInForeground = true,
                warningMessage = "Notifications are disabled. Safety countdown alerts may not be visible.",
            )
        }
        return Decision(
            step = Step.ALL_GRANTED,
            permissionsToRequest = emptyList(),
            canMonitorInForeground = true,
            warningMessage = null,
        )
    }

    /**
     * Lists all runtime permissions applicable on a device running [sdkInt].
     */
    fun requiredPermissionsForSdk(sdkInt: Int): List<String> = buildList {
        add(ACCESS_FINE_LOCATION)
        add(ACCESS_COARSE_LOCATION)
        if (sdkInt >= API_BACKGROUND_LOCATION) {
            add(ACCESS_BACKGROUND_LOCATION)
        }
        if (sdkInt >= API_POST_NOTIFICATIONS) {
            add(POST_NOTIFICATIONS)
        }
    }
}
