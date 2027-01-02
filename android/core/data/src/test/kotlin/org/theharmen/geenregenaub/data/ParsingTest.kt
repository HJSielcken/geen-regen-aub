package org.theharmen.geenregenaub.data

import kotlin.time.toJavaDuration
import kotlin.time.toJavaInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.theharmen.geenregenaub.data.api.RainApiException
import org.theharmen.geenregenaub.data.api.RainResponseJson
import org.theharmen.geenregenaub.data.places.PdokPlaceSearch
import org.theharmen.geenregenaub.data.store.StoredJson
import org.theharmen.geenregenaub.domain.ForecastSource
import org.theharmen.geenregenaub.domain.PrecipType
import java.time.Duration
import java.time.Instant

class ParsingTest {
    private fun relayBody(source: String = "knmi", extra: String = ""): String {
        val start = Instant.parse("2026-11-02T21:00:00Z")
        val series = (0 until 25).joinToString(",") { i ->
            """{"time":"${start.plusSeconds(i * 300L)}","mm_per_hour":${if (i in 3..5) 1.8 else 0.0}}"""
        }
        return """
            {"point":{"lat":52.09,"lon":5.12},"source":"$source","issued_at":"2026-11-02T21:00:00Z",
             "generated_at":"2026-11-02T21:03:12Z","interval_minutes":5,"unit":"mm/h",
             "series":[$series],
             "summary":{"raining_now":false,"rain_starts_at":"2026-11-02T21:15:00Z","rain_ends_at":"2026-11-02T21:30:00Z",
                        "max_mm_per_hour":1.8,"total_mm":0.5},
             "stale":false,"attribution":"Radardata: KNMI, CC BY 4.0"$extra}
        """.trimIndent()
    }

    @Test
    fun `parses the relay contract`() {
        val response = RainResponseJson.parse(relayBody(extra = ""","new_field":{"x":1}"""))
        val forecast = response.forecast
        assertEquals(Instant.parse("2026-11-02T21:00:00Z"), forecast.issuedAt.toJavaInstant())
        assertEquals(Duration.ofMinutes(5), forecast.step.toJavaDuration())
        assertEquals(25, forecast.intensities.size)
        assertEquals(1.8, forecast.intensities[3], 0.0)
        assertEquals(ForecastSource.KNMI, forecast.source)
        assertEquals("Radardata: KNMI, CC BY 4.0", response.attribution)
    }

    @Test
    fun `reads what falls and keeps it in the cache`() {
        val start = Instant.parse("2026-11-02T21:00:00Z")
        val series = (0 until 25).joinToString(",") { i ->
            val type = when (i) {
                in 3..4 -> "\"snow\""
                5 -> "\"hail\""
                else -> "null"
            }
            """{"time":"${start.plusSeconds(i * 300L)}","mm_per_hour":${if (i in 3..5) 1.8 else 0.0},"type":$type}"""
        }
        val body = """{"source":"knmi","issued_at":"$start","interval_minutes":5,"series":[$series]}"""
        val forecast = RainResponseJson.parse(body).forecast
        assertEquals(PrecipType.SNOW, forecast.typeAt(3))
        assertEquals(PrecipType.HAIL, forecast.typeAt(5))
        assertEquals(PrecipType.RAIN, forecast.typeAt(0))

        val cached = CachedForecast(forecast, Place("De Bilt", 52.1, 5.18, false), start, false, "x")
        val back = StoredJson.decodeForecast(StoredJson.encodeForecast(cached))!!
        assertEquals(forecast.types, back.forecast.types)
        // Older relays send no type at all: everything is rain.
        assertTrue(RainResponseJson.parse(relayBody()).forecast.types.isEmpty())
    }

    @Test
    fun `unknown sources count as the fallback`() {
        assertEquals(ForecastSource.OPEN_METEO, RainResponseJson.parse(relayBody(source = "open-meteo")).forecast.source)
        assertEquals(ForecastSource.OPEN_METEO, RainResponseJson.parse(relayBody(source = "something")).forecast.source)
    }

