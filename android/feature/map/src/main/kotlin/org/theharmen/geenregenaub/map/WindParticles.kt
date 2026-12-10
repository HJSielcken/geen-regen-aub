package org.theharmen.geenregenaub.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.view.View
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.theharmen.geenregenaub.data.wind.WindField
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan
import kotlin.random.Random

/**
 * Windy-style moving wind streaks, drawn over the map. Each particle drifts with the wind at its
 * spot and leaves a fading trail; after a short life it starts again somewhere else.
 *
 * The view never takes touches, so the map under it pans and zooms as usual. The map's rotation
 * and tilt are off, so screen pixels follow Web Mercator linearly: two projected points per frame
 * are enough to turn any pixel back into a latitude and longitude without asking the map.
 */
internal class WindParticleView(context: Context) : View(context) {
    var map: MapLibreMap? = null
        set(value) {
            field = value
            invalidate()
        }
    /** The hour on show; while the timeline plays it changes under the streaks, which simply drift on. */
    var windField: WindField? = null
        set(value) {
            field = value
            invalidate()
        }
    var running: Boolean = false
        set(value) {
            field = value
            if (!value) clearTrails()
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private var trails: Bitmap? = null
    private var trailCanvas: Canvas? = null
    private val fade = Paint().apply {
        color = Color.argb(FADE_ALPHA, 0, 0, 0)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val streak = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255)
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val blit = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect()

    private var xs = FloatArray(0)
    private var ys = FloatArray(0)
    private var ages = IntArray(0)
    private var lines = FloatArray(0)
    private val sampled = FloatArray(2)
    private var lineCount = 0
    private val random = Random(42)

    // Screen = a * mercator + b, per axis; recomputed every frame.
    private var ax = 0.0
    private var bx = 0.0
    private var ay = 0.0
    private var by = 0.0
    private var lastAx = 0.0
    private var lastBx = 0.0
    private var lastBy = 0.0

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        trails?.recycle()
        trails = null
        trailCanvas = null
        if (w <= 0 || h <= 0) return
        val bitmap = Bitmap.createBitmap(
            max(1, (w * SCALE).roundToInt()),
            max(1, (h * SCALE).roundToInt()),
            Bitmap.Config.ARGB_8888,
        )
        trails = bitmap
        trailCanvas = Canvas(bitmap)
        val count = min(MAX_PARTICLES, (w.toFloat() * h / (density * density * AREA_PER_PARTICLE)).roundToInt())
        xs = FloatArray(count)
        ys = FloatArray(count)
        ages = IntArray(count)
        lines = FloatArray(count * 4)
        for (i in 0 until count) respawn(i, w, h, randomAge = true)
        streak.strokeWidth = STROKE_DP * density * SCALE
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        trails?.recycle()
        trails = null
        trailCanvas = null
    }

    override fun onDraw(canvas: Canvas) {
        val wind = windField
        val map = map
        val bitmap = trails
        val trailCanvas = trailCanvas
        if (!running || wind == null) return
        if (map == null || bitmap == null || trailCanvas == null || !updateProjection(map)) {
            // Not ready yet (no map or size); try again next frame.
            postInvalidateOnAnimation()
            return
        }
        // The map moved: old trails would sit in the wrong place.
        if (abs(ax - lastAx) > 1e-6 * abs(ax) || abs(bx - lastBx) > 0.5 || abs(by - lastBy) > 0.5) {
            bitmap.eraseColor(Color.TRANSPARENT)
            lastAx = ax
            lastBx = bx
            lastBy = by
        }
        step(wind)
        trailCanvas.drawPaint(fade)
        if (lineCount > 0) trailCanvas.drawLines(lines, 0, lineCount * 4, streak)
        dst.set(0, 0, width, height)
        canvas.drawBitmap(bitmap, null, dst, blit)
        postInvalidateOnAnimation()
    }

    private fun clearTrails() {
        trails?.eraseColor(Color.TRANSPARENT)
    }

    private fun updateProjection(map: MapLibreMap): Boolean {
        val a = map.projection.toScreenLocation(REF_A)
        val b = map.projection.toScreenLocation(REF_B)
        val dmx = mercX(REF_B.longitude) - mercX(REF_A.longitude)
        val dmy = mercY(REF_B.latitude) - mercY(REF_A.latitude)
        if (dmx == 0.0 || dmy == 0.0) return false
        ax = (b.x - a.x) / dmx
        bx = a.x - ax * mercX(REF_A.longitude)
        ay = (b.y - a.y) / dmy
        by = a.y - ay * mercY(REF_A.latitude)
        return ax.isFinite() && ay.isFinite() && ax != 0.0 && ay != 0.0
    }

    private fun step(wind: WindField) {
        val w = width
        val h = height
        // Pixels per frame for 1 m/s; streaks move at the same speed on screen at any zoom.
        val k = SPEED_DP * density
        var n = 0
        for (i in xs.indices) {
            val x = xs[i]
            val y = ys[i]
            val lon = (x - bx) / ax * 360.0 - 180.0
            val lat = latOf((y - by) / ay)
            if (ages[i] <= 0 || !wind.sample(lat, lon, sampled)) {
                respawn(i, w, h, randomAge = false)
                continue
            }
            val u = sampled[0]
            val v = sampled[1]
            val nx = x + u * k
            val ny = y - v * k
            val o = n * 4
            lines[o] = x * SCALE
            lines[o + 1] = y * SCALE
            lines[o + 2] = nx * SCALE
            lines[o + 3] = ny * SCALE
            n++
            // Calm air leaves no streak to speak of, so it just fades.
            if (hypot(u, v) < 0.3f || nx < 0 || ny < 0 || nx > w || ny > h) {
                ages[i] = 0
            } else {
                xs[i] = nx
                ys[i] = ny
                ages[i]--
            }
        }
        lineCount = n
    }

    private fun respawn(i: Int, w: Int, h: Int, randomAge: Boolean) {
        xs[i] = random.nextFloat() * w
        ys[i] = random.nextFloat() * h
        ages[i] = if (randomAge) random.nextInt(1, MAX_AGE) else random.nextInt(MIN_AGE, MAX_AGE)
    }

    private fun abs(d: Double) = kotlin.math.abs(d)

    companion object {
        /** The trails are drawn at this fraction of the screen's resolution, to keep it light. */
        private const val SCALE = 0.5f
        private const val FADE_ALPHA = 228
        private const val STROKE_DP = 1.6f
        private const val SPEED_DP = 0.09f
        private const val AREA_PER_PARTICLE = 260f
        private const val MAX_PARTICLES = 3000
        private const val MIN_AGE = 40
        private const val MAX_AGE = 110
        private val REF_A = LatLng(60.0, -20.0)
        private val REF_B = LatLng(40.0, 30.0)

        fun mercX(lon: Double) = (lon + 180.0) / 360.0
        fun mercY(lat: Double): Double {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return (1.0 - ln(tan(r) + 1.0 / kotlin.math.cos(r)) / PI) / 2.0
        }
        fun latOf(mercY: Double): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * mercY))))
    }
}
