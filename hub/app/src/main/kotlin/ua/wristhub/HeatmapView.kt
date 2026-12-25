package ua.wristhub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * A grid of cells coloured by value (darker — more): the expected quarter (7 days × 13 weeks), mileage (12 months × years).
 * [rows] — row by row, a null cell is not drawn; [rowLabels] at the left, [colLabels] above (empty strings — none).
 */
class HeatmapView(ctx: Context) : View(ctx) {
    enum class State { NORMAL, OUTLINE, WARN, MUTED, UNKNOWN }
    data class Cell(val value: Float, val state: State = State.NORMAL)

    var rows: List<List<Cell?>> = emptyList(); set(v) { field = v; requestLayout(); invalidate() }
    var rowLabels: List<String> = emptyList(); set(v) { field = v; invalidate() }
    var colLabels: List<String> = emptyList(); set(v) { field = v; invalidate() }
    var color: Int = Color.parseColor("#FF9F43")
    var warn: Int = Color.parseColor("#FF6B6B")
    var onTap: ((row: Int, col: Int) -> Unit)? = null

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * ctx.resources.displayMetrics.density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9AA4AF"); textSize = 10f * ctx.resources.displayMetrics.density }
    private var cell = 0f; private var left = 0f; private var top = 0f
    private val gap get() = 3f * d

    private fun cols() = rows.maxOfOrNull { it.size } ?: 0
    private fun labelW() = if (rowLabels.any { it.isNotEmpty() }) rowLabels.maxOf { text.measureText(it) } + 6f * d else 0f
    private fun labelH() = if (colLabels.any { it.isNotEmpty() }) text.textSize + 4f * d else 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val c = cols().coerceAtLeast(1)
        val size = ((w - labelW()) / c).coerceAtMost(28f * d)
        setMeasuredDimension(w, (labelH() + size * rows.size).toInt() + 1)
    }

    override fun onDraw(cv: Canvas) {
        val c = cols(); if (c == 0) return
        left = labelW(); top = labelH()
        cell = ((width - left) / c).coerceAtMost(28f * d)
        val max = rows.flatten().filterNotNull().filter { it.state == State.NORMAL || it.state == State.WARN }.maxOfOrNull { it.value }?.takeIf { it > 0f } ?: 1f
        colLabels.forEachIndexed { j, s -> if (s.isNotEmpty()) cv.drawText(s, left + j * cell, top - 4f * d, text) }
        rows.forEachIndexed { i, row ->
            rowLabels.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { cv.drawText(it, 0f, top + i * cell + cell * 0.7f, text) }
            row.forEachIndexed { j, x ->
                x ?: return@forEachIndexed
                val r = RectF(left + j * cell, top + i * cell, left + (j + 1) * cell - gap, top + (i + 1) * cell - gap)
                when (x.state) {
                    State.UNKNOWN -> { fill.color = Color.parseColor("#2A3038"); cv.drawRoundRect(r, 3 * d, 3 * d, fill) }
                    State.MUTED -> { fill.color = Color.parseColor("#1E2329"); cv.drawRoundRect(r, 3 * d, 3 * d, fill) }
                    State.OUTLINE -> { fill.color = Color.parseColor("#2A3038"); cv.drawRoundRect(r, 3 * d, 3 * d, fill); stroke.color = color; cv.drawRoundRect(r, 3 * d, 3 * d, stroke) }
                    State.WARN -> { fill.color = warn; cv.drawRoundRect(r, 3 * d, 3 * d, fill) }
                    State.NORMAL -> {
                        val t = (x.value / max).coerceIn(0f, 1f)
                        fill.color = if (x.value <= 0f) Color.parseColor("#2A3038") else Color.argb((60 + 195 * t).toInt(), Color.red(color), Color.green(color), Color.blue(color))
                        cv.drawRoundRect(r, 3 * d, 3 * d, fill)
                    }
                }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP && cell > 0f) {
            val j = ((e.x - left) / cell).toInt(); val i = ((e.y - top) / cell).toInt()
            if (i in rows.indices && j >= 0 && j < rows[i].size && rows[i][j] != null) { performClick(); onTap?.invoke(i, j) }
            else performClick()
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
