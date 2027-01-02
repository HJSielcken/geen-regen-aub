package org.theharmen.geenregenaub.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class MapLabelTest {
    private val issued = Instant.parse("2026-11-02T13:00:00Z")

    @Test
    fun `minutes count from now, not from when the radar was issued`() {
        val now = issued + 7.minutes
        fun label(minutes: Int, observed: Boolean = minutes <= 0) = MapLabel.dutch(issued + minutes.minutes, observed, now)
        assertEquals("Gemeten, 12 min geleden", label(-5))
        assertEquals("Gemeten, 7 min geleden", label(0))
        assertEquals("Nu", label(5))
        assertEquals("Verwachting, over 3 min", label(10))
        assertEquals("Verwachting, over 28 min", label(35))
    }

    @Test
    fun `one frame is now, whenever you look`() {
        for (s in 0 until 600) {
            val now = issued + s.seconds
            assertEquals(1, (-30..120 step 5).count { MapLabel.dutch(issued + it.minutes, it <= 0, now) == "Nu" })
        }
    }

    @Test
    fun `place names do not repeat themselves`() {
        assertEquals("Amsterdam, Noord-Holland", PlaceName.tidy("Amsterdam, Amsterdam, Noord-Holland"))
        assertEquals("Utrecht", PlaceName.tidy("Utrecht, Utrecht, Utrecht"))
        assertEquals("Domplein 1, 3512JC Utrecht", PlaceName.tidy("Domplein 1, 3512JC Utrecht"))
    }
}
