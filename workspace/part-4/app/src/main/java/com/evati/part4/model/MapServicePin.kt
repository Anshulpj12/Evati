package com.evati.part4.model

/**
 * Categories of verified safety and roadside assistance providers shown on the Evati map.
 */
enum class ServiceCategory(val displayName: String) {
    HOSPITAL("Hospital"),
    AMBULANCE("Ambulance"),
    SHOP("Roadside Shop"),
    EMERGENCY_SERVICE("Emergency Service")
}

/**
 * Map marker model representing a verified hospital, ambulance dispatch, roadside shop,
 * or emergency service station within the driver's safety coverage zone.
 */
data class MapServicePin(
    val id: String,
    val name: String,
    val category: ServiceCategory,
    val latitude: Double,
    val longitude: Double,
    val contactNumber: String,
    val servicesOffered: List<String> = emptyList(),
    val address: String = "",
    val verified: Boolean = true
)
