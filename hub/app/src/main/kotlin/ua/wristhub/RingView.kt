package ua.wristhub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import ua.wristhub.core.svitlo.Screen
import ua.wristhub.core.svitlo.ScreenModel

/** Draws the 24-hour outage ring like the watch screen (viewport 360×360, 00:00 at the top, clockwise). */
object RingPainter {
    private val bulbPath = Path().apply {
        moveTo(180f, 112f); cubicTo(154f, 112f, 136f, 131f, 136f, 155f); cubicTo(136f, 171f, 145f, 181f, 153f, 190f)
        cubicTo(158f, 196f, 161f, 201f, 161f, 208f); lineTo(199f, 208f); cubicTo(199f, 201f, 202f, 196f, 207f, 190f)
        cubicTo(215f, 181f, 224f, 171f, 224f, 155f); cubicTo(224f, 131f, 206f, 112f, 180f, 112f); close()
    }

    private fun angle(min: Int) = min / 1440f * 360f - 90f
    private fun color(hex: String) = Color.parseColor(hex)

    fun draw(c: Canvas, size: Float, s: Screen) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.save(); c.scale(size / 360f, size / 360f)
        val oval = RectF(32f, 32f, 328f, 328f)
        p.style = Paint.Style.STROKE; p.strokeWidth = 22f; p.strokeCap = Paint.Cap.BUTT
        p.color = color(s.track); c.drawArc(oval, 0f, 360f, false, p)
        // Switching intervals («може не бути»): same colour, fine dashes across the full ring width.
        val dash = android.graphics.DashPathEffect(floatArrayOf(3f, 4f), 0f)
        s.arcs.forEach { a ->
            p.color = color(a.color); p.pathEffect = if (a.dashed) dash else null
            c.drawArc(oval, angle(a.from), (a.to - a.from) / 1440f * 360f, false, p)
        }
        p.pathEffect = null

        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = 17f; p.color = color("#8B95A1")
        listOf("00" to 0, "06" to 360, "12" to 720, "18" to 1080).forEach { (t, m) ->
            val r = Math.toRadians(angle(m).toDouble())
            c.drawText(t, (180 + 114 * Math.cos(r)).toFloat(), (180 + 114 * Math.sin(r)).toFloat() + 6f, p)
        }
        s.nowMin?.let { m ->
            val r = Math.toRadians(angle(m).toDouble()); val x = (180 + 148 * Math.cos(r)).toFloat(); val y = (180 + 148 * Math.sin(r)).toFloat()
            p.color = Color.BLACK; c.drawCircle(x, y, 15f, p); p.color = Color.WHITE; c.drawCircle(x, y, 10f, p)
        }
        val grey = color("#6B7684")
        when (s.bulb) {
            "on" -> {
                p.color = color("#24FFC940"); c.drawCircle(180f, 160f, 70f, p)
                p.color = color(ScreenModel.ON); c.drawPath(bulbPath, p); bars(c, p, p.color)
            }
            "off" -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = grey; c.drawPath(bulbPath, p)
                p.strokeCap = Paint.Cap.ROUND; c.drawLine(142f, 236f, 220f, 118f, p); bars(c, p, grey)
            }
            "none" -> {} // another day: no current state to show
            else -> {
                p.color = color("#2A2F36"); c.drawPath(bulbPath, p); bars(c, p, color("#4A525C"))
                p.color = color("#C9D1DA"); p.textSize = 52f; p.isFakeBoldText = true; c.drawText("?", 180f, 180f, p)
            }
        }
        p.style = Paint.Style.FILL; p.color = color(s.stateColor); p.textSize = 21f; p.isFakeBoldText = true
        if (s.bulb == "none") {
            // Centre text without a bulb: as big as fits inside the ring, clear of the hour marks.
            p.textSize = 30f
            while (p.textSize > 16f && p.measureText(s.stateText) > 190f) p.textSize -= 1f
            c.drawText(s.stateText, 180f, 190f, p)
        } else c.drawText(s.stateText, 180f, 268f, p)
        c.restore()
    }

    private fun bars(c: Canvas, p: Paint, color: Int) {
        p.style = Paint.Style.FILL; p.color = color
        c.drawRoundRect(RectF(162f, 214f, 198f, 222f), 4f, 4f, p); c.drawRoundRect(RectF(166f, 226f, 194f, 234f), 4f, 4f, p)
    }
}

class RingView(ctx: Context) : View(ctx) {
    var screen: Screen? = null
        set(v) { field = v; invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        val size = MeasureSpec.getSize(w)
        setMeasuredDimension(size, size)
    }

    override fun onDraw(c: Canvas) { screen?.let { RingPainter.draw(c, width.toFloat(), it) } }
}
