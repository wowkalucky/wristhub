package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import java.time.LocalDate
import java.util.UUID
import ua.wristhub.core.kolesa.Fuel
import ua.wristhub.core.kolesa.KDeal
import ua.wristhub.core.kolesa.KDefaults
import ua.wristhub.core.kolesa.KOps
import ua.wristhub.core.kolesa.Kind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Mileage
import ua.wristhub.core.kolesa.Op
import ua.wristhub.core.kolesa.Reading
import ua.wristhub.core.kolesa.Rec
import ua.wristhub.core.kolesa.Templates
import ua.wristhub.core.kolesa.Vehicle
import ua.wristhub.core.money.DealBook
import ua.wristhub.core.money.MoneyInput
import ua.wristhub.core.money.Planned
import ua.wristhub.core.money.RateBook
import ua.wristhub.core.money.RateSource

/** «Колеса» money and dates as the screens show them. */
object KFmt {
    fun uah(kop: Long) = MoneyInput.uah(kop) + " ₴"
    fun usd(cents: Long) = "$ " + MoneyInput.uah(cents)
    fun km(km: Long) = MoneyInput.uah(km * 100) + " км"
    /** «5,20» — a decimal comma, as Ukrainian writes it. */
    fun dec(x: Double, digits: Int) = "%.${digits}f".format(java.util.Locale.ROOT, x).replace('.', ',')
    fun dm(d: String?) = d?.let { "${it.substring(8, 10)}.${it.substring(5, 7)}" } ?: "без дати"
    fun dmy(d: String?) = RemontyForms.dmy(d)

    /** Today's main rate (НБУ when the city has none). */
    fun rate(k: Kolesa, today: String): Double? = RateBook(k.rates).let { it.today(k.mainRate, today) ?: it.today(RateSource.NBU, today) }
    fun usdOf(k: Kolesa, kop: Long, today: String): String = rate(k, today)?.let { "≈ " + usd(RateBook.cents(kop, it)) } ?: "$ —"

    val kindName = mapOf(Kind.ICE to "ДВЗ", Kind.EV to "Електро", Kind.HYBRID to "Гібрид", Kind.MOTO to "Мото")
    val fuelName = mapOf(Fuel.PETROL to "Бензин", Fuel.DIESEL to "Дизель", Fuel.GAS to "Газ")
}

