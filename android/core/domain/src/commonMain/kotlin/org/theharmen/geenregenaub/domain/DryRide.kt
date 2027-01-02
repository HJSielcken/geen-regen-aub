package org.theharmen.geenregenaub.domain

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** How you travel, with an everyday pace for it. */
enum class TravelMode(val wireName: String, val kmh: Double, val dutch: String) {
    BIKE("bike", 18.0, "fietsen"),
    WALK("walk", 5.0, "lopen"),
    ;

    companion object {
        fun fromWire(name: String?): TravelMode = entries.firstOrNull { it.wireName == name } ?: BIKE
    }
}

/** A point under way, passed after [fraction] of the ride. */
data class RidePoint(val lat: Double, val lon: Double, val fraction: Double)

/**
 * A ride along a straight line, made longer by [DETOUR] for the bends of a real route: enough to
 * know where you are when, without asking anyone for a route.
 */
class RidePlan(
    fromLat: Double,
    fromLon: Double,
    toLat: Double,
    toLon: Double,
    val mode: TravelMode,
    /** At most this many points to ask the rain for, both ends included. */
    maxPoints: Int = MAX_POINTS,
) {
    private val straightKm: Double = run {
        val middle = (fromLat + toLat) / 2 * PI / 180
        hypot((toLat - fromLat) * KM_PER_DEGREE, (toLon - fromLon) * KM_PER_DEGREE * cos(middle))
    }

    val duration: Duration = (straightKm * DETOUR / mode.kmh).hours

    /** Why there is nothing to work out, or null. */
    val problem: String? = when {
        straightKm < NEAR_KM -> "Je bent er al."
        duration > MAX_DURATION -> "Te ver om met de radar te voorspellen."
        else -> null
    }

    /** Where to ask the rain: a kilometre or two apart; none when there is a [problem]. */
    val points: List<RidePoint> = if (problem != null) {
        emptyList()
    } else {
        val last = ceil(straightKm - 0.01).toInt().coerceIn(1, maxPoints - 1)
        (0..last).map { i ->
            val f = i.toDouble() / last
            RidePoint(fromLat + (toLat - fromLat) * f, fromLon + (toLon - fromLon) * f, f)
        }
    }

    /** "± 25 min fietsen", also when that is too far; null when you are there already. */
    val summary: String? = when {
        straightKm < NEAR_KM -> null
        duration < 2.hours -> "± ${duration.inWholeMinutesRounded().coerceAtLeast(1)} min ${mode.dutch}"
        else -> "± ${(duration / 1.hours).roundToInt()} uur ${mode.dutch}"
    }

    companion object {
        const val MAX_POINTS = 12

        /** For the fallback source, which answers only so many questions an hour. */
        const val FEW_POINTS = 3
        private const val DETOUR = 1.2
        private const val NEAR_KM = 0.3
        private const val KM_PER_DEGREE = 111.2
        private val MAX_DURATION = 90.minutes

        private fun Duration.inWholeMinutesRounded() = (inWholeSeconds / 60.0).roundToInt()
    }
}

/** What leaving at [at] brings. */
data class RideDeparture(
    val at: Instant,
    val arrival: Instant,
    /** All the rain that falls on you, in mm. */
    val mm: Double,
    /** Its average on the way, in mm/h: for the height and colour of the bar. */
    val mmPerHour: Double,
    /** No rain on any stretch when you pass it, nor in the step after that. */
    val isDry: Boolean,
    /** What falls most, or hail when there is any. */
    val type: PrecipType,
    /** "Nu" or "14:40". */
    private val label: String,
    private val arrivalLabel: String,
) {
    /** "14:40 · droog · aankomst 15:05", or "14:40 · een beetje nat · 0,6 mm". */
    val readout: String
        get() {
            if (isDry) return "$label · droog · aankomst $arrivalLabel"
            val tenths = (mm * 10).roundToInt()
            val amount = if (tenths > 0) " · ${tenths / 10},${tenths % 10} mm" else ""
            return when (type) {
                PrecipType.HAIL, PrecipType.SNOW -> "$label · ${type.dutch}$amount"
                else -> "$label · ${wetness(mm)}$amount"
            }
        }
}

