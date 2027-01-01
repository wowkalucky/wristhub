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
import ua.wristhub.core.kolesa.ChargeSession
import ua.wristhub.core.kolesa.Fuel
import ua.wristhub.core.kolesa.KCharge
import ua.wristhub.core.kolesa.FuelMath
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
import ua.wristhub.core.kolesa.inUsd
import ua.wristhub.core.money.DealBook
import ua.wristhub.core.money.MoneyInput
import ua.wristhub.core.money.Planned
import ua.wristhub.core.money.RateBook
import ua.wristhub.core.money.RateSource

/** «Колеса» money and dates as the screens show them. */
object KFmt {
    fun uah(kop: Long) = Fmt.uah(kop)
    fun usd(cents: Long) = Fmt.usd(cents)
    fun km(km: Long) = Fmt.km(km)
    fun dec(x: Double, digits: Int) = Fmt.dec(x, digits)
    fun dm(d: String?) = Fmt.dm(d)
    fun dmy(d: String?) = Fmt.dmy(d)

    /** Today's main rate (НБУ when the city has none). */
    fun rate(k: Kolesa, today: String): Double? = RateBook(k.rates).let { it.today(k.mainRate, today) ?: it.today(RateSource.NBU, today) }
    fun usdOf(k: Kolesa, kop: Long, today: String): String = rate(k, today)?.let { "≈ " + usd(RateBook.cents(kop, it)) } ?: "$ —"

    /** A fact sum in the main currency (the ₴/$ switch); $ with records lacking a rate gets «*». */
    fun money(k: Kolesa, s: ua.wristhub.core.kolesa.SumUsd): String =
        if (!k.inUsd) uah(s.kop) else if (s.noRate > 0 && s.usdCents == 0L && s.kop != 0L) "$ —" else usd(s.usdCents) + if (s.noRate > 0) "*" else ""
    /** The other currency, for the second line when «Подвійний облік» is on. */
    fun moneyOther(k: Kolesa, s: ua.wristhub.core.kolesa.SumUsd): String =
        if (k.inUsd) uah(s.kop) else if (s.noRate > 0 && s.usdCents == 0L && s.kop != 0L) "$ —" else usd(s.usdCents) + if (s.noRate > 0) "*" else ""
    /** An expected ₴ sum in the main currency: $ at today's rate. */
    fun moneyKop(k: Kolesa, kop: Long, today: String): String = if (!k.inUsd) uah(kop) else rate(k, today)?.let { usd(RateBook.cents(kop, it)) } ?: "$ —"
    /** A kilometre in the main currency: «1,62 ₴», or «$0,036» from historic rates ([usd] — $ per km; null — unknown). */
    fun perKm(k: Kolesa, kop: Long, usd: Double?, noRate: Int = 0): String =
        if (!k.inUsd) dec(kop / 100.0, 2) + " ₴" else usd?.let { "$" + dec(it, 3) + if (noRate > 0) "*" else "" } ?: "$ —"
    /** A chart value: thousands of ₴, or plain $ (expected ₴ converted at today's rate). */
    // Charts in whole units of either currency — the axis reads «69k» for ₴ just as «1,5k» for $.
    fun chart(k: Kolesa, s: ua.wristhub.core.kolesa.SumUsd): Float = if (k.inUsd) s.usdCents / 100f else s.kop / 100f
    /** [minor] in the main currency's minor units (kopecks or cents) as a chart value. */
    fun chartMinor(k: Kolesa, minor: Long): Float = minor / 100f
    fun chartKop(k: Kolesa, kop: Long, today: String): Float = if (!k.inUsd) kop / 100f else rate(k, today)?.let { RateBook.cents(kop, it) / 100f } ?: 0f
    fun unit(k: Kolesa) = if (k.inUsd) "$" else "₴"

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
        val b = BuildsForms.wide(ui, v)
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
    private fun kmWheels(a: Activity, ui: Ui, box: LinearLayout, k: Kolesa, vehicleId: String, start: Long?, caption: String,
                         at: String = KolesaStore.today().toString(), self: String? = null): Pair<Long, () -> Long> {
        val today = KolesaStore.today().toString()
        // The reading before this record's day (the record itself left out), so an old record is not compared with today's.
        val others = k.copy(records = k.records.filter { it.id != self }, readings = k.readings.filter { it.id != self })
        val last = Mileage.points(others, vehicleId).lastOrNull { it.first <= at }
        val base = start ?: last?.second ?: k.vehicles.firstOrNull { it.id == vehicleId }?.buyKm ?: 0L
        caption(ui, box, caption)
        val est = Mileage.at(k, vehicleId, today, today)
        val (view, value) = ui.odometerWheels(a, base, last?.second, "км від ${KFmt.dm(last?.first)}") { v ->
            if (start == null && v == base) "Одометр" + (est?.takeIf { it != base }?.let { " ≈ ${KFmt.km(it)}" } ?: "") else null }
        box.addView(view)
        return base to value
    }

