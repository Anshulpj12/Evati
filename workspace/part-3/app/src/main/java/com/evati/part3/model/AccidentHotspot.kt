package com.evati.part3.model

import com.google.firebase.Timestamp

/**
 * Risk classification tiers for aggregated accident hotspot cells.
 */
enum class HotspotRiskLevel(val displayName: String) {
    LOW("Low"),
    MODERATE("Moderate"),
    HIGH("High"),
    CRITICAL("Critical")
}

/**
 * Aggregated accident-prone geographic cell identified by a precision-6 geohash prefix.
 */
data class AccidentHotspot(
    val hotspotId: String = "",
    val geohash: String = "",
    val centerLatitude: Double = 0.0,
    val centerLongitude: Double = 0.0,
    val incidentCount: Int = 0,
    val riskLevel: String = HotspotRiskLevel.LOW.name,
    val riskScore: Double = 0.0,
    val lastIncidentAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    /**
     * Resolves [riskLevel] safely to a [HotspotRiskLevel] enum, defaulting to [HotspotRiskLevel.LOW].
     */
    fun riskLevelEnum(): HotspotRiskLevel =
        HotspotRiskLevel.entries.firstOrNull { it.name.equals(riskLevel, ignoreCase = true) }
            ?: HotspotRiskLevel.LOW

    /**
     * Converts this hotspot into a Firestore document map.
     */
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "hotspotId" to hotspotId,
        "geohash" to geohash,
        "centerLatitude" to centerLatitude,
        "centerLongitude" to centerLongitude,
        "incidentCount" to incidentCount,
        "riskLevel" to riskLevel,
        "riskScore" to riskScore,
        "lastIncidentAtEpochMs" to lastIncidentAtEpochMs,
        "updatedAtEpochMs" to updatedAtEpochMs
    )

    companion object {
        /**
         * Deserializes an [AccidentHotspot] from a Firestore-compatible key/value map.
         */
        fun fromMap(map: Map<String, Any?>): AccidentHotspot = AccidentHotspot(
            hotspotId = map["hotspotId"]?.toString().orEmpty(),
            geohash = map["geohash"]?.toString().orEmpty(),
            centerLatitude = (map["centerLatitude"] as? Number)?.toDouble() ?: 0.0,
            centerLongitude = (map["centerLongitude"] as? Number)?.toDouble() ?: 0.0,
            incidentCount = (map["incidentCount"] as? Number)?.toInt() ?: 0,
            riskLevel = map["riskLevel"]?.toString() ?: HotspotRiskLevel.LOW.name,
            riskScore = (map["riskScore"] as? Number)?.toDouble() ?: 0.0,
            lastIncidentAtEpochMs = parseEpochMs(map["lastIncidentAtEpochMs"]),
            updatedAtEpochMs = parseEpochMs(map["updatedAtEpochMs"])
        )

        private fun parseEpochMs(value: Any?): Long = when (value) {
            is Number -> value.toLong()
            is Timestamp -> value.toDate().time
            else -> 0L
        }
    }
}
