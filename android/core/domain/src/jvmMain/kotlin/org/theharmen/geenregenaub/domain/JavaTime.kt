package org.theharmen.geenregenaub.domain

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinDuration
import kotlin.time.toKotlinInstant

// The shared rain logic (commonMain) counts time with kotlin.time, so the web app can run it too.
// These overloads let the Android code keep using java.time where it already does.

fun RainForecast(
    issuedAt: java.time.Instant,
    step: java.time.Duration,
    intensities: List<Double>,
    source: ForecastSource,
    types: List<PrecipType?> = emptyList(),
): RainForecast = RainForecast(issuedAt.toKotlinInstant(), step.toKotlinDuration(), intensities, source, types)

fun RainForecast.remainingAt(now: java.time.Instant): RainForecast? = remainingAt(now.toKotlinInstant())

fun RainForecast.isStale(
    now: java.time.Instant,
    maxAge: java.time.Duration = java.time.Duration.ofMinutes(45),
): Boolean = isStale(now.toKotlinInstant(), maxAge.toKotlinDuration())

fun Headline.dutch(verdict: Verdict, now: java.time.Instant): String = dutch(verdict, now.toKotlinInstant())

private val clock = DateTimeFormatter.ofPattern("HH:mm")

fun VerdictText.dutch(verdict: Verdict, zone: ZoneId): String = dutch(verdict) { clock.format(it.atZone(zone)) }

fun kotlin.time.Instant.atZone(zone: ZoneId): ZonedDateTime = toJavaInstant().atZone(zone)

fun Moon.phase(at: java.time.Instant): MoonPhase = phase(at.toKotlinInstant())

/** The hours of this forecast as the shared rain advice reads them. */
fun WeatherForecast.adviceHours(): List<WeatherHour> = hours.map {
    WeatherHour(
        time = it.time.toKotlinInstant(),
        probability = it.precipitationProbability,
        mm = it.precipitationMm,
        condition = it.condition,
        temperature = it.temperature,
        windKmh = it.windSpeedKmh,
        isDay = it.isDay,
    )
}

/** [weather] is for the same place, fetched at [weatherFetchedAt]; null while there is none. */
fun RainAnswer.Companion.of(
    forecast: RainForecast,
    now: java.time.Instant,
    weather: WeatherForecast?,
    weatherFetchedAt: java.time.Instant?,
    zone: ZoneId,
): RainAnswer = of(
    forecast = forecast,
    now = now.toKotlinInstant(),
    weather = weather?.adviceHours().orEmpty(),
    weatherFetchedAt = (weatherFetchedAt ?: java.time.Instant.EPOCH).toKotlinInstant(),
    clock = { clock.format(it.atZone(zone)) },
    hourOf = { it.atZone(zone).hour },
    temperature = weather?.current?.temperature,
    feelsLike = weather?.current?.feelsLike,
)
