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
    fun label(m: String, withYear: Boolean = true) = if (m.length != 7) m else YearMonth.parse(m).let { short[it.monthValue - 1] + if (withYear) " ${it.year % 100}" else "" }

    /** Draws into [w]×[h]; returns the x-range of each bar (for taps). [scale] multiplies text and strokes. */
    fun draw(c: Canvas, w0: Float, h: Float, bars: List<MonthBarsView.Bar>, share: Boolean, highlight: String?, scale: Float, muted: Int, yearLabels: Boolean = false,
             /** Running total on its own right-hand scale (an orange line over the bars). */ cum: List<Float>? = null,
             /** The average: a dashed line across the bars with its value. */ avg: Float? = null): List<Pair<Float, Float>> {
        if (bars.isEmpty()) return emptyList()
        val months = bars.map { it.month }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val labelH = 18f * scale; val topPad = 16f * scale; val left = 34f * scale
        val w = if (cum != null) w0 - 44f * scale else w0
        val plotH = h - labelH - topPad
        val totals = bars.map { b -> b.parts.sumOf { it.second.toDouble() }.toFloat() }
        val max = if (share) 100f else maxOf(totals.maxOrNull() ?: 0f, avg ?: 0f).coerceAtLeast(1f)
        // grid + axis labels
        p.textSize = 10f * scale; p.color = muted; p.textAlign = Paint.Align.RIGHT
        val ticks = if (share) listOf(0f, 50f, 100f) else listOf(0f, max / 2, max)
        ticks.forEach { t ->
            val y = topPad + plotH - t / max * plotH
            p.color = Color.argb(40, 255, 255, 255); p.strokeWidth = 1f * scale; c.drawLine(left, y, w, y, p)
            p.color = muted; c.drawText(if (share) "${t.toInt()}%" else MoneyFmt.axis(t), left - 4f * scale, y + 4f * scale, p)
        }
        val slot = (w - left) / bars.size
        val bw = (slot * 0.72f).coerceAtLeast(2f)
        val ranges = mutableListOf<Pair<Float, Float>>()
        // Labels are short numbers now («11», «26.1»): most bars get one; the overlap check below drops the rest.
        val every = when { slot >= 14f * scale -> 1; slot >= 8f * scale -> 2; else -> 3 }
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
        if (avg != null && avg > 0f && !share) {
            val y = topPad + plotH - avg / max * plotH
            p.color = Color.WHITE; p.alpha = 190; p.strokeWidth = 1.5f * scale; p.style = Paint.Style.STROKE
            p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * scale, 4f * scale), 0f)
            c.drawLine(left, y, w, y, p)
            p.pathEffect = null; p.style = Paint.Style.FILL; p.alpha = 255
            p.textSize = 10f * scale; p.textAlign = Paint.Align.RIGHT
            c.drawText("сер. " + MoneyFmt.axis(avg), w, y - 3f * scale, p)
        }
        if (cum != null && cum.size == bars.size) {
            val cmax = (cum.maxOrNull() ?: 0f).coerceAtLeast(1f)
            p.textSize = 10f * scale; p.textAlign = Paint.Align.LEFT; p.color = Color.parseColor("#FF7A1A")
            // The chart is in thousands: a running total past 1000 reads as «1,2 млн».
            fun k(t: Float) = if (t >= 1000f) "%.1f млн".format(java.util.Locale.ROOT, t / 1000f).replace('.', ',') else "${Math.round(t)}"
            listOf(0f, cmax / 2, cmax).forEach { t -> c.drawText(k(t), w + 4f * scale, topPad + plotH - t / cmax * plotH + 4f * scale, p) }
            p.style = Paint.Style.STROKE; p.strokeWidth = 2f * scale; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            val path = android.graphics.Path()
            cum.forEachIndexed { i, v -> val x = left + slot * i + slot / 2; val y = topPad + plotH - v / cmax * plotH; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            c.drawPath(path, p)
            p.style = Paint.Style.FILL
            cum.forEachIndexed { i, v -> c.drawCircle(left + slot * i + slot / 2, topPad + plotH - v / cmax * plotH, 2.2f * scale, p) }
        }
        // Month labels: the highlighted one always, others by step, never overlapping, kept inside the view.
        p.textSize = 9.5f * scale; p.textAlign = Paint.Align.LEFT
        fun span(i: Int): Pair<Float, Float> {
            val tw = p.measureText(ua.wristhub.core.MonthLabels.axis(months, i)); val cx = left + slot * i + slot / 2
            val x = (cx - tw / 2).coerceIn(left - 4f * scale, w - tw); return x to x + tw
        }
        val hi = bars.indexOfFirst { it.month == highlight }
        val taken = mutableListOf<Pair<Int, Pair<Float, Float>>>()
        if (hi >= 0) taken += hi to span(hi)
        val gap = (if (yearLabels) 2f else 6f) * scale
        bars.indices.filter { it != hi && it % every == 0 }.forEach { i ->
            val sp = span(i)
            if (taken.none { (_, t) -> sp.first < t.second + gap && sp.second > t.first - gap }) taken += i to sp
        }
        taken.forEach { (i, sp) ->
            p.color = if (i == hi) Color.WHITE else muted
            c.drawText(ua.wristhub.core.MonthLabels.axis(months, i), sp.first, h - 4f * scale, p)
        }
        return ranges
    }
}

