package org.theharmen.geenregenaub.map

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Clock
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.theharmen.geenregenaub.data.isSameSpot
import org.theharmen.geenregenaub.data.radar.RadarBounds
import org.theharmen.geenregenaub.data.radar.RadarFrame
import org.theharmen.geenregenaub.data.wind.WindField
import org.theharmen.geenregenaub.domain.MapLabel
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.remainingAt
import org.theharmen.geenregenaub.home.RainGraph
import org.theharmen.geenregenaub.ui.theme.isAppInDarkTheme

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private const val RADAR_SOURCE = "radar"
private const val RADAR_LAYER = "radar-layer"
private const val PIN_SOURCE = "pin"
private const val PIN_LAYER = "pin-layer"
private const val POINT_SOURCE = "point"
private const val POINT_LAYER = "point-layer"
private const val WIND_SOURCE = "wind"
private const val WIND_LAYER = "wind-layer"

/**
 * Animated radar: the past hour as measured, then the 2-hour forecast, over a map of the Netherlands.
 * Holding a point shows the rain and weather there, to save it or show it on the home screen.
 *
 * With [pickPlace] the map is a place picker: a pin stays in the middle while the map moves
 * under it, and [onPlaceChosen] runs once the user picks the point.
 */
@Composable
fun RadarMapScreen(
    onBack: () -> Unit,
    pickPlace: Boolean = false,
    onPlaceChosen: () -> Unit = onBack,
    viewModel: RadarMapViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val dark = isAppInDarkTheme()
    val point = state.point
    var naming by remember { mutableStateOf(false) }
    var away by remember { mutableStateOf(false) }
    var homeRequests by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val savedText = state.savedName?.let { stringResource(R.string.map_point_saved, it) }

    LaunchedEffect(savedText) {
        if (savedText != null) {
            snackbar.showSnackbar(savedText)
            viewModel.savedShown()
        }
    }

    // Back first closes the point's card; picking, back leaves straight away.
    BackHandler(enabled = point != null && !pickPlace) { viewModel.dismissPoint() }

    Box(Modifier.fillMaxSize()) {
        RadarMap(
            state = state,
            dark = dark,
            modifier = Modifier.fillMaxSize(),
            pointPin = if (pickPlace) null else point,
            onLongPress = viewModel::inspect,
            onCameraIdle = if (pickPlace) viewModel::inspect else null,
            followLongPress = pickPlace,
            onAway = { away = it },
            homeRequests = homeRequests,
        )

        if (pickPlace) {
            CenterPin(Modifier.align(Alignment.Center))
            PickHeader(
                onBack = onBack,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(12.dp),
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(12.dp),
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.map_back))
                }
                // Your own place has gone off the screen: the way back to it.
                if (away) {
                    FilledTonalIconButton(onClick = { homeRequests++ }) {
                        Icon(painterResource(R.drawable.ic_place), contentDescription = stringResource(R.string.map_home))
                    }
                }
            }
            LayerSwitch(
                layer = state.layer,
                onSelect = viewModel::showLayer,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 16.dp),
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            SnackbarHost(snackbar)
            if (point != null) {
                PointCard(
                    point = point,
                    saved = state.favorites.any { it.isSameSpot(point.place) },
                    picking = pickPlace,
                    onClose = viewModel::dismissPoint,
                    onSave = { naming = true },
                    onUse = { viewModel.useTemporarily(onPlaceChosen) },
                    // On the wind map the point shows its wind, on the same timeline as the map.
                    wind = if (state.layer == MapLayer.WIND) {
                        state.wind?.let { w -> remember(w, point.lat, point.lon) { w.timelineAt(point.lat, point.lon) } }
                    } else {
                        null
                    },
                    windIndex = state.windIndex,
                    onSelectWindHour = viewModel::selectWindHour,
                )
            } else if (!pickPlace && state.layer == MapLayer.WIND) {
                WindControls(
                    state = state,
                    onSelectHour = viewModel::selectWindHour,
                    onRetry = viewModel::loadWind,
                    modifier = Modifier,
                )
            } else if (!pickPlace) {
                Controls(
                    state = state,
                    onSelectTime = viewModel::selectTime,
                    onRetry = viewModel::load,
                    modifier = Modifier,
                )
            }
        }
    }

    if (naming && point != null) {
        SavePointDialog(
            initial = point.name ?: "",
            onConfirm = { name ->
                naming = false
                viewModel.save(name)
            },
            onDismiss = { naming = false },
        )
    }
}