    private fun course(k: Kolesa, date: String) = RateBook(k.rates).let { it.on(date, k.mainRate)?.first ?: it.on(date, RateSource.NBU)?.first }

    /**
     * A record: refuel, charge, service, fine… [opId] — completing a planned operation (its reference moves);
     * [catHint] — the category to start with. A km below an earlier reading is shown and needs a second «Зберегти».
     */
    /** [prefill]: a new record's fields given beforehand (from a «Кошелі» operation); [saved] gets the record once stored. */
    fun record(a: Activity, ui: Ui, store: KolesaStore, rec: Rec?, vehicleId: String, catHint: String?, opId: String? = null,
               prefill: Rec? = null, saved: (Rec) -> Unit = {}, done: () -> Unit) {
        val k = store.load()
        val v = k.vehicles.first { it.id == vehicleId }
        val today = KolesaStore.today().toString()
        val start = rec ?: prefill ?: opId?.let { KOps.prefill(k, it, today) }
        var date = start?.date ?: today
        var cat = start?.catId ?: catHint ?: KDefaults.visible(k, v).first().id
        var deal = start?.dealId
        // One currency at a time — dollars are rare; a record typed in $ opens in $.
        var usdMode = rec?.usdCents != null
        val box = box(a, ui)

        // A saved record can go to another vehicle (put on the wrong one by mistake).
        val owners = k.vehicles.filter { !it.hidden && (!it.sold || it.id == vehicleId) }
        var owner = vehicleId
        if (rec != null && owners.size > 1) BuildsForms.wide(ui, box).apply {
            fun paint() { text = "Авто: ${owners.firstOrNull { it.id == owner }?.name ?: ""} ▾" + if (owner != vehicleId) " — перенесеться" else "" }
            paint()
            setOnClickListener { dlg(a).setTitle("На яке авто").setItems(owners.map { it.name }.toTypedArray()) { _, i -> owner = owners[i].id; paint() }.showStyled() }
        }

        // Sum with the ₴ / $ switch beside it.
        val sumRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false; setPadding(0, ui.dp(6), 0, 0) }
        val sum = EditText(a).apply { hint = "Сума"; inputType = money; textSize = 22f }
        val sign = ui.label("", 20f, ui.muted).apply { setPadding(ui.dp(6), 0, ui.dp(10), 0) }
        val curUah = ui.pill("₴", !usdMode, 14f) {}; val curUsd = ui.pill("$", usdMode, 14f) {}
        sumRow.addView(sum, LinearLayout.LayoutParams(0, -2, 1f)); sumRow.addView(sign.apply { text = ""; setPadding(0, 0, ui.dp(8), 0) })
        // Hryvnias only («Подвійний облік у USD» off): no ₴/$ switch — unless the record was typed in dollars.
        if (ua.wristhub.core.kolesa.KDual.on(k) || usdMode) { sumRow.addView(curUah, LinearLayout.LayoutParams(ui.dp(48), -2).apply { rightMargin = ui.dp(4) }); sumRow.addView(curUsd, LinearLayout.LayoutParams(ui.dp(48), -2)) }
        box.addView(sumRow)