/** One month's split: a horizontal bar per box (kWh), with the value and share at its end. */
object MonthSplitPainter {
    fun draw(c: Canvas, w: Float, h: Float, rows: List<Triple<String, Int, Float>>, scale: Float, muted: Int, money: Boolean = false, paid: List<Float>? = null) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val shown = rows
        if (shown.isEmpty()) return
        val total = shown.sumOf { it.third.toDouble() }.toFloat()
        val max = (shown.maxOf { it.third }).coerceAtLeast(paid?.maxOrNull() ?: 0f).coerceAtLeast(1f)
        val rowH = (h / shown.size).coerceAtMost(30f * scale)
        p.textSize = 11f * scale
        val nameW = shown.maxOf { p.measureText(it.first) } + 8f * scale
        val valW = p.measureText(if (paid != null) "0 000 ₴ · спл. 0 000" else if (money) "00 000 ₴ · 100%" else "000 кВт·год · 100%") + 6f * scale
        val barW = (w - nameW - valW).coerceAtLeast(10f)
        shown.forEachIndexed { i, (name, color, v) ->
            val cy = rowH * i + rowH / 2
            p.color = muted; p.textAlign = Paint.Align.LEFT
            c.drawText(name, 0f, cy + 4f * scale, p)
            p.color = Color.argb(30, 255, 255, 255)
            c.drawRoundRect(RectF(nameW, cy - rowH * 0.28f, nameW + barW, cy + rowH * 0.28f), 4f * scale, 4f * scale, p)
            p.color = color
            if (v > 0f) c.drawRoundRect(RectF(nameW, cy - rowH * 0.28f, nameW + barW * v / max, cy + rowH * 0.28f), 4f * scale, 4f * scale, p)
            val pv = paid?.getOrNull(i)
            if (pv != null && pv > 0f) { // what the box paid this month: a thin white bar under its charge
                p.color = Color.argb(235, 255, 255, 255)
                c.drawRoundRect(RectF(nameW, cy + rowH * 0.30f, nameW + barW * pv / max, cy + rowH * 0.30f + 3f * scale), 1.5f * scale, 1.5f * scale, p)
            }
            p.color = Color.WHITE
            val pct = if (total > 0) Math.round(v * 100 / total) else 0
            val text = if (paid != null) MoneyFmt.uah(v) + if (pv != null && pv > 0f) " · спл. " + MoneyFmt.axis(pv).let { if (pv < 1000f) "$it ₴" else it } else ""
                else (if (money) MoneyFmt.uah(v) else "${Math.round(v)} кВт·год") + " · $pct%"
            c.drawText(text, nameW + barW + 6f * scale, cy + 4f * scale, p)
        }
    }
}

