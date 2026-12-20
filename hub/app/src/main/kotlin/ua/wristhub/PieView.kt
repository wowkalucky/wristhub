package ua.wristhub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** A donut of shares (₴ by category): the biggest slices in colour, the rest as one grey «інше»; the total in the middle. */
class PieView(ctx: Context) : View(ctx) {
    data class Slice(val name: String, val value: Float, val color: Int)

    var slices: List<Slice> = emptyList(); set(v) { field = v; invalidate() }
    var center: String = ""; set(v) { field = v; invalidate() }
    private val density = ctx.resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val total = slices.sumOf { it.value.toDouble() }.toFloat()
        if (total <= 0f) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val size = minOf(width, height).toFloat(); val stroke = size * 0.18f
        val box = RectF((width - size) / 2 + stroke / 2, (height - size) / 2 + stroke / 2, (width + size) / 2 - stroke / 2, (height + size) / 2 - stroke / 2)
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke
        var a = -90f
        slices.forEach { s ->
            val sweep = s.value / total * 360f
            p.color = s.color; c.drawArc(box, a, (sweep - 0.8f).coerceAtLeast(0.5f), false, p)
            a += sweep
        }
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.textSize = 12.5f * density; p.isFakeBoldText = true
        c.drawText(center, width / 2f, height / 2f + 5f * density, p)
    }

    companion object {
        val palette = listOf("#FFC940", "#FF7A1A", "#4CC38A", "#4EA8DE", "#B48EF0", "#E5484D").map(Color::parseColor)
        val other = Color.parseColor("#5C6670")

        /** Top [n] by value in the palette's colours, the rest as «інше». */
        fun of(values: List<Pair<String, Float>>, n: Int = 6): List<Slice> {
            val sorted = values.filter { it.second > 0f }.sortedByDescending { it.second }
            val top = sorted.take(n).mapIndexed { i, (name, v) -> Slice(name, v, palette[i % palette.size]) }
            val rest = sorted.drop(n).sumOf { it.second.toDouble() }.toFloat()
            return if (rest > 0f) top + Slice("інше", rest, other) else top
        }
    }
}
