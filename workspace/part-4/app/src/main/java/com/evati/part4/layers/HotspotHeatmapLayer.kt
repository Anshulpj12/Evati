package com.evati.part4.layers

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.HeatmapLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection

/**
 * Manages the MapLibre [HeatmapLayer] rendering accident-prone hotspot clusters in graded
 * shades of red (darker crimson = higher incident density and normalized risk score).
 */
object HotspotHeatmapLayer {

    const val SOURCE_ID = "evati-hotspots-source"
    const val LAYER_ID = "evati-hotspots-heatmap"

    /**
     * Attaches the hotspot GeoJSON source and [HeatmapLayer] to [style] if absent, or updates
     * the GeoJSON data and layer visibility if already attached.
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

        if (style.getLayer(LAYER_ID) == null) {
            val layer = HeatmapLayer(LAYER_ID, SOURCE_ID).withProperties(
                PropertyFactory.heatmapWeight(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.get("riskScore"),
                        Expression.stop(0.0, 0.0f),
                        Expression.stop(1.0, 1.0f)
                    )
                ),
                PropertyFactory.heatmapIntensity(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(5, 0.8f),
                        Expression.stop(10, 1.4f),
                        Expression.stop(15, 2.2f)
                    )
                ),
                PropertyFactory.heatmapRadius(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(5, 18f),
                        Expression.stop(10, 32f),
                        Expression.stop(15, 52f)
                    )
                ),
                PropertyFactory.heatmapOpacity(0.85f),
                PropertyFactory.heatmapColor(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.heatmapDensity(),
                        Expression.stop(0.0, Expression.rgba(255, 235, 238, 0.0f)),
                        Expression.stop(0.2, Expression.rgba(255, 205, 210, 0.45f)),
                        Expression.stop(0.4, Expression.rgba(239, 154, 154, 0.65f)),
                        Expression.stop(0.6, Expression.rgba(229, 57, 53, 0.80f)),
                        Expression.stop(0.8, Expression.rgba(183, 28, 28, 0.90f)),
                        Expression.stop(1.0, Expression.rgba(110, 0, 0, 0.96f))
                    )
                ),
                PropertyFactory.visibility(visibilityProperty(visible))
            )
            style.addLayer(layer)
        } else {
            setVisible(style, visible)
        }
    }

    /**
     * Toggles visibility of [LAYER_ID] without tearing down its source or layer styling.
     */
    fun setVisible(style: Style, visible: Boolean) {
        style.getLayer(LAYER_ID)?.setProperties(
            PropertyFactory.visibility(visibilityProperty(visible))
        )
    }

    private fun visibilityProperty(visible: Boolean): String =
        if (visible) Property.VISIBLE else Property.NONE
}
