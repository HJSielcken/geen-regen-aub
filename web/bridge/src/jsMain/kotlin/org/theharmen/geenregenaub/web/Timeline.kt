package org.theharmen.geenregenaub.web

import org.theharmen.geenregenaub.domain.MapMode
import org.theharmen.geenregenaub.domain.MapTimeline

/**
 * The map's timeline for the web page: the app's own [MapTimeline], so rain and wind play, hold and
 * resume exactly as in the app. [mode] is "rain" or "wind"; times are ms (Date.now()).
 */
@JsExport
class Timeline(mode: String, frameCount: Int, startIndex: Int, allReady: Boolean) {
    private val timeline = MapTimeline(
        mode = if (mode == "wind") MapMode.WIND else MapMode.RAIN,
        frameCount = frameCount,
        startIndex = startIndex,
        allReady = allReady,
    )

    val index: Int get() = timeline.index
    val held: Boolean get() = timeline.held

    fun ready(i: Int) = timeline.ready(i)
    fun hold(i: Int) = timeline.hold(i)
    fun release() = timeline.release()
    fun tick(nowMs: Double): Boolean = timeline.tick(nowMs.toLong())
}
