package org.theharmen.geenregenaub.web

import org.theharmen.geenregenaub.domain.ForecastSource
import org.theharmen.geenregenaub.domain.Headline
import org.theharmen.geenregenaub.domain.Intensity
import org.theharmen.geenregenaub.domain.MapLabel
import org.theharmen.geenregenaub.domain.PlaceName
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.domain.RainAnswer
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.RainScale
import org.theharmen.geenregenaub.domain.SmoothCurve
import org.theharmen.geenregenaub.domain.Verdict
import org.theharmen.geenregenaub.domain.VerdictText
import org.theharmen.geenregenaub.domain.WeatherCondition
import org.theharmen.geenregenaub.domain.WeatherHour
import org.theharmen.geenregenaub.domain.isStale
import org.theharmen.geenregenaub.domain.remainingAt
import org.theharmen.geenregenaub.domain.verdict
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal fun forecastOf(issuedAtMs: Double, stepMinutes: Int, values: Array<Double>, types: Array<String?>, knmi: Boolean) =
    RainForecast(
        issuedAt = Instant.fromEpochMilliseconds(issuedAtMs.toLong()),
        step = stepMinutes.minutes,
        intensities = values.toList(),
        source = if (knmi) ForecastSource.KNMI else ForecastSource.OPEN_METEO,
        types = types.map { PrecipType.fromWire(it) },
    )

internal fun ms(at: Instant): Double = at.toEpochMilliseconds().toDouble()

/**
 * The rain answer for a point on the map, decided by the same code as the app (Verdict, Headline, VerdictText).
 * Times are milliseconds since 1970, as JavaScript's Date uses them. [clock] writes a moment as "HH:mm".
 */
@JsExport
class RainSummary(
    /** "Droog", "Regen over 25 min", "Het regent nu". */
    val headline: String,
    /** "Droog de komende 2 uur", "Lichte regen vanaf 14:35, ongeveer 20 min". */
    val detail: String,
    val isRain: Boolean,
    /** The forecast older than 45 minutes, or wholly in the past. */
    val stale: Boolean,
    /** Start of the steps still ahead (ms), and their values (mm/h), 5 minutes apart. */
    val startMs: Double,
    val values: Array<Double>,
)

/** [types] is what falls per step ("rain", "snow", …), null where it is dry or unknown. */
@JsExport
fun rainSummary(
    issuedAtMs: Double,
    stepMinutes: Int,
    values: Array<Double>,
    types: Array<String?>,
    knmi: Boolean,
    nowMs: Double,
    clock: (Double) -> String,
): RainSummary {
    val forecast = forecastOf(issuedAtMs, stepMinutes, values, types, knmi)
    val now = Instant.fromEpochMilliseconds(nowMs.toLong())
    val stale = forecast.isStale(now)
    val upcoming = forecast.remainingAt(now) ?: forecast
    val verdict = upcoming.verdict()
    return RainSummary(
        headline = if (stale) "Geen actuele verwachting" else Headline.dutch(verdict, now),
        detail = VerdictText.dutch(verdict) { clock(ms(it)) },
        isRain = verdict !is Verdict.Dry,
        stale = stale,
        startMs = ms(upcoming.issuedAt),
        values = upcoming.intensities.toTypedArray(),
    )
}

/**
 * The hourly weather forecast: one entry per hour in each list, times in seconds. [probability] and
 * [mm] are about the hour that starts at [time] (api.ts sees to that).
 */
@JsExport
class HourlyWeather(
    val fetchedAtMs: Double,
    val time: Array<Double>,
    val probability: Array<Double?>,
    val mm: Array<Double?>,
    val code: Array<Int>,
    val temperature: Array<Double>,
    val windKmh: Array<Double?>,
    val isDay: Array<Int>,
    /** The current weather's. */
    val temperatureNow: Double?,
    val feelsLike: Double?,
)

/** One bar of the 12-hour outlook. */
@JsExport
class OutlookBar(
    val startMs: Double,
    val probability: Int,
    val mm: Double,
    val snow: Boolean,
    val isDry: Boolean,
    /** "22:00 · 80% kans · 2,8 mm". */
    val readout: String,
)

/** The top of the home page (RainAnswer and OutsideAdvice in the shared Kotlin), flattened for JavaScript. */
@JsExport
class HomeAnswer(
    val headline: String,
    val detail: String,
    val isRain: Boolean,
    /** Dry for as far as the radar sees: the advice can still change when the weather comes in. */
    val isAllDry: Boolean,
    /** The steps still ahead; none without a forecast to trust. */
    val startMs: Double,
    val values: Array<Double>,
    val advice: String?,
    val adviceSpoken: String?,
    val adviceIsDry: Boolean,
    /** The step to show when the advice is tapped, or null. */
    val adviceStep: Int?,
    /** The gaps to shade: first and last dry step of each, [first, last, first, last, …]. */
    val gaps: Array<Int>,
    /** The bars that replace the 2-hour graph when it would be empty, or null. */
    val outlook: Array<OutlookBar>?,
    /** How far to shade as dry, in bars from the first; not always a whole number. */
    val dryHours: Double,
)

