package ua.wristhub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Line series by month (a null — a gap): the rolling kilometre, consumption per 100 km. */
class LinesView(ctx: Context) : View(ctx) {
    data class Series(val color: Int, val values: List<Float?>)

    var months: List<String> = emptyList(); set(v) { field = v; invalidate() }
    var series: List<Series> = emptyList(); set(v) { field = v; invalidate() }
    /** How the y labels read, e.g. «1,62». */
    var format: (Float) -> String = { Fmt.dec(it.toDouble(), 2) }

    private val d = ctx.resources.displayMetrics.density
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A414A"); strokeWidth = 1f * ctx.resources.displayMetrics.density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9AA4AF"); textSize = 10f * ctx.resources.displayMetrics.density }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * ctx.resources.displayMetrics.density; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val all = series.flatMap { it.values }.filterNotNull()
        if (months.isEmpty() || all.isEmpty()) return
        val lo = all.min().let { if (it == all.max()) it * 0.9f else it }; val hi = all.max().let { if (it == lo) it * 1.1f + 0.01f else it }
        val left = maxOf(text.measureText(format(hi)), text.measureText(format(lo))) + 6 * d
        val top = 8 * d; val bottom = height - 16 * d
        val n = months.size
        fun x(i: Int) = left + if (n == 1) (width - left) / 2 else (width - left - 6 * d) * i / (n - 1)
        fun y(v: Float) = bottom - (v - lo) / (hi - lo) * (bottom - top)
        listOf(lo, (lo + hi) / 2, hi).forEach { v -> c.drawLine(left, y(v), width.toFloat(), y(v), axis); c.drawText(format(v), 0f, y(v) + 4 * d, text) }
        val step = maxOf(1, n / 6)
        months.forEachIndexed { i, m -> if (i % step == 0 || i == n - 1) { val l = ua.wristhub.core.MonthLabels.axis(months, i); val w = text.measureText(l); c.drawText(l, (x(i) - w / 2).coerceIn(left - 6 * d, width - w), height - 2 * d, text) } }
        series.forEach { s ->
            line.color = s.color; dot.color = s.color
            val p = Path(); var open = false
            s.values.forEachIndexed { i, v ->
                if (v == null) { open = false; return@forEachIndexed }
                if (!open) { p.moveTo(x(i), y(v)); open = true } else p.lineTo(x(i), y(v))
                c.drawCircle(x(i), y(v), 2.5f * d, dot)
            }
            c.drawPath(p, line)
        }
    }
}
