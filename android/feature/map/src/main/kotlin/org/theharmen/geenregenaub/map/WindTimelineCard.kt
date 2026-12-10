package org.theharmen.geenregenaub.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.theharmen.geenregenaub.data.wind.WindHour
import org.theharmen.geenregenaub.domain.SmoothCurve
import org.theharmen.geenregenaub.domain.Wind
import org.theharmen.geenregenaub.domain.WindTimeline
import org.theharmen.geenregenaub.home.LegendMark
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private val hourClock = DateTimeFormatter.ofPattern("HH:mm")
private val dayHour = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.forLanguageTag("nl-NL"))

/**
 * The wind map's card: a compass with the speed and Beaufort for the hour on show, then, as on the
 * rain card, a blue readout (time and gusts) above the wind at the place for the next day.
 * Pressing or sliding along the graph moves the map to that hour; letting go returns to now after
 * a moment. The "i" swaps the graph for the colour legend.
 */
@Composable
internal fun WindTimelineCard(
    hours: List<WindHour>,
    selected: Int,
    onSelect: (Int?) -> Unit,
    legend: @Composable () -> Unit,
) {
    if (hours.isEmpty()) return
    val index = selected.coerceIn(0, hours.lastIndex)
    val hour = hours[index]
    var legendOpen by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Compass(hour.directionDegrees, Modifier.size(52.dp))
            Spacer(Modifier.width(12.dp))
            val speed by animateFloatAsState(hour.speedKmh.toFloat(), tween(300), label = "speed")
            Text(
                speed.roundToInt().toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                " km/u · ${Wind.beaufort(hour.speedKmh)} Bft",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline(),
            )
        }
        LegendMark(onClick = { legendOpen = !legendOpen }, modifier = Modifier.align(Alignment.TopEnd))
    }
    Spacer(Modifier.height(8.dp))
    // The rain graph's readout: the time on show and the gusts, in the same blue type.
    Text(
        readout(hour),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(4.dp))
    Box {
        Column(Modifier.alpha(if (legendOpen) 0f else 1f)) {
            WindGraph(hours, index, onSelect)
        }
        if (legendOpen) {
            Column(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { legendOpen = false } },
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) { legend() }
        }
    }
}

/** "09:00 · windstoten 34 km/u", or "Nu · ..." for the current hour. */
private fun readout(hour: WindHour): String {
    val now = Instant.now()
    val time = if (kotlin.math.abs(Duration.between(hour.time, now).toMinutes()) < 30) {
        "Nu"
    } else {
        hourClock.format(hour.time.atZone(ZoneId.systemDefault()))
    }
    return hour.gustKmh?.let { "$time · windstoten ${it.roundToInt()} km/u" } ?: time
}

/** "Nu" for the current hour, "07:00" later today, else "vr 07:00". */
private fun hourLabel(time: Instant): String {
    val now = Instant.now()
    if (kotlin.math.abs(Duration.between(time, now).toMinutes()) < 30) return "Nu"
    val zone = ZoneId.systemDefault()
    val at = time.atZone(zone)
    return if (at.toLocalDate() == now.atZone(zone).toLocalDate()) hourClock.format(at) else dayHour.format(at)
}

/** A dial with N, O, Z, W and a needle pointing where the wind blows to; it turns smoothly, the short way round. */
@Composable
private fun Compass(directionDegrees: Double, modifier: Modifier) {
    val needle = remember { Animatable(directionDegrees.toFloat()) }
    LaunchedEffect(directionDegrees) {
        val target = WindTimeline.needleAngle(needle.targetValue.toDouble(), directionDegrees).toFloat()
        needle.animateTo(target, tween(durationMillis = 350))
    }
    val ring = MaterialTheme.colorScheme.outlineVariant
    val face = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2
            drawCircle(face, r - 1.dp.toPx())
            drawCircle(ring, r - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
            for (k in 0 until 8) {
                rotate(k * 45f) {
                    val inner = if (k % 2 == 0) r * 0.80f else r * 0.86f
                    drawLine(ring, Offset(center.x, center.y - r * 0.93f), Offset(center.x, center.y - inner), 1.2.dp.toPx())
                }
            }
        }
        Text("N", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = strong, modifier = Modifier.align(BiasAlignment(0f, -0.55f)))
        Text("O", fontSize = 9.sp, color = dim, modifier = Modifier.align(BiasAlignment(0.58f, 0f)))
        Text("Z", fontSize = 9.sp, color = dim, modifier = Modifier.align(BiasAlignment(0f, 0.58f)))
        Text("W", fontSize = 9.sp, color = dim, modifier = Modifier.align(BiasAlignment(-0.58f, 0f)))
        // The needle points downwind: from the north means pointing south, so the dial angle plus 180°.
        Canvas(
            Modifier
                .matchParentSize()
                .rotate(needle.value + 180f),
        ) {
            val r = size.minDimension / 2
            val c = center
            val head = Path().apply {
                moveTo(c.x, c.y - r * 0.92f)
                lineTo(c.x + r * 0.2f, c.y - r * 0.52f)
                lineTo(c.x - r * 0.2f, c.y - r * 0.52f)
                close()
            }
            drawLine(accent, Offset(c.x, c.y - r * 0.56f), Offset(c.x, c.y + r * 0.62f), 2.5.dp.toPx(), StrokeCap.Round)
            drawPath(head, accent)
            drawCircle(accent, 3.5.dp.toPx(), c)
        }
    }
}

