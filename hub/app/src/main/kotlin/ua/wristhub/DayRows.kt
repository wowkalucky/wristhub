package ua.wristhub

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.svitlo.DayPlan
import ua.wristhub.core.svitlo.PowerState

/** The rows of one day (outage time, hours off, hours of light) — shared by the «Світло» screen and its help. */
class DayRows(private val a: Activity, private val ui: Ui) {
    /** One day as rows: outage time (+ switching tail), its hours, and power hours until the next one. Past rows dimmed. */
    fun render(box: LinearLayout, date: java.time.LocalDate, days: List<ua.wristhub.core.svitlo.Day>?, nowMin: Int?, stale: Boolean) {
        box.removeAllViews()
        val day = days?.firstOrNull { it.date == date.toString() }
        val head = "%02d.%02d".format(date.dayOfMonth, date.monthValue)
        when {
            days != null && days.isEmpty() -> box.addView(ui.label("$head · графіків відключень не публікують", 15f, ui.ok))
            day == null -> box.addView(ui.label("$head · розкладу ще немає", 15f, ui.muted))
            day.outages.isEmpty() -> box.addView(ui.label("$head · відключень не заплановано", 15f, ui.ok))
            else -> {
                val rows = DayPlan.rows(day.outages, day.maybe)
                box.addView(ui.label("$head · без світла ${DayPlan.hours(rows.sumOf { it.offMinutes })} год", 14f, ui.muted))
                rows.forEach { r ->
                    val past = nowMin != null && r.tailTo <= nowMin
                    val row = LinearLayout(a).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                        alpha = if (past) 0.4f else 1f
                    }
                    row.addView(ui.label("", 18f, ui.accent, bold = true).apply {
                        // Switching tail («може не бути»): small «⋯13:00» after the certain end.
                        val main = "${PowerState.hhmm(r.outage.from)} – ${PowerState.hhmm(r.outage.to)}"
                        text = if (r.tailTo == r.outage.to) main else android.text.SpannableString("$main ⋯${PowerState.hhmm(r.tailTo)}").apply {
                            setSpan(android.text.style.RelativeSizeSpan(0.62f), main.length, length, 0)
                            setSpan(android.text.style.ForegroundColorSpan(ui.warn), main.length, length, 0)
                        }
                        maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(12, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP) // narrow phones: shrink, never wrap
                    }, LinearLayout.LayoutParams(0, ui.dp(26), 1f))
                    row.addView(hoursCell(R.drawable.ic_bulb_off, DayPlan.hours(r.offMinutes), Color.parseColor("#FF5A4F"), plusSlot = false, plus = false))
                    row.addView(if (r.lightMinutes > 0) hoursCell(R.drawable.ic_bulb_on, DayPlan.hours(r.lightMinutes), ui.ok, plusSlot = true, plus = r.openEnded)
                        else hoursCell(null, "", ui.ok, plusSlot = true, plus = false))
                    box.addView(row)
                }
            }
        }
        if (stale && day != null) box.addView(ui.label("дані застарілі — може змінитися", 13f, ui.warn).apply { setPadding(0, ui.dp(6), 0, 0) })
    }

    /**
     * Fixed-width cell: bulb + hours, right-aligned with tabular digits so columns line up for any value
     * ("2.0", "13.5"). The power column keeps a slot for "+" in every row, so the digits never shift.
     */
    private fun hoursCell(icon: Int?, text: String, color: Int, plusSlot: Boolean, plus: Boolean) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ui.dp(if (plusSlot) 84 else 72), -2)
        if (icon != null) addView(android.widget.ImageView(a).apply { setImageResource(icon) },
            LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { rightMargin = ui.dp(4) })
        addView(ui.label(text, 16f, color, bold = true).apply { fontFeatureSettings = "tnum"; maxLines = 1 })
        if (plusSlot) addView(ui.label(if (plus) "+" else "", 16f, color, bold = true).apply { gravity = Gravity.START },
            LinearLayout.LayoutParams(ui.dp(12), -2))
    }

}
