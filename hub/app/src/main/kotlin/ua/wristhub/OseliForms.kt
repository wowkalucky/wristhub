package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import java.time.YearMonth
import java.util.UUID
import ua.wristhub.core.money.MoneyInput
import ua.wristhub.core.kolesa.FuelMath
import ua.wristhub.core.oseli.Basis
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.Capital
import ua.wristhub.core.oseli.CapWhat
import ua.wristhub.core.oseli.Charge
import ua.wristhub.core.oseli.Event
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Kind
import ua.wristhub.core.oseli.ODual
import ua.wristhub.core.oseli.OMeter
import ua.wristhub.core.oseli.OOps
import ua.wristhub.core.oseli.OPeople
import ua.wristhub.core.oseli.OPrefill
import ua.wristhub.core.oseli.OSum
import ua.wristhub.core.oseli.OTemplates
import ua.wristhub.core.oseli.Residents
import ua.wristhub.core.oseli.Sign

/** «Оселі» dialogs: a charge (by the type's way of counting), a home, a type, an event. */
object OForms {
    private val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    private val int = InputType.TYPE_CLASS_NUMBER
    fun id() = UUID.randomUUID().toString().take(8)
    private fun dlg(a: Activity) = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun box(a: Activity, ui: Ui) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
    private fun caption(ui: Ui, v: LinearLayout, s: String) = v.addView(ui.label(s, 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
    private fun field(a: Activity, v: LinearLayout, hint: String, value: String?, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        EditText(a).apply { this.hint = hint; inputType = type; value?.let { setText(it) } }.also { v.addView(it) }
    fun num(s: String) = s.replace(" ", "").replace(',', '.').toDoubleOrNull()
    fun qtyText(q: Double?) = q?.let { if (it == Math.floor(it)) it.toLong().toString() else Fmt.dec(it, 3).trimEnd('0').trimEnd(',') } ?: ""
    fun pick(a: Activity, title: String, items: List<Pair<String?, String>>, onPick: (String?) -> Unit) =
        dlg(a).setTitle(title).setItems(items.map { it.second }.toTypedArray()) { _, i -> onPick(items[i].first) }.showStyled()

    private val monthNames = listOf("січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень")
    fun monthName(m: String): String = YearMonth.parse(m).let { "${monthNames[it.monthValue - 1]} ${it.year}" }
    private val monthGen = listOf("січня", "лютого", "березня", "квітня", "травня", "червня", "липня", "серпня", "вересня", "жовтня", "листопада", "грудня")
    /** «з травня 2020». */
    fun monthFrom(m: String): String = YearMonth.parse(m).let { "${monthGen[it.monthValue - 1]} ${it.year}" }
    /** A signed sum with a real minus. */
    fun signed(kop: Long): String = (if (kop < 0) "−" else "") + Fmt.uah(Math.abs(kop))
    fun monthShort(m: String): String = YearMonth.parse(m).let { "${monthNames[it.monthValue - 1].take(3)} ${it.year % 100}" }

    /** A month picker: the 24 months up to next month, newest first. */
    fun pickMonth(a: Activity, now: String, onPick: (String) -> Unit) {
        val start = YearMonth.parse(now).plusMonths(1)
        val ms = (0L until 25L).map { start.minusMonths(it).toString() }
        pick(a, "Місяць", ms.map { it to monthName(it) }) { onPick(it!!) }
    }

    val kindName = mapOf(Kind.FLAT to "Квартира", Kind.HOUSE to "Будинок", Kind.RENTED to "Орендоване житло", Kind.OTHER to "Інше")
    val basisName = mapOf(Basis.FIXED to "фіксована сума", Basis.PER_PERSON to "на людину", Basis.METERED to "за лічильником")

    /**
     * A charge of [t] for [month]: by the type's way — a sum; a rate × residents; or a meter reading (wheels) giving the
     * quantity, the unit price (from «Тарифи» when linked) and the sum — any two of quantity / price / sum give the third.
     */
    fun charge(a: Activity, ui: Ui, store: OseliStore, t: CType, month0: String, ch: Charge?, done: (saved: Boolean) -> Unit) {
        val o = store.load()
        var month = ch?.month ?: month0
        val home = o.homes.first { it.id == t.homeId }
        val box = box(a, ui)
        val metered = t.basis == Basis.METERED
        val two = metered && t.zones == 2
        val prevOf = { OMeter.previous(store.load(), t.id, month, ch?.id) }
        var prev = prevOf()
        val pre = OPrefill.of(o, t, month, store.tariffPrice(t, month))

        // Meter reading(s) on wheels; a reading equal to where the wheels started counts as «not entered».
        var dayWheels: Pair<View, () -> Long>? = null; var nightWheels: Pair<View, () -> Long>? = null
        var dayTouched = ch?.reading != null; var nightTouched = ch?.readingNight != null
        var onWheels: () -> Unit = {}
        var tariffNote: android.widget.TextView? = null; var perPerson: android.widget.TextView? = null
        val newMeter = CheckBox(a).apply { text = "новий лічильник (показник — нова база)"; isChecked = ch?.newMeter == true; setTextColor(ui.text) }
        val warn = ui.label("", 12.5f, ui.warn).apply { visibility = View.GONE }
        val qty = EditText(a).apply { hint = "обсяг"; inputType = money }
        val price = EditText(a).apply { hint = "ціна"; inputType = money }
        val qtyN = EditText(a).apply { hint = "обсяг, ніч"; inputType = money }
        val priceN = EditText(a).apply { hint = "ціна, ніч"; inputType = money }
        val sum = EditText(a).apply { hint = "Сума"; inputType = money; textSize = 22f }
        val usd = EditText(a).apply { hint = "у доларах — необов'язково"; inputType = money }
        var filling = false
        fun setText(e: EditText, s: String) { filling = true; e.setText(s); filling = false }

        if (metered) {
            fun wheels(label: String, start: Double?, prevValue: Double?, touched: () -> Unit): Pair<View, () -> Long> {
                if (label.isNotEmpty()) caption(ui, box, label)
                val init = (start ?: prevValue ?: 0.0).toLong()
                return ui.odometerWheels(a, init, prevValue?.toLong(), t.unit, 6,
                    note = { v -> if (v == init && start == null) (prevValue?.let { "Показник (минулий ${it.toLong()})" } ?: "Показник — необов'язково") else null },
                    onChange = { touched(); onWheels() }).also { box.addView(it.first) }
            }
            dayWheels = wheels(if (two) "Показник, день" else "", ch?.reading, prev?.reading) { dayTouched = true }
            if (two) nightWheels = wheels("Показник, ніч", ch?.readingNight, prev?.readingNight) { nightTouched = true }
            box.addView(newMeter); box.addView(warn)
            tariffNote = ui.label("Обсяг і ціна за ${t.unit.ifEmpty { "одиницю" }}" + if (store.tariffPrice(t, month) != null) " · ціна з «Тарифів»" else "", 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) }.also { box.addView(it) }
            fun pair(q: EditText, p: EditText) = box.addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(q, LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label(t.unit, 13f, ui.muted).apply { setPadding(ui.dp(4), 0, ui.dp(12), 0) })
                addView(p, LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label("₴/${t.unit}", 13f, ui.muted).apply { setPadding(ui.dp(4), 0, 0, 0) })
            })
            pair(qty, price); if (two) pair(qtyN, priceN)
        }
        if (t.basis == Basis.PER_PERSON) perPerson = ui.label("${OPeople.at(home, month)} мешк. × ставка" + (t.rateKop?.let { " ${MoneyInput.plain(it)} ₴" } ?: " — задай у ⚙"), 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) }.also { box.addView(it) }
        caption(ui, box, if (t.sign == Sign.INCOME) "Дохід за місяць" else "Нараховано за місяць")
        box.addView(sum)
        if (ODual.on(o) || ch?.usdCents != null) box.addView(usd)
        val note = field(a, box, "Примітка", ch?.note)

