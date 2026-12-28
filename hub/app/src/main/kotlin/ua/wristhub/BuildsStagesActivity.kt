package ua.wristhub

import ua.wristhub.core.builds.BuildsScope
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import ua.wristhub.core.builds.Defaults
import ua.wristhub.core.builds.Forecast
import ua.wristhub.core.builds.Input
import ua.wristhub.core.builds.Money
import ua.wristhub.core.builds.Note
import ua.wristhub.core.builds.PlanOps
import ua.wristhub.core.builds.Builds
import ua.wristhub.core.builds.Schedule
import ua.wristhub.core.builds.Span
import ua.wristhub.core.builds.Stage

/** Stages on a calendar (plan bar, fact over it, shifted spans dashed) and the stage form: budget, progress, dependencies, split, merge. */
class BuildsStagesActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: BuildsStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.on(this, "remonty")) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        ui = Ui(this); window.statusBarColor = ui.bg
        store = BuildsStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(LinearLayout(this@BuildsStagesActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label("Етапи", 24f, bold = true))
                store.load().let { r -> r.objects.firstOrNull { it.id == store.objOf(r) } }?.let { addView(ui.label(it.name, 13f, ui.muted)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill("+ етап", true, 13f) { stageForm(null) })
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); show() }

    private fun today() = BuildsStore.today().toString()

    private fun show() {
        body.removeAllViews()
        val r = store.load().let { BuildsScope.view(it, store.objOf(it)) } // this object's stages only
        if (r.stages.isEmpty()) { body.addView(ui.label("Етап — тип робіт у певних приміщеннях, з датами й бюджетом. «+ етап» угорі або майстер плану в налаштуваннях.", 14f, ui.muted).apply { setPadding(0, ui.dp(16), 0, 0) }); return }
        // Only «Придбання» so far: offer the standard set in one tap.
        if (r.stages.none { !it.capital }) r.objects.firstOrNull()?.let { o -> body.addView(ui.cardBox().apply {
            addView(ui.label("Етапів робіт ще немає. Створити стандартний набір — ${Defaults.workTypes().size} етапів (демонтаж, електрика, сантехніка… прибирання) на всі приміщення, без дат? Зайві потім видалиш, схожі — зіллєш.", 14f, ui.muted))
            addView(ui.pill("Створити стандартні етапи", true, 14f) { store.update { PlanOps.standardStages(it, o.id) { BuildsExpensesActivity.newId() } }; show() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) }) }
        val spans = Schedule.dates(r.stages, today())
        val order = r.stages.sortedWith(compareBy({ spans[it.id]?.start ?: "9999" }, { it.workType }))
        body.addView(ui.cardBox().apply {
            addView(ui.label("Календар", 15f, ui.muted))
            val cal = CalendarView(this@BuildsStagesActivity, order.map { CalendarView.Row(BuildsForms.stageName(r, it), it, spans[it.id]) }, today()) { i -> stageForm(order[i]) }
            val labels = LinearLayout(this@BuildsStagesActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(0, cal.headerPx, 0, 0) }
            order.forEach { s ->
                labels.addView(ui.label(BuildsForms.stageName(r, s), 12f, if (s.done) ui.muted else ui.text).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
                    setOnClickListener { stageForm(s) }
                }, LinearLayout.LayoutParams(ui.dp(110), cal.rowPx))
            }
            addView(LinearLayout(this@BuildsStagesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(labels)
                addView(android.widget.HorizontalScrollView(this@BuildsStagesActivity).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(cal, LinearLayout.LayoutParams(cal.widthPx, cal.heightPx))
                    post { scrollTo(if (cal.focusX == cal.todayX) (cal.todayX - width / 3).coerceAtLeast(0) else (cal.focusX - ui.dp(8)).coerceAtLeast(0), 0) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            addView(ui.label("контур — план · заливка — факт · пунктир — зсунуто через залежність · вертикаль — сьогодні", 11.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private fun pick(title: String, items: List<Pair<String?, String>>, onPick: (String?) -> Unit) =
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setItems(items.map { it.second }.toTypedArray()) { _, i -> onPick(items[i].first) }.showStyled()

    private fun date(initial: String?, onPick: (String?) -> Unit) {
        val d = initial?.let(LocalDate::parse) ?: BuildsStore.today()
        DatePickerDialog(this, { _, y, m, dd -> onPick(LocalDate.of(y, m + 1, dd).toString()) }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
            setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Без дати") { _, _ -> onPick(null) }
        }.show()
    }

    private fun fmt(d: String?) = d?.let { "${it.substring(8, 10)}.${it.substring(5, 7)}.${it.substring(0, 4)}" } ?: "—"

    /** Create or edit a stage. Money per category is typed as plain numbers; dependencies refuse a loop. */
    private fun stageForm(s0: Stage?) {
        val r = store.load().let { BuildsScope.view(it, store.objOf(it)) }
        var s = s0 ?: Stage(BuildsExpensesActivity.newId(), r.objects.first().id, Defaults.workTypes().first())
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val typeB = ui.pill("", false, 13f) {}; val objB = ui.pill("", false, 13f) {}; val roomsB = ui.pill("", false, 13f) {}
        val startB = ui.pill("", false, 13f) {}; val endB = ui.pill("", false, 13f) {}
        val fStartB = ui.pill("", false, 13f) {}; val fEndB = ui.pill("", false, 13f) {}; val afterB = ui.pill("", false, 13f) {}
        fun refresh() {
            val o = r.objects.firstOrNull { it.id == s.objId }
            typeB.text = "Роботи: ${s.workType}"
            objB.text = "Об'єкт: ${o?.name ?: "—"}"; objB.visibility = View.GONE // the object is the one chosen on the dashboard
            roomsB.text = "Приміщення: " + (o?.rooms?.filter { it.id in s.roomIds }?.joinToString(", ") { it.name }?.ifBlank { null } ?: "—")
            startB.text = "План: початок ${fmt(s.planStart)}"; endB.text = "План: кінець ${fmt(s.planEnd)}"
            fStartB.text = "Факт: почали ${fmt(s.factStart)}"; fEndB.text = "Факт: завершили ${fmt(s.factEnd)}"
            afterB.text = "Після: " + (s.after.mapNotNull { id -> r.stages.firstOrNull { it.id == id }?.let { BuildsForms.stageName(r, it) } }.joinToString(", ").ifBlank { "ні від чого не залежить" })
        }
        if (s.capital) typeB.isEnabled = false
        typeB.setOnClickListener {
            pick("Тип робіт", Defaults.workTypes().map { it to it } + (null to "свій…")) { t ->
                if (t != null) { s = s.copy(workType = t); refresh() }
                else { val f = EditText(this).apply { hint = "Назва робіт" }
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setView(f).setPositiveButton("Готово") { _, _ -> f.text.toString().trim().takeIf { it.isNotEmpty() }?.let { s = s.copy(workType = it); refresh() } }.showStyled() }
            }
        }
        objB.setOnClickListener { pick("Об'єкт", r.objects.map { it.id to it.name }) { s = s.copy(objId = it!!, roomIds = emptyList()); refresh() } }
        roomsB.setOnClickListener {
            val pool = r.objects.firstOrNull { it.id == s.objId }?.rooms.orEmpty()
            if (pool.isEmpty()) { android.widget.Toast.makeText(this, "Додай приміщення в налаштуваннях", android.widget.Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            val checked = pool.map { it.id in s.roomIds }.toBooleanArray()
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Приміщення")
                .setMultiChoiceItems(pool.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton("Готово") { _, _ -> s = s.copy(roomIds = pool.filterIndexed { i, _ -> checked[i] }.map { it.id }); refresh() }.showStyled()
        }
        startB.setOnClickListener { date(s.planStart) { s = s.copy(planStart = it); refresh() } }
        endB.setOnClickListener { date(s.planEnd ?: s.planStart) { s = s.copy(planEnd = it); refresh() } }
        fStartB.setOnClickListener { date(s.factStart) { s = s.copy(factStart = it); refresh() } }
        fEndB.setOnClickListener { date(s.factEnd) { s = s.copy(factEnd = it, done = it != null); refresh() } }
        afterB.setOnClickListener {
            val others = r.stages.filter { it.id != s.id }
            val checked = others.map { it.id in s.after }.toBooleanArray()
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Починається після")
                .setMultiChoiceItems(others.map { BuildsForms.stageName(r, it) }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton("Готово") { _, _ ->
                    val want = others.filterIndexed { i, _ -> checked[i] }.map { it.id }
                    val probe = r.copy(stages = r.stages.filter { it.id != s.id } + s.copy(after = emptyList()))
                    val loops = want.filter { ua.wristhub.core.builds.Schedule.cycle(probe.stages, s.id, it) }
                    if (loops.isNotEmpty()) android.widget.Toast.makeText(this, "Не можна: вийде коло залежностей (${loops.mapNotNull { id -> r.stages.firstOrNull { it.id == id }?.workType }.joinToString()})", android.widget.Toast.LENGTH_LONG).show()
                    s = s.copy(after = want - loops.toSet()); refresh()
                }.showStyled()
        }
        listOf(typeB, objB, roomsB, startB, endB, fStartB, fEndB, afterB).forEach { v.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) }) }
        refresh()

        val done = ui.switch(s.done) { s = s.copy(done = it) }
        v.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.label("Завершено — залишок бюджету стає «зекономлено»", 13f), LinearLayout.LayoutParams(0, -2, 1f)); addView(done)
        })
        // A start-up stage (the first renovation before moving in): its money is capital in «Кошелі», not the cost of living.
        if (!s.capital) v.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.label("Стартовий — капітальне в «Кошелях» (перший ремонт до заселення)", 13f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.switch(s.startup) { s = s.copy(startup = it) })
        })
        val pct = EditText(this).apply { hint = "Готовність, % (необов'язково)"; inputType = InputType.TYPE_CLASS_NUMBER; s.progressPct?.let { setText("$it") } }.also { v.addView(it) }
        val note = EditText(this).apply { hint = "Нотатка про прогрес — з сьогоднішньою датою" }.also { v.addView(it) }
        s.notes.sortedByDescending { it.date }.take(5).forEach { n -> v.addView(ui.label("${fmt(n.date)} · ${n.text}", 12f, ui.muted)) }

        // Budget by category, with what is paid and committed beside it.
        v.addView(ui.label("Бюджет за категоріями, ₴", 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) })
        val today = today()
        val fields = r.categories.filter { !it.hidden }.map { c ->
            val paid = r.expenses.filter { it.stageId == s.id && it.catId == c.id }.sumOf { it.kop }
            val committed = r.deals.filter { it.stageId == s.id && it.catId == c.id }.sumOf { Money.dealRemainingKop(it, r, today) }
            val f = EditText(this).apply { hint = "—"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; s.budget[c.id]?.let { setText(Input.plain(it)) }; gravity = Gravity.END }
            v.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(this@BuildsStagesActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.label(c.name, 13f))
                    if (paid + committed > 0) addView(ui.label("сплачено ${RFmt.uah(paid)}" + if (committed > 0) " · зобов. ${RFmt.uah(committed)}" else "", 11f, ui.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(f, LinearLayout.LayoutParams(ui.dp(110), -2))
            })
            c.id to f
        }

        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (s0 == null) "Новий етап" else BuildsForms.stageName(r, s))
            .setView(android.widget.ScrollView(this).apply { addView(v) })
            .setPositiveButton("Зберегти") { _, _ ->
                val typed = fields.mapNotNull { (id, f) -> Input.money(f.text.toString())?.let { id to it } }.toMap()
                var out = PlanOps.editBudget(s, typed, r.categories.filter { it.hidden }.map { it.id }.toSet())
                    .copy(progressPct = pct.text.toString().toIntOrNull()?.coerceIn(0, 100))
                note.text.toString().trim().takeIf { it.isNotEmpty() }?.let { out = out.copy(notes = out.notes + Note(today, it)) }
                store.update { it.copy(stages = it.stages.filter { x -> x.id != out.id } + out) }
                show()
            }
            .setNegativeButton("Скасувати", null)
        if (s0 != null && !s0.capital) b.setNeutralButton("Ще…") { _, _ -> more(s0) } // «Придбання» is never split, merged or deleted
        b.showStyled()
    }

    /** Split, merge, delete. */
    private fun more(s: Stage) {
        val r = store.load()
        pick(BuildsForms.stageName(r, s), listOf("split" to "Розділити…", "merge" to "Злити з…", "delete" to "Видалити")) { what ->
            when (what) {
                "merge" -> pick("Злити «${s.workType}» з…", r.stages.filter { it.id != s.id && it.objId == s.objId && !it.capital }.map { it.id to BuildsForms.stageName(r, it) }) { other ->
                    var looped = false
                    store.update { cur -> PlanOps.mergeOrNull(cur, s.id, other!!, today()) ?: cur.also { looped = true } }
                    if (looped) android.widget.Toast.makeText(this, "Не можна злити: між ними є інший етап у залежностях — вийшло б коло", android.widget.Toast.LENGTH_LONG).show()
                    show()
                }
                "split" -> splitForm(s)
                "delete" -> {
                    // At once, with «Повернути»: expenses and deals stay, without the stage.
                    val before = store.load()
                    store.update { it.copy(stages = it.stages.filter { x -> x.id != s.id }.map { x -> x.copy(after = x.after - s.id) },
                        expenses = it.expenses.map { e -> if (e.stageId == s.id) e.copy(stageId = null) else e },
                        deals = it.deals.map { d -> if (d.stageId == s.id) d.copy(stageId = null) else d }) }
                    show()
                    Undo.offerSnapshot(this, ui, "Етап видалено — витрати лишились без етапу", before, { store.load() }, { store.save(it) }) { show() }
                }
            }
        }
    }

    /** New part's rooms, which expenses and deals move, its share of the budget, and what the dependents wait for. */
    private fun splitForm(s: Stage) {
        val r = store.load()
        val o = r.objects.firstOrNull { it.id == s.objId }
        val rooms = o?.rooms?.filter { it.id in s.roomIds }.orEmpty()
        val ex = r.expenses.filter { it.stageId == s.id }; val dl = r.deals.filter { it.stageId == s.id }
        val roomChecks = BooleanArray(rooms.size)
        val moneyLabels = ex.map { "${fmt(it.date)} · ${RFmt.uah(it.kop)}" + if (it.note.isNotBlank()) " · ${it.note}" else "" } + dl.map { "домовленість «${it.title}»" }
        val moneyChecks = BooleanArray(moneyLabels.size)
        fun step3() {
            val newRooms = rooms.filterIndexed { i, _ -> roomChecks[i] }
            val areaShare = newRooms.mapNotNull { it.areaM2 }.sum().let { a -> rooms.mapNotNull { it.areaM2 }.sum().takeIf { it > 0 }?.let { a / it } }
            val f = EditText(this).apply { hint = "Частка бюджету нового етапу, %"; inputType = InputType.TYPE_CLASS_NUMBER; setText("${Math.round((areaShare ?: 0.5) * 100)}") }
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Частка бюджету")
                .setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
                .setPositiveButton("Далі") { _, _ ->
                    val share = (f.text.toString().toIntOrNull() ?: 50).coerceIn(0, 100) / 100.0
                    val dependents = r.stages.filter { s.id in it.after }
                    val choices = mutableMapOf<String, Set<String>>()
                    fun finish() {
                        store.update { cur -> PlanOps.split(cur, s.id, newRooms.map { it.id },
                            ex.filterIndexed { i, _ -> moneyChecks[i] }.map { it.id }.toSet(),
                            dl.filterIndexed { i, _ -> moneyChecks[ex.size + i] }.map { it.id }.toSet(), share, choices, today()).first }
                        show()
                    }
                    fun ask(i: Int) {
                        if (i >= dependents.size) return finish()
                        val d = dependents[i]
                        pick("«${d.workType}» чекає на…", listOf("old" to "першу частину", "new" to "нову частину", "both" to "обидві")) { a ->
                            choices[d.id] = when (a) { "old" -> setOf(s.id); "new" -> setOf(PlanOps.NEW); else -> setOf(s.id, PlanOps.NEW) }
                            ask(i + 1)
                        }
                    }
                    ask(0)
                }.showStyled()
        }
        fun step2() {
            if (moneyLabels.isEmpty()) return step3()
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Що переходить у новий етап")
                .setMultiChoiceItems(moneyLabels.toTypedArray(), moneyChecks) { _, i, on -> moneyChecks[i] = on }
                .setPositiveButton("Далі") { _, _ -> step3() }.showStyled()
        }
        if (rooms.isEmpty()) step2()
        else AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Приміщення нового етапу")
            .setMultiChoiceItems(rooms.map { it.name }.toTypedArray(), roomChecks) { _, i, on -> roomChecks[i] = on }
            .setPositiveButton("Далі") { _, _ -> step2() }.showStyled()
    }

    companion object {
        fun open(ctx: Context) = ctx.startActivity(Intent(ctx, BuildsStagesActivity::class.java))
    }
}

/** Gantt-like strip: one row per stage, a day = [DAY] dp; month marks on top, a line for today. */
class CalendarView(ctx: Context, private val rows: List<Row>, private val today: String, private val onTap: (Int) -> Unit) : View(ctx) {
    data class Row(val name: String, val stage: Stage, val span: Span?)

    private val d = ctx.resources.displayMetrics.density
    val rowPx = (30 * d).toInt()
    val headerPx = (22 * d).toInt()
    private val dayPx = DAY * d
    private val first: LocalDate
    private val days: Long

    init {
        val all = rows.flatMap { listOfNotNull(it.span?.start, it.span?.end, it.stage.planStart, it.stage.planEnd, it.stage.factStart, it.stage.factEnd) } + today
        first = LocalDate.parse(all.min()).withDayOfMonth(1)
        days = ChronoUnit.DAYS.between(first, LocalDate.parse(all.max()).plusMonths(1).withDayOfMonth(1)) + 1
    }

    val widthPx get() = (days * dayPx).toInt()
    val heightPx get() = headerPx + rows.size * rowPx
    val todayX get() = x(today).toInt()
    private val work = rows.flatMap { listOfNotNull(it.span?.start, it.span?.end, it.stage.planStart, it.stage.planEnd, it.stage.factStart, it.stage.factEnd) }
    /** Where to open: today while work is ahead or under way; for work all in the past (a finished renovation) — its start. */
    val focusX get() = if (work.isNotEmpty() && work.max() < today) x(work.min()).toInt() else todayX

    private fun x(date: String) = ChronoUnit.DAYS.between(first, LocalDate.parse(date)) * dayPx

    // A HorizontalScrollView measures its child with an unspecified width: say the size ourselves.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(widthPx, heightPx)

    override fun onDraw(c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val muted = Color.parseColor("#9AA4AF")
        // Months.
        p.textSize = 11 * d; p.color = muted
        var m = first
        while (ChronoUnit.DAYS.between(first, m) < days) {
            val mx = x(m.toString())
            p.color = Color.parseColor("#2A2E35"); c.drawLine(mx, headerPx.toFloat(), mx, height.toFloat(), p)
            p.color = muted; c.drawText(ua.wristhub.core.boxes.Boxes.monthName(m.toString().substring(0, 7)), mx + 4 * d, 15 * d, p)
            m = m.plusMonths(1)
        }
        rows.forEachIndexed { i, row ->
            val top = headerPx + i * rowPx + 6 * d; val bottom = headerPx + (i + 1) * rowPx - 6 * d
            val s = row.stage
            // Plan: outline (dashed when shifted by a dependency).
            val sp = row.span
            if (sp?.start != null && sp.end != null) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = muted
                p.pathEffect = if (sp.shifted) DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f) else null
                c.drawRoundRect(RectF(x(sp.start!!), top, x(sp.end!!) + dayPx, bottom), 4 * d, 4 * d, p)
                p.pathEffect = null
            }
            // Fact: filled from the start to the end (or today while it goes on).
            s.factStart?.let { fs ->
                val fe = s.factEnd ?: today
                p.style = Paint.Style.FILL; p.color = if (s.done || s.factEnd != null) Color.parseColor("#4CC38A") else Color.parseColor("#FF7A1A")
                p.alpha = 200
                c.drawRoundRect(RectF(x(fs), top + 4 * d, maxOf(x(fe) + dayPx, x(fs) + dayPx), bottom - 4 * d), 3 * d, 3 * d, p)
                p.alpha = 255
            }
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Color.WHITE
        c.drawLine(x(today) + dayPx / 2, headerPx.toFloat(), x(today) + dayPx / 2, height.toFloat(), p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val i = ((e.y - headerPx) / rowPx).toInt()
            if (i in rows.indices) onTap(i)
        }
        return true
    }

    companion object { const val DAY = 6f }
}
