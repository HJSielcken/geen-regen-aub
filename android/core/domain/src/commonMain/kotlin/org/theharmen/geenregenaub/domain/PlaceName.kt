package org.theharmen.geenregenaub.domain

/** Names as PDOK writes them: "Amsterdam, Amsterdam, Noord-Holland". */
object PlaceName {
    /** Without the parts that only repeat: "Amsterdam, Noord-Holland". */
    fun tidy(name: String): String = name.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
}
