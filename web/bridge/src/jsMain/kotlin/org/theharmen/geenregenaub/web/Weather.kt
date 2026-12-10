package org.theharmen.geenregenaub.web

import org.theharmen.geenregenaub.domain.WeatherCondition
import org.theharmen.geenregenaub.domain.Wind
import org.theharmen.geenregenaub.domain.formatTemperature

/** Dutch words for an Open-Meteo (WMO) weather code, e.g. "Half bewolkt"; "Helder" on a clear night. */
@JsExport
fun weatherText(wmoCode: Int, isDay: Boolean): String = WeatherCondition.fromWmo(wmoCode).dutch(isDay)

/** The app's condition name for a WMO code, e.g. "PARTLY_CLOUDY", for picking an icon. */
@JsExport
fun weatherCondition(wmoCode: Int): String = WeatherCondition.fromWmo(wmoCode).name

/** Where the wind comes from, e.g. 225 → "ZW". */
@JsExport
fun windDirection(degrees: Double): String = Wind.direction(degrees)

@JsExport
fun beaufort(kmh: Double): Int = Wind.beaufort(kmh)

/** "12°", "-3°". */
@JsExport
fun temperature(celsius: Double): String = formatTemperature(celsius)

/** The wind map's colour for [speedMs] m/s as 0xRRGGBB, the app's scale (WindScale). */
@JsExport
fun windColor(speedMs: Double): Int = org.theharmen.geenregenaub.domain.WindScale.rgb(speedMs.toFloat())

/** Fastest speed on the wind colour scale, in m/s. */
@JsExport
fun windScaleMax(): Double = org.theharmen.geenregenaub.domain.WindScale.maxSpeed.toDouble()

/** The area the maps may show, as MapLibre's maxBounds: [west, south, east, north] (MapArea). */
@JsExport
fun mapBounds(): Array<Double> = arrayOf(
    org.theharmen.geenregenaub.domain.MapArea.WEST,
    org.theharmen.geenregenaub.domain.MapArea.SOUTH,
    org.theharmen.geenregenaub.domain.MapArea.EAST,
    org.theharmen.geenregenaub.domain.MapArea.NORTH,
)

/** Beaufort forces with a guide line on the wind graph (WindTimeline). */
@JsExport
fun windGuideForces(): Array<Int> = org.theharmen.geenregenaub.domain.WindTimeline.guideForces.toTypedArray()

/** Lowest km/h of a Beaufort force, where its guide line sits. */
@JsExport
fun windGuideKmh(force: Int): Double = org.theharmen.geenregenaub.domain.WindTimeline.guideKmh(force)

/** Top of the wind graph's scale in km/h for the strongest value on it. */
@JsExport
fun windScaleTopKmh(maxKmh: Double): Double = org.theharmen.geenregenaub.domain.WindTimeline.scaleTopKmh(maxKmh)

/** Where the wind comes from in degrees, for u (east) and v (north) in m/s. */
@JsExport
fun windDirectionFrom(u: Double, v: Double): Double = org.theharmen.geenregenaub.domain.WindTimeline.directionFrom(u, v)

/** The compass needle's next angle, turning from [current] to [target] the short way round. */
@JsExport
fun needleAngle(current: Double, target: Double): Double = org.theharmen.geenregenaub.domain.WindTimeline.needleAngle(current, target)

/** The wind graph's colours from the map's scale, flattened: [fraction from top, 0xRRGGBB, ...], top first. */
@JsExport
fun windGraphStops(topKmh: Double): Array<Double> =
    org.theharmen.geenregenaub.domain.WindTimeline.graphStops(topKmh)
        .flatMap { (at, rgb) -> listOf(at.toDouble(), rgb.toDouble()) }
        .toTypedArray()