@Composable
internal fun RadarMap(
    state: RadarMapState,
    dark: Boolean,
    modifier: Modifier,
    interactive: Boolean = true,
    /** The held point to mark, if any. */
    pointPin: MapPoint? = null,
    /** A long press on the map, with its latitude and longitude. */
    onLongPress: ((Double, Double) -> Unit)? = null,
    /** The map came to rest; called with the centre's latitude and longitude. */
    onCameraIdle: ((Double, Double) -> Unit)? = null,
    /** Move the map to a long-pressed point (for the centre pin while picking). */
    followLongPress: Boolean = false,
    /** The map came to rest: whether the home screen's place is off the screen. */
    onAway: ((Boolean) -> Unit)? = null,
    /** Goes up each time the map should move back to that place. */
    homeRequests: Int = 0,
) {
    val context = LocalContext.current
    val longPress by rememberUpdatedState(onLongPress)
    val cameraIdle by rememberUpdatedState(onCameraIdle)
    val follow by rememberUpdatedState(followLongPress)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var style by remember { mutableStateOf<Style?>(null) }
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(Bundle()) }
    }
    // Moving wind streaks over the map; only the full map has them.
    val particles = remember { if (interactive) WindParticleView(context) else null }
    val container = remember {
        FrameLayout(context).apply {
            val fill = ViewGroup.LayoutParams.MATCH_PARENT
            addView(mapView, FrameLayout.LayoutParams(fill, fill))
            particles?.let { addView(it, FrameLayout.LayoutParams(fill, fill)) }
        }
    }

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    var fallback by remember { mutableStateOf<MapView.OnDidFailLoadingMapListener?>(null) }

    // No MapLibre logo; on the full map the credits ("i") sit under the layer switch, out of the
    // card's way, as on the web page.
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    LaunchedEffect(mapView, statusTop) {
        mapView.getMapAsync { map ->
            map.uiSettings.isLogoEnabled = false
            if (interactive) {
                map.uiSettings.attributionGravity = Gravity.TOP or Gravity.END
                with(density) {
                    map.uiSettings.setAttributionMargins(0, statusTop + 50.dp.roundToPx(), 12.dp.roundToPx(), 0)
                }
            }
        }
    }

    // Base map and pin layer; redone when the theme changes.
    LaunchedEffect(mapView, dark) {
        mapView.getMapAsync { map ->
            particles?.map = map
            map.uiSettings.isRotateGesturesEnabled = false
            map.uiSettings.isTiltGesturesEnabled = false
            if (!interactive) map.uiSettings.setAllGesturesEnabled(false)
            map.setMinZoomPreference(if (interactive) 4.0 else 5.0)
            map.setMaxZoomPreference(12.0)
            style = null
            val onLoaded = Style.OnStyleLoaded { loaded ->
                BaseMap.useDutchNames(loaded)
                loaded.addSource(GeoJsonSource(POINT_SOURCE))
                loaded.addLayer(
                    CircleLayer(POINT_LAYER, POINT_SOURCE).withProperties(
                        PropertyFactory.circleRadius(9f),
                        PropertyFactory.circleColor("#0B1D3A"),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(3f),
                    ),
                )
                loaded.addSource(GeoJsonSource(PIN_SOURCE))
                loaded.addLayer(
                    CircleLayer(PIN_LAYER, PIN_SOURCE).withProperties(
                        PropertyFactory.circleRadius(7f),
                        PropertyFactory.circleColor("#1F6FEB"),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(2.5f),
                    ),
                )
                style = loaded
            }
            // The worldwide style lives on OpenFreeMap; if it will not load, use the Dutch PDOK map.
            fallback?.let(mapView::removeOnDidFailLoadingMapListener)
            fallback = MapView.OnDidFailLoadingMapListener {
                fallback?.let(mapView::removeOnDidFailLoadingMapListener)
                fallback = null
                if (style == null) map.setStyle(Style.Builder().fromJson(BaseMap.fallbackJson(dark)), onLoaded)
            }.also(mapView::addOnDidFailLoadingMapListener)
            map.setStyle(Style.Builder().fromUri(BaseMap.styleUri(dark)), onLoaded)
        }
    }

    // The full map stays inside MapArea: zoomed out at most until it fills the screen, never past its edges.
    if (interactive) {
        LaunchedEffect(mapView) {
            mapView.getMapAsync { map ->
                val keepInside = { MapLimits.apply(map, mapView) }
                map.addOnCameraMoveListener(keepInside)
                map.addOnCameraIdleListener(keepInside)
                mapView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> keepInside() }
                keepInside()
            }
        }
    }

    // Long press and the map coming to rest, wired once; the callbacks may change.
    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            map.addOnMapLongClickListener { latLng ->
                val callback = longPress ?: return@addOnMapLongClickListener false
                if (follow) {
                    map.animateCamera(CameraUpdateFactory.newLatLng(latLng))
                } else {
                    callback(latLng.latitude, latLng.longitude)
                }
                true
            }
            map.addOnCameraIdleListener {
                val target = map.cameraPosition.target ?: return@addOnCameraIdleListener
                cameraIdle?.invoke(target.latitude, target.longitude)
            }
        }
    }

    // Camera: on the home screen's place once it is known, else the whole country.
    var centred by remember { mutableStateOf(false) }
    val place = state.place
    LaunchedEffect(mapView, place) {
        if (centred) return@LaunchedEffect
        mapView.getMapAsync { map ->
            val zoom = if (place != null) (if (interactive) 8.0 else 7.4) else 6.4
            val position = CameraPosition.Builder()
                .target(if (place != null) LatLng(place.lat, place.lon) else LatLng(52.2, 5.3))
                .zoom(zoom)
                .build()
            // Widen the area's limits for the new zoom first: limits left from the zoomed-out start
            // would pull the place to the middle of the area instead of centring it.
            if (interactive) MapLimits.apply(map, mapView, zoom)
            map.moveCamera(CameraUpdateFactory.newCameraPosition(position))
        }
        if (place != null) centred = true
    }

    // Away from that place, and back to it.
    val currentPlace by rememberUpdatedState(place)
    val reportAway by rememberUpdatedState(onAway)
    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            map.addOnCameraIdleListener {
                val home = currentPlace ?: return@addOnCameraIdleListener
                reportAway?.invoke(!map.projection.visibleRegion.latLngBounds.contains(LatLng(home.lat, home.lon)))
            }
        }
    }
    LaunchedEffect(homeRequests) {
        val home = currentPlace
        if (homeRequests > 0 && home != null) {
            // At once: MapLimits sets the camera's limits on every move, which breaks off an animation.
            mapView.getMapAsync { map -> map.moveCamera(CameraUpdateFactory.newLatLng(LatLng(home.lat, home.lon))) }
        }
    }

    // The pin on that place.
    LaunchedEffect(style, place) {
        val source = style?.getSourceAs<GeoJsonSource>(PIN_SOURCE) ?: return@LaunchedEffect
        if (place != null) source.setGeoJson(Point.fromLngLat(place.lon, place.lat))
    }

    // The held point's marker.
    LaunchedEffect(style, pointPin?.lat, pointPin?.lon) {
        val source = style?.getSourceAs<GeoJsonSource>(POINT_SOURCE) ?: return@LaunchedEffect
        if (pointPin != null) {
            source.setGeoJson(Point.fromLngLat(pointPin.lon, pointPin.lat))
        } else {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        }
    }

    // Radar picture: add the layer once frames are known, then swap the picture per frame.
    val frames = state.frames
    val image = state.images[state.index] ?: state.images.entries.minByOrNull { kotlin.math.abs(it.key - state.index) }?.value
    LaunchedEffect(style, frames?.bounds, image) {
        val s = style ?: return@LaunchedEffect
        if (frames == null || image == null) return@LaunchedEffect
        val source = s.getSourceAs<ImageSource>(RADAR_SOURCE)
        if (source == null) {
            s.addSource(ImageSource(RADAR_SOURCE, quad(frames.bounds), image))
            s.addLayerBelow(
                RasterLayer(RADAR_LAYER, RADAR_SOURCE).withProperties(
                    PropertyFactory.rasterOpacity(0.85f),
                    PropertyFactory.rasterFadeDuration(0f),
                    PropertyFactory.rasterResampling("linear"),
                ),
                // Below the place names (if the style has any), so towns stay readable through rain.
                s.layers.firstOrNull { it is SymbolLayer }?.id ?: PIN_LAYER,
            )
        } else {
            source.setImage(image)
        }
    }

    // Rain or wind: hide the other layer.
    val showWind = state.layer == MapLayer.WIND
    LaunchedEffect(style, showWind, image != null) {
        val s = style ?: return@LaunchedEffect
        s.getLayer(RADAR_LAYER)?.setProperties(PropertyFactory.visibility(if (showWind) Property.NONE else Property.VISIBLE))
        s.getLayer(WIND_LAYER)?.setProperties(PropertyFactory.visibility(if (showWind) Property.VISIBLE else Property.NONE))
    }

    // Wind speed colours under the streaks, for the hour on show.
    val windField: WindField? = state.wind?.frames?.getOrNull(state.windIndex)
    // One picture per hour, made once, so playing the hours stays smooth.
    val windPictures = remember(state.wind) { mutableMapOf<Int, android.graphics.Bitmap>() }
    val windPicture = windField?.let { windPictures.getOrPut(state.windIndex) { WindColors.bitmap(it) } }
    LaunchedEffect(style, windPicture) {
        val s = style ?: return@LaunchedEffect
        val picture = windPicture ?: return@LaunchedEffect
        val field = windField ?: return@LaunchedEffect
        val source = s.getSourceAs<ImageSource>(WIND_SOURCE)
        if (source == null) {
            s.addSource(
                ImageSource(
                    WIND_SOURCE,
                    quad(RadarBounds(field.north, field.south, field.east, field.west)),
                    picture,
                ),
            )
            s.addLayerBelow(
                RasterLayer(WIND_LAYER, WIND_SOURCE).withProperties(
                    PropertyFactory.rasterOpacity(0.7f),
                    PropertyFactory.rasterFadeDuration(0f),
                    PropertyFactory.rasterResampling("linear"),
                    PropertyFactory.visibility(if (state.layer == MapLayer.WIND) Property.VISIBLE else Property.NONE),
                ),
                s.layers.firstOrNull { it is SymbolLayer }?.id ?: PIN_LAYER,
            )
        } else {
            source.setImage(picture)
        }
    }

    // The streaks run only while the wind map is on show.
    LaunchedEffect(particles, windField, showWind) {
        val view = particles ?: return@LaunchedEffect
        view.windField = windField
        view.running = showWind && windField != null
    }

    AndroidView(factory = { container }, modifier = modifier)
}

