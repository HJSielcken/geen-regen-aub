package org.theharmen.geenregenaub.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.theharmen.geenregenaub.data.CachedForecast
import org.theharmen.geenregenaub.data.FailureReason
import org.theharmen.geenregenaub.data.LocationSettings
import org.theharmen.geenregenaub.data.Place
import org.theharmen.geenregenaub.data.isNear
import org.theharmen.geenregenaub.data.isSameSpot
import org.theharmen.geenregenaub.data.weather.CachedWeather
import org.theharmen.geenregenaub.domain.ForecastSource
import org.theharmen.geenregenaub.domain.Intensity
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.domain.RainAnswer
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.of
import org.theharmen.geenregenaub.ui.theme.GeenRegenColors
import org.theharmen.geenregenaub.ui.theme.GeenRegenTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.toJavaInstant

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/** The home screen: where am I, will it rain, the two-hour graph, and below that whatever the app adds. */
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onOpenSettings: (() -> Unit)? = null,
    onOpenMap: (() -> Unit)? = null,
    /** Opens the radar map to pick a place; shown as "Kies op de kaart" in the place sheet. */
    onPickOnMap: (() -> Unit)? = null,
    viewModel: HomeViewModel = viewModel(),
    /** Also run on pull to refresh, for whatever [bottomContent] shows. */
    onRefreshMore: () -> Unit = {},
    /** Extra cards at the bottom of the screen, e.g. the weather forecast summary. */
    bottomContent: @Composable () -> Unit = {},
    radarContent: @Composable (selectedTime: Instant?) -> Unit = {},
    /** The weather forecast [bottomContent] shows, for the advice and the 12-hour outlook. */
    weather: CachedWeather? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        viewModel.refresh()
    }
    var showPlaces by remember { mutableStateOf(false) }

    // Refresh on open and every 5 minutes while the screen is visible.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }

    HomeContent(
        state = state,
        hasPermission = hasPermission,
        onRefresh = {
            viewModel.refresh()
            onRefreshMore()
        },
        onRequestPermission = { permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
        onChoosePlace = { showPlaces = true },
        onOpenSettings = onOpenSettings,
        onOpenMap = onOpenMap,
        onUseCurrentLocation = {
            viewModel.showCurrentLocation()
            if (!hasPermission) permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        },
        onChooseFavorite = viewModel::show,
        onReturnToDefault = viewModel::returnToDefault,
        modifier = modifier,
        bottomContent = bottomContent,
        radarContent = radarContent,
        weather = weather,
        rideContent = { forecast -> RideCard(forecast, state.now, state.favorites) },
    )

    if (showPlaces) {
        PlaceSheet(
            settings = state.settings,
            temporary = state.temporaryPlace,
            favorites = state.favorites,
            query = query,
            results = results,
            onQueryChange = viewModel::onQueryChange,
            onSearch = { viewModel.showFirstResult { showPlaces = false } },
            onUseCurrentLocation = {
                showPlaces = false
                viewModel.showCurrentLocation()
                if (!hasPermission) permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            },
            onChoose = { place ->
                showPlaces = false
                viewModel.show(place)
            },
            onSetDefault = { place ->
                viewModel.setDefault(place)
                if (place == null && !hasPermission) permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            },
            onSaveAsDefault = viewModel::saveAsDefault,
            onSaveFavorite = { place, name, show ->
                if (show) showPlaces = false
                viewModel.saveFavorite(place, name, show)
            },
            onRemoveFavorite = viewModel::removeFavorite,
            onPickOnMap = onPickOnMap?.let { pick ->
                {
                    showPlaces = false
                    pick()
                }
            },
            onDismiss = { showPlaces = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    state: HomeUiState,
    hasPermission: Boolean,
    onRefresh: () -> Unit,
    onRequestPermission: () -> Unit,
    onChoosePlace: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    onOpenMap: (() -> Unit)? = null,
    onUseCurrentLocation: () -> Unit = {},
    onChooseFavorite: (Place) -> Unit = {},
    onReturnToDefault: () -> Unit = {},
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    bottomContent: @Composable () -> Unit = {},
    radarContent: @Composable (selectedTime: Instant?) -> Unit = {},
    weather: CachedWeather? = null,
    rideContent: @Composable (forecast: CachedForecast) -> Unit = {},
) {
    Scaffold(modifier = modifier) { padding ->
        PullToRefreshBox(
            isRefreshing = state.showRefreshIndicator,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Header(state, onChoosePlace, onOpenSettings, onOpenMap)
                state.temporaryPlace?.let { place ->
                    TemporaryPlaceBar(place, state.settings, zone, onReturnToDefault)
                }
                if (state.favorites.isNotEmpty()) {
                    FavoriteChips(state, onUseCurrentLocation, onChooseFavorite)
                }

                val needsPlace = state.settings.useCurrentLocation && !hasPermission && state.settings.chosenPlace == null
                if (needsPlace && state.forecast == null) {
                    PermissionCard(onRequestPermission, onChoosePlace)
                }

                val forecast = state.forecast
                // The moment picked on the rain graph; the radar card below shows the same moment.
                var selectedTime by remember { mutableStateOf<Instant?>(null) }
                // Asked for a place just above or below: no need to say there is none as well.
                val failure = state.failure?.takeUnless { needsPlace && it == FailureReason.NO_LOCATION }
                if (forecast != null) {
                    // On top: what follows is from before it went wrong.
                    failure?.let { ErrorCard(it, onRefresh, onChoosePlace) }
                    // Right after a change of place the weather can still be the old place's.
                    val here = weather?.takeIf { it.place.isNear(forecast.place) }
                    ForecastSection(forecast, here, state.now, zone, selectedTime) { selectedTime = it }
                    rideContent(forecast)
                } else if (!needsPlace && (state.isRefreshing || !state.hasLoaded)) {
                    Loading()
                }

                if (forecast == null) failure?.let { ErrorCard(it, onRefresh, onChoosePlace) }

                radarContent(selectedTime)

                if (forecast != null && needsPlace) {
                    PermissionCard(onRequestPermission, onChoosePlace)
                }

                bottomContent()

                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun Header(
    state: HomeUiState,
    onChoosePlace: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    onOpenMap: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.home_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val place = state.forecast?.place
        val temporary = state.temporaryPlace
        val following = state.settings.useCurrentLocation && temporary == null
        val label = when {
            temporary?.isCurrentLocation == true -> place?.takeIf { it.isCurrentLocation }?.shortName()
                ?: stringResource(R.string.places_here)
            temporary != null -> temporary.shortName()
            !following -> state.settings.chosenPlace?.shortName() ?: stringResource(R.string.home_choose_place)
            place != null -> place.shortName()
            else -> stringResource(R.string.places_here)
        }
        AssistChip(
            onClick = onChoosePlace,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.widthIn(max = 180.dp),
            leadingIcon = {
                Icon(
                    painterResource(
                        if (following || temporary?.isCurrentLocation == true) R.drawable.ic_my_location else R.drawable.ic_place,
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null, modifier = Modifier.size(18.dp))
            },
            // A temporary place stands out, so it is clear this is not the usual place.
            colors = if (temporary != null) {
                AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    labelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    leadingIconContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    trailingIconContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            } else {
                AssistChipDefaults.assistChipColors()
            },
            border = if (temporary != null) null else AssistChipDefaults.assistChipBorder(enabled = true),
        )
        if (onOpenMap != null) {
            IconButton(onClick = onOpenMap) {
                Icon(painterResource(R.drawable.ic_map), contentDescription = stringResource(R.string.home_map))
            }
        }
        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.home_settings))
            }
        }
    }
}

/** Quick switch between "Hier" and the saved places, one tap each. */
@Composable
private fun FavoriteChips(state: HomeUiState, onUseCurrentLocation: () -> Unit, onChoose: (Place) -> Unit) {
    val temporary = state.temporaryPlace
    val showingHere = if (temporary != null) temporary.isCurrentLocation else state.settings.useCurrentLocation
    val chosen = if (temporary != null) {
        temporary.takeIf { !it.isCurrentLocation }
    } else {
        state.settings.chosenPlace?.takeIf { !state.settings.useCurrentLocation }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        FilterChip(
            selected = showingHere,
            onClick = onUseCurrentLocation,
            label = { Text(stringResource(R.string.places_here)) },
            leadingIcon = {
                Icon(painterResource(R.drawable.ic_my_location), contentDescription = null, modifier = Modifier.size(18.dp))
            },
        )
        state.favorites.forEach { place ->
            FilterChip(
                selected = chosen?.isSameSpot(place) == true,
                onClick = { onChoose(place) },
                label = { Text(place.shortName(), maxLines = 1) },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_star), contentDescription = null, modifier = Modifier.size(18.dp))
                },
            )
        }
    }
}

