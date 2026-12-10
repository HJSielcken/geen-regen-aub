package org.theharmen.geenregenaub.domain

/**
 * The part of the world the radar and wind maps may show: the wind data's frame, from the North
 * Sea to Paris and Strasbourg. The maps zoom out no further than this area fills the screen, and
 * can't be panned past its edges. Shared by the app and the web page.
 */
object MapArea {
    const val NORTH = 57.0
    const val SOUTH = 48.0
    const val WEST = -2.0
    const val EAST = 13.0
}
