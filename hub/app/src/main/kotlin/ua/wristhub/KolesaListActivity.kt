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
import ua.wristhub.core.kolesa.Metrics
import ua.wristhub.core.kolesa.Mileage
import ua.wristhub.core.kolesa.inUsd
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
    private lateinit var page: android.view.View
    /** Scroll here once drawn: a month of «Записи», or the deals of «План». */
    private var month: String? = null
    private val anchors = HashMap<String, android.view.View>()
    /** The anchor to scroll to — again once «З Кошелів» fills in above it (it loads in the background). */
    private var pending: String? = null
    private fun scrollToPending() { pending?.let { a -> anchors[a]?.let { v -> page.post { (page as? android.widget.ScrollView)?.smoothScrollTo(0, v.top + body.top) } } } }
    /** «З Кошелів» rows already recorded or skipped: gone at once, before the link is written. */
    private val handled = HashSet<String>()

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
            addView(ui.label(when (mode) { PLAN, DEALS -> "План"; MILEAGE -> "Пробіг"; KM -> "Кілометр"; else -> "Записи" } + " · $name", 22f, bold = true))
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        page = ui.page(root); setContentView(page)
        month = intent.getStringExtra(EXTRA_MONTH)
    }

    override fun onResume() { super.onResume(); show() }

    private fun today() = KolesaStore.today().toString()

    private var dual = false

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        dual = ua.wristhub.core.kolesa.KDual.on(k)
        if (k.vehicles.none { it.id == vid }) { finish(); return }
        anchors.clear()
        when (mode) { PLAN, DEALS -> { plan(k); dealsSection(k) }; MILEAGE -> mileage(k); KM -> km(k); else -> records(k) }
        val target = if (mode == DEALS) "deals" else month
        pending = target
        scrollToPending()
        if (mode == DEALS) mode = PLAN
        month = null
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
        val t = today()
        if (!v.sold) body.addView(KCharts.panel(this, ui, store, k, v, t, { open(this, MILEAGE, vid) }, { open(this, KM, vid) }) { show() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        body.addView(ui.pill("+ запис", true, 14f) { KForms.record(this, ui, store, null, vid, null) { show() } }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        KCharts.fact(this, ui, k, vid, t) { m -> anchors[m]?.let { a -> (page as? android.widget.ScrollView)?.smoothScrollTo(0, a.top + body.top) } }?.let { chart ->
            body.addView(ui.cardBox().apply { addView(chart) })
        }
        inbox(k, v)
        val cats = k.categories.associate { it.id to it.name }
        val withCap = k.withCapital && KCharts.hasCapital(k, vid)
        val totals = ua.wristhub.core.kolesa.KFact.months(k, vid, t, withCap).associate { it.month to it.total }
        val recs = k.records.filter { it.vehicleId == vid }
        if (recs.isEmpty() && v.boughtOn == null) { body.addView(ui.label("Записів ще немає.", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        recs.sortedByDescending { it.date }.groupBy { it.date.substring(0, 7) }.forEach { (month, rows) ->
            body.addView(ui.cardBox().apply {
                anchors[month] = this
                addView(LinearLayout(this@KolesaListActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(ui.label(month.substring(5, 7) + "." + month.substring(0, 4), 15f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(totals[month]?.let { KFmt.money(k, it) } ?: "", 15f, ui.muted))
                })
                rows.forEach { x ->
                    addView(line("${KFmt.dm(x.date)} · ${cats[x.catId] ?: x.catId}" + (x.opId?.let { id -> k.ops.firstOrNull { it.id == id }?.let { " · ${it.title}" } } ?: ""),
                        listOfNotNull(x.km?.let { KFmt.km(it) }, x.qty?.let { q -> KFmt.dec(q, 1) + if (x.catId == "charge") " кВт·год" else " л" }, x.place.takeIf { it.isNotEmpty() }, x.note.takeIf { it.isNotEmpty() }).joinToString(" · "),
                        KFmt.uah(x.kop) + (x.usdCents?.takeIf { dual }?.let { "\n" + KFmt.usd(it) } ?: "")) { KForms.record(this@KolesaListActivity, ui, store, x, vid, null) { show() } })
                }
            })
        }
        v.boughtOn?.let { body.addView(ui.label("Куплено ${KFmt.dmy(it)}" + (v.buyUsdCents?.takeIf { dual }?.let { c -> " за ${KFmt.usd(c)}" } ?: v.buyKop?.let { c -> " за ${KFmt.uah(c)}" } ?: "") +
            (v.buyKm?.let { " · ${KFmt.km(it)}" } ?: ""), 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }) }
    }

    /** «З Кошелів»: transport spending of the bank with no record here; loaded off the main thread (the «Кошелі» file is big). */
    private fun inbox(k: Kolesa, v: ua.wristhub.core.kolesa.Vehicle) {
        if (!Lab.on(this, "koshel")) return
        val box = ui.cardBox().apply { visibility = android.view.View.GONE }
        body.addView(box)
        val t = today()
        Thread {
            val ks = KoshelStore(this)
            val kk = ks.load()
            val list = if (kk.ops.isEmpty()) emptyList() else ua.wristhub.core.kolesa.KolesaInbox.candidates(k, kk, ks.records(kk), vid, t)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val list = list.filter { it.opId !in handled }
                if (list.isEmpty()) { pending = null; return@runOnUiThread }
                val cats = k.categories.associate { it.id to it.name }
                val groups = ua.wristhub.core.kolesa.KolesaInbox.groups(list)
                box.visibility = android.view.View.VISIBLE
                box.addView(ui.label("З Кошелів · ${list.size} без запису", 15f, ui.accent, bold = true))
                box.addView(ui.label("Витрати на авто, які банк бачив, а тут їх немає. «Записати» — додасть записи й зв'яже з операціями (рахуються один раз); «не авто» — сховати отримувача з цього списку.", 12.5f, ui.muted))
                // Which vehicle the records go to: this page's by default, any other one the owner picks.
                val active = k.vehicles.filter { !it.sold && !it.hidden }.ifEmpty { listOf(v) }
                var target = vid
                if (active.size > 1) {
                    val chips = mutableListOf<android.widget.Button>()
                    box.addView(ui.label("Записувати на:", 13f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
                    box.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(4), 0, ui.dp(4))
                        active.forEach { x ->
                            addView(ui.pill(x.name, x.id == target, 13f) {
                                target = x.id
                                chips.forEachIndexed { i, c -> val on = active[i].id == target; c.background = ui.round(if (on) ui.accent else ui.field, 22); c.setTextColor(if (on) android.graphics.Color.BLACK else ui.text) }
                            }.also { chips += it }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                        }
                    })
                }
                groups.forEach { g ->
                    val ops = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = android.view.View.GONE }
                    val row = LinearLayout(this)
                    box.addView(row.apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, ui.dp(2))
                        addView(LinearLayout(this@KolesaListActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(ui.label(g.title + if (g.ops.size > 1) " ›" else "", 15f))
                            addView(ui.label("${g.ops.size} · ${KFmt.uah(g.kop)} → ${cats[g.catId] ?: g.catId}", 12.5f, ui.muted))
                            setOnClickListener { ops.visibility = if (ops.visibility == android.view.View.GONE) android.view.View.VISIBLE else android.view.View.GONE }
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ui.pill("записати", true, 13f) {
                            if (g.ops.all { it.opId in handled }) return@pill
                            val one = g.ops.size == 1
                            if (one) {
                                val op = g.ops.single()
                                val pre = ua.wristhub.core.kolesa.Rec("", target, op.date, op.kop, catId = op.catId, place = g.title.take(40))
                                KForms.record(this@KolesaListActivity, ui, store, null, target, op.catId, prefill = pre,
                                    saved = { r -> handled += op.opId; row.visibility = android.view.View.GONE; ops.visibility = android.view.View.GONE
                                        Thread { ks.update { ua.wristhub.core.kolesa.KolesaInbox.link(it, op.opId, r.id) }; runOnUiThread { if (!isDestroyed) show() } }.start() }) { }
                            } else android.app.AlertDialog.Builder(this@KolesaListActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setMessage("Записати ${g.ops.size} ${opsWord(g.ops.size)} «${g.title}» як «${cats[g.catId] ?: g.catId}» на ${k.vehicles.firstOrNull { it.id == target }?.name ?: ""}? Кожна стане записом зі своєю датою й сумою; виправити можна потім.")
                                .setPositiveButton("Записати") { _, _ ->
                                    handled += g.ops.map { it.opId }; row.visibility = android.view.View.GONE; ops.visibility = android.view.View.GONE
                                    val recs = g.ops.map { op -> op to ua.wristhub.core.kolesa.Rec(KForms.newId(), target, op.date, op.kop, catId = op.catId, place = g.title.take(40), pay = ua.wristhub.core.money.Pay.CARD) }
                                    Thread {
                                        store.update { cur -> recs.fold(cur) { acc, (_, r) -> ua.wristhub.core.kolesa.KOps.saveRecord(acc, r) } }
                                        ks.update { cur -> recs.fold(cur) { acc, (op, r) -> ua.wristhub.core.kolesa.KolesaInbox.link(acc, op.opId, r.id) } }
                                        runOnUiThread { if (!isDestroyed) show() }
                                    }.start()
                                }.setNegativeButton("Скасувати", null).show()
                        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                        // Money put into a prepaid wallet: a top-up (the spending), its sessions are recorded as paid from it.
                        if (g.catId == "charge" || k.wallets.any { !it.hidden }) addView(ui.pill("гаманець", false, 13f) {
                            if (g.ops.all { it.opId in handled }) return@pill
                            topupDialog(k, g) { handled += g.ops.map { it.opId }; row.visibility = android.view.View.GONE; ops.visibility = android.view.View.GONE }
                        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                        addView(ui.pill("не авто", false, 13f) { store.update { it.copy(skipOps = it.skipOps + g.ops.map { o -> o.opId }) }; show() })
                    })
                    g.ops.forEach { op -> ops.addView(ui.label("   ${KFmt.dmy(op.date)} · ${KFmt.uah(op.kop)}", 13f, ui.muted).apply { setPadding(0, ui.dp(2), 0, ui.dp(2)) }) }
                    box.addView(ops)
                }
                scrollToPending(); pending = null
            }
        }.start()
    }

    /** «Поповнення гаманця»: every operation of the group becomes a top-up of the chosen (or a new) wallet, linked to it. */
    private fun topupDialog(k: Kolesa, g: ua.wristhub.core.kolesa.KolesaInbox.Group, done: () -> Unit) {
        val ws = k.wallets.filter { !it.hidden }
        fun apply(walletId: String, name: String) {
            done()
            Thread {
                val ids = g.ops.map { it to KForms.newId() }
                store.update { cur -> ids.fold(cur) { acc, (op, id) -> ua.wristhub.core.kolesa.KWallets.upsertTopup(acc, ua.wristhub.core.kolesa.Topup(id, walletId, op.date, op.kop, pay = ua.wristhub.core.money.Pay.CARD)) } }
                KoshelStore(this).update { cur -> ids.fold(cur) { acc, (op, id) -> acc.copy(links = acc.links.filter { it.opId != op.opId } + ua.wristhub.core.koshel.Link(op.opId, "kolesa-topup:$id", true)) } }
                runOnUiThread { if (!isDestroyed) { android.widget.Toast.makeText(this, "Поповнення «$name»: ${g.ops.size}", android.widget.Toast.LENGTH_SHORT).show(); show() } }
            }.start()
        }
        fun newOne() {
            val e = android.widget.EditText(this).apply { hint = "Назва"; setText(g.title.take(30)) }
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Новий гаманець")
                .setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(e, LinearLayout.LayoutParams(-1, -2)) })
                .setPositiveButton("Додати") { _, _ ->
                    val n = e.text.toString().trim(); if (n.isEmpty()) return@setPositiveButton
                    val id = KForms.newId(); store.update { ua.wristhub.core.kolesa.KWallets.add(it, n, id) }; apply(id, n)
                }.setNegativeButton("Скасувати", null).showStyled()
        }
        val items = ws.map { it.name } + "+ Новий гаманець"
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Поповнення гаманця · ${g.ops.size} · ${KFmt.uah(g.kop)}")
            .setItems(items.toTypedArray()) { _, i -> if (i < ws.size) apply(ws[i].id, ws[i].name) else newOne() }.showStyled()
    }

    private fun opsWord(n: Int) = when { n % 10 == 1 && n % 100 != 11 -> "операцію"; n % 10 in 2..4 && n % 100 !in 12..14 -> "операції"; else -> "операцій" }

    private fun mileage(k: Kolesa) {
        val v = k.vehicles.first { it.id == vid }
        val t = today()
        body.addView(KCharts.panel(this, ui, store, k, v, t, null, { open(this, KM, vid) }) { show() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        body.addView(ui.pill("+ пробіг", true, 14f) { KForms.reading(this, ui, store, null, vid) { show() } }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        val ms = Mileage.monthly(k, vid, t)
        if (ms.isNotEmpty()) body.addView(ui.cardBox().apply {
            addView(ui.label("Щомісячний пробіг, км", 15f, ui.muted))
            val known = ms.filter { it.km != null && it.month < t.substring(0, 7) }
            addView(MonthBarsView(this@KolesaListActivity).apply {
                highlight = t.substring(0, 7); yearLabels = ms.size > 24
                bars = ms.map { MonthBarsView.Bar(it.month, listOf((if (it.exact) ui.accent else ui.muted) to (it.km ?: 0L).toFloat())) }
                average = known.takeIf { it.isNotEmpty() }?.let { l -> l.sumOf { it.km!! }.toFloat() / l.size }
                onTap = { m -> ms.firstOrNull { it.month == m }?.let { mk -> android.widget.Toast.makeText(this@KolesaListActivity,
                    "${ua.wristhub.core.MonthLabels.axis(listOf(mk.month), 0)}: " + (mk.km?.let { (if (mk.exact) "" else "≈ ") + KFmt.km(it) + " · ≈ ${Math.round(mk.perDay!!)} км/день" } ?: "пробіг невідомий"),
                    android.widget.Toast.LENGTH_SHORT).show() } }
            }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(6) })
            addView(ui.legend(this@KolesaListActivity, listOf(LegendItem(ui.accent, "між показами"), LegendItem(ui.muted, "приблизно (за звичною швидкістю)")), columns = 1,
                notes = listOf("пунктир — середнє за повні місяці; тап на місяць — його пробіг")))
        })
        val reads = k.readings.filter { it.vehicleId == vid }.sortedByDescending { it.date }
        if (reads.isNotEmpty()) body.addView(ui.cardBox().apply {
            addView(ui.label("Історія показів", 15f, ui.muted))
            reads.forEach { r -> addView(line(KFmt.dmy(r.date), "", KFmt.km(r.km)) { KForms.reading(this@KolesaListActivity, ui, store, r, vid) { show() } }) }
        })
    }

    private fun km(k: Kolesa) {
        val t = today()
        val v = k.vehicles.first { it.id == vid }
        val clean = Metrics.cleanCostPerKmKop(k, vid, t); val full = Metrics.costPerKmKop(k, vid, t)
        val cleanUsd = Metrics.cleanCostPerKmUsd(k, vid, t); val fullUsd = Metrics.costPerKmUsd(k, vid, t)
        val cap = Metrics.capitalPerKmKop(k, vid, t)
        body.addView(ui.cardBox().apply {
            fun tile(title: String, big: String, small: String) = LinearLayout(this@KolesaListActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 19f, bold = true)); if (small.isNotEmpty()) addView(ui.label(small, 11.5f, ui.muted))
            }
            addView(LinearLayout(this@KolesaListActivity).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(tile("Чистий", clean?.let { KFmt.perKm(k, it, cleanUsd) } ?: "—", "їзда, сервіс, обов'язкові"), LinearLayout.LayoutParams(0, -2, 1f))
                addView(tile("Повний", full?.let { KFmt.perKm(k, it, fullUsd) } ?: "—", "+ аксесуари, кредит"), LinearLayout.LayoutParams(0, -2, 1f))
                addView(tile("Капітальний", cap.perKmKop?.let { KFmt.perKm(k, it, cap.usdPerKm, cap.noRate) } ?: "—", when (cap.gap) {
                    ua.wristhub.core.kolesa.CapitalGap.NO_ESTIMATE -> "впиши ціну продажу в ⚙"; ua.wristhub.core.kolesa.CapitalGap.FEW_KM -> "після ${Metrics.MIN_KM} км"
                    ua.wristhub.core.kolesa.CapitalGap.SOLD -> "з продажем"; null -> "з купівлею й оцінкою" }), LinearLayout.LayoutParams(0, -2, 1f))
            })
            if (clean == null) addView(ui.label("кілометр рахується після ${Metrics.MIN_KM} км з показами пробігу", 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        })
        val roll = ua.wristhub.core.kolesa.KEfficiency.rolling(k, vid, t)
        if (roll.any { it.cleanKop != null }) body.addView(ui.cardBox().apply {
            addView(ui.label("Кілометр за останні 12 міс., по місяцях", 15f, ui.muted))
            addView(LinesView(this@KolesaListActivity).apply {
                months = roll.map { it.month }
                series = if (k.inUsd) listOf(LinesView.Series(ui.ok, roll.map { it.cleanUsd?.toFloat() }), LinesView.Series(ui.accent, roll.map { it.fullUsd?.toFloat() }))
                    else listOf(LinesView.Series(ui.ok, roll.map { it.cleanKop?.let { c -> c / 100f } }), LinesView.Series(ui.accent, roll.map { it.fullKop?.let { c -> c / 100f } }))
                format = { Fmt.dec(it.toDouble(), if (k.inUsd) 3 else 2) }
            }, LinearLayout.LayoutParams(-1, ui.dp(150)).apply { topMargin = ui.dp(6) })
            addView(ui.legend(this@KolesaListActivity, listOf(LegendItem(ui.ok, "чистий"), LegendItem(ui.accent, "повний")),
                notes = listOfNotNull(roll.last().months.takeIf { it < 12 }?.let { "за $it міс. — менше року даних" }, if (k.inUsd) "$ за км" else "₴ за км")))
        })
        val p100 = ua.wristhub.core.kolesa.KEfficiency.per100Monthly(k, vid, t)
        if (p100.any { it.liters != null || it.kwh != null }) body.addView(ui.cardBox().apply {
            val ev = v.kind == ua.wristhub.core.kolesa.Kind.EV || p100.none { it.liters != null }
            addView(ui.label("Витрата на 100 км, " + if (ev) "кВт·год" else "л", 15f, ui.muted))
            addView(LinesView(this@KolesaListActivity).apply {
                months = p100.map { it.month }
                series = listOf(LinesView.Series(ui.accent, p100.map { (if (ev) it.kwh else it.liters)?.toFloat() }))
                format = { Fmt.dec(it.toDouble(), 1) }
            }, LinearLayout.LayoutParams(-1, ui.dp(130)).apply { topMargin = ui.dp(6) })
        })
        val groups = ua.wristhub.core.kolesa.Group.values().mapNotNull { g ->
            ua.wristhub.core.kolesa.KFact.months(k, vid, t, false).mapNotNull { it.groups[g] }.takeIf { it.isNotEmpty() }?.let { l ->
                g to ua.wristhub.core.kolesa.SumUsd(l.sumOf { it.kop }, l.sumOf { it.usdCents }, l.sumOf { it.noRate }) } }
        val all = groups.sumOf { if (k.inUsd) it.second.usdCents else it.second.kop }.takeIf { it > 0 }
        if (all != null) body.addView(ui.cardBox().apply {
            addView(ui.label("Структура витрат за весь час", 15f, ui.muted))
            groups.sortedByDescending { if (k.inUsd) it.second.usdCents else it.second.kop }.forEach { (g, s) ->
                val share = (if (k.inUsd) s.usdCents else s.kop).toFloat() / all
                addView(LinearLayout(this@KolesaListActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                    addView(LinearLayout(this@KolesaListActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(ui.label(ua.wristhub.core.kolesa.KDefaults.groupName.getValue(g), 14f), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ui.label("${KFmt.money(k, s)} · ${Math.round(share * 100)}%", 14f, ui.muted))
                    })
                    addView(LinearLayout(this@KolesaListActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(android.view.View(this@KolesaListActivity).apply { setBackgroundColor(KCharts.groupColor.getValue(g)) }, LinearLayout.LayoutParams(0, ui.dp(6), share.coerceAtLeast(0.01f)))
                        addView(android.view.View(this@KolesaListActivity), LinearLayout.LayoutParams(0, ui.dp(6), (1f - share).coerceAtLeast(0f)))
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) })
                })
            }
        })
    }

    private fun plan(k: Kolesa) {
        val v = k.vehicles.first { it.id == vid }
        val t = today()
        val ahead = ua.wristhub.core.kolesa.KForecast.ahead(k, vid, t)
        if (ahead.any { it.opsKop + it.usageKop + it.dealsKop > 0 }) body.addView(ui.cardBox().apply {
            addView(ui.label("Очікувані по місяцях", 15f, ui.muted))
            addView(MonthBarsView(this@KolesaListActivity).apply {
                money = true; highlight = t.substring(0, 7)
                bars = ahead.map { m -> MonthBarsView.Bar(m.month, listOf(ui.accent to KFmt.chartKop(k, m.opsKop, t),
                    android.graphics.Color.parseColor("#5C6670") to KFmt.chartKop(k, m.usageKop, t), android.graphics.Color.parseColor("#5B8DEF") to KFmt.chartKop(k, m.dealsKop, t))) }
            }, LinearLayout.LayoutParams(-1, ui.dp(160)).apply { topMargin = ui.dp(6) })
            val unknown = ahead.sumOf { it.unknownOps }
            addView(ui.legend(this@KolesaListActivity, listOf(LegendItem(ui.accent, "планові операції"), LegendItem(android.graphics.Color.parseColor("#5C6670"), "пальне й зарядка (середнє)"),
                LegendItem(android.graphics.Color.parseColor("#5B8DEF"), "платежі за домовленостями")),
                notes = listOfNotNull(unknown.takeIf { it > 0 }?.let { "ще $it операцій без суми" }, KFmt.unit(k))))
        })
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

    private fun dealsSection(k: Kolesa) {
        body.addView(ui.label("Домовленості", 18f, bold = true).apply { setPadding(0, ui.dp(18), 0, 0); anchors["deals"] = this })
        deals(k)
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
