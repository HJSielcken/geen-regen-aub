package org.theharmen.geenregenaub.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.theharmen.geenregenaub.domain.OutsideAdvice
import org.theharmen.geenregenaub.ui.theme.dryColors

/**
 * When to go: the dry gap in one sentence, in the colour the gap has on the graph. Tapping it shows
 * the gap there and on the radar card ([onToggle]); null when there is nothing to point at.
 */
@Composable
internal fun AdviceBlock(
    advice: OutsideAdvice,
    selected: Boolean,
    onToggle: (() -> Unit)?,
    /** Keeps room for two lines: the sentence changes when the weather comes in. */
    roomy: Boolean,
    modifier: Modifier = Modifier,
) {
    val dry = dryColors()
    val shape = MaterialTheme.shapes.medium
    val showLabel = stringResource(R.string.home_advice_show)
    Surface(
        color = if (advice.isDry) dry.container else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (advice.isDry) dry.onContainer else MaterialTheme.colorScheme.onSurface,
        shape = shape,
        border = if (selected) BorderStroke(2.dp, dry.line) else null,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .clip(shape)
                .then(
                    if (onToggle == null) {
                        Modifier
                    } else {
                        Modifier
                            .semantics { this.selected = selected }
                            .clickable(role = Role.Button, onClickLabel = showLabel, onClick = onToggle)
                    },
                )
                .heightIn(min = if (roomy) 76.dp else 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = advice.text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineBreak = LineBreak.Heading,
                ),
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        contentDescription = advice.spoken
                        liveRegion = LiveRegionMode.Polite
                    },
            )
            if (onToggle != null) MarkerIcon(if (advice.isDry) dry.onContainer else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** The graph's own marker as an icon: this is where the tap leads. */
@Composable
private fun MarkerIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        drawLine(color, Offset(center.x, 1.dp.toPx()), Offset(center.x, 6.dp.toPx()), stroke, StrokeCap.Round)
        drawLine(color, Offset(center.x, 14.dp.toPx()), Offset(center.x, 19.dp.toPx()), stroke, StrokeCap.Round)
        drawCircle(color, radius = 3.5.dp.toPx(), style = Stroke(stroke))
    }
}
