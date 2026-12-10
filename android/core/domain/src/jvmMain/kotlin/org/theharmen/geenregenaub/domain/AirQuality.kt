package org.theharmen.geenregenaub.domain

import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Air quality as the European Air Quality Index (0 is clean air, above 100 is extremely poor),
 * from the Copernicus CAMS forecast that Open-Meteo serves.
 */
data class AirQuality(
    val current: Int?,
    val hours: List<AirQualityHour>,
) {
    /** The hour that contains [now] and the [count] - 1 hours after it. */
    fun hoursFrom(now: Instant, count: Int): List<AirQualityHour> {
        val thisHour = now.truncatedTo(ChronoUnit.HOURS)
        return hours.asSequence().filter { !it.time.isBefore(thisHour) }.take(count).toList()
    }
}

data class AirQualityHour(val time: Instant, val index: Int)
