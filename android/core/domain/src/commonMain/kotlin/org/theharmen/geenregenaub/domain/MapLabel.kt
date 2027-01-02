package org.theharmen.geenregenaub.domain

import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What a radar frame on the map shows, counted from now as the headline does. */
object MapLabel {
    /** Half a step of five minutes: of the frames around now, one is "Nu". */
    private val NOW = 150.seconds

    /** "Nu", "Gemeten, 10 min geleden" or "Verwachting, over 25 min". */
    fun dutch(time: Instant, observed: Boolean, now: Instant): String {
        val ahead = time - now
        if (ahead > -NOW && ahead <= NOW) return "Nu"
        // A forecast for a moment that has passed by now is still a forecast.
        val kind = if (observed) "Gemeten" else "Verwachting"
        if (ahead > NOW) return "$kind, over ${Headline.minutesUntil(now, time)} min"
        return "$kind, ${(abs(ahead.inWholeSeconds) + 30) / 60} min geleden"
    }
}
