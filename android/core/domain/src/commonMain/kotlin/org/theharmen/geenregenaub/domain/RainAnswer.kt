package org.theharmen.geenregenaub.domain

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
) {
    /** Dry for as far as the radar sees: the advice comes from the weather forecast and can still arrive. */
    val isAllDry: Boolean get() = remaining != null && !isRain

    /** The hours of [outlook] to shade as dry, from now on. */
    val dryHours: Int get() = outlook?.let(RainOutlook::dryHours) ?: 0

    companion object {
        /**
         * [weather] is the weather forecast for the same place, fetched at [weatherFetchedAt], or empty
         * while there is none. [clock] writes a moment as local "HH:mm"; [hourOf] gives its local hour.
         */
        fun of(
            forecast: RainForecast,
            now: Instant,
            weather: List<WeatherHour>,
            weatherFetchedAt: Instant,
            clock: (Instant) -> String,
            hourOf: (Instant) -> Int,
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
                    advice = OutsideAdvice.of(remaining, now, weather, clock),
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
                detail = "Droog tot minstens ${clock(until)}" + if (laundry) " · de was kan buiten" else "",
                isRain = false,
                remaining = remaining,
                advice = OutsideAdvice(text, isDry = true),
                outlook = outlook,
            )
        }
    }
}
