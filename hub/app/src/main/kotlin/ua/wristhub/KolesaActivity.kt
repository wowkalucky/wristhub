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
import ua.wristhub.core.kolesa.CapitalGap
import ua.wristhub.core.kolesa.Group
import ua.wristhub.core.kolesa.KDefaults
import ua.wristhub.core.kolesa.KFact
import ua.wristhub.core.kolesa.inUsd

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

    /** «Подвійний облік у USD»: the other currency under the main sums only when on. */
    private var dual = false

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

    private fun row(vararg views: (LinearLayout) -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, ui.dp(6)); views.forEach { it(this) } }

    private val groupColor = mapOf(Group.USE to Color.parseColor("#4CC9F0"), Group.SERVICE to Color.parseColor("#FF7A1A"),
        Group.MANDATORY to Color.parseColor("#B388FF"), Group.OWNERSHIP to Color.parseColor("#8D99A6"))
    private val capitalColor = Color.parseColor("#5B8DEF")

    /** Capital can be counted: a vehicle still owned with a purchase or «Купівля» records. */
    private fun hasCapital(k: Kolesa, id: String?) = k.vehicles.filter { !it.sold && (id == null || it.id == id) }.any { v ->
        v.buyKop != null || v.buyUsdCents != null || k.records.any { it.vehicleId == v.id && it.catId == "buy" } }

    /** ₴ | $ and «капітальні» under the tabs. */
    private fun switches(k: Kolesa, id: String?, sold: Boolean) {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, 0)
            addView(ui.pill("₴", !k.inUsd, 13f) { store.update { it.copy(currency = "UAH") }; show() }, LinearLayout.LayoutParams(ui.dp(48), -2).apply { rightMargin = ui.dp(4) })
            addView(ui.pill("$", k.inUsd, 13f) { store.update { it.copy(currency = "USD") }; show() }, LinearLayout.LayoutParams(ui.dp(48), -2))
            addView(android.view.View(this@KolesaActivity), LinearLayout.LayoutParams(0, 1, 1f))
            if (!sold && hasCapital(k, id)) {
                addView(ui.label("капітальні", 14f, ui.muted).apply { setPadding(0, 0, ui.dp(6), 0) })
                addView(ui.switch(k.withCapital) { on -> store.update { it.copy(withCapital = on) }; show() })
            }
        })
    }

    private fun col(title: String, big: String, vararg small: Pair<String, Int>, onClick: (() -> Unit)?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 20f, bold = true))
        small.forEach { (t, c) -> if (t.isNotEmpty()) addView(ui.label(t, 12.5f, c)) }
        onClick?.let { f -> setOnClickListener { f() } }
    }

    /** Card 1: technical (odometer, km a day, consumption) and economic (the kilometre). */
    private fun pulse(k: Kolesa, v: Vehicle) {
        val t = today()
        val odo = Mileage.at(k, v.id, t, t)
        val speed = Mileage.speed(k, v.id, t)
        val p100 = Metrics.per100(k, v.id, t)
        val cons = listOfNotNull(p100.liters?.let { KFmt.dec(it, 1) + " л" }, p100.kwh?.let { KFmt.dec(it, 1) + " кВт·год" }).joinToString(" · ")
        val clean = Metrics.cleanCostPerKmKop(k, v.id, t); val full = Metrics.costPerKmKop(k, v.id, t)
        val capOn = k.withCapital && hasCapital(k, v.id)
        val cap = if (capOn) Metrics.capitalPerKmKop(k, v.id, t) else null
        body.addView(ui.cardBox().apply {
            addView(LinearLayout(this@KolesaActivity).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(col("Одометр", odo?.let { "≈ " + KFmt.km(it) } ?: "—",
                    (speed?.let { "≈ ${Math.round(it)} км/день ›" } ?: "впиши пробіг ›") to ui.accent,
                    (if (cons.isEmpty()) "" else "≈ $cons / 100 км") to ui.muted) { KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.MILEAGE, v.id) },
                    LinearLayout.LayoutParams(0, -2, 1f))
                val right = when {
                    cap == null -> col("Кілометр · чистий", clean?.let { KFmt.perKm(k, it, t) } ?: "—",
                        (full?.let { "повний ${KFmt.perKm(k, it, t)} ›" } ?: "після ${Metrics.MIN_KM} км") to ui.muted) { KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.KM, v.id) }
                    cap.gap == CapitalGap.NO_ESTIMATE -> col("Кілометр · капітальний", "—", "впиши орієнтовну ціну продажу ›" to ui.accent) {
                        KForms.vehicle(this@KolesaActivity, ui, store, v, { show() }) }
                    cap.gap == CapitalGap.FEW_KM -> col("Кілометр · капітальний", "—", "після ${Metrics.MIN_KM} км" to ui.muted) { KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.KM, v.id) }
                    else -> col("Кілометр · капітальний", cap.perKmKop?.let { KFmt.perKm(k, it, t) } ?: "—",
                        (clean?.let { "чистий ${KFmt.perKm(k, it, t)} ›" } ?: "") to ui.muted,
                        (cap.estOn?.let { "оцінка від ${it.substring(5, 7)}.${it.substring(0, 4)}" + if (Metrics.estimateStale(v, t)) " · онови" else "" } ?: "") to
                            (if (Metrics.estimateStale(v, t)) ui.warn else ui.muted)) { KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.KM, v.id) }
                }
                addView(right, LinearLayout.LayoutParams(0, -2, 1f))
            })
        })
    }

    /** «Усі»: a row per vehicle still owned. */
    private fun fleet(k: Kolesa) {
        val t = today()
        body.addView(ui.cardBox().apply {
            k.vehicles.filter { !it.hidden && !it.sold }.forEach { v ->
                addView(LinearLayout(this@KolesaActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(6))
                    addView(LinearLayout(this@KolesaActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(v.name, 15f, bold = true))
                        addView(ui.label(listOfNotNull(Mileage.at(k, v.id, t, t)?.let { "≈ " + KFmt.km(it) }, Mileage.speed(k, v.id, t)?.let { "≈ ${Math.round(it)} км/день" }).joinToString(" · ").ifEmpty { "пробіг невідомий" }, 12.5f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(Metrics.cleanCostPerKmKop(k, v.id, t)?.let { KFmt.perKm(k, it, t) + "/км" } ?: "—", 15f))
                    addView(ui.label("›", 22f, ui.muted).apply { setPadding(ui.dp(8), 0, 0, 0) })
                    setOnClickListener { store.setVehicle(v.id); show() }
                })
            }
        })
    }

    /** The fact chart: whole history by group (capital its own colour), clipped where one month dwarfs the rest. */
    fun factChart(k: Kolesa, id: String?, onTap: (String) -> Unit): android.view.View? {
        val withCap = k.withCapital && hasCapital(k, id)
        val ms = KFact.months(k, id, today(), withCap)
        if (ms.isEmpty()) return null
        val clip = KFact.clipAt(ms.map { if (k.inUsd) it.total.usdCents else it.total.kop })
        val clipped = ArrayList<String>()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(MonthBarsView(this).apply {
            money = true; highlight = today().substring(0, 7); yearLabels = ms.size > 24
            bars = ms.map { m ->
                val parts = Group.values().mapNotNull { g -> m.groups[g]?.let { groupColor.getValue(g) to KFmt.chart(k, it) } } +
                    listOfNotNull((capitalColor to KFmt.chart(k, m.capital)).takeIf { it.second > 0f })
                val total = parts.sumOf { it.second.toDouble() }.toFloat()
                val cap = clip?.let { KFmt.chartMinor(k, it) }
                if (cap != null && total > cap) { clipped += "${MonthBarsPainter.label(m.month)}: ${KFmt.money(k, m.total)}"; MonthBarsView.Bar(m.month, parts.map { it.first to it.second * cap / total }) }
                else MonthBarsView.Bar(m.month, parts)
            }
            this.onTap = onTap
        }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(6) })
        val present = Group.values().filter { g -> ms.any { it.groups[g] != null } }
        box.addView(ui.legend(this, present.map { LegendItem(groupColor.getValue(it), KDefaults.groupName.getValue(it).lowercase()) } +
            listOfNotNull(LegendItem(capitalColor, "капітальні").takeIf { ms.any { it.capital.kop != 0L || it.capital.usdCents != 0L } }),
            notes = clipped.map { "$it — стовпчик обрізано" } + listOf(KFmt.unit(k))))
        return box
    }

    private fun factCard(k: Kolesa, id: String?) {
        val h = KFact.header(k, id, today())
        val chart = factChart(k, id) { m -> KolesaListActivity.open(this, KolesaListActivity.RECORDS, id ?: return@factChart, m) }
        body.addView(ui.cardBox().apply {
            addView(LinearLayout(this@KolesaActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label("Факт" + if (id != null) " ›" else "", 15f, ui.muted))
                addView(ui.label("цей місяць ${KFmt.money(k, h.thisMonth)}" + (h.avg12?.let { " · сер. ${KFmt.money(k, it)}/міс" } ?: "") +
                    if (k.withCapital && hasCapital(k, id)) " · без капітальних" else "", 15f))
                if (dual) addView(ui.label("цей місяць ${KFmt.moneyOther(k, h.thisMonth)}" + (h.avg12?.let { " · сер. ${KFmt.moneyOther(k, it)}/міс" } ?: ""), 12.5f, ui.muted))
                if (id != null) setOnClickListener { KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.RECORDS, id) }
            })
            chart?.let { addView(it) } ?: addView(ui.label("записів ще немає", 14f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        })
    }

    /** One upcoming operation or payment. */
    private fun soonRow(into: LinearLayout, k: Kolesa, s: Soon, all: Boolean) {
        val t = today()
        val names = k.vehicles.associate { it.id to it.name }
        val late = when (s) { is Soon.OpDue -> s.due.state == DueState.OVERDUE; is Soon.Payment -> s.overdue }
        val near = s is Soon.OpDue && s.due.state == DueState.SOON
        val (title, sum) = when (s) { is Soon.OpDue -> s.due.op.title to s.kop; is Soon.Payment -> "Платіж: ${s.deal.title}" to s.kop }
        val whenText = when (s) {
            is Soon.OpDue -> listOfNotNull(s.date?.let { "≈ " + KFmt.dm(it) }, s.due.kmLeft?.let { if (it > 0) "через ${KFmt.km(it)}" else "пробіг минув" }).joinToString(" · ").ifEmpty { "дату не порахувати" }
            is Soon.Payment -> KFmt.dm(s.date)
        }
        into.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
            addView(LinearLayout(this@KolesaActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label(title + if (all) " · ${names[s.vehicleId]}" else "", 15f, if (late) ui.warn else ui.text))
                addView(ui.label(whenText + if (late) " · прострочено" else "", 12.5f, if (late) ui.warn else if (near) ui.accent else ui.muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.label(sum?.let { KFmt.moneyKop(k, it, t) } ?: "сума ?", 14f, if (sum == null) ui.muted else ui.text))
        })
    }

    /** The next 90 days: sum, events, the nearest three, a 13-week heatmap. */
    private fun expectedCard(k: Kolesa, id: String?) {
        val t = today()
        val q = KForecast.quarter(k, id, t)
        body.addView(ui.cardBox().apply {
            addView(ui.label("Очікувані · 90 днів" + if (id != null) " ›" else "", 15f, ui.muted))
            addView(ui.label("≈ ${KFmt.moneyKop(k, q.sumKop, t)} · ${q.events} ${events(q.events)}", 18f, bold = true))
            val notes = listOfNotNull(q.unknown.takeIf { it > 0 }?.let { "ще $it без суми" }, q.undated.takeIf { it > 0 }?.let { "$it без дати" })
            if (notes.isNotEmpty()) addView(ui.label(notes.joinToString(" · "), 12.5f, ui.muted))
            val start = java.time.LocalDate.parse(q.start)
            val days = listOf("пн", "вт", "ср", "чт", "пт", "сб", "нд")
            addView(HeatmapView(this@KolesaActivity).apply {
                color = ui.accent; warn = Color.parseColor("#E5484D")
                rowLabels = days
                colLabels = (0 until 13).map { w -> start.plusWeeks(w.toLong()).let { d -> if (w == 0 || d.dayOfMonth <= 7) MonthBarsPainter.label(d.toString().substring(0, 7), false) else "" } }
                rows = (0 until 7).map { dow -> (0 until 13).map { w ->
                    val d = start.plusDays(w * 7L + dow).toString()
                    val load = q.days[d]
                    when {
                        d < t -> HeatmapView.Cell(0f, HeatmapView.State.MUTED)
                        load == null -> HeatmapView.Cell(0f)
                        load.overdue -> HeatmapView.Cell(load.kop.toFloat(), HeatmapView.State.WARN)
                        load.kop == 0L && load.unknown > 0 -> HeatmapView.Cell(0f, HeatmapView.State.OUTLINE)
                        else -> HeatmapView.Cell(load.kop.toFloat())
                    }
                } }
                if (id != null) onTap = { _, _ -> KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.PLAN, id) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
            if (q.nearest.isEmpty()) addView(ui.label(if (id == null) "нічого не заплановано" else "нічого не заплановано — додай типові операції в «План»", 14f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
            q.nearest.forEach { soonRow(this, k, it, id == null) }
            if (id != null) setOnClickListener { KolesaListActivity.open(this@KolesaActivity, KolesaListActivity.PLAN, id) }
        })
    }

    private fun events(n: Int) = when { n % 10 == 1 && n % 100 != 11 -> "подія"; n % 10 in 2..4 && n % 100 !in 12..14 -> "події"; else -> "подій" }

    private fun quick(v: Vehicle) {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0); isBaselineAligned = false
            val quick = when (v.kind) { Kind.EV -> listOf("charge" to "+ зарядка"); Kind.HYBRID -> listOf("fuel" to "+ пальне", "charge" to "+ зарядка"); else -> listOf("fuel" to "+ заправка") }
            quick.forEach { (c, n) -> addView(ui.pill(n, true, 14f) { KForms.record(this@KolesaActivity, ui, store, null, v.id, c) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) }) }
            addView(ui.pill("+ витрата", false, 14f) { KForms.record(this@KolesaActivity, ui, store, null, v.id, "service") { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            addView(ui.pill("+ пробіг", false, 14f) { KForms.reading(this@KolesaActivity, ui, store, null, v.id) { show() } }.fit(14f), LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    private fun one(k: Kolesa, v: Vehicle) {
        switches(k, v.id, false)
        pulse(k, v)
        factCard(k, v.id)
        expectedCard(k, v.id)
        quick(v)
    }

    private fun all(k: Kolesa) {
        switches(k, null, false)
        fleet(k)
        factCard(k, null)
        expectedCard(k, null)
    }

    private fun sold(k: Kolesa, v: Vehicle) {
        switches(k, v.id, true)
        val o = Metrics.ownership(k, v.id)
        body.addView(ui.cardBox().apply {
            addView(ui.label("Продано ${KFmt.dmy(v.soldOn)} — історія закрита", 14f, ui.muted))
            if (o != null) {
                addView(ui.label("Володіння коштувало", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
                addView(ui.label(KFmt.money(k, o.total) + if (k.inUsd && o.total.noRate > 0) " (без частини курсів)" else "", 26f, ui.accent, bold = true))
                addView(ui.label((if (dual) KFmt.moneyOther(k, o.total) + " · " else "") + "купівля + усі витрати − продаж", 13f, ui.muted))
                addView(row({ tile(it, "За ${o.months} міс.", KFmt.money(k, o.perMonth) + "/міс", null) },
                    { tile(it, o.km?.let { km -> "За ${KFmt.km(km)}" } ?: "Пробіг невідомий", o.perKmKop?.let { KFmt.perKm(k, it, today()) + "/км" } ?: "—", null) }))
            }
        })
        factCard(k, v.id)
    }

    private fun tile(into: LinearLayout, title: String, big: String, small: String?) = into.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 20f, bold = true))
        small?.let { addView(ui.label(it, 12.5f, ui.muted)) }
    }, LinearLayout.LayoutParams(0, -2, 1f))

    companion object {
        fun open(c: Context) = c.startActivity(Intent(c, KolesaActivity::class.java))
        const val EXTRA_ADD = "add"
    }
}
