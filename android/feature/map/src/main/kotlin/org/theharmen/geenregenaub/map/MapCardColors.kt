package org.theharmen.geenregenaub.map

import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * The colours of every card that floats over the map. The content colour is set here on purpose:
 * Material only derives it from colours of the scheme itself, so a see-through container left text
 * that has no colour of its own black on the dark card.
 */
@Composable
internal fun mapCardColors(alpha: Float = 0.95f): CardColors = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = alpha),
    contentColor = MaterialTheme.colorScheme.onSurface,
)
