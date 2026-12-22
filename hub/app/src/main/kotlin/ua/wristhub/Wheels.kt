package ua.wristhub

import android.app.Activity
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker

/**
 * Odometer-style wheels, one per digit, at [initial]: rolling a wheel past 9 carries into the next; above them the value
 * and its difference from [previous] ([unit], e.g. «кВт·год», «км»), or [note] when given. Shared by «Бокси» and «Колеса».
 */
fun Ui.odometerWheels(a: Activity, initial: Long, previous: Long?, unit: String, digits: Int = 6,
                      note: ((value: Long) -> String?)? = null): Pair<View, () -> Long> {
    val diff = label("", 16f, text, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
    lateinit var wheels: List<NumberPicker>
    fun value() = wheels.fold(0L) { acc, w -> acc * 10 + w.value }
    fun showDiff() {
        val v = value()
        note?.invoke(v)?.let { diff.text = it; diff.setTextColor(muted); return }
        if (previous == null) { diff.text = ""; return }
        val d = v - previous
        diff.text = "$v · " + (if (d >= 0) "+$d" else "$d") + " $unit"
        diff.setTextColor(if (d < 0) warn else text)
    }
    fun carry(i: Int, step: Int) {
        if (i < 0) return
        val w = wheels[i]
        val nv = w.value + step
        w.value = (nv + 10) % 10
        if (nv > 9) carry(i - 1, 1) else if (nv < 0) carry(i - 1, -1)
    }
    var pow = 1L; repeat(digits - 1) { pow *= 10 }
    wheels = (0 until digits).map { i ->
        NumberPicker(a).apply {
            minValue = 0; maxValue = 9; wrapSelectorWheel = true
            var p = 1L; repeat(digits - 1 - i) { p *= 10 }
            value = ((initial / p) % 10).toInt()
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setOnValueChangedListener { _, old, new ->
                if (old == 9 && new == 0) carry(i - 1, 1) else if (old == 0 && new == 9) carry(i - 1, -1)
                showDiff()
            }
        }
    }
    val box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        addView(diff)
        addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0)
            wheels.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        })
    }
    showDiff()
    return box to { value() }
}

/** A pill sharing a row by weight: its text shrinks to fit instead of being cut (large system font, narrow phone). */
fun Button.fit(maxSp: Float): Button = apply {
    setPadding(dp(6), paddingTop, dp(6), paddingBottom)
    setAutoSizeTextTypeUniformWithConfiguration(9, maxSp.toInt().coerceAtLeast(10), 1, TypedValue.COMPLEX_UNIT_SP)
}

private fun View.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
