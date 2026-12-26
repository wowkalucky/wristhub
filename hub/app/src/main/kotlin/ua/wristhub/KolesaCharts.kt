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
                if (cap != null && total > cap) { clipped += "${ua.wristhub.core.MonthLabels.axis(listOf(m.month), 0)}: ${KFmt.money(k, m.total)}"; MonthBarsView.Bar(m.month, parts.map { it.first to it.second * cap / total }) }
                else MonthBarsView.Bar(m.month, parts)
            }
            this.onTap = onTap
        }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(6) })
        val present = Group.values().filter { g -> ms.any { it.groups[g] != null } }
        // Legend in one column, the month's highlights beside it.
        val num = { x: ua.wristhub.core.kolesa.SumUsd -> if (k.inUsd) x.usdCents else x.kop }
        val maxM = ms.maxByOrNull { num(it.total) }
        val last12 = ms.filter { it.month < today.substring(0, 7) }.takeLast(12)
        val sum12 = last12.fold(ua.wristhub.core.kolesa.SumUsd(0, 0, 0)) { acc, m -> val t = m.total; ua.wristhub.core.kolesa.SumUsd(acc.kop + t.kop, acc.usdCents + t.usdCents, acc.noRate + t.noRate) }
        val avg = KFact.header(k, id, today).avg12
        box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
            addView(ui.legend(a, present.map { LegendItem(groupColor.getValue(it), KDefaults.groupName.getValue(it).lowercase()) } +
                listOfNotNull(LegendItem(capitalColor, "капітальні").takeIf { ms.any { it.capital.kop != 0L || it.capital.usdCents != 0L } }),
                columns = 1, notes = listOf(KFmt.unit(k))), LinearLayout.LayoutParams(0, -2, 1f))
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; setPadding(ui.dp(8), ui.dp(6), 0, 0)
                fun hl(big: String, small: String) { addView(ui.label(big, 15f, ui.accent, bold = true)); addView(ui.label(small, 12f, ui.muted)) }
                maxM?.let { hl(KFmt.money(k, it.total), "найбільший · ${ua.wristhub.core.MonthLabels.axis(listOf(it.month), 0)}") }
                avg?.let { hl(KFmt.money(k, it) + "/міс", "середнє, без капітальних") }
                if (last12.isNotEmpty()) hl(KFmt.money(k, sum12), "за ${last12.size} міс.")
                clipped.forEach { addView(ui.label("$it — стовпчик обрізано", 11.5f, ui.muted)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        return box
    }


    /**
     * The panel: mileage (total, own since the purchase, km a day this month and over all time) and the kilometre's price
     * (clean, full, capital). Big numbers bold orange; [onMileage]/[onKm] — where a tap on each side leads (null — nowhere).
     */
    fun panel(a: Activity, ui: Ui, store: KolesaStore, k: Kolesa, v: ua.wristhub.core.kolesa.Vehicle, today: String,
              onMileage: (() -> Unit)?, onKm: (() -> Unit)?, redraw: () -> Unit): View {
        val t = today
        val M = ua.wristhub.core.kolesa.Mileage; val X = ua.wristhub.core.kolesa.Metrics
        val odo = M.at(k, v.id, t, t)
        val start = v.buyKm ?: M.points(k, v.id).firstOrNull()?.second
        val since = v.boughtOn ?: M.points(k, v.id).firstOrNull()?.first
        val days = since?.let { java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(it), java.time.LocalDate.parse(t)) }
        val life = if (odo != null && start != null && days != null && days >= 14) (odo - start).toDouble() / days else null
        val month = M.monthly(k, v.id, t).lastOrNull()?.takeIf { it.month == t.substring(0, 7) }?.perDay
        val clean = X.cleanCostPerKmKop(k, v.id, t); val full = X.costPerKmKop(k, v.id, t)
        val cap = X.capitalPerKmKop(k, v.id, t)
        fun col(title: String, rows: List<Pair<String, String>>, extra: Pair<String, Int>?, onTap: (() -> Unit)?) = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.label(title + if (onTap != null) " ›" else "", 13f, ui.muted))
            rows.forEach { (big, small) ->
                addView(ui.label(big, 21f, if (big == "—") ui.muted else ui.accent, bold = true).apply { setPadding(0, ui.dp(6), 0, 0) })
                addView(ui.label(small, 12f, ui.muted))
            }
            extra?.let { (s, c) -> addView(ui.label(s, 12f, c).apply { setPadding(0, ui.dp(4), 0, 0) }) }
            onTap?.let { f -> setOnClickListener { f() } }
        }
        val stale = X.estimateStale(v, t)
        return ui.cardBox().apply {
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(col("Пробіг", listOf(
                    (odo?.let { KFmt.km(it) } ?: "—") to "загальний",
                    (if (odo != null && start != null) KFmt.km(odo - start) else "—") to (if (v.boughtOn != null) "власний, від купівлі" else "від першого показу"),
                    (month?.let { "${Math.round(it)} км/день" } ?: "—") to "цей місяць",
                    (life?.let { "${Math.round(it)} км/день" } ?: "—") to "увесь час"),
                    if (odo == null) "впиши пробіг" to ui.warn else null, onMileage), LinearLayout.LayoutParams(0, -2, 1f))
                addView(col("Вартість км", listOf(
                    (clean?.let { KFmt.perKm(k, it, X.cleanCostPerKmUsd(k, v.id, t)) } ?: "—") to "чистий",
                    (full?.let { KFmt.perKm(k, it, X.costPerKmUsd(k, v.id, t)) } ?: "—") to "повний",
                    (cap.perKmKop?.let { KFmt.perKm(k, it, cap.usdPerKm, cap.noRate) } ?: "—") to when (cap.gap) {
                        ua.wristhub.core.kolesa.CapitalGap.NO_ESTIMATE -> "капітальний — впиши ціну продажу"
                        ua.wristhub.core.kolesa.CapitalGap.FEW_KM -> "капітальний — після ${X.MIN_KM} км"
                        else -> "капітальний" + (cap.estOn?.let { " · оцінка ${it.substring(5, 7)}.${it.substring(2, 4)}" } ?: "") }),
                    when {
                        clean == null -> "після ${X.MIN_KM} км з показами" to ui.muted
                        stale -> "оцінка понад пів року — онови в ⚙" to ui.warn
                        else -> null
                    }, onKm ?: if (cap.gap == ua.wristhub.core.kolesa.CapitalGap.NO_ESTIMATE) ({ KForms.vehicle(a, ui, store, v, { redraw() }) }) else null),
                    LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
    }
}
