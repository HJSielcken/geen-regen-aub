package org.theharmen.geenregenaub.domain

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class MoonTest {
    private fun assertNear(expected: String, actual: Instant) {
        val off = abs(Instant.parse(expected).epochSeconds - actual.epochSeconds)
        assertTrue(off < 600, "$actual is not near $expected")
    }

    @Test
    fun newAndFullMoonsMatchThePublishedTimes() {
        // USNO: new moon 9 Feb 2024 22:59 UTC, full moon 24 Feb 2024 12:30 UTC.
        assertNear("2024-02-09T22:59:00Z", Moon.nextPhase(Instant.parse("2024-02-01T00:00:00Z"), full = false))
        assertNear("2024-02-24T12:30:00Z", Moon.nextPhase(Instant.parse("2024-02-10T00:00:00Z"), full = true))
    }

    @Test
    fun phaseBetweenNewAndFullMoonIsWaxing() {
        val phase = Moon.phase(Instant.parse("2024-02-17T00:00:00Z"))
        assertTrue(phase.waxing)
        assertEquals(MoonPhaseName.FIRST_QUARTER, phase.name)
        assertTrue(phase.illumination in 0.4..0.7)
    }

    @Test
    fun phaseOnTheNightOfAFullMoon() {
        val phase = Moon.phase(Instant.parse("2024-02-24T12:00:00Z"))
        assertEquals(MoonPhaseName.FULL, phase.name)
        assertTrue(phase.illumination > 0.99)
        assertTrue(phase.nextNewMoon > phase.at)
        assertTrue(phase.previousNewMoon < phase.at)
    }

    @Test
    fun airQualityBands() {
        assertEquals(AirQualityLevel.GOOD, AirQualityLevel.of(14))
        assertEquals(AirQualityLevel.FAIR, AirQualityLevel.of(21))
        assertEquals(AirQualityLevel.EXTREMELY_POOR, AirQualityLevel.of(140))
        assertEquals(0x50CCAA, AirQualityLevel.of(21).rgb)
    }

    @Test
    fun temperatureColoursFollowTheScale() {
        assertEquals(0x5B8DEF, TemperatureScale.rgb(-10.0))
        assertEquals(0x81C784, TemperatureScale.rgb(12.0))
        assertEquals(0xFF7043, TemperatureScale.rgb(35.0))
    }
}