/** Less than this is "een paar spatten". */
private const val SPATTER_MM = 0.2

/** "een paar spatten" up to "doorweekt". */
private fun wetness(mm: Double): String = when {
    mm < SPATTER_MM -> "een paar spatten"
    mm < 1.0 -> "een beetje nat"
    mm < 2.5 -> "nat"
    else -> "doorweekt"
}

/** Het droge ritje: when to leave to stay dry, or else as dry as can be. */
data class RideAnswer(
    /** "Wacht tot 14:50, dan blijf je droog." */
    val text: String,
    /** A second, smaller line, or null. */
    val note: String? = null,
    /** The departure [text] names is dry. */
    val isDry: Boolean = false,
    /** Every five minutes from now, as far as the radar sees the whole ride. */
    val departures: List<RideDeparture> = emptyList(),
    /** The one [text] names, or null. */
    val advised: Int? = null,
) {
    companion object {
        const val LOADING = "Regen onderweg ophalen…"
        const val FAILED = "Het ritje is nu niet te berekenen."
        const val OUTSIDE = "Een deel van de route valt buiten de radar."

        private val EVERY = 5.minutes

        /** Further ahead a nowcast is no longer good to the minute. */
        private val EXACT_WITHIN = 1.hours
        private val SHORT = 10.minutes

        /** So much of the rain has to go before waiting is worth it. */
        private const val WORTH_WAITING = 0.7
        private const val SAME_MM = 0.05

        /** [forecasts] are for the points of [plan], in order. [clock] writes a moment as "HH:mm". */
        fun of(plan: RidePlan, forecasts: List<RainForecast>, now: Instant, clock: (Instant) -> String): RideAnswer {
            plan.problem?.let { return RideAnswer(it) }
            if (forecasts.size != plan.points.size || forecasts.any { it.intensities.isEmpty() }) return RideAnswer(FAILED)
            if (forecasts.any { it.isStale(now) }) return RideAnswer("Geen actuele verwachting voor dit ritje.")
            val departures = departures(plan, forecasts, now, clock)
            if (departures.size < 3) return RideAnswer("Deze rit duurt te lang voor de radar van nu.")

            val exact = forecasts.all { it.source == ForecastSource.KNMI }
            fun at(i: Int): String {
                val time = departures[i].at
                return if (exact && time - now <= EXACT_WITHIN) clock(time) else "rond ${clock(time)}"
            }
            val dry = departures.map { it.isDry }
            val coarse = "Grove verwachting.".takeIf { !exact }
            fun answer(text: String, advised: Int?, note: String? = coarse) =
                RideAnswer(text, note, advised != null && dry[advised], departures, advised)

            if (dry.all { it }) return answer("Tot minstens ${clock(departures.last().at)} kun je droog weg.", 0)
            if (dry.first()) {
                val last = dry.indexOf(false) - 1
                return if (departures[last].at - now >= SHORT) {
                    answer("Ga nu: vertrek vóór ${clock(departures[last].at)} en je blijft droog.", 0)
                } else {
                    answer("Ga meteen, dan blijf je droog.", 0)
                }
            }

            // The graph above says dry, this says wet: say where the difference is.
            val here = "Hier is het droog, onderweg niet.".takeIf { isDryAt(forecasts.first(), now) == true }
            val start = dry.indexOf(true)
            if (start > 0) {
                val last = (start until dry.size).takeWhile { dry[it] }.last()
                val ends = last < dry.lastIndex
                val text = when {
                    ends && last == start -> "Vertrek ${if (at(start).startsWith("rond")) at(start) else "om ${at(start)}"}, dan blijf je droog."
                    ends && departures[last].at - departures[start].at <= SHORT ->
                        "Vertrek tussen ${clock(departures[start].at)} en ${clock(departures[last].at)}, dan blijf je droog."
                    else -> "Wacht tot ${at(start)}, dan blijf je droog."
                }
                return answer(text, start, here ?: coarse)
            }

            val safe = departures.indices.filter { departures[it].type != PrecipType.HAIL }
            if (safe.isEmpty()) return answer("Hagel onderweg. Wacht liever even.", null)
            val least = safe.minOf { departures[it].mm }
            val best = safe.first { departures[it].mm <= least + SAME_MM }
            val first = departures.first()
            val waitingHelps = best > 0 && (first.type == PrecipType.HAIL || departures[best].mm <= first.mm * WORTH_WAITING)
            val advised = if (waitingHelps) best else 0
            val chosen = departures[advised]
            val moment = if (at(advised).startsWith("rond")) at(advised) else "om ${at(advised)}"
            // As far as the radar sees: after that it may well get dry.
            val until = "Tot ${at(departures.lastIndex)}"
            if (chosen.type == PrecipType.SNOW) {
                val text = if (waitingHelps) "Minst sneeuw $moment." else "$until sneeuwt het onderweg."
                return answer(text, advised, "Het kan glad zijn.")
            }
            val wet = wetness(chosen.mm)
            val text = when {
                waitingHelps && chosen.mm < SPATTER_MM -> "Bijna droog: vertrek $moment, $wet."
                waitingHelps -> "Vertrek $moment, dan word je het minst nat."
                chosen.mm < SPATTER_MM -> "$until krijg je onderweg $wet."
                else -> "$until word je onderweg $wet."
            }
            // The page may show a dry gap at that moment, too short for the whole ride.
            val dryStart = "Bij vertrek is het droog, onderweg niet.".takeIf { isDryAt(forecasts.first(), chosen.at) == true }
            return answer(text, advised, dryStart ?: coarse)
        }

        private fun departures(plan: RidePlan, forecasts: List<RainForecast>, now: Instant, clock: (Instant) -> String): List<RideDeparture> {
            val every = EVERY.inWholeSeconds
            // Now, then the round five minutes after it; one that is nearly now adds nothing.
            val next = Instant.fromEpochSeconds(((now.epochSeconds + every / 2) / every + 1) * every)
            val times = sequenceOf(now) + generateSequence(next) { it + EVERY }
            return times.map { departure(plan, forecasts, it, if (it == now) "Nu" else clock(it), clock) }
                .takeWhile { it != null }.filterNotNull().toList()
        }

        /** Null when the radar doesn't see the whole ride. */
        private fun departure(
            plan: RidePlan,
            forecasts: List<RainForecast>,
            at: Instant,
            label: String,
            clock: (Instant) -> String,
        ): RideDeparture? {
            val points = plan.points
            var mmPerHour = 0.0
            var dry = true
            val amounts = mutableMapOf<PrecipType, Double>()
            for ((i, point) in points.withIndex()) {
                val f = forecasts[i]
                val step = stepAt(f, at + plan.duration * point.fraction) ?: return null
                // The step after it counts too: a few minutes late is soon enough.
                if (step + 1 > f.intensities.lastIndex) return null
                // Each point stands for the stretch halfway to its neighbours.
                val before = if (i == 0) 0.0 else point.fraction - points[i - 1].fraction
                val after = if (i == points.lastIndex) 0.0 else points[i + 1].fraction - point.fraction
                mmPerHour += f.intensities[step] * (before + after) / 2
                for (k in step..step + 1) {
                    val mm = f.intensities[k]
                    if (mm < Intensity.LIGHT.minMmPerHour) continue
                    dry = false
                    amounts[f.typeAt(k)] = (amounts[f.typeAt(k)] ?: 0.0) + mm
                }
            }
            val type = if (PrecipType.HAIL in amounts) PrecipType.HAIL else amounts.maxByOrNull { it.value }?.key ?: PrecipType.RAIN
            val arrival = at + plan.duration
            return RideDeparture(at, arrival, mmPerHour * (plan.duration / 1.hours), mmPerHour, dry, type, label, clock(arrival))
        }

        /** The step of [f] that holds [time]; null outside it. A forecast that starts a little later counts from its start. */
        private fun stepAt(f: RainForecast, time: Instant): Int? {
            val steps = (time - f.issuedAt) / f.step
            return when {
                steps >= f.intensities.size || steps < -1 -> null
                else -> steps.toInt().coerceAtLeast(0)
            }
        }

        private fun isDryAt(f: RainForecast, time: Instant): Boolean? =
            stepAt(f, time)?.let { i -> (i..minOf(i + 1, f.intensities.lastIndex)).all { f.intensities[it] < Intensity.LIGHT.minMmPerHour } }
    }
}
