package com.evati.part3.model

import com.google.firebase.Timestamp

/**
 * Lifecycle statuses of an emergency dispatch alert.
 */
enum class AlertStatus(val displayName: String) {
    CREATED("Created"),
    DISPATCHED("Dispatched"),
    ACKNOWLEDGED("Acknowledged"),
    EN_ROUTE("En Route"),
    RESOLVED("Resolved"),
    CANCELLED("Cancelled")
}

/**
 * Origin of a crash or distress alert.
 */
enum class TriggerSource(val displayName: String) {
    AUTO_TIMER_EXPIRED("Auto Crash Timer"),
    MANUAL_SOS("Manual SOS")
}

/**
 * Firestore-serializable emergency alert created when an accident timer expires or a driver
 * triggers a manual SOS. Contains full driver/vehicle telemetry for assigned hospitals and
 * obfuscated coordinates for nearby driver proximity alerts.
 */
data class EmergencyAlert(
    val alertId: String = "",
    val driverUid: String = "",
    val driverName: String = "",
    val driverPhone: String = "",
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val vehicleId: String = "",
    val vehicleModel: String = "",
    val vehiclePlate: String = "",
    val vehicleType: String = "",
    val vehicleColor: String = "",
    val triggerSource: String = TriggerSource.MANUAL_SOS.name,
    val speedBeforeDropKmh: Double = 0.0,
    val speedAfterDropKmh: Double = 0.0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val geohash: String = "",
    val approxLatitude: Double = 0.0,
    val approxLongitude: Double = 0.0,
    val status: String = AlertStatus.CREATED.name,
    val assignedHospitalId: String = "",
    val assignedHospitalName: String = "",
    val assignedHospitalDistanceKm: Double = 0.0,
    val notifiedUserCount: Int = 0,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    /**
     * Resolves [status] safely to an [AlertStatus] enum, defaulting to [AlertStatus.CREATED].
     */
    fun statusEnum(): AlertStatus =
        AlertStatus.entries.firstOrNull { it.name.equals(status, ignoreCase = true) }
            ?: AlertStatus.CREATED

    /**
     * Resolves [triggerSource] safely to a [TriggerSource] enum, defaulting to [TriggerSource.MANUAL_SOS].
     */
    fun triggerSourceEnum(): TriggerSource =
        TriggerSource.entries.firstOrNull { it.name.equals(triggerSource, ignoreCase = true) }
            ?: TriggerSource.MANUAL_SOS

    /**
     * Returns true if this alert is still active and awaiting or undergoing emergency response.
     */
    fun isActive(): Boolean {
        val current = statusEnum()
        return current != AlertStatus.RESOLVED && current != AlertStatus.CANCELLED
    }

    /**
     * Converts this alert into a Firestore document map.
     */
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "alertId" to alertId,
        "driverUid" to driverUid,
        "driverName" to driverName,
        "driverPhone" to driverPhone,
        "emergencyContactPhone" to emergencyContactPhone,
        "bloodGroup" to bloodGroup,
        "vehicleId" to vehicleId,
        "vehicleModel" to vehicleModel,
        "vehiclePlate" to vehiclePlate,
        "vehicleType" to vehicleType,
        "vehicleColor" to vehicleColor,
        "triggerSource" to triggerSource,
        "speedBeforeDropKmh" to speedBeforeDropKmh,
        "speedAfterDropKmh" to speedAfterDropKmh,
        "latitude" to latitude,
        "longitude" to longitude,
        "geohash" to geohash,
        "approxLatitude" to approxLatitude,
        "approxLongitude" to approxLongitude,
        "status" to status,
        "assignedHospitalId" to assignedHospitalId,
        "assignedHospitalName" to assignedHospitalName,
        "assignedHospitalDistanceKm" to assignedHospitalDistanceKm,
        "notifiedUserCount" to notifiedUserCount,
        "createdAtEpochMs" to createdAtEpochMs,
        "updatedAtEpochMs" to updatedAtEpochMs
    )

    companion object {
        /**
         * Deserializes an [EmergencyAlert] from a Firestore-compatible key/value map.
         */
        fun fromMap(map: Map<String, Any?>): EmergencyAlert = EmergencyAlert(
            alertId = map["alertId"]?.toString().orEmpty(),
            driverUid = map["driverUid"]?.toString().orEmpty(),
            driverName = map["driverName"]?.toString().orEmpty(),
            driverPhone = map["driverPhone"]?.toString().orEmpty(),
            emergencyContactPhone = map["emergencyContactPhone"]?.toString().orEmpty(),
            bloodGroup = map["bloodGroup"]?.toString().orEmpty(),
            vehicleId = map["vehicleId"]?.toString().orEmpty(),
            vehicleModel = map["vehicleModel"]?.toString().orEmpty(),
            vehiclePlate = map["vehiclePlate"]?.toString().orEmpty(),
            vehicleType = map["vehicleType"]?.toString().orEmpty(),
            vehicleColor = map["vehicleColor"]?.toString().orEmpty(),
            triggerSource = map["triggerSource"]?.toString() ?: TriggerSource.MANUAL_SOS.name,
            speedBeforeDropKmh = (map["speedBeforeDropKmh"] as? Number)?.toDouble() ?: 0.0,
            speedAfterDropKmh = (map["speedAfterDropKmh"] as? Number)?.toDouble() ?: 0.0,
            latitude = (map["latitude"] as? Number)?.toDouble() ?: 0.0,
            longitude = (map["longitude"] as? Number)?.toDouble() ?: 0.0,
            geohash = map["geohash"]?.toString().orEmpty(),
            approxLatitude = (map["approxLatitude"] as? Number)?.toDouble() ?: 0.0,
            approxLongitude = (map["approxLongitude"] as? Number)?.toDouble() ?: 0.0,
            status = map["status"]?.toString() ?: AlertStatus.CREATED.name,
            assignedHospitalId = map["assignedHospitalId"]?.toString().orEmpty(),
            assignedHospitalName = map["assignedHospitalName"]?.toString().orEmpty(),
            assignedHospitalDistanceKm = (map["assignedHospitalDistanceKm"] as? Number)?.toDouble() ?: 0.0,
            notifiedUserCount = (map["notifiedUserCount"] as? Number)?.toInt() ?: 0,
            createdAtEpochMs = parseEpochMs(map["createdAtEpochMs"]),
            updatedAtEpochMs = parseEpochMs(map["updatedAtEpochMs"])
        )

        private fun parseEpochMs(value: Any?): Long = when (value) {
            is Number -> value.toLong()
            is Timestamp -> value.toDate().time
            else -> 0L
        }
    }
}

