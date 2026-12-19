package com.evati.part3.alerts

import java.util.Locale

/**
 * Push notification categories routed through Evati's FCM alert pipeline.
 */
enum class PushNotificationType {
    HOSPITAL_EMERGENCY,
    NEARBY_ALERT,
    ALERT_STATUS_UPDATE,
    GENERAL
}

/**
 * Structured representation of an incoming FCM data/notification payload.
 */
data class ParsedPushNotification(
    val type: PushNotificationType,
    val alertId: String,
    val title: String,
    val body: String,
    val channelId: String,
    val driverName: String = "",
    val vehicleModel: String = "",
    val vehiclePlate: String = "",
    val bloodGroup: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val approxLatitude: Double? = null,
    val approxLongitude: Double? = null,
    val distanceKm: Double? = null,
    val status: String = "",
    val providerId: String = "",
    val providerName: String = "",
    val rawData: Map<String, String> = emptyMap()
)

/**
 * Parses FCM push payloads sent by Evati Cloud Functions for hospital dispatch,
 * nearby driver proximity alerts, and responder status transitions.
 */
object NotificationPayloadParser {

    /**
     * Parses a raw FCM [data] map into a structured [ParsedPushNotification].
     */
    fun parseIncomingPush(data: Map<String, String>): ParsedPushNotification {
        val rawType = firstNonBlank(data, "type", "notificationType", "eventType")
            .uppercase(Locale.US)

        val type = when {
            rawType.contains("HOSPITAL") || rawType.contains("DISPATCH") || rawType == "EMERGENCY" ->
                PushNotificationType.HOSPITAL_EMERGENCY
            rawType.contains("NEARBY") || rawType.contains("PROXIMITY") ->
                PushNotificationType.NEARBY_ALERT
            rawType.contains("STATUS") || rawType.contains("ACK") || rawType.contains("EN_ROUTE") ->
                PushNotificationType.ALERT_STATUS_UPDATE
            else -> PushNotificationType.GENERAL
        }

        val alertId = firstNonBlank(data, "alertId", "alert_id", "id")
        val driverName = firstNonBlank(data, "driverName", "driver_name")
        val vehicleModel = firstNonBlank(data, "vehicleModel", "vehicle_model")
        val vehiclePlate = firstNonBlank(data, "vehiclePlate", "vehicle_plate")
        val bloodGroup = firstNonBlank(data, "bloodGroup", "blood_group")
        val status = firstNonBlank(data, "status", "alertStatus", "alert_status")
        val providerId = firstNonBlank(data, "providerId", "provider_id", "assignedHospitalId")
        val providerName = firstNonBlank(data, "providerName", "provider_name", "assignedHospitalName")

        val latitude = firstDouble(data, "latitude", "lat")
        val longitude = firstDouble(data, "longitude", "lon", "lng")
        val approxLatitude = firstDouble(data, "approxLatitude", "approxLat", "approx_latitude")
        val approxLongitude = firstDouble(data, "approxLongitude", "approxLon", "approxLng", "approx_longitude")
        val distanceKm = firstDouble(data, "distanceKm", "distance_km", "assignedHospitalDistanceKm")

        val channelId = when (type) {
            PushNotificationType.NEARBY_ALERT -> EvatiNotificationChannels.NEARBY_ALERT_CHANNEL_ID
            PushNotificationType.HOSPITAL_EMERGENCY,
            PushNotificationType.ALERT_STATUS_UPDATE,
            PushNotificationType.GENERAL -> EvatiNotificationChannels.HOSPITAL_EMERGENCY_CHANNEL_ID
        }

        val explicitTitle = firstNonBlank(data, "title", "notificationTitle")
        val explicitBody = firstNonBlank(data, "body", "message", "notificationBody")

        val title = explicitTitle.ifBlank {
            when (type) {
                PushNotificationType.HOSPITAL_EMERGENCY -> "Emergency Crash Dispatch"
                PushNotificationType.NEARBY_ALERT -> "Nearby Accident Alert"
                PushNotificationType.ALERT_STATUS_UPDATE -> "Emergency Status Update"
                PushNotificationType.GENERAL -> "Evati Alert"
            }
        }

        val body = explicitBody.ifBlank {
            buildFallbackBody(
                type = type,
                driverName = driverName,
                vehicleModel = vehicleModel,
                vehiclePlate = vehiclePlate,
                bloodGroup = bloodGroup,
                distanceKm = distanceKm,
                status = status,
                providerName = providerName
            )
        }

        return ParsedPushNotification(
            type = type,
            alertId = alertId,
            title = title,
            body = body,
            channelId = channelId,
            driverName = driverName,
            vehicleModel = vehicleModel,
            vehiclePlate = vehiclePlate,
            bloodGroup = bloodGroup,
            latitude = latitude,
            longitude = longitude,
            approxLatitude = approxLatitude,
            approxLongitude = approxLongitude,
            distanceKm = distanceKm,
            status = status,
            providerId = providerId,
            providerName = providerName,
            rawData = data
        )
    }

    private fun buildFallbackBody(
        type: PushNotificationType,
        driverName: String,
        vehicleModel: String,
        vehiclePlate: String,
        bloodGroup: String,
        distanceKm: Double?,
        status: String,
        providerName: String
    ): String {
        val distanceText = distanceKm?.let { String.format(Locale.US, "%.1f km away", it) }
        return when (type) {
            PushNotificationType.HOSPITAL_EMERGENCY -> {
                val parts = mutableListOf<String>()
                if (driverName.isNotBlank()) parts += "Driver: $driverName"
                if (vehicleModel.isNotBlank() || vehiclePlate.isNotBlank()) {
                    parts += listOf(vehicleModel, vehiclePlate).filter { it.isNotBlank() }.joinToString(" ")
                }
                if (bloodGroup.isNotBlank()) parts += "Blood: $bloodGroup"
                if (distanceText != null) parts += distanceText
                if (parts.isEmpty()) "Immediate emergency medical dispatch requested."
                else parts.joinToString(" • ")
            }
            PushNotificationType.NEARBY_ALERT -> {
                if (distanceText != null) {
                    "Crash reported approx. $distanceText. Drive cautiously and clear emergency lanes."
                } else {
                    "Crash reported near your route. Please drive cautiously and clear emergency lanes."
                }
            }
            PushNotificationType.ALERT_STATUS_UPDATE -> {
                val target = providerName.ifBlank { "Responder" }
                val state = status.ifBlank { "UPDATED" }
                "$target marked emergency alert as $state."
            }
            PushNotificationType.GENERAL -> "Open Evati Provider & Dispatch for details."
        }
    }

    private fun firstNonBlank(data: Map<String, String>, vararg keys: String): String {
        for (key in keys) {
            val value = data[key]?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return ""
    }

    private fun firstDouble(data: Map<String, String>, vararg keys: String): Double? {
        for (key in keys) {
            val parsed = data[key]?.trim()?.toDoubleOrNull()
            if (parsed != null && !parsed.isNaN() && !parsed.isInfinite()) return parsed
        }
        return null
    }
}
