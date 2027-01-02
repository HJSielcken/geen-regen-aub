package org.theharmen.geenregenaub.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class DryRideTest {
    private val issued = Instant.parse("2026-11-02T13:00:00Z") // 14:00 in Amsterdam
    private fun clock(at: Instant) = (at + 1.hours).toString().substring(11, 16)

    /** North from Utrecht, by bike: 1 km in a straight line takes 4.9 minutes. */
    private fun plan(km: Double = 5.0, mode: TravelMode = TravelMode.BIKE, maxPoints: Int = RidePlan.MAX_POINTS) =
        RidePlan(52.09, 5.12, 52.09 + km / 111.2, 5.12, mode, maxPoints)

    private fun steps(vararg runs: Pair<Int, Double>): List<Double> {
        val values = runs.flatMap { (n, v) -> List(n) { v } }
        return values + List((25 - values.size).coerceAtLeast(0)) { values.last() }
    }

    private fun forecast(values: List<Double>, type: PrecipType? = null, at: Instant = issued, source: ForecastSource = ForecastSource.KNMI) =
        RainForecast(at, 5.minutes, values, source, if (type == null) emptyList() else values.map { type })

    private fun ride(
        vararg runs: Pair<Int, Double>,
        type: PrecipType? = null,
        source: ForecastSource = ForecastSource.KNMI,
        now: Instant = issued,
        plan: RidePlan = plan(),
    ) = RideAnswer.of(plan, plan.points.map { forecast(steps(*runs), type, source = source) }, now, ::clock)

    @Test
    fun `a ride is a straight line with a detour`() {
        val p = plan()
        assertEquals("± 24 min fietsen", p.summary)
        assertEquals(listOf(0.0, 0.2, 0.4, 0.6, 0.8, 1.0), p.points.map { it.fraction })
        assertEquals("± 78 min lopen", plan(mode = TravelMode.WALK).summary)
        assertEquals(12, plan(km = 18.0).points.size)
        assertEquals(3, plan(km = 18.0, maxPoints = RidePlan.FEW_POINTS).points.size)
        assertEquals(2, plan(km = 0.4).points.size)
    }

    @Test
    fun `too close and too far are no ride`() {
        assertEquals("Je bent er al.", plan(km = 0.2).problem)
        assertNull(plan(km = 0.31).problem)
        assertNull(plan(km = 18.4).problem)
        assertEquals("Te ver om met de radar te voorspellen.", plan(km = 18.6).problem)
        assertTrue(plan(km = 18.6).points.isEmpty())
        assertNull(plan(km = 0.2).summary)
        assertEquals("± 109 min lopen", plan(km = 7.0, mode = TravelMode.WALK).summary)
        assertEquals("± 5 uur lopen", plan(km = 18.6, mode = TravelMode.WALK).summary)
        assertEquals("Te ver om met de radar te voorspellen.", RideAnswer.of(plan(km = 50.0), emptyList(), issued, ::clock).text)
    }

    @Test
    fun `dry all along`() {
        val a = ride(1 to 0.0)
        // The ride takes 24 minutes and the radar sees until 16:05.
        assertEquals("Tot minstens 15:35 kun je droog weg.", a.text)
        assertTrue(a.isDry)
        assertEquals(0, a.advised)
        assertEquals("Nu · droog · aankomst 14:24", a.departures[0].readout)
        assertEquals("14:05 · droog · aankomst 14:29", a.departures[1].readout)
    }

    @Test
    fun `dry when you go now`() {
        assertEquals("Ga nu: vertrek vóór 14:30 en je blijft droog.", ride(12 to 0.0, 1 to 3.0).text)
        assertEquals("Ga meteen, dan blijf je droog.", ride(7 to 0.0, 1 to 3.0).text)
    }

    @Test
    fun `dry when you wait`() {
        val a = ride(6 to 3.0, 1 to 0.0)
        assertEquals("Wacht tot 14:30, dan blijf je droog.", a.text)
        assertEquals("14:30", clock(a.departures[a.advised!!].at))
        assertTrue(a.isDry)
        assertEquals("Wacht tot rond 15:10, dan blijf je droog.", ride(14 to 3.0, 1 to 0.0).text)
        assertEquals("Vertrek tussen 14:30 en 14:35, dan blijf je droog.", ride(6 to 3.0, 7 to 0.0, 1 to 3.0).text)
        assertEquals("Vertrek om 14:30, dan blijf je droog.", ride(6 to 3.0, 6 to 0.0, 1 to 3.0).text)
    }

    @Test
    fun `never dry`() {
        val a = ride(8 to 6.0, 8 to 0.3, 1 to 6.0)
        assertEquals("Bijna droog: vertrek om 14:40, een paar spatten.", a.text)
        assertFalse(a.isDry)
        assertEquals("Tot rond 15:35 word je onderweg nat.", ride(1 to 5.0).text)
        assertEquals("Tot rond 15:35 word je onderweg doorweekt.", ride(1 to 12.0).text)
        assertEquals("Tot rond 15:35 krijg je onderweg een paar spatten.", ride(1 to 0.3).text)
        // A little less rain is no reason to wait.
        assertEquals("Tot rond 15:35 word je onderweg nat.", ride(8 to 5.0, 1 to 4.0).text)
        assertEquals("Nu · nat · 2,0 mm", ride(1 to 5.0).departures[0].readout)
    }

    @Test
    fun `a dry gap too short for the ride`() {
        // Dry here from 14:30 to 14:45, and the ride takes 24 minutes.
        val a = ride(6 to 3.0, 4 to 0.0, 1 to 0.5)
        assertEquals("Bijna droog: vertrek om 14:30, een paar spatten.", a.text)
        assertEquals("Bij vertrek is het droog, onderweg niet.", a.note)
        // Wet at the advised departure, whatever it is now.
        assertNull(ride(8 to 6.0, 8 to 0.3, 1 to 6.0).note)
    }

    @Test
    fun `hail and snow`() {
        val hail = ride(1 to 5.0, type = PrecipType.HAIL)
        assertEquals("Hagel onderweg. Wacht liever even.", hail.text)
        assertNull(hail.advised)
        val snow = ride(1 to 2.0, type = PrecipType.SNOW)
        assertEquals("Tot rond 15:35 sneeuwt het onderweg.", snow.text)
        assertEquals("Het kan glad zijn.", snow.note)
        assertEquals("Minst sneeuw om 14:40.", ride(8 to 6.0, 8 to 0.3, 1 to 6.0, type = PrecipType.SNOW).text)
        // Hail now, rain later: never advise the hail, however little.
        val p = plan()
        val types = List(10) { PrecipType.HAIL } + List(15) { PrecipType.RAIN }
        val mixed = RideAnswer.of(p, p.points.map { forecast(steps(10 to 0.5, 1 to 3.0)).copy(types = types) }, issued, ::clock)
        assertEquals("Vertrek om 14:50, dan word je het minst nat.", mixed.text)
    }

    @Test
    fun `rain only where you are going`() {
        val p = plan()
        fun answer(there: List<Double>) =
            RideAnswer.of(p, p.points.map { forecast(if (it.fraction == 1.0) there else steps(1 to 0.0)) }, issued, ::clock)
        // You arrive at 14:24, when it still rains there.
        val later = answer(steps(7 to 3.0, 1 to 0.0))
        assertEquals("Wacht tot 14:15, dan blijf je droog.", later.text)
        assertEquals("Hier is het droog, onderweg niet.", later.note)
        // The shower there is over before you arrive.
        assertEquals("Tot minstens 15:35 kun je droog weg.", answer(steps(4 to 3.0, 1 to 0.0)).text)
    }

    @Test
    fun `a shower that crosses the line halfway`() {
        val p = plan()
        // At the third point from 14:10 to 14:25; you pass it about ten minutes after you leave.
        val a = RideAnswer.of(p, p.points.mapIndexed { i, _ -> forecast(if (i == 2) steps(2 to 0.0, 3 to 4.0, 1 to 0.0) else steps(1 to 0.0)) }, issued, ::clock)
        assertEquals(listOf(false, false, false, false, true), a.departures.take(5).map { it.isDry })
    }

    @Test
    fun `points can have forecasts of different ages`() {
        val p = plan()
        // The same rain until 14:30 everywhere, seen five minutes later at every other point.
        val a = RideAnswer.of(
            p,
            p.points.mapIndexed { i, _ -> if (i % 2 == 0) forecast(steps(6 to 3.0, 1 to 0.0)) else forecast(steps(5 to 3.0, 1 to 0.0), at = issued + 5.minutes) },
            issued + 6.minutes,
            ::clock,
        )
        assertEquals("Wacht tot 14:30, dan blijf je droog.", a.text)
    }

    @Test
    fun `nothing missing is taken for dry`() {
        val p = plan()
        assertEquals(RideAnswer.FAILED, RideAnswer.of(p, emptyList(), issued, ::clock).text)
        assertEquals(RideAnswer.FAILED, RideAnswer.of(p, p.points.map { forecast(emptyList()) }, issued, ::clock).text)
        assertEquals("Geen actuele verwachting voor dit ritje.", ride(1 to 0.0, now = issued + 46.minutes).text)
        assertEquals("Deze rit duurt te lang voor de radar van nu.", ride(1 to 0.0, plan = plan(km = 18.4), now = issued + 25.minutes).text)
        assertTrue(ride(1 to 0.0).departures.all { it.arrival <= issued + 120.minutes })
    }

    @Test
    fun `the fallback source is coarse`() {
        val a = ride(6 to 3.0, 1 to 0.0, source = ForecastSource.OPEN_METEO)
        assertEquals("Wacht tot rond 14:30, dan blijf je droog.", a.text)
        assertEquals("Grove verwachting.", a.note)
    }

    @Test
    fun `past midnight`() {
        val late = Instant.parse("2026-11-02T22:30:00Z")
        val p = plan()
        val a = RideAnswer.of(p, p.points.map { forecast(steps(8 to 3.0, 1 to 0.0), at = late) }, late, ::clock)
        assertEquals("Wacht tot 00:10, dan blijf je droog.", a.text)
    }

    @Test
    fun `any rain gives an answer, and dry means dry all the way`() {
        val random = kotlin.random.Random(2)
        repeat(1_000) {
            val p = plan(km = random.nextDouble(0.4, 18.0))
            val forecasts = p.points.map {
                var wet = random.nextInt(4) == 0
                forecast(List(25) {
                    if (random.nextInt(6) == 0) wet = !wet
                    if (wet) random.nextDouble(0.1, 12.0) else 0.0
                }).copy(types = List(25) { PrecipType.entries.random(random) })
            }
            val now = issued + random.nextInt(0, 40).minutes
            val a = RideAnswer.of(p, forecasts, now, ::clock)
            a.advised?.let { assertEquals(a.isDry, a.departures[it].isDry) }
            for (d in a.departures.filter { it.isDry }) {
                p.points.forEachIndexed { i, point ->
                    val k = ((d.at + p.duration * point.fraction - issued) / 5.minutes).toInt()
                    assertTrue(forecasts[i].intensities[k] < 0.1)
                }
            }
            if (a.advised != null) assertTrue(a.departures[a.advised!!].type != PrecipType.HAIL || a.isDry)
        }
    }
}
