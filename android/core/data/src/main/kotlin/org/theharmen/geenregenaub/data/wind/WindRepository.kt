package org.theharmen.geenregenaub.data.wind

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.theharmen.geenregenaub.data.FailureReason
import org.theharmen.geenregenaub.data.RelayConfig
import org.theharmen.geenregenaub.data.api.RainApiException
import org.theharmen.geenregenaub.domain.WindTimeline
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The wind on a regular latitude/longitude grid at one hour. Points run row by row from
 * [north] to [south], and [west] to [east] within a row; [u] is the eastward and [v] the
 * northward wind in m/s.
 */
class WindField(
    val time: Instant,
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double,
    val nx: Int,
    val ny: Int,
    val u: FloatArray,
    val v: FloatArray,
    /** Gusts in m/s at the same points; null when the relay sent none. */
    val gust: FloatArray? = null,
) {
    private val latStep = (north - south) / (ny - 1)
    private val lonStep = (east - west) / (nx - 1)

    fun contains(lat: Double, lon: Double): Boolean = lat in south..north && lon in west..east

    /**
     * The wind at [lat], [lon], bilinearly between the four grid points around it, written into
     * [out] as (u, v). False outside the grid.
     */
    fun sample(lat: Double, lon: Double, out: FloatArray): Boolean {
        if (!contains(lat, lon)) return false
        val fy = ((north - lat) / latStep).coerceIn(0.0, (ny - 1).toDouble())
        val fx = ((lon - west) / lonStep).coerceIn(0.0, (nx - 1).toDouble())
        val r0 = floor(fy).toInt().coerceAtMost(ny - 2)
        val c0 = floor(fx).toInt().coerceAtMost(nx - 2)
        val ty = (fy - r0).toFloat()
        val tx = (fx - c0).toFloat()
        val i00 = r0 * nx + c0
        val i01 = i00 + 1
        val i10 = i00 + nx
        val i11 = i10 + 1
        out[0] = lerp(lerp(u[i00], u[i01], tx), lerp(u[i10], u[i11], tx), ty)
        out[1] = lerp(lerp(v[i00], v[i01], tx), lerp(v[i10], v[i11], tx), ty)
        return true
    }

    /** Gusts in m/s at [lat], [lon], bilinearly; null outside the grid or without gusts. */
    fun sampleGust(lat: Double, lon: Double): Float? {
        val g = gust ?: return null
        if (!contains(lat, lon)) return null
        val fy = ((north - lat) / latStep).coerceIn(0.0, (ny - 1).toDouble())
        val fx = ((lon - west) / lonStep).coerceIn(0.0, (nx - 1).toDouble())
        val r0 = floor(fy).toInt().coerceAtMost(ny - 2)
        val c0 = floor(fx).toInt().coerceAtMost(nx - 2)
        val ty = (fy - r0).toFloat()
        val tx = (fx - c0).toFloat()
        val i00 = r0 * nx + c0
        return lerp(lerp(g[i00], g[i00 + 1], tx), lerp(g[i00 + nx], g[i00 + nx + 1], tx), ty)
    }

    /** Speed in m/s at grid point [row], [col]. */
    fun speedAt(row: Int, col: Int): Float {
        val i = row * nx + col
        return hypot(u[i], v[i])
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}

/** The wind at one place in one hour, for the timeline card. */
data class WindHour(
    val time: Instant,
    val speedKmh: Double,
    val gustKmh: Double?,
    /** Where the wind comes from, degrees. */
    val directionDegrees: Double,
)

data class WindForecast(
    val frames: List<WindField>,
    val attribution: String,
) {
    /** Hour by hour wind at [lat], [lon], from the same grid as the map; empty outside it. */
    fun timelineAt(lat: Double, lon: Double): List<WindHour> {
        val uv = FloatArray(2)
        return frames.mapNotNull { field ->
            if (!field.sample(lat, lon, uv)) return@mapNotNull null
            val u = uv[0].toDouble()
            val v = uv[1].toDouble()
            WindHour(
                time = field.time,
                speedKmh = WindTimeline.speedKmh(u, v),
                gustKmh = field.sampleGust(lat, lon)?.let { it * 3.6 },
                directionDegrees = WindTimeline.directionFrom(u, v),
            )
        }
    }

    /** The hour closest to [time]. */
    fun at(time: Instant): WindField = frames.minBy { kotlin.math.abs(it.time.epochSecond - time.epochSecond) }
}

/** The wind map's data from the relay (`GET /v1/wind`, see docs/api.md). */
interface WindRepository {
    val isAvailable: Boolean

    /** @throws RainApiException for an HTTP error, [IOException] for connection trouble. */
    suspend fun forecast(): WindForecast
}

internal class RelayWindRepository(private val baseUrl: String, private val secret: String) : WindRepository {
    override val isAvailable: Boolean get() = secret.isNotBlank()

    @Volatile private var cached: Pair<Long, WindForecast>? = null

    override suspend fun forecast(): WindForecast {
        val now = System.currentTimeMillis()
        cached?.let { (at, forecast) -> if (now - at < CACHE_MS) return forecast }
        val body = withContext(Dispatchers.IO) {
            val connection = URL("$baseUrl/v1/wind").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty(RelayConfig.SECRET_HEADER, secret)
                connection.setRequestProperty("Accept", "application/json")
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) throw RainApiException.forStatus(status)
                connection.inputStream.use { String(it.readBytes()) }
            } finally {
                connection.disconnect()
            }
        }
        val forecast = withContext(Dispatchers.Default) { parse(body) }
        cached = now to forecast
        return forecast
    }

    companion object {
        private const val CACHE_MS = 10 * 60 * 1000L
        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private data class Body(
            val bounds: Bounds,
            val nx: Int,
            val ny: Int,
            val frames: List<Frame>,
            val attribution: String = "Weather data: Open-Meteo.com, CC BY 4.0",
        )

        @Serializable
        private data class Bounds(val north: Double, val south: Double, val east: Double, val west: Double)

        @Serializable
        private data class Frame(val time: String, val u: List<Float>, val v: List<Float>, val gust: List<Float>? = null)

        /** Parses `GET /v1/wind`. Throws [RainApiException] when the body doesn't fit the contract. */
        internal fun parse(body: String): WindForecast = try {
            val b = json.decodeFromString(Body.serializer(), body)
            require(b.nx >= 2 && b.ny >= 2) { "grid too small" }
            require(b.frames.isNotEmpty()) { "no frames" }
            WindForecast(
                frames = b.frames.map { f ->
                    require(f.u.size == b.nx * b.ny && f.v.size == b.nx * b.ny) { "wrong number of values" }
                    WindField(
                        time = Instant.parse(f.time),
                        north = b.bounds.north,
                        south = b.bounds.south,
                        east = b.bounds.east,
                        west = b.bounds.west,
                        nx = b.nx,
                        ny = b.ny,
                        u = f.u.toFloatArray(),
                        gust = f.gust?.takeIf { it.size == b.nx * b.ny }?.toFloatArray(),
                        v = f.v.toFloatArray(),
                    )
                },
                attribution = b.attribution,
            )
        } catch (e: RuntimeException) {
            throw RainApiException(FailureReason.RELAY_UNAVAILABLE, "Unexpected wind response: ${e.message}")
        }
    }
}
