package org.theharmen.geenregenaub.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * The wind map's timeline card, shared by the app and the web page: the wind at one place hour by
 * hour (speed, gusts, direction) on a graph with Beaufort guide lines, and a compass whose needle
 * turns the short way round.
 */
object WindTimeline {
    /** Beaufort forces marked with a dashed line on the graph. */
    val guideForces: List<Int> = listOf(3, 5, 7)

    /** Lowest km/h of Beaufort [force], where its guide line sits. */
    fun guideKmh(force: Int): Double = when (force) {
        3 -> 12.0
        4 -> 20.0
        5 -> 29.0
        6 -> 39.0
        7 -> 50.0
        8 -> 62.0
        else -> error("No guide line for $force Bft")
    }

    /** Top of the graph's scale in km/h: the strongest gust plus some room, at least to 7 Bft. */
    fun scaleTopKmh(maxKmh: Double): Double = max(60.0, ceil(maxKmh * 1.1 / 10.0) * 10.0)

    /**
     * Colours for the wind graph's line and area, from the map's own scale ([WindScale]): pairs of
     * (fraction from the top of a graph whose scale ends at [topKmh], 0xRRGGBB), top first. Each
     * colour sits at the height of its speed, so the graph reads like the map.
     */
    fun graphStops(topKmh: Double): List<Pair<Float, Int>> {
        val steps = 12
        return (0..steps).map { k ->
            val kmh = topKmh * (steps - k) / steps
            k.toFloat() / steps to WindScale.rgb((kmh / 3.6).toFloat())
        }
    }

    /** m/s (u eastward, v northward) to km/h. */
    fun speedKmh(u: Double, v: Double): Double = hypot(u, v) * 3.6

    /** Where the wind comes from, in degrees (0 = from the north, 90 = from the east). */
    fun directionFrom(u: Double, v: Double): Double {
        val degrees = atan2(-u, -v) * 180.0 / PI
        return (degrees + 360.0) % 360.0
    }

    /**
     * The needle's next angle on a continuous dial: from [current] (any number of turns) to the
     * direction [target] (0–360), the short way round. 350° to 10° turns 20° on, not 340° back.
     */
    fun needleAngle(current: Double, target: Double): Double {
        val from = ((current % 360.0) + 360.0) % 360.0
        var delta = target - from
        while (delta > 180.0) delta -= 360.0
        while (delta < -180.0) delta += 360.0
        return current + delta
    }
}
