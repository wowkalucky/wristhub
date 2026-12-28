package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KPeriod

/** The period chips of «Кошелі»: 12 months, the years with data, «Свій…» (from a month to a month). */
object KoshPeriod {
    private fun mm(m: String?) = m?.let { "${it.substring(5)}.${it.take(4)}" } ?: ""

    fun label(p: KPeriod) = when (p.kind) {
        KPeriod.Kind.LAST12 -> "останні 12 міс"
        KPeriod.Kind.YEAR -> "${p.year} рік"
        KPeriod.Kind.CUSTOM -> "${mm(p.from)} – ${mm(p.to)}"
    }

    /** True when «this month» belongs to the period (12 months, or the current year). */
    fun hasNow(p: KPeriod, today: String) = p.kind == KPeriod.Kind.LAST12 || (p.kind == KPeriod.Kind.YEAR && p.year == today.take(4).toInt()) ||
        (p.kind == KPeriod.Kind.CUSTOM && maxOf(p.from ?: "", p.to ?: "") >= today.take(7))

    fun bar(a: Activity, ui: Ui, store: KoshelStore, years: List<Int>, dataMonths: List<String>, onChange: () -> Unit): View {
        val cur = store.period
        return android.widget.HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(10), 0, 0)
                fun chip(text: String, on: Boolean, tap: () -> Unit) = addView(ui.pill(text, on, 14f) { tap() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                chip("12 міс", cur.kind == KPeriod.Kind.LAST12) { store.period = KPeriod.LAST12; onChange() }
                // A year with no full month yet (January) would show nothing: its chip waits for February.
                val now = KoshelStore.today().toString()
                years.filter { it != now.take(4).toInt() || now.substring(5, 7) != "01" }.forEach { y -> chip("$y", cur.kind == KPeriod.Kind.YEAR && cur.year == y) { store.period = KPeriod.year(y); onChange() } }
                chip(if (cur.kind == KPeriod.Kind.CUSTOM) label(cur) else "Свій…", cur.kind == KPeriod.Kind.CUSTOM) { custom(a, store, dataMonths, onChange) }
            })
        }
    }

    private fun custom(a: Activity, store: KoshelStore, dataMonths: List<String>, onChange: () -> Unit) {
        val ms = dataMonths.distinct().sortedDescending()
        if (ms.isEmpty()) return
        val names = ms.map { mm(it) }.toTypedArray()
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("З якого місяця").setItems(names) { _, i ->
            val from = ms[i]
            val after = ms.filter { it >= from }
            AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("По який місяць").setItems(after.map { mm(it) }.toTypedArray()) { _, j ->
                store.period = KPeriod.custom(from, after[j]); onChange()
            }.showStyled()
        }.showStyled()
    }
}
