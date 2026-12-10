package org.theharmen.geenregenaub.domain

/**
 * What the big map shows. Each mode plays its frames the same way ([MapTimeline]); only its pace
 * differs: rain has 5-minute radar frames, wind hourly forecasts.
 */
enum class MapMode(
    /** How long each frame shows while playing, in ms. */
    val frameMs: Long,
    /** How long the last frame stays before the loop starts again, in ms. */
    val endPauseMs: Long,
) {
    RAIN(frameMs = 450, endPauseMs = 1_200),
    WIND(frameMs = 700, endPauseMs = 1_500),
}

/**
 * The map's timeline, shared by rain and wind in the app and on the web page, so they behave alike:
 *
 * - It starts at [startIndex] ("now") and plays by itself, looping with a pause at the end.
 * - Pressing or sliding along the card's graph [hold]s a frame; letting go ([release]) plays on from there.
 * - Frames that aren't [ready] yet (still downloading) are skipped.
 *
 * It keeps no clock of its own: the caller calls [tick] with the current time (ms) every frame or
 * so, and redraws when it returns true.
 */
class MapTimeline(val mode: MapMode, val frameCount: Int, startIndex: Int, allReady: Boolean = true) {
    var index: Int = startIndex.coerceIn(0, (frameCount - 1).coerceAtLeast(0))
        private set

    /** True while a finger (or the mouse) holds a frame. */
    var held: Boolean = false
        private set

    private val ready = BooleanArray(frameCount) { allReady }
    private var nextAtMs: Long? = null

    /** Marks frame [i] as ready to show (its picture is in). */
    fun ready(i: Int) {
        if (i in ready.indices) ready[i] = true
    }

    fun isReady(i: Int): Boolean = i in ready.indices && ready[i]

    /** Shows frame [i] and stops there while held. */
    fun hold(i: Int) {
        held = true
        index = i.coerceIn(0, (frameCount - 1).coerceAtLeast(0))
        nextAtMs = null
    }

    /** Lets go: plays on from the held frame. */
    fun release() {
        held = false
        nextAtMs = null
    }

    /** Moves on when it's time. True when [index] changed. */
    fun tick(nowMs: Long): Boolean {
        if (held || frameCount < 2) return false
        val due = nextAtMs
        if (due == null) {
            nextAtMs = nowMs + delayAfter(index)
            return false
        }
        if (nowMs < due) return false
        val next = (1..frameCount).map { (index + it) % frameCount }.firstOrNull { ready[it] }
        nextAtMs = nowMs + delayAfter(next ?: index)
        if (next == null || next == index) return false
        index = next
        return true
    }

    /** The last frame lingers before the loop starts again. */
    private fun delayAfter(i: Int): Long = if (i == frameCount - 1) mode.endPauseMs else mode.frameMs
}
