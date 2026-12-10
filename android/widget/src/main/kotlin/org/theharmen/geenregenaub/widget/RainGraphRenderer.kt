package org.theharmen.geenregenaub.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import org.theharmen.geenregenaub.domain.Intensity
import org.theharmen.geenregenaub.domain.PrecipType
import org.theharmen.geenregenaub.domain.RainForecast
import org.theharmen.geenregenaub.domain.RainScale
import org.theharmen.geenregenaub.domain.SmoothCurve
import org.theharmen.geenregenaub.ui.theme.PrecipPalette
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the rain curve for the widget into a bitmap. Glance has no canvas, and a bitmap keeps
 * the graph sharp at any widget size. The shade follows intensity: light rain is a soft
 * tint, heavy rain is the full colour, in the radar map's classes ([PrecipPalette]). [rainColor] is
 * no longer used for the curve.
 */
internal object RainGraphRenderer {
    /** RemoteViews bitmaps travel over IPC; keep them well under the limit. */
    private const val MAX_WIDTH_PX = 1000
    private const val MAX_HEIGHT_PX = 400
    private const val POINTS = 25

    /** Labelled lines where matig and zwaar begin, with "licht" along the bottom. */
    class Guides(
        val lineColor: Int,
        val labelColor: Int,
        val light: String,
        val moderate: String,
        val heavy: String,
    )

    fun render(
        forecast: RainForecast,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        rainColor: Int,
        gridColor: Int,
        guides: Guides? = null,
    ): Bitmap {
        val scale = min(1f, min(MAX_WIDTH_PX.toFloat() / max(widthPx, 1), MAX_HEIGHT_PX.toFloat() / max(heightPx, 1)))
        val w = max(1, (widthPx * scale).toInt())
        val h = max(1, (heightPx * scale).toInt())
        val d = density * scale
        val bitmap = createBitmap(w, h)
        val canvas = Canvas(bitmap)

        val baselineHeight = max(0.75f, 0.5f * d)
        val chartBottom = h - baselineHeight
        // The curve and the guide lines run the full width; the labels sit on top of their lines.
        val chartRight = w.toFloat()
        if (guides != null) drawGuides(canvas, guides, chartRight, chartBottom, d)

        // Smooth area through one point per 5 minutes; dry steps sit on the baseline.
        val values = forecast.intensities.take(POINTS)
        if (values.size >= 2 && values.any { Intensity.of(it) != null }) {
            val step = chartRight / (values.size - 1)
            val xs = FloatArray(values.size) { it * step }
            val heights = FloatArray(values.size) { i ->
                val mm = values[i]
                if (Intensity.of(mm) == null) 0f else RainScale.fraction(mm) * chartBottom
            }
            val soft = SmoothCurve.soften(heights)
            val ys = FloatArray(values.size) { i -> chartBottom - soft[i] }
            val line = Path().apply {
                moveTo(xs[0], ys[0])
                for (seg in SmoothCurve.segments(xs, ys)) cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x, seg.y)
            }
            val area = Path(line).apply {
                lineTo(xs.last(), chartBottom)
                lineTo(xs.first(), chartBottom)
                close()
            }
            // Shade follows height: a soft tint for drizzle, the full colour for a downpour. Sleet,
            // snow and hail get their own colour, run by run.
            val shown = forecast.copy(
                intensities = values,
                types = forecast.types.take(values.size),
            )
            for ((type, run) in shown.typeRuns()) {
                // The radar map's own colour classes, each at the height where its class starts.
                val stops = PrecipPalette.thresholds.zip(palette(type))
                    .map { (mm, color) -> (1f - RainScale.fraction(mm)).coerceIn(0f, 1f) to color.toArgb() }
                    .sortedBy { it.first }
                val shader = LinearGradient(
                    0f, 0f, 0f, chartBottom,
                    stops.map { it.second }.toIntArray(),
                    stops.map { it.first }.toFloatArray(),
                    Shader.TileMode.CLAMP,
                )
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    this.shader = shader
                    alpha = 220
                }
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.5f, 2f * d)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    this.shader = shader
                }
                val left = if (run.first == 0) -step else xs[run.first] - step / 2
                val right = if (run.last == values.lastIndex) chartRight + step else xs[run.last] + step / 2
                canvas.save()
                canvas.clipRect(left, -step, right, chartBottom + step)
                canvas.drawPath(area, fill)
                canvas.drawPath(line, stroke)
                canvas.restore()
            }
        }

        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gridColor; style = Paint.Style.FILL }
        canvas.drawRect(0f, chartBottom, chartRight, h.toFloat(), base)
        return bitmap
    }

    private fun drawGuides(canvas: Canvas, guides: Guides, chartRight: Float, chartBottom: Float, d: Float) {
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = guides.lineColor
            strokeWidth = max(0.5f, 0.3f * d) // a hairline
            style = Paint.Style.STROKE
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(3 * d, 3 * d), 0f)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = guides.labelColor
            textSize = 10f * d
        }
        val textHeight = text.fontMetrics.let { it.descent - it.ascent }
        val yHeavy = chartBottom - RainScale.fraction(Intensity.HEAVY.minMmPerHour) * chartBottom
        val yModerate = chartBottom - RainScale.fraction(Intensity.MODERATE.minMmPerHour) * chartBottom
        canvas.drawLine(0f, yHeavy, chartRight, yHeavy, line)
        canvas.drawLine(0f, yModerate, chartRight, yModerate, line)

        // Each label sits just above its line at the right; in a low graph they are pushed apart.
        val half = textHeight / 2
        val gap = 2 * d
        val lightY = chartBottom - half - gap
        val moderateY = min(yModerate - half - gap, lightY - textHeight)
        val heavyY = max(half, min(yHeavy - half - gap, moderateY - textHeight))
        text.textAlign = Paint.Align.RIGHT
        // In line with the widget's text, clear of its rounded corner.
        val x = chartRight - 16 * d
        fun label(value: String, centreY: Float) {
            val baseline = centreY - (text.fontMetrics.ascent + text.fontMetrics.descent) / 2
            canvas.drawText(value, x, baseline, text)
        }
        label(guides.heavy, heavyY)
        label(guides.moderate, moderateY)
        label(guides.light, lightY)
    }

    private fun palette(type: PrecipType) = when (type) {
        PrecipType.RAIN -> PrecipPalette.rain
        PrecipType.SLEET -> PrecipPalette.sleet
        PrecipType.SNOW -> PrecipPalette.snow
        PrecipType.HAIL -> PrecipPalette.hail
    }
}
