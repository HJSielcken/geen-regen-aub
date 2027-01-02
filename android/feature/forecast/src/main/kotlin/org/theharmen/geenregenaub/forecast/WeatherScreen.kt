package org.theharmen.geenregenaub.forecast

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.theharmen.geenregenaub.data.FailureReason
import org.theharmen.geenregenaub.data.weather.CachedWeather
import org.theharmen.geenregenaub.domain.DayWeather
import org.theharmen.geenregenaub.domain.HourWeather
import org.theharmen.geenregenaub.domain.TemperatureScale
import org.theharmen.geenregenaub.domain.WeatherForecast
import org.theharmen.geenregenaub.domain.formatTemperature
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The weather forecast as sections for the home screen, under the rain graph: now, the next 24
 * hours and the coming days (each day expandable to its hours), then air quality, sun, moon and
 * wind. Shows nothing while the first forecast is still loading.
 */
@Composable
fun WeatherSections(modifier: Modifier = Modifier, viewModel: WeatherViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }
    WeatherContent(state, onRefresh = viewModel::refresh, modifier = modifier)
}

@Composable
internal fun WeatherContent(
    state: WeatherUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val weather = state.weather
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (weather != null) {
            val today = state.now.atZone(zone).toLocalDate()
            CurrentBlock(weather.forecast, state.now, today, zone)
            HoursCard(weather.forecast.hoursFrom(state.now, 24), zone)
            DaysCard(weather.forecast, state.now, today, zone)
            weather.airQuality?.let { air -> AirQualityCard(air, state.now, zone) }
            SunCard(weather.forecast, state.now, today, zone)
            MoonCard(state.now, today, zone)
            weather.forecast.current?.let { current -> WindCard(current) }
        }
        // The rain side has its own location errors; only say something when the weather alone failed.
        state.failure?.takeIf { it != FailureReason.NO_LOCATION }?.let { ErrorCard(onRefresh) }
        // The sources and licences are in the settings, under Over en bronnen.
        if (weather != null) Footer(weather, zone)
    }
}

@Composable
private fun CurrentBlock(forecast: WeatherForecast, now: Instant, today: LocalDate, zone: ZoneId) {
    val current = forecast.current
    val nextHour = forecast.hoursFrom(now, 1).firstOrNull()
    val day = forecast.day(today)
    val temperature = current?.temperature ?: nextHour?.temperature ?: return
    val condition = current?.condition ?: nextHour!!.condition
    val isDay = current?.isDay ?: nextHour!!.isDay

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(condition.icon(isDay)),
                contentDescription = null,
                modifier = Modifier.size(112.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = formatTemperature(temperature),
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Light,
                )
                Text(
                    text = condition.dutch(isDay),
                    style = MaterialTheme.typography.titleMedium,
                )
                val detail = buildList {
                    current?.feelsLike?.let { add(stringResource(R.string.weather_feels_like, formatTemperature(it))) }
                    day?.let {
                        add(stringResource(R.string.weather_max_min, formatTemperature(it.temperatureMax), formatTemperature(it.temperatureMin)))
                    }
                }
                if (detail.isNotEmpty()) {
                    Text(
                        text = detail.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Humidity and UV sit quietly under the details instead of in a card of their own.
                // Wind and the sun have their own sections further down, so they are not repeated here.
                val facts = buildList {
                    current?.humidityPercent?.let { add(Fact(R.drawable.ic_fact_humidity, stringResource(R.string.weather_humidity), WeatherFormat.percent(it), stringResource(R.string.weather_humidity_short))) }
                    day?.uvIndexMax?.let { add(Fact(R.drawable.ic_fact_uv, stringResource(R.string.weather_uv), String.format(java.util.Locale.ROOT, "%.0f", it), "UV")) }
                }
                if (facts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        facts.forEach { fact -> FactItem(fact, muted = true) }
                    }
                }
            }
        }
    }
}

/** A value behind its icon with a [word] for it; TalkBack reads the full [label]. */
private data class Fact(@DrawableRes val icon: Int, val label: String, val value: String, val word: String = label)

