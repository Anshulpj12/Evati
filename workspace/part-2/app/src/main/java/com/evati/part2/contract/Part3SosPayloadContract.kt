package com.evati.part2.contract

/**
 * Origin of a crash or distress alert. Mirrors `com.evati.part3.model.TriggerSource`.
 */
enum class TriggerSource(val displayName: String) {
    AUTO_TIMER_EXPIRED("Auto Crash Timer"),
    MANUAL_SOS("Manual SOS")
}

/**
 * Isolated mirror of `com.evati.part3.contract.EmergencyDispatchRequest`.
 * Field names, types, defaults, and declaration order match Part 3 exactly.
 */
data class EmergencyDispatchRequest(
    val driverUid: String,
    val driverName: String,
    val driverPhone: String,
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val vehicleId: String = "",
    val vehicleModel: String = "",
    val vehiclePlate: String = "",
    val vehicleType: String = "",
    val vehicleColor: String = "",
    val triggerSource: TriggerSource = TriggerSource.MANUAL_SOS,
    val speedBeforeDropKmh: Double = 0.0,
    val speedAfterDropKmh: Double = 0.0,
    val latitude: Double,
    val longitude: Double
)

/**
 * Callback interface invoked by Part 2 whenever an SOS must be dispatched to Part 3.
 */
fun interface SosDispatchListener {
    suspend fun onSosTriggered(request: EmergencyDispatchRequest): Result<Unit>
}

/**
 * Live GPS/speed telemetry emitted by Part 2 for Part 1's dashboard and Part 4's live map.
 */
data class JourneyTelemetrySnapshot(
    val journeyId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val speedKmh: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val timestampMs: Long = 0L,
    val safetyState: SafetyState = SafetyState.IDLE,
    val isBackgroundServiceRunning: Boolean = false
)

/**
 * Builds an [EmergencyDispatchRequest] from mirrored Part 1 context and crash telemetry.
 */
fun buildEmergencyDispatchRequest(
    driver: DriverProfile?,
    vehicle: Vehicle?,
    triggerSource: TriggerSource,
    speedBeforeDropKmh: Double,
    speedAfterDropKmh: Double,
    latitude: Double,
    longitude: Double,
    fallbackDriverUid: String = ""
): EmergencyDispatchRequest = EmergencyDispatchRequest(
    driverUid = driver?.uid.orEmpty().ifEmpty { fallbackDriverUid },
    driverName = driver?.fullName.orEmpty(),
    driverPhone = driver?.phoneNumber.orEmpty(),
    emergencyContactPhone = driver?.emergencyContactPhone.orEmpty(),
    bloodGroup = driver?.bloodGroup.orEmpty(),
    vehicleId = vehicle?.vehicleId.orEmpty(),
    vehicleModel = vehicle?.model.orEmpty(),
    vehiclePlate = vehicle?.plateNumber.orEmpty(),
    vehicleType = vehicle?.vehicleType?.name.orEmpty(),
    vehicleColor = vehicle?.color.orEmpty(),
    triggerSource = triggerSource,
    speedBeforeDropKmh = speedBeforeDropKmh,
    speedAfterDropKmh = speedAfterDropKmh,
    latitude = latitude,
    longitude = longitude
)
