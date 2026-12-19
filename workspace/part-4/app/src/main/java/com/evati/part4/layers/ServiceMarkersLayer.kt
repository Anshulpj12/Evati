package com.evati.part4.layers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.evati.part4.R
import com.evati.part4.model.ServiceCategory
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection

/**
 * Manages the MapLibre [SymbolLayer] for verified hospitals, ambulances, roadside shops,
 * and registered emergency services within the 100 km safety radius.
 */
object ServiceMarkersLayer {

    const val SOURCE_ID = "evati-services-source"
    const val LAYER_ID = "evati-services-symbol"

    const val ICON_HOSPITAL = "icon-hospital"
    const val ICON_AMBULANCE = "icon-ambulance"
    const val ICON_SHOP = "icon-shop"
    const val ICON_EMERGENCY_SERVICE = "icon-emergency-service"

    private const val DEFAULT_ICON_SIZE_DP = 36

    private val categoryIcons = listOf(
        ICON_HOSPITAL to R.drawable.ic_marker_hospital,
        ICON_AMBULANCE to R.drawable.ic_marker_ambulance,
        ICON_SHOP to R.drawable.ic_marker_shop,
        ICON_EMERGENCY_SERVICE to R.drawable.ic_marker_emergency_service
    )

    /**
     * Registers marker drawables into [style] (rendering [android.graphics.drawable.VectorDrawable]
     * safely onto ARGB_8888 [Bitmap]s), attaches/updates the GeoJSON source, and ensures the
     * [SymbolLayer] is configured and visible according to [visible].
     */
    fun attachOrUpdate(
        context: Context,
        style: Style,
        featureCollection: FeatureCollection,
        visible: Boolean = true
    ) {
        ensureIconsRegistered(context, style)

        val existingSource = style.getSourceAs<GeoJsonSource>(SOURCE_ID)
        if (existingSource == null) {
            style.addSource(GeoJsonSource(SOURCE_ID, featureCollection))
        } else {
            existingSource.setGeoJson(featureCollection)
        }

        if (style.getLayer(LAYER_ID) == null) {
            val symbolLayer = SymbolLayer(LAYER_ID, SOURCE_ID).withProperties(
                PropertyFactory.iconImage(
                    Expression.match(
                        Expression.get("category"),
                        Expression.literal(ICON_EMERGENCY_SERVICE),
                        Expression.stop(ServiceCategory.HOSPITAL.name, ICON_HOSPITAL),
                        Expression.stop(ServiceCategory.AMBULANCE.name, ICON_AMBULANCE),
                        Expression.stop(ServiceCategory.SHOP.name, ICON_SHOP),
                        Expression.stop(
                            ServiceCategory.EMERGENCY_SERVICE.name,
                            ICON_EMERGENCY_SERVICE
                        )
                    )
                ),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconSize(1.0f),
                PropertyFactory.textField(Expression.get("name")),
                PropertyFactory.textSize(11.0f),
                PropertyFactory.textOffset(arrayOf(0.0f, 0.7f)),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOptional(true),
                PropertyFactory.textColor(Color.parseColor("#1E293B")),
                PropertyFactory.textHaloColor(Color.WHITE),
                PropertyFactory.textHaloWidth(1.5f),
                PropertyFactory.visibility(visibilityProperty(visible))
            )
            style.addLayer(symbolLayer)
        } else {
            setVisible(style, visible)
        }
    }

    /**
     * Toggles visibility of [LAYER_ID] without removing registered icons or GeoJSON source.
     */
    fun setVisible(style: Style, visible: Boolean) {
        style.getLayer(LAYER_ID)?.setProperties(
            PropertyFactory.visibility(visibilityProperty(visible))
        )
    }

    private fun ensureIconsRegistered(context: Context, style: Style) {
        categoryIcons.forEach { (iconId, drawableRes) ->
            if (style.getImage(iconId) == null) {
                vectorDrawableToBitmap(context, drawableRes)?.let { bitmap ->
                    style.addImage(iconId, bitmap)
                }
            }
        }
    }

    /**
     * Renders any Android [android.graphics.drawable.Drawable] (including XML VectorDrawables)
     * into a software [Bitmap] via [Canvas] instead of casting to `BitmapDrawable`.
     */
    private fun vectorDrawableToBitmap(
        context: Context,
        @DrawableRes drawableRes: Int,
        sizeDp: Int = DEFAULT_ICON_SIZE_DP
    ): Bitmap? {
        val drawable = ContextCompat.getDrawable(context, drawableRes) ?: return null
        val density = context.resources.displayMetrics.density
        val sizePx = (sizeDp * density).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun visibilityProperty(visible: Boolean): String =
        if (visible) Property.VISIBLE else Property.NONE
}
