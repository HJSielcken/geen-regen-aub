package org.theharmen.geenregenaub.web

import org.theharmen.geenregenaub.domain.ForecastSource
import org.theharmen.geenregenaub.domain.Headline
import org.theharmen.geenregenaub.domain.Intensity
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.RainScale
import org.theharmen.geenregenaub.domain.SmoothCurve
import org.theharmen.geenregenaub.domain.Verdict
import org.theharmen.geenregenaub.domain.VerdictText
import org.theharmen.geenregenaub.domain.isStale
import org.theharmen.geenregenaub.domain.remainingAt
import org.theharmen.geenregenaub.domain.verdict
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * The rain answer for the web page, decided by the same code as the app (Verdict, Headline, VerdictText).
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

@JsExport
fun rainSummary(
    issuedAtMs: Double,
    stepMinutes: Int,
    values: Array<Double>,
    knmi: Boolean,
    nowMs: Double,
    clock: (Double) -> String,
): RainSummary {
    val forecast = RainForecast(
        issuedAt = Instant.fromEpochMilliseconds(issuedAtMs.toLong()),
        step = stepMinutes.minutes,
        intensities = values.toList(),
        source = if (knmi) ForecastSource.KNMI else ForecastSource.OPEN_METEO,
    )
    val now = Instant.fromEpochMilliseconds(nowMs.toLong())
    val stale = forecast.isStale(now)
    val upcoming = forecast.remainingAt(now) ?: forecast
    val verdict = upcoming.verdict()
    return RainSummary(
        headline = if (stale) "Geen actuele verwachting" else Headline.dutch(verdict, now),
        detail = VerdictText.dutch(verdict) { clock(it.toEpochMilliseconds().toDouble()) },
        isRain = verdict !is Verdict.Dry,
        stale = stale,
        startMs = upcoming.issuedAt.toEpochMilliseconds().toDouble(),
        values = upcoming.intensities.toTypedArray(),
    )
}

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
