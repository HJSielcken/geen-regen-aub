package org.theharmen.geenregenaub.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.theharmen.geenregenaub.domain.Intensity
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.SmoothCurve
import org.theharmen.geenregenaub.domain.atZone
import org.theharmen.geenregenaub.ui.theme.PrecipPalette
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/** Dutch number with one decimal: 1,8. */
internal fun mmPerHour(value: Double): String = String.format(Locale.forLanguageTag("nl-NL"), "%.1f mm/u", value)

/**
 * Two-hour rain graph: a smooth area through one point per 5 minutes, on a logarithmic scale so
 * drizzle stays visible next to a downpour. Dashed lines mark the moderate and heavy bands. Tap the
 * graph, or slide a finger along it, to read the time and intensity at that moment.
 *
 * Pass [onSelect] to control the marker from outside (the radar map keeps it in step with its
 * animation): the graph then shows [selectedIndex] and reports taps and slides instead.
 */
@Composable
fun RainGraph(
    forecast: RainForecast,
    zone: ZoneId,
    summary: String,
    modifier: Modifier = Modifier,
    graphHeight: Dp = 180.dp,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
    /** Show a tiny "i" at the top right that opens the colour legend (for graphs without a heading). */
    showLegendMark: Boolean = false,
    /** Whether the colour legend covers the graph; pass one to open it from outside (a heading's "i"). */
    legendOpen: MutableState<Boolean>? = null,
) {
    val legend = legendOpen ?: remember { mutableStateOf(false) }
    var ownSelection by remember(forecast) { mutableStateOf<Int?>(null) }
    val report by rememberUpdatedState(onSelect)
    val selected = if (onSelect != null) selectedIndex else ownSelection
    val currentSelected by rememberUpdatedState(selected)
    fun select(index: Int?) {
        val callback = report
        if (callback != null) callback(index) else ownSelection = index
    }
    val values = forecast.intensities
    val scaleTop = max(SCALE_MIN_TOP, values.maxOrNull() ?: 0.0)
    val guide = MaterialTheme.colorScheme.outlineVariant
    val baseline = MaterialTheme.colorScheme.outline
    val selectedColor = MaterialTheme.colorScheme.primary
    val emptyText = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerLow

    Box(modifier) {
        // With the legend open, the graph steps aside (keeping its size) and the legend takes its place.
        Column(Modifier.alpha(if (legend.value) 0f else 1f)) {
            val sel = selected
            Box {
                Text(
                    text = if (sel != null && sel in values.indices) {
                        "${clock.format(forecast.timeOf(sel).atZone(zone))} · ${
                            if (values[sel] < Intensity.LIGHT.minMmPerHour) {
                                "droog"
                            } else {
                                forecast.typeAt(sel).let { type ->
                                    if (type == PrecipType.RAIN) mmPerHour(values[sel]) else "${type.dutch} · ${mmPerHour(values[sel])}"
                                }
                            }
                        }"
                    } else {
                        " "
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = selectedColor,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                if (showLegendMark) LegendMark(onClick = { legend.value = !legend.value }, modifier = Modifier.align(Alignment.CenterEnd))
            }
            Spacer(Modifier.height(4.dp))
            // The band labels sit inside the graph, just above their lines, so the graph has the full width.
            Box(Modifier.fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(graphHeight)
                        .semantics { contentDescription = summary }
                        .pointerInput(forecast) {
                            if (report != null) {
                                // Steered (the radar map follows): hold the moment while the finger is
                                // down, let go and the map plays on.
                                detectTapGestures(
                                    onPress = { offset ->
                                        select(SmoothCurve.nearestIndex(offset.x, size.width.toFloat(), values.size))
                                        tryAwaitRelease()
                                        select(null)
                                    },
                                )
                            } else {
                                detectTapGestures { offset ->
                                    val index = SmoothCurve.nearestIndex(offset.x, size.width.toFloat(), values.size)
                                    select(if (currentSelected == index) null else index)
                                }
                            }
                        }
                        .pointerInput(forecast) {
                            // Slide a finger along the graph to read every 5 minutes.
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    select(SmoothCurve.nearestIndex(offset.x, size.width.toFloat(), values.size))
                                },
                                onDragEnd = { if (report != null) select(null) },
                                onDragCancel = { if (report != null) select(null) },
                            ) { change, _ ->
                                change.consume()
                                select(SmoothCurve.nearestIndex(change.position.x, size.width.toFloat(), values.size))
                            }
                        },
                ) {
                    fun yOf(v: Double) = size.height * (1f - (ln(1 + v) / ln(1 + scaleTop)).toFloat().coerceIn(0f, 1f))

                    for (band in Intensity.entries.drop(1)) {
                        val y = yOf(band.minMmPerHour)
                        drawLine(
                            color = guide,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                        )
                    }

                    val step = if (values.size > 1) size.width / (values.size - 1) else size.width
                    val xs = FloatArray(values.size) { it * step }
                    // Below the drizzle threshold counts as dry, so dry spells sit flat on the baseline;
                    // the steps are softened so a shower fades in and out instead of jumping.
                    val heights = FloatArray(values.size) { i ->
                        val v = values[i]
                        if (v < Intensity.LIGHT.minMmPerHour) 0f else size.height - yOf(v)
                    }
                    val soft = SmoothCurve.soften(heights)
                    val ys = FloatArray(values.size) { i -> size.height - soft[i] }
                    if (values.isNotEmpty() && ys.any { it < size.height }) {
                        val line = Path().apply {
                            moveTo(xs[0], ys[0])
                            for (seg in SmoothCurve.segments(xs, ys)) {
                                cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x, seg.y)
                            }
                        }
                        val area = Path().apply {
                            addPath(line)
                            lineTo(xs.last(), size.height)
                            lineTo(xs.first(), size.height)
                            close()
                        }
                        // Colour follows height and what falls, in the radar map's own classes: each
                        // class colour sits at the height of its lower edge.
                        for ((type, run) in forecast.typeRuns()) {
                            val colors = paletteOf(type)
                            val stops = PrecipPalette.thresholds
                                .mapIndexed { i, mm -> (yOf(mm) / size.height).coerceIn(0f, 1f) to colors[i] }
                                .sortedBy { it.first }
                                .toTypedArray()
                            val brush = Brush.verticalGradient(*stops, startY = 0f, endY = size.height)
                            val left = if (run.first == 0) -step else xs[run.first] - step / 2
                            val right = if (run.last == values.lastIndex) size.width + step else xs[run.last] + step / 2
                            clipRect(left = left, top = -step, right = right, bottom = size.height + step) {
                                drawPath(area, brush, alpha = 0.8f)
                                drawPath(
                                    line,
                                    brush,
                                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                            }
                        }
                    }
                    selected?.takeIf { it in values.indices }?.let { i ->
                        val x = xs[i]
                        drawLine(selectedColor.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                        drawCircle(selectedColor, radius = 5.dp.toPx(), center = Offset(x, ys[i]))
                        drawCircle(surface, radius = 2.5.dp.toPx(), center = Offset(x, ys[i]))
                    }
                    drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                }
                BandLabels(scaleTop, emptyText, graphHeight)
            }
            Spacer(Modifier.height(6.dp))
            TimeAxis(forecast, zone)
        }
        // The legend fills the graph's place, on the card's own background; a tap closes it.
        if (legend.value) LegendOverlay(onClose = { legend.value = false }, modifier = Modifier.matchParentSize())
    }
}

