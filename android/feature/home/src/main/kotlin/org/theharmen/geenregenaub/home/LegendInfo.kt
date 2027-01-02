package org.theharmen.geenregenaub.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.ui.theme.PrecipPalette

/**
 * A heading with a tiny "i" raised after it, like a footnote marker. Tapping the heading calls
 * [onInfo], which opens the colour legend over the graph.
 */
@Composable
fun GraphTitle(
    text: String,
    style: TextStyle,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val mark = MaterialTheme.colorScheme.outline
    val fontSize = style.fontSize
    val markSize = with(LocalDensity.current) { (fontSize * MARK_EM).toDp() }
    Text(
        text = buildAnnotatedString {
            append(text)
            appendInlineContent(MARK_ID, "i")
        },
        inlineContent = mapOf(
            MARK_ID to InlineTextContent(
                // Bottom on the baseline and as tall as a capital, so the mark's top lines up
                // with the top of the capitals: a superscript.
                Placeholder(width = (MARK_EM + GAP_EM).em, height = CAP_EM.em, PlaceholderVerticalAlign.AboveBaseline),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                    InfoMark(markSize, mark)
                }
            },
        ),
        style = style,
        color = color,
        modifier = modifier
            .semantics { heading() }
            .clickable(role = Role.Button, onClickLabel = LEGEND_LABEL, onClick = onInfo),
    )
}

/**
 * The same tiny "i" on its own, for a graph without a heading (the radar map), with a
 * finger-sized touch area around the small mark.
 */
@Composable
fun LegendMark(onClick: () -> Unit, modifier: Modifier = Modifier, markSize: Dp = 9.dp) {
    Box(
        modifier
            .size(24.dp)
            .clickable(role = Role.Button, onClickLabel = LEGEND_LABEL, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        InfoMark(markSize, MaterialTheme.colorScheme.outline)
    }
}

/** An outlined "i" in a circle, drawn so the dot and stem sit exactly in the middle. */
@Composable
private fun InfoMark(size: Dp, color: Color) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val c = s / 2
        drawCircle(color, radius = c - s * 0.045f, center = Offset(c, c), style = Stroke(width = s * 0.09f))
        // Dot and stem together span 0.24 s to 0.76 s, symmetric around the centre.
        drawCircle(color, radius = s * 0.07f, center = Offset(c, s * 0.31f))
        drawLine(
            color,
            start = Offset(c, s * 0.46f),
            end = Offset(c, s * 0.705f),
            strokeWidth = s * 0.11f,
            cap = StrokeCap.Round,
        )
    }
}

/**
 * The colour legend, laid exactly over the graph: per type the radar map's eight classes from
 * light to heavy, with the intensities where they start. A tap anywhere closes it.
 */
@Composable
fun LegendOverlay(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** A line above the colours. */
    note: String? = null,
) {
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    // Wide enough for "natte sneeuw" in large text too.
    val labelWidth = with(LocalDensity.current) { 84.sp.toDp() }.coerceAtLeast(96.dp)
    // No background of its own: it sits on the card where the graph was, so the card just turns
    // from graph to legend.
    Box(modifier.clickable(onClickLabel = "Sluiten", onClick = onClose)) {
        Column(
            Modifier.fillMaxSize().padding(vertical = 2.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = label)
            for (type in PrecipType.entries) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(type.dutch, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(labelWidth))
                    ClassBar(paletteOf(type), Modifier.weight(1f).height(10.dp))
                }
            }
            // The intensity where every second class starts, under its first segment.
            Row {
                Text("mm/u", style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.width(labelWidth))
                for (mm in PrecipPalette.thresholds.filterIndexed { i, _ -> i % 2 == 0 }) {
                    Text(
                        text = mmLabel(mm),
                        style = MaterialTheme.typography.labelSmall,
                        color = label,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** One segment per class, side by side, rounded at the ends. */
@Composable
private fun ClassBar(colors: List<Color>, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(50))) {
        val w = size.width / colors.size
        colors.forEachIndexed { i, color ->
            drawRect(color, topLeft = Offset(i * w, 0f), size = Size(w + 0.5f, size.height))
        }
    }
}

/** 0.1 -> "0,1", 20.0 -> "20". */
private fun mmLabel(mm: Double): String = if (mm < 1) mm.toString().replace('.', ',') else mm.toInt().toString()

private const val LEGEND_LABEL = "Kleuren uitleggen"
private const val MARK_ID = "legend-info"

/** Mark size, gap before it, and the capital height of the app's font (Roboto), all in em. */
private const val MARK_EM = 0.5f
private const val GAP_EM = 0.18f
private const val CAP_EM = 0.71f