/**
 * Says that a place picked on the map is showing for now, until when, and how to go back to the
 * usual place (the phone's location, or the chosen place).
 */
@Composable
private fun TemporaryPlaceBar(place: Place, settings: LocationSettings, zone: ZoneId, onReturnToDefault: () -> Unit) {
    val defaultName = if (settings.useCurrentLocation) {
        stringResource(R.string.places_here)
    } else {
        settings.chosenPlace?.shortName() ?: stringResource(R.string.places_here)
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Icon(painterResource(R.drawable.ic_map), contentDescription = null, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(
                        R.string.home_temporary_title,
                        if (place.isCurrentLocation) stringResource(R.string.places_here) else place.shortName(),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                settings.temporaryUntil?.let { until ->
                    Text(
                        stringResource(R.string.home_temporary_until, clock.format(until.atZone(zone))),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Button(
                onClick = onReturnToDefault,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Text(stringResource(R.string.home_temporary_back, defaultName), maxLines = 1)
            }
        }
    }
}

/** "Utrecht, Utrecht, Utrecht" → "Utrecht"; keeps "3511AA Utrecht" whole. */
internal fun Place.shortName(): String = name.substringBefore(',').trim()

@Composable
private fun ForecastSection(
    cached: CachedForecast,
    weather: CachedWeather?,
    now: Instant,
    zone: ZoneId,
    selectedTime: Instant?,
    onSelectTime: (Instant?) -> Unit,
) {
    val answer = RainAnswer.of(cached.forecast, now, weather?.forecast, weather?.fetchedAt, zone)
    val remaining = answer.remaining
    val selectedIndex = selectedTime?.let { t ->
        remaining?.intensities?.indices?.firstOrNull { remaining.timeOf(it).toJavaInstant() == t }
    }

    val legendOpen = remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        VerdictBlock(
            headline = answer.headline,
            detail = answer.detail,
            color = if (answer.isRain) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        answer.advice?.let { advice ->
            val step = advice.step
            AdviceBlock(
                advice = advice,
                selected = step != null && step == selectedIndex,
                onToggle = if (step == null || remaining == null) {
                    null
                } else {
                    {
                        // The graph shows the gap, so the legend makes way.
                        legendOpen.value = false
                        onSelectTime(if (step == selectedIndex) null else remaining.timeOf(step).toJavaInstant())
                    }
                },
                roomy = answer.isAllDry,
            )
        }
    }

    if (cached.isDemo) Notice(stringResource(R.string.home_demo))
    if (cached.stale) Notice(stringResource(R.string.home_stale))
    if (remaining == null) return

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GraphTitle(
                    text = stringResource(if (answer.outlook != null) R.string.home_outlook_title else R.string.home_graph_title),
                    style = MaterialTheme.typography.titleSmall,
                    onInfo = { legendOpen.value = !legendOpen.value },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = updatedText(cached, now, zone),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            // Both graphs are equally high, so the page stays put when the weather comes in.
            Crossfade(answer.outlook != null, animationSpec = tween(FADE_MS), label = "graph") { showOutlook ->
                val outlook = answer.outlook
                if (showOutlook && outlook != null) {
                    OutlookGraph(
                        hours = outlook,
                        dryHours = answer.dryHours,
                        zone = zone,
                        summary = answer.advice?.spoken.orEmpty(),
                        legendOpen = legendOpen,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    RainGraph(
                        forecast = remaining,
                        zone = zone,
                        summary = graphSummary(remaining, answer.headline, answer.detail),
                        modifier = Modifier.fillMaxWidth(),
                        selectedIndex = selectedIndex,
                        onSelect = { i -> onSelectTime(i?.let { remaining.timeOf(it).toJavaInstant() }) },
                        legendOpen = legendOpen,
                        gaps = answer.advice?.gaps.orEmpty(),
                    )
                }
            }
        }
    }
}

@Composable
private fun VerdictBlock(headline: String, detail: String, color: Color) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = detail,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun updatedText(cached: CachedForecast, now: Instant, zone: ZoneId): String {
    val age = Duration.between(cached.fetchedAt, now).toMinutes()
    return if (age >= 30) {
        stringResource(R.string.home_updated_ago, age.toInt())
    } else {
        stringResource(R.string.home_updated, clock.format(cached.fetchedAt.atZone(zone)))
    }
}

private fun graphSummary(forecast: RainForecast, headline: String, detail: String): String {
    val max = forecast.intensities.maxOrNull() ?: 0.0
    return if (max < Intensity.LIGHT.minMmPerHour) {
        "$headline. $detail."
    } else {
        val others = forecast.typesFalling() - PrecipType.RAIN
        val kinds = if (others.isEmpty()) "" else " Met ${others.joinToString(" en ") { it.dutch }}."
        "$headline. $detail. Hoogste intensiteit ${mmPerHour(max)}.$kinds"
    }
}

@Composable
private fun Notice(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

/** As high as the answer that comes (verdict, advice and graph), so nothing jumps. */
@Composable
private fun Loading() {
    Spacer(Modifier.height(160.dp))
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(270.dp),
        ) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.home_loading), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun PermissionCard(onRequestPermission: () -> Unit, onChoosePlace: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.home_permission_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.home_permission_body), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onRequestPermission) { Text(stringResource(R.string.home_permission_allow)) }
                OutlinedButton(onClick = onChoosePlace) { Text(stringResource(R.string.home_choose_place)) }
            }
        }
    }
}