/** "zwaar" and "matig" just above their dashed lines and "licht" just above the baseline, at the right. */
@Composable
private fun BoxScope.BandLabels(scaleTop: Double, color: Color, graphHeight: Dp) {
    for (band in Intensity.entries.drop(1)) {
        val frac = 1f - (ln(1 + band.minMmPerHour) / ln(1 + scaleTop)).toFloat()
        Text(
            text = if (band == Intensity.HEAVY) "zwaar" else "matig",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = (graphHeight * frac - BAND_LABEL_HEIGHT).coerceAtLeast(0.dp)),
        )
    }
    Text(
        "licht",
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .align(Alignment.TopEnd)
            .offset(y = graphHeight - BAND_LABEL_HEIGHT),
    )
}

@Composable
private fun TimeAxis(forecast: RainForecast, zone: ZoneId) {
    val steps = forecast.intensities.size
    Row(Modifier.fillMaxWidth()) {
        val marks = listOf(0, steps / 4, steps / 2, steps * 3 / 4, steps - 1)
        marks.forEachIndexed { n, index ->
            Text(
                text = if (n == 0) "Nu" else clock.format(forecast.timeOf(index).atZone(zone)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = when (n) {
                    0 -> TextAlign.Start
                    marks.lastIndex -> TextAlign.End
                    else -> TextAlign.Center
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private const val SCALE_MIN_TOP = 20.0

/** labelSmall's line height: a band label ends right at its line. */
private val BAND_LABEL_HEIGHT = 16.dp

/** The radar map's colour classes for what falls (see [PrecipPalette]). */
fun paletteOf(type: PrecipType): List<Color> = when (type) {
    PrecipType.RAIN -> PrecipPalette.rain
    PrecipType.SLEET -> PrecipPalette.sleet
    PrecipType.SNOW -> PrecipPalette.snow
    PrecipType.HAIL -> PrecipPalette.hail
}
