package org.theharmen.geenregenaub.web

import org.theharmen.geenregenaub.domain.AirQualityLevel
import org.theharmen.geenregenaub.domain.Moon
import org.theharmen.geenregenaub.domain.MoonPhaseName
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.ForecastSource
import org.theharmen.geenregenaub.domain.RainScale
import org.theharmen.geenregenaub.domain.TemperatureScale
import org.theharmen.geenregenaub.domain.Wind
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** The moon at a moment, worked out as the app does (Meeus). Times in ms since 1970. */
@JsExport
class MoonInfo(
    /** 0 at new moon, 0.5 at full moon. */
    val age: Double,
    val illumination: Double,
    /** "Wassende sikkel", "Volle maan", … */
    val name: String,
    val nextNewMs: Double,
    val nextFullMs: Double,
    val newName: String,
    val fullName: String,
)

@JsExport
fun moonAt(ms: Double): MoonInfo {
    val phase = Moon.phase(Instant.fromEpochMilliseconds(ms.toLong()))
    return MoonInfo(
        age = phase.age,
        illumination = phase.illumination,
        name = phase.name.dutch,
        nextNewMs = phase.nextNewMoon.toEpochMilliseconds().toDouble(),
        nextFullMs = phase.nextFullMoon.toEpochMilliseconds().toDouble(),
        newName = MoonPhaseName.NEW.dutch,
        fullName = MoonPhaseName.FULL.dutch,
    )
}

/** The European AQI band of an index: its Dutch name, the advice and the EEA colour. */
@JsExport
class AirLevel(val dutch: String, val advice: String, val rgb: Int)

@JsExport
fun airLevel(index: Int): AirLevel = AirQualityLevel.of(index).let { AirLevel(it.dutch, it.advice, it.rgb) }

/** The names at both ends of the air quality scale, "Goed" and "Extreem slecht". */
@JsExport
fun airScaleEnds(): Array<String> = arrayOf(AirQualityLevel.GOOD.dutch, AirQualityLevel.EXTREMELY_POOR.dutch)

/** The colour of a temperature on the days' bars, 0xRRGGBB. */
@JsExport
fun temperatureColor(celsius: Double): Int = TemperatureScale.rgb(celsius)

/** "Noordwest" for 315°. */
@JsExport
fun windDirectionName(degrees: Double): String = Wind.directionName(degrees)

/** Height 0–1 of a rain value on the 2-hour graph whose top is [scaleTop] (at least 20 mm/h). */
@JsExport
fun rainGraphFraction(mmPerHour: Double, scaleTop: Double): Double = RainScale.fraction(mmPerHour, scaleTop).toDouble()

/** The graph's top: 20 mm/h or the highest value, whichever is more. */
@JsExport
fun rainGraphTop(values: Array<Double>): Double = maxOf(RainScale.TOP_MM_PER_HOUR, values.maxOrNull() ?: 0.0)

/**
 * Runs of steps the graph colours alike, as the app does (RainForecast.typeRuns): flat triples of
 * type ("rain", "sleet", "snow", "hail"), first and last index.
 */
@JsExport
fun rainTypeRuns(values: Array<Double>, types: Array<String?>): Array<String> {
    val forecast = RainForecast(
        issuedAt = Instant.fromEpochMilliseconds(0),
        step = 5.minutes,
        intensities = values.toList(),
        source = ForecastSource.KNMI,
        types = types.map { t -> PrecipType.entries.firstOrNull { it.name.equals(t, ignoreCase = true) } },
    )
    return forecast.typeRuns().flatMap { (type, run) -> listOf(type.name.lowercase(), run.first.toString(), run.last.toString()) }
        .toTypedArray()
}
