package org.theharmen.geenregenaub.map

import android.graphics.Bitmap
import org.theharmen.geenregenaub.data.wind.WindField
import org.theharmen.geenregenaub.domain.WindScale
import kotlin.math.hypot

/** Wind speed colours: the shared scale ([WindScale]), as Android colours and pictures. */
internal object WindColors {
    /** Opaque ARGB colour for [speed] m/s. */
    fun color(speed: Float): Int = 0xFF000000.toInt() or WindScale.rgb(speed)

    /** Fastest speed on the scale, for the legend. */
    val maxSpeed: Float get() = WindScale.maxSpeed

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
