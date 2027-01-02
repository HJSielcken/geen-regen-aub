package org.theharmen.geenregenaub.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.theharmen.geenregenaub.data.CachedForecast
import org.theharmen.geenregenaub.data.Place
import org.theharmen.geenregenaub.data.isSameSpot
import org.theharmen.geenregenaub.domain.PlaceName
import org.theharmen.geenregenaub.domain.RainScale
import org.theharmen.geenregenaub.domain.RideAnswer
import org.theharmen.geenregenaub.domain.RideDeparture
import org.theharmen.geenregenaub.domain.TravelMode
import org.theharmen.geenregenaub.domain.atZone
import org.theharmen.geenregenaub.ui.theme.PrecipPalette
import org.theharmen.geenregenaub.ui.theme.dryColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.toKotlinInstant

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Het droge ritje: where to, by bike or on foot, and when to leave to stay dry. It starts at the
 * place on screen ([forecast]). The web page has the same (RideCard.tsx).
 */
@Composable
internal fun RideCard(forecast: CachedForecast, now: Instant, favorites: List<Place>, viewModel: RideViewModel = viewModel()) {
    LaunchedEffect(forecast.place, forecast.forecast.source) { viewModel.startAt(forecast) }
    val choice by viewModel.choice.collectAsStateWithLifecycle()
    val rain by viewModel.rain.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(false) }
    val to = choice?.to

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        val current = rain
        when {
            searching -> Destination(
                viewModel = viewModel,
                favorites = favorites.filterNot { it.isSameSpot(forecast.place) },
                chosen = to,
                onCancel = {
                    viewModel.onQueryChange("")
                    searching = false
                },
                onChosen = { place ->
                    searching = false
                    open = place
                },
            )
            to == null || current == null -> Unused(enabled = choice != null && to == null) { searching = true }
            else -> Answer(
                rain = current,
                now = now,
                open = open,
                onOpen = { open = !open },
                onMode = viewModel::rideBy,
                onBack = viewModel::turnAround,
                onChange = { searching = true },
                onRetry = viewModel::retry,
            )
        }
    }
}

@Composable
private fun ModeIcon(mode: TravelMode, isDry: Boolean) {
    val dry = dryColors()
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (isDry) dry.container else MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Icon(
            painterResource(if (mode == TravelMode.BIKE) R.drawable.ic_ride_bike else R.drawable.ic_ride_walk),
            contentDescription = null,
            tint = if (isDry) dry.onContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun Unused(enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        ModeIcon(TravelMode.BIKE, isDry = false)
        Column {
            Text(stringResource(R.string.ride_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.ride_question),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Searching a destination, in place of the card's row: the saved places first, then what is found. */
@Composable
private fun Destination(
    viewModel: RideViewModel,
    favorites: List<Place>,
    chosen: Place?,
    onCancel: () -> Unit,
    /** True with a destination, false when it was cleared. */
    onChosen: (Boolean) -> Unit,
) {
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val onScreen = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        // Up to the top of the screen, or the keyboard covers what is found. A rectangle higher than
        // the screen is lined up by its top; the frames let the field's own, smaller scroll go first.
        repeat(2) { withFrameNanos { } }
        onScreen.bringIntoView(Rect(0f, 0f, 1f, 10_000f))
    }
    fun choose(place: Place?) {
        viewModel.rideTo(place)
        onChosen(place != null)
    }
    Column(
        Modifier
            .bringIntoViewRequester(onScreen)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextField(
                value = query,
                onValueChange = viewModel::onQueryChange,
                placeholder = { Text(stringResource(R.string.ride_where), maxLines = 1) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.rideToFirstResult { onChosen(true) } }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus),
            )
            IconButton(onClick = onCancel) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.cancel))
            }
        }
        val found = results
        when {
            query.isBlank() -> favorites.take(MAX_RESULTS).forEach { place -> DestinationRow(place.shortName()) { choose(place) } }
            found is SearchResults.Found && found.places.isEmpty() -> Note(stringResource(R.string.places_none))
            found is SearchResults.Found -> found.places.take(MAX_RESULTS).forEach { place ->
                DestinationRow(PlaceName.tidy(place.name)) { choose(place) }
            }
            found is SearchResults.Failed -> Note(stringResource(R.string.places_failed))
        }
        if (chosen != null) {
            DestinationRow(stringResource(R.string.ride_clear), MaterialTheme.colorScheme.primary) { choose(null) }
        }
    }
}

