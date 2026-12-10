package org.theharmen.geenregenaub.domain

import kotlin.math.roundToInt

/**
 * The colour of a temperature on the days' min–max bars: blue below freezing, through green and
 * yellow, to orange-red at 30 °C. The app, its widgets and the web page use it alike.
 */
object TemperatureScale {
    private val stops = listOf(
        -5.0 to 0x5B8DEF,
        5.0 to 0x4FC3F7,
        12.0 to 0x81C784,
        20.0 to 0xFFD54F,
        30.0 to 0xFF7043,
    )

    /** 0xRRGGBB for [celsius]. */
    fun rgb(celsius: Double): Int {
        if (celsius <= stops.first().first) return stops.first().second
        if (celsius >= stops.last().first) return stops.last().second
        val upper = stops.indexOfFirst { celsius < it.first }
        val (t0, c0) = stops[upper - 1]
        val (t1, c1) = stops[upper]
        val f = (celsius - t0) / (t1 - t0)
        fun channel(shift: Int): Int {
            val a = (c0 shr shift) and 0xFF
            val b = (c1 shr shift) and 0xFF
            return (a + (b - a) * f).roundToInt().coerceIn(0, 255) shl shift
        }
        return channel(16) or channel(8) or channel(0)
    }
}
