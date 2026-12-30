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
        val entries = store.life().second.entries
        val period = store.period
        val win = period.months(t)
        val s = KLife.summary(entries, win, t)
        body.addView(KoshPeriod.bar(this, ui, store, KLife.years(entries), entries.map { it.month }) { show() })
        val byMonth = KIncome.byMonthBySource(entries, win)
        val cur = KIncome.byMonthBySource(entries, listOf(t.take(7)))[t.take(7)]?.values?.sum() ?: 0L
        val ids = (k.sources.filter { !it.hidden }.map { it.id } + "bank").filter { id -> byMonth.values.any { (it[id] ?: 0) > 0 } }
        val color = ids.mapIndexed { i, id -> id to if (id == "bank") Color.parseColor("#8D99AE") else Color.parseColor(PALETTE[i % PALETTE.size]) }.toMap()
        val name = { id: String -> if (id == "bank") "Без джерела" else k.sources.firstOrNull { it.id == id }?.name ?: id }
        // The panel: the period's income, per month, this month so far, what accruals still expect, what sits on the FOP account.
        val periodTotal = byMonth.values.sumOf { it.values.sum() }
        val book = ua.wristhub.core.money.RateBook(KursyStore(this).read())
        val nbu = book.today(ua.wristhub.core.money.RateSource.NBU, t)
        val pending = k.sources.filter { ua.wristhub.core.koshel.KIncome.mode(k, it) == ua.wristhub.core.koshel.SourceMode.ACCRUALS }.sumOf { src ->
            val r = ua.wristhub.core.koshel.KAccruals.realize(k, src.id) { d, kop -> book.on(d, ua.wristhub.core.money.RateSource.NBU)?.first?.let { ua.wristhub.core.money.RateBook.cents(kop, it) } }
            if (src.currency == "USD") nbu?.let { ua.wristhub.core.money.RateBook.kop(r.pending, it) } ?: 0L else r.pending
        }
        // The FOP accounts as «Статки» value them (the statement's closing balance and what moved since).
        val fop = store.wealth(k).liquid.filter { it.app == "fop" && it.counted }.sumOf { it.kop ?: 0 }
        card("Панель") {
            addView(ui.label("${KoshPeriod.label(period)} · ${s.months} повних міс", 12.5f, ui.muted))
            fun tile(row: LinearLayout, title: String, big: String, color: Int = ui.text) = row.addView(LinearLayout(this@KoshelIncomeActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(6))
                addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 18f, color, bold = true)) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(LinearLayout(this@KoshelIncomeActivity).apply { orientation = LinearLayout.HORIZONTAL
                tile(this, "Дохід за період", Fmt.uah(periodTotal), ui.ok); tile(this, "На місяць", Fmt.uah(s.incomeAvg)) })
            addView(LinearLayout(this@KoshelIncomeActivity).apply { orientation = LinearLayout.HORIZONTAL
                tile(this, if (KoshPeriod.hasNow(period, t)) "Цей місяць досі" else "Очікується", if (KoshPeriod.hasNow(period, t)) Fmt.uah(cur) else Fmt.uah(pending))
                tile(this, if (KoshPeriod.hasNow(period, t)) "Очікується (в дорозі)" else "На ФОП", if (KoshPeriod.hasNow(period, t)) Fmt.uah(pending) else Fmt.uah(fop)) })
            if (KoshPeriod.hasNow(period, t) && k.accounts.any { it.fop }) addView(ui.label("На ФОП: ${Fmt.uah(fop)}", 14f))
        }
        // What is expected to go out: plans and the apps' expectations, this month and next (moved here from the home).
        if (KoshPeriod.hasNow(period, t)) {
            val now = t.take(7); val next = java.time.YearMonth.parse(now).plusMonths(1).toString()
            val apps = try { store.expected(k) } catch (e: Exception) { emptyList() }
            fun sum(m: String) = ua.wristhub.core.koshel.KPlans.expected(k, m) + apps.filter { it.month == m }.sumOf { it.kop ?: 0 }
            fun split(m: String) = (listOf("плани" to ua.wristhub.core.koshel.KPlans.expected(k, m)) + listOf("oseli" to "Оселі", "kolesa" to "Колеса", "builds" to "Будови")
                .map { (a, n) -> n to apps.filter { it.month == m && it.app == a }.sumOf { it.kop ?: 0 } }).filter { it.second > 0 }.joinToString(" · ") { "${it.first} ${Fmt.uah(it.second)}" }
            card("Очікувані витрати") {
                addView(ui.label("До кінця місяця ≈ ${Fmt.uah(sum(now))}", 15f, bold = true)); split(now).takeIf { it.isNotEmpty() }?.let { addView(ui.label(it, 12.5f, ui.muted)) }
                addView(ui.label("${OForms.monthName(next)} ≈ ${Fmt.uah(sum(next))}", 15f).apply { setPadding(0, ui.dp(6), 0, 0) }); split(next).takeIf { it.isNotEmpty() }?.let { addView(ui.label(it, 12.5f, ui.muted)) }
                addView(ui.label("Поруч — очікуваний дохід у панелі вище: «в дорозі». Деталі — «Плани».", 12f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
                setOnClickListener { startActivity(Intent(this@KoshelIncomeActivity, KoshelPlansActivity::class.java)) }
            }
        }
        // Who it came from in the period: a donut with shares and the actual sums.
        val bySrc = ids.associateWith { id -> byMonth.values.sumOf { it[id] ?: 0L } }.filterValues { it > 0 }
        if (bySrc.isNotEmpty()) card("Джерела за період") {
            val tot = bySrc.values.sum().toFloat()
            val slices = bySrc.entries.sortedByDescending { it.value }.map { (id, v) -> PieView.Slice(name(id), v / 100f, color.getValue(id)) }
            addView(LinearLayout(this@KoshelIncomeActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                addView(PieView(this@KoshelIncomeActivity).apply { this.slices = slices; center = MoneyFmt.big(tot / 100f) }, LinearLayout.LayoutParams(ui.dp(130), ui.dp(130)).apply { rightMargin = ui.dp(14) })
                addView(LinearLayout(this@KoshelIncomeActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    bySrc.entries.sortedByDescending { it.value }.forEach { (id, v) -> addView(LinearLayout(this@KoshelIncomeActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(2), 0, ui.dp(2))
                        addView(android.view.View(this@KoshelIncomeActivity).apply { background = ui.round(color.getValue(id)) }, LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply { rightMargin = ui.dp(6) })
                        addView(LinearLayout(this@KoshelIncomeActivity).apply { orientation = LinearLayout.VERTICAL
                            addView(ui.label(name(id), 12.5f).apply { maxLines = 1 }); addView(ui.label("${Fmt.uah(v)} · ${Math.round(v * 100.0 / tot)}%", 12f, ui.muted)) }, LinearLayout.LayoutParams(0, -2, 1f))
                    }) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        val months = win.filter { byMonth.containsKey(it) }
        if (months.size >= 2) card("По місяцях") {
            addView(MonthBarsView(this@KoshelIncomeActivity).apply {
                money = true
                bars = months.map { m -> MonthBarsView.Bar(m, ids.mapNotNull { id -> byMonth[m]?.get(id)?.let { color.getValue(id) to it / 100f } }) }
            }, LinearLayout.LayoutParams(-1, ui.dp(170)))
            addView(ui.legend(this@KoshelIncomeActivity, ids.map { LegendItem(color.getValue(it), name(it)) }, columns = 1, notes = listOf("₴; у джерела «за нарахуваннями» дохід — нарахування")))
        }
        val n = entries.filter { it.month in win && it.kind != ua.wristhub.core.koshel.EntryKind.NO_RATE }.map { it.month }.distinct().size.coerceAtLeast(1)
        val totals = ids.associateWith { id -> byMonth.values.sumOf { it[id] ?: 0L } / n }
        val all = totals.values.sum().coerceAtLeast(1)
        card("Джерела · на місяць") {
            if (k.sources.none { it.kind == ua.wristhub.core.koshel.SourceKind.OWN }) addView(ui.label("Своїх джерел ще немає. ⚙ → «Доходи» → «+ джерело»: роботодавець, держава, оренда — з правилами, за якими надходження йдуть до них.", 13.5f, ui.muted))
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
