package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import java.time.LocalDate
import java.util.UUID
import ua.wristhub.core.koshel.AppRecord
import ua.wristhub.core.koshel.BankOp
import ua.wristhub.core.koshel.KCats
import ua.wristhub.core.koshel.KClassify
import ua.wristhub.core.koshel.Link
import ua.wristhub.core.koshel.Manual
import ua.wristhub.core.koshel.OpMark
import ua.wristhub.core.koshel.Plan
import ua.wristhub.core.koshel.PlanKind
import ua.wristhub.core.money.MoneyInput

/** «Кошелі» dialogs: a category picker, an operation's corrections, a manual record, a plan, choosing a pair. */
object KoshForms {
    private val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    fun id() = UUID.randomUUID().toString().take(8)
    fun dlg(a: Activity) = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun box(a: Activity, ui: Ui) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
    private fun field(a: Activity, v: LinearLayout, hint: String, value: String?, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        EditText(a).apply { this.hint = hint; inputType = type; value?.let { setText(it) } }.also { v.addView(it) }

    fun catName(id: String) = KCats.byId(id)?.let { c -> KCats.groupName(c.group).let { g -> if (g == c.name) g else "$g · ${c.name}" } } ?: id

    private val DERIVED = setOf("transfer.transit", "transfer.payout", "cash.pocket", "income.source")

    /** Group first, then its category. */
    fun pickCategory(a: Activity, onPick: (String) -> Unit) {
        val groups = KCats.GROUPS
        dlg(a).setTitle("Група").setItems(groups.map { it.second }.toTypedArray()) { _, gi ->
            // Derived ones come from a mark or a pairing (transit, pocket, a source's payout), never picked as a category.
            val cats = KCats.ALL.filter { it.group == groups[gi].first && it.id !in DERIVED }
            if (cats.size == 1) onPick(cats[0].id)
            else dlg(a).setTitle(groups[gi].second).setItems(cats.map { it.name }.toTypedArray()) { _, ci -> onPick(cats[ci].id) }.showStyled()
        }.showStyled()
    }

    /** One bank operation: its category (also for all of its counterparty), transfer, capital, ignore, its pair. */
    fun op(a: Activity, ui: Ui, store: KoshelStore, op: BankOp, linked: AppRecord?, done: () -> Unit) {
        val k = store.load()
        val mark = k.marks.firstOrNull { it.opId == op.id } ?: OpMark(op.id)
        // What the rules say without this person's mark — the box starts from the result, a change is stored as a mark.
        val auto = k.copy(marks = k.marks.filter { it.opId != op.id }).let { k0 ->
            op.id in ua.wristhub.core.koshel.KTransfers.ids(k0) || KClassify.category(k0, op, linked).startsWith("transfer.own") }
        var cat = KClassify.category(k, op, linked)
        val box = box(a, ui)
        box.addView(ui.label((op.counter?.takeIf { it.isNotBlank() } ?: op.description), 16f))
        box.addView(ui.label("${Fmt.dmy(op.date)} · ${Fmt.uah(Math.abs(op.kop))}" + (if (op.kop > 0) " · надходження" else "") +
            (op.origAmount?.let { " · ${MoneyInput.plain(Math.abs(it))} ${op.origCurrency}" } ?: "") + (if (op.hold) " · утримання" else ""), 13f, ui.muted))
        linked?.let { box.addView(ui.label("Пара: ${it.title}", 13f, ui.ok).apply { setPadding(0, ui.dp(4), 0, 0) }) }
        val catB = BuildsForms.wide(ui, box)
        val forAll = CheckBox(a).apply { text = "і всі операції від цього отримувача"; isChecked = true; setTextColor(ui.text) }.also { box.addView(it) }
        val transfer = CheckBox(a).apply { text = "переказ між своїми (не витрата)"; isChecked = mark.transfer ?: auto; setTextColor(ui.text) }.also { box.addView(it) }
        val capital = CheckBox(a).apply { text = "капітальне (окремо від ціни життя)"; isChecked = mark.capital ?: (linked?.capital ?: false); setTextColor(ui.text) }.also { box.addView(it) }
        val ignore = CheckBox(a).apply { text = "не враховувати"; isChecked = mark.ignored; setTextColor(ui.text) }.also { box.addView(it) }
        // An inflow's income source: by the sources' rules, or put by hand (beats the rules); «жодне» — plain income.
        var source = mark.source
        val srcList = k.sources.filter { !it.hidden && it.kind == ua.wristhub.core.koshel.SourceKind.OWN }
        val srcB = BuildsForms.wide(ui, box).apply { visibility = if (op.kop > 0 && srcList.isNotEmpty()) View.VISIBLE else View.GONE }
        fun showSrc() {
            val auto = ua.wristhub.core.koshel.KIncome.sourceOf(k, op, mark.copy(source = null))?.name
            srcB.text = "Джерело доходу: " + when (source) { null -> (auto?.let { "$it (за правилом)" } ?: "без джерела"); "" -> "жодне"; else -> srcList.firstOrNull { it.id == source }?.name ?: "—" } + " ▾"
        }
        srcB.setOnClickListener {
            val items = listOf<Pair<String?, String>>(null to "за правилами", "" to "жодне — звичайний дохід") + srcList.map { it.id to it.name }
            dlg(a).setTitle("Джерело доходу").setItems(items.map { it.second }.toTypedArray()) { _, i -> source = items[i].first; showSrc() }.showStyled()
        }
        showSrc()
        // Transit: money that only passed through — the inflow is marked, the outflows that paid it on point to it.
        val transit = CheckBox(a).apply { text = "транзит — пройшли через мене (не дохід)"; isChecked = mark.transit; setTextColor(ui.text); visibility = if (op.kop > 0) View.VISIBLE else View.GONE }.also { box.addView(it) }
        var transitFor = mark.transitFor
        val day = java.time.LocalDate.parse(op.date)
        val transitIns = if (op.kop < 0) k.marks.filter { it.transit }.mapNotNull { m -> k.ops.firstOrNull { it.id == m.opId } }
            .filter { Math.abs(java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(it.date), day)) <= 60 } else emptyList()
        val transitB = BuildsForms.wide(ui, box).apply { visibility = if (op.kop < 0 && (transitIns.isNotEmpty() || transitFor != null)) View.VISIBLE else View.GONE }
        // A link to an inflow no longer marked transit (or gone) counts as none and is dropped on save.
        if (transitFor != null && k.marks.none { it.opId == transitFor && it.transit }) transitFor = null
        fun showTransit() { transitB.text = "Оплачено з транзиту: " + (k.ops.firstOrNull { it.id == transitFor }?.let { "${Fmt.dmy(it.date)} · ${Fmt.uah(it.kop)} · ${(it.counter ?: it.description).take(24)}" } ?: "ні") + " ▾" }
        transitB.setOnClickListener {
            val items = listOf<Pair<String?, String>>(null to "ні — звичайна витрата") + transitIns.map { it.id to "${Fmt.dmy(it.date)} · +${Fmt.uah(it.kop)} · ${(it.counter ?: it.description).take(30)}" }
            dlg(a).setTitle("З якого транзиту").setItems(items.map { it.second }.toTypedArray()) { _, i -> transitFor = items[i].first; showTransit() }.showStyled()
        }
        showTransit()
        // A fund (cash taken out, money sent to someone): parts of it put on what they were really for.
        var parts = k.splits.firstOrNull { it.opId == op.id }?.parts ?: emptyList()
        val splitB = BuildsForms.wide(ui, box)
        fun showSplit() {
            val used = parts.sumOf { it.kop }
            splitB.text = if (parts.isEmpty()) "Розподілити на категорії…" else "Розподілено ${Fmt.uah(used)} з ${Fmt.uah(-op.kop)} · ${parts.size} част."
        }
        splitB.visibility = if (op.kop < 0) View.VISIBLE else View.GONE
        // «Готівкова кишеня»: cash withdrawn and kept — not spending, it stays in «Статки» and pays for cash records later.
        var pocket = mark.pocket
        val pocketB = BuildsForms.wide(ui, box)
        val usdOp = op.origCurrency == 840
        fun pockets(kk: ua.wristhub.core.koshel.Koshel) = kk.assets.filter { !it.hidden && it.kind == ua.wristhub.core.koshel.AssetKind.CASH }
        var newPocket: ua.wristhub.core.koshel.Asset? = null
        fun showPocket() { pocketB.text = "Готівкова кишеня: " + ((pockets(k) + listOfNotNull(newPocket)).firstOrNull { it.id == pocket }?.name ?: "ні (витрата)") + " ▾" }
        pocketB.visibility = if (op.kop < 0 && (cat.startsWith("cash.") || pocket != null)) View.VISIBLE else View.GONE
        pocketB.setOnClickListener {
            val ps = pockets(k) + listOfNotNull(newPocket)
            val items = listOf("ні — витрата одразу (уточнюється записами)") + ps.map { "${it.name} (${if (it.currency == "USD") "$" else "₴"})" } + "+ нова кишеня"
            dlg(a).setTitle("У кишеню").setItems(items.toTypedArray()) { _, i ->
                when {
                    i == 0 -> pocket = null
                    i <= ps.size -> pocket = ps[i - 1].id
                    else -> { val cur = if (usdOp) "USD" else "UAH"
                        newPocket = ua.wristhub.core.koshel.Asset(java.util.UUID.randomUUID().toString().take(8), if (usdOp) "Готівка $" else "Готівка ₴", ua.wristhub.core.koshel.AssetKind.CASH, cur)
                        pocket = newPocket!!.id }
                }
                showPocket()
            }.showStyled()
        }
        showPocket()
        splitB.setOnClickListener { split(a, ui, -op.kop, parts) { p -> parts = p; showSplit() } }
        showSplit()
        fun show() { catB.text = "Категорія: " + catName(cat) }
        catB.setOnClickListener { pickCategory(a) { c -> cat = c; show() } }
        show()
        val b = dlg(a).setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                store.update { kk ->
                    var x = if (cat != KClassify.category(kk, op, linked)) KClassify.learn(kk, op, cat, forAll.isChecked) else kk
                    val m = (x.marks.firstOrNull { it.opId == op.id } ?: OpMark(op.id)).copy(
                        transfer = if (transfer.isChecked != auto) transfer.isChecked else null,
                        // Stored only when it differs from what the pair says.
                        capital = if (capital.isChecked || mark.capital != null || linked?.capital == true) capital.isChecked else null,
                        // Unchanged — an automatic mark stays automatic; changed — it is the owner's word now.
                        capitalRef = mark.capitalRef?.takeIf { capital.isChecked == (mark.capital ?: false) },
                        ignored = ignore.isChecked, pocket = pocket, transit = op.kop > 0 && transit.isChecked, transitFor = if (op.kop < 0) transitFor else null,
                        source = if (op.kop > 0) source else null)
                    newPocket?.takeIf { np -> pocket == np.id && x.assets.none { it.id == np.id } }?.let { np -> x = x.copy(assets = x.assets + np) }
                    x.copy(marks = x.marks.filter { it.opId != op.id } + m,
                        splits = x.splits.filter { it.opId != op.id } + listOfNotNull(ua.wristhub.core.koshel.Split(op.id, parts).takeIf { parts.isNotEmpty() }))
                }
                done()
            }.setNegativeButton("Скасувати", null)
        if (linked != null) b.setNeutralButton("Це не пара") { _, _ ->
            store.update { it.copy(links = it.links.filter { l -> !(l.opId == op.id && l.ref == linked.ref) } + Link(op.id, linked.ref, false)) }; done()
        }
        b.showStyled()
    }

    /** The parts of a fund of [total]: list (tap — remove), «+ частина» — category, sum, note. */
    private fun split(a: Activity, ui: Ui, total: Long, start: List<ua.wristhub.core.koshel.SplitPart>, done: (List<ua.wristhub.core.koshel.SplitPart>) -> Unit) {
        var parts = start
        fun open() {
            val left = total - parts.sumOf { it.kop }
            val items = parts.mapIndexed { i, p -> "$i" to "${catName(p.category)} · ${Fmt.uah(p.kop)}" + (p.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") + " — прибрати" } +
                (if (left > 0) listOf("+" to "+ частина (лишилось ${Fmt.uah(left)})") else emptyList()) + ("ok" to "Готово")
            OForms.pick(a, "Розподіл ${Fmt.uah(total)}", items) { k ->
                when (k) {
                    "ok" -> done(parts)
                    "+" -> pickCategory(a) { cat ->
                        val box = box(a, ui)
                        val sum = field(a, box, "Сума, ₴ (до ${Fmt.uah(left)})", null, money)
                        val note = field(a, box, "На що (гурток, обід…)", null)
                        val d = dlg(a).setTitle(catName(cat)).setView(box).setPositiveButton("Додати", null).setNegativeButton("Скасувати") { _, _ -> open() }.showStyled().keyboard(sum)
                        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val v = MoneyInput.money(sum.text.toString())?.takeIf { it <= left } ?: run { sum.error = "до ${Fmt.uah(left)}"; return@setOnClickListener }
                            parts = parts + ua.wristhub.core.koshel.SplitPart(cat, v, note.text.toString().trim()); d.dismiss(); open()
                        }
                    }
                    else -> { parts = parts.filterIndexed { i, _ -> "$i" != k }; open() }
                }
            }
        }
        open()
    }

    /** A record of an app that looks like several operations: which one it is. */
    fun pickPair(a: Activity, ui: Ui, store: KoshelStore, rec: AppRecord, ops: List<BankOp>, done: () -> Unit) {
        val items = ops.map { "${Fmt.dmy(it.date)} · ${Fmt.uah(-it.kop)} · ${it.counter?.takeIf { c -> c.isNotBlank() } ?: it.description}" } + "жодна з цих"
        dlg(a).setTitle(rec.title).setItems(items.toTypedArray()) { _, i ->
            store.update { k ->
                if (i < ops.size) k.copy(links = k.links.filter { it.ref != rec.ref } + Link(ops[i].id, rec.ref, true))
                else k.copy(links = k.links + ops.map { Link(it.id, rec.ref, false) })
            }
            done()
        }.showStyled()
    }

    /** Cash or another card: sum, category, date (today), note; spending by default, «надходження» for income. */
    fun manual(a: Activity, ui: Ui, store: KoshelStore, m: Manual?, done: () -> Unit) {
        val box = box(a, ui)
        val sum = field(a, box, "Сума, ₴", m?.kop?.let { MoneyInput.plain(Math.abs(it)) }, money).apply { textSize = 22f }
        var income = (m?.kop ?: -1) > 0
        var cat = m?.category ?: "food.groceries"
        var date = m?.date ?: KoshelStore.today().toString()
        val kindB = BuildsForms.wide(ui, box); val catB = BuildsForms.wide(ui, box); val dateB = BuildsForms.wide(ui, box)
        // Income comes from a source: cash (into a pocket), in kind (valued), or one of the owner's.
        val k0 = ua.wristhub.core.koshel.KIncome.ensureBuiltins(store.load())
        val sources = k0.sources.filter { !it.hidden }
        var sourceId = m?.sourceId
        var pocket = m?.pocket
        val srcB = BuildsForms.wide(ui, box); val pocketB = BuildsForms.wide(ui, box)
        val capital = CheckBox(a).apply { text = "капітальне"; isChecked = m?.capital == true; setTextColor(ui.text) }.also { box.addView(it) }
        val note = field(a, box, "Примітка", m?.note)
        fun show() {
            kindB.text = if (income) "Надходження (дохід)" else "Витрата"
            catB.text = "Категорія: " + catName(cat); dateB.text = "Дата: " + Fmt.dmy(date)
            srcB.visibility = if (income) View.VISIBLE else View.GONE
            srcB.text = "Джерело: " + (sources.firstOrNull { it.id == sourceId }?.name ?: "—") + " ▾"
            val cash = sources.firstOrNull { it.id == sourceId }?.kind == ua.wristhub.core.koshel.SourceKind.CASH
            pocketB.visibility = if (income && cash) View.VISIBLE else View.GONE
            pocketB.text = "У кишеню: " + (k0.assets.firstOrNull { it.id == pocket }?.name ?: "—") + " ▾"
        }
        srcB.setOnClickListener { dlg(a).setTitle("Джерело доходу").setItems((listOf("—") + sources.map { it.name }).toTypedArray()) { _, i -> sourceId = if (i == 0) null else sources[i - 1].id; show() }.showStyled() }
        pocketB.setOnClickListener {
            // Hryvnia pockets: a hand income is typed in hryvnias.
            val ps = k0.assets.filter { !it.hidden && it.kind == ua.wristhub.core.koshel.AssetKind.CASH && it.currency == "UAH" }
            dlg(a).setTitle("Готівкова кишеня").setItems((listOf("—") + ps.map { "${it.name} (${if (it.currency == "USD") "$" else "₴"})" }).toTypedArray()) { _, i -> pocket = if (i == 0) null else ps[i - 1].id; show() }.showStyled()
        }
        kindB.setOnClickListener { income = !income; if (income && !cat.startsWith("income.")) cat = "income.other"; if (!income && cat.startsWith("income.")) cat = "other.other"; show() }
        catB.setOnClickListener { pickCategory(a) { c -> cat = c; show() } }
        dateB.setOnClickListener { val x = LocalDate.parse(date); android.app.DatePickerDialog(a, { _, y, mo, d -> date = LocalDate.of(y, mo + 1, d).toString(); show() }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        show()
        val b = dlg(a).setTitle(if (m == null) "Вручну" else "Запис").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (m != null) b.setNeutralButton("Видалити") { _, _ ->
            val before = store.load(); store.update { it.copy(manual = it.manual.filter { x -> x.id != m.id }) }; done()
            Undo.offerSnapshot(a, ui, "Запис видалено", before, { store.load() }, { store.save(it) }) { done() }
        }
        val d = b.showStyled().let { if (m == null) it.keyboard(sum) else it }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val k = MoneyInput.money(sum.text.toString()) ?: run { sum.error = "сума"; return@setOnClickListener }
            val rec = Manual(m?.id ?: id(), date, if (income) k else -k, cat, note.text.toString().trim(), capital.isChecked,
                sourceId = sourceId.takeIf { income }, pocket = pocket.takeIf { income && sources.firstOrNull { s -> s.id == sourceId }?.kind == ua.wristhub.core.koshel.SourceKind.CASH })
            store.update { ua.wristhub.core.koshel.KIncome.ensureBuiltins(it).let { x -> x.copy(manual = x.manual.filter { y -> y.id != rec.id } + rec) } }
            d.dismiss(); done()
        }
    }

    /**
     * An accrual of an accrual source — planned income like an expense deal: the month, gross, what is withheld at once
     * (tax, donations) and notes of the accrual (hours, rate…). Inflows the source's rules take then realize it.
     */
    fun accrual(a: Activity, ui: Ui, store: KoshelStore, sourceId: String?, done: () -> Unit) {
        val k = store.load()
        // Only sources counted by accruals: a receipts source's income is its inflows, an accrual there would count twice.
        val srcs = k.sources.filter { it.kind == ua.wristhub.core.koshel.SourceKind.OWN && !it.hidden && ua.wristhub.core.koshel.KIncome.mode(k, it) == ua.wristhub.core.koshel.SourceMode.ACCRUALS }
        if (srcs.isEmpty()) { android.widget.Toast.makeText(a, "Немає джерела «за нарахуваннями» — ⚙ → «Доходи» → «+ джерело»", android.widget.Toast.LENGTH_LONG).show(); return }
        var src = srcs.firstOrNull { it.id == sourceId } ?: srcs.first()
        var date = KoshelStore.today().toString()
        val box = box(a, ui)
        val srcB = BuildsForms.wide(ui, box); val dateB = BuildsForms.wide(ui, box)
        val gross = field(a, box, "Брутто", null, money).apply { textSize = 22f }
        val tax = field(a, box, "Утримано податків (необов'язково)", null, money)
        val army = field(a, box, "Донати армії з нарахування (необов'язково)", null, money)
        val hours = field(a, box, "Години (необов'язково)", null, money)
        val rate = field(a, box, "Ставка за годину (необов'язково)", null, money)
        val note = field(a, box, "Примітка", null)
        fun show() { srcB.text = "Джерело: ${src.name} (${src.currency}) ▾"; dateB.text = "Дата нарахування: " + Fmt.dmy(date) }
        srcB.setOnClickListener { dlg(a).setTitle("Джерело").setItems(srcs.map { it.name }.toTypedArray()) { _, i -> src = srcs[i]; show() }.showStyled() }
        dateB.setOnClickListener { val x = LocalDate.parse(date); android.app.DatePickerDialog(a, { _, y, mo, d -> date = LocalDate.of(y, mo + 1, d).toString(); show() }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        show()
        val d = dlg(a).setTitle("Нарахування").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null).showStyled().keyboard(gross)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val g = MoneyInput.money(gross.text.toString()) ?: run { gross.error = "брутто"; return@setOnClickListener }
            val lines = listOfNotNull(MoneyInput.money(tax.text.toString())?.takeIf { it > 0 }?.let { ua.wristhub.core.koshel.StatementLine(ua.wristhub.core.koshel.LineKind.TAX, "податки", it) },
                MoneyInput.money(army.text.toString())?.takeIf { it > 0 }?.let { ua.wristhub.core.koshel.StatementLine(ua.wristhub.core.koshel.LineKind.ARMY, "донати", it) })
            val details = listOfNotNull(hours.text.toString().replace(',', '.').toDoubleOrNull()?.let { ua.wristhub.core.koshel.Detail("hours", "Години", it, "год") },
                rate.text.toString().replace(',', '.').toDoubleOrNull()?.let { ua.wristhub.core.koshel.Detail("rate", "Ставка", it, src.currency) })
            val st = ua.wristhub.core.koshel.Statement(id(), src.id, date, date.take(7), src.currency, g, lines, details, note.text.toString().trim())
            store.update { it.copy(statements = (it.statements + st).sortedBy { s -> s.date }) }
            d.dismiss(); done()
        }
    }

    /** A regular or planned payment. */
    fun plan(a: Activity, ui: Ui, store: KoshelStore, p: Plan?, prefill: Pair<String, Long>? = null, done: () -> Unit) {
        val box = box(a, ui)
        // New plan: what repeats in the bank but has no plan yet — pick one and the name, sum and match fill in.
        val sug = if (p == null) ua.wristhub.core.koshel.KPlans.suggestions(store.load(), KoshelStore.today().toString()) else emptyList()
        val sugB = if (sug.isNotEmpty()) BuildsForms.wide(ui, box).apply { text = "Схоже на регулярні (${sug.size}) ▾" } else null
        val title = field(a, box, "Назва (інтернет, страховка, відпустка…)", p?.title ?: prefill?.first)
        val sum = field(a, box, "Сума ≈, ₴", (p?.kop?.let { Math.abs(it) } ?: prefill?.second)?.let { MoneyInput.plain(it) }, money)
        var kind = p?.kind ?: PlanKind.MONTHLY
        var cat = p?.category ?: "comm.subs"
        var date = p?.date ?: KoshelStore.today().plusMonths(1).toString()
        val kindB = BuildsForms.wide(ui, box); val catB = BuildsForms.wide(ui, box)
        val day = field(a, box, "Число місяця", (p?.day ?: LocalDate.parse(date).dayOfMonth).toString(), InputType.TYPE_CLASS_NUMBER)
        val every = field(a, box, "Кожні N місяців", (p?.everyMonths ?: 12).toString(), InputType.TYPE_CLASS_NUMBER)
        val dateB = BuildsForms.wide(ui, box)
        val match = field(a, box, "Слово з опису операції банку — необов'язково", p?.match ?: prefill?.first?.lowercase())
        // «Де живе»: a plan of an object moves into its app and lives there; «Кошелі» only show it back.
        data class Home(val app: ua.wristhub.core.koshel.PlanMove.App?, val id: String?, val name: String)
        // Only apps whose source is on: «Кошелі» show back only those, so a plan never vanishes.
        val on = store.load().settings.sources
        val homes = buildList {
            add(Home(null, null, "Кошелі"))
            if (Lab.on(a, "kolesa") && on["kolesa"] == true) runCatching { KolesaStore(a).load().vehicles.filter { !it.sold && !it.hidden } }.getOrDefault(emptyList())
                .forEach { add(Home(ua.wristhub.core.koshel.PlanMove.App.KOLESA, it.id, "Колеса · ${it.name}")) }
            if (Lab.on(a, "oseli") && on["oseli"] == true) runCatching { OseliStore(a).load().homes.filter { !it.hidden } }.getOrDefault(emptyList())
                .forEach { add(Home(ua.wristhub.core.koshel.PlanMove.App.OSELI, it.id, "Оселі · ${it.name}")) }
            if (Lab.on(a, "remonty") && on["builds"] == true) runCatching { BuildsStore(a, readOnly = true).load().objects.filter { !it.hidden } }.getOrDefault(emptyList())
                .forEach { add(Home(ua.wristhub.core.koshel.PlanMove.App.BUILDS, it.id, "Будови · ${it.name}")) }
        }
        var home = homes.first()
        val homeB = if (homes.size > 1) BuildsForms.wide(ui, box) else null
        fun show() {
            kindB.text = "Як часто: " + when (kind) { PlanKind.MONTHLY -> "щомісяця"; PlanKind.EVERY_N -> "кожні N місяців"; PlanKind.ONCE -> "разово" }
            catB.text = "Категорія: " + catName(cat); dateB.text = (if (kind == PlanKind.ONCE) "Дата: " else "Від: ") + Fmt.dmy(date)
            day.visibility = if (kind == PlanKind.MONTHLY) View.VISIBLE else View.GONE
            every.visibility = if (kind == PlanKind.EVERY_N) View.VISIBLE else View.GONE
            dateB.visibility = if (kind == PlanKind.MONTHLY) View.GONE else View.VISIBLE
            homeB?.text = "Де живе: ${home.name}" + if (home.app != null) " — переїде туди" else ""
            match.visibility = if (home.app == null) View.VISIBLE else View.GONE
        }
        homeB?.setOnClickListener { dlg(a).setTitle("Де живе план").setItems(homes.map { it.name }.toTypedArray()) { _, i -> home = homes[i]; show() }.showStyled() }
        sugB?.setOnClickListener {
            dlg(a).setTitle("Схоже на регулярні").setItems(sug.map { (who, kop) -> "$who ≈ ${Fmt.uah(kop)}" }.toTypedArray()) { _, i ->
                val (who, kop) = sug[i]
                title.setText(who); sum.setText(MoneyInput.plain(kop)); match.setText(who.lowercase()); kind = PlanKind.MONTHLY; show()
                sugB.text = "Схоже на регулярні: $who ▾"
            }.showStyled()
        }
        kindB.setOnClickListener { kind = PlanKind.values()[(kind.ordinal + 1) % 3]; show() }
        catB.setOnClickListener { pickCategory(a) { c -> cat = c; show() } }
        dateB.setOnClickListener { val x = LocalDate.parse(date); android.app.DatePickerDialog(a, { _, y, mo, d -> date = LocalDate.of(y, mo + 1, d).toString(); show() }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        show()
        val b = dlg(a).setTitle(if (p == null) "Новий план" else "План").setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (p != null) b.setNeutralButton("Видалити") { _, _ -> store.update { it.copy(plans = it.plans.filter { x -> x.id != p.id }, planLinks = it.planLinks.filter { x -> x.planId != p.id }) }; done() }
        val d = b.showStyled().let { if (p == null && prefill == null) it.keyboard(title) else it }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = title.text.toString().trim().ifEmpty { title.error = "назва"; return@setOnClickListener }
            val k = MoneyInput.money(sum.text.toString()) ?: run { sum.error = "сума"; return@setOnClickListener }
            val plan = Plan(p?.id ?: id(), n, cat, -k, kind, day.text.toString().toIntOrNull()?.coerceIn(1, 31),
                every.text.toString().toIntOrNull()?.coerceAtLeast(1), date.takeIf { kind != PlanKind.MONTHLY }, p?.until, match.text.toString().trim().ifEmpty { null })
            val target = home.app
            if (target != null) {
                val today = KoshelStore.today().toString()
                val last = ua.wristhub.core.koshel.PlanMove.lastDue(store.load(), plan, today)
                ua.wristhub.core.koshel.PlanMove.refusal(plan, target, last)?.let { why -> android.widget.Toast.makeText(a, why, android.widget.Toast.LENGTH_LONG).show(); return@setOnClickListener }
                val where = home.id!!
                var newType: String? = null
                // Into the app first: if that write fails, the plan stays in «Кошелі» — never lost, never in both.
                val ok = when (target) {
                    ua.wristhub.core.koshel.PlanMove.App.KOLESA -> KolesaStore(a).update { ua.wristhub.core.koshel.PlanMove.toKolesa(it, plan, where, id(), today, last) }
                    ua.wristhub.core.koshel.PlanMove.App.OSELI -> { newType = id(); OseliStore(a).update { ua.wristhub.core.koshel.PlanMove.toOseli(it, plan, where, newType!!, last, store.load().ops.firstOrNull { op -> op.id == last?.paidBy }) } }
                    ua.wristhub.core.koshel.PlanMove.App.BUILDS -> BuildsStore(a).update { ua.wristhub.core.koshel.PlanMove.toBuilds(it, plan, where, id()) }
                }
                if (!ok) { android.widget.Toast.makeText(a, "Не вдалося записати в застосунок — план лишився в «Кошелях»", android.widget.Toast.LENGTH_LONG).show(); return@setOnClickListener }
                store.update { ua.wristhub.core.koshel.PlanMove.drop(it, plan.id).let { x -> newType?.let { t -> ua.wristhub.core.koshel.PlanMove.linkPaid(x, last, t) } ?: x } }
                android.widget.Toast.makeText(a, "Тепер живе в «${home.name.substringBefore(" · ")}»", android.widget.Toast.LENGTH_LONG).show()
                d.dismiss(); done(); return@setOnClickListener
            }
            store.update { it.copy(plans = it.plans.filter { x -> x.id != plan.id } + plan) }
            d.dismiss(); done()
        }
    }
}
