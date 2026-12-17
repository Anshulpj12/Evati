package com.evati.part1.model

enum class VehicleType(val displayName: String) {
    CAR("Car"),
    BIKE("Motorcycle / Scooter"),
    TRUCK("Truck / Commercial"),
    OTHER("Other"),
}

/**
 * Registered vehicle stored in Cloud Firestore under `drivers/{uid}/vehicles/{vehicleId}`.
 */
data class Vehicle(
    val vehicleId: String = "",
    val driverUid: String = "",
    val model: String = "",
    val plateNumber: String = "",
    val vehicleType: VehicleType = VehicleType.CAR,
    val color: String = "",
    val isActive: Boolean = false,
)
