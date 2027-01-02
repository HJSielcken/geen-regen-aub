package org.theharmen.geenregenaub.web

import org.theharmen.geenregenaub.domain.RideAnswer
import org.theharmen.geenregenaub.domain.RidePlan
import org.theharmen.geenregenaub.domain.TravelMode
import kotlin.time.Instant

/** Het droge ritje (DryRide in the shared Kotlin): where to ask the rain, and what it comes down to. */
@JsExport
class Ride(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, mode: String, coarse: Boolean) {
    private val plan =
        RidePlan(fromLat, fromLon, toLat, toLon, TravelMode.fromWire(mode), if (coarse) RidePlan.FEW_POINTS else RidePlan.MAX_POINTS)

    /** "± 25 min fietsen", or null when it is no ride. */
    val summary: String? = plan.summary

    /** Why there is nothing to work out, or null. */
    val problem: String? = plan.problem

    /** The points to ask the rain for, in order: [lat, lon, lat, lon, …]. */
    val points: Array<Double> = plan.points.flatMap { listOf(it.lat, it.lon) }.toTypedArray()

    /** [forecasts] are for [points], in the same order. */
    fun answer(forecasts: Array<PointForecast>, nowMs: Double, clock: (Double) -> String): RideResult {
        val answer = RideAnswer.of(
            plan,
            forecasts.map { forecastOf(it.issuedAtMs, it.stepMinutes, it.values, it.types, it.knmi) },
            Instant.fromEpochMilliseconds(nowMs.toLong()),
        ) { clock(ms(it)) }
        return RideResult(
            text = answer.text,
            note = answer.note,
            isDry = answer.isDry,
            departures = answer.departures.map { Departure(ms(it.at), it.mmPerHour, it.isDry, it.type.wireName, it.readout) }.toTypedArray(),
            advised = answer.advised,
        )
    }
}

/** The rain at one point, as the relay gives it. */
@JsExport
class PointForecast(
    val issuedAtMs: Double,
    val stepMinutes: Int,
    val values: Array<Double>,
    val types: Array<String?>,
    val knmi: Boolean,
)

@JsExport
class RideResult(
    val text: String,
    val note: String?,
    val isDry: Boolean,
    val departures: Array<Departure>,
    val advised: Int?,
)

@JsExport
class Departure(val atMs: Double, val mmPerHour: Double, val isDry: Boolean, val type: String, val readout: String)

/** "Regen onderweg ophalen…" and what to say when that fails, for a point outside the radar or otherwise. */
@JsExport
fun rideLoading(): String = RideAnswer.LOADING

@JsExport
fun rideFailed(): String = RideAnswer.FAILED

@JsExport
fun rideOutside(): String = RideAnswer.OUTSIDE