/** A small pill to switch between rain and wind: two short labels, the chosen one filled. */
@Composable
private fun LayerSwitch(layer: MapLayer, onSelect: (MapLayer) -> Unit, modifier: Modifier) {
    val options = listOf(
        Triple(MapLayer.RAIN, R.string.map_layer_rain, R.drawable.ic_layer_rain),
        Triple(MapLayer.WIND, R.string.map_layer_wind, R.drawable.ic_layer_wind),
    )
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainer.copy(alpha = 0.92f))
            .selectableGroup()
            .padding(2.dp),
    ) {
        options.forEach { (option, label, icon) ->
            val selected = layer == option
            // An icon each, named for TalkBack: rain or wind.
            Box(
                Modifier
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (selected) colors.primary else ComposeColor.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(option) })
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = stringResource(label),
                    tint = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun WindControls(
    state: RadarMapState,
    onSelectHour: (Int?) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = mapCardColors(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            val wind = state.wind
            when {
                wind == null && state.windFailed -> {
                    Message(stringResource(R.string.map_wind_error))
                    OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.map_retry)) }
                }
                wind == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.map_wind_loading), style = MaterialTheme.typography.bodyLarge)
                }
                else -> {
                    // The wind at the home screen's place, from the map's own grid; De Bilt outside it.
                    val place = state.place
                    val hours = remember(wind, place?.lat, place?.lon) {
                        place?.let { wind.timelineAt(it.lat, it.lon) }?.takeIf { it.isNotEmpty() }
                            ?: wind.timelineAt(52.10, 5.18)
                    }
                    WindTimelineCard(
                        hours = hours,
                        selected = state.windIndex,
                        onSelect = onSelectHour,
                        legend = { WindLegend() },
                    )
                }
            }
        }
    }
}

