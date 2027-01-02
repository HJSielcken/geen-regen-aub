package org.theharmen.geenregenaub.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class RainAnswerTest {
    private val issued = Instant.parse("2026-11-02T13:00:00Z") // 14:00 in Amsterdam
    private val offset = 1.hours
    private fun clock(at: Instant) = (at + offset).toString().substring(11, 16)

    /** Runs of steps: `steps(3 to 0.0, 4 to 5.0)`, padded with the last value to 25 steps. */
    private fun steps(vararg runs: Pair<Int, Double>): List<Double> {
        val values = runs.flatMap { (n, v) -> List(n) { v } }
        return values + List((25 - values.size).coerceAtLeast(0)) { values.last() }
    }

    private fun forecast(values: List<Double>, type: PrecipType? = null, source: ForecastSource = ForecastSource.KNMI) =
        RainForecast(issued, 5.minutes, values, source, if (type == null) emptyList() else values.map { type })

    private fun hour(
        i: Int,
        probability: Int? = 5,
        mm: Double? = 0.0,
        condition: WeatherCondition = WeatherCondition.OVERCAST,
        temperature: Double = 12.0,
        wind: Double = 10.0,
        isDay: Boolean = true,
    ) = WeatherHour(issued + i.hours, probability, mm, condition, temperature, wind, isDay)

    private fun hours(change: (Int) -> WeatherHour = { hour(it) }) = (0..14).map(change)

    private fun answer(f: RainForecast, now: Instant = issued, weather: List<WeatherHour> = hours(), fetched: Instant = now, feels: Double? = 9.6) =
        RainAnswer.of(f, now, weather, fetched, ::clock, { (it + offset).toString().substring(11, 13).toInt() }, 12.2, feels)

    private fun advice(vararg runs: Pair<Int, Double>) = answer(forecast(steps(*runs))).advice!!

    // --- Rain on the radar: the dry gap ---

    @Test
    fun `dry now, rain to the end`() {
        val a = advice(8 to 0.0, 1 to 3.0)
        assertEquals("Ga nu: nog 40 min droog.", a.text)
        assertEquals(listOf(0..7), a.gaps)
        assertEquals(7, a.step)
        assertTrue(a.isDry)
    }

    @Test
    fun `the advice counts the same minutes as the headline`() {
        val a = answer(forecast(steps(8 to 0.0, 1 to 3.0)), now = issued + 7.minutes)
        assertEquals("Regen over 33\u00A0min", a.headline)
        assertEquals("Ga nu: nog 33 min droog.", a.advice!!.text)
        assertEquals(listOf(0..6), a.advice.gaps)
    }

    @Test
    fun `dry now and again after the shower`() {
        val a = advice(4 to 0.0, 5 to 3.0, 1 to 0.0)
        assertEquals("Nog 20 min droog, of wacht tot 14:45.", a.text)
        assertEquals(listOf(0..3, 9..24), a.gaps)
        assertEquals(9, a.step)
    }

    @Test
    fun `more than an hour ahead is not told to the minute`() {
        assertEquals("Ga nu: nog 60 min droog.", advice(12 to 0.0, 1 to 3.0).text)
        assertEquals("Ga nu: nog ruim een uur droog.", advice(13 to 0.0, 1 to 3.0).text)
        assertEquals("Wacht even: vanaf 15:00 droog.", advice(12 to 3.0, 1 to 0.0).text)
        assertEquals("Wacht even: rond 15:05 wordt het droog.", advice(13 to 3.0, 1 to 0.0).text)
    }

    @Test
    fun `a gap between two showers`() {
        val a = advice(6 to 3.0, 5 to 0.0, 1 to 3.0)
        assertEquals("Droog gaatje: 14:30 – 14:55", a.text)
        assertEquals("Droog gaatje van 14:30 tot 14:55", a.spoken)
        assertEquals(listOf(6..10), a.gaps)
        assertEquals("Droog gaatje rond 15:10, zo'n 15 min.", advice(14 to 3.0, 3 to 0.0, 1 to 3.0).text)
    }

    @Test
    fun `ten minutes is no gap, fifteen is`() {
        assertEquals("Heel even droog rond 14:30, daarna weer regen.", advice(6 to 3.0, 2 to 0.0, 1 to 3.0).text)
        assertEquals("Droog gaatje: 14:30 – 14:45", advice(6 to 3.0, 3 to 0.0, 1 to 3.0).text)
        // Ten dry minutes now is not enough to go; the gap after the shower is.
        assertEquals("Wacht even: vanaf 14:30 droog.", advice(2 to 0.0, 4 to 3.0, 1 to 0.0).text)
    }

    @Test
    fun `dry at the end counts, however short`() {
        assertEquals("Wacht even: rond 15:55 wordt het droog.", advice(23 to 3.0, 2 to 0.0).text)
    }

    @Test
    fun `a gap that has nearly passed is no reason to go`() {
        val f = forecast(steps(3 to 0.0, 1 to 3.0))
        assertEquals("Ga nu: nog 15 min droog.", answer(f).advice!!.text)
        val late = answer(f, now = issued + 4.minutes)
        assertEquals("Regen over 11\u00A0min", late.headline)
        assertEquals("Nog maar 11 min droog.", late.advice!!.text)
        assertEquals(emptyList<IntRange>(), late.advice.gaps)
    }

    @Test
    fun `no gap`() {
        val wet = forecast(steps(1 to 3.0))
        fun text(weather: List<WeatherHour>) = answer(wet, weather = weather).advice!!.text
        assertEquals("Voorlopig geen droog gaatje.", text(emptyList()))
        assertEquals("Voorlopig geen droog gaatje.", text(hours { hour(it, probability = 60) }))
        // Dry after the radar's 16:05, two hours in a row: not the single dry hour at 17:00.
        val later = hours { hour(it, probability = if (it == 3 || it >= 5) 10 else 60) }
        assertEquals("Voorlopig geen droog gaatje. Waarschijnlijk droog vanaf een uur of 7.", text(later))
        val dip = advice(8 to 6.0, 4 to 1.5, 1 to 5.0)
        assertEquals("Geen droog gaatje. Minst nat rond 14:45.", dip.text)
        assertFalse(dip.isDry)
        assertNull(dip.step)
    }

    @Test
    fun `drizzle is worth braving, but not with black ice, thunder or no weather`() {
        val drizzle = forecast(steps(1 to 0.4))
        assertEquals("Het blijft miezeren. Jas aan en gaan.", answer(drizzle).advice!!.text)
        assertEquals("Het blijft miezeren.", answer(drizzle, weather = emptyList()).advice!!.text)
        val ice = hours { hour(it, condition = if (it == 2) WeatherCondition.FREEZING_DRIZZLE else WeatherCondition.OVERCAST) }
        assertEquals("Het blijft miezeren.", answer(drizzle, weather = ice).advice!!.text)
        assertEquals("Het gaat miezeren. Jas aan en gaan.", advice(2 to 0.0, 1 to 0.4).text)
    }

    @Test
    fun `snow and hail say so`() {
        val snow = answer(forecast(steps(1 to 0.4), PrecipType.SNOW))
        assertEquals("Het sneeuwt nu", snow.headline)
        assertEquals("Lichte sneeuw houdt voorlopig aan", snow.detail)
        assertEquals("Het blijft licht sneeuwen.", snow.advice!!.text)
        val later = answer(forecast(steps(8 to 0.0, 1 to 3.0), PrecipType.HAIL))
        assertEquals("Hagel over 40\u00A0min", later.headline)
        assertEquals("Nog 40 min droog, daarna hagel.", later.advice!!.text)
        assertEquals("Hagel rond 14:10. Blijf even binnen.", answer(forecast(steps(2 to 0.0, 1 to 3.0), PrecipType.HAIL)).advice!!.text)
        assertEquals("Natte sneeuw over 40\u00A0min", answer(forecast(steps(8 to 0.0, 1 to 3.0), PrecipType.SLEET)).headline)
    }

    @Test
    fun `hail inside or after a longer shower`() {
        fun types(vararg runs: Pair<Int, PrecipType?>) = runs.flatMap { (n, t) -> List(n) { t } }
        val rain = PrecipType.RAIN
        val hail = PrecipType.HAIL
        val later = forecast(steps(4 to 0.0, 1 to 4.0)).copy(types = types(4 to null, 8 to rain, 13 to hail))
        assertEquals("Nog 20 min droog, daarna regen en hagel.", answer(later).advice!!.text)
        val short = answer(forecast(steps(1 to 4.0)).copy(types = types(1 to hail, 24 to rain)))
        assertEquals("Het hagelt nu", short.headline)
        assertEquals("Regen houdt voorlopig aan", short.detail)
        val after = forecast(steps(4 to 4.0, 3 to 0.0, 1 to 4.0)).copy(types = types(4 to rain, 3 to null, 18 to hail))
        assertEquals("Droog gaatje: 14:20 – 14:35, daarna hagel.", answer(after).advice!!.text)
    }

    @Test
    fun `the fallback source never gives minutes`() {
        val a = answer(forecast(steps(4 to 0.0, 5 to 3.0, 1 to 0.0), source = ForecastSource.OPEN_METEO))
        assertEquals("Ga nu, of wacht tot rond 14:45.", a.advice!!.text)
        assertEquals("Ga nu: nog even droog.", answer(forecast(steps(8 to 0.0, 1 to 3.0), source = ForecastSource.OPEN_METEO)).advice!!.text)
    }

    @Test
    fun `no advice on an old or nearly finished forecast`() {
        val f = forecast(steps(8 to 0.0, 1 to 3.0))
        val old = answer(f, now = issued + 46.minutes)
        assertEquals("Geen actuele verwachting", old.headline)
        assertEquals("De laatste verwachting is van 14:00.", old.detail)
        assertNull(old.advice)
        assertNull(old.remaining)
        assertNull(answer(forecast(listOf(0.0, 0.0, 0.0, 3.0, 3.0))).advice)
    }

    @Test
    fun `any forecast gets an answer, and every shaded step is dry`() {
        val random = kotlin.random.Random(1)
        repeat(2_000) {
            var wet = random.nextBoolean()
            val values = List(25) {
                if (random.nextInt(4) == 0) wet = !wet
                if (wet) random.nextDouble(0.1, 12.0) else random.nextDouble(0.0, 0.1)
            }
            val types = values.map { PrecipType.entries.random(random) }
            val f = RainForecast(issued, 5.minutes, values, ForecastSource.entries.random(random), types)
            val a = answer(f, now = issued + random.nextInt(0, 60).minutes)
            val rest = a.remaining ?: return@repeat
            for (i in a.advice?.gaps.orEmpty().flatten()) assertTrue(rest.intensities[i] < DEFAULT_THRESHOLD_MM_PER_HOUR)
            a.advice?.step?.let { assertTrue(it in rest.intensities.indices) }
        }
    }

    // --- All dry: the 12-hour outlook ---

    private val dry = forecast(steps(1 to 0.0)) // until 16:05

    @Test
    fun `dry radar, dry half day`() {
        val a = answer(dry)
        assertEquals("Droog", a.headline)
        assertEquals("Blijft de komende 12 uur waarschijnlijk droog.", a.advice!!.text)
        assertEquals("12°, voelt als 10° · de was kan buiten", a.detail)
        assertEquals(12, a.outlook!!.size)
        assertEquals(12.0, a.dryHours, 0.0)
        assertEquals(issued, a.outlook.first().start)
        assertEquals("12° · de was kan buiten", answer(dry, feels = 12.4).detail)
    }

    @Test
    fun `an hourly chance is about the hour it starts`() {
        val chance = answer(dry, weather = hours { hour(it, probability = if (it >= 4) 40 else 5) })
        assertEquals("Droog tot een uur of 6, daarna kans op regen.", chance.advice!!.text)
        assertEquals("12°, voelt als 10° · de was kan buiten", chance.detail)
        assertEquals(4.0, chance.dryHours, 0.0)
        val rain = answer(dry, weather = hours { hour(it, probability = if (it >= 10) 80 else 5, mm = 2.84) })
        assertEquals("Droog tot een uur of 12, daarna waarschijnlijk regen.", rain.advice!!.text)
        assertEquals("00:00 · 80% kans · 2,8 mm", rain.outlook!![10].readout(::clock))
        assertEquals("15:00 · droog", rain.outlook[1].readout(::clock))
    }

    @Test
    fun `a wet spell is judged by more than its first hour`() {
        val building = hours { hour(it, probability = listOf(5, 5, 5, 5, 35, 60, 80).getOrElse(it) { 80 }, mm = 1.0) }
        assertEquals("Droog tot een uur of 6, daarna waarschijnlijk regen.", answer(dry, weather = building).advice!!.text)
        // Near certain is no "kans op", also when the model expects next to nothing.
        val trace = hours { hour(it, probability = if (it >= 4) 94 else 5, mm = 0.0) }
        assertEquals("Droog tot een uur of 6, daarna waarschijnlijk regen.", answer(dry, weather = trace).advice!!.text)
    }

    @Test
    fun `the radar wins inside its window`() {
        val a = answer(dry, weather = hours { hour(it, probability = 80, mm = 1.0) })
        assertEquals("Na 16:05 waarschijnlijk regen.", a.advice!!.text)
        assertEquals(listOf(0, 0, 80), a.outlook!!.take(3).map { it.probability })
        assertEquals("12°, voelt als 10°", a.detail)
        // Shaded as far as the radar sees: two hours and five minutes.
        assertEquals(2 + 5 / 60.0, a.dryHours, 0.001)
        val snow = hours { hour(it, probability = 40, condition = WeatherCondition.SNOW) }
        assertEquals("Na 16:05 kans op sneeuw.", answer(dry, weather = snow).advice!!.text)
    }

    @Test
    fun `no outlook without usable weather`() {
        for (weather in listOf(emptyList(), hours().take(6), hours { hour(it, probability = null) })) {
            val a = answer(dry, weather = weather)
            assertEquals("Droog zover de radar kijkt.", a.advice!!.text)
            assertEquals("Droog tot minstens 16:05", a.detail)
            assertNull(a.outlook)
            assertTrue(a.isAllDry)
        }
        assertNull(answer(dry, fetched = issued - 4.hours).outlook)
    }

    @Test
    fun `no laundry in the dark, the cold, the wind or the fog`() {
        val bad = listOf(
            hours { hour(it, isDay = it < 4) },
            hours { hour(it, temperature = 7.0) },
            hours { hour(it, wind = 45.0) },
            hours { hour(it, condition = WeatherCondition.FOG) },
        )
        for (weather in bad) assertEquals("12°, voelt als 10°", answer(dry, weather = weather).detail)
    }
}
