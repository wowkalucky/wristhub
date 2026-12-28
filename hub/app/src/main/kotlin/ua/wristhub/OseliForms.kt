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
     * A payment of [t] (a fact): sum, the day money moved, «Чим оплачено», note. A fact taken from «Кошелі» shows its
     * operation and can be let go («Відв'язати»); an old charge (history typed from a bill) is only shown, or deleted.
     */
    fun charge(a: Activity, ui: Ui, store: OseliStore, t: CType, month0: String, ch: Charge?, done: (saved: Boolean) -> Unit) {
        val o = store.load()
        val home = o.homes.first { it.id == t.homeId }
        val box = box(a, ui)
        if (ch != null && !ch.isFact) {
            box.addView(ui.label("${Fmt.uah(ch.kop)} · ${monthName(ch.month)}", 20f, bold = true))
            box.addView(ui.label("Нарахування з рахунку — історія. Відтепер рахуються оплати з «Кошелів».", 13f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
            if (ch.note.isNotBlank()) box.addView(ui.label(ch.note, 13f))
            dlg(a).setTitle("${home.name} · ${t.name}").setView(box).setPositiveButton("Закрити", null)
                .setNeutralButton("Видалити") { _, _ -> val before = store.load(); store.update { OOps.removeCharge(it, ch.id) }; done(true)
                    Undo.offerSnapshot(a, ui, "Видалено", before, { store.load() }, { store.save(it) }) { done(true) } }.showStyled()
            return
        }
        val linked = ch?.opId != null
        val today = OseliStore.today().toString()
        var date = ch?.date ?: if (month0 >= today.take(7)) today else YearMonth.parse(month0).atDay(minOf(o.payDay, YearMonth.parse(month0).lengthOfMonth())).toString()
        val sum = EditText(a).apply { hint = "Сума, ₴"; inputType = money; textSize = 22f; ch?.let { setText(MoneyInput.plain(it.kop)) }; isEnabled = !linked }
        box.addView(sum)
        val dateB = BuildsForms.wide(ui, box)
        fun showDate() { dateB.text = "Коли сплачено: " + Fmt.dmy(date) }
        showDate()
        if (!linked) dateB.setOnClickListener { val x = java.time.LocalDate.parse(date)
            android.app.DatePickerDialog(a, { _, y, m, d -> date = java.time.LocalDate.of(y, m + 1, d).toString(); showDate() }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        val payRow = if (linked) null else PayRow(a, ui, box, ch?.pay, null)
        if (linked) box.addView(ui.label("З «Кошелів» — операція банку; сума й дата звідти.", 13f, ui.ok).apply { setPadding(0, ui.dp(8), 0, 0) })
        val note = field(a, box, "Примітка", ch?.note)
        val b = dlg(a).setTitle("${home.name} · ${t.name}").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (ch != null) b.setNeutralButton(if (linked) "Відв'язати" else "Видалити") { _, _ ->
            val before = store.load(); store.update { OOps.removeCharge(it, ch.id) }
            if (linked) KoshelStore(a).update { k -> k.copy(links = k.links.filter { it.ref != "oseli:${ch.id}" }) }
            done(true)
            if (!linked) Undo.offerSnapshot(a, ui, "Видалено", before, { store.load() }, { store.save(it) }) { done(true) }
        }
        val d = b.showStyled().let { if (ch == null) it.keyboard(sum) else it }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val kop = if (linked) ch!!.kop else MoneyInput.moneyOrZero(sum.text.toString()) ?: run { sum.error = "впиши суму"; return@setOnClickListener }
            val c = (ch ?: Charge(id(), t.id, date.take(7), kop)).copy(month = date.take(7), kop = kop, date = date,
                pay = if (linked) ch!!.pay else payRow!!.value().first, note = note.text.toString().trim())
            if (!store.update { OOps.saveCharge(it, c) }) { android.widget.Toast.makeText(a, "Не збережено: файл даних пошкоджено", android.widget.Toast.LENGTH_LONG).show(); return@setOnClickListener }
            d.dismiss(); done(true)
        }
    }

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
        var buildId = h.buildId
        val builds = try { if (Lab.on(a, "remonty")) BuildsStore(a, readOnly = true).load().objects.map { it.id to it.name } else emptyList() } catch (e: Exception) { emptyList() }
        val resB = BuildsForms.wide(ui, box); val capB = BuildsForms.wide(ui, box)
        val buildB = BuildsForms.wide(ui, box).apply { visibility = if (builds.isEmpty() && buildId == null) View.GONE else View.VISIBLE }
        val sinceB = BuildsForms.wide(ui, box); val untilB = BuildsForms.wide(ui, box)
        val hide = CheckBox(a).apply { text = "приховати (не показувати й не рахувати)"; isChecked = h.hidden; setTextColor(ui.text) }.also { box.addView(it) }
        // The estimate: what it would sell for now — part of «Статки» in «Кошелі» (a rented home has none).
        val est = if (h.kind == Kind.RENTED) null else {
            box.addView(ui.label("Орієнтовна ринкова ціна" + (h.estOn?.let { " · оцінка від ${Fmt.dmy(it)}" } ?: ""), 12.5f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
            BuildsForms.twin(a, ui, box, "₴ або $ — для «Статків»", h.estKop, h.estUsdCents, usd = true)
        }
        fun show() {
            resB.text = "Мешканці: " + (residents.joinToString { "${it.count} з ${monthShort(it.from)}" }.ifEmpty { "1 (не задано)" })
            buildB.text = "Вхідна будова: " + (builds.firstOrNull { it.first == buildId }?.second ?: "—") + " ▾"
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
        // The «Будова» that made this home (the first renovation): all its expenses count as put into the home.
        buildB.setOnClickListener { pick(a, "Вхідна будова", listOf<Pair<String?, String>>(null to "—") + builds) { buildId = it; show() } }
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
                store.update { OOps.saveHome(it, h.copy(name = name.text.toString().trim().ifEmpty { h.name }, residents = residents, capital = capital, since = since, until = until, hidden = hide.isChecked, buildId = buildId,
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
    /** «з Кошелів · картка», «готівка», «історія (нарахування)». */
    fun factLabel(c: Charge): String = when {
        !c.isFact -> "історія · нарахування з рахунку"
        c.opId != null -> "з «Кошелів»"
        c.pay == ua.wristhub.core.money.Pay.CASH -> "готівка"
        c.pay == ua.wristhub.core.money.Pay.CARD -> "картка · без операції в банку"
        else -> "внесено вручну"
    }

    val expectName = mapOf(ua.wristhub.core.oseli.Expect.PLAN to "Запланувати — сума й день", ua.wristhub.core.oseli.Expect.EXTRAPOLATE to "Екстраполювати — з оплат",
        ua.wristhub.core.oseli.Expect.NONE to "Не очікувати")

    /** A type: name, expense or income, how it is expected — «Запланувати» (sum, day, monthly or once a year), «Екстраполювати» (from payments), none. */
    fun type(a: Activity, ui: Ui, store: OseliStore, t: CType, isNew: Boolean, done: () -> Unit) {
        val o = store.load()
        val box = box(a, ui)
        val name = field(a, box, "Назва", t.name)
        var sign = t.sign
        val expect0 = ua.wristhub.core.oseli.OForecast.mode(o, t)
        var expect = expect0
        var yearMonth = t.yearMonth
        val signB = BuildsForms.wide(ui, box); val expectB = BuildsForms.wide(ui, box)
        val rate = field(a, box, "Сума, ₴", t.rateKop?.let { MoneyInput.plain(it) }, money)
        val perPerson = CheckBox(a).apply { text = "на кожного мешканця"; isChecked = t.basis == Basis.PER_PERSON; setTextColor(ui.text) }.also { box.addView(it) }
        val yearB = BuildsForms.wide(ui, box)
        val payDay = field(a, box, "День оплати (порожньо — загальний із ⚙)", t.payDay?.toString(), int)
        val hidden = CheckBox(a).apply { text = "приховати"; isChecked = t.hidden; setTextColor(ui.text) }.also { box.addView(it) }
        fun show() {
            signB.text = if (sign == Sign.INCOME) "Це дохід (з плюсом)" else "Це витрата"
            expectB.text = "Очікування: " + expectName.getValue(expect)
            val plan = expect == ua.wristhub.core.oseli.Expect.PLAN
            rate.visibility = if (plan) View.VISIBLE else View.GONE; perPerson.visibility = rate.visibility
            yearB.text = "Як часто: " + (yearMonth?.let { "раз на рік, ${months[it - 1]}" } ?: "щомісяця")
            yearB.visibility = if (expect == ua.wristhub.core.oseli.Expect.NONE) View.GONE else View.VISIBLE
            payDay.visibility = yearB.visibility
        }
        signB.setOnClickListener { sign = if (sign == Sign.INCOME) Sign.EXPENSE else Sign.INCOME; show() }
        expectB.setOnClickListener { pick(a, "Очікування", ua.wristhub.core.oseli.Expect.values().map { it.name to expectName.getValue(it) }) { expect = ua.wristhub.core.oseli.Expect.valueOf(it!!); show() } }
        yearB.setOnClickListener { pick(a, "Як часто", listOf(null to "щомісяця") + months.mapIndexed { i, n -> (i + 1).toString() to "раз на рік, $n" }) { v -> yearMonth = v?.toInt(); show() } }
        show()
        fun day(e: EditText) = e.text.toString().toIntOrNull()?.coerceIn(1, 31)
        val b = dlg(a).setTitle(if (isNew) "Новий тип" else "Тип").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                val plan = expect == ua.wristhub.core.oseli.Expect.PLAN
                // Stored only when chosen: left alone, the default follows the data (a plan until payments come).
                val next = t.copy(name = name.text.toString().trim().ifEmpty { t.name }, sign = sign, expect = if (expect != expect0) expect else t.expect,
                    basis = if (plan && perPerson.isChecked) Basis.PER_PERSON else Basis.FIXED,
                    rateKop = if (plan) MoneyInput.moneyOrZero(rate.text.toString()) else t.rateKop,
                    yearMonth = if (expect == ua.wristhub.core.oseli.Expect.NONE) null else yearMonth, payDay = day(payDay),
                    irregular = expect == ua.wristhub.core.oseli.Expect.NONE, hidden = hidden.isChecked)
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
