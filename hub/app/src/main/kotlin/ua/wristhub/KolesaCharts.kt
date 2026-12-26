package ua.wristhub

import android.app.Activity
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import ua.wristhub.core.kolesa.Group
import ua.wristhub.core.kolesa.KDefaults
import ua.wristhub.core.kolesa.KFact
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.inUsd

/** «Колеса» charts shared by the home and the detail pages. */
object KCharts {
    val groupColor = mapOf(Group.USE to Color.parseColor("#4CC9F0"), Group.SERVICE to Color.parseColor("#FF7A1A"),
        Group.MANDATORY to Color.parseColor("#B388FF"), Group.OWNERSHIP to Color.parseColor("#8D99A6"))
    val capitalColor = Color.parseColor("#5B8DEF")

    /** Capital can be counted: a vehicle still owned with a purchase or «Купівля» records. */
    fun hasCapital(k: Kolesa, id: String?) = k.vehicles.filter { !it.sold && (id == null || it.id == id) }.any { v ->
        v.buyKop != null || v.buyUsdCents != null || k.records.any { it.vehicleId == v.id && it.catId == "buy" } }

    /** The fact chart: whole history by group (capital its own colour), clipped where one month dwarfs the rest. */
    fun fact(a: Activity, ui: Ui, k: Kolesa, id: String?, today: String, onTap: (String) -> Unit): View? {
        val withCap = k.withCapital && hasCapital(k, id)
        val ms = KFact.months(k, id, today, withCap)
        if (ms.isEmpty()) return null
        val clip = KFact.clipAt(ms.map { if (k.inUsd) it.total.usdCents else it.total.kop })
        val clipped = ArrayList<String>()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        box.addView(MonthBarsView(a).apply {
            money = true; highlight = today.substring(0, 7); yearLabels = ms.size > 24
            bars = ms.map { m ->
                val parts = Group.values().mapNotNull { g -> m.groups[g]?.let { groupColor.getValue(g) to KFmt.chart(k, it) } } +
                    listOfNotNull((capitalColor to KFmt.chart(k, m.capital)).takeIf { it.second > 0f })
                val total = parts.sumOf { it.second.toDouble() }.toFloat()
                val cap = clip?.let { KFmt.chartMinor(k, it) }
                if (cap != null && total > cap) { clipped += "${MonthBarsPainter.label(m.month)}: ${KFmt.money(k, m.total)}"; MonthBarsView.Bar(m.month, parts.map { it.first to it.second * cap / total }) }
                else MonthBarsView.Bar(m.month, parts)
            }
            this.onTap = onTap
        }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(6) })
        val present = Group.values().filter { g -> ms.any { it.groups[g] != null } }
        box.addView(ui.legend(a, present.map { LegendItem(groupColor.getValue(it), KDefaults.groupName.getValue(it).lowercase()) } +
            listOfNotNull(LegendItem(capitalColor, "капітальні").takeIf { ms.any { it.capital.kop != 0L || it.capital.usdCents != 0L } }),
            notes = clipped.map { "$it — стовпчик обрізано" } + listOf(KFmt.unit(k))))
        return box
    }

}
