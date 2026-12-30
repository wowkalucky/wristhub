package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KIncome
import ua.wristhub.core.koshel.KLife
import ua.wristhub.core.koshel.LineKind
import ua.wristhub.core.money.MoneyInput

/** One income source: its gross by month, what was withheld, what reached the cards, details in time, statements. */
class KoshelSourceActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout
    private lateinit var sourceId: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        sourceId = intent.getStringExtra(EXTRA) ?: return finish()
        val name = store.load().sources.firstOrNull { it.id == sourceId }?.name ?: return finish()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, name))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { addView(ui.label(title, 15f, bold = true)); fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    private fun line(text: String, color: Int = ui.text) = ui.label(text, 14.5f, color).apply { setPadding(0, ui.dp(3), 0, ui.dp(3)) }

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        if (k.settings.hideIncome) { body.addView(ui.label("Доходи приховано.", 15f, ui.muted)); return }
        val src = k.sources.firstOrNull { it.id == sourceId } ?: return finish()
        val t = KoshelStore.today().toString()
        val period = store.period
        val win = period.months(t)
        val all = store.life().second.entries
        val st = KIncome.source(k, all, sourceId, win)
        body.addView(KoshPeriod.bar(this, ui, store, KLife.years(all), all.map { it.month }) { show() })
        val months = win.filter { st.grossByMonth.containsKey(it) }
        val year = st.grossByMonth.values.sum()
        card("Нараховано · ${KoshPeriod.label(period)}") {
            addView(ui.label(Fmt.uah(year), 22f, ui.ok, bold = true))
            if (months.isNotEmpty()) addView(ui.label("у середньому ${Fmt.uah(year / months.size)} за місяць з випискою · ${months.size} міс", 13f, ui.muted))
            if (st.noRate > 0) addView(ui.label("Без курсу на дату: ${st.noRate} випис. — не в сумах (онови «Курси»)", 12.5f, ui.warn))
        }
        // Accruals and how they came true: withheld at once, realized (into the FOP account or to a card), still on the way.
        if (ua.wristhub.core.koshel.KIncome.mode(k, src) == ua.wristhub.core.koshel.SourceMode.ACCRUALS) card("Нарахування й реалізація") {
            val book = ua.wristhub.core.money.RateBook(KursyStore(this@KoshelSourceActivity).read())
            val r = ua.wristhub.core.koshel.KAccruals.realize(k, src.id) { d, kop -> book.on(d, ua.wristhub.core.money.RateSource.NBU)?.first?.let { ua.wristhub.core.money.RateBook.cents(kop, it) } }
            fun m(v: Long) = if (src.currency == "USD") Fmt.usd(v) else Fmt.uah(v)
            addView(ui.label("Очікувано ${m(r.rows.sumOf { it.expected })} · реалізовано ${m(r.rows.sumOf { it.realized })} · в дорозі ${m(r.pending)}" +
                (if (r.surplus > 0) " · понад ${m(r.surplus)}" else ""), 13.5f))
            addView(ui.label("Утримане одразу (податки, донати) не чекає; решту реалізують надходження за правилами джерела — найстаріше нарахування першим.", 12f, ui.muted))
            r.rows.sortedByDescending { it.date }.take(12).forEach { row ->
                addView(ui.label("${Fmt.dmy(row.date)} · брутто ${m(row.gross)} · утримано ${m(row.withheld)} · ${if (row.pending == 0L) "✓ реалізовано" else "в дорозі ${m(row.pending)}"}", 13f,
                    if (row.pending == 0L) ui.muted else ui.text).apply { setPadding(0, ui.dp(4), 0, 0) })
            }
            addView(ui.pill("+ нарахування", false, 13f) { KoshForms.accrual(this@KoshelSourceActivity, ui, store, src.id) { show() } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        }
        if (months.size >= 2) card("По місяцях") {
            addView(MonthBarsView(this@KoshelSourceActivity).apply {
                money = true
                bars = months.map { m -> MonthBarsView.Bar(m, listOf(android.graphics.Color.parseColor("#4CC38A") to st.grossByMonth.getValue(m) / 100f)) }
            }, LinearLayout.LayoutParams(-1, ui.dp(150)))
            addView(ui.label("₴", 12f, ui.muted))
        }
        card("Утримано й компенсовано · ${KoshPeriod.label(period)}") {
            listOf(LineKind.TAX to "Податки й збори", LineKind.ARMY to "Допомога армії", LineKind.GOOD to "Добрі справи", LineKind.OTHER_DEDUCTION to "Інші утримання").forEach { (kd, n) ->
                st.deductions[kd]?.takeIf { it > 0 }?.let { addView(line("$n  ${Fmt.uah(it)}")) }
            }
            if (st.compensations > 0) addView(line("Компенсації (зменшили витрати)  ${Fmt.uah(st.compensations)}", ui.ok))
            val net = year - st.deductions.values.sum()
            addView(line("Чистими (нараховано − утримано)  ${Fmt.uah(net)}", ui.text).apply { setPadding(0, ui.dp(8), 0, ui.dp(3)) })
            addView(line("Дійшло на картки  ${Fmt.uah(st.paidOut)}", ui.muted))
            if (st.bankTaxMonths > 0) addView(ui.label("Податки є і у виписках, і в банку (${st.bankTaxMonths} міс) — якщо це той самий податок, він рахується двічі: познач банківську операцію «не враховувати».", 12.5f, ui.warn))
            if (src.payers.isEmpty()) addView(ui.label("Платників не задано — надходження джерела рахуються доходом удруге. ⚙ → «Джерела доходу».", 12.5f, ui.warn))
        }
        val years = KIncome.byYear(all, sourceId, t)
        if (years.size >= 2) card("За роками") {
            years.forEach { y -> addView(line("${y.year}  ${Fmt.uah(y.total)}  ·  ≈ ${Fmt.uah(y.avg)}/міс")) }
        }
        if (st.changes.isNotEmpty()) card("Деталі в часі") {
            val labels = k.statements.filter { it.sourceId == sourceId }.flatMap { it.details }.associate { it.key to (it.label to it.unit) }
            st.changes.forEach { (key, ch) ->
                val (label, unit) = labels[key] ?: (key to "")
                addView(ui.label(label + (if (unit.isNotEmpty()) ", $unit" else ""), 14f, bold = true).apply { setPadding(0, ui.dp(8), 0, ui.dp(2)) })
                val shown = if (ch.size > 12) ch.takeLast(12) else ch
                if (ch.size > shown.size) addView(ui.label("… ще ${ch.size - shown.size} змін раніше", 12f, ui.muted))
                shown.forEach { (d, v) -> addView(line("${KFmt.dec(v, if (v % 1.0 == 0.0) 0 else 2)}  з ${Fmt.dm(d)}.${d.take(4)}")) }
            }
        }
        val list = k.statements.filter { it.sourceId == sourceId }.sortedByDescending { it.date }
        if (list.isNotEmpty()) card("Виписки · ${list.size}") {
            list.take(24).forEach { s ->
                val ded = s.lines.filter { it.kind != LineKind.COMPENSATION }.sumOf { it.amount }
                val cur = if (s.currency == "USD") Fmt.usd(s.gross) else MoneyInput.uah(s.gross) + " " + s.currency
                addView(line("${Fmt.dm(s.date)}.${s.date.take(4)}${s.period?.let { p -> " · за ${p.substring(5)}.${p.take(4)}" } ?: ""} — $cur" +
                    if (ded > 0) " · чистими ${if (s.currency == "USD") Fmt.usd(s.gross - ded) else MoneyInput.uah(s.gross - ded)}" else ""))
            }
            if (list.size > 24) addView(ui.label("… і ще ${list.size - 24}", 12f, ui.muted))
        }
    }

    companion object {
        private const val EXTRA = "source"
        fun open(ctx: Context, id: String) = ctx.startActivity(Intent(ctx, KoshelSourceActivity::class.java).putExtra(EXTRA, id))
    }
}
