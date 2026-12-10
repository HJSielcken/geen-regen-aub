package org.theharmen.geenregenaub.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class PrecipTypeTest {
    private val issued = Instant.parse("2026-12-10T17:00:00Z")
    private val fiveMin = Duration.ofMinutes(5)

    @Test
    fun missingTypesMeanRain() {
        val forecast = RainForecast(issued, fiveMin, listOf(0.0, 1.0, 2.0), ForecastSource.KNMI)
        assertEquals(PrecipType.RAIN, forecast.typeAt(1))
        assertEquals(setOf(PrecipType.RAIN), forecast.typesFalling())
        assertEquals(listOf(PrecipType.RAIN to 0..2), forecast.typeRuns())
    }

    @Test
    fun dryStepsTakeTheTypeOfTheNearestShower() {
        val forecast = RainForecast(
            issued,
            fiveMin,
            listOf(0.0, 0.5, 0.5, 0.0, 0.0, 0.0, 3.0, 12.0, 0.0),
            ForecastSource.KNMI,
            types = listOf(null, PrecipType.SNOW, PrecipType.SNOW, null, null, null, PrecipType.RAIN, PrecipType.HAIL, null),
        )
        assertEquals(
            listOf(PrecipType.SNOW to 0..4, PrecipType.RAIN to 5..6, PrecipType.HAIL to 7..8),
            forecast.typeRuns(),
        )
        assertEquals(setOf(PrecipType.RAIN, PrecipType.SNOW, PrecipType.HAIL), forecast.typesFalling())
    }

    @Test
    fun remainingDropsPassedTypesToo() {
        val forecast = RainForecast(
            issued,
            fiveMin,
            listOf(1.0, 1.0, 1.0),
            ForecastSource.KNMI,
            types = listOf(PrecipType.RAIN, PrecipType.SLEET, PrecipType.SNOW),
        )
        val rest = forecast.remainingAt(issued.plusSeconds(301))!!
        assertEquals(listOf(PrecipType.SLEET, PrecipType.SNOW), rest.types)
    }

    @Test
    fun wireNames() {
        assertEquals(PrecipType.SLEET, PrecipType.fromWire("sleet"))
        assertEquals(null, PrecipType.fromWire(null))
        assertEquals(null, PrecipType.fromWire("frogs"))
    }
}
