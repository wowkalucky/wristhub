package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import ua.wristhub.core.boxes.Box
import ua.wristhub.core.boxes.Boxes
import ua.wristhub.core.boxes.DiffMode
import ua.wristhub.core.boxes.Ledger
import ua.wristhub.core.boxes.MonthSheet
import ua.wristhub.core.boxes.Money
import ua.wristhub.core.svitlo.OutageCalendar
import java.io.File
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.UUID

/** Лабораторія «Бокси»: the garage bill split between sub-metered boxes, month by month, with a yearly report. */
class BoxesActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: BoxesStore
    private lateinit var body: LinearLayout
    private var month: YearMonth = YearMonth.now(OutageCalendar.KYIV).minusMonths(1) // the bill usually settled is last month's
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        store = BoxesStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(ui.label("Бокси", 26f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.label("⚙", 24f, ui.muted).apply { setPadding(ui.dp(12), ui.dp(4), ui.dp(4), ui.dp(4)); setOnClickListener { settings() } })
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        val l = store.ledger
        // Open the oldest month still waiting to be closed, if any.
        l.months.filter { !it.closed }.minByOrNull { YearMonth.parse(it.month) }?.let { month = YearMonth.parse(it.month) }
        show()
        if ((BoxesSecrets.open(this)?.complete == true) && store.mayTryCabinet()) fetchCabinet(silent = true)
    }

    private val key get() = month.toString()

    /** Month name «листопад 2026». */
    private fun name(m: String) = Boxes.monthName(m)

    /** Class-II price with VAT for the month from «Тарифи», kopecks per kWh. */
    private fun tarifyPrice(m: YearMonth): Double? =
        TarifyStore(this).allMonths.firstOrNull { it.month == m }?.let { Math.round(it.class2KopExVat * 1.2 * 10000) / 10000.0 }

    /** The sheet for the shown month: stored, or a draft pre-filled from the cabinet and «Тарифи». */
    private fun sheet(l: Ledger): MonthSheet = l.months.firstOrNull { it.month == key }
        ?: MonthSheet(key, store.cabinet[key] ?: -1, tarifyPrice(month) ?: 0.0, emptyMap())

    /** Field edits are bound to the month they were typed in; a closed month never changes. */
    private fun saveFor(month: String, change: (MonthSheet) -> MonthSheet) {
        val l = store.ledger
        val cur = l.months.firstOrNull { it.month == month } ?: MonthSheet(month, store.cabinet[month] ?: -1, tarifyPrice(YearMonth.parse(month)) ?: 0.0, emptyMap())
        if (cur.closed) return
        save(change(cur))
        if (month == key) refreshPreview()
    }

    /** Commit whatever field still has focus before navigating or closing. */
    private fun commitFields() { currentFocus?.clearFocus() }

    private fun save(s: MonthSheet) {
        val l = store.ledger
        store.ledger = l.copy(months = (l.months.filter { it.month != s.month } + s).sortedBy { it.month })
    }

    private fun show() {
        body.removeAllViews()
        val l = store.ledger
        if (l.boxes.isEmpty()) {
            body.addView(ui.cardBox().apply {
                addView(ui.label("Додай бокси (назва й початковий показник сублічильника) і дані кабінету обленерго в ⚙.", 15f, ui.muted))
            })
            body.addView(ui.pill("Налаштування", true) { settings() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } })
            return
        }
        val s = sheet(l)
        val k = key

        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, 0)
            addView(ui.pill("‹", false) { commitFields(); month = month.minusMonths(1); show() })
            addView(ui.label(name(key) + when { s.restored -> " · відновлено"; s.closed -> " · закрито"; else -> "" }, 18f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill("›", false) { commitFields(); month = month.plusMonths(1); show() })
        })

        // Total and price
        body.addView(ui.cardBox().apply {
            val fromCabinet = store.cabinet[key]
            addView(LinearLayout(this@BoxesActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.label("Загальне, кВт·год", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                if (s.closed) addView(ui.label("${s.totalKwh}", 18f, bold = true))
                else addView(numberField(if (s.totalKwh >= 0) s.totalKwh.toString() else "") { v -> saveFor(k) { it.copy(totalKwh = v ?: -1) } })
                if (!s.closed) addView(ui.label("⟳", 22f, ui.muted).apply { setPadding(ui.dp(12), 0, 0, 0); setOnClickListener { fetchCabinet(silent = false) } })
            })
            addView(ui.label(when {
                busy -> "отримую з кабінету…"
                cabinetProblem() != null && fromCabinet == null -> cabinetProblem()!!
                fromCabinet != null -> "кабінет: $fromCabinet кВт·год"
                (BoxesSecrets.open(this@BoxesActivity)?.complete == true) -> "у кабінеті ще немає цього місяця"
                else -> "кабінет не налаштовано — введи вручну"
            }, 12f, ui.muted))
            addView(LinearLayout(this@BoxesActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, 0)
                addView(ui.label("Ціна, ₴/кВт·год з ПДВ", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                val uah = if (s.priceKopVat > 0) "%.2f".format(java.util.Locale.ROOT, s.priceKopVat / 100) else ""
                if (s.closed) addView(ui.label(uah.replace('.', ','), 18f, bold = true))
                else addView(decimalField(uah) { v -> saveFor(k) { it.copy(priceKopVat = (v ?: 0.0) * 100) } })
            })
            addView(ui.label(if (tarifyPrice(month) != null) "з «Тарифів»: ІІ клас, ${name(key)}" else "у «Тарифах» немає ціни на цей місяць — введи з рахунку", 12f, ui.muted))
        })

        // Boxes
        val boxCard = ui.cardBox()
        l.boxes.filter { !it.technical }.forEach { b ->
            val last = Boxes.lastReading(l, b.id, key)
            boxCard.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(6))
                addView(LinearLayout(this@BoxesActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.label(b.name, 16f, bold = true))
                    addView(ui.label("попередній: ${last.second} (${name(last.first)})", 12f, ui.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (s.closed) addView(ui.label((if (b.id in s.approx) "≈ " else "") + (s.readings[b.id]?.toString() ?: "не подав"), 15f, if (s.readings[b.id] == null || b.id in s.approx) ui.warn else ui.text))
                else addView(ui.pill(s.readings[b.id]?.toString() ?: "не подав", s.readings[b.id] != null, 15f) {
                    commitFields()
                    pickReading(s.readings[b.id] ?: last.second, allowNone = true) { v -> saveFor(k) { it.copy(readings = it.readings + (b.id to v)) }; show() }
                })
            })
        }
        body.addView(boxCard)

        preview = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(ui.cardBox().apply { addView(ui.label(if (s.closed) "Нараховано" else "Попередній розрахунок", 15f, ui.muted)); addView(preview) })
        refreshPreview()

        if (!s.closed) body.addView(ui.pill("Закрити місяць", true) { closeMonth() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } })
        else if (l.months.filter { it.closed }.maxByOrNull { it.month }?.month == key)
            body.addView(ui.pill("Скасувати закриття", false, 14f) { reopen() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } })
        body.addView(ui.pill("Звіт за ${month.year} → поділитися", false) { share(month.year) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) } })
    }

    private var preview: LinearLayout? = null

    /** What closing would charge (or what was charged), per box, with the corrections it carries. */
    private fun refreshPreview() {
        val box = preview ?: return
        box.removeAllViews()
        val l = store.ledger
        val s = sheet(l)
        val result = if (s.closed) s else {
            val problems = if (s.totalKwh < 0) listOf("загальне споживання не задано") else Boxes.problems(l.copy(months = (l.months.filter { it.month != key } + s)), key)
            if (problems.isNotEmpty()) { box.addView(ui.label(problems.joinToString("\n"), 13f, ui.warn).apply { setPadding(0, ui.dp(6), 0, 0) }); return }
            Boxes.close(l.copy(months = (l.months.filter { it.month != key } + s).sortedBy { it.month }), key).months.first { it.month == key }
        }
        l.boxes.filter { !it.technical || it.id in result.kop }.forEach { b ->
            val adj = result.adjustments.filter { it.boxId == b.id }.sumOf { it.kop }
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0)
                addView(ui.label(b.name, 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                // «≈» marks a box that did not report: its kWh are an estimate (share of the remainder).
                val est = b.id in result.estimated || b.id in result.approx
                addView(ui.label((if (est) "≈ " else "") + "${result.kwh[b.id] ?: 0} кВт·год", 14f, if (est) ui.warn else ui.muted).apply { setPadding(ui.dp(8), 0, ui.dp(12), 0) })
                addView(ui.label(Money.uah((result.kop[b.id] ?: 0L) + adj), 15f, bold = true))
            })
            if (adj != 0L) box.addView(ui.label("  у т.ч. перерахунок ${Money.uah(adj)}", 12f, if (adj > 0) ui.warn else ui.ok))
        }
        box.addView(ui.label(if (result.restored) "Разом: ${Money.uah(result.kop.values.sum())} · відновлено з фото лічильників" +
                (if (result.approx.isNotEmpty()) " · ≈ — оцінка між фото" else "")
            else "Рахунок: ${Money.uah(Money.bill(result.totalKwh, result.priceKopVat))}" +
                if (result.estimated.isNotEmpty()) " · ≈ — не подав, оцінка" else "", 13f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
        result.adjustments.map { it.note }.distinct().forEach { box.addView(ui.label(it, 12f, ui.muted)) }
    }

    private fun closeMonth() {
        commitFields()
        val l = store.ledger
        val s = sheet(l)
        val problems = if (s.totalKwh < 0) listOf("загальне споживання не задано") else Boxes.problems(l.copy(months = (l.months.filter { it.month != key } + s)), key)
        if (problems.isNotEmpty()) { show(); return }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Закрити ${name(key)}?")
            .setMessage("Нарахування зафіксуються. Пізні показники потраплять у перерахунок наступного місяця.")
            .setPositiveButton("Закрити") { _, _ ->
                store.ledger = Boxes.close(l.copy(months = (l.months.filter { it.month != key } + s).sortedBy { it.month }), key)
                show()
            }
            .setNegativeButton("Скасувати", null).show()
    }

    /** Undo the latest close (a typo): core restores exactly what that close resolved in missed months. */
    private fun reopen() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Скасувати закриття ${name(key)}?")
            .setPositiveButton("Так") { _, _ -> store.ledger = Boxes.reopen(store.ledger, key); show() }
            .setNegativeButton("Ні", null).show()
    }

    private fun fetchCabinet(silent: Boolean) {
        if (busy) return
        if (!(BoxesSecrets.open(this)?.complete == true)) { if (!silent) settings(); return }
        if (!store.mayTryCabinet()) {
            // Never retry a wrong password or a locked account: each failed login brings the cabinet's lock closer.
            if (!silent) android.widget.Toast.makeText(this, cabinetProblem() ?: "", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        busy = true; show()
        Thread {
            val m = CabinetClient.monthlyKwh(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                busy = false
                if (m != null) {
                    val previous = store.cabinet
                    store.cabinet = m
                    val cur = store.ledger.months.firstOrNull { it.month == key }
                    // Replace only an empty total or the cabinet's own earlier value — never one typed by hand.
                    if (cur != null && !cur.closed && m[key] != null && (cur.totalKwh < 0 || cur.totalKwh == previous[key])) save(cur.copy(totalKwh = m.getValue(key)))
                } else if (!silent) android.widget.Toast.makeText(this, "Не вдалося отримати з кабінету — перевір дані входу або введи вручну", android.widget.Toast.LENGTH_LONG).show()
                show()
            }
        }.start()
    }

    private fun cabinetProblem(): String? {
        val until = java.time.Instant.ofEpochMilli(store.cabinetFailedAt + 3 * 3600_000L).atZone(OutageCalendar.KYIV)
        val hhmm = "%02d:%02d".format(until.hour, until.minute)
        return when (store.cabinetFailure) {
            "login" -> "кабінет: email або пароль не підходять — виправ у ⚙ (автоспроби зупинено)"
            "blocked" -> if (store.mayTryCabinet()) null else "кабінет тимчасово заблокував вхід — наступна спроба після $hhmm; введи вручну"
            "error" -> if (store.mayTryCabinet()) null else "кабінет не відповів — наступна спроба після $hhmm"
            else -> null
        }
    }

    private fun numberField(value: String, hint: String = "", onChange: (Int?) -> Unit) = EditText(this).apply {
        setText(value); this.hint = hint; inputType = InputType.TYPE_CLASS_NUMBER; minEms = 4; gravity = Gravity.END
        setTextColor(ui.text); setHintTextColor(ui.muted); background = ui.round(ui.field, 10); setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
        setOnFocusChangeListener { _, has -> if (!has) onChange(text.toString().trim().toIntOrNull()) }
        setOnEditorActionListener { _, _, _ -> onChange(text.toString().trim().toIntOrNull()); false }
    }

    private fun decimalField(value: String, onChange: (Double?) -> Unit) = EditText(this).apply {
        setText(value.replace('.', ',')); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; minEms = 4; gravity = Gravity.END
        setTextColor(ui.text); background = ui.round(ui.field, 10); setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
        fun v() = text.toString().trim().replace(',', '.').toDoubleOrNull()
        val initial = text.toString()
        // Keep the stored precise price unless the user actually edited the 2-decimal text.
        setOnFocusChangeListener { _, has -> if (!has && text.toString() != initial) onChange(v()) }
        setOnEditorActionListener { _, _, _ -> if (text.toString() != initial) onChange(v()); false }
    }

    private fun settings() {
        val sec = BoxesSecrets.open(this)
        if (sec == null) { android.widget.Toast.makeText(this, "Захищене сховище недоступне — кабінет не налаштувати", android.widget.Toast.LENGTH_LONG).show() }
        val l = store.ledger
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(4)); setBackgroundColor(ui.card) }
        fun field(v: String, hint: String, type: Int) = EditText(this).apply {
            setText(v); this.hint = hint; inputType = type
            setTextColor(ui.text); setHintTextColor(ui.muted); background = ui.round(ui.field, 10); setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) }
        }
        box.addView(ui.label("Кабінет обленерго (my.oe.if.ua) — лише на цьому телефоні, зашифровано", 13f, ui.muted))
        val email = field(sec?.email ?: "", "Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val pass = field(sec?.password ?: "", "Пароль", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val consumer = field(sec?.consumer ?: "", "№ споживача (з адреси …/consumers/<№>/…)", InputType.TYPE_CLASS_NUMBER)
        // 👁 shows / hides the password so it can be checked against the cabinet.
        val passRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(pass, LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = ui.dp(6) })
            addView(ui.label("👁", 22f, ui.muted).apply {
                setPadding(ui.dp(12), ui.dp(6), ui.dp(4), 0)
                setOnClickListener {
                    val hidden = pass.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    pass.inputType = InputType.TYPE_CLASS_TEXT or if (hidden) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
                    pass.setSelection(pass.text.length); alpha = if (hidden) 1f else 0.6f
                }
            })
        }
        email.inputType = email.inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS // no autocorrect / capitalisation in the email
        box.addView(email); box.addView(passRow); box.addView(consumer)

        var mode = l.mode
        val modeRow = LinearLayout(this)
        fun renderMode() {
            modeRow.removeAllViews()
            modeRow.addView(ui.pill("порівну", mode == DiffMode.EQUAL, 13f) { mode = DiffMode.EQUAL; renderMode() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            modeRow.addView(ui.pill("пропорційно", mode == DiffMode.PROPORTIONAL, 13f) { mode = DiffMode.PROPORTIONAL; renderMode() }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        renderMode()
        box.addView(ui.label("Різниця загального й сублічильників", 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, ui.dp(4)) }); box.addView(modeRow)

        box.addView(ui.label("Бокси: назва; під нею — початковий показник і місяць, коли його знято (РРРР-ММ)", 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) })
        val rows = mutableListOf<Triple<String, Triple<EditText, EditText, EditText>, Boolean>>()
        fun addRow(b: Box?) {
            val used = b != null && l.months.any { it.closed }
            val r = Triple(field(b?.name ?: "Бокс ${rows.size + 1}", "Назва", InputType.TYPE_CLASS_TEXT),
                field(b?.startReading?.toString() ?: "", "Початковий показник", InputType.TYPE_CLASS_NUMBER),
                field(b?.startMonth ?: YearMonth.now(OutageCalendar.KYIV).minusMonths(2).toString(), "Місяць РРРР-ММ", InputType.TYPE_CLASS_TEXT))
            // Not typed: the reading on digit wheels, the month on month/year wheels (ISO kept in the tag).
            r.second.isFocusable = false; r.second.isCursorVisible = false
            r.second.setOnClickListener { pickReading(r.second.text.toString().toIntOrNull() ?: 0, allowNone = false) { v -> r.second.setText(v?.toString() ?: "") } }
            r.third.isFocusable = false; r.third.isCursorVisible = false
            r.third.tag = r.third.text.toString(); r.third.setText(name(r.third.tag as String))
            r.third.setOnClickListener { pickMonth(YearMonth.parse(r.third.tag as String)) { ym -> r.third.tag = ym.toString(); r.third.setText(name(ym.toString())) } }
            if (used) { r.second.isEnabled = false; r.third.isEnabled = false } // history depends on them
            rows += Triple(b?.id ?: UUID.randomUUID().toString(), r, used)
            // Two lines per box: the name, then the start reading and its month.
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(10), 0, 0)
                addView(r.first, LinearLayout.LayoutParams(-1, -2))
                addView(LinearLayout(this@BoxesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(r.second, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
                    addView(r.third, LinearLayout.LayoutParams(0, -2, 1f))
                })
            })
        }
        l.boxes.filter { !it.technical }.forEach { addRow(it) }
        val boxesHolder = box
        box.addView(ui.pill("+ бокс", false, 13f) { addRow(null); boxesHolder.removeView(it0); boxesHolder.addView(it0) }.also { it0 = it })

        box.addView(ui.label("Відновлена історія: файл JSON з розрахунку минулих місяців. Повторний імпорт замінює лише відновлені місяці.", 13f, ui.muted).apply { setPadding(0, ui.dp(16), 0, ui.dp(4)) })
        box.addView(ui.pill("Імпорт відновленої історії…", false, 13f) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, IMPORT)
        })
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Налаштування «Боксів»")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                sec?.let { it.email = email.text.toString().trim(); it.password = pass.text.toString(); it.consumer = consumer.text.toString().trim() }
                // Saving the login is the user's go-ahead for one new attempt (a lock still waits out its 3 hours).
                if (store.cabinetFailure == "login") store.cabinetFailure = null
                val boxes = rows.mapNotNull { (id, r, used) ->
                    val old = l.boxes.firstOrNull { it.id == id }
                    // A box with closed months stays (its charges are history); only its name can change.
                    val n = r.first.text.toString().trim().ifEmpty { if (used && old != null) old.name else return@mapNotNull null }
                    val start = r.second.text.toString().trim().toIntOrNull() ?: return@mapNotNull null
                    val m = (r.third.tag as? String)?.takeIf { runCatching { YearMonth.parse(it) }.isSuccess } ?: return@mapNotNull null
                    Box(id, n, start, m)
                }
                store.ledger = store.ledger.copy(boxes = boxes + store.ledger.boxes.filter { it.technical }, mode = mode)
                show(); if (store.mayTryCabinet()) fetchCabinet(silent = true)
            }
            .setNegativeButton("Скасувати", null).show()
    }
    private var it0: View? = null

    @Deprecated("platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != IMPORT || resultCode != RESULT_OK || uri == null) return
        val msg = try {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val r = ua.wristhub.core.boxes.Restore.apply(store.ledger, ua.wristhub.core.boxes.Restore.parse(text))
            store.ledger = r.ledger
            HubLog.add("бокси: імпорт історії — ${r.added} міс., пропущено ${r.skipped}")
            "Імпортовано ${r.added} міс." + if (r.skipped > 0) " · ${r.skipped} пропущено (уже є живі дані)" else ""
        } catch (e: Exception) { "Не вдалося імпортувати: ${e.message ?: e.javaClass.simpleName}" }
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
        show()
    }

    private companion object { const val IMPORT = 41 }

    /** Odometer-style wheels, one per digit (sub-meters show up to 6 digits). */
    private fun pickReading(initial: Int, allowNone: Boolean, onPick: (Int?) -> Unit) {
        val digits = 6
        val wheels = (0 until digits).map { i ->
            android.widget.NumberPicker(this).apply {
                minValue = 0; maxValue = 9; wrapSelectorWheel = true
                value = (initial / Math.pow(10.0, (digits - 1 - i).toDouble()).toInt()) % 10
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(ui.dp(8), ui.dp(12), ui.dp(8), ui.dp(4))
            wheels.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        val d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Показник, кВт·год")
            .setMessage("Ціла частина з лічильника +1")
            .setView(row)
            .setPositiveButton("Готово") { _, _ -> onPick(wheels.fold(0) { acc, w -> acc * 10 + w.value }) }
            .setNegativeButton("Скасувати", null)
        if (allowNone) d.setNeutralButton("Не подав") { _, _ -> onPick(null) }
        d.show()
    }

    /** Month and year on two wheels. */
    private fun pickMonth(initial: YearMonth, onPick: (YearMonth) -> Unit) {
        val names = arrayOf("січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень")
        val now = YearMonth.now(OutageCalendar.KYIV)
        val m = android.widget.NumberPicker(this).apply { minValue = 1; maxValue = 12; displayedValues = names; value = initial.monthValue; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
        val y = android.widget.NumberPicker(this).apply { minValue = 2018; maxValue = now.year + 1; value = initial.year; wrapSelectorWheel = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Місяць показника")
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4))
                addView(m, LinearLayout.LayoutParams(0, -2, 1.4f)); addView(y, LinearLayout.LayoutParams(0, -2, 1f))
            })
            .setPositiveButton("Готово") { _, _ -> onPick(YearMonth.of(y.value, m.value)) }
            .setNegativeButton("Скасувати", null).show()
    }

    /** PNG table (boxes × months, нараховано · перерахунок · разом) + a short text with the totals → share sheet (Viber). */
    private fun share(year: Int) {
        val l = store.ledger
        val y = Boxes.yearly(l, year)
        if (y.months.isEmpty()) { android.widget.Toast.makeText(this, "За $year ще немає закритих місяців", android.widget.Toast.LENGTH_SHORT).show(); return }
        val shortMonths = listOf("січ", "лют", "бер", "кві", "тра", "чер", "лип", "сер", "вер", "жов", "лис", "гру")
        val nameW = 260; val colW = 150; val sumW = 190; val rowH = 64; val headH = 150
        val w = nameW + colW * y.months.size + sumW * 3 + 40
        val h = headH + rowH * (y.rows.size + 1) + 90
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.parseColor("#14161A"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44f; isFakeBoldText = true }
        c.drawText("Гараж · розподіл за $year", 20f, 64f, p)
        p.textSize = 26f; p.isFakeBoldText = false; p.color = Color.parseColor("#9AA4AF")
        c.drawText("₴ з ПДВ · перерахунок — уточнення за пізні показники · ≈ — оцінка", 20f, 106f, p)
        fun cell(text: String, x: Float, y0: Float, color: Int, bold: Boolean = false, right: Boolean = true) {
            p.color = color; p.isFakeBoldText = bold; p.textSize = 28f; p.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(text, x, y0, p)
        }
        var yy = headH.toFloat()
        val muted = Color.parseColor("#9AA4AF"); val white = Color.WHITE; val accent = Color.parseColor("#FF7A1A")
        cell("Бокс", 20f, yy, muted, right = false)
        y.months.forEachIndexed { i, m -> cell(shortMonths[YearMonth.parse(m).monthValue - 1], (nameW + colW * (i + 1)).toFloat(), yy, muted) }
        val sx = nameW + colW * y.months.size
        cell("нараховано", (sx + sumW).toFloat(), yy, muted); cell("перерахунок", (sx + sumW * 2).toFloat(), yy, muted); cell("разом", (sx + sumW * 3).toFloat(), yy, accent, true)
        fun plain(k: Long) = Money.uah(k).removeSuffix(" ₴")
        y.rows.forEach { r ->
            yy += rowH
            cell(r.box.name, 20f, yy, white, true, right = false)
            r.perMonthKop.forEachIndexed { i, k ->
                val est = r.approx.getOrElse(i) { false }
                cell(k?.let { (if (est) "≈" else "") + plain(it) } ?: "—", (nameW + colW * (i + 1)).toFloat(), yy, if (est) Color.parseColor("#FF9A52") else white)
            }
            cell(plain(r.chargedKop), (sx + sumW).toFloat(), yy, white)
            cell(if (r.adjustKop == 0L) "—" else plain(r.adjustKop), (sx + sumW * 2).toFloat(), yy, if (r.adjustKop > 0) Color.parseColor("#FF9A52") else Color.parseColor("#4CC38A"))
            cell(plain(r.totalKop), (sx + sumW * 3).toFloat(), yy, accent, true)
        }
        yy += rowH
        cell("Разом", 20f, yy, muted, right = false)
        cell(plain(y.rows.sumOf { it.totalKop }), (sx + sumW * 3).toFloat(), yy, accent, true)

        val dir = File(cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "boxes-$year.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(this, "ua.wristhub.files", f)
        val text = "Гараж · розподіл за $year (${y.months.joinToString(", ") { shortMonths[YearMonth.parse(it).monthValue - 1] }}):\n" +
            y.rows.joinToString("\n") { "${it.box.name} — ${Money.uah(it.totalKop)}" + if (it.adjustKop != 0L) " (у т.ч. перерахунок ${Money.uah(it.adjustKop)})" else "" }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Поділитися звітом"))
    }
}