/**
 * Audit trail entry capturing dispatch routing, notification fan-out, and responder status updates.
 */
data class DispatchLogEntry(
    val logId: String = "",
    val alertId: String = "",
    val eventType: String = "",
    val targetProviderId: String = "",
    val targetProviderName: String = "",
    val distanceKm: Double = 0.0,
    val notifiedUserCount: Int = 0,
    val actorUid: String = "",
    val details: String = "",
    val createdAtEpochMs: Long = 0L
) {
    /**
     * Converts this audit log entry into a Firestore document map.
     */
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "logId" to logId,
        "alertId" to alertId,
        "eventType" to eventType,
        "targetProviderId" to targetProviderId,
        "targetProviderName" to targetProviderName,
        "distanceKm" to distanceKm,
        "notifiedUserCount" to notifiedUserCount,
        "actorUid" to actorUid,
        "details" to details,
        "createdAtEpochMs" to createdAtEpochMs
    )

    companion object {
        /**
         * Deserializes a [DispatchLogEntry] from a Firestore-compatible key/value map.
         */
        fun fromMap(map: Map<String, Any?>): DispatchLogEntry = DispatchLogEntry(
            logId = map["logId"]?.toString().orEmpty(),
            alertId = map["alertId"]?.toString().orEmpty(),
            eventType = map["eventType"]?.toString().orEmpty(),
            targetProviderId = map["targetProviderId"]?.toString().orEmpty(),
            targetProviderName = map["targetProviderName"]?.toString().orEmpty(),
            distanceKm = (map["distanceKm"] as? Number)?.toDouble() ?: 0.0,
            notifiedUserCount = (map["notifiedUserCount"] as? Number)?.toInt() ?: 0,
            actorUid = map["actorUid"]?.toString().orEmpty(),
            details = map["details"]?.toString().orEmpty(),
            createdAtEpochMs = when (val ts = map["createdAtEpochMs"]) {
                is Number -> ts.toLong()
                is Timestamp -> ts.toDate().time
                else -> 0L
            }
        )
    }
}
