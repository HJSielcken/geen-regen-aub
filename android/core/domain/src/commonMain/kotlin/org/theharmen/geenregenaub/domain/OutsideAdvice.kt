package org.theharmen.geenregenaub.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * When to go outside: "het droge gaatje", the dry gap between the showers. One sentence under the
 * verdict, and the gaps it names for the graph to shade.
 */
data class OutsideAdvice(
    /** "Ga nu: nog 40 min droog." */
    val text: String,
    /** Good news (a gap, a dry day) is shown in the colour of dry; the rest is plain. */
    val isDry: Boolean,
    /** The gaps [text] names, as steps of the remaining forecast. */
    val gaps: List<IntRange> = emptyList(),
    /** The step to show on the graph when the advice is tapped; null when it names no gap. */
    val step: Int? = null,
    /** How a screen reader says it, where that differs from [text]. */
    val spoken: String = text,
) {
    companion object {
        /** Shorter than this is no gap: three steps of five minutes. */
        private val MIN_GAP = 15.minutes

        /** With less forecast left than this there is nothing useful to advise. */
        private val MIN_WINDOW = 30.minutes

        /** Further ahead a nowcast is no longer good to the minute. */
        private val EXACT_WITHIN = 1.hours
        private const val DRIZZLE_BELOW = 1.0

        /** Wet for as far as the radar sees. */
        internal const val NO_GAP = "Voorlopig geen droog gaatje."

        /**
         * The advice for a forecast with rain in it; null when it is all dry (see [RainOutlook]) or
         * too short. [remaining] starts at the step that holds [now]. [weather] only decides whether
         * drizzle is worth braving; empty when unknown.
         */
        fun of(remaining: RainForecast, now: Instant, weather: List<WeatherHour>, clock: (Instant) -> String): OutsideAdvice? {
            val dry = remaining.intensities.map { it < DEFAULT_THRESHOLD_MM_PER_HOUR }
            if (dry.all { it } || remaining.step * dry.size < MIN_WINDOW) return null
            val exact = remaining.source == ForecastSource.KNMI
            fun isExact(at: Instant) = exact && at - now <= EXACT_WITHIN
            fun at(time: Instant) = if (isExact(time)) clock(time) else "rond ${clock(time)}"

            val gaps = gaps(dry, remaining.step)
            // The step that holds now has partly passed: enough of the gap must be left.
            val current = gaps.firstOrNull()?.takeIf { it.first == 0 && remaining.timeOf(it.last + 1) - now >= MIN_GAP }
            val later = gaps.firstOrNull { it.first > 0 }

            val firstWet = dry.indexOf(false)
            /** The first hail in the shower that starts at step [start], or null. */
            fun hailFrom(start: Int) = (start until dry.size).takeWhile { !dry[it] }.firstOrNull { remaining.typeAt(it) == PrecipType.HAIL }
            /** What the shower at [start] brings when there is hail in it: "hagel", "regen en hagel". */
            fun withHail(start: Int) = remaining.typeAt(start).let { if (it == PrecipType.HAIL) it.dutch else "${it.dutch} en hagel" }
            val hail = hailFrom(firstWet)

            if (current != null) {
                val rainAt = remaining.timeOf(current.last + 1)
                val left = Headline.minutesUntil(now, rainAt)
                val long = rainAt - now > EXACT_WITHIN
                val howLong = when {
                    !exact -> "nog even"
                    long -> "nog ruim een uur"
                    else -> "nog $left min"
                }
                return when {
                    hail != null -> OutsideAdvice(
                        "${howLong.replaceFirstChar { it.uppercaseChar() }} droog, daarna ${withHail(firstWet)}.",
                        isDry = true,
                        gaps = listOf(current),
                        step = current.last,
                    )
                    later != null && !long -> OutsideAdvice(
                        "${if (exact) "Nog $left min droog" else "Ga nu"}, of wacht tot ${at(remaining.timeOf(later.first))}.",
                        isDry = true,
                        gaps = listOf(current, later),
                        step = later.first,
                    )
                    else -> OutsideAdvice("Ga nu: $howLong droog.", isDry = true, gaps = listOf(current), step = current.last)
                }
            }
            if (hail != null && hail > 0) {
                return OutsideAdvice("Hagel rond ${clock(remaining.timeOf(hail))}. Blijf even binnen.", isDry = false)
            }
            if (later != null) {
                val start = remaining.timeOf(later.first)
                val from = clock(start)
                if (later.last == dry.lastIndex) {
                    val text = if (isExact(start)) "Wacht even: vanaf $from droog." else "Wacht even: rond $from wordt het droog."
                    return OutsideAdvice(text, isDry = true, gaps = listOf(later), step = later.first)
                }
                val end = remaining.timeOf(later.last + 1)
                val next = later.last + 1
                val then = if (hailFrom(next) != null) ", daarna ${withHail(next)}." else ""
                val text: String
                val spoken: String
                if (isExact(start)) {
                    text = "Droog gaatje: $from – ${clock(end)}$then"
                    spoken = "Droog gaatje van $from tot ${clock(end)}$then"
                } else {
                    text = "Droog gaatje rond $from, zo'n ${(end - start).inWholeMinutes} min${then.ifEmpty { "." }}"
                    spoken = text
                }
                return OutsideAdvice(text, isDry = true, gaps = listOf(later), step = later.first, spoken = spoken)
            }
            return OutsideAdvice(withoutGap(remaining, dry, now, weather, clock), isDry = false)
        }

        private fun withoutGap(
            f: RainForecast,
            dry: List<Boolean>,
            now: Instant,
            weather: List<WeatherHour>,
            clock: (Instant) -> String,
        ): String {
            // A break too short to use, but the verdict says "tot 14:30", so say what comes after it.
            val pause = dry.indexOf(true)
            if (pause > 0) {
                val next = (pause until dry.size).first { !dry[it] }
                return "Heel even droog rond ${clock(f.timeOf(pause))}, daarna weer ${f.typeAt(next).dutch}."
            }
            val types = f.typesFalling()
            if (f.intensities.max() < DRIZZLE_BELOW && types.size == 1) {
                val rains = f.intensities.first() >= DEFAULT_THRESHOLD_MM_PER_HOUR
                when (types.single()) {
                    PrecipType.RAIN -> {
                        val drizzle = if (rains) "Het blijft miezeren." else "Het gaat miezeren."
                        return if (isHarmless(now, weather)) "$drizzle Jas aan en gaan." else drizzle
                    }
                    PrecipType.SNOW -> return if (rains) "Het blijft licht sneeuwen." else "Het gaat licht sneeuwen."
                    PrecipType.SLEET, PrecipType.HAIL -> Unit
                }
            }
            if (dry.first()) {
                val left = Headline.minutesUntil(now, f.timeOf(dry.indexOf(false)))
                return if (f.source == ForecastSource.KNMI && left > 0) "Nog maar $left min droog." else "Nog maar even droog."
            }
            // The driest quarter of an hour, when it is clearly better than right now.
            val quarters = f.intensities.windowed(3) { it.average() }
            val best = quarters.indices.minBy { quarters[it] }
            return if (best > 0 && quarters[best] <= quarters.first() / 2) {
                "Geen droog gaatje. Minst nat rond ${clock(f.timeOf(best + 1))}."
            } else {
                NO_GAP
            }
        }

        /** No black ice or thunder now or in the next two hours, as far as the weather forecast knows. */
        private fun isHarmless(now: Instant, weather: List<WeatherHour>): Boolean {
            val near = weather.filter { it.time > now - 1.hours && it.time <= now + 2.hours }
            return near.size >= 3 && near.none { it.condition in DANGEROUS }
        }

        private val DANGEROUS = setOf(
            WeatherCondition.FREEZING_DRIZZLE,
            WeatherCondition.FREEZING_RAIN,
            WeatherCondition.THUNDERSTORM,
            WeatherCondition.THUNDERSTORM_HAIL,
            WeatherCondition.UNKNOWN,
        )

        /** Runs of dry steps of at least [MIN_GAP], or that end the forecast: those may well last. */
        private fun gaps(dry: List<Boolean>, step: Duration): List<IntRange> {
            val runs = mutableListOf<IntRange>()
            var start = -1
            for (i in 0..dry.size) {
                val isDry = i < dry.size && dry[i]
                if (isDry && start < 0) start = i
                if (!isDry && start >= 0) {
                    if (step * (i - start) >= MIN_GAP || (i == dry.size && start > 0)) runs += start until i
                    start = -1
                }
            }
            return runs
        }
    }
}
