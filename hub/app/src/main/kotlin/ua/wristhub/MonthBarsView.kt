package ua.wristhub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.time.YearMonth

/** Stacked bars per month (kWh by box, or shares). Shared by the «Бокси» screen and its PNG report. */
object MonthBarsPainter {
    private val short = listOf("січ", "лют", "бер", "кві", "тра", "чер", "лип", "сер", "вер", "жов", "лис", "гру")
    fun label(m: String) = YearMonth.parse(m).let { "${short[it.monthValue - 1]} ${it.year % 100}" }

    /** Draws into [w]×[h]; returns the x-range of each bar (for taps). [scale] multiplies text and strokes. */
    fun draw(c: Canvas, w: Float, h: Float, bars: List<MonthBarsView.Bar>, share: Boolean, highlight: String?, scale: Float, muted: Int): List<Pair<Float, Float>> {
        if (bars.isEmpty()) return emptyList()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val labelH = 18f * scale; val topPad = 16f * scale; val left = 34f * scale
        val plotH = h - labelH - topPad
        val totals = bars.map { b -> b.parts.sumOf { it.second.toDouble() }.toFloat() }
        val max = if (share) 100f else (totals.maxOrNull() ?: 0f).coerceAtLeast(1f)
        // grid + axis labels
        p.textSize = 10f * scale; p.color = muted; p.textAlign = Paint.Align.RIGHT
        val ticks = if (share) listOf(0f, 50f, 100f) else listOf(0f, max / 2, max)
        ticks.forEach { t ->
            val y = topPad + plotH - t / max * plotH
            p.color = Color.argb(40, 255, 255, 255); p.strokeWidth = 1f * scale; c.drawLine(left, y, w, y, p)
            p.color = muted; c.drawText(if (share) "${t.toInt()}%" else "${Math.round(t)}", left - 4f * scale, y + 4f * scale, p)
        }
        val slot = (w - left) / bars.size
        val bw = (slot * 0.72f).coerceAtLeast(2f)
        val ranges = mutableListOf<Pair<Float, Float>>()
        val every = when { slot >= 34f * scale -> 1; slot >= 17f * scale -> 2; slot >= 11f * scale -> 3; else -> 6 }
        bars.forEachIndexed { i, b ->
            val x0 = left + slot * i + (slot - bw) / 2
            ranges += (left + slot * i) to (left + slot * (i + 1))
            val dim = highlight != null && b.month != highlight
            var y = topPad + plotH
            val tot = totals[i]
            b.parts.forEach { (color, v) ->
                if (v <= 0f) return@forEach
                val hh = (if (share) (if (tot > 0) v / tot * 100f else 0f) else v) / max * plotH
                p.color = color; p.alpha = if (dim) 200 else 255
                c.drawRect(RectF(x0, y - hh, x0 + bw, y), p)
                y -= hh
            }
            p.alpha = 255
            if (b.month == highlight) {
                p.style = Paint.Style.STROKE; p.color = Color.WHITE; p.strokeWidth = 1.5f * scale
                c.drawRect(RectF(x0 - 1.5f * scale, topPad + plotH - (if (share) plotH else tot / max * plotH) - 1.5f * scale, x0 + bw + 1.5f * scale, topPad + plotH), p)
                p.style = Paint.Style.FILL
            }
        }
        // Month labels: the highlighted one always, others by step, never overlapping, kept inside the view.
        p.textSize = 9.5f * scale; p.textAlign = Paint.Align.LEFT
        fun span(i: Int): Pair<Float, Float> {
            val tw = p.measureText(label(bars[i].month)); val cx = left + slot * i + slot / 2
            val x = (cx - tw / 2).coerceIn(left - 4f * scale, w - tw); return x to x + tw
        }
        val hi = bars.indexOfFirst { it.month == highlight }
        val taken = mutableListOf<Pair<Int, Pair<Float, Float>>>()
        if (hi >= 0) taken += hi to span(hi)
        val gap = 6f * scale
        bars.indices.filter { it != hi && it % every == 0 }.forEach { i ->
            val sp = span(i)
            if (taken.none { (_, t) -> sp.first < t.second + gap && sp.second > t.first - gap }) taken += i to sp
        }
        taken.forEach { (i, sp) ->
            p.color = if (i == hi) Color.WHITE else muted
            c.drawText(label(bars[i].month), sp.first, h - 4f * scale, p)
        }
        return ranges
    }
}

class MonthBarsView(ctx: Context) : View(ctx) {
    /** [parts]: (colour, kWh) per box, bottom-up. */
    data class Bar(val month: String, val parts: List<Pair<Int, Float>>)

    var bars: List<Bar> = emptyList(); set(v) { field = v; invalidate() }
    var share = false; set(v) { field = v; invalidate() }
    var highlight: String? = null; set(v) { field = v; invalidate() }
    var onTap: ((String) -> Unit)? = null
    private var ranges: List<Pair<Float, Float>> = emptyList()
    private val density = ctx.resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        ranges = MonthBarsPainter.draw(c, width.toFloat(), height.toFloat(), bars, share, highlight, density, Color.parseColor("#9AA4AF"))
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val i = ranges.indexOfFirst { e.x >= it.first && e.x < it.second }
            if (i >= 0) { performClick(); onTap?.invoke(bars[i].month) }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
