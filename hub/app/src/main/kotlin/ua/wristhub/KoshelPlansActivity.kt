package ua.wristhub

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KPlanView
import ua.wristhub.core.koshel.KPlans
import ua.wristhub.core.koshel.PlanItem
import ua.wristhub.core.koshel.PlanKind
import java.time.YearMonth

/**
 * «Плани»: what falls due in the next six months — plans and the apps' expectations together. The panel (this month,
 * six months), «Запланувати», six month bars (tap — that month, «Усі» — the whole window), the month's days with sums
 * (tap — that day only), the records shown, and every plan at the bottom.
 */
class KoshelPlansActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Плани"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    /** The apps' expectations, loaded off the main thread once per open (three stores and «Тарифи»). */
    private var appLines: List<ua.wristhub.core.koshel.ExpLine> = emptyList()
    private var loaded = false
    private var loading = false
    /** The month shown (null — all six) and the day picked in it. */
    private var month: String? = null
    private var day: String? = null

    override fun onResume() { super.onResume(); gen++; loaded = false; if (::body.isInitialized) show() }

    private fun card(title: String?, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { title?.let { addView(ui.label(it, 15f, bold = true)) }; fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    /** Bumped on every change: a load started before it is stale and runs again. */
    private var gen = 0
    private fun changed() { gen++; loaded = false; show() }

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        val t = KoshelStore.today()
        val months = KPlanView.months(t.toString())
        if (month == null && day == null && !picked) month = months.first()
        val dues = KPlans.dues(k, "${months.first()}-01", YearMonth.parse(months.last()).atEndOfMonth().toString())
        val items = KPlanView.items(dues, appLines)
        if (!loaded && !loading) { loading = true; val g = gen
            Thread { val l = try { store.expected(store.load(), months.size) } catch (e: Exception) { emptyList() }
                runOnUiThread { loading = false; if (!isDestroyed) { appLines = l; loaded = g == gen; show() } } }.start() }

        panel(KPlanView.panel(items, months))
        body.addView(ui.pill("+ Запланувати", true, 15f) { KoshForms.plan(this, ui, store, null) { changed() } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        chart(items, months)
        month?.let { calendar(items, it) }
        list(items, months, if (month == null && day == null) KPlanView.later(k.plans, dues, t.toString()) else emptyList())
    }

    /** Set once the owner chose «Усі»: then the window stays whole across refreshes. */
    private var picked = false

    private fun panel(p: ua.wristhub.core.koshel.PlanPanel) {
        fun col(title: String, rows: List<Pair<String, String>>, extra: Pair<String, Int>?) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.label(title, 13f, ui.muted))
            rows.forEach { (big, small) ->
                addView(ui.label(big, 21f, ui.accent, bold = true).apply { setPadding(0, ui.dp(6), 0, 0) })
                addView(ui.label(small, 12f, ui.muted))
            }
            extra?.let { (s, c) -> addView(ui.label(s, 12f, c).apply { setPadding(0, ui.dp(4), 0, 0) }) }
        }
        body.addView(ui.cardBox().apply {
            addView(LinearLayout(this@KoshelPlansActivity).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(col("Цей місяць", listOf(Fmt.uah(p.monthKop) to "заплановано", Fmt.uah(p.leftKop) to "лишилось сплатити"),
                    ("✓ сплачено " + Fmt.uah(p.paidKop)) to ui.ok), LinearLayout.LayoutParams(0, -2, 1f))
                addView(col("6 місяців", listOf(Fmt.uah(p.totalKop) to "разом", "≈ " + Fmt.uah(p.avgKop) to "у середньому за місяць"), null),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.dp(12) })
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private fun chart(items: List<PlanItem>, months: List<String>) = card(null) {
        addView(LinearLayout(this@KoshelPlansActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("По місяцях", 15f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill("Усі (6 міс)", month == null, 13f) { month = null; day = null; picked = true; show() })
        })
        val b = KPlanView.bars(items, months)
        addView(MonthBarsView(this@KoshelPlansActivity).apply {
            money = true
            bars = b.map { MonthBarsView.Bar(it.month, listOf(ui.ok to it.paidKop / 100_000f, ui.accent to it.dueKop / 100_000f)) }
            highlight = month
            onTap = { m -> month = m; day = null; show() }
        }, LinearLayout.LayoutParams(-1, ui.dp(160)).apply { topMargin = ui.dp(6) })
        addView(ui.legend(this@KoshelPlansActivity, listOf(LegendItem(ui.ok, "сплачено"), LegendItem(ui.accent, "очікується")), columns = 2,
            notes = listOf("тис. ₴ · тап по стовпчику — місяць")))
    }

    private fun calendar(items: List<PlanItem>, m: String) = card(null) {
        val days = KPlanView.days(items, m)
        addView(ui.label("${OForms.monthName(m)} · ${Fmt.uah(items.filter { it.month == m }.sumOf { it.kop ?: 0 })}", 15f, bold = true))
        addView(PaymentCalendarView(this@KoshelPlansActivity).apply {
            mode = PaymentCalendarPainter.Mode.Month(YearMonth.parse(m))
            this.days = days
            highlight = day; exact = true
            onDay = { d -> day = if (day == d) null else d; show() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        // A month's averages have no day: listed here, so the days and these add up to the sum above.
        KPlanView.undated(items, m).takeIf { it.isNotEmpty() }?.let { u ->
            addView(ui.label("+ без дня ${Fmt.uah(u.sumOf { it.kop ?: 0 })} — ${u.size} «за місяць» у списку нижче (середні, без дати)", 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        }
        addView(ui.label(if (day != null) "тап по дню ще раз — увесь місяць" else "тап по дню — розшифровка дня", 12f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
    }

    private fun list(items: List<PlanItem>, months: List<String>, later: List<ua.wristhub.core.koshel.Plan>) {
        val shown = KPlanView.shown(items, months, month, day)
        val title = when { day != null -> "Плани · ${Fmt.dmy(day!!)}"; month != null -> "Плани · ${OForms.monthName(month!!)}"; else -> "Плани · 6 місяців" }
        card(title) {
            addView(ui.label(if (loading && appLines.isEmpty()) "Збираю очікуване із застосунків…" else "Свої плани «Кошелів» і заплановане в «Колесах», «Оселях», «Будовах» (джерела — в ⚙). Тап — відкрити, де воно живе.", 12f, ui.muted))
            if (shown.isEmpty() && later.isEmpty()) addView(ui.label(if (day != null) "Цього дня нічого не заплановано." else "Нічого не заплановано. «+ Запланувати» — інтернет, страховка, абонемент, відпустка…", 13.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
            var last: String? = null
            shown.forEach { it ->
                if (month == null && day == null && it.month != last) {
                    last = it.month
                    addView(ui.label("${OForms.monthName(it.month)} · ${Fmt.uah(shown.filter { x -> x.month == it.month }.sumOf { x -> x.kop ?: 0 })}", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, ui.dp(2)) })
                }
                row(it)
            }
            if (later.isNotEmpty()) {
                addView(ui.label("Пізніше", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, ui.dp(2)) })
                later.forEach { p ->
                    val how = when (p.kind) { PlanKind.MONTHLY -> "щомісяця ${p.day ?: 1} числа"; PlanKind.EVERY_N -> "кожні ${p.everyMonths} міс від ${Fmt.dmy(p.date)}"; PlanKind.ONCE -> Fmt.dmy(p.date) }
                    addView(LinearLayout(this@KoshelPlansActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(5), 0, ui.dp(5)); isClickable = true
                        addView(LinearLayout(this@KoshelPlansActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            addView(ui.label(p.title, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                            addView(ui.label(Fmt.uah(Math.abs(p.kop)), 14f).apply { setPadding(ui.dp(8), 0, 0, 0) })
                        })
                        addView(ui.label("Кошелі · $how · ${KoshForms.catName(p.category)}", 12f, ui.muted))
                        setOnClickListener { KoshForms.plan(this@KoshelPlansActivity, ui, store, p) { changed() } }
                    })
                }
            }
        }
    }

    /** A plan's due: change the plan, or say which operation paid it — or that none did — or leave it to the automatic match. */
    private fun planActions(item: PlanItem, planId: String) {
        val k = store.load(); val p = k.plans.firstOrNull { it.id == planId } ?: return; val date = item.date ?: return
        val opts = mutableListOf<Pair<String, () -> Unit>>()
        opts += "Змінити план" to { KoshForms.plan(this, ui, store, p) { changed() } }
        opts += "Зв'язати з операцією…" to { linkOp(p, date) }
        if (item.paid || !item.manual) opts += "Не сплачено" to { store.update { KPlans.link(it, planId, date, null) }; changed() }
        if (item.manual) opts += "Як автоматично" to { store.update { KPlans.unlinkAuto(it, planId, date) }; changed() }
        KoshForms.dlg(this).setTitle("${p.title} · ${Fmt.dm(date)}").setItems(opts.map { it.first }.toTypedArray()) { _, i -> opts[i].second() }.showStyled()
    }

    private fun linkOp(p: ua.wristhub.core.koshel.Plan, date: String) {
        val k = store.load()
        val due = KPlans.Due(p, date, p.kop, null)
        val ops = KPlans.candidates(k, due)
        if (ops.isEmpty()) { android.widget.Toast.makeText(this, "Немає операцій ±10 днів і ±20 % суми", android.widget.Toast.LENGTH_LONG).show(); return }
        KoshForms.dlg(this).setTitle("Яка операція сплатила «${p.title}»?")
            .setItems(ops.map { "${Fmt.dm(it.date)} · ${Fmt.uah(-it.kop)} · ${(it.counter ?: it.description).take(40)}" }.toTypedArray()) { _, i ->
                store.update { KPlans.link(it, p.id, date, ops[i].id) }; changed()
            }.setNegativeButton("Скасувати", null).showStyled()
    }

    private fun source(it: PlanItem) = when (it.app) { null -> "Кошелі"; "kolesa" -> "Колеса"; "oseli" -> "Оселі"; "builds" -> "Будови"; else -> it.app }
    /** The app's own prefix goes: the source tag says it. */
    private fun short(it: PlanItem) = if (it.app != null && it.title.startsWith(source(it) + " · ")) it.title.removePrefix(source(it) + " · ") else it.title

    private fun LinearLayout.row(it: PlanItem) {
        val whenText = it.date?.let { d -> Fmt.dm(d) } ?: "за місяць"
        val flags = listOfNotNull(source(it), if (it.paid) "✓ сплачено" + (if (it.manual) " (вручну)" else "") else if (it.manual) "не сплачено (вручну)" else null, if (it.average) "≈ за середнім" else null, if (it.capital) "капітальне" else null).joinToString(" · ")
        addView(LinearLayout(this@KoshelPlansActivity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(5), 0, ui.dp(5))
            addView(LinearLayout(this@KoshelPlansActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(ui.label("$whenText · ${short(it)}", 14f, if (it.paid) ui.ok else ui.text), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.label(it.kop?.let { k -> Fmt.uah(k) } ?: "сума ?", 14f, if (it.kop == null) ui.muted else if (it.paid) ui.ok else ui.text).apply { setPadding(ui.dp(8), 0, 0, 0) })
            })
            addView(ui.label(flags, 12f, ui.muted))
            isClickable = true
            val item = it
            setOnClickListener {
                val id = item.planId
                if (id != null) planActions(item, id)
                else item.ref?.let { r -> PlanLinks.open(this@KoshelPlansActivity, r) }
            }
        })
    }
}
