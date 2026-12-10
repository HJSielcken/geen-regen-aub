package org.theharmen.geenregenaub.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The radar map's colour classes, exactly as the relay draws them (relay/geenregen_relay/frames.py:
 * THRESHOLDS and RAIN/SLEET/SNOW/HAIL_COLORS, alpha included). The rain graph, the widget and the
 * legend use these too, so one intensity has one colour everywhere. The web app has a copy in
 * web/src/colors.ts. Change all three together.
 */
object PrecipPalette {
    /** Lower edge (mm/h) of each class; class i covers thresholds[i] up to thresholds[i + 1]. */
    val thresholds = listOf(0.1, 0.5, 1.0, 2.5, 5.0, 10.0, 20.0, 50.0)

    val rain = colors(
        0x8DB8F5 to 150, 0x6EA0F0 to 175, 0x3D7FE0 to 195, 0x235FBE to 210,
        0x16408F to 225, 0x6E28AA to 235, 0xC81E8C to 245, 0xFF7828 to 250,
    )
    val sleet = colors(
        0xFAC8E1 to 160, 0xF4AFD2 to 175, 0xEC96C3 to 190, 0xE27AB4 to 205,
        0xD65FA5 to 215, 0xC64696 to 225, 0xB23087 to 235, 0x961E73 to 245,
    )
    val snow = colors(
        0xE4E8FC to 205, 0xD2D8F8 to 212, 0xC0C7F2 to 218, 0xACB2E8 to 224,
        0x969BDC to 230, 0x8084CD to 236, 0x6A6CBC to 242, 0x5656A8 to 248,
    )
    val hail = colors(
        0xFFEC6E to 220, 0xFFE250 to 225, 0xFFD632 to 230, 0xFAC81E to 235,
        0xF5B914 to 240, 0xEEA80A to 245, 0xE49600 to 250, 0xD78200 to 255,
    )

    /** Index of the class for [mmPerHour], or -1 when dry. */
    fun classOf(mmPerHour: Double): Int = thresholds.indexOfLast { mmPerHour >= it }

    private fun colors(vararg rgbAlpha: Pair<Int, Int>): List<Color> =
        rgbAlpha.map { (rgb, alpha) -> Color((alpha.toLong() shl 24) or rgb.toLong()) }
}
