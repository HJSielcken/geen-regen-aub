package org.theharmen.geenregenaub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.theharmen.geenregenaub.data.api.RainApiException
import org.theharmen.geenregenaub.data.wind.RelayWindRepository
import java.time.Instant

class WindParsingTest {
    private val body = """
        {"generated_at":"2026-12-10T17:00:12Z",
         "bounds":{"north":53.0,"south":52.0,"east":6.0,"west":5.0},
         "nx":2,"ny":2,"interval_minutes":60,"unit":"m/s",
         "frames":[
           {"time":"2026-12-10T17:00:00Z","u":[0,2,4,6],"v":[1,1,-1,-1]},
           {"time":"2026-12-10T18:00:00Z","u":[1,1,1,1],"v":[0,0,0,0]}
         ],
         "attribution":"Weather data: Open-Meteo.com, CC BY 4.0","extra":true}
    """.trimIndent()

    @Test
    fun `parses the wind grid contract`() {
        val wind = RelayWindRepository.parse(body)
        assertEquals(2, wind.frames.size)
        assertEquals(Instant.parse("2026-12-10T18:00:00Z"), wind.at(Instant.parse("2026-12-10T17:50:00Z")).time)
        assertEquals("Weather data: Open-Meteo.com, CC BY 4.0", wind.attribution)
    }

    @Test
    fun `samples bilinearly between grid points`() {
        val field = RelayWindRepository.parse(body).frames[0]
        val out = FloatArray(2)
        assertTrue(field.sample(53.0, 5.0, out))
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(1f, out[1], 1e-4f)
        assertTrue(field.sample(52.5, 5.5, out))
        assertEquals(3f, out[0], 1e-4f)
        assertEquals(0f, out[1], 1e-4f)
        assertTrue(field.sample(52.0, 6.0, out))
        assertEquals(6f, out[0], 1e-4f)
        assertFalse(field.sample(51.0, 5.5, out))
    }

    @Test(expected = RainApiException::class)
    fun `rejects a grid with the wrong number of values`() {
        RelayWindRepository.parse(body.replace("[0,2,4,6]", "[0,2,4]"))
    }
}
