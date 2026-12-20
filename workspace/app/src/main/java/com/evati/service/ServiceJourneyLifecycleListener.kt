package com.evati.service

import android.content.Context
import com.evati.contract.JourneyLifecycleListener

/**
 * Concrete [JourneyLifecycleListener] starting and stopping [JourneyMonitoringService]
 * when Journey Mode is toggled from the dashboard.
 */
class ServiceJourneyLifecycleListener(
    context: Context,
) : JourneyLifecycleListener {

    private val appContext = context.applicationContext

    override fun onJourneyModeActivated(journeyId: String, driverUid: String, vehicleId: String) {
        JourneyMonitoringService.startJourney(
            context = appContext,
            journeyId = journeyId,
            driverUid = driverUid,
            vehicleId = vehicleId,
        )
    }

    override fun onJourneyModeStopped(journeyId: String) {
        JourneyMonitoringService.stopJourney(appContext)
    }
}
