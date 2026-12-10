package org.theharmen.geenregenaub.map

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.theharmen.geenregenaub.data.CachedForecast
import org.theharmen.geenregenaub.data.FailureReason
import org.theharmen.geenregenaub.data.GeenRegenData
import org.theharmen.geenregenaub.data.Place
import org.theharmen.geenregenaub.data.RefreshResult
import org.theharmen.geenregenaub.data.radar.RadarFrames
import org.theharmen.geenregenaub.data.weather.WeatherData
import org.theharmen.geenregenaub.data.wind.WindForecast
import org.theharmen.geenregenaub.domain.MapMode
import org.theharmen.geenregenaub.domain.MapTimeline
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.WeatherForecast
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/** What the big map shows. */
enum class MapLayer { RAIN, WIND }

data class RadarMapState(
    val layer: MapLayer = MapLayer.RAIN,
    /** The wind forecast for the wind map, hourly; null until it is loaded. */
    val wind: WindForecast? = null,
    /** The hour of [wind] on show. */
    val windIndex: Int = 0,
    val windLoading: Boolean = false,
    val windFailed: Boolean = false,
    val frames: RadarFrames? = null,
    /** Decoded pictures by frame index; frames still downloading are missing. */
    val images: Map<Int, Bitmap> = emptyMap(),
    val index: Int = 0,
    val playing: Boolean = false,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val unavailable: Boolean = false,
    /** The place the home screen shows, for the pin and the first camera position. */
    val place: Place? = null,
    /** The home screen's 2-hour forecast, shown as a graph under the map. */
    val forecast: CachedForecast? = null,
    /** The point held on the map (or under the centre pin while picking), with its rain and weather. */
    val point: MapPoint? = null,
    val favorites: List<Place> = emptyList(),
    /** Name of a place that was just saved, for a short confirmation; null when there is none. */
    val savedName: String? = null,
) {
    val isReady: Boolean get() = frames != null && images.isNotEmpty()
}

/** Any point on the map, looked up on its own: the town name, the rain and the weather there. */
data class MapPoint(
    val lat: Double,
    val lon: Double,
    /** The town, once known; null while looking it up, or abroad. */
    val name: String? = null,
    val nameLoading: Boolean = true,
    val rain: RainForecast? = null,
    val rainFailure: FailureReason? = null,
    val rainLoading: Boolean = true,
    val weather: WeatherForecast? = null,
    val weatherLoading: Boolean = true,
) {
    /** The point as a place to save or use: named after its town, else its coordinates. */
    val place: Place get() = Place(name ?: coordinates(lat, lon), lat, lon, isCurrentLocation = false)

    companion object {
        /** "52,13° N 5,43° O". */
        fun coordinates(lat: Double, lon: Double): String {
            val nl = Locale.forLanguageTag("nl-NL")
            val ns = if (lat >= 0) "N" else "Z"
            val eo = if (lon >= 0) "O" else "W"
            return String.format(nl, "%.2f° %s %.2f° %s", kotlin.math.abs(lat), ns, kotlin.math.abs(lon), eo)
        }
    }
}

class RadarMapViewModel(application: Application) : AndroidViewModel(application) {
    private val radar = GeenRegenData.radarRepository
    private val forecasts = GeenRegenData.forecastRepository(application)
    private val places = GeenRegenData.placeRepository(application)
    private val weather = WeatherData.repository(application)
    private val windRepository = GeenRegenData.windRepository
    private var windJob: Job? = null
    private var pointJob: Job? = null

    private val _state = MutableStateFlow(RadarMapState())
    val state: StateFlow<RadarMapState> = _state.asStateFlow()

    private var loadJob: Job? = null

    // Rain and wind play alike: each has the shared MapTimeline, and one ticker moves the one on show.
    private var rainTimeline: MapTimeline? = null
    private var windTimeline: MapTimeline? = null

    init {
        viewModelScope.launch {
            combine(forecasts.cachedForecast, forecasts.temporaryForecast, places.settings) { default, temporary, settings ->
                settings.shown(Instant.now(), default, temporary) { it.place }
            }.collect { cached ->
                _state.update { it.copy(place = cached?.place, forecast = cached) }
            }
        }
        viewModelScope.launch {
            places.favorites.collect { favorites -> _state.update { it.copy(favorites = favorites) } }
        }
        load()
        viewModelScope.launch {
            while (isActive) {
                delay(TICK_MS)
                val layer = _state.value.layer
                val timeline = timelineOf(layer) ?: continue
                if (timeline.tick(System.currentTimeMillis())) publish(layer, timeline)
            }
        }
    }

    private fun timelineOf(layer: MapLayer): MapTimeline? = when (layer) {
        MapLayer.RAIN -> rainTimeline
        MapLayer.WIND -> windTimeline
    }

    private fun publish(layer: MapLayer, timeline: MapTimeline) {
        _state.update {
            when (layer) {
                MapLayer.RAIN -> it.copy(index = timeline.index, playing = !timeline.held)
                MapLayer.WIND -> it.copy(windIndex = timeline.index, playing = !timeline.held)
            }
        }
    }

    /** Holds [layer]'s frame [index] (a finger on its graph), or lets go with `null` and plays on. */
    private fun hold(layer: MapLayer, index: Int?) {
        val timeline = timelineOf(layer) ?: return
        if (index == null) timeline.release() else timeline.hold(index)
        publish(layer, timeline)
    }

