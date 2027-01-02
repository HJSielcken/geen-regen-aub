package org.theharmen.geenregenaub.domain

import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * Everything the top of the home screen says, worked out once for the app and the web page, so the
 * headline, the line under it, the advice and the graph never disagree.
 */
data class RainAnswer(
    /** "Droog", "Regen over 25 min", or that there is no forecast to trust. */
    val headline: String,
    /** "Lichte regen vanaf 14:35, ongeveer 20 min". */
    val detail: String,
    val isRain: Boolean,
    /** The steps still ahead, for the 2-hour graph; null when the forecast is over or too old. */
    val remaining: RainForecast?,
    val advice: OutsideAdvice?,
    /** The next 12 hours, shown instead of the 2-hour graph when that would be empty; else null. */
    val outlook: List<OutlookHour>?,
    /** The part of [outlook] to shade as dry, in hours from its start: as far as the radar sees or the advice says. */
    val dryHours: Double = 0.0,
) {
    /** Dry for as far as the radar sees: the advice comes from the weather forecast and can still arrive. */
    val isAllDry: Boolean get() = remaining != null && !isRain

    companion object {
        /**
         * [weather] is the weather forecast for the same place, fetched at [weatherFetchedAt], or empty
         * while there is none; [temperature] and [feelsLike] are its current weather. [clock] writes a moment as local "HH:mm"; [hourOf] gives its local hour.
         */
        fun of(
            forecast: RainForecast,
            now: Instant,
            weather: List<WeatherHour>,
            weatherFetchedAt: Instant,
            clock: (Instant) -> String,
            hourOf: (Instant) -> Int,
            temperature: Double? = null,
            feelsLike: Double? = null,
        ): RainAnswer {
            val remaining = forecast.remainingAt(now)
            if (remaining == null || forecast.isStale(now)) {
                return RainAnswer(
                    headline = "Geen actuele verwachting",
                    detail = "De laatste verwachting is van ${clock(forecast.issuedAt)}.",
                    isRain = false,
                    remaining = null,
                    advice = null,
                    outlook = null,
                )
            }
            val verdict = remaining.verdict()
            val headline = Headline.dutch(verdict, now)
            if (verdict !is Verdict.Dry) {
                return RainAnswer(
                    headline = headline,
                    detail = VerdictText.dutch(verdict, clock),
                    isRain = true,
                    remaining = remaining,
                    advice = OutsideAdvice.of(remaining, now, weather, clock)?.let { advice ->
                        if (advice.text != OutsideAdvice.NO_GAP) return@let advice
                        // The radar sees no end to it; the weather forecast may.
                        val dryFrom = RainOutlook.dryFrom(weather, weatherFetchedAt, now, remaining.timeOf(remaining.intensities.size))
                            ?: return@let advice
                        val text = "${advice.text} Waarschijnlijk droog vanaf ${RainOutlook.aroundHour(hourOf(dryFrom))}."
                        advice.copy(text = text, spoken = text)
                    },
                    outlook = null,
                )
            }
            val until = remaining.timeOf(remaining.intensities.size)
            val outlook = RainOutlook.of(weather, weatherFetchedAt, now, until)
            val laundry = outlook != null && RainOutlook.laundryCanDry(outlook, weather)
            val text = when {
                outlook != null -> RainOutlook.dutch(outlook, until, clock, hourOf)
                remaining.source == ForecastSource.KNMI -> "Droog zover de radar kijkt."
                else -> "Voorlopig droog."
            }
            return RainAnswer(
                headline = headline,
                // The advice already says how long it stays dry; a second time next to it only confuses.
                detail = if (outlook != null && temperature != null) {
                    temperatureText(temperature, feelsLike) + if (laundry) " · de was kan buiten" else ""
                } else {
                    "Droog tot minstens ${clock(until)}"
                },
                isRain = false,
                remaining = remaining,
                advice = OutsideAdvice(text, isDry = true),
                outlook = outlook,
                dryHours = outlook?.let { maxOf(RainOutlook.dryHours(it).toDouble(), (until - it.first().start) / 1.hours) } ?: 0.0,
            )
        }

        /** "12°, voelt als 10°", or just "12°" when that is how it feels. */
        private fun temperatureText(temperature: Double, feelsLike: Double?): String {
            val real = formatTemperature(temperature)
            val felt = feelsLike?.let(::formatTemperature)
            return if (felt == null || felt == real) real else "$real, voelt als $felt"
        }
    }
}
