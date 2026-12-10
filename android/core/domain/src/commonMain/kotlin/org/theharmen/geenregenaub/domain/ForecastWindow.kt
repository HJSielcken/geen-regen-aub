package org.theharmen.geenregenaub.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.math.ln

/** True when the forecast window has ended or is too old to trust. */
fun RainForecast.isStale(now: Instant, maxAge: Duration = 45.minutes): Boolean =
    now - issuedAt > maxAge || remainingAt(now) == null

/**
 * Vertical scale for rain graphs. Logarithmic, like most radar apps, so drizzle is visible
 * and a cloudburst does not flatten everything else. 0 maps to 0, [TOP_MM_PER_HOUR] and up to 1.
 */
object RainScale {
    const val TOP_MM_PER_HOUR = 20.0
    private val top = ln(1.0 + TOP_MM_PER_HOUR)

    fun fraction(mmPerHour: Double): Float {
        if (mmPerHour <= 0.0) return 0f
        return (ln(1.0 + mmPerHour) / top).coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * The same scale with its top at [scaleTop] mm/h, as the 2-hour graph draws it: the top is
     * [TOP_MM_PER_HOUR] or the forecast's highest value, whichever is more.
     */
    fun fraction(mmPerHour: Double, scaleTop: Double): Float {
        if (mmPerHour <= 0.0) return 0f
        return (ln(1.0 + mmPerHour) / ln(1.0 + maxOf(scaleTop, TOP_MM_PER_HOUR))).coerceIn(0.0, 1.0).toFloat()
    }
}