        // Price per unit and quantity (fuel, charging): any two of sum / price / quantity give the third.
        val fuelRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false }
        val price = EditText(a).apply { hint = "ціна"; inputType = money }
        val priceUnit = ui.label("", 14f, ui.muted).apply { setPadding(ui.dp(4), 0, ui.dp(12), 0) }
        val qty = EditText(a).apply { hint = "0"; inputType = money }
        val qtyUnit = ui.label("", 14f, ui.muted).apply { setPadding(ui.dp(4), 0, 0, 0) }
        fuelRow.addView(price, LinearLayout.LayoutParams(0, -2, 1f)); fuelRow.addView(priceUnit)
        fuelRow.addView(qty, LinearLayout.LayoutParams(0, -2, 1f)); fuelRow.addView(qtyUnit)
        box.addView(fuelRow)

        // A home charge counted from battery % and time: kWh with losses, the price weighed by day and night minutes.
        // Charging: «Вдома» counts kWh, price and sum from % and time; «Станція» — sum or price with kWh, as typed.
        var home = KCharge.startsAtHome(k, vehicleId, rec ?: prefill)
        val modeRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; setPadding(0, ui.dp(8), 0, 0) }
        box.addView(modeRow, box.indexOfChild(fuelRow))
        val socBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }.also { box.addView(it) }
        var session: ChargeSession? = start?.session
        // No capacity on the vehicle yet: typed here, kept on the vehicle when the record is saved.
        val capField = EditText(a).apply { hint = "Ємність батареї, кВт·год"; inputType = money; visibility = if (v.batteryKwh == null) View.VISIBLE else View.GONE }.also { socBox.addView(it) }
        fun capNow() = v.batteryKwh ?: num(capField.text.toString())?.takeIf { it > 0 }
        // Battery % on two sliders 0–100; «з» never above «по» (dragging one past the other moves it along).
        var fromV = session?.fromPct ?: 20; var toV = session?.toPct ?: 80
        var applySessionRef: () -> Unit = {}
        fun slider(caption: String, value: Int, set: (Int) -> Unit): android.widget.SeekBar {
            val lab = ui.label("", 15f, ui.text, bold = true).apply { setPadding(0, ui.dp(8), 0, 0) }
            socBox.addView(lab)
            val bar = android.widget.SeekBar(a).apply { max = 100; progress = value; setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10)) }
            fun paint(x: Int) { lab.text = "$caption $x%" }
            paint(value)
            bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: android.widget.SeekBar, x: Int, user: Boolean) { paint(x); if (user) { set(x); applySessionRef() } }
                override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(b: android.widget.SeekBar) {}
            })
            socBox.addView(bar, LinearLayout.LayoutParams(-1, -2))
            return bar
        }
        lateinit var toBar: android.widget.SeekBar
        val fromBar = slider("Заряд з", fromV) { x -> fromV = x; if (toV < x) { toV = x; toBar.progress = x } }
        toBar = slider("по", toV) { x -> toV = x; if (fromV > x) { fromV = x; fromBar.progress = x } }
        val twoDefault = TarifyStore(a).meters.any { it.category == ua.wristhub.core.tarify.Category.HOUSEHOLD && it.zoning == ua.wristhub.core.tarify.Zoning.TWO_ZONE }
        val d0 = LocalDate.parse(date)
        var tStart = session?.start ?: d0.minusDays(1).atTime(23, 0).toString()
        var tEnd = session?.end ?: d0.atTime(7, 0).toString()
        val timeRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false; setPadding(0, ui.dp(6), 0, 0) }.also { socBox.addView(it) }
        fun hm(t: String) = java.time.LocalDateTime.parse(t).let { "%02d.%02d %02d:%02d".format(it.dayOfMonth, it.monthValue, it.hour, it.minute) }
        val startB = ui.pill("", false, 13f) {}; val endB = ui.pill("", false, 13f) {}
        timeRow.addView(startB, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) }); timeRow.addView(ui.label("→", 16f, ui.muted).apply { setPadding(ui.dp(4), 0, ui.dp(4), 0) }); timeRow.addView(endB, LinearLayout.LayoutParams(0, -2, 1f))
        val twoZone = android.widget.CheckBox(a).apply { text = "двозонний (ніч 23–07 — половина ціни)"; setTextColor(ui.text); isChecked = session?.twoZone ?: twoDefault }.also { socBox.addView(it) }
        val socNote = ui.label("", 12.5f, ui.muted).also { socBox.addView(it) }
        var applySession: () -> Unit = {}
        fun pickTime(t: String, set: (String) -> Unit) {
            val x = java.time.LocalDateTime.parse(t)
            DatePickerDialog(a, { _, y, m, dd -> android.app.TimePickerDialog(a, { _, h, mi -> set(java.time.LocalDateTime.of(y, m + 1, dd, h, mi).toString()); applySession() }, x.hour, x.minute, true).show() },
                x.year, x.monthValue - 1, x.dayOfMonth).show()
        }
        startB.setOnClickListener { pickTime(tStart) { tStart = it } }; endB.setOnClickListener { pickTime(tEnd) { tEnd = it } }

        val (kmBase, kmValue) = kmWheels(a, ui, box, k, vehicleId, start?.km, "Пробіг, км — необов'язково", date, rec?.id)
        // «Де» offers the places typed before: this category's first, then the most used.
        val place = android.widget.AutoCompleteTextView(a).apply {
            hint = "Де (АЗС, СТО…)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; threshold = 1
            setText(start?.place ?: ""); setTextColor(ui.text)
            setOnFocusChangeListener { v, has -> if (has && text.isEmpty() && adapter?.count ?: 0 > 0) (v as android.widget.AutoCompleteTextView).showDropDown() }
            setOnClickListener { if (text.isEmpty() && adapter?.count ?: 0 > 0) showDropDown() }
        }.also { box.addView(it) }
        fun places() = place.setAdapter(android.widget.ArrayAdapter(a, android.R.layout.simple_dropdown_item_1line, ua.wristhub.core.kolesa.KPlaces.suggest(k, cat)))
        val note = field(a, box, "Примітка", start?.note)
        // «Чим оплачено»: a record from a bank operation is a card one; a wallet — the one this vehicle paid from last.
        val payRow = PayRow(a, ui, box, start?.pay ?: if (prefill != null) ua.wristhub.core.money.Pay.CARD else null,
            start?.walletId ?: ua.wristhub.core.kolesa.KWallets.lastWallet(k, vehicleId),
            k.wallets.filter { !it.hidden || it.id == start?.walletId }.map { it.id to it.name }) { name ->
                newId().also { id -> store.update { ua.wristhub.core.kolesa.KWallets.add(it, name, id) } } }
        // The category is set by the button that opened the form: last, to change only when needed.
        val catB = BuildsForms.wide(ui, box)
        val dealB = BuildsForms.wide(ui, box)
        val deals = k.deals.filter { it.vehicleId == vehicleId }

        var filling = false
        var socShownRef: (() -> Unit)? = null
        var order = listOf<FuelMath.Field>()
        fun setText(e: EditText, t: String) { filling = true; e.setText(t); filling = false }
        fun shown(kop: Long?, usd: Long?) = (if (usdMode) usd else kop)?.takeIf { it > 0 }?.let { MoneyInput.plain(it) } ?: ""
        fun recompute() {
            if (fuelRow.visibility != View.VISIBLE) return
            val sv = MoneyInput.money(sum.text.toString()); val pv = MoneyInput.money(price.text.toString()); val qv = num(qty.text.toString())?.takeIf { it > 0 }
            when (FuelMath.toCompute(order)) {
                FuelMath.Field.SUM -> if (pv != null && qv != null) setText(sum, MoneyInput.plain(FuelMath.sum(pv, qv)))
                FuelMath.Field.PRICE -> if (sv != null && qv != null) FuelMath.price(sv, qv)?.let { setText(price, MoneyInput.plain(it)) }
                FuelMath.Field.QTY -> if (sv != null && pv != null) FuelMath.qty(sv, pv)?.let { setText(qty, MoneyInput.plain(Math.round(it * 100))) }
                null -> {}
            }
        }
        fun watch(e: EditText, f: FuelMath.Field) = e.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(x: CharSequence?, s: Int, c: Int, n: Int) {}
            override fun onTextChanged(x: CharSequence?, s: Int, b: Int, c: Int) {}
            override fun afterTextChanged(x: android.text.Editable?) { if (!filling) { order = FuelMath.touch(order, f); recompute() } }
        })
        watch(sum, FuelMath.Field.SUM); watch(price, FuelMath.Field.PRICE); watch(qty, FuelMath.Field.QTY)

        fun refresh() {
            val unit = when (cat) { "fuel" -> "л"; "charge" -> "кВт·год"; else -> null }
            fuelRow.visibility = if (unit == null) View.GONE else View.VISIBLE
            val cur = if (usdMode) "$" else "₴"
            priceUnit.text = "$cur/${unit ?: ""}"; qtyUnit.text = unit ?: ""
            listOf(curUah to !usdMode, curUsd to usdMode).forEach { (p, on) ->
                p.background = ui.round(if (on) ui.accent else ui.field, 22); p.setTextColor(if (on) android.graphics.Color.BLACK else ui.text) }
            catB.text = "Категорія: " + (k.categories.firstOrNull { it.id == cat }?.name ?: "—")
            socShownRef?.invoke()
            dealB.text = "Домовленість: " + (deal?.let { id -> deals.firstOrNull { it.id == id }?.title } ?: "—")
            dealB.visibility = if (deals.isEmpty()) View.GONE else View.VISIBLE
            places()
        }
        fun fillMoney() {
            val q = start?.qty?.takeIf { it > 0 }
            val sKop = start?.kop?.takeIf { it > 0 }; val sUsd = start?.usdCents
            setText(sum, shown(sKop, sUsd))
            setText(qty, q?.let { MoneyInput.plain(Math.round(it * 100)) } ?: "")
            val base = if (usdMode) sUsd else sKop
            setText(price, if (base != null && q != null) FuelMath.price(base, q)?.let { MoneyInput.plain(it) } ?: "" else "")
            order = listOfNotNull(FuelMath.Field.QTY.takeIf { q != null }, FuelMath.Field.SUM.takeIf { base != null })
        }
        // (before, after) texts of sum and price at the last switch: switching straight back restores what was typed, not a rounded round trip.
        var undo: Pair<List<String>, List<String>>? = null
        // Charging is mostly at home: «Вдома» and the household (day) price from «Тарифи», both editable.
        val homeKop = TarifyStore(a).data?.household?.kopVat?.toLong()
        fun homeDefaults() {
            if (rec != null || opId != null || cat != "charge") return
            if (place.text.isBlank() && home) place.setText("Вдома")
            if (price.text.isBlank() && homeKop != null) {
                val c = course(k, date)
                val p = if (usdMode) c?.let { RateBook.cents(homeKop, it) } else homeKop
                p?.let { setText(price, MoneyInput.plain(it)); order = FuelMath.touch(order, FuelMath.Field.PRICE) }
            }
        }
        applySession = {
            startB.text = hm(tStart); endB.text = hm(tEnd)
            val cap = capNow()
            session = ChargeSession(fromV, toV, tStart, tEnd, twoZone.isChecked)
            val s = session
            val kwh = s?.let { KCharge.kwh(it, cap, KCharge.eff(v)) }
            val share = s?.let { KCharge.nightShare(it) }
            socNote.text = when (val pr = KCharge.problem(s, cap)) {
                null -> "${MoneyInput.plain(Math.round((kwh ?: 0.0) * 100))} кВт·год з розетки (ККД ${Math.round(KCharge.eff(v) * 100)}%)" +
                    (if (s!!.twoZone) " · ніч ${Math.round((share ?: 0.0) * 100)}%" else "") + (if (homeKop == null) " · ціни з «Тарифів» немає — впиши ₴/кВт·год" else "")
                else -> pr.replaceFirstChar { it.uppercase() }
            }
            if (kwh != null && share != null) {
                setText(qty, MoneyInput.plain(Math.round(kwh * 100))); order = FuelMath.touch(order, FuelMath.Field.QTY)
                homeKop?.let { day -> val pk = KCharge.price(s!!, day)
                    val p = if (usdMode) course(k, date)?.let { RateBook.cents(pk, it) } else pk
                    p?.let { setText(price, MoneyInput.plain(it)); order = FuelMath.touch(order, FuelMath.Field.PRICE) } }
                recompute()
            }
        }
        applySessionRef = { applySession() }
        listOf(capField).forEach { it.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(x: CharSequence?, s: Int, c: Int, n: Int) {}
            override fun onTextChanged(x: CharSequence?, s: Int, b: Int, c: Int) {}
            override fun afterTextChanged(x: android.text.Editable?) { applySession() }
        }) }
        twoZone.setOnCheckedChangeListener { _, _ -> applySession() }
        fun socShown() {
            val on = cat == "charge"
            modeRow.visibility = if (on) View.VISIBLE else View.GONE
            socBox.visibility = if (on && home) View.VISIBLE else View.GONE
            sum.hint = if (on && home) "Сума — порахується" else "Сума"
            modeRow.removeAllViews()
            listOf(true to "Вдома", false to "Станція").forEach { (h, t) ->
                modeRow.addView(ui.pill(t, h == home, 14f) {
                    if (h == home) return@pill
                    home = h
                    if (rec == null) { if (h && place.text.isBlank()) place.setText("Вдома") else if (!h && place.text.toString() == "Вдома") place.setText("") }
                    if (h) applySession() else session = null
                    socShown()
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) })
            }
        }
        startB.text = hm(tStart); endB.text = hm(tEnd)
        fun switchTo(usd: Boolean) {
            if (usd == usdMode) return
            val now = listOf(sum.text.toString(), price.text.toString())
            val back = undo?.takeIf { it.second == now }?.first
            // Typed sum and price convert at the day's course, so switching keeps what was entered.
            val c = course(k, date)
            fun conv(t: String) = MoneyInput.money(t)?.let { x -> c?.let { if (usd) RateBook.cents(x, it) else RateBook.kop(x, it) } }?.let { MoneyInput.plain(it) } ?: ""
            val next = back ?: now.map(::conv)
            usdMode = usd
            setText(sum, next[0]); setText(price, next[1])
            undo = if (back == null) now to next else null
            refresh()
        }
        curUah.setOnClickListener { switchTo(false) }; curUsd.setOnClickListener { switchTo(true) }
        catB.setOnClickListener { pick(a, "Категорія", KDefaults.visible(k, v).filter { it.id != "sell" }.map { it.id to it.name }) { cat = it!!; refresh(); homeDefaults() } }
        dealB.setOnClickListener { pick(a, "За домовленістю", listOf(null to "—") + deals.map { it.id to it.title }) { deal = it; deals.firstOrNull { d -> d.id == it }?.let { d -> cat = d.catId }; refresh() } }
        socShownRef = ::socShown
        fillMoney(); refresh(); homeDefaults()
        // After the money fields are filled: a home charge shows its kWh, price and sum at once.
        if (cat == "charge" && home) applySession()

        // Title on the left, the date on the right — tap to change it.
        val title = when { opId != null -> "Виконано: " + k.ops.first { it.id == opId }.title; rec == null -> "Новий запис"; else -> "Запис" }
        val dateB = ui.pill(KFmt.dmy(date), false, 14f) {}
        dateB.setOnClickListener {
            val x = LocalDate.parse(date)
            DatePickerDialog(a, { _, y, m, dd -> date = LocalDate.of(y, m + 1, dd).toString(); dateB.text = KFmt.dmy(date) }, x.year, x.monthValue - 1, x.dayOfMonth).show()
        }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
            setPadding(ui.dp(20), ui.dp(18), ui.dp(16), ui.dp(4))
            addView(ui.label(title, 20f, ui.text).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(dateB)
        }
        val b = dlg(a).setCustomTitle(head)
            .setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (rec != null) b.setNeutralButton("Видалити") { _, _ -> val before = store.load(); store.update { KOps.removeRecord(it, rec.id) }; done()
            Undo.offerSnapshot(a, ui, "Запис видалено", before, { store.load() }, { store.save(it) }) { done() } }
        // A new one starts with the keyboard: fuel and charging at the quantity (the price is usually known), others at the sum.
        // An existing one opens to be read — the keyboard would hide «Видалити».
        // A home charge is set on the sliders: the keyboard only for a missing capacity.
        val focus: View? = if (cat == "charge" && home) capField.takeIf { it.visibility == View.VISIBLE } else if (fuelRow.visibility == View.VISIBLE) qty else sum
        val d = b.showStyled().let { if (rec == null && focus != null) it.keyboard(focus) else it }
        var warned = false
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val atHome = cat == "charge" && home
            if (atHome) {
                applySession()
                KCharge.problem(session, capNow())?.let { pr -> toast(a, pr.replaceFirstChar { it.uppercase() }); return@setOnClickListener }
                if (MoneyInput.money(sum.text.toString()) == null) { price.apply { error = "впиши ціну за кВт·год"; requestFocus() }; return@setOnClickListener }
            }
            val typed = MoneyInput.money(sum.text.toString())
            if (typed == null) { sum.apply { error = "впиши суму" + if (fuelRow.visibility == View.VISIBLE) " — або ціну й кількість" else ""; requestFocus() }; return@setOnClickListener }
            val am = when {
                !usdMode -> MoneyInput.Amounts(typed, null)
                // Unchanged dollars of a record keep its own ₴ (typed both, or at that day's course).
                rec?.usdCents == typed -> MoneyInput.Amounts(rec.kop, typed)
                else -> MoneyInput.amounts("", sum.text.toString(), course(k, date))
            }
            if (am == null) { sum.apply { error = "немає курсу на цю дату — перемкни на ₴"; requestFocus() }; return@setOnClickListener }
            val kmV = kmValue().takeIf { start?.km != null || it != kmBase }
            val others = k.copy(records = k.records.filter { it.id != rec?.id })
            val w = kmV?.let { KOps.warnKm(others, vehicleId, date, it) }
            if (w != null && !warned) { warned = true; toast(a, "Пробіг $w — збережи ще раз, якщо так і є"); return@setOnClickListener }
            val q = num(qty.text.toString())?.takeIf { fuelRow.visibility == View.VISIBLE && it > 0 }
            val (pay, wallet) = payRow.value()
            val nr = Rec(rec?.id ?: newId(), vehicleId, date, am.kop, am.usdCents, cat, kmV, q, place.text.toString().trim(), note.text.toString().trim(), deal, rec?.opId,
                pay = pay, walletId = wallet, session = session.takeIf { atHome })
            val newCap = capNow().takeIf { atHome && v.batteryKwh == null }
            if (newCap != null) store.update { cur -> cur.copy(vehicles = cur.vehicles.map { x -> if (x.id == vehicleId) x.copy(batteryKwh = newCap) else x }) }
            store.update { cur -> (if (opId != null) KOps.done(cur, opId, nr) else KOps.saveRecord(cur, nr.copy(opPrevDate = rec?.opPrevDate, opPrevKm = rec?.opPrevKm)))
                .let { x -> if (owner != vehicleId) KOps.moveRecordTo(x, nr.id, owner) else x } }
            if (owner != vehicleId) toast(a, "Перенесено на ${owners.firstOrNull { it.id == owner }?.name ?: ""}")
            saved(nr); d.dismiss(); done()
        }
    }

    /** An odometer reading with no money. */
    fun reading(a: Activity, ui: Ui, store: KolesaStore, r: Reading?, vehicleId: String, done: () -> Unit) {
        val k = store.load(); val today = KolesaStore.today().toString()
        val box = box(a, ui)
        var date = r?.date ?: today
        dateButton(a, ui, box, "Дата", date, false) { date = it!! }
        val (kmBase, kmValue) = kmWheels(a, ui, box, k, vehicleId, r?.km, "Показ одометра, км", date, r?.id)
        val b = dlg(a).setTitle("Пробіг").setView(box).setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (r != null) b.setNeutralButton("Видалити") { _, _ -> val before = store.load(); store.update { it.copy(readings = it.readings.filter { x -> x.id != r.id }) }; done()
            Undo.offerSnapshot(a, ui, "Пробіг видалено", before, { store.load() }, { store.save(it) }) { done() } }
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
        val catB = BuildsForms.wide(ui, box)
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
        if (op != null) b.setNeutralButton("Видалити") { _, _ -> val before = store.load(); store.update { it.copy(ops = it.ops.filter { x -> x.id != op.id }) }; done()
            Undo.offerSnapshot(a, ui, "Операцію видалено", before, { store.load() }, { store.save(it) }) { done() } }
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
        val catB = BuildsForms.wide(ui, box)
        fun showCat() { catB.text = "Категорія: " + (k.categories.firstOrNull { it.id == cat }?.name ?: "—") }
        catB.setOnClickListener { pick(a, "Категорія", listOf("credit", "buy").map { id -> id to k.categories.first { it.id == id }.name }) { cat = it!!; showCat() } }
        showCat()
        val (uah, usd) = BuildsForms.twin(a, ui, box, "Загальна сума — ₴ або $", deal?.totalKop, deal?.totalUsdCents, usd = ua.wristhub.core.kolesa.KDual.on(k))
        val b = dlg(a).setTitle(if (deal == null) "Нова домовленість" else "Домовленість").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (deal != null) b.setNeutralButton("Видалити") { _, _ -> val before = store.load()
            store.update { it.copy(deals = it.deals.filter { x -> x.id != deal.id }, records = it.records.map { r -> if (r.dealId == deal.id) r.copy(dealId = null) else r }) }; done()
            Undo.offerSnapshot(a, ui, "Домовленість видалено", before, { store.load() }, { store.save(it) }) { done() } }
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
        val dual = ua.wristhub.core.kolesa.KDual.on(store.load())
        val (uah, usd) = BuildsForms.twin(a, ui, box, "Сума — ₴ або $", p?.kop, p?.usdCents, focusUsd = deal.totalUsdCents != null, usd = dual)
        val b = dlg(a).setTitle("Платіж · ${deal.title}").setView(box).setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (p != null) b.setNeutralButton("Видалити") { _, _ -> val before = store.load(); save(store, deal, p, null); done()
            Undo.offerSnapshot(a, ui, "Платіж видалено", before, { store.load() }, { store.save(it) }) { done() } }
        val d = b.showStyled().let { if (p == null) it.keyboard(if (deal.totalUsdCents != null && dual) usd else uah) else it }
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
        var batShownRef: (() -> Unit)? = null
        val kinds = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }.also { box.addView(it) }
        val fuels = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }.also { box.addView(it) }
        fun paint() {
            kinds.removeAllViews(); fuels.removeAllViews()
            Kind.values().forEach { x -> kinds.addView(ui.pill(KFmt.kindName.getValue(x), x == kind, 13f) { kind = x; paint(); batShownRef?.invoke() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4); topMargin = ui.dp(6) }) }
            if (kind == Kind.ICE || kind == Kind.HYBRID) Fuel.values().forEach { x -> fuels.addView(ui.pill(KFmt.fuelName.getValue(x), x == fuel, 13f) { fuel = x; paint() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4); topMargin = ui.dp(6) }) }
        }
        paint()
        caption(ui, box, "Купівля")
        var bought = veh?.boughtOn
        dateButton(a, ui, box, "Дата купівлі", bought, true) { bought = it }
        val (uah, usd) = BuildsForms.twin(a, ui, box, "Ціна — ₴ або $", veh?.buyKop, veh?.buyUsdCents, usd = ua.wristhub.core.kolesa.KDual.on(store.load()))
        caption(ui, box, "Пробіг при купівлі, км")
        val (kmView, kmValue) = ui.odometerWheels(a, veh?.buyKm ?: 0L, null, "км") { v -> if (v == 0L) "не вказано" else KFmt.km(v) }
        box.addView(kmView)
        // Battery (EV, hybrid): home charging counted from % and time needs its capacity; efficiency — wall to battery.
        val batBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }.also { box.addView(it) }
        caption(ui, batBox, "Батарея — для зарядки з % і часу")
        val batKwh = field(a, batBox, "Ємність, кВт·год", veh?.batteryKwh?.let { MoneyInput.plain(Math.round(it * 100)) }, money)
        val batEff = field(a, batBox, "ККД зарядки вдома, % (${Math.round(ua.wristhub.core.kolesa.KCharge.DEFAULT_EFF * 100)}, якщо порожньо)", veh?.chargeEffPct?.toString(), InputType.TYPE_CLASS_NUMBER)
        fun batShown() { batBox.visibility = if (kind == Kind.EV || kind == Kind.HYBRID) View.VISIBLE else View.GONE }
        batShown(); batShownRef = ::batShown
        // The estimate: what it would sell for now — the capital kilometre of a vehicle still owned.
        val est = if (veh?.sold == true) null else {
            caption(ui, box, "Орієнтовна ціна продажу зараз" + (veh?.estOn?.let { " · оцінка від ${KFmt.dmy(it)}" } ?: ""))
            BuildsForms.twin(a, ui, box, "₴ або $ — для капітального кілометра", veh?.estKop, veh?.estUsdCents, usd = true)
        }
        var hidden = veh?.hidden ?: false
        if (veh != null) box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.label("Приховати", 15f), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.switch(hidden) { hidden = it })
        })
        val b = dlg(a).setTitle(if (veh == null) "Новий транспорт" else veh.name).setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (veh != null) b.setNeutralButton("Видалити") { _, _ ->
            // At once, with everything of its own — and «Повернути» for a few seconds.
            val before = store.load(); store.update { KOps.removeVehicle(it, veh.id) }; done()
            Shortcuts.disable(a, listOf("kolesa-add-${veh.id}"), "Транспорт видалено")
            Undo.offerSnapshot(a, ui, "«${veh.name}» видалено", before, { store.load() }, { store.save(it) }) { Shortcuts.enable(a, listOf("kolesa-add-${veh.id}")); done() }
        }
        val d = b.showStyled()
        name.requestFocus()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            if (n.isEmpty()) { name.apply { error = "назва"; requestFocus() }; return@setOnClickListener }
            val price = MoneyInput.oneCurrency(uah.text.toString(), usd.text.toString())
            if (price == null) { usd.apply { error = "або гривні, або долари"; requestFocus() }; return@setOnClickListener }
            val estimate = est?.let { (eu, ed) -> MoneyInput.oneCurrency(eu.text.toString(), ed.text.toString()) ?: run { ed.apply { error = "або гривні, або долари"; requestFocus() }; return@setOnClickListener } }
            val f = fuel.takeIf { kind == Kind.ICE || kind == Kind.HYBRID }
            val ev = kind == Kind.EV || kind == Kind.HYBRID
            val cap = num(batKwh.text.toString())?.takeIf { it > 0 && ev }
            val eff = batEff.text.toString().trim().toIntOrNull()
            if (ev && eff != null && eff !in 50..100) { batEff.apply { error = "50–100"; requestFocus() }; return@setOnClickListener }
            val nv = (veh ?: Vehicle(newId(), n, kind)).copy(name = n, kind = kind, fuel = f, hidden = hidden, boughtOn = bought,
                batteryKwh = cap, chargeEffPct = eff.takeIf { ev },
                buyKop = price.kop, buyUsdCents = price.usdCents, buyKm = kmValue().takeIf { it > 0 }).let { x ->
                    if (estimate == null || (estimate.kop == x.estKop && estimate.usdCents == x.estUsdCents)) x
                    else x.copy(estKop = estimate.kop, estUsdCents = estimate.usdCents, estOn = if (estimate.kop == null && estimate.usdCents == null) null else KolesaStore.today().toString()) }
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
        val (uah, usd) = BuildsForms.twin(a, ui, box, "Ціна — ₴ або $", veh.soldKop, veh.soldUsdCents, usd = ua.wristhub.core.kolesa.KDual.on(store.load()))
        caption(ui, box, "Пробіг, км")
        val start = veh.soldKm ?: Mileage.at(store.load(), veh.id, KolesaStore.today().toString(), KolesaStore.today().toString()) ?: 0L
        val (kmView, kmValue) = ui.odometerWheels(a, start, null, "км") { v -> if (v == 0L) "не вказано" else KFmt.km(v) }
        box.addView(kmView)
        val b = dlg(a).setTitle("Продаж · ${veh.name}").setView(box).setPositiveButton("Продано", null).setNegativeButton("Скасувати", null)
        if (veh.sold) b.setNeutralButton("Не продано") { _, _ -> Shortcuts.enable(a, listOf("kolesa-add-${veh.id}")); store.update { it.copy(vehicles = it.vehicles.map { x -> if (x.id == veh.id) x.copy(soldOn = null, soldKop = null, soldUsdCents = null, soldKm = null) else x }) }; done() }
        val d = b.showStyled().keyboard(uah)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val p = MoneyInput.oneCurrency(uah.text.toString(), usd.text.toString())
            if (p == null) { usd.apply { error = "або гривні, або долари"; requestFocus() }; return@setOnClickListener }
            store.update { KOps.sell(it, veh.id, date!!, p.kop, p.usdCents, kmValue().takeIf { it > 0 }) }
            Shortcuts.disable(a, listOf("kolesa-add-${veh.id}"), "Транспорт продано")
            d.dismiss(); done()
        }
    }
}
