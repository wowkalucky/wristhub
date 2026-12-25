package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.kolesa.DueState
import ua.wristhub.core.kolesa.Dues
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.money.DealBook
import ua.wristhub.core.money.Paid
import ua.wristhub.core.money.Terms

/** One vehicle's records (by month), plan (operations with their due) or deals (paid, left, next payments). */
class KolesaListActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KolesaStore
    private lateinit var body: LinearLayout
    private lateinit var mode: String
    private lateinit var vid: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "kolesa")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KolesaStore(this)
        mode = intent.getStringExtra(EXTRA_MODE) ?: RECORDS
        vid = intent.getStringExtra(EXTRA_VEHICLE) ?: run { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        val name = store.load().vehicles.firstOrNull { it.id == vid }?.name ?: ""
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(ui.label(when (mode) { PLAN -> "План"; DEALS -> "Домовленості"; else -> "Записи" } + " · $name", 22f, bold = true))
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); show() }

    private fun today() = KolesaStore.today().toString()

    private var dual = false

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        dual = ua.wristhub.core.kolesa.KDual.on(k)
        if (k.vehicles.none { it.id == vid }) { finish(); return }
        when (mode) { PLAN -> plan(k); DEALS -> deals(k); else -> records(k) }
    }

    private fun line(title: String, sub: String, right: String?, color: Int = ui.text, subColor: Int = ui.muted, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
        addView(LinearLayout(this@KolesaListActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.label(title, 15f, color)); if (sub.isNotEmpty()) addView(ui.label(sub, 12.5f, subColor))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        right?.let { addView(ui.label(it, 14f)) }
        setOnClickListener { onClick() }
    }

    private fun records(k: Kolesa) {
        val v = k.vehicles.first { it.id == vid }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0); isBaselineAligned = false
            addView(ui.pill("+ запис", true, 14f) { KForms.record(this@KolesaListActivity, ui, store, null, vid, null) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            addView(ui.pill("+ пробіг", false, 14f) { KForms.reading(this@KolesaListActivity, ui, store, null, vid) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f))
        })
        val cats = k.categories.associate { it.id to it.name }
        val items = k.records.filter { it.vehicleId == vid }.map { it.date to it } + k.readings.filter { it.vehicleId == vid }.map { it.date to it }
        if (items.isEmpty() && v.boughtOn == null) { body.addView(ui.label("Записів ще немає.", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        items.sortedByDescending { it.first }.groupBy { it.first.substring(0, 7) }.forEach { (month, rows) ->
            body.addView(ui.cardBox().apply {
                val sum = rows.mapNotNull { (it.second as? ua.wristhub.core.kolesa.Rec)?.takeIf { r -> r.catId != "buy" }?.kop }.sum()
                addView(LinearLayout(this@KolesaListActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(ui.label(month.substring(5, 7) + "." + month.substring(0, 4), 15f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(KFmt.uah(sum), 15f, ui.muted))
                })
                rows.forEach { (_, x) ->
                    when (x) {
                        is ua.wristhub.core.kolesa.Rec -> addView(line("${KFmt.dm(x.date)} · ${cats[x.catId] ?: x.catId}" + (x.opId?.let { id -> k.ops.firstOrNull { it.id == id }?.let { " · ${it.title}" } } ?: ""),
                            listOfNotNull(x.km?.let { KFmt.km(it) }, x.qty?.let { q -> KFmt.dec(q, 1) + if (x.catId == "charge") " кВт·год" else " л" }, x.place.takeIf { it.isNotEmpty() }, x.note.takeIf { it.isNotEmpty() }).joinToString(" · "),
                            KFmt.uah(x.kop) + (x.usdCents?.takeIf { dual }?.let { "\n" + KFmt.usd(it) } ?: "")) { KForms.record(this@KolesaListActivity, ui, store, x, vid, null) { show() } })
                        is ua.wristhub.core.kolesa.Reading -> addView(line("${KFmt.dm(x.date)} · пробіг", KFmt.km(x.km), null, ui.muted) { KForms.reading(this@KolesaListActivity, ui, store, x, vid) { show() } })
                    }
                }
            })
        }
        v.boughtOn?.let { body.addView(ui.label("Куплено ${KFmt.dmy(it)}" + (v.buyUsdCents?.takeIf { dual }?.let { c -> " за ${KFmt.usd(c)}" } ?: v.buyKop?.let { c -> " за ${KFmt.uah(c)}" } ?: "") +
            (v.buyKm?.let { " · ${KFmt.km(it)}" } ?: ""), 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }) }
    }

    private fun plan(k: Kolesa) {
        val v = k.vehicles.first { it.id == vid }
        val t = today()
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0); isBaselineAligned = false
            addView(ui.pill("+ операція", true, 14f) { KForms.op(this@KolesaListActivity, ui, store, null, vid) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            addView(ui.pill("Типові…", false, 14f) { KForms.templates(this@KolesaListActivity, store, vid) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f))
        })
        val ops = k.ops.filter { it.vehicleId == vid }
        if (ops.isEmpty()) { body.addView(ui.label("Операцій ще немає — візьми «Типові…» для ${KFmt.kindName[v.kind]} і поправ інтервали під мануал свого транспорту.", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        body.addView(ui.cardBox().apply {
            ops.map { Dues.of(k, it, t) }.sortedWith(compareBy({ if (!it.op.on) 2 else if (it.state == DueState.OVERDUE) 0 else 1 }, { it.date ?: "9999" })).forEach { d ->
                val every = listOfNotNull(d.op.everyKm?.let { KFmt.km(it) }, d.op.everyMonths?.let { "$it міс." }).joinToString(" / ").let { if (it.isEmpty()) "разова" else "кожні $it" }
                val due = listOfNotNull(d.date?.let { "≈ " + KFmt.dmy(it) + if (d.by == ua.wristhub.core.kolesa.DueBy.KM) " (за пробігом)" else "" },
                    d.kmLeft?.let { if (it > 0) "через ${KFmt.km(it)}" else "пробіг минув" }).joinToString(" · ").ifEmpty { "дату не порахувати — впиши пробіг" }
                val color = when { !d.op.on -> ui.muted; d.state == DueState.OVERDUE -> ui.warn; d.state == DueState.SOON -> ui.accent; else -> ui.muted }
                addView(LinearLayout(this@KolesaListActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(line(d.op.title + if (!d.op.on) " · вимкнена" else "", "$every\n${if (d.op.on) due else "не нагадує"}" + if (d.state == DueState.OVERDUE && d.op.on) " · прострочено" else "",
                        null, if (d.op.on) ui.text else ui.muted, color) { KForms.op(this@KolesaListActivity, ui, store, d.op, vid) { show() } }, LinearLayout.LayoutParams(0, -2, 1f))
                    if (d.op.on) addView(ui.pill("Виконано", false, 13f) { KForms.record(this@KolesaListActivity, ui, store, null, vid, null, d.op.id) { show() } })
                })
            }
        })
    }

    private fun deals(k: Kolesa) {
        val t = today()
        val book = DealBook(k.rates, k.mainRate, t)
        body.addView(ui.pill("+ домовленість", true, 14f) { KForms.deal(this, ui, store, null, vid) { show() } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(12) })
        val deals = k.deals.filter { it.vehicleId == vid }
        if (deals.isEmpty()) { body.addView(ui.label("Кредит, лізинг чи розстрочка: загальна сума, наступні платежі з датами — вони з'являться в календарі. Сплачене — записи «за домовленістю».", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        deals.forEach { d ->
            val terms = Terms(d.totalKop, d.totalUsdCents, d.planned)
            val paid = k.records.filter { it.dealId == d.id }.map { Paid(it.date, it.kop, it.usdCents) }
            body.addView(ui.cardBox().apply {
                addView(line(d.title + (d.party.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
                    "сплачено ${KFmt.uah(paid.sumOf { it.kop })} · залишок " + (book.remaining(terms, paid)?.let { KFmt.uah(it) } ?: "—"),
                    d.totalUsdCents?.takeIf { dual }?.let { KFmt.usd(it) } ?: d.totalKop?.let { KFmt.uah(it) } ?: book.remaining(terms, paid)?.let { "≈ " + KFmt.uah(it + paid.sumOf { x -> x.kop }) }) { KForms.deal(this@KolesaListActivity, ui, store, d, vid) { show() } })
                val open = book.openPlanned(terms, paid).map { it.first }.toSet()
                d.planned.forEach { p ->
                    val late = p in open && p.date != null && p.date!! < t
                    addView(line("  ${KFmt.dmy(p.date)}" + when { p !in open -> " · сплачено"; late -> " · прострочено"; else -> "" },
                        "", p.usdCents?.takeIf { dual }?.let { KFmt.usd(it) } ?: KFmt.uah(book.plannedKop(p)), if (late) ui.warn else if (p in open) ui.text else ui.muted) {
                        KForms.payment(this@KolesaListActivity, ui, store, d, p) { show() } })
                }
                book.warning(terms, paid)?.let { addView(ui.label(it, 12.5f, ui.warn)) }
                if (!book.isClosed(terms, paid)) addView(ui.pill("+ платіж", false, 13f) { KForms.payment(this@KolesaListActivity, ui, store, d, null) { show() } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(6) })
            })
        }
    }

    companion object {
        const val RECORDS = "records"; const val PLAN = "plan"; const val DEALS = "deals"; const val MILEAGE = "mileage"; const val KM = "km"
        private const val EXTRA_MODE = "mode"; private const val EXTRA_VEHICLE = "vehicle"; private const val EXTRA_MONTH = "month"
        fun open(c: Context, mode: String, vehicleId: String, month: String? = null) =
            c.startActivity(Intent(c, KolesaListActivity::class.java).putExtra(EXTRA_MODE, mode).putExtra(EXTRA_VEHICLE, vehicleId).putExtra(EXTRA_MONTH, month))
    }
}
