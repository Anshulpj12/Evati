package com.evati.part1.model

/**
 * Driver profile stored in Cloud Firestore under `drivers/{uid}`.
 */
data class DriverProfile(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val licenseNumber: String = "",
    val activeVehicleId: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)