        var order = listOf<FuelMath.Field>()
        val typed = mutableSetOf<FuelMath.Field>(); var nightTyped = false
        fun recompute() {
            if (!metered) return
            if (two) {
                OSum.kop(num(qty.text.toString()), MoneyInput.money(price.text.toString()), num(qtyN.text.toString()), MoneyInput.money(priceN.text.toString()))
                    ?.let { setText(sum, MoneyInput.plain(it)) }
                return
            }
            val sv = MoneyInput.money(sum.text.toString()); val pv = MoneyInput.money(price.text.toString()); val qv = num(qty.text.toString())?.takeIf { it > 0 }
            when (FuelMath.toCompute(order)) {
                FuelMath.Field.SUM -> if (pv != null && qv != null) setText(sum, MoneyInput.plain(FuelMath.sum(pv, qv)))
                FuelMath.Field.PRICE -> if (sv != null && qv != null) FuelMath.price(sv, qv)?.let { setText(price, MoneyInput.plain(it)) }
                FuelMath.Field.QTY -> if (sv != null && pv != null) FuelMath.qty(sv, pv)?.let { setText(qty, qtyText(it)) }
                null -> {}
            }
        }
        fun watch(e: EditText, f: FuelMath.Field?) = e.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(x: CharSequence?, s: Int, c: Int, n: Int) {}
            override fun onTextChanged(x: CharSequence?, s: Int, b: Int, c: Int) {}
            override fun afterTextChanged(x: android.text.Editable?) { if (!filling) { f?.let { order = FuelMath.touch(order, it); typed += it } ?: run { nightTyped = true }; recompute() } }
        })
        watch(sum, FuelMath.Field.SUM); watch(price, FuelMath.Field.PRICE); watch(qty, FuelMath.Field.QTY); watch(qtyN, null); watch(priceN, null)

        /** Wheels moved: the quantity follows the readings; no base (or a new meter, or a lower reading) — no quantity. */
        fun fromReadings() {
            val d = dayWheels ?: return
            warn.visibility = View.GONE
            if (!dayTouched) return
            val r = d.second().toDouble()
            if (newMeter.isChecked) { setText(qty, ""); if (two) setText(qtyN, ""); return }
            OMeter.warn(prev, r)?.let { warn.text = it; warn.visibility = View.VISIBLE }
            setText(qty, qtyText(OMeter.qty(prev, r))); order = FuelMath.touch(order, FuelMath.Field.QTY)
            nightWheels?.takeIf { nightTouched }?.let { n -> setText(qtyN, qtyText(OMeter.qty(prev, n.second().toDouble(), night = true))) }
            recompute()
        }
        onWheels = { fromReadings() }
        newMeter.setOnCheckedChangeListener { _, _ -> fromReadings() }

        // Start values: the charge's own, else the prefill.
        val q0 = ch?.qty ?: pre.qty; val p0 = ch?.priceKop ?: pre.priceKop; val k0 = ch?.kop ?: pre.kop
        setText(qty, qtyText(q0)); setText(price, p0?.let { MoneyInput.plain(it) } ?: "")
        setText(qtyN, qtyText(ch?.qtyNight)); setText(priceN, (ch?.priceNightKop ?: pre.priceNightKop)?.let { MoneyInput.plain(it) } ?: "")
        setText(sum, k0?.takeIf { it >= 0 }?.let { MoneyInput.plain(it) } ?: "")
        setText(usd, ch?.usdCents?.let { MoneyInput.plain(it) } ?: "")
        order = listOfNotNull(FuelMath.Field.PRICE.takeIf { p0 != null }, FuelMath.Field.QTY.takeIf { q0 != null })
        if (ch == null && q0 != null && p0 != null && !two) recompute()

        val monthB = ui.pill(monthName(month), false, 14f) {}
        monthB.setOnClickListener {
            pickMonth(a, OseliStore.today().toString().substring(0, 7)) { m ->
                month = m; monthB.text = monthName(m); prev = prevOf()
                // Whatever the person has not typed follows the new month: price (tariff of that month), night price, sum by residents, shared quantity.
                val p = OPrefill.of(store.load(), t, m, store.tariffPrice(t, m))
                if (FuelMath.Field.PRICE !in typed) { setText(price, p.priceKop?.let { MoneyInput.plain(it) } ?: ""); if (p.priceKop != null) order = FuelMath.touch(order, FuelMath.Field.PRICE) }
                if (!nightTyped) setText(priceN, p.priceNightKop?.let { MoneyInput.plain(it) } ?: "")
                if (t.basis == Basis.PER_PERSON && FuelMath.Field.SUM !in typed) setText(sum, p.kop?.let { MoneyInput.plain(it) } ?: "")
                if (t.sameQtyAs != null && FuelMath.Field.QTY !in typed) setText(qty, qtyText(p.qty))
                perPerson?.text = "${OPeople.at(home, m)} мешк. × ставка" + (t.rateKop?.let { " ${MoneyInput.plain(it)} ₴" } ?: " — задай у ⚙")
                tariffNote?.text = "Обсяг і ціна за ${t.unit.ifEmpty { "одиницю" }}" + if (store.tariffPrice(t, m) != null) " · ціна з «Тарифів»" else ""
                fromReadings(); recompute()
            }
        }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
            setPadding(ui.dp(20), ui.dp(18), ui.dp(16), ui.dp(4))
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label(t.name, 20f, ui.text)); addView(ui.label(home.name, 12.5f, ui.muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(monthB)
        }
        val b = dlg(a).setCustomTitle(head).setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати") { _, _ -> done(false) }
        if (ch != null) b.setNeutralButton("Видалити") { _, _ ->
            val before = store.load(); store.update { OOps.removeCharge(it, ch.id) }; done(true)
            Undo.offerSnapshot(a, ui, "Нарахування видалено", before, { store.load() }, { store.save(it) }) { done(true) }
        }
        val d = b.showStyled().let { if (ch == null && !metered) it.keyboard(sum) else it }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val kop = MoneyInput.moneyOrZero(sum.text.toString())  // 0 ₴ is a sum: a free service
            if (kop == null) { sum.apply { error = "впиши суму (0 — безкоштовно)" + if (metered) " — або обсяг і ціну" else ""; requestFocus() }; return@setOnClickListener }
            if (newMeter.isChecked && !dayTouched) { warn.text = "новий лічильник — постав його показник на колесах"; warn.visibility = View.VISIBLE; return@setOnClickListener }
            val rDay = dayWheels?.second()?.takeIf { dayTouched }?.toDouble()
            val rNight = nightWheels?.second()?.takeIf { rDay != null && nightTouched }?.toDouble()
            val c = Charge(ch?.id ?: id(), t.id, month, kop, MoneyInput.money(usd.text.toString()),
                num(qty.text.toString())?.takeIf { it > 0 }, if (two) num(qtyN.text.toString())?.takeIf { it > 0 } else null,
                MoneyInput.money(price.text.toString()), if (two) MoneyInput.money(priceN.text.toString()) else null,
                rDay, rNight, newMeter.isChecked && rDay != null, note.text.toString().trim())
            if (!store.update { OOps.saveCharge(it, c) }) { android.widget.Toast.makeText(a, "Не збережено: файл даних пошкоджено", android.widget.Toast.LENGTH_LONG).show(); return@setOnClickListener }
            d.dismiss(); done(true)
        }
        d.setOnCancelListener { done(false) }
    }

    /** A new home: name and kind; its first types come from the kind's set. */
    fun newHome(a: Activity, ui: Ui, store: OseliStore, done: (String) -> Unit) {
        val box = box(a, ui)
        val name = field(a, box, "Назва (Квартира, Дача…)", null)
        var kind = Kind.FLAT
        val kindB = BuildsForms.wide(ui, box)
        fun show() { kindB.text = "Вид: " + kindName.getValue(kind) + " · типи: " + OTemplates.types("", kind) { "" }.joinToString { it.name }.ifEmpty { "без типів" } }
        kindB.setOnClickListener { pick(a, "Вид оселі", Kind.values().map { it.name to kindName.getValue(it) }) { kind = Kind.valueOf(it!!); show() } }
        show()
        val d = dlg(a).setTitle("Нова оселя").setView(box).setPositiveButton("Додати", null).setNegativeButton("Скасувати", null).showStyled().keyboard(name)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            if (n.isEmpty()) { name.error = "назва"; return@setOnClickListener }
            var newId = ""
            store.update { o -> OOps.addHome(o, n, kind) { id() }.also { newId = it.homes.last().id } }
            d.dismiss(); done(newId)
        }
    }

    /** A home's details: name, residents from a month, capital, since/until, hide or delete. */
    fun home(a: Activity, ui: Ui, store: OseliStore, h: Home, done: () -> Unit) {
        val box = box(a, ui)
        val name = field(a, box, "Назва", h.name)
        var residents = h.residents.sortedBy { it.from }
        var capital = h.capital
        var since = h.since; var until = h.until
        val resB = BuildsForms.wide(ui, box); val capB = BuildsForms.wide(ui, box)
        val sinceB = BuildsForms.wide(ui, box); val untilB = BuildsForms.wide(ui, box)
        val hide = CheckBox(a).apply { text = "приховати (не показувати й не рахувати)"; isChecked = h.hidden; setTextColor(ui.text) }.also { box.addView(it) }
        // The estimate: what it would sell for now — part of «Статки» in «Кошелі» (a rented home has none).
        val est = if (h.kind == Kind.RENTED) null else {
            box.addView(ui.label("Орієнтовна ринкова ціна" + (h.estOn?.let { " · оцінка від ${Fmt.dmy(it)}" } ?: ""), 12.5f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
            BuildsForms.twin(a, ui, box, "₴ або $ — для «Статків»", h.estKop, h.estUsdCents, usd = true)
        }
        fun show() {
            resB.text = "Мешканці: " + (residents.joinToString { "${it.count} з ${monthShort(it.from)}" }.ifEmpty { "1 (не задано)" })
            capB.text = "Капітальні: " + (capital.takeIf { it.isNotEmpty() }?.let { Fmt.uah(it.sumOf { c -> c.kop }) + " · ${it.size} зап." } ?: "—")
            sinceB.text = "З місяця: " + (since?.let { monthName(it) } ?: "—"); untilB.text = "До місяця: " + (until?.let { monthName(it) } ?: "—")
        }
        val now = OseliStore.today().toString().substring(0, 7)
        resB.setOnClickListener {
            val items = residents.map { r -> r.from to "${r.count} мешк. з ${monthName(r.from)} — прибрати" } + (null to "+ з місяця…")
            pick(a, "Мешканці", items) { from ->
                if (from != null) { residents = residents.filter { it.from != from }; show(); return@pick }
                pickMonth(a, now) { m ->
                    val f = EditText(a).apply { inputType = int; hint = "скільки" }
                    dlg(a).setTitle("Мешканців з ${monthName(m)}").setView(LinearLayout(a).apply { setPadding(ui.dp(20), 0, ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
                        .setPositiveButton("OK") { _, _ -> f.text.toString().toIntOrNull()?.takeIf { it > 0 }?.let { c -> residents = (residents.filter { it.from != m } + Residents(m, c)).sortedBy { it.from }; show() } }
                        .setNegativeButton("Скасувати", null).showStyled().keyboard(f)
                }
            }
        }
        capB.setOnClickListener {
            val items = capital.map { c -> c.id to "${Fmt.dmy(c.date)} · ${capName(c.what)} · ${Fmt.uah(c.kop)} — прибрати" } + (null to "+ додати…")
            pick(a, "Капітальні вкладення", items) { cid ->
                if (cid != null) { capital = capital.filter { it.id != cid }; show(); return@pick }
                capitalForm(a, ui) { c -> capital = capital + c; show() }
            }
        }
        sinceB.setOnClickListener { pick(a, "З місяця", listOf("-" to "— без обмеження", "+" to "вибрати…")) { if (it == "-") { since = null; show() } else pickMonth(a, now) { m -> since = m; show() } } }
        untilB.setOnClickListener { pick(a, "До місяця", listOf("-" to "— досі", "+" to "вибрати…")) { if (it == "-") { until = null; show() } else pickMonth(a, now) { m -> until = m; show() } } }
        show()
        dlg(a).setTitle("Оселя").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                val e = est?.let { (u, d) -> ua.wristhub.core.money.MoneyInput.oneCurrency(u.text.toString(), d.text.toString()) }
                        if (est != null && e == null) android.widget.Toast.makeText(a, "Оцінка: або гривні, або долари — не змінено", android.widget.Toast.LENGTH_LONG).show()
                val changed = e != null && (e.kop != h.estKop || e.usdCents != h.estUsdCents)
                store.update { OOps.saveHome(it, h.copy(name = name.text.toString().trim().ifEmpty { h.name }, residents = residents, capital = capital, since = since, until = until, hidden = hide.isChecked,
                    estKop = if (changed) e!!.kop else h.estKop, estUsdCents = if (changed) e!!.usdCents else h.estUsdCents,
                    estOn = if (!changed) h.estOn else if (e!!.kop == null && e.usdCents == null) null else OseliStore.today().toString())) }
                done()
            }
            .setNeutralButton("Видалити") { _, _ ->
                dlg(a).setTitle("Видалити «${h.name}»?").setMessage("Разом з її типами, нарахуваннями й подіями.")
                    .setPositiveButton("Видалити") { _, _ ->
                        val before = store.load(); store.update { OOps.removeHome(it, h.id) }; done()
                        Undo.offerSnapshot(a, ui, "Оселю видалено", before, { store.load() }, { store.save(it) }) { done() }
                    }.setNegativeButton("Скасувати", null).showStyled()
            }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    private fun capName(w: CapWhat) = when (w) { CapWhat.BUY -> "придбання"; CapWhat.RENOVATION -> "ремонт"; CapWhat.OTHER -> "інше" }

    private fun capitalForm(a: Activity, ui: Ui, done: (Capital) -> Unit) {
        val box = box(a, ui)
        var what = CapWhat.BUY
        var date = OseliStore.today().toString()
        val whatB = BuildsForms.wide(ui, box); val dateB = BuildsForms.wide(ui, box)
        val sum = field(a, box, "Сума, ₴", null, money)
        val note = field(a, box, "Примітка", null)
        fun show() { whatB.text = "Що: " + capName(what); dateB.text = "Дата: " + Fmt.dmy(date) }
        whatB.setOnClickListener { pick(a, "Що", CapWhat.values().map { it.name to capName(it) }) { what = CapWhat.valueOf(it!!); show() } }
        dateB.setOnClickListener { val x = java.time.LocalDate.parse(date); android.app.DatePickerDialog(a, { _, y, m, dd -> date = java.time.LocalDate.of(y, m + 1, dd).toString(); show() }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        show()
        val d = dlg(a).setTitle("Капітальне вкладення").setView(box).setPositiveButton("Додати", null).setNegativeButton("Скасувати", null).showStyled()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val k = MoneyInput.money(sum.text.toString()) ?: run { sum.error = "сума"; return@setOnClickListener }
            done(Capital(id(), date, what, k, null, note.text.toString().trim())); d.dismiss()
        }
    }

    private val months = listOf("січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень")

    /** A type: name, way of counting, unit, zones, «Тарифи» point, rate, pay and reading days, irregular, hidden. */
    fun type(a: Activity, ui: Ui, store: OseliStore, t: CType, isNew: Boolean, done: () -> Unit) {
        val box = box(a, ui)
        val name = field(a, box, "Назва", t.name)
        var basis = t.basis; var zones = t.zones; var point = t.tariffPoint; var sign = t.sign
        val basisB = BuildsForms.wide(ui, box); val signB = BuildsForms.wide(ui, box)
        val unit = field(a, box, "Одиниця (кВт·год, м³…)", t.unit)
        val zonesB = BuildsForms.wide(ui, box); val pointB = BuildsForms.wide(ui, box)
        var yearMonth = t.yearMonth
        val yearB = BuildsForms.wide(ui, box)
        val rate = field(a, box, "Ставка на людину, ₴", t.rateKop?.let { MoneyInput.plain(it) }, money)
        val readFrom = field(a, box, "Показники з числа", t.readFrom?.toString(), int)
        val readTo = field(a, box, "Показники до числа", t.readTo?.toString(), int)
        val payDay = field(a, box, "Сплатити до числа (порожньо — загальний день із ⚙)", t.payDay?.toString(), int)
        val irregular = CheckBox(a).apply { text = "нерегулярна (ремонт, разові)"; isChecked = t.irregular; setTextColor(ui.text) }.also { box.addView(it) }
        val hidden = CheckBox(a).apply { text = "приховати"; isChecked = t.hidden; setTextColor(ui.text) }.also { box.addView(it) }
        val points = TarifyStore(a).meters
        fun show() {
            basisB.text = "Як рахувати: " + basisName.getValue(basis)
            signB.text = if (sign == Sign.INCOME) "Це дохід (з плюсом)" else "Це витрата"
            val m = basis == Basis.METERED
            listOf(unit, zonesB, pointB, readFrom, readTo).forEach { it.visibility = if (m) View.VISIBLE else View.GONE }
            rate.visibility = if (basis == Basis.PER_PERSON || basis == Basis.FIXED) View.VISIBLE else View.GONE
            rate.hint = if (basis == Basis.PER_PERSON) "Ставка на людину, ₴" else "Очікувана сума, ₴ — поки немає нарахувань"
            yearB.text = "Як часто: " + (yearMonth?.let { "раз на рік, ${months[it - 1]}" } ?: "щомісяця")
            yearB.visibility = if (basis == Basis.FIXED) View.VISIBLE else View.GONE
            zonesB.text = "Зони: " + if (zones == 2) "день / ніч" else "одна"
            pointB.text = "Ціна з «Тарифів»: " + (points.firstOrNull { it.id == point }?.let { "${it.icon} ${it.name}".trim() } ?: "—")
            pointB.visibility = if (m && points.isNotEmpty()) View.VISIBLE else View.GONE
        }
        basisB.setOnClickListener { pick(a, "Як рахувати", Basis.values().map { it.name to basisName.getValue(it) }) { basis = Basis.valueOf(it!!); show() } }
        signB.setOnClickListener { sign = if (sign == Sign.INCOME) Sign.EXPENSE else Sign.INCOME; show() }
        yearB.setOnClickListener { pick(a, "Як часто", listOf(null to "щомісяця") + months.mapIndexed { i, n -> (i + 1).toString() to "раз на рік, $n" }) { v -> yearMonth = v?.toInt(); show() } }
        zonesB.setOnClickListener { zones = if (zones == 2) 1 else 2; show() }
        pointB.setOnClickListener {
            pick(a, "Точка обліку в «Тарифах»", listOf(null to "—") + points.map { it.id to "${it.icon} ${it.name}".trim() }) { id ->
                point = id; points.firstOrNull { it.id == id }?.let { p -> if (p.zoning == ua.wristhub.core.tarify.Zoning.TWO_ZONE) zones = 2 }; show()
            }
        }
        show()
        fun day(e: EditText) = e.text.toString().toIntOrNull()?.coerceIn(1, 31)
        val b = dlg(a).setTitle(if (isNew) "Новий тип" else "Тип").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                val m = basis == Basis.METERED
                val next = t.copy(name = name.text.toString().trim().ifEmpty { t.name }, basis = basis, sign = sign,
                    unit = if (m) unit.text.toString().trim() else "", zones = if (m) zones else 1, tariffPoint = if (m) point else null,
                    rateKop = if (basis == Basis.PER_PERSON || basis == Basis.FIXED) MoneyInput.moneyOrZero(rate.text.toString()) else t.rateKop,
                    yearMonth = if (basis == Basis.FIXED) yearMonth else null,
                    readFrom = if (m) day(readFrom) else null, readTo = if (m) day(readTo) else null, payDay = day(payDay),
                    irregular = irregular.isChecked, hidden = hidden.isChecked)
                store.update { if (isNew) OOps.addType(it, next) else OOps.saveType(it, next) }
                done()
            }.setNegativeButton("Скасувати", null)
        b.showStyled()
    }

    /** A home's event: name, date, repeat every N months. */
    fun event(a: Activity, ui: Ui, store: OseliStore, homeId: String, e: Event?, done: () -> Unit) {
        val box = box(a, ui)
        val name = field(a, box, "Що (повірка лічильника, сервіс котла…)", e?.name)
        var date = e?.date ?: OseliStore.today().plusMonths(1).toString()
        val dateB = BuildsForms.wide(ui, box)
        val every = field(a, box, "Повторювати кожні N місяців — необов'язково", e?.everyMonths?.toString(), int)
        fun show() { dateB.text = "Дата: " + Fmt.dmy(date) }
        dateB.setOnClickListener { val x = java.time.LocalDate.parse(date); android.app.DatePickerDialog(a, { _, y, m, dd -> date = java.time.LocalDate.of(y, m + 1, dd).toString(); show() }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        show()
        val b = dlg(a).setTitle(if (e == null) "Нова подія" else "Подія").setView(box)
            .setPositiveButton("Зберегти") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { return@setPositiveButton }
                store.update { OOps.saveEvent(it, Event(e?.id ?: id(), homeId, n, date, every.text.toString().toIntOrNull()?.takeIf { it > 0 }, e?.note ?: "")) }
                done()
            }.setNegativeButton("Скасувати", null)
        if (e != null) b.setNeutralButton("Видалити") { _, _ -> store.update { OOps.removeEvent(it, e.id) }; done() }
        b.showStyled().let { if (e == null) it.keyboard(name) else it }
    }
}