@Composable
private fun ErrorCard(reason: FailureReason, onRetry: () -> Unit, onChoosePlace: () -> Unit) {
    val text = when (reason) {
        FailureReason.NO_LOCATION -> R.string.error_no_location
        FailureReason.OUTSIDE_NL -> R.string.error_outside_nl
        FailureReason.UNAUTHORIZED -> R.string.error_unauthorized
        FailureReason.RELAY_UNAVAILABLE -> R.string.error_relay
        FailureReason.NETWORK -> R.string.error_network
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            when (reason) {
                FailureReason.NO_LOCATION, FailureReason.OUTSIDE_NL ->
                    OutlinedButton(onClick = onChoosePlace) { Text(stringResource(R.string.home_choose_place)) }
                FailureReason.UNAUTHORIZED -> Unit
                else -> OutlinedButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomePreview() {
    val issued = Instant.parse("2026-11-02T13:00:00Z")
    val values = List(7) { 0.0 } + listOf(0.3, 1.2, 3.4, 6.0, 2.1, 0.8, 0.2) + List(11) { 0.0 }
    val state = HomeUiState(
        now = issued.plusSeconds(120),
        forecast = CachedForecast(
            forecast = RainForecast(issued, Duration.ofMinutes(5), values, ForecastSource.KNMI),
            place = Place("Utrecht", 52.09, 5.12, isCurrentLocation = true),
            fetchedAt = issued.plusSeconds(60),
            stale = false,
            attribution = ForecastSource.KNMI.attribution,
        ),
        settings = LocationSettings(),
        hasLoaded = true,
    )
    GeenRegenTheme(dynamicColor = false) {
        HomeContent(state, hasPermission = true, onRefresh = {}, onRequestPermission = {}, onChoosePlace = {}, zone = ZoneId.of("Europe/Amsterdam"))
    }
}
