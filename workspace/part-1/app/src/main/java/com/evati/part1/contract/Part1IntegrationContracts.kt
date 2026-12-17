package com.evati.part1.contract

import com.evati.part1.model.DriverProfile
import com.evati.part1.model.JourneyRecord
import com.evati.part1.model.Vehicle
import kotlinx.coroutines.flow.StateFlow

/**
 * Integration contracts exposed by Part 1 so Parts 2, 3, and 4 can plug into
 * the driver session, Journey Mode lifecycle, and Journey History during merge.
 */
interface JourneyLifecycleListener {
    fun onJourneyModeActivated(journeyId: String, driverUid: String, vehicleId: String)
    fun onJourneyModeStopped(journeyId: String)
}

interface DriverAlertContextProvider {
    fun getActiveDriverProfile(): DriverProfile?
    fun getActiveVehicle(): Vehicle?
}

interface JourneyHistorySink {
    suspend fun saveCompletedJourney(record: JourneyRecord)
}

interface JourneyTelemetryBridge {
    val currentSpeedKmh: StateFlow<Double>
    val isBackgroundServiceRunning: StateFlow<Boolean>
}
