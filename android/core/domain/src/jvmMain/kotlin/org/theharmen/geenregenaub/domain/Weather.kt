package org.theharmen.geenregenaub.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The general weather forecast (temperature, sky, wind) for one place: the weather right now,
 * hour by hour for about ten days, and day by day. Comes from Open-Meteo.
 */
data class WeatherForecast(
    val current: CurrentWeather?,
    val hours: List<HourWeather>,
    val days: List<DayWeather>,
) {
    /** The hour that contains [now] and the [count] - 1 hours after it. */
    fun hoursFrom(now: Instant, count: Int): List<HourWeather> {
        val thisHour = now.truncatedTo(ChronoUnit.HOURS)
        return hours.asSequence().filter { !it.time.isBefore(thisHour) }.take(count).toList()
    }

    /** All hours of [date] in [zone], for a day's detail view. */
    fun hoursOn(date: LocalDate, zone: ZoneId): List<HourWeather> =
        hours.filter { it.time.atZone(zone).toLocalDate() == date }

    /** Today and the days after it. */
    fun daysFrom(today: LocalDate): List<DayWeather> = days.filter { !it.date.isBefore(today) }

    fun day(date: LocalDate): DayWeather? = days.firstOrNull { it.date == date }
}

data class CurrentWeather(
    val time: Instant,
    val temperature: Double,
    val feelsLike: Double?,
    val condition: WeatherCondition,
    val isDay: Boolean,
    val windSpeedKmh: Double?,
    val windGustsKmh: Double?,
    val windDirectionDegrees: Double?,
    val humidityPercent: Int?,
)

data class HourWeather(
    val time: Instant,
    val temperature: Double,
    val condition: WeatherCondition,
    val isDay: Boolean,
    /** For the hour that starts at [time], as [precipitationMm]: 0–100, or null when the model has no estimate. */
    val precipitationProbability: Int?,
    val precipitationMm: Double?,
    val windSpeedKmh: Double?,
    val windDirectionDegrees: Double?,
)

data class DayWeather(
    val date: LocalDate,
    val condition: WeatherCondition,
    val temperatureMax: Double,
    val temperatureMin: Double,
    val precipitationMm: Double?,
    val precipitationProbability: Int?,
    val windSpeedMaxKmh: Double?,
    val windGustsMaxKmh: Double?,
    val windDirectionDegrees: Double?,
    val sunrise: Instant?,
    val sunset: Instant?,
    val uvIndexMax: Double?,
)
