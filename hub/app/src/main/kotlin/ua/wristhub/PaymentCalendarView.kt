package ua.wristhub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** Payment calendar like GitHub contributions: a cell per day, the darker the green the bigger the payment. */
object PaymentCalendarPainter {
    private const val GREEN = 0x4CC38A
    private val months = listOf("с", "л", "б", "к", "т", "ч", "л", "с", "в", "ж", "л", "г")
    private val week = listOf("пн", "вт", "ср", "чт", "пт", "сб", "нд")

    sealed class Mode { data class Month(val ym: YearMonth) : Mode(); data class Years(val years: List<Int>) : Mode() }

    private fun level(kop: Long, max: Long): Int = when {
        kop <= 0 || max <= 0 -> 0
        kop * 4 <= max -> 1; kop * 2 <= max -> 2; kop * 4 <= max * 3 -> 3; else -> 4
    }
    private fun color(lv: Int) = if (lv == 0) Color.argb(28, 255, 255, 255) else (listOf(0, 90, 150, 205, 255)[lv] shl 24) or GREEN

    private fun cellOf(w: Float, mode: Mode, scale: Float): Float = when (mode) {
        is Mode.Month -> ((w - 6f * 6 * scale) / 7).coerceAtMost(36f * scale)
        is Mode.Years -> (w - 30f * scale) / 53f
    }

    fun height(w: Float, mode: Mode, scale: Float): Float {
        val cell = cellOf(w, mode, scale)
        return when (mode) {
            is Mode.Month -> 16f * scale + Math.ceil((mode.ym.atDay(1).dayOfWeek.value - 1 + mode.ym.lengthOfMonth()) / 7.0).toFloat() * (cell + 6f * scale)
            is Mode.Years -> 14f * scale + mode.years.size * (7 * cell + 12f * scale) - 10f * scale
        }
    }

    /** Draws and returns the cell of every day (for taps). */
    fun draw(c: Canvas, w: Float, mode: Mode, days: Map<String, Long>, scale: Float, muted: Int, highlight: String? = null, exact: Boolean = false): Map<String, RectF> {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cell = cellOf(w, mode, scale)
        val out = linkedMapOf<String, RectF>()
        p.textSize = 9.5f * scale; p.color = muted
        when (mode) {
            is Mode.Month -> {
                val gap = 6f * scale; val top = 16f * scale
                val max = days.filterKeys { it.startsWith(mode.ym.toString()) }.values.maxOrNull() ?: 0L
                p.textAlign = Paint.Align.CENTER
                week.forEachIndexed { i, d -> c.drawText(d, i * (cell + gap) + cell / 2, 11f * scale, p) }
                val first = mode.ym.atDay(1); val lead = first.dayOfWeek.value - 1
                for (d in 1..mode.ym.lengthOfMonth()) {
                    val idx = lead + d - 1; val col = idx % 7; val row = idx / 7
                    val r = RectF(col * (cell + gap), top + row * (cell + gap), col * (cell + gap) + cell, top + row * (cell + gap) + cell)
                    val iso = mode.ym.atDay(d).toString(); val kop = days[iso] ?: 0L
                    p.color = color(level(kop, max)); c.drawRoundRect(r, 4f * scale, 4f * scale, p)
                    p.color = if (kop > 0) Color.BLACK else muted; p.textSize = 10f * scale
                    c.drawText("$d", r.centerX(), r.top + 12f * scale, p)
                    if (kop > 0) {
                        // exact: whole hryvnias, shrunk to fit the cell — the days then add up to the month's sum.
                        val s = if (exact) Math.round(kop / 100.0).toString() else MoneyFmt.axis(kop / 100f)
                        p.textSize = 8.5f * scale; if (exact) while (p.measureText(s) > r.width() - 4f * scale && p.textSize > 6f * scale) p.textSize -= 0.5f * scale
                        c.drawText(s, r.centerX(), r.bottom - 5f * scale, p)
                    }
                    if (iso == highlight) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * scale; p.color = Color.WHITE; c.drawRoundRect(r, 4f * scale, 4f * scale, p); p.style = Paint.Style.FILL }
                    out[iso] = r
                }
            }
            is Mode.Years -> {
                val left = 30f * scale; val gap = cell * 0.18f
                val max = days.values.maxOrNull() ?: 0L
                var y0 = 14f * scale
                // month initials above the first year
                p.textAlign = Paint.Align.LEFT
                mode.years.firstOrNull()?.let { yr ->
                    for (m in 1..12) {
                        val col = weekCol(LocalDate.of(yr, m, 1))
                        c.drawText(months[m - 1], left + col * cell, 10f * scale, p)
                    }
                }
                mode.years.forEach { yr ->
                    p.color = muted; p.textAlign = Paint.Align.LEFT; p.textSize = 9.5f * scale
                    c.drawText("$yr", 0f, y0 + 4 * cell, p)
                    var d = LocalDate.of(yr, 1, 1)
                    while (d.year == yr) {
                        val col = weekCol(d); val row = d.dayOfWeek.value - 1
                        val r = RectF(left + col * cell + gap / 2, y0 + row * cell + gap / 2, left + (col + 1) * cell - gap / 2, y0 + (row + 1) * cell - gap / 2)
                        val iso = d.toString(); val kop = days[iso] ?: 0L
                        p.color = color(level(kop, max)); c.drawRoundRect(r, 1.5f * scale, 1.5f * scale, p)
                        if (highlight != null && iso.startsWith(highlight)) { p.style = Paint.Style.STROKE; p.strokeWidth = 1f * scale; p.color = Color.argb(150, 255, 255, 255); c.drawRect(r, p); p.style = Paint.Style.FILL }
                        out[iso] = r
                        d = d.plusDays(1)
                    }
                    y0 += 7 * cell + 12f * scale
                }
            }
        }
        return out
    }

    /** Week column of [d] within its year (week starts on Monday; the week holding 1 January is column 0). */
    private fun weekCol(d: LocalDate): Int {
        val jan1 = LocalDate.of(d.year, 1, 1)
        return (d.dayOfYear - 1 + (jan1.dayOfWeek.value - DayOfWeek.MONDAY.value)) / 7
    }
}

class PaymentCalendarView(ctx: Context) : View(ctx) {
    var mode: PaymentCalendarPainter.Mode = PaymentCalendarPainter.Mode.Years(emptyList()); set(v) { field = v; requestLayout(); invalidate() }
    var days: Map<String, Long> = emptyMap(); set(v) { field = v; invalidate() }
    var highlight: String? = null; set(v) { field = v; invalidate() }
    /** Whole hryvnias in the cells instead of «6k». */
    var exact = false; set(v) { field = v; invalidate() }
    var onDay: ((String) -> Unit)? = null
    private val density = ctx.resources.displayMetrics.density
    private var cells: Map<String, RectF> = emptyMap()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, Math.ceil(PaymentCalendarPainter.height(w.toFloat(), mode, density).toDouble()).toInt() + (4 * density).toInt())
    }

    override fun onDraw(c: Canvas) { cells = PaymentCalendarPainter.draw(c, width.toFloat(), mode, days, density, Color.parseColor("#9AA4AF"), highlight, exact) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) cells.entries.firstOrNull { it.value.contains(e.x, e.y) }?.let { performClick(); onDay?.invoke(it.key) }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