/** Short money labels for charts: «12 480 ₴», axis «12k». */
object MoneyFmt {
    fun uah(v: Float): String = "%,d".format(java.util.Locale.ROOT, Math.round(v)).replace(',', '\u00A0') + "\u00A0₴"
    /** A big sum in ₴: «1,23 млн ₴», «616 тис ₴». */
    fun big(v: Float): String = when {
        Math.abs(v) >= 1_000_000f -> "%.2f млн ₴".format(java.util.Locale.ROOT, v / 1_000_000f).replace('.', ',')
        Math.abs(v) >= 10_000f -> "${Math.round(v / 1000f)} тис ₴"
        else -> uah(v)
    }

    /** A big sum in $: «$ 31,2 тис». */
    fun bigUsd(v: Float): String = when {
        Math.abs(v) >= 1_000_000f -> "$ " + "%.2f млн".format(java.util.Locale.ROOT, v / 1_000_000f).replace('.', ',')
        Math.abs(v) >= 1_000f -> "$ " + "%.1f тис".format(java.util.Locale.ROOT, v / 1000f).replace('.', ',')
        else -> "$ ${Math.round(v)}"
    }

    fun axis(v: Float): String = when {
        Math.abs(v) >= 10000f -> "${Math.round(v / 1000f)}k"
        Math.abs(v) >= 1000f -> "%.1fk".format(java.util.Locale.ROOT, v / 1000f).replace(".0k", "k").replace('.', ',')
        else -> "${Math.round(v)}"
    }
}

/** One box over time: running charges against running payments, the gap filled as debt (orange) or overpayment (green),
 *  a white ring where they meet («вийшли в нуль»). The last point is dashed when it is the open month's forecast. */
