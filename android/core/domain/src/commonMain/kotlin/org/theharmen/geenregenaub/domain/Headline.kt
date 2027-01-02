package org.theharmen.geenregenaub.domain

import kotlin.time.Instant

/**
 * The part of the forecast that still lies ahead at [now]: drops the steps that have fully passed,
 * keeping the step that contains [now]. Returns null when the whole forecast is in the past.
 */
fun RainForecast.remainingAt(now: Instant): RainForecast? {
    val passed = (0 until intensities.size).count { timeOf(it + 1) <= now }
    if (passed >= intensities.size) return null
    if (passed == 0) return this
    return copy(issuedAt = timeOf(passed), intensities = intensities.drop(passed), types = types.drop(passed))
}

/**
 * The big, glanceable answer: "Droog", "Regen over 25 min", "Het sneeuwt nu".
 * The number and "min" stay together when it takes two lines.
 */
object Headline {
    fun dutch(verdict: Verdict, now: Instant): String = when (verdict) {
        is Verdict.Dry -> "Droog"
        is Verdict.RainingNow -> when (verdict.type) {
            PrecipType.RAIN -> when (verdict.intensity) {
                Intensity.LIGHT -> "Het miezert nu"
                Intensity.MODERATE -> "Het regent nu"
                Intensity.HEAVY -> "Het giet nu"
            }
            PrecipType.SLEET -> "Er valt natte sneeuw"
            PrecipType.SNOW -> "Het sneeuwt nu"
            PrecipType.HAIL -> "Het hagelt nu"
        }
        is Verdict.RainLater -> {
            val minutes = minutesUntil(now, verdict.startsAt)
            val what = verdict.type.dutch.replaceFirstChar { it.uppercaseChar() }
            if (minutes <= 0) "$what begint nu" else "$what over $minutes\u00A0min"
        }
    }

    /** Whole minutes from [now] until [at], rounded up so "over 1 min" never means "already". */
    fun minutesUntil(now: Instant, at: Instant): Long {
        val seconds = (at - now).inWholeSeconds
        return if (seconds <= 0) 0 else (seconds + 59) / 60
    }
}
