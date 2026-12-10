package org.theharmen.geenregenaub.domain

/**
 * The EEA's six bands of the European Air Quality Index, with the Dutch words the RIVM uses and
 * the EEA's colour for each (0xRRGGBB). The app and the web page show them alike.
 */
enum class AirQualityLevel(val upTo: Int, val dutch: String, val advice: String, val rgb: Int) {
    GOOD(20, "Goed", "Prima lucht om buiten actief te zijn.", 0x50F0E6),
    FAIR(40, "Redelijk", "Prima lucht om buiten actief te zijn.", 0x50CCAA),
    MODERATE(60, "Matig", "Gevoelige mensen doen het buiten beter wat rustiger aan.", 0xF0E641),
    POOR(80, "Slecht", "Beperk zware inspanning buiten.", 0xFF5050),
    VERY_POOR(100, "Zeer slecht", "Vermijd zware inspanning buiten.", 0x960032),
    EXTREMELY_POOR(Int.MAX_VALUE, "Extreem slecht", "Blijf zoveel mogelijk binnen.", 0x7D2181),
    ;

    companion object {
        fun of(index: Int): AirQualityLevel = entries.first { index <= it.upTo }
    }
}
