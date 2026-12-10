package org.theharmen.geenregenaub.map

import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.theharmen.geenregenaub.domain.MapArea
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Keeps the full map inside [MapArea], like MapLibre's maxBounds on the web page: the screen can't
 * zoom out past the area or show anything beyond its edges. MapLibre on Android only limits the
 * camera's centre, so the centre's limits shrink by half the screen's span at the current zoom.
 * Rotation and tilt are off, so the screen is a plain Web Mercator rectangle.
 */
internal object MapLimits {
    /** MapLibre's world is 512 density-independent pixels wide at zoom 0. */
    private const val WORLD_DP = 512.0

    private val west = WindParticleView.mercX(MapArea.WEST)
    private val east = WindParticleView.mercX(MapArea.EAST)
    private val north = WindParticleView.mercY(MapArea.NORTH)
    private val south = WindParticleView.mercY(MapArea.SOUTH)

    /** Sets the limits for [zoom] (default: the map's current zoom, e.g. while it moves). */
    fun apply(map: MapLibreMap, view: MapView, zoom: Double? = null) {
        val density = view.resources.displayMetrics.density
        val w = view.width / density
        val h = view.height / density
        if (w <= 0f || h <= 0f) return
        // The zoom at which the area just covers the screen in both directions.
        val cover = log2(max(w / (east - west), h / (south - north)) / WORLD_DP)
        if (kotlin.math.abs(map.minZoomLevel - cover) > 1e-3) map.setMinZoomPreference(cover)
        val world = WORLD_DP * 2.0.pow(max(zoom ?: map.cameraPosition.zoom, cover))
        val halfW = w / 2 / world
        val halfH = h / 2 / world
        val (lonMin, lonMax) = range(west + halfW, east - halfW)
        val (yMin, yMax) = range(north + halfH, south - halfH)
        map.setLatLngBoundsForCameraTarget(
            LatLngBounds.from(
                WindParticleView.latOf(yMin),
                lonOf(lonMax),
                WindParticleView.latOf(yMax),
                lonOf(lonMin),
            ),
        )
    }

    /** [low, high], or its middle twice when the screen is wider than the area. */
    private fun range(low: Double, high: Double): Pair<Double, Double> =
        if (low <= high) low to high else ((low + high) / 2).let { it to it }

    private fun lonOf(mercX: Double) = mercX * 360.0 - 180.0

    private fun log2(x: Double) = ln(x) / ln(2.0)
}