    @Test
    fun `status codes map to reasons`() {
        assertEquals(FailureReason.UNAUTHORIZED, RainApiException.forStatus(401).reason)
        assertEquals(FailureReason.OUTSIDE_NL, RainApiException.forStatus(422).reason)
        assertEquals(FailureReason.RELAY_UNAVAILABLE, RainApiException.forStatus(503).reason)
        assertEquals(FailureReason.RELAY_UNAVAILABLE, RainApiException.forStatus(501).reason)
    }

    @Test
    fun `parses PDOK places`() {
        val body = """
            {"response":{"numFound":2,"start":0,"docs":[
              {"type":"woonplaats","weergavenaam":"Utrecht, Utrecht, Utrecht","centroide_ll":"POINT(5.10547 52.09074)"},
              {"type":"postcode","weergavenaam":"3511AA Utrecht"}
            ]}}
        """.trimIndent()
        val places = PdokPlaceSearch.parse(body)
        assertEquals(1, places.size)
        assertEquals("Utrecht, Utrecht, Utrecht", places[0].name)
        assertEquals(52.09074, places[0].lat, 1e-9)
        assertEquals(5.10547, places[0].lon, 1e-9)
    }

    @Test
    fun `cache round trips`() {
        val forecast = CachedForecast(
            forecast = RainResponseJson.parse(relayBody()).forecast,
            place = Place("Thuis", 52.1, 5.1, isCurrentLocation = false),
            fetchedAt = Instant.parse("2026-11-02T21:04:00Z"),
            stale = true,
            attribution = "Radardata: KNMI, CC BY 4.0",
            isDemo = true,
        )
        assertEquals(forecast, StoredJson.decodeForecast(StoredJson.encodeForecast(forecast)))
        assertNull(StoredJson.decodeForecast("{not json"))
        assertTrue(StoredJson.decodePlace(StoredJson.encodePlace(forecast.place)) == forecast.place)
    }

    @Test
    fun `saved places round trip`() {
        val places = listOf(
            Place("Thuis", 52.1, 5.1, isCurrentLocation = false),
            Place("Werk", 52.37, 4.89, isCurrentLocation = false),
        )
        assertEquals(places, StoredJson.decodePlaces(StoredJson.encodePlaces(places)))
        assertEquals(emptyList<Place>(), StoredJson.decodePlaces("{not json"))
    }

    @Test
    fun `same spot ignores the name`() {
        val a = Place("Utrecht, Utrecht, Utrecht", 52.09074, 5.10547, isCurrentLocation = false)
        assertTrue(a.isSameSpot(a.copy(name = "Thuis")))
        assertTrue(!a.isSameSpot(a.copy(lat = 52.1)))
        assertTrue(a.isNear(a.copy(lat = a.lat + 0.02)))
        assertTrue(!a.isNear(a.copy(lon = a.lon + 0.1)))
    }

    @Test
    fun `parses a PDOK reverse lookup`() {
        val body = """
            {"response":{"numFound":1,"start":0,"maxScore":1.0,"docs":[
              {"type":"woonplaats","weergavenaam":"Utrecht, Utrecht, Utrecht","id":"wpl-1","afstand":120.5}
            ]}}
        """.trimIndent()
        assertEquals("Utrecht", PdokPlaceSearch.parseTown(body))
        assertNull(PdokPlaceSearch.parseTown("""{"response":{"numFound":0,"docs":[]}}"""))
    }

    @Test
    fun `nearby means within about a kilometre`() {
        val utrecht = Place("Utrecht", 52.0907, 5.1214, isCurrentLocation = true)
        assertTrue(DefaultForecastRepository.isNearby(utrecht, 52.095, 5.125))
        assertTrue(!DefaultForecastRepository.isNearby(utrecht, 52.11, 5.1214))
    }
}
