package com.evati.part4.model

/**
 * Aggregated accident-prone zone rendered as a weighted point on the MapLibre heatmap layer.
 */
data class HotspotPoint(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val incidentCount: Int,
    val riskScore: Double,
    val areaLabel: String = "",
    val lastUpdatedMs: Long = 0L
) {
    /**
     * Clamps [riskScore] into the normalized heatmap intensity weight range [0.15, 1.0].
     */
    fun normalizedWeight(): Double = riskScore.coerceIn(0.15, 1.0)
}