@Composable
private fun FactItem(fact: Fact, modifier: Modifier = Modifier, muted: Boolean = false) {
    Row(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "${fact.label}: ${fact.value}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(fact.icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(if (muted) 16.dp else 18.dp),
        )
        Spacer(Modifier.width(if (muted) 4.dp else 8.dp))
        val variant = MaterialTheme.colorScheme.onSurfaceVariant
        // In a row the word stands before its value, in a day's details over it.
        if (muted) {
            Text("${fact.word} ${fact.value}", style = MaterialTheme.typography.bodyMedium, color = variant, maxLines = 1)
        } else {
            Column {
                Text(fact.word, style = MaterialTheme.typography.labelSmall, color = variant, maxLines = 1)
                Text(fact.value, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun HoursCard(hours: List<HourWeather>, zone: ZoneId) {
    if (hours.isEmpty()) return
    SectionCard(stringResource(R.string.weather_hours_title)) {
        HourStrip(hours, zone, firstIsNow = true)
    }
}

/** A sideways-scrolling row of hours: time, icon, temperature, chance of rain and wind. */
@Composable
private fun HourStrip(hours: List<HourWeather>, zone: ZoneId, firstIsNow: Boolean, openAt: Int = 0) {
    val nowLabel = stringResource(R.string.weather_now)
    LazyRow(
        state = rememberLazyListState(initialFirstVisibleItemIndex = openAt),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(hours, key = { it.time.epochSecond }) { hour ->
            val label = if (firstIsNow && hour == hours.first()) nowLabel else WeatherFormat.hour(hour.time, zone)
            HourCell(hour, label)
        }
    }
}

@Composable
private fun HourCell(hour: HourWeather, label: String) {
    val description = buildString {
        append("$label: ${formatTemperature(hour.temperature)}, ${hour.condition.dutch(hour.isDay)}")
        hour.precipitationProbability?.takeIf { it > 0 }?.let { append(", $it% kans op neerslag") }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .width(56.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Image(painterResource(hour.condition.icon(hour.isDay)), contentDescription = null, modifier = Modifier.size(40.dp))
        Text(formatTemperature(hour.temperature), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        RainChance(hour.precipitationProbability)
        Text(
            text = WeatherFormat.wind(hour.windSpeedKmh, hour.windDirectionDegrees) ?: "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "40%" in rain blue, or an empty line of the same height when rain is unlikely. */
@Composable
private fun RainChance(probability: Int?) {
    val shown = probability?.takeIf { it >= 10 }
    Text(
        text = shown?.let(WeatherFormat::percent) ?: " ",
        style = MaterialTheme.typography.labelSmall,
        color = rainColor(),
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun rainColor(): Color = MaterialTheme.colorScheme.primary

@Composable
private fun DaysCard(forecast: WeatherForecast, now: Instant, today: LocalDate, zone: ZoneId) {
    val days = forecast.daysFrom(today)
    if (days.isEmpty()) return
    val low = days.minOf { it.temperatureMin }
    val high = days.maxOf { it.temperatureMax }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var tapped by remember { mutableStateOf(false) }
    val todayLabel = stringResource(R.string.weather_today)
    val tomorrowLabel = stringResource(R.string.weather_tomorrow)

    SectionCard(stringResource(R.string.weather_days_title)) {
        days.forEachIndexed { index, day ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val label = WeatherFormat.day(day.date, today, todayLabel, tomorrowLabel)
            val isExpanded = expanded == day.date.toString()
            // Opening a day shuts the one above it: then bring the tapped row back in sight.
            val row = remember(day.date) { BringIntoViewRequester() }
            val animation = remember(day.date) { MutableTransitionState(isExpanded) }
            animation.targetState = isExpanded
            LaunchedEffect(animation.isIdle) { if (animation.isIdle && isExpanded && tapped) row.bringIntoView() }
            DayRow(
                modifier = Modifier.bringIntoViewRequester(row),
                day = day,
                label = label,
                low = low,
                high = high,
                onClick = {
                    tapped = true
                    expanded = if (isExpanded) null else day.date.toString()
                },
            )
            AnimatedVisibility(visibleState = animation) {
                DayDetail(day, forecast.hoursOn(day.date, zone), if (day.date == today) now.atZone(zone).hour else MORNING_HOUR, zone)
            }
        }
    }
}

@Composable
private fun DayRow(day: DayWeather, label: String, low: Double, high: Double, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val expandLabel = stringResource(R.string.weather_expand_day, label)
    val density = LocalDensity.current
    // The figures' columns grow with the text; when that leaves the day's name short, the bar goes.
    val textScale = with(density) { 1.sp.toDp().value }.coerceAtLeast(1f)
    val showBar = textScale < 1.25f && with(density) { LocalWindowInfo.current.containerSize.width.toDp() } >= 350.dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = expandLabel, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        Image(
            painter = painterResource(day.condition.icon()),
            contentDescription = day.condition.dutch(),
            modifier = Modifier.size(36.dp),
        )
        Box(Modifier.width(44.dp * textScale), contentAlignment = Alignment.Center) {
            RainChance(day.precipitationProbability)
        }
        Text(
            text = formatTemperature(day.temperatureMin),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(36.dp * textScale),
        )
        if (showBar) {
            TemperatureBar(day.temperatureMin, day.temperatureMax, low, high, Modifier.width(72.dp).padding(horizontal = 8.dp))
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = formatTemperature(day.temperatureMax),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(36.dp * textScale),
        )
    }
}

/** The day's min–max span on a track that covers the whole week's range, cool to warm. */
@Composable
private fun TemperatureBar(min: Double, max: Double, low: Double, high: Double, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.height(6.dp)) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(color = track, cornerRadius = radius)
        val span = (high - low).takeIf { it > 0 } ?: 1.0
        val start = ((min - low) / span).toFloat().coerceIn(0f, 1f) * size.width
        val end = ((max - low) / span).toFloat().coerceIn(0f, 1f) * size.width
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(temperatureColor(min), temperatureColor(max)), startX = start, endX = end),
            topLeft = Offset(start, 0f),
            size = Size((end - start).coerceAtLeast(size.height), size.height),
            cornerRadius = radius,
        )
    }
}

/** Blue below freezing, through green and yellow, to orange-red at 30 °C. Also used by the widgets. */
fun temperatureColor(celsius: Double): Color = Color(0xFF000000.toInt() or TemperatureScale.rgb(celsius))

/** The night is over when most people look at a day; its hours are a swipe back. */
private const val MORNING_HOUR = 7

/** The day's hours, opened at [fromHour], and its facts. */
@Composable
private fun DayDetail(day: DayWeather, hours: List<HourWeather>, fromHour: Int, zone: ZoneId) {
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hours.isNotEmpty()) {
            val openAt = hours.indexOfFirst { it.time.atZone(zone).hour >= fromHour }.coerceAtLeast(0)
            HourStrip(hours, zone, firstIsNow = false, openAt = openAt)
        }
        val facts = buildList {
            WeatherFormat.wind(day.windSpeedMaxKmh, day.windDirectionDegrees)?.let {
                add(Fact(R.drawable.ic_fact_wind, stringResource(R.string.weather_wind), "$it Bft"))
            }
            day.windGustsMaxKmh?.let { add(Fact(R.drawable.ic_fact_gust, stringResource(R.string.weather_gusts), WeatherFormat.kmh(it))) }
            day.precipitationMm?.let { add(Fact(R.drawable.ic_fact_rain, stringResource(R.string.weather_rain_amount), WeatherFormat.mm(it))) }
            day.precipitationProbability?.let { add(Fact(R.drawable.ic_fact_rain_chance, stringResource(R.string.weather_rain_chance), WeatherFormat.percent(it), stringResource(R.string.weather_rain_chance_short))) }
            val sunrise = day.sunrise
            val sunset = day.sunset
            if (sunrise != null && sunset != null) {
                add(Fact(R.drawable.ic_fact_sunrise, stringResource(R.string.weather_sunrise), WeatherFormat.time(sunrise, zone), stringResource(R.string.weather_sunrise_short)))
                add(Fact(R.drawable.ic_fact_sunset, stringResource(R.string.weather_sunset), WeatherFormat.time(sunset, zone), stringResource(R.string.weather_sunset_short)))
            }
            day.uvIndexMax?.let { add(Fact(R.drawable.ic_fact_uv, stringResource(R.string.weather_uv), String.format(java.util.Locale.ROOT, "%.0f", it), "UV")) }
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            facts.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { fact -> FactItem(fact, Modifier.weight(1f)) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(onRetry: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.weather_error_network), color = MaterialTheme.colorScheme.onErrorContainer)
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.weather_retry)) }
        }
    }
}

@Composable
private fun Footer(weather: CachedWeather, zone: ZoneId) {
    Text(
        stringResource(R.string.weather_updated, WeatherFormat.time(weather.fetchedAt, zone)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}