object CumulativePainter {
    private val debt = Color.parseColor("#FF9A52"); private val over = Color.parseColor("#4CC38A")
    fun draw(c: Canvas, w: Float, h: Float, cum: MonthBarsView.Cumulative, highlight: String?, scale: Float, muted: Int, yearLabels: Boolean): List<Pair<Float, Float>> {
        val n = cum.months.size
        if (n == 0) return emptyList()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val labelH = 18f * scale; val topPad = 22f * scale; val left = 34f * scale
        val plotH = h - labelH - topPad
        val hi0 = (cum.charged + cum.paid).maxOrNull()!!.coerceAtLeast(1f)
        val lo0 = if (cum.fromZero) 0f else (cum.charged + cum.paid).minOrNull()!!
        val pad = if (cum.fromZero) 0f else ((hi0 - lo0) * 0.08f).coerceAtLeast(1f)
        val lo = (lo0 - pad).coerceAtLeast(0f); val max = (hi0 + pad).coerceAtLeast(lo + 1f)
        p.textSize = 10f * scale; p.textAlign = Paint.Align.RIGHT
        listOf(lo, (lo + max) / 2, max).forEach { t ->
            val y = topPad + plotH - (t - lo) / (max - lo) * plotH
            p.color = Color.argb(40, 255, 255, 255); p.strokeWidth = 1f * scale; c.drawLine(left, y, w, y, p)
            p.color = muted; c.drawText(MoneyFmt.axis(t), left - 4f * scale, y + 4f * scale, p)
        }
        val slot = (w - left) / n
        fun x(i: Int) = left + slot * i + slot / 2
        fun y(v: Float) = topPad + plotH - (v - lo) / (max - lo) * plotH
        val ranges = (0 until n).map { (left + slot * it) to (left + slot * (it + 1)) }
        // highlighted month
        cum.months.indexOf(highlight).takeIf { it >= 0 }?.let { i ->
            p.color = Color.argb(50, 255, 255, 255); p.strokeWidth = slot.coerceAtMost(14f * scale); c.drawLine(x(i), topPad, x(i), topPad + plotH, p)
        }
        // gap between the lines, split where they cross
        val crossings = mutableListOf<Pair<Float, Float>>()
        fun quad(x0: Float, c0: Float, p0: Float, x1: Float, c1: Float, p1: Float, col: Int) {
            val path = android.graphics.Path().apply { moveTo(x0, y(c0)); lineTo(x1, y(c1)); lineTo(x1, y(p1)); lineTo(x0, y(p0)); close() }
            p.style = Paint.Style.FILL; p.color = col; p.alpha = 70; c.drawPath(path, p); p.alpha = 255
        }
        if (n == 1) {
            val d = cum.charged[0] - cum.paid[0]
            p.color = if (d > 0) debt else over; p.alpha = 70
            c.drawRect(x(0) - 4f * scale, y(maxOf(cum.charged[0], cum.paid[0])), x(0) + 4f * scale, y(minOf(cum.charged[0], cum.paid[0])), p); p.alpha = 255
        }
        for (i in 0 until n - 1) {
            val d0 = cum.charged[i] - cum.paid[i]; val d1 = cum.charged[i + 1] - cum.paid[i + 1]
            if (d0 == 0f && d1 == 0f) continue
            if (d0 * d1 >= 0f) quad(x(i), cum.charged[i], cum.paid[i], x(i + 1), cum.charged[i + 1], cum.paid[i + 1], if (d0 + d1 > 0) debt else over)
            else {
                val f = d0 / (d0 - d1)
                val xm = x(i) + (x(i + 1) - x(i)) * f; val vm = cum.charged[i] + (cum.charged[i + 1] - cum.charged[i]) * f
                quad(x(i), cum.charged[i], cum.paid[i], xm, vm, vm, if (d0 > 0) debt else over)
                quad(xm, vm, vm, x(i + 1), cum.charged[i + 1], cum.paid[i + 1], if (d1 > 0) debt else over)
                crossings += xm to y(vm)
            }
        }
        // lines: charged in the box colour, paid in white; the open month's segment dashed
        fun line(vs: List<Float>, col: Int, width: Float) {
            p.style = Paint.Style.STROKE; p.color = col; p.strokeWidth = width * scale; p.strokeCap = Paint.Cap.ROUND
            for (i in 0 until n - 1) {
                p.pathEffect = if (cum.lastIsForecast && i == n - 2) android.graphics.DashPathEffect(floatArrayOf(5f * scale, 4f * scale), 0f) else null
                c.drawLine(x(i), y(vs[i]), x(i + 1), y(vs[i + 1]), p)
            }
            p.pathEffect = null
            if (n == 1) { p.style = Paint.Style.FILL; c.drawCircle(x(0), y(vs[0]), 2.5f * scale, p) }
        }
        line(cum.paid, Color.argb(230, 255, 255, 255), 1.8f)
        line(cum.charged, cum.color, 2.5f)
        p.style = Paint.Style.STROKE; p.color = Color.WHITE; p.strokeWidth = 2f * scale
        crossings.forEach { (cx, cy) -> c.drawCircle(cx, cy, 4.5f * scale, p) }
        p.style = Paint.Style.FILL
        // headline: where the box stands at the end of the window
        val bal = cum.charged.last() - cum.paid.last()
        p.textSize = 11.5f * scale; p.textAlign = Paint.Align.LEFT
        p.color = if (bal > 0.5f) debt else if (bal < -0.5f) over else Color.WHITE
        val head = when { bal > 0.5f -> "борг " + MoneyFmt.uah(bal); bal < -0.5f -> "переплата " + MoneyFmt.uah(-bal); else -> "розраховано" }
        c.drawText(head, left, 13f * scale, p)
        p.color = muted
        val tail = (cum.title?.let { "$it · " } ?: "") + "нар. ${MoneyFmt.uah(cum.charged.last())} · спл. ${MoneyFmt.uah(cum.paid.last())}"
        p.textAlign = Paint.Align.RIGHT; c.drawText(tail, w, 13f * scale, p)
        // month labels by step
        p.textSize = 9.5f * scale; p.textAlign = Paint.Align.CENTER
        val every = maxOf(1, Math.ceil((p.measureText("26.10") + 8f * scale) / slot.toDouble()).toInt())
        cum.months.forEachIndexed { i, m ->
            if (i % every != 0 && m != highlight) return@forEachIndexed
            if (m != highlight && cum.months.indexOf(highlight).let { it >= 0 && Math.abs(it - i) < every }) return@forEachIndexed
            p.color = if (m == highlight) Color.WHITE else muted
            val tw = p.measureText(ua.wristhub.core.MonthLabels.axis(cum.months, i))
            c.drawText(ua.wristhub.core.MonthLabels.axis(cum.months, i), x(i).coerceIn(left + tw / 2 - 4f * scale, w - tw / 2), h - 4f * scale, p)
        }
        return ranges
    }
}

