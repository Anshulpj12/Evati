package com.evati.part4.model

/**
 * Severity classification for recent road incidents and emergency hazards.
 */
enum class IncidentSeverity(val displayName: String) {
    MODERATE("Moderate"),
    HIGH("High"),
    CRITICAL("Critical")
}

/**
 * Map marker model for a recent crash or hazard alert around the driver.
 */
data class RecentIncidentPin(
    val id: String,
    val title: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    val reportedAtMs: Long,
    val severity: IncidentSeverity = IncidentSeverity.HIGH
)
