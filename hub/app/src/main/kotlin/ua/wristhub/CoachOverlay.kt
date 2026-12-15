package ua.wristhub

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Coach mark over the whole window: dims everything except a rounded hole around the target and shows a bubble
 * (title, text, «n / N», «Пропустити» · «Детальніше →» · «Далі»/«Готово») below the hole, or above when it does not fit.
 * Touches outside the bubble are swallowed, so the guide is only driven by its own buttons (and Back, by the host).
 */
class CoachOverlay(private val a: Activity, private val ui: Ui) : FrameLayout(a) {
    var onNext: () -> Unit = {}
    var onSkip: () -> Unit = {}
    var onMore: (() -> Unit)? = null

    private val hole = RectF()
    private val dim = Paint().apply { color = Color.parseColor("#CC000000") }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(2).toFloat(); color = ui.accent }
    private val path = Path()
    private val bubble = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL; background = ui.round(ui.card, 18)
        setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(10)); elevation = ui.dp(8).toFloat()
        isClickable = true
    }

    init {
        setWillNotDraw(false)
        addView(bubble, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    val attached get() = parent != null

    fun attach() {
        if (!attached) (a.window.decorView as ViewGroup).addView(this, ViewGroup.LayoutParams(-1, -1))
    }

    fun dismiss() {
        (parent as? ViewGroup)?.removeView(this)
    }

    fun show(target: View, title: String, body: String, counter: String, last: Boolean) {
        attach()
        bubble.removeAllViews()
        bubble.addView(ui.label(counter, 12f, ui.muted))
        bubble.addView(ui.label(title, 17f, bold = true).apply { setPadding(0, ui.dp(2), 0, ui.dp(4)) })
        bubble.addView(ui.label(body, 14f).apply { setLineSpacing(0f, 1.15f) })
        val buttons = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, 0) }
        fun link(text: String, color: Int, click: () -> Unit) = ui.label(text, 14f, color).apply {
            setPadding(0, ui.dp(10), ui.dp(16), ui.dp(10)); setOnClickListener { click() }
        }
        if (!last) buttons.addView(link("Пропустити", ui.muted) { onSkip() })
        onMore?.let { more -> buttons.addView(link("Детальніше →", ui.text) { more() }) }
        buttons.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        buttons.addView(ui.pill(if (last) "Готово" else "Далі", true, 15f) { onNext() })
        bubble.addView(buttons)
        // Wait for this frame's layout (target may have just been scrolled or expanded).
        post { place(target) }
    }

    private fun place(target: View) {
        val me = IntArray(2).also { getLocationInWindow(it) }
        val t = IntArray(2).also { target.getLocationInWindow(it) }
        val pad = ui.dp(8).toFloat()
        hole.set(t[0] - me[0] - pad, t[1] - me[1] - pad, t[0] - me[0] + target.width + pad, t[1] - me[1] + target.height + pad)
        path.reset(); path.addRoundRect(hole, ui.dp(16).toFloat(), ui.dp(16).toFloat(), Path.Direction.CW)

        val bars = if (android.os.Build.VERSION.SDK_INT >= 30) rootWindowInsets?.getInsets(WindowInsets.Type.systemBars()) else null
        val top = (bars?.top ?: 0) + ui.dp(12); val bottom = height - (bars?.bottom ?: 0) - ui.dp(12)
        val side = ui.dp(16)
        bubble.measure(MeasureSpec.makeMeasureSpec(width - 2 * side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val h = bubble.measuredHeight
        val gap = ui.dp(12)
        val y = when {
            hole.bottom + gap + h <= bottom -> hole.bottom + gap
            hole.top - gap - h >= top -> hole.top - gap - h
            else -> (bottom - h).toFloat() // tall target: overlap its lower part rather than leave the screen
        }
        bubble.layoutParams = (bubble.layoutParams as LayoutParams).apply { leftMargin = side; rightMargin = side; topMargin = y.toInt() }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        c.save()
        c.clipOutPath(path)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        c.restore()
        c.drawPath(path, rim)
    }

    override fun onTouchEvent(e: MotionEvent?) = true
}
