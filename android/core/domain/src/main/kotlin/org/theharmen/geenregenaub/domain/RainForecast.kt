package org.theharmen.geenregenaub.domain

import java.time.Duration
import java.time.Instant

/** Where a forecast came from. Shown to the user for attribution. */
enum class ForecastSource(val attribution: String) {
    KNMI("Radardata: KNMI, CC BY 4.0"),
    OPEN_METEO("Weerdata: Open-Meteo.com, CC BY 4.0"),
}

/**
 * A short-term precipitation forecast for one point.
 *
 * @param issuedAt start time of the first step.
 * @param step length of each step (5 minutes for the KNMI nowcast).
 * @param intensities precipitation intensity per step, in mm/h.
 * @param types what falls per step (rain, sleet, snow, hail); empty or null entries mean rain.
 */
data class RainForecast(
    val issuedAt: Instant,
    val step: Duration,
    val intensities: List<Double>,
    val source: ForecastSource,
    val types: List<PrecipType?> = emptyList(),
) {
    init {
        require(!step.isNegative && !step.isZero) { "step must be positive" }
        require(intensities.all { it >= 0.0 }) { "intensities must not be negative" }
    }

    fun timeOf(index: Int): Instant = issuedAt.plus(step.multipliedBy(index.toLong()))

    /** What falls at step [index]; rain when the relay did not say. */
    fun typeAt(index: Int): PrecipType = types.getOrNull(index) ?: PrecipType.RAIN

    /**
     * Runs of steps to colour alike in a graph: each wet step has its own type, a dry step takes the
     * type of the nearest wet step, so a snow shower fades in and out in snow colours.
     */
    fun typeRuns(): List<Pair<PrecipType, IntRange>> {
        if (intensities.isEmpty()) return emptyList()
        val wet = intensities.indices.filter { intensities[it] >= Intensity.LIGHT.minMmPerHour }
        val shown = intensities.indices.map { i ->
            val nearest = wet.minByOrNull { kotlin.math.abs(it - i) }
            if (nearest == null) PrecipType.RAIN else typeAt(nearest)
        }
        val runs = mutableListOf<Pair<PrecipType, IntRange>>()
        var start = 0
        for (i in 1..shown.size) {
            if (i == shown.size || shown[i] != shown[start]) {
                runs += shown[start] to (start until i)
                start = i
            }
        }
        return runs
    }

    /** The types that fall somewhere in this forecast (wet steps only), in enum order. */
    fun typesFalling(): Set<PrecipType> =
        intensities.indices.filter { intensities[it] >= Intensity.LIGHT.minMmPerHour }.map { typeAt(it) }.toSortedSet()
}

/** What falls. The relay tells from KNMI station temperatures (snow, sleet) and radar (hail). */
enum class PrecipType(val wireName: String, val dutch: String) {
    RAIN("rain", "regen"),
    SLEET("sleet", "natte sneeuw"),
    SNOW("snow", "sneeuw"),
    HAIL("hail", "hagel"),
    ;

    companion object {
        fun fromWire(name: String?): PrecipType? = entries.firstOrNull { it.wireName == name }
    }
}

/** Intensity bands used for wording and colours (mm/h). */
enum class Intensity(val minMmPerHour: Double) {
    LIGHT(0.1),
    MODERATE(2.5),
    HEAVY(10.0),
    ;

    companion object {
        fun of(mmPerHour: Double): Intensity? = entries.lastOrNull { mmPerHour >= it.minMmPerHour }
    }
}
