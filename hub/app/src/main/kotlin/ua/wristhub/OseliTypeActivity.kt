package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import ua.wristhub.core.money.MoneyInput
import ua.wristhub.core.oseli.Basis
import ua.wristhub.core.oseli.OAnalysis
import ua.wristhub.core.oseli.OForecast
import ua.wristhub.core.oseli.Sign

/** One type in time: months, quantity and unit price, a year ago and why it changed, the seasons, what to expect. */
class OseliTypeActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: OseliStore
    private lateinit var body: LinearLayout
    private lateinit var typeId: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "oseli")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = OseliStore(this)
        typeId = intent.getStringExtra(EXTRA_TYPE) ?: return finish()
        val t = store.load().types.firstOrNull { it.id == typeId } ?: return finish()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_oseli, t.name, settings = { OForms.type(this, ui, store, store.load().types.first { it.id == typeId }, false) { show() } }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { addView(ui.label(title, 15f, bold = true)); fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun show() {
        body.removeAllViews()
        val o = store.load()
        val t = o.types.firstOrNull { it.id == typeId } ?: return finish()
        val home = o.homes.firstOrNull { it.id == t.homeId }
        body.addView(ui.label("${home?.name ?: ""} · ${OForms.basisName.getValue(t.basis)}" + (if (t.sign == Sign.INCOME) " · дохід" else "") + (if (t.irregular) " · нерегулярна" else "") + (t.yearMonth?.let { " · раз на рік" } ?: ""), 13f, ui.muted))
        val mine = o.charges.filter { it.typeId == t.id }.groupBy { it.month }.toSortedMap()
        if (mine.isEmpty()) { body.addView(ui.label("Ще немає нарахувань цього типу.", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        val months = OAnalysis.window(o, setOf(t.homeId))
        card("Середнє на місяць") {
            addView(ui.label(OAnalysis.typeAvg(o, t.id, months)?.let { Fmt.uah(it) } ?: "—", 22f, ui.accent, bold = true))
            addView(ui.label("за місяці з даними серед останніх 12", 12.5f, ui.muted))
        }
        val last24 = mine.keys.toList().takeLast(24)
        if (last24.size >= 2) card("По місяцях") {
            addView(MonthBarsView(this@OseliTypeActivity).apply {
                money = true
                bars = last24.map { m -> MonthBarsView.Bar(m, listOf(ui.accent to mine.getValue(m).sumOf { it.kop } / 100_000f)) }
            }, LinearLayout.LayoutParams(-1, ui.dp(150)))
            addView(ui.label("тис. ₴", 12f, ui.muted))
        }
        val lastMonth = mine.lastKey()
        OAnalysis.yoy(o, t.id, lastMonth)?.let { c ->
            card("${OForms.monthName(lastMonth)} проти року тому") {
                fun signed(k: Long) = (if (k >= 0) "+" else "−") + Fmt.uah(Math.abs(k))
                addView(ui.label(signed(c.dKop), 20f, if (c.dKop > 0) ui.warn else ui.ok, bold = true))
                addView(ui.label("більше чи менше спожили: ${signed(c.byQty)}", 13.5f))
                addView(ui.label("змінилася ціна: ${signed(c.byPrice)}", 13.5f))
            }
        }
        OAnalysis.seasonal(o, t.id)?.let { s ->
            card("Сезонність · середнє по місяцях") {
                val names = listOf("січ", "лют", "бер", "кві", "тра", "чер", "лип", "сер", "вер", "жов", "лис", "гру")
                s.toSortedMap().forEach { (m, k) -> addView(ui.label("${names[m - 1]}  ${Fmt.uah(k)}", 13.5f)) }
            }
        }
        val exp = OForecast.next(o, t.homeId, maxOf(lastMonth, java.time.YearMonth.parse(OseliStore.today().toString().substring(0, 7)).minusMonths(1).toString()), 3) { tt, m -> store.tariffPrice(tt, m) }
            .filter { it.typeId == t.id }
        if (exp.isNotEmpty()) card("Очікувано") {
            exp.forEach { e -> addView(ui.label("${OForms.monthName(e.month)}  ≈ ${Fmt.uah(Math.abs(e.kop))}", 14f)) }
            addView(ui.label(exp.first().why, 12.5f, ui.muted))
        }
        card("Нарахування") {
            mine.keys.reversed().take(24).forEach { m ->
                mine.getValue(m).forEach { c ->
                    val details = listOfNotNull(
                        c.qty?.let { q -> "${OForms.qtyText(q)} ${t.unit}" + (c.qtyNight?.let { " + ніч ${OForms.qtyText(it)}" } ?: "") },
                        c.priceKop?.let { "${MoneyInput.plain(it)} ₴/${t.unit}" }.takeIf { t.basis == Basis.METERED },
                        c.reading?.let { "показник ${OForms.qtyText(it)}" + if (c.newMeter) " (новий)" else "" },
                    ).joinToString(" · ")
                    addView(LinearLayout(this@OseliTypeActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(6)); isClickable = true
                        addView(ui.label("${OForms.monthName(m)} — ${Fmt.uah(c.kop)}", 14.5f))
                        if (details.isNotEmpty()) addView(ui.label(details, 12.5f, ui.muted))
                        setOnClickListener { OForms.charge(this@OseliTypeActivity, ui, store, t, m, c) { show() } }
                    })
                }
            }
        }
    }

    companion object {
        private const val EXTRA_TYPE = "type"
        fun open(ctx: Context, typeId: String) = ctx.startActivity(Intent(ctx, OseliTypeActivity::class.java).putExtra(EXTRA_TYPE, typeId))
    }
}
