package ua.wristhub

import ua.wristhub.core.builds.usd
import ua.wristhub.core.builds.BuildsScope
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.util.UUID
import ua.wristhub.core.builds.CategoryPick
import ua.wristhub.core.builds.Deal
import ua.wristhub.core.builds.Expense
import ua.wristhub.core.builds.Input
import ua.wristhub.core.builds.Money
import ua.wristhub.core.builds.Planned
import ua.wristhub.core.builds.RateBook
import ua.wristhub.core.builds.Builds

/**
 * «Будови»: expenses (filters by category / object / stage / month, totals) or deals (paid / remaining / planned
 * payments). [EXTRA_ADD] opens the expense form straight away — the «+ витрата» shortcut.
 */
class BuildsExpensesActivity : Activity() {
    /** «Подвійний облік у USD» on: dollars beside hryvnias in lists and forms. */
    private fun dual() = ua.wristhub.core.builds.Dual.on(store.load())

    private lateinit var ui: Ui
    private lateinit var store: BuildsStore
    private lateinit var body: LinearLayout
    private var deals = false
    private var fCat: String? = null; private var fObj: String? = null; private var fStage: String? = null; private var fMonth: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.on(this, "remonty")) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        ui = Ui(this); window.statusBarColor = ui.bg
        store = BuildsStore(this)
        deals = intent.getBooleanExtra(EXTRA_DEALS, false)
        if (intent.action == ACTION_ADD) intent.putExtra(EXTRA_ADD, true) // the «+ витрата» shortcut
        fObj = store.objOf(store.load()) // always the object chosen on the dashboard
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(LinearLayout(this@BuildsExpensesActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label(if (deals) "Домовленості" else "Витрати", 24f, bold = true))
                store.load().objects.firstOrNull { it.id == fObj }?.let { addView(ui.label(it.name, 13f, ui.muted)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill(if (deals) "+ домовленість" else "+ витрата", true, 13f) { if (deals) dealForm(null) else BuildsForms.expense(this@BuildsExpensesActivity, ui, store, null, fObj) { show() } })
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
        if (intent.getBooleanExtra(EXTRA_ADD, false)) BuildsForms.expense(this, ui, store, null, fObj) { show() }
        // From the dashboard's «Найближчі платежі»: straight to that deal.
        intent.getStringExtra(EXTRA_DEAL)?.let { id -> BuildsScope.view(store.load(), fObj).deals.firstOrNull { it.id == id }?.let { dealForm(it) } }
    }

    private fun today() = BuildsStore.today().toString()

    private var dualOn = true
    private fun show() { body.removeAllViews(); val all = store.load(); dualOn = ua.wristhub.core.builds.Dual.on(all); val r = BuildsScope.view(all, fObj); if (deals) showDeals(r) else showExpenses(r) }

    private fun showExpenses(r: Builds) {
        // Filters as pills: tap to choose, long-press to clear.
        body.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@BuildsExpensesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                fun chip(label: String, set: Boolean, choose: () -> Unit, clear: () -> Unit) =
                    addView(ui.pill(label, set, 12f) { choose() }.apply { setOnLongClickListener { clear(); show(); true } }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(4) })
                chip(fCat?.let { id -> r.categories.firstOrNull { it.id == id }?.name } ?: "усі категорії", fCat != null,
                    { pick("Категорія", listOf(null to "усі категорії") + r.categories.filter { !it.hidden }.map { it.id to it.name }) { fCat = it; show() } }, { fCat = null })
                chip(fStage?.let { id -> r.stages.firstOrNull { it.id == id }?.let { BuildsForms.stageName(r, it) } } ?: "усі етапи", fStage != null,
                    { pick("Етап", listOf(null to "усі етапи") + r.stages.filter { fObj == null || it.objId == fObj }.map { it.id to BuildsForms.stageName(r, it) }) { fStage = it; show() } }, { fStage = null })
                val months = r.expenses.map { it.date.substring(0, 7) }.distinct().sortedDescending()
                chip(fMonth?.let { ua.wristhub.core.boxes.Boxes.monthName(it) } ?: "увесь час", fMonth != null,
                    { pick("Місяць", listOf(null to "увесь час") + months.map { it to ua.wristhub.core.boxes.Boxes.monthName(it) }) { fMonth = it; show() } }, { fMonth = null })
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        val stageObj = r.stages.associate { it.id to it.objId }
        val list = r.expenses.filter { e ->
            (fCat == null || e.catId == fCat) && (fStage == null || e.stageId == fStage) && (fMonth == null || e.date.startsWith(fMonth!!)) &&
                (fObj == null || (e.objId ?: stageObj[e.stageId]) == fObj)
        }.sortedByDescending { it.date }
        val book = RateBook(r.rates)
        val usd = list.map { book.usd(it, r.mainRate) }
        body.addView(ui.cardBox().apply {
            addView(LinearLayout(this@BuildsExpensesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                val n = list.size
                val word = if (n % 10 == 1 && n % 100 != 11) "запис" else if (n % 10 in 2..4 && n % 100 !in 12..14) "записи" else "записів"
                addView(ui.label("$n $word", 15f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                addView(LinearLayout(this@BuildsExpensesActivity).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                    addView(ui.label(RFmt.uah(list.sumOf { it.kop }), 18f, ui.accent, bold = true))
                    if (dualOn) addView(ui.label(RFmt.usd(usd.sumOf { it?.cents ?: 0L }, usd.any { it == null || it.approxFrom != null }), 12f, ui.muted).apply { gravity = Gravity.END })
                })
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        body.addView(ui.cardBox().apply {
            if (list.isEmpty()) addView(ui.label("Ще немає витрат — «+ витрата» угорі.", 14f, ui.muted))
            // Expenses over several years (a garage built for years): the year as a header where it changes.
            val years = list.map { it.date.take(4) }.distinct()
            val thisYear = BuildsStore.today().year.toString()
            val headers = years.size > 1 || years.firstOrNull()?.let { it != thisYear } == true
            list.forEachIndexed { i, e ->
                if (headers && (i == 0 || list[i - 1].date.take(4) != e.date.take(4))) {
                    val y = e.date.take(4)
                    val inYear = list.filter { it.date.startsWith(y) }
                    addView(ui.label("$y · ${RFmt.uah(inYear.sumOf { it.kop })} · ${inYear.size} витрат", 14f, ui.muted, bold = true).apply { setPadding(0, ui.dp(if (i == 0) 0 else 14), 0, ui.dp(2)) })
                }
                val cat = r.categories.firstOrNull { it.id == e.catId }?.name ?: e.catId
                val where = listOfNotNull(e.stageId?.let { id -> r.stages.firstOrNull { it.id == id }?.let { BuildsForms.stageName(r, it) } },
                    e.dealId?.let { id -> r.deals.firstOrNull { it.id == id }?.let { "за «${it.title}»" } }, e.note.takeIf { it.isNotBlank() })
                addView(LinearLayout(this@BuildsExpensesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                    setOnClickListener { BuildsForms.expense(this@BuildsExpensesActivity, ui, store, e, fObj) { show() } }
                    addView(LinearLayout(this@BuildsExpensesActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label("${e.date.substring(8, 10)}.${e.date.substring(5, 7)} · $cat", 15f))
                        if (where.isNotEmpty()) addView(ui.label(where.joinToString(" · "), 12f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(this@BuildsExpensesActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(ui.label(RFmt.uah(e.kop), 15f, bold = true).apply { gravity = Gravity.END })
                        if (dualOn) addView(ui.label(usd[i]?.let { RFmt.usd(it.cents, it.approxFrom != null) } ?: "$ —", 12f, ui.muted).apply { gravity = Gravity.END })
                    })
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private var showClosed = false

    private fun showDeals(r: Builds) {
        val today = today()
        // Paid in full — closed: its payments are plain expenses; kept out of sight under «Закриті».
        val (closed, open) = r.deals.partition { Money.isClosed(it, r, today) }
        body.addView(ui.cardBox().apply {
            if (open.isEmpty()) addView(ui.label(if (closed.isEmpty()) "Домовленість — оплата, розтягнута в часі: передоплата й поетапні платежі. Загальна сума, що вже сплачено (витрати «за домовленістю») і коли решта. Сплачена повністю — закривається, її оплати лишаються звичайними витратами."
                else "Відкритих домовленостей немає — усе сплачено.", 14f, ui.muted))
            open.forEach { d -> dealRow(this, d, r, today) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        if (closed.isNotEmpty()) body.addView(ui.cardBox().apply {
            addView(ui.label("Закриті · ${closed.size} " + if (showClosed) "▾" else "▸", 15f, ui.muted).apply { setOnClickListener { showClosed = !showClosed; show() } })
            if (showClosed) closed.forEach { d -> dealRow(this, d, r, today) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private fun dealRow(into: LinearLayout, d: Deal, r: Builds, today: String) = into.apply {
        val todayRate: Double? = ua.wristhub.core.builds.RateBook(r.rates).today(r.mainRate, today)
            run {
                val paid = r.expenses.filter { it.dealId == d.id }.sumOf { it.kop }
                val leftOrNull = Money.dealRemaining(d, r, today)
                val left = leftOrNull ?: 0L
                addView(LinearLayout(this@BuildsExpensesActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                    setOnClickListener { dealForm(d) }
                    addView(LinearLayout(this@BuildsExpensesActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(ui.label(d.title + if (d.party.isNotBlank()) " · ${d.party}" else "", 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                        // Hryvnias only: a dollar deal shows its sum at today's rate.
                        val totalText: String = when {
                            d.totalUsdCents != null && dualOn -> RFmt.usd(d.totalUsdCents!!)
                            d.totalUsdCents != null -> if (todayRate == null) "" else "≈ " + RFmt.uah(ua.wristhub.core.builds.RateBook.kop(d.totalUsdCents!!, todayRate))
                            else -> d.totalKop?.let { RFmt.uah(it) } ?: ""
                        }
                        addView(ui.label(totalText, 15f))
                    })
                    // A deal in dollars is followed in dollars: paid and left in $, hryvnias beside.
                    val usdLine = d.totalUsdCents?.takeIf { dualOn }?.let { tot ->
                        val book = ua.wristhub.core.builds.RateBook(r.rates)
                        val paidUsd = r.expenses.filter { it.dealId == d.id }.sumOf { book.usd(it, r.mainRate)?.cents ?: 0L }
                        "сплачено ${RFmt.usd(paidUsd)} · залишок ${RFmt.usd((tot - paidUsd).coerceAtLeast(0))}" + (leftOrNull?.let { " ≈ ${RFmt.uah(it)}" } ?: "")
                    }
                    addView(ui.label(usdLine ?: ("сплачено ${RFmt.uah(paid)} · залишок " + (leftOrNull?.let { RFmt.uah(it) } ?: "невідомий (немає курсу $)")), 13f, if (leftOrNull == null || left > 0) ui.warn else ui.ok))
                    // Each planned payment opens on its own; one due and still unpaid is orange.
                    val late = Money.overdue(d, r, today).map { it.first }
                    d.planned.forEach { p ->
                        addView(ui.label("  ${BuildsForms.dmy(p.date)} — " + (p.usdCents?.takeIf { dualOn }?.let { RFmt.usd(it) } ?: RFmt.uah(Money.plannedKop(p, r, today))) +
                            (if (p in late) " · прострочено" else ""), 14f, if (p in late) ui.warn else ui.muted).apply {
                            setPadding(0, ui.dp(6), 0, ui.dp(6)); setOnClickListener { paymentForm(d, p) } })
                    }
                    if (!Money.isClosed(d, r, today)) addView(ui.pill("+ платіж", false, 13f) { paymentForm(d, null) },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) })
                    Money.dealWarning(d, r, today)?.let { addView(ui.label("⚠ $it", 12f, ui.warn)) }
                })
            }
    }

    private fun pick(title: String, items: List<Pair<String?, String>>, onPick: (String?) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
            .setItems(items.map { it.second }.toTypedArray()) { _, i -> onPick(items[i].first) }.showStyled()
    }

    private fun dealForm(d: Deal?) {
        val r = BuildsScope.view(store.load(), fObj)
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        fun field(hint: String, text: String = "", type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply { this.hint = hint; setText(text); inputType = type }.also { v.addView(it) }
        val title = field("Що (напр. Двері)", d?.title ?: "")
        val party = field("З ким (необов'язково)", d?.party ?: "")
        // The filled field says the currency: no switch to remember.
        val (uah, usd) = BuildsForms.twin(this, ui, v, "Загальна сума — у гривнях або в доларах", d?.totalKop, d?.totalUsdCents, usd = dual())
        var cat = d?.catId ?: r.categories.first { !it.hidden }.id
        var stage = d?.stageId; var obj = d?.objId ?: fObj
        var catPicked = d != null
        val stageB = BuildsForms.wide(ui, v); val catB = BuildsForms.wide(ui, v)
        fun refresh() {
            stageB.text = "Етап: " + (stage?.let { id -> r.stages.firstOrNull { it.id == id }?.let { BuildsForms.stageName(r, it) } } ?: "без етапу")
            catB.text = "Категорія: " + (r.categories.firstOrNull { it.id == cat }?.name ?: "—")
        }
        stageB.setOnClickListener { pick("Етап", listOf(null to "без етапу") + r.stages.map { it.id to BuildsForms.stageName(r, it) }) {
            stage = it; obj = r.stages.firstOrNull { s -> s.id == it }?.objId ?: obj
            if (!catPicked) CategoryPick.suggest(r, it)?.let { c -> cat = c }
            refresh() } }
        catB.setOnClickListener { pick("Категорія", CategoryPick.order(r, stage).map { it.id to it.name }) { cat = it!!; catPicked = true; refresh() } }
        refresh()
        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (d == null) "Нова домовленість" else "Домовленість")
            .setView(android.widget.ScrollView(this).apply { addView(v) })
            .setPositiveButton("Зберегти", null)
            .setNegativeButton("Скасувати", null)
        if (d != null) b.setNeutralButton("Видалити") { _, _ ->
            val before = store.load()
            store.update { it.copy(deals = it.deals.filter { x -> x.id != d.id }, expenses = it.expenses.map { e -> if (e.dealId == d.id) e.copy(dealId = null) else e }) }
            show()
            Undo.offerSnapshot(this, ui, "Домовленість видалено", before, { store.load() }, { store.save(it) }) { show() }
        }
        val dlg = b.showStyled()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = title.text.toString().trim()
            if (t.isBlank()) { title.error = "назви домовленість"; title.requestFocus(); return@setOnClickListener }
            val sum = Input.oneCurrency(uah.text.toString(), usd.text.toString())
                ?: run { usd.error = "сума в одній валюті — ₴ або $"; usd.requestFocus(); return@setOnClickListener }
            val nd = Deal(d?.id ?: newId(), t, party.text.toString().trim(), obj, stage, cat,
                totalKop = sum.kop, totalUsdCents = sum.usdCents, planned = d?.planned ?: emptyList())
            store.update { it.copy(deals = it.deals.filter { x -> x.id != nd.id } + nd) }
            dlg.dismiss(); show()
        }
    }

    /** One planned payment of [d]: a date and a sum in ₴ or $; [p] null adds a new one. */
    private fun paymentForm(d: Deal, p: Planned?) {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        var date = p?.date ?: today()
        val dateB = BuildsForms.wide(ui, v)
        fun refresh() { dateB.text = "Дата: " + BuildsForms.dmy(date) }
        dateB.setOnClickListener {
            val x = LocalDate.parse(date)
            DatePickerDialog(this, { _, y, m, dd -> date = LocalDate.of(y, m + 1, dd).toString(); refresh() }, x.year, x.monthValue - 1, x.dayOfMonth).show()
        }
        refresh()
        // A dollar deal suggests dollars: the hint says where the sum usually goes.
        val (uah, usd) = BuildsForms.twin(this, ui, v, "Сума — у гривнях або в доларах", p?.kop, p?.usdCents, focusUsd = p == null && d.totalUsdCents != null, usd = dual())
        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle((if (p == null) "Новий платіж · " else "Платіж · ") + d.title)
            .setView(v)
            .setPositiveButton("Зберегти", null)
            .setNegativeButton("Скасувати", null)
        if (p != null) b.setNeutralButton("Видалити") { _, _ ->
            val before = store.load(); savePayment(d, p, null)
            Undo.offerSnapshot(this, ui, "Платіж видалено", before, { store.load() }, { store.save(it) }) { show() }
        }
        val dlg = b.showStyled().let { if (p == null) it.keyboard(if (d.totalUsdCents != null && dual()) usd else uah) else it }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val sum = Input.oneCurrency(uah.text.toString(), usd.text.toString())
                ?: run { usd.error = "сума в одній валюті — ₴ або $"; usd.requestFocus(); return@setOnClickListener }
            if (sum.kop == null && sum.usdCents == null) { uah.error = "впиши суму"; uah.requestFocus(); return@setOnClickListener }
            savePayment(d, p, Planned(date, kop = sum.kop, usdCents = sum.usdCents))
            dlg.dismiss()
        }
    }

    private fun savePayment(d: Deal, old: Planned?, new: Planned?) {
        store.update { it.copy(deals = it.deals.map { x -> if (x.id == d.id) Money.withPayment(x, old, new) else x }) }
        show()
    }

    companion object {
        const val EXTRA_DEALS = "deals"; const val EXTRA_ADD = "add"; const val EXTRA_OBJ = "obj"; const val EXTRA_DEAL = "deal"
        const val ACTION_ADD = "ua.wristhub.REMONTY_ADD"

        /** «+ витрата» in the launcher's long-press menu of WristHub (and pinnable from settings). */
        fun addShortcut(ctx: Context): android.content.pm.ShortcutInfo = android.content.pm.ShortcutInfo.Builder(ctx, "remonty-add")
            .setShortLabel("+ витрата").setLongLabel("Будови: + витрата")
            .setIcon(android.graphics.drawable.Icon.createWithResource(ctx, R.mipmap.ic_remonty))
            .setIntent(Intent(ctx, BuildsExpensesActivity::class.java).setAction(ACTION_ADD).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
            .build()
        fun newId() = UUID.randomUUID().toString().substring(0, 8)
        fun open(ctx: Context, deals: Boolean = false, obj: String? = null, add: Boolean = false, deal: String? = null) = ctx.startActivity(
            Intent(ctx, BuildsExpensesActivity::class.java).putExtra(EXTRA_DEALS, deals).putExtra(EXTRA_OBJ, obj).putExtra(EXTRA_ADD, add).putExtra(EXTRA_DEAL, deal))
    }
}

/** The expense form and small parsing helpers, shared by the «Будови» screens. */
object BuildsForms {
    /** "2027-03-01" → «01.03.2027»; null → «без дати». */
    fun dmy(d: String?): String = Fmt.dmy(d)

    /** A full-width picker button: every one in a form the same size. */
    fun wide(ui: Ui, into: LinearLayout) = ui.pill("", false, 13f) {}.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
        .also { into.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) }) }

    /** ₴ and $ fields side by side, equal width, each with its sign always in sight; [caption] above. */
    /** [usd] false («Подвійний облік у USD» off): the ₴ field alone; a dollar sum already there stays in the hidden one and is saved back. */
    fun twin(a: Activity, ui: Ui, into: LinearLayout, caption: String, kop: Long?, usdCents: Long?, focusUsd: Boolean = false, usd: Boolean = true): Pair<EditText, EditText> {
        val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        into.addView(ui.label(if (usd) caption else caption.substringBefore(" — ") + ", ₴", 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
        fun f(v: Long?) = EditText(a).apply { hint = "0"; inputType = money; textSize = 20f; v?.let { setText(Input.plain(it)) } }
        val u = f(kop); val d = f(usdCents)
        into.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(u, LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label("₴", 20f, ui.muted).apply { setPadding(ui.dp(6), 0, ui.dp(16), 0) })
            if (usd) { addView(d, LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label("$", 20f, ui.muted).apply { setPadding(ui.dp(6), 0, 0, 0) }) }
        })
        (if (focusUsd && usd) d else u).requestFocus()
        return u to d
    }

    fun stageName(r: Builds, s: ua.wristhub.core.builds.Stage): String {
        val o = r.objects.firstOrNull { it.id == s.objId }
        val rooms = o?.rooms?.filter { it.id in s.roomIds }?.joinToString(", ") { it.name }.orEmpty()
        return s.workType + (if (rooms.isNotEmpty()) ": $rooms" else "") + if (r.objects.size > 1 && o != null) " · ${o.name}" else ""
    }

    fun expense(a: Activity, ui: Ui, store: BuildsStore, e: Expense?, objHint: String?, done: () -> Unit) {
        // One object at a time: its stages, rooms and deals only; the object itself is not chosen here.
        val all = store.load()
        val scope = e?.let { x -> x.objId ?: all.stages.firstOrNull { it.id == x.stageId }?.objId } ?: objHint
        val r = BuildsScope.view(all, scope)
        val v = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        // ₴ and $ side by side: either one, or both when paid in dollars at a known course.
        val (uah, usd) = twin(a, ui, v, "Сума — ₴ або $ (обидві, якщо платив доларами)", e?.kop, e?.usdCents, usd = ua.wristhub.core.builds.Dual.on(all))
        var date = e?.date ?: BuildsStore.today().toString()
        var cat = e?.catId ?: r.categories.firstOrNull { !it.hidden }?.id ?: "mat"
        var stage = e?.stageId; var obj = e?.objId ?: scope ?: r.objects.firstOrNull()?.id
        var rooms = e?.roomIds ?: emptyList(); var deal = e?.dealId
        val dateB = ui.pill("", false, 13f) {}; val catB = ui.pill("", false, 13f) {}; val objB = ui.pill("", false, 13f) {}
        val stageB = ui.pill("", false, 13f) {}; val roomsB = ui.pill("", false, 13f) {}; val dealB = ui.pill("", false, 13f) {}
        fun pick(title: String, items: List<Pair<String?, String>>, onPick: (String?) -> Unit) =
            AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setItems(items.map { it.second }.toTypedArray()) { _, i -> onPick(items[i].first) }.showStyled()
        fun refresh() {
            dateB.text = "Дата: ${date.substring(8, 10)}.${date.substring(5, 7)}.${date.substring(0, 4)}"
            catB.text = "Категорія: " + (r.categories.firstOrNull { it.id == cat }?.name ?: "—")
            objB.text = "Об'єкт: " + (obj?.let { id -> r.objects.firstOrNull { it.id == id }?.name } ?: "спільне")
            val st = stage?.let { id -> r.stages.firstOrNull { it.id == id } }
            stageB.text = "Етап: " + (st?.let { stageName(r, it) } ?: "без етапу")
            val roomPool = r.objects.firstOrNull { it.id == obj }?.rooms.orEmpty()
            roomsB.visibility = if (roomPool.isEmpty()) View.GONE else View.VISIBLE
            roomsB.text = "Приміщення: " + (if (rooms.isEmpty()) (if (st != null) "усі приміщення етапу" else "—") else roomPool.filter { it.id in rooms }.joinToString(", ") { it.name })
            dealB.text = "Домовленість: " + (deal?.let { id -> r.deals.firstOrNull { it.id == id }?.title } ?: "—")
        }
        dateB.setOnClickListener {
            val d = LocalDate.parse(date)
            DatePickerDialog(a, { _, y, m, dd -> date = LocalDate.of(y, m + 1, dd).toString(); refresh() }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }
        var catPicked = false
        catB.setOnClickListener { pick("Категорія", CategoryPick.order(r, stage).map { it.id to it.name }) { cat = it!!; catPicked = true; refresh() } }
        objB.setOnClickListener { pick("Об'єкт", r.objects.map { it.id to it.name } + (null to "спільне (без об'єкта)")) { obj = it; if (r.stages.firstOrNull { s -> s.id == stage }?.objId != obj) stage = null; rooms = emptyList(); refresh() } }
        stageB.setOnClickListener { pick("Етап", listOf(null to "без етапу") + r.stages.filter { obj == null || it.objId == obj }.map { it.id to stageName(r, it) }) { stage = it
            r.stages.firstOrNull { s -> s.id == it }?.let { s -> obj = s.objId
                // Stage first: its likeliest category («Придбання» → «Документи») — unless one was picked already.
                if (e == null && !catPicked) CategoryPick.suggest(r, s.id)?.let { c -> cat = c } }
            rooms = emptyList(); refresh() } }
        roomsB.setOnClickListener {
            val pool = r.objects.firstOrNull { it.id == obj }?.rooms.orEmpty()
            val checked = pool.map { it.id in rooms }.toBooleanArray()
            AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Приміщення")
                .setMultiChoiceItems(pool.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton("Готово") { _, _ -> rooms = pool.filterIndexed { i, _ -> checked[i] }.map { it.id }; refresh() }.showStyled()
        }
        dealB.setOnClickListener { pick("За домовленістю", listOf(null to "—") + r.deals.map { it.id to it.title }) { deal = it; r.deals.firstOrNull { d -> d.id == it }?.let { d -> cat = d.catId; d.stageId?.let { s -> stage = s } }; refresh() } }
        listOfNotNull(dateB, objB.takeIf { scope == null }, stageB, catB, roomsB, dealB).forEach { it.gravity = Gravity.START or Gravity.CENTER_VERTICAL; v.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) }) }
        val note = EditText(a).apply { hint = "Примітка"; setText(e?.note ?: "") }.also { v.addView(it) }
        val payRow = PayRow(a, ui, v, e?.pay, null)
        refresh()
        val b = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (e == null) "Нова витрата" else "Витрата")
            .setView(android.widget.ScrollView(a).apply { addView(v) })
            .setPositiveButton("Зберегти", null) // handled below: an empty sum keeps the form open
            .setNegativeButton("Скасувати", null)
        if (e != null) b.setNeutralButton("Видалити") { _, _ ->
            val before = store.load()
            store.update { it.copy(expenses = it.expenses.filter { x -> x.id != e.id }) }; done()
            Undo.offerSnapshot(a, ui, "Витрату видалено", before, { store.load() }, { store.save(it) }) { done() }
        }
        val dlg = b.showStyled().let { if (e == null) it.keyboard(uah) else it }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            // Dollars alone are priced at the day's course (the object's main one, else НБУ) and keep their own rate.
            val book = ua.wristhub.core.builds.RateBook(all.rates)
            val main = ua.wristhub.core.builds.BuildsScope.main(all, obj)
            val course = book.on(date, main)?.first ?: book.on(date, ua.wristhub.core.builds.RateSource.NBU)?.first
            val am = Input.amounts(uah.text.toString(), usd.text.toString(), course)
            if (am == null) {
                if (Input.money(usd.text.toString()) != null) usd.apply { error = "немає курсу на цю дату — впиши й суму в гривнях"; requestFocus() }
                else uah.apply { error = "впиши суму в гривнях або в доларах"; requestFocus() }
                return@setOnClickListener
            }
            val ne = Expense(e?.id ?: BuildsExpensesActivity.newId(), date, am.kop, am.usdCents, cat, obj, stage, rooms, note.text.toString().trim(), deal, payRow.value().first)
            store.update { it.copy(expenses = it.expenses.filter { x -> x.id != ne.id } + ne) }
            dlg.dismiss()
            done()
        }
        uah.requestFocus()
    }
}
