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
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import org.theharmen.geenregenaub.domain.PrecipType

/**
 * A heading with a tiny "i" raised after it, like a footnote marker. Tapping the heading opens
 * the colour legend of the rain graph and radar map; tapping anywhere else closes it.
 */
@Composable
fun GraphTitle(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    var open by remember { mutableStateOf(false) }
    val mark = MaterialTheme.colorScheme.outline
    val fontSize = style.fontSize
    val markSize = with(LocalDensity.current) { (fontSize * MARK_EM).toDp() }
    Box(modifier) {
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
            modifier = Modifier
                .semantics { heading() }
                .clickable(role = Role.Button, onClickLabel = "Kleuren uitleggen") { open = !open },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ColourLegend(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
}

/**
 * The same tiny "i" on its own, for a graph without a heading (the radar map). It keeps a
 * finger-sized touch area around the small mark.
 */
@Composable
fun LegendMark(modifier: Modifier = Modifier, markSize: Dp = 9.dp) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier
                .size(24.dp)
                .clickable(role = Role.Button, onClickLabel = "Kleuren uitleggen") { open = !open },
            contentAlignment = Alignment.Center,
        ) {
            InfoMark(markSize, MaterialTheme.colorScheme.outline)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ColourLegend(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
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

/** Colours of rain, sleet, snow and hail from light to heavy, and what the dashed lines mean. */
@Composable
fun ColourLegend(modifier: Modifier = Modifier) {
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Kleuren", style = MaterialTheme.typography.titleSmall)
        for (type in PrecipType.entries) {
            val (light, moderate, heavy) = shades(type)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(type.dutch, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(92.dp))
                Canvas(Modifier.weight(1f).height(7.dp)) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(light, moderate, heavy)),
                        cornerRadius = CornerRadius(size.height / 2, size.height / 2),
                    )
                }
            }
        }
        Row(Modifier.padding(start = 92.dp)) {
            Text("licht", style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.weight(1f))
            Text("zwaar", style = MaterialTheme.typography.labelSmall, color = label)
        }
        Text(
            "Stippellijnen: matig (2,5 mm/u) en zwaar (10 mm/u).",
            style = MaterialTheme.typography.labelSmall,
            color = label,
        )
    }
}

private const val MARK_ID = "legend-info"

/** Mark size, gap before it, and the capital height of the app's font (Roboto), all in em. */
private const val MARK_EM = 0.5f
private const val GAP_EM = 0.18f
private const val CAP_EM = 0.71f