/** Speed (line and area), gusts (dotted), Beaufort guides, direction arrows every 3 hours and times. */
@Composable
private fun WindGraph(hours: List<WindHour>, selected: Int, onSelect: (Int?) -> Unit) {
    val report by rememberUpdatedState(onSelect)
    val top = WindTimeline.scaleTopKmh(hours.maxOf { max(it.speedKmh, it.gustKmh ?: 0.0) })
    val line = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outlineVariant
    val baseline = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val graphHeight = 96.dp
    val summary = "Wind de komende ${hours.size} uur op jouw plek"

    fun indexAt(x: Float, width: Float) = SmoothCurve.nearestIndex(x, width, hours.size)

    Column(Modifier.fillMaxWidth()) {
        Box {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(graphHeight)
                    .semantics { contentDescription = summary }
                    .pointerInput(hours) {
                        // Hold the hour while the finger is down; let go and the map returns to now.
                        detectTapGestures(
                            onPress = { offset ->
                                report(indexAt(offset.x, size.width.toFloat()))
                                tryAwaitRelease()
                                report(null)
                            },
                        )
                    }
                    .pointerInput(hours) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> report(indexAt(offset.x, size.width.toFloat())) },
                            onDragEnd = { report(null) },
                            onDragCancel = { report(null) },
                        ) { change, _ ->
                            change.consume()
                            report(indexAt(change.position.x, size.width.toFloat()))
                        }
                    },
            ) {
                fun yOf(kmh: Double) = size.height * (1f - (kmh / top).toFloat().coerceIn(0f, 1f))
                for (force in WindTimeline.guideForces) {
                    val y = yOf(WindTimeline.guideKmh(force))
                    drawLine(guide, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                }
                val step = if (hours.size > 1) size.width / (hours.size - 1) else size.width
                val xs = FloatArray(hours.size) { it * step }
                val ys = FloatArray(hours.size) { yOf(hours[it].speedKmh) }
                val speedLine = smoothPath(xs, ys)
                val area = Path().apply {
                    addPath(speedLine)
                    lineTo(xs.last(), size.height)
                    lineTo(xs.first(), size.height)
                    close()
                }
                // The map's own speed colours, each at the height of its speed, as the rain graph does.
                val stops = WindTimeline.graphStops(top)
                    .map { (at, rgb) -> at to Color(0xFF000000.toInt() or rgb) }
                    .toTypedArray()
                val brush = Brush.verticalGradient(*stops, startY = 0f, endY = size.height)
                drawPath(area, brush, alpha = 0.8f)
                if (hours.all { it.gustKmh != null }) {
                    val gs = FloatArray(hours.size) { yOf(hours[it].gustKmh!!) }
                    drawPath(
                        smoothPath(xs, gs),
                        brush,
                        style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 5f)), cap = StrokeCap.Round),
                    )
                }
                drawPath(speedLine, brush, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val x = xs[selected]
                drawLine(line.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                drawCircle(line, 5.dp.toPx(), Offset(x, ys[selected]))
                drawCircle(surface, 2.5.dp.toPx(), Offset(x, ys[selected]))
                drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            }
            // Beaufort labels inside the graph, just above their guide lines at the right, as on the rain graph.
            for (force in WindTimeline.guideForces) {
                val frac = (1.0 - WindTimeline.guideKmh(force) / top).toFloat().coerceIn(0f, 1f)
                Text(
                    "$force Bft",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = (graphHeight * frac - 16.dp).coerceAtLeast(0.dp)),
                )
            }
        }
        Column {
            Spacer(Modifier.height(6.dp))
            // Where the wind comes from, every 3 hours: small arrows pointing downwind.
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(12.dp),
            ) {
                val step = if (hours.size > 1) size.width / (hours.size - 1) else size.width
                val s = size.height / 2
                for (i in hours.indices step 3) {
                    val c = Offset(i * step, size.height / 2)
                    rotate((hours[i].directionDegrees + 180).toFloat(), pivot = c) {
                        val arrow = Path().apply {
                            moveTo(c.x, c.y - s)
                            lineTo(c.x + s * 0.7f, c.y + s * 0.8f)
                            lineTo(c.x, c.y + s * 0.4f)
                            lineTo(c.x - s * 0.7f, c.y + s * 0.8f)
                            close()
                        }
                        drawPath(arrow, labelColor)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            TimeLabels(hours, labelColor)
        }
    }
}

/** "Nu" under the first hour, then every 6 hours on the clock (00:00, 06:00, ...). */
@Composable
private fun TimeLabels(hours: List<WindHour>, color: Color) {
    val zone = ZoneId.systemDefault()
    Box(Modifier.fillMaxWidth()) {
        hours.forEachIndexed { i, hour ->
            val at = hour.time.atZone(zone)
            val text = when {
                i == 0 -> hourLabel(hour.time)
                at.hour % 6 == 0 && i >= 2 && i <= hours.lastIndex - 1 -> hourClock.format(at)
                else -> null
            } ?: return@forEachIndexed
            val fraction = if (hours.size > 1) i.toFloat() / hours.lastIndex else 0f
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(BiasAlignment(fraction * 2f - 1f, 0f)),
            )
        }
    }
}

private fun smoothPath(xs: FloatArray, ys: FloatArray): Path = Path().apply {
    moveTo(xs[0], ys[0])
    for (seg in SmoothCurve.segments(xs, ys)) cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x, seg.y)
}
