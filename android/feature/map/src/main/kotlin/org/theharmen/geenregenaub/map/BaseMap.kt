package org.theharmen.geenregenaub.map

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.coalesce
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.SymbolLayer

/**
 * The base map: OpenFreeMap's worldwide vector styles (OpenStreetMap data, ODbL; free, no key, no
 * usage limits). The colourful "liberty" style is used in dark mode too: OpenFreeMap's dark style
 * made the land nearly black. Tiles are fetched on demand, so the APK does not grow.
 * https://openfreemap.org/
 *
 * If that style cannot be loaded, [fallbackJson] gives PDOK's grey BRT Achtergrondkaart, the Dutch
 * government's free, keyless map of the Netherlands (Kadaster, CC BY 4.0).
 */
internal object BaseMap {
    @Suppress("UNUSED_PARAMETER")
    fun styleUri(dark: Boolean): String = "https://tiles.openfreemap.org/styles/liberty"

    /** "Den Haag" and "Nederland": the style itself prefers English names. */
    fun useDutchNames(style: Style) {
        val name = coalesce(get("name:nl"), get("name:latin"), get("name"))
        style.layers
            .filter { it is SymbolLayer && (it.id.startsWith("label_") || it.id.startsWith("water")) }
            .forEach { it.setProperties(textField(name)) }
    }

    private const val TILES = "https://service.pdok.nl/brt/achtergrondkaart/wmts/v2_0/grijs/EPSG:3857/{z}/{x}/{y}.png"

    fun fallbackJson(dark: Boolean): String {
        val background = if (dark) "#2b2e33" else "#eef0f2"
        val paint = if (dark) {
            """{"raster-brightness-min":1,"raster-brightness-max":0.28,"raster-saturation":-1,"raster-contrast":0.1}"""
        } else {
            """{"raster-opacity":0.9}"""
        }
        return """
            {
              "version": 8,
              "sources": {
                "pdok": {
                  "type": "raster",
                  "tiles": ["$TILES"],
                  "tileSize": 256,
                  "minzoom": 0,
                  "maxzoom": 19,
                  "attribution": "Kaart: Kadaster / PDOK"
                }
              },
              "layers": [
                {"id": "background", "type": "background", "paint": {"background-color": "$background"}},
                {"id": "pdok", "type": "raster", "source": "pdok", "paint": $paint}
              ]
            }
        """.trimIndent()
    }
}
