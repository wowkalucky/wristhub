package ua.wristhub

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KPlans
import ua.wristhub.core.koshel.PlanKind

/** Regular and planned payments: what falls due in the next months (paid or not), the plans, repeating payments to add. */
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
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Плани", extras = listOf(ui.pill("+", true, 18f) { KoshForms.plan(this, ui, store, null) { loaded = false; show() } })))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    /** The apps' expectations, loaded off the main thread once per open (three stores and «Тарифи»). */
    private var appLines: List<ua.wristhub.core.koshel.ExpLine> = emptyList()
    private var loaded = false
    private var loading = false

    override fun onResume() { super.onResume(); loaded = false; if (::body.isInitialized) show() }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { addView(ui.label(title, 15f, bold = true)); fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        val t = KoshelStore.today()
        val sug = KPlans.suggestions(k, t.toString())
        if (sug.isNotEmpty()) card("Схоже на регулярні") {
            sug.forEach { (who, kop) -> addView(ui.pill("$who ≈ ${Fmt.uah(kop)} — додати", false, 13f) { KoshForms.plan(this@KoshelPlansActivity, ui, store, null, who to kop) { loaded = false; show() } },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) }) }
        }
        val dues = KPlans.dues(k, t.withDayOfMonth(1).toString(), t.plusMonths(3).toString())
        val apps = appLines
        // Plans and the apps' expectations by date; a month's average sits at the month's end, marked.
        data class Row(val sort: String, val text: String, val color: Int)
        val rows = dues.map { d -> Row(d.date, "${Fmt.dm(d.date)} · ${d.plan.title} — ${Fmt.uah(Math.abs(d.kop))}" + if (d.paidBy != null) "  ✓ сплачено" else "", if (d.paidBy != null) ui.ok else ui.text) } +
            apps.map { l -> Row(l.date ?: "${l.month}-99", (l.date?.let { Fmt.dm(it) } ?: OForms.monthName(l.month)) + " · ${l.title} — " + (l.kop?.let { Fmt.uah(it) } ?: "сума ?") +
                (if (l.average) "  ≈ за середнім" else "") + (if (l.capital) "  · капітальне" else ""), if (l.kop == null) ui.muted else ui.text) }
        if (rows.isNotEmpty()) card("Найближчі 3 місяці") {
            if (apps.isNotEmpty()) addView(ui.label("Плани й очікуване з «Коліс», «Осель», «Будов» (джерела — в ⚙). Виконане там зникає саме.", 12f, ui.muted))
            rows.sortedBy { it.sort }.forEach { r -> addView(ui.label(r.text, 14f, r.color).apply { setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
        }
        if (!loaded && !loading) { loading = true; Thread { val l = try { store.expected(k) } catch (e: Exception) { emptyList() }; runOnUiThread { loading = false; if (!isDestroyed) { appLines = l; loaded = true; show() } } }.start() }
        card("Плани") {
            if (k.plans.isEmpty()) addView(ui.label("Ще немає. «+» угорі — інтернет, страховка, абонемент, відпустка…", 13.5f, ui.muted))
            k.plans.forEach { p ->
                val how = when (p.kind) { PlanKind.MONTHLY -> "щомісяця ${p.day ?: 1} числа"; PlanKind.EVERY_N -> "кожні ${p.everyMonths} міс від ${Fmt.dmy(p.date)}"; PlanKind.ONCE -> Fmt.dmy(p.date) }
                addView(LinearLayout(this@KoshelPlansActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(7), 0, ui.dp(7)); isClickable = true
                    addView(ui.label("${p.title} — ${Fmt.uah(Math.abs(p.kop))}", 15f)); addView(ui.label("$how · ${KoshForms.catName(p.category)}", 12f, ui.muted))
                    setOnClickListener { KoshForms.plan(this@KoshelPlansActivity, ui, store, p) { loaded = false; show() } }
                })
            }
        }
    }
}
