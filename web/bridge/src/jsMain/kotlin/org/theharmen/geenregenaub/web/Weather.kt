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
