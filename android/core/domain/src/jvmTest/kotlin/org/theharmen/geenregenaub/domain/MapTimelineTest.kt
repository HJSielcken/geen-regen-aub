package org.theharmen.geenregenaub.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTimelineTest {
    @Test
    fun `plays by itself from now and loops with a pause at the end`() {
        val t = MapTimeline(MapMode.WIND, frameCount = 3, startIndex = 1)
        assertFalse(t.tick(0))
        assertFalse(t.tick(699))
        assertTrue(t.tick(700))
        assertEquals(2, t.index)
        assertFalse(t.tick(700 + 1_499))
        assertTrue(t.tick(700 + 1_500))
        assertEquals(0, t.index)
    }

    @Test
    fun `holding stops it and letting go plays on from there`() {
        val t = MapTimeline(MapMode.RAIN, frameCount = 5, startIndex = 0)
        t.tick(0)
        t.hold(3)
        assertFalse(t.tick(10_000))
        assertEquals(3, t.index)
        t.release()
        t.tick(10_000)
        assertTrue(t.tick(10_450))
        assertEquals(4, t.index)
    }

    @Test
    fun `skips frames that are not ready`() {
        val t = MapTimeline(MapMode.RAIN, frameCount = 4, startIndex = 0, allReady = false)
        t.ready(0)
        t.ready(2)
        t.tick(0)
        assertTrue(t.tick(450))
        assertEquals(2, t.index)
        assertTrue(t.tick(900))
        assertEquals(0, t.index)
    }
}
