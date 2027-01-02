package org.theharmen.geenregenaub.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.theharmen.geenregenaub.domain.OutlookHour
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.domain.atZone
import org.theharmen.geenregenaub.ui.theme.PrecipPalette
import org.theharmen.geenregenaub.ui.theme.dryColors
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/**
 * The next 12 hours, in place of a 2-hour graph with nothing on it: a bar per hour, as high as the
 * chance of rain and in the radar's colour for how much. The first [dryHours] (not always whole) are shaded like the dry
 * gap on the 2-hour graph. Tap or slide to read an hour. The web page draws the same (OutlookGraph.tsx).
 */
@Composable
internal fun OutlookGraph(
    hours: List<OutlookHour>,
    dryHours: Double,
    zone: ZoneId,
    summary: String,
    legendOpen: MutableState<Boolean>,
    modifier: Modifier = Modifier,
    graphHeight: Dp = 180.dp,
) {
    var selected by remember(hours.first().start) { mutableStateOf<Int?>(null) }
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val guide = MaterialTheme.colorScheme.outlineVariant
    val dry = dryColors()
    val gapLabel = rememberGapLabel(dry)
    val longLabel = rememberGapLabel(dry, "waarschijnlijk droog")
    val measurer = rememberTextMeasurer()
    val guideStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    // A scale with nothing on it says nothing.
    val guides = remember(measurer, guideStyle, hours) { (if (hours.all { it.isDry }) emptyList() else listOf(50, 100)).map { it to measurer.measure("$it%", guideStyle) } }

    Box(modifier) {
        Column(Modifier.alpha(if (legendOpen.value) 0f else 1f)) {
            Text(
                text = selected?.let(hours::getOrNull)?.readout { clock.format(it.atZone(zone)) } ?: " ",
                style = MaterialTheme.typography.labelLarge,
                color = primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(graphHeight)
                    .semantics { contentDescription = summary }
                    .pointerInput(hours.size) {
                        detectTapGestures { offset ->
                            val hour = hourAt(offset.x, size.width, hours.size)
                            selected = if (selected == hour) null else hour
                        }
                    }
                    .pointerInput(hours.size) {
                        detectHorizontalDragGestures(
                            onDragStart = { selected = hourAt(it.x, size.width, hours.size) },
                        ) { change, _ ->
                            change.consume()
                            selected = hourAt(change.position.x, size.width, hours.size)
                        }
                    },
            ) {
                val slot = size.width / hours.size
                val dryBand = 0f..(dryHours * slot).toFloat()
                if (dryHours > 0) drawDryBand(dryBand, dry)
                selected?.let { i ->
                    drawRoundRect(
                        primary.copy(alpha = 0.14f),
                        topLeft = Offset(i * slot, 0f),
                        size = Size(slot, size.height),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                }
                for ((percent, label) in guides) {
                    val y = size.height - percent * PER_PERCENT.toPx()
                    drawLine(
                        guide,
                        Offset(0f, y),
                        Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )
                    drawText(label, topLeft = Offset(0f, y - label.size.height))
                }
                hours.forEachIndexed { i, hour ->
                    // The dry line says enough for a dry hour in the dry stretch.
                    if (hour.isDry && i < dryHours) return@forEachIndexed
                    val height = if (hour.isDry) 3.dp.toPx() else hour.probability * PER_PERCENT.toPx()
                    val radius = CornerRadius(minOf(3.dp.toPx(), height))
                    val left = i * slot + 2.dp.toPx()
                    val rect = Rect(left, size.height - height, left + slot - 4.dp.toPx(), size.height)
                    val bar = Path().apply { addRoundRect(RoundRect(rect, topLeft = radius, topRight = radius)) }
                    if (hour.isDry) {
                        drawPath(bar, outline, alpha = 0.5f)
                    } else {
                        drawPath(bar, barColor(hour))
                        drawPath(bar, primary, alpha = 0.6f, style = Stroke(1.dp.toPx()))
                    }
                }
                drawLine(outline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                if (dryHours > 0) {
                    drawDryLine(dryBand, dry)
                    // Further ahead than the radar sees, dry is a forecast.
                    val label = if (dryBand.endInclusive >= longLabel.size.width + 16.dp.toPx()) longLabel else gapLabel
                    drawGapLabel(label, dryBand, top = size.height / 2 - 36.dp.toPx())
                }
            }
            Spacer(Modifier.height(6.dp))
            AxisLabels(
                listOf(0, 3, 6, 9).filter { it < hours.size }.map { i ->
                    if (i == 0) 0f to "Nu" else (i + 0.5f) / hours.size to clock.format(hours[i].start.atZone(zone))
                },
            )
        }
        if (legendOpen.value) {
            LegendOverlay(
                onClose = { legendOpen.value = false },
                modifier = Modifier.matchParentSize(),
                note = stringResource(R.string.home_outlook_legend),
            )
        }
    }
}

private fun hourAt(x: Float, width: Int, count: Int): Int = (x / width * count).toInt().coerceIn(0, count - 1)

/** The radar's colour class for an hour's rain; a chance without an amount gets the lightest. */
private fun barColor(hour: OutlookHour): Color =
    paletteOf(if (hour.snow) PrecipType.SNOW else PrecipType.RAIN)[PrecipPalette.classOf(hour.mm).coerceAtLeast(0)]

/** Height per percent: 100% leaves room for its label under the graph's top. */
private val PER_PERCENT = 1.6.dp