/** [weather] is for the same place, or null while there is none; [hourOf] gives a moment's local hour. */
@JsExport
fun homeAnswer(
    issuedAtMs: Double,
    stepMinutes: Int,
    values: Array<Double>,
    types: Array<String?>,
    knmi: Boolean,
    nowMs: Double,
    weather: HourlyWeather?,
    clock: (Double) -> String,
    hourOf: (Double) -> Int,
): HomeAnswer {
    val write = { at: Instant -> clock(ms(at)) }
    val answer = RainAnswer.of(
        forecast = forecastOf(issuedAtMs, stepMinutes, values, types, knmi),
        now = Instant.fromEpochMilliseconds(nowMs.toLong()),
        weather = weather?.let { w ->
            w.time.indices.map { i ->
                WeatherHour(
                    time = Instant.fromEpochSeconds(w.time[i].toLong()),
                    probability = w.probability[i]?.toInt(),
                    mm = w.mm[i],
                    condition = WeatherCondition.fromWmo(w.code[i]),
                    temperature = w.temperature[i],
                    windKmh = w.windKmh[i],
                    isDay = w.isDay[i] == 1,
                )
            }
        }.orEmpty(),
        weatherFetchedAt = Instant.fromEpochMilliseconds((weather?.fetchedAtMs ?: 0.0).toLong()),
        clock = write,
        hourOf = { hourOf(ms(it)) },
        temperature = weather?.temperatureNow,
        feelsLike = weather?.feelsLike,
    )
    val advice = answer.advice
    return HomeAnswer(
        headline = answer.headline,
        detail = answer.detail,
        isRain = answer.isRain,
        isAllDry = answer.isAllDry,
        startMs = answer.remaining?.let { ms(it.issuedAt) } ?: 0.0,
        values = answer.remaining?.intensities.orEmpty().toTypedArray(),
        advice = advice?.text,
        adviceSpoken = advice?.spoken,
        adviceIsDry = advice?.isDry == true,
        adviceStep = advice?.step,
        gaps = advice?.gaps.orEmpty().flatMap { listOf(it.first, it.last) }.toTypedArray(),
        outlook = answer.outlook?.map { OutlookBar(ms(it.start), it.probability, it.mm, it.snow, it.isDry, it.readout(write)) }?.toTypedArray(),
        dryHours = answer.dryHours,
    )
}

/** "Nu", "Gemeten, 10 min geleden" or "Verwachting, over 25 min" for a radar frame. */
@JsExport
fun mapLabel(timeMs: Double, observed: Boolean, nowMs: Double): String =
    MapLabel.dutch(Instant.fromEpochMilliseconds(timeMs.toLong()), observed, Instant.fromEpochMilliseconds(nowMs.toLong()))

/** "Amsterdam, Amsterdam, Noord-Holland" without the repetition. */
@JsExport
fun placeName(name: String): String = PlaceName.tidy(name)

/** Height of a rain value on the graph, 0 to 1, on the app's logarithmic scale. */
@JsExport
fun rainFraction(mmPerHour: Double): Double = RainScale.fraction(mmPerHour).toDouble()

/** The app's top of the graph scale, in mm/h. */
@JsExport
fun rainScaleTop(): Double = RainScale.TOP_MM_PER_HOUR

/** "light", "moderate", "heavy" or null when dry. */
@JsExport
fun intensityOf(mmPerHour: Double): String? = Intensity.of(mmPerHour)?.name?.lowercase()

/** Softened bar heights, as the app draws them (a small blur, the peak kept). */
@JsExport
fun soften(heights: Array<Double>): Array<Double> =
    SmoothCurve.soften(FloatArray(heights.size) { heights[it].toFloat() }).map { it.toDouble() }.toTypedArray()

/**
 * An SVG path ("M x y C …") through the points with the app's monotone curve, which never overshoots:
 * a dry stretch stays flat on the baseline.
 */
@JsExport
fun smoothPath(xs: Array<Double>, ys: Array<Double>): String {
    if (xs.isEmpty()) return ""
    val segments = SmoothCurve.segments(
        FloatArray(xs.size) { xs[it].toFloat() },
        FloatArray(ys.size) { ys[it].toFloat() },
    )
    return buildString {
        append("M${xs[0]} ${ys[0]}")
        for (s in segments) append(" C${s.c1x} ${s.c1y} ${s.c2x} ${s.c2y} ${s.x} ${s.y}")
    }
}
