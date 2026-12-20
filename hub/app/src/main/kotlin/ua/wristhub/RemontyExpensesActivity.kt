package ua.wristhub

import ua.wristhub.core.remonty.RemontyScope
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
import ua.wristhub.core.remonty.Deal
import ua.wristhub.core.remonty.Expense
import ua.wristhub.core.remonty.Input
import ua.wristhub.core.remonty.Money
import ua.wristhub.core.remonty.Planned
import ua.wristhub.core.remonty.RateBook
import ua.wristhub.core.remonty.Remonty

/**
 * «Ремонти»: expenses (filters by category / object / stage / month, totals) or deals (paid / remaining / planned
 * payments). [EXTRA_ADD] opens the expense form straight away — the «+ витрата» shortcut.
 */
class RemontyExpensesActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: RemontyStore
    private lateinit var body: LinearLayout
    private var deals = false
    private var fCat: String? = null; private var fObj: String? = null; private var fStage: String? = null; private var fMonth: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.on(this, "remonty")) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        ui = Ui(this); window.statusBarColor = ui.bg
        store = RemontyStore(this)
        deals = intent.getBooleanExtra(EXTRA_DEALS, false)
        if (intent.action == ACTION_ADD) intent.putExtra(EXTRA_ADD, true) // the «+ витрата» shortcut
        fObj = store.objOf(store.load()) // always the object chosen on the dashboard
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(LinearLayout(this@RemontyExpensesActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label(if (deals) "Домовленості" else "Витрати", 24f, bold = true))
                store.load().objects.firstOrNull { it.id == fObj }?.let { addView(ui.label(it.name, 13f, ui.muted)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill(if (deals) "+ домовленість" else "+ витрата", true, 13f) { if (deals) dealForm(null) else RemontyForms.expense(this@RemontyExpensesActivity, ui, store, null, fObj) { show() } })
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
        if (intent.getBooleanExtra(EXTRA_ADD, false)) RemontyForms.expense(this, ui, store, null, fObj) { show() }
    }

    private fun today() = RemontyStore.today().toString()

    private fun show() { body.removeAllViews(); val r = RemontyScope.view(store.load(), fObj); if (deals) showDeals(r) else showExpenses(r) }

    private fun showExpenses(r: Remonty) {
        // Filters as pills: tap to choose, long-press to clear.
        body.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@RemontyExpensesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                fun chip(label: String, set: Boolean, choose: () -> Unit, clear: () -> Unit) =
                    addView(ui.pill(label, set, 12f) { choose() }.apply { setOnLongClickListener { clear(); show(); true } }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(4) })
                chip(fCat?.let { id -> r.categories.firstOrNull { it.id == id }?.name } ?: "усі категорії", fCat != null,
                    { pick("Категорія", listOf(null to "усі категорії") + r.categories.filter { !it.hidden }.map { it.id to it.name }) { fCat = it; show() } }, { fCat = null })
                chip(fStage?.let { id -> r.stages.firstOrNull { it.id == id }?.let { RemontyForms.stageName(r, it) } } ?: "усі етапи", fStage != null,
                    { pick("Етап", listOf(null to "усі етапи") + r.stages.filter { fObj == null || it.objId == fObj }.map { it.id to RemontyForms.stageName(r, it) }) { fStage = it; show() } }, { fStage = null })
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
            addView(LinearLayout(this@RemontyExpensesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                val n = list.size
                val word = if (n % 10 == 1 && n % 100 != 11) "запис" else if (n % 10 in 2..4 && n % 100 !in 12..14) "записи" else "записів"
                addView(ui.label("$n $word", 15f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                addView(LinearLayout(this@RemontyExpensesActivity).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                    addView(ui.label(RFmt.uah(list.sumOf { it.kop }), 18f, ui.accent, bold = true))
                    addView(ui.label(RFmt.usd(usd.sumOf { it?.cents ?: 0L }, usd.any { it == null || it.approxFrom != null }), 12f, ui.muted).apply { gravity = Gravity.END })
                })
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        body.addView(ui.cardBox().apply {
            if (list.isEmpty()) addView(ui.label("Ще немає витрат — «+ витрата» угорі.", 14f, ui.muted))
            list.forEachIndexed { i, e ->
                val cat = r.categories.firstOrNull { it.id == e.catId }?.name ?: e.catId
                val where = listOfNotNull(e.stageId?.let { id -> r.stages.firstOrNull { it.id == id }?.let { RemontyForms.stageName(r, it) } },
                    e.dealId?.let { id -> r.deals.firstOrNull { it.id == id }?.let { "за «${it.title}»" } }, e.note.takeIf { it.isNotBlank() })
                addView(LinearLayout(this@RemontyExpensesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                    setOnClickListener { RemontyForms.expense(this@RemontyExpensesActivity, ui, store, e, fObj) { show() } }
                    addView(LinearLayout(this@RemontyExpensesActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label("${e.date.substring(8, 10)}.${e.date.substring(5, 7)} · $cat", 15f))
                        if (where.isNotEmpty()) addView(ui.label(where.joinToString(" · "), 12f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(this@RemontyExpensesActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(ui.label(RFmt.uah(e.kop), 15f, bold = true).apply { gravity = Gravity.END })
                        addView(ui.label(usd[i]?.let { RFmt.usd(it.cents, it.approxFrom != null) } ?: "$ —", 12f, ui.muted).apply { gravity = Gravity.END })
                    })
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private var showClosed = false

    private fun showDeals(r: Remonty) {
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

    private fun dealRow(into: LinearLayout, d: Deal, r: Remonty, today: String) = into.apply {
            run {
                val paid = r.expenses.filter { it.dealId == d.id }.sumOf { it.kop }
                val leftOrNull = Money.dealRemaining(d, r, today)
                val left = leftOrNull ?: 0L
                addView(LinearLayout(this@RemontyExpensesActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                    setOnClickListener { dealForm(d) }
                    addView(LinearLayout(this@RemontyExpensesActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(ui.label(d.title + if (d.party.isNotBlank()) " · ${d.party}" else "", 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ui.label(d.totalUsdCents?.let { RFmt.usd(it) } ?: d.totalKop?.let { RFmt.uah(it) } ?: "", 15f))
                    })
                    // A deal in dollars is followed in dollars: paid and left in $, hryvnias beside.
                    val usdLine = d.totalUsdCents?.let { tot ->
                        val book = ua.wristhub.core.remonty.RateBook(r.rates)
                        val paidUsd = r.expenses.filter { it.dealId == d.id }.sumOf { book.usd(it, r.mainRate)?.cents ?: 0L }
                        "сплачено ${RFmt.usd(paidUsd)} · залишок ${RFmt.usd((tot - paidUsd).coerceAtLeast(0))}" + (leftOrNull?.let { " ≈ ${RFmt.uah(it)}" } ?: "")
                    }
                    addView(ui.label(usdLine ?: ("сплачено ${RFmt.uah(paid)} · залишок " + (leftOrNull?.let { RFmt.uah(it) } ?: "невідомий (немає курсу $)")), 13f, if (leftOrNull == null || left > 0) ui.warn else ui.ok))
                    d.planned.sortedBy { it.date ?: "9999" }.forEach { p ->
                        addView(ui.label("  ${p.date?.let { "${it.substring(8, 10)}.${it.substring(5, 7)}.${it.substring(0, 4)}" } ?: "без дати"} — " +
                            (p.usdCents?.let { RFmt.usd(it) } ?: RFmt.uah(p.kop ?: 0)), 13f, ui.muted))
                    }
                    Money.dealWarning(d, r, today)?.let { addView(ui.label("⚠ $it", 12f, ui.warn)) }
                })
            }
    }

    private fun pick(title: String, items: List<Pair<String?, String>>, onPick: (String?) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
            .setItems(items.map { it.second }.toTypedArray()) { _, i -> onPick(items[i].first) }.showStyled()
    }

    private fun dealForm(d: Deal?) {
        val r = RemontyScope.view(store.load(), fObj)
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        fun field(hint: String, text: String = "", type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply { this.hint = hint; setText(text); inputType = type }.also { v.addView(it) }
        val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val title = field("Що (напр. Двері)", d?.title ?: "")
        val party = field("З ким (необов'язково)", d?.party ?: "")
        val total = field("Загальна сума", (d?.totalUsdCents ?: d?.totalKop)?.let { Input.plain(it) } ?: "", money)
        var inUsd = d?.totalUsdCents != null
        val cur = ui.pill(if (inUsd) "у доларах" else "у гривнях", false, 13f) {}.also { b -> b.setOnClickListener { inUsd = !inUsd; b.text = if (inUsd) "у доларах" else "у гривнях" } }
        v.addView(cur)
        var cat = d?.catId ?: r.categories.first().id
        var stage = d?.stageId; var obj = d?.objId ?: fObj
        val catB = ui.pill("", false, 13f) {}; val stageB = ui.pill("", false, 13f) {}
        fun refresh() {
            catB.text = "Категорія: " + (r.categories.firstOrNull { it.id == cat }?.name ?: "—")
            stageB.text = "Етап: " + (stage?.let { id -> r.stages.firstOrNull { it.id == id }?.let { RemontyForms.stageName(r, it) } } ?: "без етапу")
        }
        catB.setOnClickListener { pick("Категорія", r.categories.filter { !it.hidden }.map { it.id to it.name }) { cat = it!!; refresh() } }
        stageB.setOnClickListener { pick("Етап", listOf(null to "без етапу") + r.stages.map { it.id to RemontyForms.stageName(r, it) }) { stage = it; obj = r.stages.firstOrNull { s -> s.id == it }?.objId ?: obj; refresh() } }
        refresh(); v.addView(catB); v.addView(stageB)
        v.addView(ui.label("Очікувані платежі: дата і сума, по рядку (напр. «01.03.2027 40000»)", 12f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
        val plan = field("", d?.planned?.joinToString("\n") { p -> (p.date?.let { "${it.substring(8, 10)}.${it.substring(5, 7)}.${it.substring(0, 4)}" } ?: "-") + " " + Input.plain(p.usdCents ?: p.kop ?: 0) } ?: "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply { minLines = 2 }
        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (d == null) "Нова домовленість" else "Домовленість")
            .setView(android.widget.ScrollView(this).apply { addView(v) })
            .setPositiveButton("Зберегти") { _, _ ->
                val t = title.text.toString().trim().ifBlank { return@setPositiveButton }
                val amount = Input.money(total.text.toString())
                val planned = plan.text.toString().lines().mapNotNull { line ->
                    val parts = line.trim().split(Regex("\\s+")).takeIf { it.size >= 2 } ?: return@mapNotNull null
                    val date = Input.date(parts[0]); val sum = Input.money(parts.drop(1).joinToString("")) ?: return@mapNotNull null
                    if (inUsd) Planned(date, usdCents = sum) else Planned(date, kop = sum)
                }
                val nd = Deal(d?.id ?: newId(), t, party.text.toString().trim(), obj, stage, cat,
                    totalKop = if (inUsd) null else amount, totalUsdCents = if (inUsd) amount else null, planned = planned)
                store.update { it.copy(deals = it.deals.filter { x -> x.id != nd.id } + nd) }
                show()
            }
            .setNegativeButton("Скасувати", null)
        if (d != null) b.setNeutralButton("Видалити") { _, _ ->
            store.update { it.copy(deals = it.deals.filter { x -> x.id != d.id }, expenses = it.expenses.map { e -> if (e.dealId == d.id) e.copy(dealId = null) else e }) }
            show()
        }
        b.showStyled()
    }

    companion object {
        const val EXTRA_DEALS = "deals"; const val EXTRA_ADD = "add"; const val EXTRA_OBJ = "obj"
        const val ACTION_ADD = "ua.wristhub.REMONTY_ADD"

        /** «+ витрата» in the launcher's long-press menu of WristHub (and pinnable from settings). */
        fun addShortcut(ctx: Context): android.content.pm.ShortcutInfo = android.content.pm.ShortcutInfo.Builder(ctx, "remonty-add")
            .setShortLabel("+ витрата").setLongLabel("Ремонти: + витрата")
            .setIcon(android.graphics.drawable.Icon.createWithResource(ctx, R.mipmap.ic_remonty))
            .setIntent(Intent(ctx, RemontyExpensesActivity::class.java).setAction(ACTION_ADD).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
            .build()
        fun newId() = UUID.randomUUID().toString().substring(0, 8)
        fun open(ctx: Context, deals: Boolean = false, obj: String? = null, add: Boolean = false) = ctx.startActivity(
            Intent(ctx, RemontyExpensesActivity::class.java).putExtra(EXTRA_DEALS, deals).putExtra(EXTRA_OBJ, obj).putExtra(EXTRA_ADD, add))
    }
}

/** The expense form and small parsing helpers, shared by the «Ремонти» screens. */
object RemontyForms {
    fun stageName(r: Remonty, s: ua.wristhub.core.remonty.Stage): String {
        val o = r.objects.firstOrNull { it.id == s.objId }
        val rooms = o?.rooms?.filter { it.id in s.roomIds }?.joinToString(", ") { it.name }.orEmpty()
        return s.workType + (if (rooms.isNotEmpty()) ": $rooms" else "") + if (r.objects.size > 1 && o != null) " · ${o.name}" else ""
    }

    fun expense(a: Activity, ui: Ui, store: RemontyStore, e: Expense?, objHint: String?, done: () -> Unit) {
        // One object at a time: its stages, rooms and deals only; the object itself is not chosen here.
        val all = store.load()
        val scope = e?.let { x -> x.objId ?: all.stages.firstOrNull { it.id == x.stageId }?.objId } ?: objHint
        val r = RemontyScope.view(all, scope)
        val v = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val money = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val uah = EditText(a).apply { hint = "Сума, ₴ (або лише в доларах нижче)"; inputType = money; textSize = 22f; e?.let { setText(Input.plain(it.kop)) } }.also { v.addView(it) }
        val usd = EditText(a).apply { hint = "Сума, $ — якщо платив чи міняв доларами"; inputType = money; e?.usdCents?.let { setText(Input.plain(it)) } }.also { v.addView(it) }
        var date = e?.date ?: RemontyStore.today().toString()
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
        catB.setOnClickListener { pick("Категорія", r.categories.filter { !it.hidden }.map { it.id to it.name }) { cat = it!!; catPicked = true; refresh() } }
        objB.setOnClickListener { pick("Об'єкт", r.objects.map { it.id to it.name } + (null to "спільне (без об'єкта)")) { obj = it; if (r.stages.firstOrNull { s -> s.id == stage }?.objId != obj) stage = null; rooms = emptyList(); refresh() } }
        stageB.setOnClickListener { pick("Етап", listOf(null to "без етапу") + r.stages.filter { obj == null || it.objId == obj }.map { it.id to stageName(r, it) }) { stage = it
            r.stages.firstOrNull { s -> s.id == it }?.let { s -> obj = s.objId
                // «Придбання»: a purchase is paperwork and payments, not «Освітлення» — unless a category was picked already.
                if (s.capital && e == null && !catPicked && r.categories.any { c -> c.id == "docs" }) cat = "docs" }
            rooms = emptyList(); refresh() } }
        roomsB.setOnClickListener {
            val pool = r.objects.firstOrNull { it.id == obj }?.rooms.orEmpty()
            val checked = pool.map { it.id in rooms }.toBooleanArray()
            AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Приміщення")
                .setMultiChoiceItems(pool.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton("Готово") { _, _ -> rooms = pool.filterIndexed { i, _ -> checked[i] }.map { it.id }; refresh() }.showStyled()
        }
        dealB.setOnClickListener { pick("За домовленістю", listOf(null to "—") + r.deals.map { it.id to it.title }) { deal = it; r.deals.firstOrNull { d -> d.id == it }?.let { d -> cat = d.catId; d.stageId?.let { s -> stage = s } }; refresh() } }
        listOfNotNull(dateB, catB, objB.takeIf { scope == null }, stageB, roomsB, dealB).forEach { v.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) }) }
        val note = EditText(a).apply { hint = "Примітка"; setText(e?.note ?: "") }.also { v.addView(it) }
        refresh()
        val b = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (e == null) "Нова витрата" else "Витрата")
            .setView(android.widget.ScrollView(a).apply { addView(v) })
            .setPositiveButton("Зберегти", null) // handled below: an empty sum keeps the form open
            .setNegativeButton("Скасувати", null)
        if (e != null) b.setNeutralButton("Видалити") { _, _ -> store.update { it.copy(expenses = it.expenses.filter { x -> x.id != e.id }) }; done() }
        val dlg = b.showStyled()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            // Dollars alone are priced at the day's course (the object's main one, else НБУ) and keep their own rate.
            val book = ua.wristhub.core.remonty.RateBook(all.rates)
            val main = ua.wristhub.core.remonty.RemontyScope.main(all, obj)
            val course = book.on(date, main)?.first ?: book.on(date, ua.wristhub.core.remonty.RateSource.NBU)?.first
            val am = Input.amounts(uah.text.toString(), usd.text.toString(), course)
            if (am == null) {
                if (Input.money(usd.text.toString()) != null) usd.error = "немає курсу на цю дату — впиши й суму в гривнях"
                else uah.error = "впиши суму в гривнях або в доларах"
                return@setOnClickListener
            }
            val ne = Expense(e?.id ?: RemontyExpensesActivity.newId(), date, am.kop, am.usdCents, cat, obj, stage, rooms, note.text.toString().trim(), deal)
            store.update { it.copy(expenses = it.expenses.filter { x -> x.id != ne.id } + ne) }
            dlg.dismiss()
            done()
        }
        uah.requestFocus()
    }
}
