package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.kolesa.DueState
import ua.wristhub.core.kolesa.KForecast
import ua.wristhub.core.kolesa.Kind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Metrics
import ua.wristhub.core.kolesa.Mileage
import ua.wristhub.core.kolesa.Soon
import ua.wristhub.core.kolesa.Vehicle

/**
 * «Колеса» home: one vehicle per tab (or «Усі» — the money of every vehicle still owned): what is coming in 30 days and a
 * year, this month's spending, odometer, cost per km, consumption, the upcoming operations and payments, months.
 */
class KolesaActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KolesaStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "kolesa")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KolesaStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_kolesa, "Колеса",
            help = { SvitloHelpActivity.open(this, null, SvitloHelpActivity.TOPIC_KOLESA) },
            settings = { startActivity(Intent(this, KolesaSettingsActivity::class.java)) }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        KolesaJob.schedule(this); KursyJob.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        show()
        quickAdd()
        if (KursyJob.needed(this)) Thread { KursyJob.run(this); runOnUiThread { if (!isDestroyed) show() } }.start()
    }

    private fun today() = KolesaStore.today().toString()

    /** «Подвійний облік у USD»: dollars under the sums only when on. */
    private var dual = false
    private fun usdOf(k: Kolesa, kop: Long, t: String) = if (dual) KFmt.usdOf(k, kop, t) else ""
    private fun small(s: String) = s.trim().removePrefix("·").trim().ifEmpty { null }

    /** A «+ заправка / + зарядка» desktop shortcut: the vehicle's record form at once (once per launch). */
    private fun quickAdd() {
        val id = intent?.getStringExtra(EXTRA_ADD) ?: return
        intent.removeExtra(EXTRA_ADD)
        if (store.broken) return
        val v = store.load().vehicles.firstOrNull { it.id == id && !it.sold } ?: return
        store.setVehicle(v.id); show()
        KForms.record(this, ui, store, null, v.id, if (v.kind == Kind.EV) "charge" else "fuel") { show() }
    }

    private fun show() {
        body.removeAllViews()
        if (store.broken) { body.addView(ui.label("Файл даних «Коліс» пошкоджено — він збережений окремо. Віднови з експорту в ⚙.", 15f, ui.warn).apply { setPadding(0, ui.dp(16), 0, 0) }); return }
        val k = store.load()
        dual = ua.wristhub.core.kolesa.KDual.on(k)
        val shown = k.vehicles.filter { !it.hidden }
        if (shown.isEmpty()) {
            body.addView(ui.cardBox().apply {
                addView(ui.label("Додай свій транспорт — авто, бус, мотоцикл. Далі: заправки й витрати, типові операції з нагадуваннями в календарі, прогноз витрат.", 15f))
                addView(ui.pill("+ транспорт", true, 15f) { KForms.vehicle(this@KolesaActivity, ui, store, null, { show() }) { id -> store.setVehicle(id); KForms.templates(this@KolesaActivity, store, id) { show() } } },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(12) })
            })
            return
        }
        val sel = store.vehicleOf(k)
        val owned = shown.filter { !it.sold }
        body.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@KolesaActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(10), 0, 0)
                val tabs = shown.map { it.id to it.name } + if (owned.size > 1) listOf(KolesaStore.ALL to "Усі") else emptyList()
                tabs.forEach { (id, n) -> addView(ui.pill(n, id == sel, 14f) { store.setVehicle(id); show() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) }) }
            })
        })
        val v = k.vehicles.firstOrNull { it.id == sel }
        when {
            v == null -> all(k)
            v.sold -> sold(k, v)
            else -> one(k, v)
        }
    }

    private fun tile(into: LinearLayout, title: String, big: String, small: String?, color: Int = ui.text) = into.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 20f, color, bold = true))
        small?.let { addView(ui.label(it, 12.5f, ui.muted)) }
    }, LinearLayout.LayoutParams(0, -2, 1f))

    private fun row(vararg views: (LinearLayout) -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, ui.dp(6)); views.forEach { it(this) } }

    private fun money(k: Kolesa, id: String?) {
        val t = today()
        val month = Metrics.spent(k, id, t.substring(0, 8) + "01", t)
        body.addView(ui.cardBox().apply {
            val n30 = KForecast.window(k, id, t, 30); val y = KForecast.window(k, id, t, 365)
            fun more(days: Int) = KForecast.unknownIn(k, id, t, days).takeIf { it > 0 }?.let { " · ще $it без суми" } ?: ""
            addView(row({ tile(it, "Наступні 30 днів", "≈ " + KFmt.uah(n30), small(usdOf(k, n30, t) + more(30)), ui.accent) }, { tile(it, "Рік уперед", "≈ " + KFmt.uah(y), small(usdOf(k, y, t) + more(365))) }))
            addView(row({ tile(it, "Цей місяць витрачено", KFmt.uah(month.kop), if (!dual) null else if (month.noRate > 0) "$ —" else KFmt.usd(month.usdCents)) }))
        })
    }

    private fun one(k: Kolesa, v: Vehicle) {
        val t = today()
        money(k, v.id)
        body.addView(ui.cardBox().apply {
            val odo = Mileage.at(k, v.id, t, t)
            val perKm = Metrics.costPerKmKop(k, v.id, t)
            val cleanKm = Metrics.cleanCostPerKmKop(k, v.id, t)
            val p100 = Metrics.per100(k, v.id, t)
            addView(row({ tile(it, "Одометр", odo?.let { "≈ " + KFmt.km(it) } ?: "—", Mileage.speed(k, v.id, t)?.let { s -> "≈ ${Math.round(s)} км/день" } ?: "впиши пробіг") },
                { tile(it, "Кілометр · чистий", cleanKm?.let { KFmt.dec(it / 100.0, 2) + " ₴" } ?: "—",
                    if (perKm == null) "після ${Metrics.MIN_KM} км" else "повний ${KFmt.dec(perKm / 100.0, 2)} ₴ (з аксесуарами); капітальне — після продажу") }))
            val cons = listOfNotNull(p100.liters?.let { KFmt.dec(it, 1) + " л" }, p100.kwh?.let { KFmt.dec(it, 1) + " кВт·год" }).joinToString(" · ")
            addView(row({ tile(it, "На 100 км", if (cons.isEmpty()) "—" else "≈ $cons", p100.moneyKop?.let { m -> "≈ " + KFmt.uah(m) } ?: "потрібні 2 заправки з пробігом") }))
        })
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0); isBaselineAligned = false
            val quick = when (v.kind) { Kind.EV -> listOf("charge" to "+ зарядка"); Kind.HYBRID -> listOf("fuel" to "+ пальне", "charge" to "+ зарядка"); else -> listOf("fuel" to "+ заправка") }
            quick.forEach { (c, n) -> addView(ui.pill(n, true, 14f) { KForms.record(this@KolesaActivity, ui, store, null, v.id, c) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) }) }
            addView(ui.pill("+ витрата", false, 14f) { KForms.record(this@KolesaActivity, ui, store, null, v.id, "service") { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            addView(ui.pill("+ пробіг", false, 14f) { KForms.reading(this@KolesaActivity, ui, store, null, v.id) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f))
        })
        soon(k, v.id)
        months(k, v.id)
        links(v.id)
    }

    private fun all(k: Kolesa) {
        money(k, null)
        soon(k, null)
        months(k, null)
    }

    private fun sold(k: Kolesa, v: Vehicle) {
        val o = Metrics.ownership(k, v.id)
        body.addView(ui.cardBox().apply {
            addView(ui.label("Продано ${KFmt.dmy(v.soldOn)} — історія закрита", 14f, ui.muted))
            if (o != null) {
                addView(ui.label("Володіння коштувало", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
                if (dual) {
                    addView(ui.label(KFmt.usd(o.total.usdCents) + if (o.total.noRate > 0) " (без частини курсів)" else "", 26f, ui.accent, bold = true))
                    addView(ui.label(KFmt.uah(o.total.kop) + " · купівля + усі витрати − продаж", 13f, ui.muted))
                } else {
                    addView(ui.label(KFmt.uah(o.total.kop), 26f, ui.accent, bold = true))
                    addView(ui.label("купівля + усі витрати − продаж", 13f, ui.muted))
                }
                addView(row({ tile(it, "За ${o.months} міс.", if (dual) KFmt.usd(o.perMonth.usdCents) + "/міс" else KFmt.uah(o.perMonth.kop) + "/міс", if (dual) KFmt.uah(o.perMonth.kop) + "/міс" else null) },
                    { tile(it, o.km?.let { km -> "За ${KFmt.km(km)}" } ?: "Пробіг невідомий", o.perKmKop?.let { KFmt.dec(it / 100.0, 2) + " ₴/км" } ?: "—", null) }))
            }
        })
        months(k, v.id)
        links(v.id)
    }

    private fun soon(k: Kolesa, id: String?) {
        val t = today()
        val list = KForecast.soon(k, id, t).take(8)
        val names = k.vehicles.associate { it.id to it.name }
        body.addView(ui.cardBox().apply {
            addView(ui.label("Найближче", 15f, ui.muted))
            if (list.isEmpty()) addView(ui.label(if (id == null) "нічого не заплановано" else "нічого не заплановано — додай типові операції в «План»", 14f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
            list.forEach { s ->
                val late = when (s) { is Soon.OpDue -> s.due.state == DueState.OVERDUE; is Soon.Payment -> s.overdue }
                val near = s is Soon.OpDue && s.due.state == DueState.SOON
                val (title, sum) = when (s) {
                    is Soon.OpDue -> s.due.op.title to s.kop
                    is Soon.Payment -> "Платіж: ${s.deal.title}" to s.kop
                }
                val whenText = when (s) {
                    is Soon.OpDue -> listOfNotNull(s.date?.let { "≈ " + KFmt.dm(it) }, s.due.kmLeft?.let { if (it > 0) "через ${KFmt.km(it)}" else "пробіг минув" }).joinToString(" · ").ifEmpty { "дату не порахувати" }
                    is Soon.Payment -> KFmt.dm(s.date)
                }
                addView(LinearLayout(this@KolesaActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
                    addView(LinearLayout(this@KolesaActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(title + if (id == null) " · ${names[s.vehicleId]}" else "", 15f, if (late) ui.warn else ui.text))
                        addView(ui.label(whenText + if (late) " · прострочено" else "", 12.5f, if (late) ui.warn else if (near) ui.accent else ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(this@KolesaActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(ui.label(sum?.let { KFmt.uah(it) } ?: "сума ?", 14f, if (sum == null) ui.muted else ui.text))
                        sum?.takeIf { dual }?.let { addView(ui.label(KFmt.usdOf(k, it, t), 12f, ui.muted)) }
                    })
                    addView(ui.label("›", 22f, ui.muted).apply { setPadding(ui.dp(8), 0, 0, 0) })
                    setOnClickListener {
                        when (s) {
                            is Soon.OpDue -> KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.PLAN, s.vehicleId)
                            is Soon.Payment -> KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.DEALS, s.vehicleId)
                        }
                    }
                })
            }
        })
    }

    private fun months(k: Kolesa, id: String?) {
        val ms = KForecast.months(k, id, today())
        if (ms.all { it.factKop + it.opsKop + it.usageKop + it.dealsKop == 0L }) return
        body.addView(ui.cardBox().apply {
            addView(ui.label("По місяцях, тис. ₴", 15f, ui.muted))
            addView(MonthBarsView(this@KolesaActivity).apply {
                money = true
                highlight = today().substring(0, 7)
                bars = ms.map { m -> MonthBarsView.Bar(m.month, listOf(ui.ok to m.factKop / 100_000f, ui.accent to m.opsKop / 100_000f,
                    Color.parseColor("#5C6670") to m.usageKop / 100_000f, Color.parseColor("#5B8DEF") to m.dealsKop / 100_000f)) }
            }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(6) })
            val unknown = ms.sumOf { it.unknownOps }
            addView(ui.legend(this@KolesaActivity, listOf(LegendItem(ui.ok, "витрачено"), LegendItem(ui.accent, "планові операції"),
                LegendItem(Color.parseColor("#5C6670"), "пальне й зарядка (середнє)"), LegendItem(Color.parseColor("#5B8DEF"), "платежі за домовленостями")),
                notes = if (unknown > 0) listOf("ще $unknown операцій без суми") else emptyList()))
        })
    }

    private fun links(id: String) {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0); isBaselineAligned = false
            listOf(KolesaListActivity.RECORDS to "Записи", KolesaListActivity.PLAN to "План", KolesaListActivity.DEALS to "Домовленості").forEach { (m, n) ->
                addView(ui.pill(n, false, 13f) { KolesaListActivity.open(this@KolesaActivity, m, id) }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            }
        })
    }

    companion object {
        fun open(c: Context) = c.startActivity(Intent(c, KolesaActivity::class.java))
        const val EXTRA_ADD = "add"
    }
}
