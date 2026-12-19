package com.evati.part3.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.PropertyName

/**
 * Categories of emergency and roadside assistance providers registered on Evati.
 */
enum class ProviderType(val displayName: String) {
    HOSPITAL("Hospital"),
    AMBULANCE("Ambulance Service"),
    EMERGENCY_SERVICE("Emergency Responder"),
    REPAIR_SHOP("Vehicle Assistance")
}

/**
 * Verification lifecycle states for emergency providers.
 */
enum class VerificationStatus(val displayName: String) {
    PENDING("Pending Verification"),
    VERIFIED("Verified"),
    REJECTED("Rejected"),
    SUSPENDED("Suspended")
}

/**
 * Firestore-serializable emergency provider entity supporting hospitals, ambulances,
 * emergency responders, and vehicle assistance centers.
 */
data class EmergencyProvider(
    val providerId: String = "",
    val ownerUid: String = "",
    val name: String = "",
    val providerType: String = ProviderType.HOSPITAL.name,
    val contactNumber: String = "",
    val email: String = "",
    val address: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val geohash: String = "",
    val availableServices: List<String> = emptyList(),
    val verificationStatus: String = VerificationStatus.PENDING.name,
    @get:PropertyName("isAvailable24x7")
    @set:PropertyName("isAvailable24x7")
    var isAvailable24x7: Boolean = true,
    val fcmToken: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    /**
     * Resolves [providerType] safely to a [ProviderType] enum, defaulting to [ProviderType.HOSPITAL].
     */
    fun providerTypeEnum(): ProviderType =
        ProviderType.entries.firstOrNull { it.name.equals(providerType, ignoreCase = true) }
            ?: ProviderType.HOSPITAL

    /**
     * Resolves [verificationStatus] safely to a [VerificationStatus] enum, defaulting to [VerificationStatus.PENDING].
     */
    fun verificationStatusEnum(): VerificationStatus =
        VerificationStatus.entries.firstOrNull { it.name.equals(verificationStatus, ignoreCase = true) }
            ?: VerificationStatus.PENDING

    /**
     * Converts this provider into a Firestore document map.
     */
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "providerId" to providerId,
        "ownerUid" to ownerUid,
        "name" to name,
        "providerType" to providerType,
        "contactNumber" to contactNumber,
        "email" to email,
        "address" to address,
        "latitude" to latitude,
        "longitude" to longitude,
        "geohash" to geohash,
        "availableServices" to availableServices,
        "verificationStatus" to verificationStatus,
        "isAvailable24x7" to isAvailable24x7,
        "fcmToken" to fcmToken,
        "createdAtEpochMs" to createdAtEpochMs,
        "updatedAtEpochMs" to updatedAtEpochMs
    )

    companion object {
        /**
         * Deserializes an [EmergencyProvider] from a Firestore-compatible key/value map.
         */
        fun fromMap(map: Map<String, Any?>): EmergencyProvider {
            val services = (map["availableServices"] as? List<*>)
                ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                ?: emptyList()

            val available24x7 = (map["isAvailable24x7"] as? Boolean)
                ?: (map["available24x7"] as? Boolean)
                ?: true

            return EmergencyProvider(
                providerId = map["providerId"]?.toString().orEmpty(),
                ownerUid = map["ownerUid"]?.toString().orEmpty(),
                name = map["name"]?.toString().orEmpty(),
                providerType = map["providerType"]?.toString() ?: ProviderType.HOSPITAL.name,
                contactNumber = map["contactNumber"]?.toString().orEmpty(),
                email = map["email"]?.toString().orEmpty(),
                address = map["address"]?.toString().orEmpty(),
                latitude = (map["latitude"] as? Number)?.toDouble() ?: 0.0,
                longitude = (map["longitude"] as? Number)?.toDouble() ?: 0.0,
                geohash = map["geohash"]?.toString().orEmpty(),
                availableServices = services,
                verificationStatus = map["verificationStatus"]?.toString() ?: VerificationStatus.PENDING.name,
                isAvailable24x7 = available24x7,
                fcmToken = map["fcmToken"]?.toString().orEmpty(),
                createdAtEpochMs = parseEpochMs(map["createdAtEpochMs"]),
                updatedAtEpochMs = parseEpochMs(map["updatedAtEpochMs"])
            )
        }

        private fun parseEpochMs(value: Any?): Long = when (value) {
            is Number -> value.toLong()
            is Timestamp -> value.toDate().time
            else -> 0L
        }
    }
}
