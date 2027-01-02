package org.theharmen.geenregenaub.domain

import kotlin.time.Duration
import kotlin.time.Instant

/** The one-line answer to "will it rain here soon?". */
sealed interface Verdict {
    /** No rain above the threshold in the whole forecast window. */
    data class Dry(val window: Duration) : Verdict

    /** It is raining now; [until] is null when it lasts beyond the window. */
    data class RainingNow(
        val intensity: Intensity,
        val until: Instant?,
        /** What falls: the type at the start of the spell. */
        val type: PrecipType = PrecipType.RAIN,
        /** What falls for most of the spell. */
        val mainType: PrecipType = type,
    ) : Verdict

    /** Rain starts later inside the window. */
    data class RainLater(
        val startsAt: Instant,
        val intensity: Intensity,
        val duration: Duration?,
        /** What falls: the type at the start of the spell. */
        val type: PrecipType = PrecipType.RAIN,
        /** What falls for most of the spell. */
        val mainType: PrecipType = type,
    ) : Verdict
}

/** Default threshold: drizzle counts as rain. */
const val DEFAULT_THRESHOLD_MM_PER_HOUR = 0.1

fun RainForecast.verdict(thresholdMmPerHour: Double = DEFAULT_THRESHOLD_MM_PER_HOUR): Verdict {
    val window = step * intensities.size
    val first = intensities.indexOfFirst { it >= thresholdMmPerHour }
    if (first < 0) return Verdict.Dry(window)

    val endExclusive = (first until intensities.size).firstOrNull { intensities[it] < thresholdMmPerHour }
    val spell = intensities.subList(first, endExclusive ?: intensities.size)
    val types = spell.indices.map { typeAt(first + it) }
    val mainType = types.groupingBy { it }.eachCount().maxBy { it.value }.key
    val intensity = Intensity.of(spell.max()) ?: Intensity.LIGHT
    val end = endExclusive?.let { timeOf(it) }

    return if (first == 0) {
        Verdict.RainingNow(intensity, end, types.first(), mainType)
    } else {
        Verdict.RainLater(timeOf(first), intensity, end?.let { it - timeOf(first) }, types.first(), mainType)
    }
}

/**
 * Dutch wording for a verdict, e.g. "Droog de komende 2 uur" or "Lichte regen vanaf 14:35".
 * [clock] writes a moment as local "HH:mm"; the Android app passes a time zone instead (see
 * `VerdictText.dutch(verdict, zone)` in jvmMain), the web app the browser's own clock.
 */
object VerdictText {
    fun dutch(verdict: Verdict, clock: (Instant) -> String): String = when (verdict) {
        is Verdict.Dry -> "Droog de komende ${window(verdict.window)}"
        is Verdict.RainingNow ->
            if (verdict.until == null) {
                "${noun(verdict.intensity, verdict.mainType)} houdt voorlopig aan"
            } else {
                "${noun(verdict.intensity, verdict.mainType)} tot ${clock(verdict.until)}"
            }
        is Verdict.RainLater -> buildString {
            append("${noun(verdict.intensity, verdict.mainType)} vanaf ${clock(verdict.startsAt)}")
            verdict.duration?.let { append(", ongeveer ${it.inWholeMinutes} min") }
        }
    }

    private fun noun(intensity: Intensity, type: PrecipType) = when (type) {
        PrecipType.RAIN -> when (intensity) {
            Intensity.LIGHT -> "Lichte regen"
            Intensity.MODERATE -> "Regen"
            Intensity.HEAVY -> "Zware regen"
        }
        PrecipType.SNOW -> when (intensity) {
            Intensity.LIGHT -> "Lichte sneeuw"
            Intensity.MODERATE -> "Sneeuw"
            Intensity.HEAVY -> "Zware sneeuw"
        }
        PrecipType.SLEET -> "Natte sneeuw"
        PrecipType.HAIL -> "Hagel"
    }

    private fun window(duration: Duration): String {
        val minutes = duration.inWholeMinutes
        return if (minutes % 60 == 0L) "${minutes / 60} uur" else "$minutes minuten"
    }
}