@Composable
private fun DestinationRow(text: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Answer(
    rain: TripRain,
    now: Instant,
    open: Boolean,
    onOpen: () -> Unit,
    onMode: (TravelMode) -> Unit,
    onBack: () -> Unit,
    onChange: () -> Unit,
    onRetry: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val trip = rain.trip
    val answer = remember(rain, now, zone) {
        rain.forecasts?.let { RideAnswer.of(trip.plan, it, now.toKotlinInstant()) { at -> clock.format(at.atZone(zone)) } }
    }
    val text = trip.plan.problem ?: answer?.text ?: rain.failure ?: RideAnswer.LOADING
    val label = stringResource(if (trip.back) R.string.ride_from else R.string.ride_to, trip.other.shortName())
    val openLabel = stringResource(if (open) R.string.ride_details_close else R.string.ride_details_open)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        ModeIcon(trip.mode, isDry = answer?.isDry == true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                listOfNotNull(label, trip.plan.summary).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
            Text(
                text,
                style = MaterialTheme.typography.titleMedium.copy(lineHeight = 22.sp, lineBreak = LineBreak.Heading),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Icon(painterResource(R.drawable.ic_expand), contentDescription = null, tint = muted, modifier = Modifier.rotate(turn))
    }

    AnimatedVisibility(visible = open) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            answer?.note?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.padding(bottom = 8.dp))
            }
            when {
                trip.plan.problem != null -> Unit
                answer != null && answer.departures.isNotEmpty() -> Departures(answer.departures, answer.advised, text, zone)
                rain.failure == RideAnswer.FAILED -> TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                // As high as the chart that comes.
                rain.failure == null && answer == null -> Spacer(Modifier.height(116.dp))
            }
            // With large text the links drop under the switch.
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                ModeSwitch(trip.mode, onMode)
                Row {
                    TextButton(onClick = onBack) { Text(stringResource(if (trip.back) R.string.ride_there else R.string.ride_back)) }
                    TextButton(onClick = onChange) { Text(stringResource(R.string.ride_change)) }
                }
            }
            Text(stringResource(R.string.ride_straight), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

/** Fietsen or Lopen, as a small pill like the map's layer switch. */
@Composable
private fun ModeSwitch(mode: TravelMode, onMode: (TravelMode) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(2.dp)
            .selectableGroup(),
    ) {
        for (m in TravelMode.entries) {
            val on = m == mode
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onMode(m) }
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    stringResource(if (m == TravelMode.BIKE) R.string.ride_bike else R.string.ride_walk),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A bar per departure: how hard it rains on you under way, and a green line where you stay dry. */
@Composable
private fun Departures(departures: List<RideDeparture>, advised: Int?, summary: String, zone: ZoneId) {
    var picked by remember(departures.size, advised) { mutableStateOf<Int?>(null) }
    val selected = picked ?: advised
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val dry = dryColors()
    Text(
        text = selected?.let(departures::getOrNull)?.readout ?: " ",
        style = MaterialTheme.typography.labelLarge,
        color = primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(4.dp))
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .semantics { contentDescription = summary }
            .pointerInput(departures.size) {
                detectTapGestures { picked = departureAt(it.x, size.width, departures.size) }
            }
            .pointerInput(departures.size) {
                detectHorizontalDragGestures(
                    onDragStart = { picked = departureAt(it.x, size.width, departures.size) },
                ) { change, _ ->
                    change.consume()
                    picked = departureAt(change.position.x, size.width, departures.size)
                }
            },
    ) {
        val slot = size.width / departures.size
        val barWidth = minOf(20.dp.toPx(), slot - 3.dp.toPx())
        selected?.let { i ->
            drawRoundRect(
                primary.copy(alpha = 0.14f),
                topLeft = Offset(i * slot, 0f),
                size = Size(slot, size.height),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
        drawLine(outline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        departures.forEachIndexed { i, departure ->
            if (departure.isDry) {
                drawDryLine(i * slot..(i + 1) * slot, dry)
                return@forEachIndexed
            }
            val height = maxOf(4.dp.toPx(), RainScale.fraction(departure.mmPerHour) * size.height)
            val left = i * slot + (slot - barWidth) / 2
            val radius = CornerRadius(3.dp.toPx())
            val rect = Rect(left, size.height - height, left + barWidth, size.height)
            val bar = Path().apply { addRoundRect(RoundRect(rect, topLeft = radius, topRight = radius)) }
            drawPath(bar, paletteOf(departure.type)[PrecipPalette.classOf(departure.mmPerHour).coerceAtLeast(0)])
            drawPath(bar, primary, alpha = 0.6f, style = Stroke(1.dp.toPx()))
        }
    }
    Spacer(Modifier.height(6.dp))
    AxisLabels(
        departures.indices.filter { it % 6 == 0 }.map { i ->
            if (i == 0) 0f to "Nu" else (i + 0.5f) / departures.size to clock.format(departures[i].at.atZone(zone))
        },
    )
}

private fun departureAt(x: Float, width: Int, count: Int): Int = (x / width * count).toInt().coerceIn(0, count - 1)

private const val MAX_RESULTS = 5
