package org.theharmen.geenregenaub.map

import android.graphics.Bitmap
import org.theharmen.geenregenaub.data.wind.WindField
import kotlin.math.hypot

/** Wind speed colours, calm blue through green and yellow to storm red and purple (m/s, RGB). */
internal object WindColors {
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

    /** Opaque ARGB colour for [speed] m/s. */
    fun color(speed: Float): Int {
        val first = stops.first()
        if (speed <= first.first) return 0xFF000000.toInt() or first.second
        for (i in 1 until stops.size) {
            val (hi, cHi) = stops[i]
            if (speed <= hi) {
                val (lo, cLo) = stops[i - 1]
                return mix(cLo, cHi, (speed - lo) / (hi - lo))
            }
        }
        return 0xFF000000.toInt() or stops.last().second
    }

    /** Fastest speed on the scale, for the legend. */
    val maxSpeed: Float get() = stops.last().first

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /**
     * The field's wind speed as a picture to stretch between its bounds on the map. Rows are
     * spaced evenly in Web Mercator (as an image source on the map is), and each pixel is
     * interpolated from the grid, so the colours blend smoothly.
     */
    fun bitmap(field: WindField, width: Int = 160, height: Int = 160): Bitmap {
        val pixels = IntArray(width * height)
        val top = WindParticleView.mercY(field.north)
        val bottom = WindParticleView.mercY(field.south)
        val uv = FloatArray(2)
        for (row in 0 until height) {
            val lat = WindParticleView.latOf(top + (bottom - top) * (row + 0.5) / height)
            for (col in 0 until width) {
                val lon = field.west + (field.east - field.west) * (col + 0.5) / width
                val speed = if (field.sample(lat, lon, uv)) hypot(uv[0], uv[1]) else 0f
                pixels[row * width + col] = color(speed)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