/** The speed colours, labelled in km/h. */
@Composable
internal fun WindLegend() {
    val labels = listOf(0, 25, 50, 75, 100)
    val maxKmh = WindColors.maxSpeed * 3.6f
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp)),
    ) {
        val steps = 48
        val w = size.width / steps
        for (i in 0 until steps) {
            val speed = (i + 0.5f) / steps * WindColors.maxSpeed
            drawRect(
                color = ComposeColor(WindColors.color(speed)),
                topLeft = Offset(i * w, 0f),
                size = Size(w + 1f, size.height),
            )
        }
    }
    Spacer(Modifier.height(2.dp))
    Box(Modifier.fillMaxWidth()) {
        labels.forEach { kmh ->
            val fraction = (kmh / maxKmh).coerceIn(0f, 1f)
            Text(
                if (kmh == labels.last()) stringResource(R.string.map_wind_kmh, kmh) else kmh.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(BiasAlignment(fraction * 2f - 1f, 0f)),
            )
        }
    }
}

private fun quad(b: RadarBounds) = LatLngQuad(
    LatLng(b.north, b.west),
    LatLng(b.north, b.east),
    LatLng(b.south, b.east),
    LatLng(b.south, b.west),
)

@Composable
private fun Controls(
    state: RadarMapState,
    onSelectTime: (Instant?) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = mapCardColors(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            val frames = state.frames
            when {
                state.unavailable -> Message(stringResource(R.string.map_unavailable))
                state.failed -> {
                    Message(stringResource(R.string.map_error))
                    OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.map_retry)) }
                }
                frames == null || !state.isReady -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.map_loading), style = MaterialTheme.typography.bodyLarge)
                }
                else -> {
                    val frame = frames.frames[state.index]
                    state.forecast?.let { cached ->
                        SyncedGraph(cached.forecast, frame, onSelectTime)
                    }
                }
            }
        }
    }
}

