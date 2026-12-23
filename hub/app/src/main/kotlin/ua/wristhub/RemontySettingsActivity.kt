package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import ua.wristhub.core.remonty.RemontyTransfer
import ua.wristhub.core.remonty.Objects
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import kotlinx.serialization.json.Json
import ua.wristhub.core.Backup
import ua.wristhub.core.remonty.Category
import ua.wristhub.core.remonty.Defaults
import ua.wristhub.core.remonty.Input
import ua.wristhub.core.remonty.Obj
import ua.wristhub.core.remonty.PlanOps
import ua.wristhub.core.remonty.RateSource
import ua.wristhub.core.remonty.Remonty
import ua.wristhub.core.remonty.RemontyCodec
import ua.wristhub.core.remonty.Room
import ua.wristhub.core.remonty.Stage

/**
 * «Будови» settings: objects (area, rooms, total budget, reserve), categories, the main rate, backup, the «+ витрата»
 * shortcut, the plan wizard and «Зафіксувати план». [EXTRA_WIZARD] walks the plan steps one by one.
 */
class RemontySettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: RemontyStore
    private lateinit var body: LinearLayout
    private var step = -1 // ≥ 0: the wizard's step

    private val backup by lazy {
        BackupFlow(this, "remonty", "remonty", RemontyCodec.VERSION,
            current = { Backup.wrap("remonty", RemontyCodec.VERSION, Json.parseToJsonElement(RemontyCodec.encode(store.load()))) },
            describe = { ok -> RemontyCodec.decode(ok.body.toString())?.let { r ->
                "${r.objects.size} об'єкт(и), ${r.stages.size} етапів, ${r.expenses.size} витрат, ${r.deals.size} домовленостей" +
                    (r.baseline?.let { " · план від ${it.date.substring(8, 10)}.${it.date.substring(5, 7)}" } ?: "") } },
            replace = { ok -> RemontyCodec.decode(ok.body.toString())?.let { r -> if (store.broken) java.io.File(filesDir, "remonty.json").delete(); store.save(r) }; show() },
            restore = { text -> (Backup.unwrap(text, "remonty", RemontyCodec.VERSION) as? Backup.Result.Ok)?.let { ok -> RemontyCodec.decode(ok.body.toString())?.let { store.save(it) } }; show() },
            exportPick = { done ->
                val r = store.load()
                choose("Що експортувати", "Експорт…", r, r, defaultAll = true) { ids, shared ->
                    val p = RemontyTransfer.pick(r, ids, shared)
                    done(Backup.wrap("remonty", RemontyCodec.VERSION, Json.parseToJsonElement(RemontyCodec.encode(p))),
                        if (ids.size == r.objects.size) null else p.objects.joinToString("-") { it.name })
                }
            },
            importPick = { ok, commit ->
                val file = RemontyCodec.decode(ok.body.toString())
                if (file != null) choose("Що імпортувати", "Імпортувати", file, store.load(), defaultAll = false) { ids, shared ->
                    val names = file.objects.filter { it.id in ids }.map { it.name } + (if (shared) listOf("спільні витрати") else emptyList())
                    commit(names.joinToString(", ")) {
                        if (store.broken) java.io.File(filesDir, "remonty.json").delete()
                        store.update { RemontyTransfer.merge(it, file, ids, shared) }; show()
                    }
                }
                file != null
            },
        )
    }

    /**
     * Objects of [from] with checkboxes (+ «Спільні витрати» when there are any); on import, [here] tells which ones
     * already exist and will be replaced. Nothing chosen — nothing happens.
     */
    private fun choose(title: String, action: String, from: Remonty, here: Remonty, defaultAll: Boolean, go: (Set<String>, Boolean) -> Unit) {
        val sharedSummary = RemontyTransfer.summary(from, null)
        val objs = from.objects
        if (defaultAll && objs.size == 1 && sharedSummary.isEmpty()) return go(setOf(objs[0].id), false)
        val labels = objs.map { o ->
            val s = RemontyTransfer.summary(from, o.id).ifEmpty { "порожній" }
            o.name + (if (!defaultAll && here.objects.any { it.id == o.id }) " · замінить наявний" else "") + "\n" + s
        } + (if (sharedSummary.isNotEmpty()) listOf("Спільні витрати (без об'єкта)\n$sharedSummary") else emptyList())
        val checked = BooleanArray(labels.size) { defaultAll || (labels.size == 1) }
        // Own rows: the system multi-choice list cuts a label at two lines.
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(4), ui.dp(20), 0) }
        labels.forEachIndexed { i, l -> list.addView(android.widget.CheckBox(this).apply {
            text = l; textSize = 15f; isChecked = checked[i]; setPadding(ui.dp(8), ui.dp(8), 0, ui.dp(8))
            setOnCheckedChangeListener { _, on -> checked[i] = on }
        }) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(android.widget.ScrollView(this).apply { addView(list) })
            .setPositiveButton(action) { _, _ ->
                val ids = objs.indices.filter { checked[it] }.map { objs[it].id }.toSet()
                val shared = sharedSummary.isNotEmpty() && checked[labels.size - 1]
                if (ids.isNotEmpty() || shared) go(ids, shared)
            }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.on(this, "remonty")) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        ui = Ui(this); window.statusBarColor = ui.bg
        store = RemontyStore(this)
        if (intent.getBooleanExtra(EXTRA_WIZARD, false)) step = 0
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(if (step >= 0) LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(ui.label("План", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        } else ui.settingsHeader(this, "Будови"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); show() }

    @Deprecated("platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        backup.onResult(requestCode, resultCode, data)
    }

    private fun today() = RemontyStore.today().toString()
    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply {
        addView(ui.label(title, 17f, bold = true).apply { setPadding(0, 0, 0, ui.dp(6)) }); fill()
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    private fun hint(t: String) = ui.label(t, 13f, ui.muted).apply { setPadding(0, ui.dp(2), 0, ui.dp(6)) }

    private fun show() {
        body.removeAllViews()
        val r = store.load()
        if (step >= 0) return wizard(r)
        if (store.broken) body.addView(ui.label("Файл даних не читається — його збережено окремо й не перезаписано. Віднови з резервної копії («Імпорт…») або онови WristHub.", 14f, ui.warn).apply { setPadding(0, ui.dp(12), 0, 0) })
        objectsCard(r)
        card("Бюджет") {
            addView(LinearLayout(this@RemontySettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                addView(ui.label("Приховати бюджет", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.switch(r.hideBudget) { on -> store.update { it.copy(hideBudget = on) }; show() })
            })
            addView(hint("Бюджет і резерв рахуються як завжди, але не показуються на дашборді, у картинці «Поділитися» та в об'єктах."))
        }
        card("Категорії") {
            addView(hint("Тап — перейменувати чи сховати. Сховані не пропонуються в нових витратах."))
            r.categories.forEach { c -> addView(ui.label((if (c.hidden) "○ " else "● ") + c.name, 15f, if (c.hidden) ui.muted else ui.text).apply {
                setPadding(0, ui.dp(6), 0, ui.dp(6)); setOnClickListener { categoryForm(c) } }) }
            addView(ui.pill("+ категорія", false, 13f) { categoryForm(null) })
        }
        val dual = ua.wristhub.core.remonty.Dual.on(r)
        body.addView(ui.dualUsdCard(this, dual, { v -> store.update { it.copy(usd = v) } }) { show() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        if (dual) card("Основний курс для доларів") {
            // НБУ or «Локальний» — each object's own local reference (its dialog above).
            listOf(RateSource.NBU to "НБУ", RateSource.IF to "Локальний").forEach { (s, n) -> addView(ui.pill(n, (r.mainRate == RateSource.NBU) == (s == RateSource.NBU), 13f) { store.update { it.copy(mainRate = s) }; show() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) }) }
            addView(hint("Локальний — курс міста, на яке орієнтується об'єкт (у діалозі об'єкта): Франківськ і Полтава — автоматично, Коломия — вручну. Витрата з вписаними доларами рахується за своїм курсом; інші — за основним курсом того дня."))
        }
        card("План") {
            addView(ui.pill("Майстер плану", true, 14f) { startActivity(Intent(this@RemontySettingsActivity, RemontySettingsActivity::class.java).putExtra(EXTRA_WIZARD, true)) })
            addView(ui.pill("Зафіксувати план", false, 14f) { fixPlan() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            addView(hint(r.baseline?.let { "Зафіксовано ${it.date.substring(8, 10)}.${it.date.substring(5, 7)}.${it.date.substring(0, 4)} — з ним порівнюється «план / факт»." } ?: "План ще не зафіксовано."))
            r.history.takeLast(5).reversed().forEach { addView(ui.label("${it.date.substring(8, 10)}.${it.date.substring(5, 7)} · ${it.text}", 12f, ui.muted)) }
        }
        card("Резервна копія") {
            addView(hint("Обрані об'єкти одним файлом — збережи на Google Диск чи надішли; «Імпорт» додасть чи оновить лише обрані об'єкти."))
            backup.keptOn()?.let { d -> addView(ui.pill("Повернути дані до імпорту ($d)", false, 13f) { backup.undo() }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(6) }) }
            addView(LinearLayout(this@RemontySettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(ui.pill("Експорт…", false, 13f) { backup.export() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
                addView(ui.pill("Імпорт…", false, 13f) { backup.import() }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        Shortcuts.card(this, ui, body, "remonty", listOf("+ витрата" to RemontyExpensesActivity.addShortcut(this)))
    }

    /** Objects: name, area, total budget, reserve, rooms with areas. */
    private fun objectsCard(r: Remonty) = card("Об'єкти") {
        addView(hint(if (r.hideBudget) "Квартира, комора, паркомісце… У кожного своя площа й приміщення." else "Квартира, комора, паркомісце… У кожного своя площа, приміщення, бюджет і резерв."))
        if (r.objects.size > 1) addView(hint("Порядок тут — порядок вкладок на дашборді: довгий натиск і перетягни. Перемикач — показувати у вкладках (дані прихованого лишаються)."))
        r.objects.forEachIndexed { i, o ->
          // An orange line shows where the dragged object lands: above this row when it comes from below, under it when from above.
          fun line() = android.view.View(this@RemontySettingsActivity).apply { setBackgroundColor(ui.accent); visibility = android.view.View.INVISIBLE }
          val above = line(); val below = line()
          val slot = LinearLayout(this@RemontySettingsActivity).apply { orientation = LinearLayout.VERTICAL }
          slot.addView(above, LinearLayout.LayoutParams(-1, ui.dp(3)))
          if (r.objects.size > 1) slot.setOnDragListener { _, e ->
              val from = r.objects.indexOfFirst { it.id == e.localState as? String }
              fun mark(on: Boolean) { above.visibility = if (on && from > i) android.view.View.VISIBLE else android.view.View.INVISIBLE
                  below.visibility = if (on && from in 0 until i) android.view.View.VISIBLE else android.view.View.INVISIBLE }
              when (e.action) {
                  android.view.DragEvent.ACTION_DRAG_ENTERED -> mark(true)
                  android.view.DragEvent.ACTION_DRAG_EXITED -> mark(false)
                  android.view.DragEvent.ACTION_DRAG_ENDED -> { mark(false); slot.alpha = 1f }
                  android.view.DragEvent.ACTION_DROP -> { mark(false); (e.localState as? String)?.let { id -> store.update { Objects.moveTo(it, id, i) }; show() } }
              }
              true
          }
          addView(slot)
          slot.addView(LinearLayout(this@RemontySettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            val row = slot
            addView(LinearLayout(this@RemontySettingsActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                setOnClickListener { objectForm(o) }
                if (r.objects.size > 1) setOnLongClickListener {
                    row.startDragAndDrop(null, android.view.View.DragShadowBuilder(row), o.id, 0); row.alpha = 0.4f; true
                }
                addView(ui.label(o.name + if (o.hidden) " · приховано" else "", 16f, if (o.hidden) ui.muted else ui.text, bold = true))
                addView(ui.label(listOfNotNull(
                    o.areaM2?.let { "площа ${"%.1f".format(it).replace('.', ',')} м²" },
                    o.rooms.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name },
                    o.budgetKop?.takeIf { !r.hideBudget }?.let { "бюджет ${RFmt.uah(it)}" }, o.reserveKop?.takeIf { !r.hideBudget }?.let { "резерв ${RFmt.uah(it)}" },
                ).joinToString(" · ").ifBlank { if (r.hideBudget) "тап — площа, приміщення" else "тап — площа, приміщення, бюджет" }, 13f, ui.muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (r.objects.size > 1) addView(ui.switch(!o.hidden) { on ->
                var refused = false
                store.update { x -> Objects.setHidden(x, o.id, !on) ?: x.also { refused = true } }
                if (refused) android.widget.Toast.makeText(this@RemontySettingsActivity, "Це єдиний показаний об'єкт — його не сховати", android.widget.Toast.LENGTH_LONG).show()
                show()
            }.apply { setPadding(ui.dp(8), 0, 0, 0) })
          })
          slot.addView(below, LinearLayout.LayoutParams(-1, ui.dp(3)))
        }
        addView(ui.pill("+ об'єкт", false, 13f) { objectForm(null) })
    }

    private fun objectForm(o0: Obj?) {
        val o = o0 ?: Obj(RemontyExpensesActivity.newId(), "")
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val dec = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        fun field(h: String, t: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply { hint = h; setText(t); inputType = type }.also { v.addView(it) }
        val name = field("Назва (Квартира, Комора, Паркомісце…)", o.name)
        val area = field("Загальна площа, м² (порожньо — сума приміщень)", o.areaM2?.let { "%.1f".format(it).replace('.', ',') } ?: "", dec)
        val budget = field("Загальний бюджет, ₴ (необов'язково)", o.budgetKop?.let { Input.plain(it) } ?: "", dec)
        val reserve = field("Резерв на непередбачене, ₴", o.reserveKop?.let { Input.plain(it) } ?: "", dec)
        var local = o.localRate
        val localB = ui.pill("", false, 13f) {}
        fun auto(s: RateSource) = ua.wristhub.core.remonty.MinfinIfRate.urlOf(s) != null
        fun localText() { localB.text = "Локальний курс: " + RFmt.sourceName.getValue(local) + if (auto(local)) " (автоматично)" else " (вручну)" }
        localText()
        localB.setOnClickListener {
            val opts = listOf(RateSource.IF, RateSource.POLTAVA, RateSource.KHARKIV, RateSource.KOLOMYIA)
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Орієнтир локального курсу")
                .setItems(opts.map { RFmt.sourceName.getValue(it) + if (auto(it)) " — автоматично (Мінфін)" else " — вручну" }.toTypedArray()) { _, i -> local = opts[i]; localText() }.showStyled()
        }
        if (ua.wristhub.core.remonty.Dual.on(store.load())) v.addView(localB, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        // Hidden, not dropped: the values stay in the fields and are saved back unchanged.
        if (store.load().hideBudget) { budget.visibility = android.view.View.GONE; reserve.visibility = android.view.View.GONE }
        v.addView(ui.label("Приміщення: по рядку «назва площа» (напр. «Кухня 15,2»)", 12f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
        val rooms = field("", o.rooms.joinToString("\n") { it.name + (it.areaM2?.let { a -> " " + "%.1f".format(a).replace('.', ',') } ?: "") },
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply { minLines = 3 }
        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (o0 == null) "Новий об'єкт" else o.name)
            .setView(android.widget.ScrollView(this).apply { addView(v) })
            .setPositiveButton("Зберегти") { _, _ ->
                val n = name.text.toString().trim().ifBlank { return@setPositiveButton }
                val parsed = Input.rooms(rooms.text.toString(), o.rooms) { RemontyExpensesActivity.newId() }
                val no = o.copy(name = n, areaM2 = area.text.toString().replace(',', '.').toDoubleOrNull(),
                    budgetKop = Input.money(budget.text.toString()), reserveKop = Input.money(reserve.text.toString()), rooms = parsed, localRate = local)
                store.update { r -> r.copy(objects = if (r.objects.any { it.id == no.id }) r.objects.map { if (it.id == no.id) no.copy(hidden = it.hidden) else it } else r.objects + no,
                    stages = r.stages.map { s -> if (s.objId == no.id) s.copy(roomIds = s.roomIds.filter { id -> parsed.any { it.id == id } }) else s }).let { x -> if (o0 == null) PlanOps.standardStages(x, no.id) { RemontyExpensesActivity.newId() } else x } }  // a new object starts with the standard stages
                show()
            }
            .setNegativeButton("Скасувати", null)
        if (o0 != null && store.load().objects.size > 1) b.setNeutralButton("Видалити") { _, _ ->
            val r = store.load()
            if (r.stages.any { it.objId == o.id } || r.expenses.any { it.objId == o.id }) {
                android.widget.Toast.makeText(this, "Спершу перенеси чи видали етапи й витрати цього об'єкта", android.widget.Toast.LENGTH_LONG).show()
            } else {
                store.update { it.copy(objects = it.objects.filter { x -> x.id != o.id }) }; show()
                Undo.offerSnapshot(this, ui, "Об'єкт видалено", r, { store.load() }, { store.save(it) }) { show() }
            }
        }
        b.showStyled()
    }

    private fun categoryForm(c: Category?) {
        val f = EditText(this).apply { hint = "Назва"; setText(c?.name ?: "") }
        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (c == null) "Нова категорія" else "Категорія")
            .setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Зберегти") { _, _ ->
                val n = f.text.toString().trim().ifBlank { return@setPositiveButton }
                store.update { r -> r.copy(categories = if (c == null) r.categories + Category(RemontyExpensesActivity.newId(), n) else r.categories.map { if (it.id == c.id) it.copy(name = n) else it }) }
                show()
            }
            .setNegativeButton("Скасувати", null)
        if (c != null) b.setNeutralButton(if (c.hidden) "Показувати" else "Сховати") { _, _ ->
            store.update { r -> r.copy(categories = r.categories.map { if (it.id == c.id) it.copy(hidden = !it.hidden) else it }) }; show()
        }
        b.showStyled()
    }

    private fun fixPlan() {
        val r = store.load()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Зафіксувати план?")
            .setMessage(if (r.baseline != null) "Попередній зафіксований план буде замінено поточним." else "Поточні етапи, бюджети й дати стануть точкою відліку для «план / факт».")
            .setPositiveButton("Зафіксувати") { _, _ -> store.update { PlanOps.fixBaseline(it, today()) }; show() }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    /** The plan wizard: objects & rooms → work types → stages (dates, budgets, dependencies) → reserve → fix. Every step can be skipped. */
    private fun wizard(r: Remonty) {
        val steps = listOf("Об'єкти й приміщення", "Роботи", "Етапи: дати, бюджети, залежності", "Резерв і загальний бюджет", "Зафіксувати план")
        body.addView(ui.label("Крок ${step + 1} з ${steps.size} · ${steps[step]}", 15f, ui.accent).apply { setPadding(0, ui.dp(10), 0, 0) })
        when (step) {
            0 -> objectsCard(r)
            1 -> r.objects.forEach { o ->
                card(o.name) {
                    addView(hint("Відміть роботи — для кожної створиться етап на всі приміщення; приміщення й дати поправиш на наступному кроці."))
                    val have = r.stages.filter { it.objId == o.id }.map { it.workType }.toSet()
                    Defaults.workTypes().forEach { wt ->
                        addView(LinearLayout(this@RemontySettingsActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            addView(ui.label(wt, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                            addView(ui.switch(wt in have) { on ->
                                store.update { x ->
                                    if (on) x.copy(stages = x.stages + Stage(RemontyExpensesActivity.newId(), o.id, wt, o.rooms.map { it.id }))
                                    else {
                                        // Only stages with nothing recorded on them go; links to them are dropped.
                                        val gone = x.stages.filter { it.objId == o.id && it.workType == wt && x.expenses.none { e -> e.stageId == it.id } && x.deals.none { d -> d.stageId == it.id } }.map { it.id }.toSet()
                                        x.copy(stages = x.stages.filterNot { it.id in gone }.map { it.copy(after = it.after - gone) })
                                    }
                                }
                            })
                        })
                    }
                }
            }
            2 -> card("Етапи") {
                addView(hint("Відкрий етапи й для кожного вкажи дати плану, бюджет за категоріями і «після чого» він починається."))
                addView(ui.pill("Відкрити етапи", true, 14f) { RemontyStagesActivity.open(this@RemontySettingsActivity) })
                addView(ui.label("${r.stages.size} етапів · з датами ${r.stages.count { it.planStart != null && it.planEnd != null }} · з бюджетом ${r.stages.count { it.budget.isNotEmpty() }}", 13f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
            }
            3 -> objectsCard(r).also { body.addView(hint("Тап по об'єкту — резерв (зазвичай 10–15 %) і, якщо хочеш, загальний бюджет: тоді видно «розподілено X з Y».")) }
            4 -> card("Зафіксувати") {
                addView(hint("Зафіксований план — точка відліку: дашборд і зведення порівнюють з ним. Зафіксувати знову можна будь-коли."))
                addView(ui.pill("Зафіксувати план", true, 14f) { fixPlan() })
            }
        }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ui.pill("Назад", false, 14f) { if (step > 0) { step--; show() } else finish() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill(if (step < steps.size - 1) "Далі" else "Готово", true, 14f) { if (step < steps.size - 1) { step++; show() } else finish() }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(16) })
    }

    companion object {
        const val EXTRA_WIZARD = "wizard"
        fun open(ctx: Context, wizard: Boolean = false) = ctx.startActivity(Intent(ctx, RemontySettingsActivity::class.java).putExtra(EXTRA_WIZARD, wizard))
    }
}
