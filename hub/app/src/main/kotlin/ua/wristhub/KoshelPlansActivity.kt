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
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Плани", extras = listOf(ui.pill("+", true, 18f) { KoshForms.plan(this, ui, store, null) { show() } })))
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
        val t = KoshelStore.today()
        val sug = KPlans.suggestions(k, t.toString())
        if (sug.isNotEmpty()) card("Схоже на регулярні") {
            sug.forEach { (who, kop) -> addView(ui.pill("$who ≈ ${Fmt.uah(kop)} — додати", false, 13f) { KoshForms.plan(this@KoshelPlansActivity, ui, store, null, who to kop) { show() } },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) }) }
        }
        val dues = KPlans.dues(k, t.withDayOfMonth(1).toString(), t.plusMonths(3).toString())
        if (dues.isNotEmpty()) card("Найближчі 3 місяці") {
            dues.forEach { d -> addView(ui.label("${Fmt.dm(d.date)} · ${d.plan.title} — ${Fmt.uah(Math.abs(d.kop))}" + if (d.paidBy != null) "  ✓ сплачено" else "", 14f,
                if (d.paidBy != null) ui.ok else ui.text).apply { setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
        }
        card("Плани") {
            if (k.plans.isEmpty()) addView(ui.label("Ще немає. «+» угорі — інтернет, страховка, абонемент, відпустка…", 13.5f, ui.muted))
            k.plans.forEach { p ->
                val how = when (p.kind) { PlanKind.MONTHLY -> "щомісяця ${p.day ?: 1} числа"; PlanKind.EVERY_N -> "кожні ${p.everyMonths} міс від ${Fmt.dmy(p.date)}"; PlanKind.ONCE -> Fmt.dmy(p.date) }
                addView(LinearLayout(this@KoshelPlansActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(7), 0, ui.dp(7)); isClickable = true
                    addView(ui.label("${p.title} — ${Fmt.uah(Math.abs(p.kop))}", 15f)); addView(ui.label("$how · ${KoshForms.catName(p.category)}", 12f, ui.muted))
                    setOnClickListener { KoshForms.plan(this@KoshelPlansActivity, ui, store, p) { show() } }
                })
            }
        }
    }
}
