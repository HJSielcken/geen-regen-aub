package org.theharmen.geenregenaub.domain

import org.junit.Test
import org.junit.Assert.assertEquals

class WindTimelineTest {
    @Test
    fun `direction is where the wind comes from`() {
        assertEquals(270.0, WindTimeline.directionFrom(10.0, 0.0), 1e-9) // blowing east: from the west
        assertEquals(0.0, WindTimeline.directionFrom(0.0, -10.0), 1e-9) // blowing south: from the north
        assertEquals(225.0, WindTimeline.directionFrom(7.0, 7.0), 1e-9) // south-westerly
    }

    @Test
    fun `needle turns the short way round`() {
        assertEquals(370.0, WindTimeline.needleAngle(350.0, 10.0), 1e-9)
        assertEquals(-10.0, WindTimeline.needleAngle(10.0, 350.0), 1e-9)
        assertEquals(740.0, WindTimeline.needleAngle(710.0, 20.0), 1e-9)
        assertEquals(90.0, WindTimeline.needleAngle(0.0, 90.0), 1e-9)
    }

    @Test
    fun `scale leaves room above the gusts`() {
        assertEquals(60.0, WindTimeline.scaleTopKmh(20.0), 1e-9)
        assertEquals(80.0, WindTimeline.scaleTopKmh(70.0), 1e-9)
        assertEquals(36.0, WindTimeline.speedKmh(6.0, 8.0), 1e-9)
    }
}
