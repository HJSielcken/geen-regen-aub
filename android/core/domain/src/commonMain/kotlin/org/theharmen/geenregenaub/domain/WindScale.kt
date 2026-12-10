package org.theharmen.geenregenaub.domain

/**
 * The wind map's speed colours, calm blue through green and yellow to storm red and purple, shared by
 * the app and the web page.
 */
object WindScale {
    /** (m/s, RGB) colour stops. */
    private val stops: List<Pair<Float, Int>> = listOf(
        0f to 0x6271B7,
        2f to 0x3961A9,
        4f to 0x4A94A9,
        6f to 0x4D8D7B,
        8f to 0x53A553,
        10f to 0x359F35,
        12f to 0xA79D51,
        15f to 0x9F7F3A,
        18f to 0xA16C5C,
        21f to 0x813A4E,
        25f to 0xAF5088,
        30f to 0x754A93,
    )

    /** Fastest speed on the scale (m/s), for the legend. */
    val maxSpeed: Float get() = stops.last().first

    /** RGB colour (0xRRGGBB) for [speed] m/s, blended between the stops. */
    fun rgb(speed: Float): Int {
        val first = stops.first()
        if (speed <= first.first) return first.second
        for (i in 1 until stops.size) {
            val (hi, cHi) = stops[i]
            if (speed <= hi) {
                val (lo, cLo) = stops[i - 1]
                return mix(cLo, cHi, (speed - lo) / (hi - lo))
            }
        }
        return stops.last().second
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
