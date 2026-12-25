package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KIncome
import ua.wristhub.core.koshel.KLife

/** Where the money comes from: income per month by source, sources with their share. */
class KoshelIncomeActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Доходи"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { addView(ui.label(title, 15f, bold = true)); fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        if (k.settings.hideIncome) { body.addView(ui.label("Доходи приховано (👁 на головному екрані «Кошелів»).", 15f, ui.muted)); return }
        val t = KoshelStore.today().toString()
        val entries = store.entries(k, store.records(k), t)
        val period = store.period
        val win = period.months(t)
        val s = KLife.summary(entries, win, t)
        body.addView(KoshPeriod.bar(this, ui, store, KLife.years(entries), entries.map { it.month }) { show() })
        val byMonth = KIncome.byMonthBySource(entries, win)
        val cur = KIncome.byMonthBySource(entries, listOf(t.take(7)))[t.take(7)]?.values?.sum() ?: 0L
        card("Дохід") {
            addView(ui.label("${KoshPeriod.label(period)} · середнє за ${s.months} міс з даними", 12.5f, ui.muted))
            addView(ui.label(Fmt.uah(s.incomeAvg) + " на місяць", 22f, ui.ok, bold = true))
            if (KoshPeriod.hasNow(period, t)) addView(ui.label("Цей місяць досі: ${Fmt.uah(cur)}", 14f))
        }
        val years = KIncome.byYear(entries, null)
        if (years.size >= 2) card("За роками") {
            years.forEach { y -> addView(ui.label("${y.year}  ${Fmt.uah(y.total)}  ·  ≈ ${Fmt.uah(y.avg)}/міс · ${y.months} міс", 14.5f).apply { setPadding(0, ui.dp(4), 0, ui.dp(4)) }) }
        }
        val ids = (k.sources.filter { !it.hidden }.map { it.id } + "bank").filter { id -> byMonth.values.any { (it[id] ?: 0) > 0 } }
        val color = ids.mapIndexed { i, id -> id to if (id == "bank") Color.parseColor("#8D99AE") else Color.parseColor(PALETTE[i % PALETTE.size]) }.toMap()
        val name = { id: String -> if (id == "bank") "Інші доходи (банк)" else k.sources.firstOrNull { it.id == id }?.name ?: id }
        val months = win.filter { byMonth.containsKey(it) }
        if (months.size >= 2) card("По місяцях") {
            addView(MonthBarsView(this@KoshelIncomeActivity).apply {
                money = true
                bars = months.map { m -> MonthBarsView.Bar(m, ids.mapNotNull { id -> byMonth[m]?.get(id)?.let { color.getValue(id) to it / 100_000f } }) }
            }, LinearLayout.LayoutParams(-1, ui.dp(170)))
            addView(ui.legend(this@KoshelIncomeActivity, ids.map { LegendItem(color.getValue(it), name(it)) }, columns = 1, notes = listOf("тис. ₴; дохід джерела — нарахування з виписки")))
        }
        val n = entries.filter { it.month in win && it.kind != ua.wristhub.core.koshel.EntryKind.NO_RATE }.map { it.month }.distinct().size.coerceAtLeast(1)
        val totals = ids.associateWith { id -> byMonth.values.sumOf { it[id] ?: 0L } / n }
        val all = totals.values.sum().coerceAtLeast(1)
        card("Джерела · на місяць") {
            if (k.sources.isEmpty()) addView(ui.label("Джерел ще немає. ⚙ → «Джерела доходу» → «Імпорт виписок…» — нарахування з податками й донатами, а їхні надходження на картки перестануть рахуватися доходом удруге.", 13.5f, ui.muted))
            ids.sortedByDescending { totals[it] }.forEach { id ->
                val line = "${name(id)}  ${Fmt.uah(totals.getValue(id))}  ${Math.round(totals.getValue(id) * 100.0 / all)} %"
                if (id == "bank") addView(ui.label(line, 14.5f).apply { setPadding(0, ui.dp(6), 0, ui.dp(6)) })
                else addView(ui.pill("$line  ›", false, 14f) { KoshelSourceActivity.open(this@KoshelIncomeActivity, id) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            }
            k.sources.filter { s -> s.id !in ids && !s.hidden }.forEach { s ->
                addView(ui.pill("${s.name}  — за період нічого  ›", false, 13f) { KoshelSourceActivity.open(this@KoshelIncomeActivity, s.id) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            }
        }
    }

    companion object {
        val PALETTE = listOf("#4CC38A", "#5B8DEF", "#FFC940", "#C77DFF", "#FF7A1A", "#2EC4B6")
        fun open(ctx: Context) = ctx.startActivity(Intent(ctx, KoshelIncomeActivity::class.java))
    }
}
