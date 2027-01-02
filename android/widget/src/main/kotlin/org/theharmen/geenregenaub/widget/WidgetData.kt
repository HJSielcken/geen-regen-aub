package org.theharmen.geenregenaub.widget

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * What a widget shows, read again at every redraw. Glance keeps a widget's session alive for a
 * while, and a redraw in that time only recomposes: it does not run provideGlance again, so data
 * read there would stay on the home screen (the old place after choosing another one).
 */
internal object WidgetData {
    private val revision = MutableStateFlow(0)

    class Loaded<T>(val revision: Int, val value: T)

    /** Call before redrawing. */
    fun changed() = revision.update { it + 1 }

    /** For provideGlance: reads the data before the first drawing. */
    suspend fun <T> load(read: suspend () -> T): Loaded<T> {
        val current = revision.value
        return Loaded(current, read())
    }

    /** For provideContent: [first], or what [read] gives after a later [changed]. */
    @Composable
    fun <T> latest(first: Loaded<T>, read: suspend () -> T): T {
        val current by revision.collectAsState()
        val loaded by produceState(first, current) {
            if (value.revision != current) value = load(read)
        }
        return loaded.value
    }
}