/** The «Колеса» forms: dialogs over any of its screens; [done] redraws the caller. */
object KForms {
    fun newId() = UUID.randomUUID().toString().substring(0, 8)
    private val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    private fun dlg(a: Activity) = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun box(a: Activity, ui: Ui) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
    private fun caption(ui: Ui, v: LinearLayout, s: String) = v.addView(ui.label(s, 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
    private fun field(a: Activity, v: LinearLayout, hint: String, value: String?, type: Int = InputType.TYPE_CLASS_TEXT) =
        EditText(a).apply { this.hint = hint; inputType = type; value?.let { setText(it) } }.also { v.addView(it) }
    private fun num(s: String) = s.replace(" ", "").replace(',', '.').toDoubleOrNull()
    fun pick(a: Activity, title: String, items: List<Pair<String?, String>>, onPick: (String?) -> Unit) =
        dlg(a).setTitle(title).setItems(items.map { it.second }.toTypedArray()) { _, i -> onPick(items[i].first) }.showStyled()

    /** A date button: «<label>: 01.03.2027» (or «—» when [allowNone] and empty); tap opens the calendar, long tap clears. */
    private fun dateButton(a: Activity, ui: Ui, v: LinearLayout, label: String, start: String?, allowNone: Boolean, onSet: (String?) -> Unit): () -> String? {
        var d = start
        val b = RemontyForms.wide(ui, v)
        fun show() { b.text = "$label: " + (d?.let { KFmt.dmy(it) } ?: "—") }
        b.setOnClickListener {
            val x = LocalDate.parse(d ?: KolesaStore.today().toString())
            DatePickerDialog(a, { _, y, m, dd -> d = LocalDate.of(y, m + 1, dd).toString(); onSet(d); show() }, x.year, x.monthValue - 1, x.dayOfMonth).show()
        }
        if (allowNone) b.setOnLongClickListener { d = null; onSet(null); show(); true }
        show()
        return { d }
    }

    private fun toast(a: Activity, t: String) = android.widget.Toast.makeText(a, t, android.widget.Toast.LENGTH_LONG).show()

    /** The last odometer point on or before [date]: (date, km). */
    private fun lastPoint(k: Kolesa, vehicleId: String, date: String) = Mileage.points(k, vehicleId).lastOrNull { it.first <= date }

    /**
     * Odometer wheels for a record: start at its km, else the last known reading. Left as they are, no km is saved
     * (the same reading on a later day would only slow the speed down); the estimate for today is shown as a hint.
     */
    private fun kmWheels(a: Activity, ui: Ui, box: LinearLayout, k: Kolesa, vehicleId: String, start: Long?, caption: String): Pair<Long, () -> Long> {
        val today = KolesaStore.today().toString()
        val last = lastPoint(k, vehicleId, today)
        val base = start ?: last?.second ?: k.vehicles.firstOrNull { it.id == vehicleId }?.buyKm ?: 0L
        caption(ui, box, caption)
        val est = Mileage.at(k, vehicleId, today, today)
        val (view, value) = ui.odometerWheels(a, base, last?.second, "км від ${KFmt.dm(last?.first)}") { v ->
            if (start == null && v == base) "покрути до показу одометра" + (est?.takeIf { it != base }?.let { " · зараз ≈ ${KFmt.km(it)}" } ?: "") else null }
        box.addView(view)
        return base to value
    }

    private fun course(k: Kolesa, date: String) = RateBook(k.rates).let { it.on(date, k.mainRate)?.first ?: it.on(date, RateSource.NBU)?.first }

    /**
     * A record: refuel, charge, service, fine… [opId] — completing a planned operation (its reference moves);
     * [catHint] — the category to start with. A km below an earlier reading is shown and needs a second «Зберегти».
     */
    fun record(a: Activity, ui: Ui, store: KolesaStore, rec: Rec?, vehicleId: String, catHint: String?, opId: String? = null, done: () -> Unit) {
        val k = store.load()
        val v = k.vehicles.first { it.id == vehicleId }
        val today = KolesaStore.today().toString()
        val start = rec ?: opId?.let { KOps.prefill(k, it, today) }
        val box = box(a, ui)
        val (uah, usd) = RemontyForms.twin(a, ui, box, "Сума — ₴ або $ (обидві, якщо платив доларами)", start?.kop?.takeIf { it > 0 }, start?.usdCents)
        var date = start?.date ?: today
        var cat = start?.catId ?: catHint ?: KDefaults.visible(k, v).first().id
        var deal = start?.dealId
        dateButton(a, ui, box, "Дата", date, false) { date = it!! }
        val catB = RemontyForms.wide(ui, box)
        val dealB = RemontyForms.wide(ui, box)
        val (kmBase, kmValue) = kmWheels(a, ui, box, k, vehicleId, start?.km, "Пробіг, км — необов'язково")
        val qtyCap = ui.label("", 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) }.also { box.addView(it) }
        val qty = field(a, box, "необов'язково", start?.qty?.let { MoneyInput.plain(Math.round(it * 100)) }, money)
        val place = field(a, box, "Де (АЗС, СТО…)", start?.place)
        val note = field(a, box, "Примітка", start?.note)
        val deals = k.deals.filter { it.vehicleId == vehicleId }
        fun refresh() {
            catB.text = "Категорія: " + (k.categories.firstOrNull { it.id == cat }?.name ?: "—")
            dealB.text = "Домовленість: " + (deal?.let { id -> deals.firstOrNull { it.id == id }?.title } ?: "—")
            dealB.visibility = if (deals.isEmpty()) View.GONE else View.VISIBLE
            val unit = when (cat) { "fuel" -> "л"; "charge" -> "кВт·год"; else -> null }
            qtyCap.text = "Кількість, ${unit ?: ""}"
            listOf(qtyCap, qty).forEach { it.visibility = if (unit == null) View.GONE else View.VISIBLE }
        }
        catB.setOnClickListener { pick(a, "Категорія", KDefaults.visible(k, v).filter { it.id != "sell" }.map { it.id to it.name }) { cat = it!!; refresh() } }
        dealB.setOnClickListener { pick(a, "За домовленістю", listOf(null to "—") + deals.map { it.id to it.title }) { deal = it; deals.firstOrNull { d -> d.id == it }?.let { d -> cat = d.catId }; refresh() } }
        refresh()
        val b = dlg(a).setTitle(when { opId != null -> "Виконано: " + k.ops.first { it.id == opId }.title; rec == null -> "Новий запис"; else -> "Запис" })
            .setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (rec != null) b.setNeutralButton("Видалити") { _, _ -> store.update { KOps.removeRecord(it, rec.id) }; done() }
        val d = b.showStyled()
        var warned = false
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val am = MoneyInput.amounts(uah.text.toString(), usd.text.toString(), course(k, date))
            if (am == null) {
                if (MoneyInput.money(usd.text.toString()) != null) usd.apply { error = "немає курсу на цю дату — впиши й суму в гривнях"; requestFocus() }
                else uah.apply { error = "впиши суму в гривнях або в доларах"; requestFocus() }
                return@setOnClickListener
            }
            val kmV = kmValue().takeIf { start?.km != null || it != kmBase }
            val others = k.copy(records = k.records.filter { it.id != rec?.id })
            val w = kmV?.let { KOps.warnKm(others, vehicleId, date, it) }
            if (w != null && !warned) { warned = true; toast(a, "Пробіг $w — збережи ще раз, якщо так і є"); return@setOnClickListener }
            val q = num(qty.text.toString())?.takeIf { qty.visibility == View.VISIBLE && it > 0 }
            val nr = Rec(rec?.id ?: newId(), vehicleId, date, am.kop, am.usdCents, cat, kmV, q, place.text.toString().trim(), note.text.toString().trim(), deal, rec?.opId)
            store.update { cur -> if (opId != null) KOps.done(cur, opId, nr) else KOps.saveRecord(cur, nr.copy(opPrevDate = rec?.opPrevDate, opPrevKm = rec?.opPrevKm)) }
            d.dismiss(); done()
        }
    }

