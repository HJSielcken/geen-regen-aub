package org.theharmen.geenregenaub.domain

import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * One hour of the weather forecast, as far as the rain advice needs it. [probability] and [mm] are
 * about the hour that starts at [time] (the parsers see to that); the rest holds at [time] itself.
 */
data class WeatherHour(
    val time: Instant,
    /** 0–100, or null when the model has no estimate. */
    val probability: Int?,
    val mm: Double?,
    val condition: WeatherCondition,
    val temperature: Double,
    val windKmh: Double?,
    val isDay: Boolean,
)

/** One hour of the 12-hour outlook, from [start] up to an hour later. */
data class OutlookHour(val start: Instant, val probability: Int, val mm: Double, val snow: Boolean) {
    /** Too small a chance to mention: drawn as a stub, read as "droog". */
    val isDry: Boolean get() = probability < RainOutlook.SHOWN_PERCENT

    /** "22:00 · 80% kans · 2,8 mm", or "17:00 · droog". */
    fun readout(clock: (Instant) -> String): String {
        if (isDry) return "${clock(start)} · droog"
        val tenths = (mm * 10).roundToInt()
        val amount = if (tenths > 0) " · ${tenths / 10},${tenths % 10} mm" else ""
        return "${clock(start)} · $probability% kans$amount"
    }
}

/** What a dry radar leaves to say: the chance of rain in the next 12 hours, from the weather forecast. */
object RainOutlook {
    const val HOURS = 12
    const val SHOWN_PERCENT = 10
    private const val CHANCE_PERCENT = 30
    private const val LIKELY_PERCENT = 50
    private const val VERY_LIKELY_PERCENT = 70
    private const val WET_MM = 0.1

    /** An older weather forecast is no basis for the coming hours. */
    private val MAX_AGE = 3.hours

    /**
     * The 12 hours from the one that holds [now], or null when [weather] is too old or does not cover
     * them. Hours the radar sees to the end ([radarUntil]) are dry, whatever the model says.
     */
    fun of(weather: List<WeatherHour>, fetchedAt: Instant, now: Instant, radarUntil: Instant): List<OutlookHour>? {
        if (now - fetchedAt > MAX_AGE) return null
        val first = startOfHour(now)
        val byTime = weather.associateBy { it.time }
        return (0 until HOURS).map { i ->
            val start = first + i.hours
            val hour = byTime[start] ?: return null
            // A model without any chances says nothing about staying dry.
            val probability = hour.probability ?: return null
            val dry = start + 1.hours <= radarUntil
            OutlookHour(
                start = start,
                probability = if (dry) 0 else probability,
                mm = if (dry) 0.0 else hour.mm ?: 0.0,
                snow = hour.condition in SNOW,
            )
        }
    }

    /**
     * When it probably turns dry, for a radar that is wet to its end ([radarUntil]): the first of two
     * hours in a row without a real chance of rain, within [HOURS]; null when there is none or
     * [weather] is no basis for it.
     */
    fun dryFrom(weather: List<WeatherHour>, fetchedAt: Instant, now: Instant, radarUntil: Instant): Instant? {
        if (now - fetchedAt > MAX_AGE) return null
        val byTime = weather.associateBy { it.time }
        fun isDry(start: Instant) = byTime[start]?.probability?.let { it < CHANCE_PERCENT } == true
        val first = startOfHour(now)
        return (1 until HOURS).map { first + it.hours }.firstOrNull { it >= radarUntil && isDry(it) && isDry(it + 1.hours) }
    }

    private fun startOfHour(at: Instant) = Instant.fromEpochSeconds(at.epochSeconds / 3600 * 3600)

    /** "een uur of 6". */
    internal fun aroundHour(hour: Int): String = "een uur of ${if (hour % 12 == 0) 12 else hour % 12}"

    /** How many of [hours] from now on stay dry: up to the first with a real chance of rain. */
    fun dryHours(hours: List<OutlookHour>): Int =
        hours.indexOfFirst { it.probability >= CHANCE_PERCENT }.let { if (it < 0) hours.size else it }

    /** One sentence over [hours]. [hourOf] is the local hour of the day, 0 to 23. */
    fun dutch(hours: List<OutlookHour>, radarUntil: Instant, clock: (Instant) -> String, hourOf: (Instant) -> Int): String {
        val wet = hours.getOrNull(dryHours(hours))
            ?: return "Blijft de komende $HOURS uur waarschijnlijk droog."
        val what = if (wet.snow) "sneeuw" else "regen"
        // A wet spell builds up: its first hour alone would understate it.
        val from = dryHours(hours)
        val likely = hours.subList(from, minOf(from + 3, hours.size)).any {
            it.probability >= VERY_LIKELY_PERCENT || it.probability >= LIKELY_PERCENT && it.mm >= WET_MM
        }
        val chance = if (likely) "waarschijnlijk" else "kans op"
        if (wet.start <= radarUntil) {
            return "Na ${clock(radarUntil)} $chance $what."
        }
        return "Droog tot ${aroundHour(hourOf(wet.start))}, daarna $chance $what."
    }

    /** Good drying weather for the next four hours: light, dry, not cold, not stormy, no fog. */
    fun laundryCanDry(hours: List<OutlookHour>, weather: List<WeatherHour>): Boolean {
        val next = hours.take(4)
        val byTime = weather.associateBy { it.time }
        return next.size == 4 && next.all { slot ->
            val hour = byTime[slot.start] ?: return false
            val wind = hour.windKmh ?: return false
            slot.probability < CHANCE_PERCENT && hour.isDay && byTime[slot.start + 1.hours]?.isDay == true &&
                hour.temperature >= 8 && Wind.beaufort(wind) < 6 && hour.condition != WeatherCondition.FOG
        }
    }

    private val SNOW = setOf(
        WeatherCondition.LIGHT_SNOW,
        WeatherCondition.SNOW,
        WeatherCondition.HEAVY_SNOW,
        WeatherCondition.SNOW_GRAINS,
        WeatherCondition.SNOW_SHOWERS,
    )
}