    fun load() {
        if (loadJob?.isActive == true) return
        if (!radar.isAvailable) {
            _state.update { it.copy(loading = false, unavailable = true) }
            return
        }
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, failed = false) }
            try {
                val frames = radar.frames()
                val now = frames.frames.indexOfLast { it.observed }.coerceAtLeast(0)
                rainTimeline = MapTimeline(MapMode.RAIN, frames.frames.size, now, allReady = false)
                _state.update { it.copy(frames = frames, images = emptyMap(), index = now) }
                // "Now" first, then outwards, so the map shows something right away.
                val order = frames.frames.indices.sortedBy { kotlin.math.abs(it - now) }
                val gate = Semaphore(PARALLEL_DOWNLOADS)
                order.map { i ->
                    async {
                        gate.withPermit {
                            val bytes = radar.image(frames.frames[i])
                            val bitmap = withContext(Dispatchers.Default) {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                            if (bitmap != null) {
                                _state.update { it.copy(images = it.images + (i to bitmap)) }
                                // Played as soon as it is in.
                                rainTimeline?.ready(i)
                            }
                        }
                    }
                }.awaitAll()
                _state.update { it.copy(loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, failed = !it.isReady) }
            }
        }
    }

    /**
     * Holds the rain frame closest to [time] while a finger is on the rain graph; `null` (let go)
     * plays on from there. The same for the wind graph: [selectWindHour].
     */
    fun selectTime(time: Instant?) {
        hold(MapLayer.RAIN, time?.let(::rainFrameAt))
    }

    /**
     * Shows the frame closest to [time] and stays there while the rain graph elsewhere (the home
     * screen) has that moment picked; `null` lets the animation carry on.
     */
    fun holdAt(time: Instant?) {
        hold(MapLayer.RAIN, time?.let(::rainFrameAt))
    }

    private fun rainFrameAt(time: Instant): Int? {
        val frames = _state.value.frames?.frames ?: return null
        return frames.indices.minByOrNull { abs(Duration.between(frames[it].time, time).seconds) }
    }

    /**
     * Looks up the point at [lat], [lon]: its town, rain and weather, each shown as it comes in.
     * A new point cancels the lookups for the previous one.
     */
    fun inspect(lat: Double, lon: Double) {
        val current = _state.value.point
        if (current != null && abs(current.lat - lat) < 1e-5 && abs(current.lon - lon) < 1e-5) return
        pointJob?.cancel()
        _state.update { it.copy(point = MapPoint(lat, lon)) }
        pointJob = viewModelScope.launch {
            launch {
                val name = places.nameAt(lat, lon)
                updatePoint(lat, lon) { it.copy(name = name, nameLoading = false) }
            }
            launch {
                val spot = Place(MapPoint.coordinates(lat, lon), lat, lon, isCurrentLocation = false)
                when (val result = forecasts.forecastFor(spot)) {
                    is RefreshResult.Success -> updatePoint(lat, lon) {
                        it.copy(rain = result.forecast.forecast, rainLoading = false)
                    }
                    is RefreshResult.Failure -> updatePoint(lat, lon) {
                        it.copy(rainFailure = result.reason, rainLoading = false)
                    }
                }
            }
            launch {
                val spot = Place(MapPoint.coordinates(lat, lon), lat, lon, isCurrentLocation = false)
                val forecast = weather.forecastFor(spot)
                updatePoint(lat, lon) { it.copy(weather = forecast, weatherLoading = false) }
            }
        }
    }

    /** Applies [change] only while the point at [lat], [lon] is still the one on screen. */
    private fun updatePoint(lat: Double, lon: Double, change: (MapPoint) -> MapPoint) {
        _state.update { s ->
            val point = s.point
            if (point != null && point.lat == lat && point.lon == lon) s.copy(point = change(point)) else s
        }
    }

    fun dismissPoint() {
        pointJob?.cancel()
        _state.update { it.copy(point = null) }
    }

    /** Shows the point on the home screen for a while, without changing the default; then [done]. */
    fun useTemporarily(done: () -> Unit) {
        val point = _state.value.point ?: return
        viewModelScope.launch {
            places.chooseTemporarily(point.place)
            done()
        }
    }

    /** Saves the point as [name]; the star in the place sheet can make it the default. */
    fun save(name: String) {
        val point = _state.value.point ?: return
        val place = point.place
        val savedName = name.trim().ifEmpty { place.name }
        viewModelScope.launch {
            places.saveFavorite(place, savedName)
            _state.update { it.copy(savedName = savedName) }
        }
    }

    fun savedShown() {
        _state.update { it.copy(savedName = null) }
    }

    /** Switches between the rain radar and the wind map; the wind is loaded the first time. */
    fun showLayer(layer: MapLayer) {
        if (_state.value.layer == layer) return
        _state.update { it.copy(layer = layer) }
        if (layer == MapLayer.WIND && _state.value.wind == null) loadWind()
    }

    fun loadWind() {
        if (windJob?.isActive == true) return
        if (!windRepository.isAvailable) {
            _state.update { it.copy(windFailed = true) }
            return
        }
        windJob = viewModelScope.launch {
            _state.update { it.copy(windLoading = true, windFailed = false) }
            try {
                val forecast = windRepository.forecast()
                val now = Instant.now()
                val index = forecast.frames.indices.minByOrNull {
                    abs(Duration.between(forecast.frames[it].time, now).seconds)
                } ?: 0
                windTimeline = MapTimeline(MapMode.WIND, forecast.frames.size, index)
                _state.update { it.copy(wind = forecast, windIndex = index, windLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(windLoading = false, windFailed = it.wind == null) }
            }
        }
    }

    /** Holds wind hour [index] while a finger is on the wind graph; `null` (let go) plays on, as rain does. */
    fun selectWindHour(index: Int?) {
        hold(MapLayer.WIND, index)
    }

    private companion object {
        const val PARALLEL_DOWNLOADS = 4
        const val TICK_MS = 50L
    }
}
