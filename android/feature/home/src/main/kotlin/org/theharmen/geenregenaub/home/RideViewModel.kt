package org.theharmen.geenregenaub.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.theharmen.geenregenaub.data.CachedForecast
import org.theharmen.geenregenaub.data.FailureReason
import org.theharmen.geenregenaub.data.GeenRegenData
import org.theharmen.geenregenaub.data.Place
import org.theharmen.geenregenaub.data.RefreshResult
import org.theharmen.geenregenaub.data.RideChoice
import org.theharmen.geenregenaub.domain.ForecastSource
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.RideAnswer
import org.theharmen.geenregenaub.domain.RidePlan
import org.theharmen.geenregenaub.domain.RidePoint
import org.theharmen.geenregenaub.domain.TravelMode
import java.util.Locale
import kotlin.math.abs

/** The ride on the card: [other] is the destination, or the start on the way back. */
internal data class Trip(val here: Place, val other: Place, val mode: TravelMode, val back: Boolean, val coarse: Boolean) {
    val plan: RidePlan = run {
        val (from, to) = if (back) other to here else here to other
        RidePlan(from.lat, from.lon, to.lat, to.lon, mode, if (coarse) RidePlan.FEW_POINTS else RidePlan.MAX_POINTS)
    }
}

/** The rain along [trip]; without [forecasts] it is on its way, or [failure] says why not. */
internal data class TripRain(val trip: Trip, val forecasts: List<RainForecast>? = null, val failure: String? = null)

/** Het droge ritje: remembers where to and how, and asks the rain at the points under way. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class RideViewModel(application: Application) : AndroidViewModel(application) {
    private val forecasts = GeenRegenData.forecastRepository(application)
    private val places = GeenRegenData.placeRepository(application)

    private data class Start(val place: Place, val coarse: Boolean)

    private val start = MutableStateFlow<Start?>(null)
    private val back = MutableStateFlow(false)
    private val attempt = MutableStateFlow(0)

    /** Null until read. */
    val choice: StateFlow<RideChoice?> = places.ride.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What came in last, to show at once when the screen comes back. */
    private var last: TripRain? = null

    /** Asks only while the card is on screen and there is somewhere to go. */
    internal val rain: StateFlow<TripRain?> = combine(start, places.ride, back, attempt) { start, ride, back, attempt ->
        val to = ride.to
        if (start == null || to == null) null else Trip(start.place, to, ride.mode, back, start.coarse) to attempt
    }
        .distinctUntilChanged()
        .flatMapLatest { asked -> if (asked == null) flowOf(null) else rainAlong(asked.first) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun rainAlong(trip: Trip): Flow<TripRain> = flow {
        val points = trip.plan.points
        // By bike or on foot often asks for the same points: then the rain is already here.
        val known = last?.takeIf { it.trip.plan.points == points }?.forecasts
        emit(TripRain(trip, known))
        if (points.isEmpty()) return@flow
        var shown = known
        while (true) {
            val answer = ask(points)
            if (answer.forecasts != null) shown = answer.forecasts
            // An answer that has come in stays while a refresh fails; it says itself when it is too old.
            val next = TripRain(trip, shown, answer.failure.takeIf { shown == null })
            last = next
            emit(next)
            delay(REFRESH_MS)
        }
    }

    private class Asked(val forecasts: List<RainForecast>?, val failure: String?)

    /** Each spot, as the relay rounds them, is asked for once, and once more when that fails. */
    private suspend fun ask(points: List<RidePoint>): Asked = coroutineScope {
        val spots = points.map { String.format(Locale.ROOT, "%.2f,%.2f", it.lat, it.lon) }
        val results = points.zip(spots).distinctBy { it.second }
            .map { (point, spot) -> async { spot to forecastAt(point) } }
            .awaitAll().toMap()
        val all = spots.map { results.getValue(it) }
        when {
            all.all { it is RefreshResult.Success } -> Asked(all.map { (it as RefreshResult.Success).forecast.forecast }, null)
            all.any { (it as? RefreshResult.Failure)?.reason == FailureReason.OUTSIDE_NL } -> Asked(null, RideAnswer.OUTSIDE)
            else -> Asked(null, RideAnswer.FAILED)
        }
    }

    private suspend fun forecastAt(point: RidePoint): RefreshResult {
        val place = Place("", point.lat, point.lon, isCurrentLocation = false)
        val first = forecasts.forecastFor(place)
        val again = first is RefreshResult.Failure && first.reason != FailureReason.OUTSIDE_NL && first.reason != FailureReason.UNAUTHORIZED
        return if (again) forecasts.forecastFor(place) else first
    }

    /** The place on screen, where the ride starts. A location fix that jitters is no new start. */
    fun startAt(forecast: CachedForecast) {
        val place = forecast.place
        val coarse = forecast.forecast.source != ForecastSource.KNMI
        val now = start.value
        val jitter = now != null && now.place.isCurrentLocation && place.isCurrentLocation &&
            abs(now.place.lat - place.lat) < 0.005 && abs(now.place.lon - place.lon) < 0.005
        start.value = Start(if (jitter) now.place else place, coarse)
    }

    /** Where to; null clears it. */
    fun rideTo(place: Place?) {
        back.value = false
        query.value = ""
        viewModelScope.launch { places.saveRide(RideChoice(place, choice.value?.mode ?: TravelMode.BIKE)) }
    }

    fun rideBy(mode: TravelMode) {
        val to = choice.value?.to ?: return
        viewModelScope.launch { places.saveRide(RideChoice(to, mode)) }
    }

    fun turnAround() {
        back.value = !back.value
    }

    fun retry() {
        attempt.value++
    }

    private val query = MutableStateFlow("")
    val searchQuery: StateFlow<String> = query.asStateFlow()

    val searchResults: StateFlow<SearchResults> = query
        .debounce(300)
        .distinctUntilChanged()
        .mapLatest { q -> if (q.isBlank()) SearchResults.Idle else search(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchResults.Idle)

    fun onQueryChange(value: String) {
        query.value = value
    }

    /** The search key on the keyboard: goes to the first place found, then runs [onChosen]. */
    fun rideToFirstResult(onChosen: () -> Unit) {
        val wanted = query.value
        if (wanted.isBlank()) return
        viewModelScope.launch {
            val place = (search(wanted) as? SearchResults.Found)?.places?.firstOrNull() ?: return@launch
            if (query.value != wanted) return@launch
            rideTo(place)
            onChosen()
        }
    }

    private suspend fun search(text: String): SearchResults = try {
        SearchResults.Found(places.search(text))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SearchResults.Failed
    }

    private companion object {
        const val REFRESH_MS = 5 * 60_000L
    }
}