/** The home screen's 2-hour graph, its marker following the map frame. Sliding it moves the map. */
@Composable
private fun SyncedGraph(forecast: RainForecast, frame: RadarFrame, onSelectTime: (Instant?) -> Unit) {
    val upcoming = forecast.remainingAt(Instant.now()) ?: return
    val stepSeconds = upcoming.step.inWholeSeconds.coerceAtLeast(1)
    val offset = Duration.between(upcoming.issuedAt.toJavaInstant(), frame.time).seconds
    val index = ((offset + stepSeconds / 2).floorDiv(stepSeconds)).toInt().takeIf { offset >= 0 && it in upcoming.intensities.indices }
    Spacer(Modifier.height(8.dp))
    RainGraph(
        forecast = upcoming,
        zone = ZoneId.systemDefault(),
        summary = stringResource(R.string.map_graph_description),
        graphHeight = 96.dp,
        showLegendMark = true,
        // Before now the graph has nothing to mark, so the time stands there alone.
        idle = "${clock.format(frame.time.atZone(ZoneId.systemDefault()))} · " +
            MapLabel.dutch(frame.time.toKotlinInstant(), frame.observed, Clock.System.now()),
        selectedIndex = index,
        onSelect = { i -> onSelectTime(i?.let { upcoming.timeOf(it).toJavaInstant() }) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Message(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 4.dp))
}