class MonthBarsView(ctx: Context) : View(ctx) {
    /** [parts]: (colour, kWh) per box, bottom-up. */
    data class Bar(val month: String, val parts: List<Pair<Int, Float>>)
    /** One box, ₴: running charges and payments per month (both already in hryvnias). */
    data class Cumulative(val months: List<String>, val charged: List<Float>, val paid: List<Float>, val color: Int, val lastIsForecast: Boolean,
        /** false: the y axis spans only this window's values (a year deep in a long debt stays readable). */ val fromZero: Boolean = true,
        /** A short name before the totals, e.g. «гараж». */ val title: String? = null)

    var bars: List<Bar> = emptyList(); set(v) { field = v; invalidate() }
    var share = false; set(v) { field = v; invalidate() }
    var highlight: String? = null; set(v) { field = v; invalidate() }
    var yearLabels = false; set(v) { field = v; invalidate() }
    var onTap: ((String) -> Unit)? = null
    var onSwipe: ((Int) -> Unit)? = null // +1 = swipe left (wider view), −1 = swipe right
    /** When set, draws one month's split (name, colour, kWh per box) instead of bars. */
    var split: List<Triple<String, Int, Float>>? = null; set(v) { field = v; invalidate() }
    var money = false; set(v) { field = v; invalidate() }
    /** ₴ month split: what each box paid in the month, in the order of [split]. */
    var splitPaid: List<Float>? = null; set(v) { field = v; invalidate() }
    /** When set, draws one box's running ₴ instead of bars. */
    var cumulative: Cumulative? = null; set(v) { field = v; invalidate() }
    /** Running total over the bars, on a right-hand scale. */
    var runningTotal: List<Float>? = null; set(v) { field = v; invalidate() }
    /** A dashed average line over the bars (same units as the bars). */
    var average: Float? = null; set(v) { field = v; invalidate() }
    private var downX = 0f; private var downY = 0f
    private var ranges: List<Pair<Float, Float>> = emptyList()
    private val density = ctx.resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val sp = split
        if (sp != null) { MonthSplitPainter.draw(c, width.toFloat(), height.toFloat(), sp, density, Color.parseColor("#9AA4AF"), money, splitPaid); ranges = emptyList(); return }
        val cu = cumulative
        if (cu != null) { ranges = CumulativePainter.draw(c, width.toFloat(), height.toFloat(), cu, highlight, density, Color.parseColor("#9AA4AF"), yearLabels); return }
        ranges = MonthBarsPainter.draw(c, width.toFloat(), height.toFloat(), bars, share, highlight, density, Color.parseColor("#9AA4AF"), yearLabels, runningTotal, average)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
            // A horizontal drag is ours: keep the page from scrolling while swiping years.
            MotionEvent.ACTION_MOVE -> if (Math.abs(e.x - downX) > 16 * density && Math.abs(e.x - downX) > Math.abs(e.y - downY)) parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX
                if (Math.abs(dx) > 48 * density && Math.abs(dx) > Math.abs(e.y - downY)) onSwipe?.invoke(if (dx < 0) 1 else -1)
                else {
                    val i = ranges.indexOfFirst { e.x >= it.first && e.x < it.second }
                    val months = cumulative?.months ?: bars.map { it.month }
                    if (i >= 0 && (cumulative != null || bars[i].parts.any { it.second > 0f })) { performClick(); onTap?.invoke(months[i]) }
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