    /** An odometer reading with no money. */
    fun reading(a: Activity, ui: Ui, store: KolesaStore, r: Reading?, vehicleId: String, done: () -> Unit) {
        val k = store.load(); val today = KolesaStore.today().toString()
        val box = box(a, ui)
        var date = r?.date ?: today
        dateButton(a, ui, box, "Дата", date, false) { date = it!! }
        val (kmBase, kmValue) = kmWheels(a, ui, box, k, vehicleId, r?.km, "Показ одометра, км")
        val b = dlg(a).setTitle("Пробіг").setView(box).setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (r != null) b.setNeutralButton("Видалити") { _, _ -> store.update { it.copy(readings = it.readings.filter { x -> x.id != r.id }) }; done() }
        val d = b.showStyled()
        var warned = false
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val v = kmValue()
            if (r == null && v == kmBase) { toast(a, "Покрути барабани до показу одометра"); return@setOnClickListener }
            val w = KOps.warnKm(k.copy(readings = k.readings.filter { it.id != r?.id }), vehicleId, date, v)
            if (w != null && !warned) { warned = true; toast(a, "Пробіг $w — збережи ще раз, якщо так і є"); return@setOnClickListener }
            val nr = Reading(r?.id ?: newId(), vehicleId, date, v)
            store.update { it.copy(readings = it.readings.filter { x -> x.id != nr.id } + nr) }
            d.dismiss(); done()
        }
    }

    /** A planned operation: every N km and/or M months from the last time — or a one-off by a date and/or km. */
    fun op(a: Activity, ui: Ui, store: KolesaStore, op: Op?, vehicleId: String, done: () -> Unit) {
        val k = store.load(); val v = k.vehicles.first { it.id == vehicleId }
        val box = box(a, ui)
        val title = field(a, box, "Назва (олива, страховка…)", op?.title)
        var cat = op?.catId ?: "service"
        val catB = RemontyForms.wide(ui, box)
        catB.setOnClickListener { pick(a, "Категорія", KDefaults.visible(k, v).map { it.id to it.name }) { cat = it!!; catB.text = "Категорія: " + k.categories.first { c -> c.id == cat }.name } }
        catB.text = "Категорія: " + (k.categories.firstOrNull { it.id == cat }?.name ?: "—")
        caption(ui, box, "Повторювати: кожні … км та/або … місяців (порожньо — разова)")
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }.also { box.addView(it) }
        val everyKm = EditText(a).apply { hint = "км"; inputType = InputType.TYPE_CLASS_NUMBER; op?.everyKm?.let { setText("$it") } }
        val everyM = EditText(a).apply { hint = "міс."; inputType = InputType.TYPE_CLASS_NUMBER; op?.everyMonths?.let { setText("$it") } }
        row.addView(everyKm, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(everyM, LinearLayout.LayoutParams(0, -2, 1f))
        caption(ui, box, "Востаннє (для повторюваної) або строк (для разової)")
        var last = op?.lastDate ?: if (op == null) v.boughtOn else null
        var due = op?.dueDate
        dateButton(a, ui, box, "Востаннє", last, true) { last = it }
        val lastKm = field(a, box, "пробіг востаннє, км", (op?.lastKm ?: if (op == null) v.buyKm else null)?.toString(), InputType.TYPE_CLASS_NUMBER)
        dateButton(a, ui, box, "Разова — до дати", due, true) { due = it }
        val dueKm = field(a, box, "разова — до пробігу, км", op?.dueKm?.toString(), InputType.TYPE_CLASS_NUMBER)
        val est = field(a, box, "Очікувана сума, ₴ (необов'язково)", op?.estimateKop?.let { MoneyInput.plain(it) }, money)
        val remind = field(a, box, "Нагадати за … днів (порожньо — ${k.remindDays})", op?.remindDays?.toString(), InputType.TYPE_CLASS_NUMBER)
        var on = op?.on ?: true
        box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.label("Увімкнена", 15f), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.switch(on) { on = it })
        })
        val b = dlg(a).setTitle(if (op == null) "Нова операція" else "Операція").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (op != null) b.setNeutralButton("Видалити") { _, _ -> store.update { it.copy(ops = it.ops.filter { x -> x.id != op.id }) }; done() }
        val d = b.showStyled()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = title.text.toString().trim()
            if (t.isEmpty()) { title.apply { error = "назва"; requestFocus() }; return@setOnClickListener }
            val ek = everyKm.text.toString().toLongOrNull()?.takeIf { it > 0 }; val em = everyM.text.toString().toIntOrNull()?.takeIf { it > 0 }
            val dk = dueKm.text.toString().toLongOrNull()
            if (ek == null && em == null && due == null && dk == null) { everyKm.apply { error = "задай інтервал або строк разової"; requestFocus() }; return@setOnClickListener }
            val no = Op(op?.id ?: newId(), vehicleId, t, cat, ek, em, last, lastKm.text.toString().toLongOrNull(), due, dk,
                MoneyInput.money(est.text.toString()), remind.text.toString().toIntOrNull(), on)
            store.update { it.copy(ops = it.ops.filter { x -> x.id != no.id } + no) }
            d.dismiss(); done()
        }
    }

    /** Typical operations for the vehicle's type, ticked ones added (counted from the purchase). */
    fun templates(a: Activity, store: KolesaStore, vehicleId: String, done: () -> Unit) {
        val k = store.load(); val v = k.vehicles.first { it.id == vehicleId }
        val have = k.ops.filter { it.vehicleId == vehicleId }.map { it.title }.toSet()
        val ts = Templates.of(v.kind, v.fuel).filter { it.title !in have }
        if (ts.isEmpty()) { dlg(a).setMessage("Усі типові операції вже додано.").setPositiveButton("Добре", null).showStyled(); return }
        fun every(t: ua.wristhub.core.kolesa.Template) = when {
            t.seasonMonth != null -> "щороку"
            else -> listOfNotNull(t.everyKm?.let { KFmt.km(it) }, t.everyMonths?.let { "$it міс." }).joinToString(" / ")
        }
        val checked = BooleanArray(ts.size) { true }
        dlg(a).setTitle("Типові операції · ${KFmt.kindName[v.kind]}")
            .setMultiChoiceItems(ts.map { "${it.title} — ${every(it)}" }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Додати") { _, _ ->
                val today = KolesaStore.today().toString()
                store.update { cur -> cur.copy(ops = cur.ops + ts.filterIndexed { i, _ -> checked[i] }.map { Templates.apply(it, v, today, ::newId) }) }
                done()
            }.setNegativeButton("Скасувати", null).showStyled()
    }

    /** A credit, leasing or instalment: total in ₴ or $; payments made are records under it; the next ones are planned here. */
    fun deal(a: Activity, ui: Ui, store: KolesaStore, deal: KDeal?, vehicleId: String, done: () -> Unit) {
        val k = store.load()
        val box = box(a, ui)
        val title = field(a, box, "Що (кредит, лізинг, розстрочка…)", deal?.title)
        val party = field(a, box, "З ким", deal?.party)
        var cat = deal?.catId ?: "credit"
        val catB = RemontyForms.wide(ui, box)
        fun showCat() { catB.text = "Категорія: " + (k.categories.firstOrNull { it.id == cat }?.name ?: "—") }
        catB.setOnClickListener { pick(a, "Категорія", listOf("credit", "buy").map { id -> id to k.categories.first { it.id == id }.name }) { cat = it!!; showCat() } }
        showCat()
        val (uah, usd) = RemontyForms.twin(a, ui, box, "Загальна сума — ₴ або $", deal?.totalKop, deal?.totalUsdCents)
        val b = dlg(a).setTitle(if (deal == null) "Нова домовленість" else "Домовленість").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (deal != null) b.setNeutralButton("Видалити") { _, _ -> store.update { it.copy(deals = it.deals.filter { x -> x.id != deal.id }, records = it.records.map { r -> if (r.dealId == deal.id) r.copy(dealId = null) else r }) }; done() }
        val d = b.showStyled()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = title.text.toString().trim()
            if (t.isEmpty()) { title.apply { error = "назва"; requestFocus() }; return@setOnClickListener }
            val sum = MoneyInput.oneCurrency(uah.text.toString(), usd.text.toString())
            if (sum == null) { usd.apply { error = "або гривні, або долари"; requestFocus() }; return@setOnClickListener }
            val nd = (deal ?: KDeal(newId(), vehicleId, t, catId = cat)).copy(title = t, party = party.text.toString().trim(), catId = cat, totalKop = sum.kop, totalUsdCents = sum.usdCents)
            store.update { it.copy(deals = it.deals.filter { x -> x.id != nd.id } + nd) }
            d.dismiss(); done()
        }
    }

    /** A planned payment of a deal: date and sum in ₴ or $. */
    fun payment(a: Activity, ui: Ui, store: KolesaStore, deal: KDeal, p: Planned?, done: () -> Unit) {
        val box = box(a, ui)
        var date: String? = p?.date ?: KolesaStore.today().toString()
        dateButton(a, ui, box, "Дата", date, true) { date = it }
        val (uah, usd) = RemontyForms.twin(a, ui, box, "Сума — ₴ або $", p?.kop, p?.usdCents, focusUsd = deal.totalUsdCents != null)
        val b = dlg(a).setTitle("Платіж · ${deal.title}").setView(box).setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (p != null) b.setNeutralButton("Видалити") { _, _ -> save(store, deal, p, null); done() }
        val d = b.showStyled()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val s = MoneyInput.oneCurrency(uah.text.toString(), usd.text.toString())
            if (s == null || (s.kop == null && s.usdCents == null)) { uah.apply { error = "сума в гривнях або в доларах"; requestFocus() }; return@setOnClickListener }
            save(store, deal, p, Planned(date, s.kop, s.usdCents)); d.dismiss(); done()
        }
    }

    private fun save(store: KolesaStore, deal: KDeal, old: Planned?, new: Planned?) =
        store.update { cur -> cur.copy(deals = cur.deals.map { if (it.id == deal.id) it.copy(planned = DealBook.withPayment(it.planned, old, new)) else it }) }

    /** A vehicle: name, type, purchase. [onNew] — after a new one is saved (to offer the templates). */
    fun vehicle(a: Activity, ui: Ui, store: KolesaStore, veh: Vehicle?, done: () -> Unit, onNew: (String) -> Unit = {}) {
        val box = box(a, ui)
        val name = field(a, box, "Назва (авто, бус, мото…)", veh?.name)
        var kind = veh?.kind ?: Kind.ICE; var fuel = veh?.fuel ?: Fuel.PETROL
        val kinds = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }.also { box.addView(it) }
        val fuels = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }.also { box.addView(it) }
        fun paint() {
            kinds.removeAllViews(); fuels.removeAllViews()
            Kind.values().forEach { x -> kinds.addView(ui.pill(KFmt.kindName.getValue(x), x == kind, 13f) { kind = x; paint() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4); topMargin = ui.dp(6) }) }
            if (kind == Kind.ICE || kind == Kind.HYBRID) Fuel.values().forEach { x -> fuels.addView(ui.pill(KFmt.fuelName.getValue(x), x == fuel, 13f) { fuel = x; paint() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4); topMargin = ui.dp(6) }) }
        }
        paint()
        caption(ui, box, "Купівля")
        var bought = veh?.boughtOn
        dateButton(a, ui, box, "Дата купівлі", bought, true) { bought = it }
        val (uah, usd) = RemontyForms.twin(a, ui, box, "Ціна — ₴ або $", veh?.buyKop, veh?.buyUsdCents)
        caption(ui, box, "Пробіг при купівлі, км")
        val (kmView, kmValue) = ui.odometerWheels(a, veh?.buyKm ?: 0L, null, "км") { v -> if (v == 0L) "не вказано" else KFmt.km(v) }
        box.addView(kmView)
        var hidden = veh?.hidden ?: false
        if (veh != null) box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.label("Приховати", 15f), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.switch(hidden) { hidden = it })
        })
        val b = dlg(a).setTitle(if (veh == null) "Новий транспорт" else veh.name).setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (veh != null) b.setNeutralButton("Видалити…") { _, _ ->
            dlg(a).setTitle("Видалити «${veh.name}»?").setMessage("Разом з усіма записами, пробігом, операціями й домовленостями. Повернути не можна — хіба з експорту.")
                .setPositiveButton("Видалити") { _, _ -> store.update { KOps.removeVehicle(it, veh.id) }; done() }.setNegativeButton("Скасувати", null).showStyled()
        }
        val d = b.showStyled()
        name.requestFocus()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            if (n.isEmpty()) { name.apply { error = "назва"; requestFocus() }; return@setOnClickListener }
            val price = MoneyInput.oneCurrency(uah.text.toString(), usd.text.toString())
            if (price == null) { usd.apply { error = "або гривні, або долари"; requestFocus() }; return@setOnClickListener }
            val f = fuel.takeIf { kind == Kind.ICE || kind == Kind.HYBRID }
            val nv = (veh ?: Vehicle(newId(), n, kind)).copy(name = n, kind = kind, fuel = f, hidden = hidden, boughtOn = bought,
                buyKop = price.kop, buyUsdCents = price.usdCents, buyKm = kmValue().takeIf { it > 0 })
            store.update { it.copy(vehicles = if (veh == null) it.vehicles + nv else it.vehicles.map { x -> if (x.id == nv.id) nv else x }) }
            d.dismiss(); done()
            if (veh == null) onNew(nv.id)
        }
    }

    /** Sale closes the story: date, price, km. A sold one can be un-sold. */
    fun sell(a: Activity, ui: Ui, store: KolesaStore, veh: Vehicle, done: () -> Unit) {
        val box = box(a, ui)
        var date: String? = veh.soldOn ?: KolesaStore.today().toString()
        dateButton(a, ui, box, "Дата продажу", date, false) { date = it }
        val (uah, usd) = RemontyForms.twin(a, ui, box, "Ціна — ₴ або $", veh.soldKop, veh.soldUsdCents)
        caption(ui, box, "Пробіг, км")
        val start = veh.soldKm ?: Mileage.at(store.load(), veh.id, KolesaStore.today().toString(), KolesaStore.today().toString()) ?: 0L
        val (kmView, kmValue) = ui.odometerWheels(a, start, null, "км") { v -> if (v == 0L) "не вказано" else KFmt.km(v) }
        box.addView(kmView)
        val b = dlg(a).setTitle("Продаж · ${veh.name}").setView(box).setPositiveButton("Продано", null).setNegativeButton("Скасувати", null)
        if (veh.sold) b.setNeutralButton("Не продано") { _, _ -> store.update { it.copy(vehicles = it.vehicles.map { x -> if (x.id == veh.id) x.copy(soldOn = null, soldKop = null, soldUsdCents = null, soldKm = null) else x }) }; done() }
        val d = b.showStyled()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val p = MoneyInput.oneCurrency(uah.text.toString(), usd.text.toString())
            if (p == null) { usd.apply { error = "або гривні, або долари"; requestFocus() }; return@setOnClickListener }
            store.update { KOps.sell(it, veh.id, date!!, p.kop, p.usdCents, kmValue().takeIf { it > 0 }) }
            d.dismiss(); done()
        }
    }
}
