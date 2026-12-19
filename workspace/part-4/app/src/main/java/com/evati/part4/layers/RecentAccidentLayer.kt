package com.evati.part4.layers

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection

/**
 * Manages the MapLibre [CircleLayer] stack for recently reported accidents:
 * - [NEARBY_ALERT_CIRCLE_LAYER_ID]: secondary emergency alerts in the 2–10 km proximity ring.
 * - [RECENT_HALO_LAYER_ID]: large translucent red pulse/halo for immediate 1–2 km hazards.
 * - [RECENT_CIRCLE_LAYER_ID]: bright crimson core marker with crisp white stroke for immediate 1–2 km hazards.
 */
object RecentAccidentLayer {

    const val SOURCE_ID = "evati-recent-incidents-source"
    const val NEARBY_ALERT_CIRCLE_LAYER_ID = "evati-nearby-10km-alerts-circle"
    const val RECENT_HALO_LAYER_ID = "evati-recent-accidents-halo"
    const val RECENT_CIRCLE_LAYER_ID = "evati-recent-accidents-circle"

    private val allLayerIds = listOf(
        NEARBY_ALERT_CIRCLE_LAYER_ID,
        RECENT_HALO_LAYER_ID,
        RECENT_CIRCLE_LAYER_ID
    )

    /**
     * Attaches the recent-incidents GeoJSON source and three [CircleLayer]s to [style] if
     * absent, or updates the GeoJSON features and layer visibility if already present.
     */
    fun attachOrUpdate(
        style: Style,
        featureCollection: FeatureCollection,
        visible: Boolean = true
    ) {
        val existingSource = style.getSourceAs<GeoJsonSource>(SOURCE_ID)
        if (existingSource == null) {
            style.addSource(GeoJsonSource(SOURCE_ID, featureCollection))
        } else {
            existingSource.setGeoJson(featureCollection)
        }

        val visibilityValue = visibilityProperty(visible)

        if (style.getLayer(NEARBY_ALERT_CIRCLE_LAYER_ID) == null) {
            val nearbyAlertLayer = CircleLayer(NEARBY_ALERT_CIRCLE_LAYER_ID, SOURCE_ID)
                .withFilter(
                    Expression.all(
                        Expression.eq(Expression.get("isImmediateHazard"), Expression.literal(false)),
                        Expression.lte(Expression.get("distanceKm"), Expression.literal(10.0))
                    )
                )
                .withProperties(
                    PropertyFactory.circleRadius(7.5f),
                    PropertyFactory.circleColor(Expression.rgba(255, 143, 0, 0.90f)),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleStrokeColor(Expression.rgba(255, 255, 255, 0.95f)),
                    PropertyFactory.visibility(visibilityValue)
                )
            style.addLayer(nearbyAlertLayer)
        }

        if (style.getLayer(RECENT_HALO_LAYER_ID) == null) {
            val haloLayer = CircleLayer(RECENT_HALO_LAYER_ID, SOURCE_ID)
                .withFilter(
                    Expression.eq(Expression.get("isImmediateHazard"), Expression.literal(true))
                )
                .withProperties(
                    PropertyFactory.circleRadius(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(8, 16f),
                            Expression.stop(13, 24f),
                            Expression.stop(16, 32f)
                        )
                    ),
                    PropertyFactory.circleColor(Expression.rgba(229, 57, 53, 0.28f)),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleStrokeColor(Expression.rgba(211, 47, 47, 0.65f)),
                    PropertyFactory.visibility(visibilityValue)
                )
            style.addLayer(haloLayer)
        }

        if (style.getLayer(RECENT_CIRCLE_LAYER_ID) == null) {
            val immediateCoreLayer = CircleLayer(RECENT_CIRCLE_LAYER_ID, SOURCE_ID)
                .withFilter(
                    Expression.eq(Expression.get("isImmediateHazard"), Expression.literal(true))
                )
                .withProperties(
                    PropertyFactory.circleRadius(9.5f),
                    PropertyFactory.circleColor(Expression.rgba(213, 0, 0, 0.96f)),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor(Expression.rgba(255, 255, 255, 1.0f)),
                    PropertyFactory.visibility(visibilityValue)
                )
            style.addLayer(immediateCoreLayer)
        }

        setVisible(style, visible)
    }

    /**
     * Toggles visibility for all recent accident and nearby 10 km alert layers.
     */
    fun setVisible(style: Style, visible: Boolean) {
        val visibilityValue = visibilityProperty(visible)
        allLayerIds.forEach { layerId ->
            style.getLayer(layerId)?.setProperties(
                PropertyFactory.visibility(visibilityValue)
            )
        }
    }

    private fun visibilityProperty(visible: Boolean): String =
        if (visible) Property.VISIBLE else Property.NONE
}
