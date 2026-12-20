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
import ua.wristhub.core.boxes.OpenMonths
import ua.wristhub.core.svitlo.OutageCalendar
import java.io.File
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.UUID

/** Лабораторія «Бокси»: the garage bill split between sub-metered boxes, month by month (the garage as a whole: BoxActivity «Гараж»). */
class BoxesActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: BoxesStore
    private lateinit var body: LinearLayout
    private var month: YearMonth = YearMonth.now(OutageCalendar.KYIV).minusMonths(1) // the bill usually settled is last month's
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.on(this, "boxes")) { // exported for the shortcut: never open past a switched-off Lab feature
            startActivity(Intent(this, MainActivity::class.java)); finish(); return
        }
        ui = Ui(this); window.statusBarColor = ui.bg
        store = BoxesStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(android.widget.ImageView(this@BoxesActivity).apply { setImageResource(R.mipmap.ic_boxes) }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("Бокси", 26f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            // One tap to the garage tab on the month shown here.
            addView(ui.pill("Гараж", false, 12f) { commitFields(); BoxActivity.openGarage(this@BoxesActivity, key) }.apply {
                setCompoundDrawablesRelative(getDrawable(R.mipmap.ic_boxes)!!.apply { setBounds(0, 0, ui.dp(20), ui.dp(20)) }, null, null, null)
                compoundDrawablePadding = ui.dp(2)
            })
            addView(ui.label("?", 22f, ui.muted).apply { setPadding(ui.dp(12), ui.dp(4), ui.dp(4), ui.dp(4)); contentDescription = "Інструкція"; setOnClickListener { SvitloHelpActivity.open(this@BoxesActivity, null, SvitloHelpActivity.TOPIC_BOXES) } })
            addView(ui.label("⚙", 24f, ui.muted).apply { setPadding(ui.dp(12), ui.dp(4), ui.dp(4), ui.dp(4)); setOnClickListener { settings() } })
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        val l = store.ledger
        // Open the oldest month still waiting to be closed, if any.
        l.months.filter { !it.closed }.minByOrNull { YearMonth.parse(it.month) }?.let { month = YearMonth.parse(it.month) }
        // …unless the widget asked for a particular one.
        intent.getStringExtra(EXTRA_MONTH)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }?.let { month = it }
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
            // Tap the month to jump straight to any other one.
            // The colour says the state: green — closed, accent — still open.
            addView(ui.label(name(key) + " ▾", 22f, if (s.closed) ui.ok else ui.accent, bold = true).apply {
                gravity = Gravity.CENTER
                setOnClickListener { commitFields(); pickMonth(month, "Перейти до місяця") { month = it; show() } }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill("›", false) { commitFields(); month = month.plusMonths(1); show() })
        })

        // Disclaimer for the month (restored / estimated readings), only when there is something to say.
        notice = ui.label("", 13f, ui.muted).apply { setPadding(ui.dp(4), ui.dp(6), ui.dp(4), 0); visibility = View.GONE; gravity = Gravity.CENTER }
        body.addView(notice)

        // Total and price
        body.addView(ui.cardBox().apply {
            val fromCabinet = store.cabinet[key]
            addView(LinearLayout(this@BoxesActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.label("Загальне, кВт·год", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                if (!s.closed) addView(ui.label("⟳", 22f, ui.muted).apply { setPadding(ui.dp(12), 0, ui.dp(12), 0); setOnClickListener { fetchCabinet(silent = false) } })
                // kWh is the primary figure of the month: accent colour, larger type.
                if (s.closed) addView(ui.label("${s.totalKwh}", 26f, ui.accent, bold = true))
                else addView(numberField(if (s.totalKwh >= 0) s.totalKwh.toString() else "") { v -> saveFor(k) { it.copy(totalKwh = v ?: -1) } }.apply {
                    setTextColor(ui.accent); textSize = 26f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
            })
            if (!s.closed) addView(ui.label(when {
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
            if (!s.closed) addView(ui.label(if (tarifyPrice(month) != null) "з «Тарифів»: ІІ клас, ${name(key)}" else "у «Тарифах» немає ціни на цей місяць — введи з рахунку", 12f, ui.muted))
            // The month's sum: the bill (or, for a restored month, what the boxes were charged); tap — the garage tab.
            billRow = LinearLayout(this@BoxesActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(10), 0, 0) }
            addView(billRow)
        })

        // One card: per box — reading, kWh, ₴, share of the month and payments; tap a box to record a payment.
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(ui.cardBox().apply { addView(ui.label(if (s.closed) "Нараховано" else "Попередній розрахунок", 15f, ui.muted)); addView(rows) })
        refreshPreview()

        // Chart in three zoom levels — month (split by box) › year (12 months) › all history; swipe ← / → or the pills switch.
        // Units: kWh, ₴ (charges; on year/all one box can be picked to see running charges against payments) or % of kWh.
        body.addView(ui.cardBox().apply {
            val chart = MonthBarsView(this@BoxesActivity)
            val all = monthBars(l)
            val allUah = monthBars(l, money = true)
            val levels = listOf("місяць", "рік", "усе")
            val modeRow = LinearLayout(this@BoxesActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val boxRow = LinearLayout(this@BoxesActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, 0) }
            val title = ui.label("", 15f, ui.muted)
            val money = chartUnit == 1
            val garage = MonthBarsView(this@BoxesActivity)
            fun window(): List<String> = when (chartLevel) {
                1 -> (1..12).map { YearMonth.of(month.year, it).toString() }
                else -> all.map { it.month }
            }
            fun refresh() {
                chart.share = chartUnit == 2
                chart.money = money
                chart.yearLabels = chartLevel == 1
                chart.cumulative = null
                chart.splitPaid = null
                garage.visibility = View.GONE
                when (chartLevel) {
                    0 -> {
                        val m = previewSheet(l)
                        chart.split = l.boxes.filter { !it.technical || (m != null && it.id in m.kop) }
                            .map { b -> Triple(b.name.split(' ').take(2).joinToString(" "), colorOf(l, b),
                                if (money) ((m?.let { Boxes.charge(it, b.id) } ?: 0L) + (m?.adjustments?.filter { it.boxId == b.id }?.sumOf { it.kop } ?: 0L)) / 100f
                                else (m?.kwh?.get(b.id) ?: 0).toFloat()) }
                        if (money) chart.splitPaid = l.boxes.filter { !it.technical || (m != null && it.id in m.kop) }.map { Boxes.paidIn(l, it.id, key) / 100f }
                        title.text = name(key)
                    }
                    else -> {
                        chart.split = null
                        val src = if (money) allUah else all
                        chart.bars = if (chartLevel == 1) window().map { mm -> src.firstOrNull { it.month == mm } ?: MonthBarsView.Bar(mm, emptyList()) } else src
                        title.text = if (chartLevel == 1) "${month.year}" else "уся історія"
                        val b = l.boxes.firstOrNull { it.id == chartBox }
                        if (money) {
                            // Running totals from the very start of the history; the year view only narrows the window.
                            val preview = if (sheet(l).closed) null else previewSheet(l)
                            val last = (l.months.filter { it.closed }.map { it.month } + listOfNotNull(preview?.month)).maxOrNull()
                            val months = window().filter { last != null && it <= last && it >= (all.firstOrNull()?.month ?: it) }
                            val forecast = preview != null && months.lastOrNull() == preview.month
                            if (b != null) {
                                val run = Boxes.running(l, b.id, months, preview)
                                chart.cumulative = MonthBarsView.Cumulative(months, run.map { it.chargedKop / 100f }, run.map { it.paidKop / 100f },
                                    colorOf(l, b), forecast, fromZero = chartLevel == 2)
                            } else if (months.isNotEmpty()) {
                                // Second row: the whole garage — every box and the technical charges against all payments.
                                val runs = l.boxes.map { Boxes.running(l, it.id, months, preview) }
                                garage.cumulative = MonthBarsView.Cumulative(months, months.indices.map { i -> runs.sumOf { it[i].chargedKop } / 100f },
                                    months.indices.map { i -> runs.sumOf { it[i].paidKop } / 100f }, Color.parseColor("#4FD1E0"), forecast, fromZero = chartLevel == 2, title = "гараж")
                                garage.yearLabels = chartLevel == 1
                                garage.highlight = key
                                garage.visibility = View.VISIBLE
                            }
                        }
                    }
                }
            }
            fun renderModes() {
                modeRow.removeAllViews()
                modeRow.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
                levels.forEachIndexed { i, t -> modeRow.addView(ui.pill(t, chartLevel == i, 12f) { chartLevel = i; refresh(); renderModes() }) }
                val units = if (chartLevel > 0) listOf("кВт", "₴", "%") else listOf("кВт", "₴")
                modeRow.addView(ui.pill(units[chartUnit.coerceAtMost(units.size - 1)], false, 12f) {
                    chartUnit = (chartUnit.coerceAtMost(units.size - 1) + 1) % units.size; show()
                }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(8) })
                boxRow.removeAllViews()
                boxRow.visibility = if (money && chartLevel > 0) View.VISIBLE else View.GONE
                if (money && chartLevel > 0) {
                    boxRow.addView(ui.pill("усі", chartBox == null, 12f) { chartBox = null; refresh(); renderModes() })
                    l.boxes.filter { !it.technical }.forEach { b ->
                        val label = android.text.SpannableString("●\u00A0" + (Regex("\\d+").find(b.name)?.value ?: b.name.take(3)))
                        label.setSpan(android.text.style.ForegroundColorSpan(colorOf(l, b)), 0, 1, 0)
                        boxRow.addView(ui.pill("", chartBox == b.id, 12f) { chartBox = if (chartBox == b.id) null else b.id; refresh(); renderModes() }.apply { text = label },
                            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(4) })
                    }
                    chartBox?.let { id -> boxRow.addView(ui.pill("›", false, 12f) { BoxActivity.open(this@BoxesActivity, id, key) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(4) }) }
                }
            }
            if (chartUnit == 2 && chartLevel == 0) chartUnit = 0
            renderModes(); refresh()
            addView(modeRow)
            addView(boxRow)
            chart.highlight = key
            chart.onTap = { m -> commitFields(); month = YearMonth.parse(m); show() }
            chart.onSwipe = { dir -> val n = (chartLevel + dir).coerceIn(0, 2); if (n != chartLevel) { chartLevel = n; if (chartUnit == 2 && n == 0) chartUnit = 0; refresh(); renderModes() } }
            addView(chart, LinearLayout.LayoutParams(-1, ui.dp(190)))
            garage.onTap = chart.onTap
            addView(garage, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(10) })
            addView(ui.label("", 12f, ui.muted).apply { text = legend(l); setPadding(0, ui.dp(6), 0, 0) })
        })

        if (!s.closed) body.addView(ui.pill("Закрити місяць", true) { closeMonth() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } })
        else if (l.months.filter { it.closed }.maxByOrNull { it.month }?.month == key)
            body.addView(ui.pill("Скасувати закриття", false, 14f) { reopen() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } })
    }

    private var rows: LinearLayout? = null
    private var billRow: LinearLayout? = null
    private var notice: android.widget.TextView? = null
    private var chartLevel = 0 // 0 month, 1 year, 2 all history
    private var chartUnit = 0 // 0 kWh, 1 ₴, 2 % of kWh
    private var chartBox: String? = null // ₴ on year/all: one box's running charges vs payments

    private fun colorOf(l: Ledger, b: Box): Int = BoxPalette.of(l, b)

    /** «● Бокс 1  ● Бокс 2 …» with coloured dots. */
    private fun legend(l: Ledger): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        l.boxes.filter { !it.technical || l.months.any { m -> it.id in m.kop } }.forEach { b ->
            val st = sb.length; sb.append("●\u00A0")
            sb.setSpan(android.text.style.ForegroundColorSpan(colorOf(l, b)), st, st + 1, 0)
            sb.append(b.name.replace(' ', '\u00A0')).append("   ")
        }
        return sb
    }

    /** Closed months plus this month's preview, as stacked kWh (or ₴ with corrections) per box. */
    private fun monthBars(l: Ledger, money: Boolean = false): List<MonthBarsView.Bar> {
        val sheets = l.months.filter { it.closed }.toMutableList()
        previewSheet(l)?.let { p -> sheets.removeAll { it.month == p.month }; sheets += p }
        return sheets.sortedBy { it.month }.map { m -> MonthBarsView.Bar(m.month, l.boxes.map { b -> colorOf(l, b) to
            if (money) (Boxes.charge(m, b.id) + m.adjustments.filter { it.boxId == b.id }.sumOf { it.kop }) / 100f else (m.kwh[b.id] ?: 0).toFloat() }) }
    }

    /** What closing this month would give (null when it can't be computed yet). */
    private fun previewSheet(l: Ledger): MonthSheet? {
        val s = sheet(l)
        if (s.closed) return s
        if (s.totalKwh < 0 || Boxes.problems(l.copy(months = (l.months.filter { it.month != key } + s)), key).isNotEmpty()) return null
        return Boxes.close(l.copy(months = (l.months.filter { it.month != key } + s).sortedBy { it.month }), key).months.first { it.month == key }
    }

    /** Per box: name and ₴; under it the reading, kWh, share of the month and what was paid in it. */
    private fun refreshPreview() {
        val box = rows ?: return
        box.removeAllViews()
        val l = store.ledger
        val s = sheet(l)
        val k = key
        val result = previewSheet(l)
        val problems = if (result != null) emptyList() else if (s.totalKwh < 0) listOf("загальне споживання не задано") else Boxes.problems(l.copy(months = (l.months.filter { it.month != key } + s)), key)
        val sum = result?.let { r -> r.kop.values.sum() + r.adjustments.sumOf { it.kop } } ?: 0L
        l.boxes.filter { !it.technical || (result != null && it.id in result.kop) }.forEach { b ->
            val adj = result?.adjustments?.filter { it.boxId == b.id }?.sumOf { it.kop } ?: 0L
            val kop = result?.let { Boxes.charge(it, b.id) + adj }
            val est = result != null && (b.id in result.estimated || b.id in result.approx)
            val tKwh = result?.techKwh?.get(b.id) ?: 0
            val kwhTotal = result?.kwh?.get(b.id)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(6))
                // Line 1: dot, name, sum.
                addView(LinearLayout(this@BoxesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(View(this@BoxesActivity).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(colorOf(l, b)) } },
                        LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply { rightMargin = ui.dp(8) })
                    addView(ui.label(if (b.technical) "Технічне" else b.name + " ›", 16f, bold = true).apply {
                        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        if (!b.technical) setOnClickListener { commitFields(); BoxActivity.open(this@BoxesActivity, b.id, key) } // the box screen
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(kop?.let { (if (est) "≈ " else "") + Money.uah(it) } ?: "—", 16f, if (est) ui.warn else ui.text, bold = true).apply { fontFeatureSettings = "tnum" })
                })
                fun sub(left: List<View>, right: String?) = addView(LinearLayout(this@BoxesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(ui.dp(18), ui.dp(3), 0, 0)
                    left.forEach { addView(it) }
                    addView(View(this@BoxesActivity), LinearLayout.LayoutParams(0, 1, 1f))
                    right?.let { addView(ui.label(it, 11.5f, ui.muted).apply { fontFeatureSettings = "tnum"; setPadding(ui.dp(8), 0, 0, 0) }) }
                })
                val share = if (result != null && sum > 0) "${Math.round((kop ?: 0L) * 100.0 / sum)}%" else null
                val kwhText = kwhTotal?.let { kw -> if (!b.technical && tKwh != 0) "${kw - tKwh}(+$tKwh)* кВт·год" else "$kw кВт·год" }
                if (!b.technical) {
                    // Line 2: the reading and the kWh it gives; the share of the month's sum under the sum.
                    val r = s.readings[b.id]
                    val reading = if (s.closed) ui.label("пок. " + (r?.toString() ?: "не подав"), 13f, if (r == null) ui.warn else ui.text)
                        else ui.pill(r?.toString() ?: "не подав", r != null, 13f) { commitFields(); boxDialog(b) }.apply { minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0; setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4)) }
                    sub(listOfNotNull(reading, kwhText?.let { ui.label("  $it", 13f, ui.muted).apply { fontFeatureSettings = "tnum" } }), share)
                    // Line 3: the payment; the technical part of the sum, small, on the right.
                    val paid = Boxes.paidIn(l, b.id, k)
                    sub(listOf(ui.label(if (paid > 0) "опл. ${Money.uah(paid)}" else "опл. —", 13f, if (paid > 0) ui.ok else ui.muted)),
                        result?.techKop?.get(b.id)?.takeIf { it != 0L }?.let { "тех. " + Money.uah(it).removeSuffix(" ₴") })
                } else {
                    val left = mutableListOf<String>()
                    kwhText?.let { left += it }
                    left += if ((result?.kwh?.get(b.id) ?: 0) > 0) "втрати, штрафи" else "штрафи, послуги"
                    val on = l.boxes.filter { !it.technical && (result?.techAssign?.get(it.id) ?: 0L) > 0 }
                    if (on.isNotEmpty()) left += "на " + on.joinToString(", ") { boxShort(it) }
                    else if ((result?.kop?.get(b.id) ?: 0L) > 0) left += "нікому не призначено"
                    sub(listOf(ui.label(left.joinToString(" · "), 13f, ui.muted).apply { maxLines = 2 }), share)
                }
                result?.techAssign?.get(b.id)?.takeIf { it > 0 && !b.technical }?.let { f ->
                    addView(ui.label("у т.ч. штрафи й послуги ${Money.uah(f)}", 12f, ui.warn).apply { setPadding(ui.dp(18), ui.dp(2), 0, 0) })
                }
                if (b.technical && (result?.kop?.get(b.id) ?: 0L) > 0)
                    addView(ui.label("усього ${Money.uah(result!!.kop[b.id]!!)} · тап — на які бокси падає", 12f, ui.muted).apply { setPadding(ui.dp(18), ui.dp(2), 0, 0) })
                if (adj != 0L) addView(ui.label("у т.ч. перерахунок ${Money.uah(adj)}", 12f, if (adj > 0) ui.warn else ui.ok).apply { setPadding(ui.dp(18), 0, 0, 0) })
                if (!b.technical) setOnClickListener { commitFields(); boxDialog(b) }
                else if (result != null && s.closed && (result.kop[b.id] ?: 0L) > 0) setOnClickListener { techDialog() }
            }
            box.addView(row)
        }
        if (problems.isNotEmpty()) box.addView(ui.label(problems.joinToString("\n"), 13f, ui.warn).apply { setPadding(0, ui.dp(6), 0, 0) })
        result?.adjustments?.map { it.note }?.distinct()?.forEach { box.addView(ui.label(it, 12f, ui.muted)) }
        box.addView(ui.label((if (result?.techKwh?.values?.any { it != 0 } == true) "* (+N) — ${if (s.closed) "технічне" else "очікуване технічне"}: частка втрат лічильника, уже в сумі · " else "") +
            "% — частка суми місяця · тап по боксу — показник і оплата", 12f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
        renderBill(result)
    }

    /** «Рахунок» (or «Разом» for a restored month) in the first card; tap — the garage tab on this month. */
    private fun renderBill(r: MonthSheet?) {
        val holder = billRow ?: return
        holder.removeAllViews()
        val s = sheet(store.ledger)
        val (title, sum) = when {
            r?.restored == true -> "Разом" to Money.uah(r.kop.values.sum())
            s.totalKwh >= 0 && s.priceKopVat > 0 -> "Рахунок" to Money.uah(Money.bill(s.totalKwh, s.priceKopVat))
            else -> "Рахунок" to "—"
        }
        holder.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("$title ›", 15f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.label(sum, 18f, bold = true).apply { fontFeatureSettings = "tnum" })
            setOnClickListener { commitFields(); BoxActivity.openGarage(this@BoxesActivity, key) }
        })
        renderNotice(r)
    }

    /** One line under the month switcher: how this month's figures came about; hidden when there is nothing to say. */
    private fun renderNotice(r: MonthSheet?) {
        val v = notice ?: return
        val l = store.ledger
        fun names(ids: Set<String>) = l.boxes.filter { it.id in ids }.joinToString(", ") { boxShort(it) }
        val text = when {
            r?.restored == true -> "Відновлено з фото лічильників" + if (r.approx.isNotEmpty()) " · ≈ оцінка між фото: ${names(r.approx)}" else ""
            r != null && r.estimated.isNotEmpty() -> "≈ не подали показник, оцінка: ${names(r.estimated)}"
            else -> null
        }
        v.text = text.orEmpty(); v.visibility = if (text == null) View.GONE else View.VISIBLE
        v.setTextColor(if (r?.restored == true) ui.muted else ui.warn)
    }

    private fun boxShort(b: Box) = Regex("\\d+").find(b.name)?.value?.let { "Б$it" } ?: b.name

    /** Fines and services of a closed month: which boxes carry them (split equally); none ticked — they stay technical. */
    private fun techDialog() {
        val l = store.ledger
        val m = l.months.firstOrNull { it.month == key && it.closed } ?: return
        val tech = l.boxes.firstOrNull { it.technical } ?: return
        val regular = l.boxes.filter { !it.technical }
        val checked = regular.map { (m.techAssign[it.id] ?: 0L) > 0 }.toBooleanArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Штрафи й послуги · ${name(key)} · ${Money.uah(m.kop[tech.id] ?: 0L)}")
            .setMultiChoiceItems(regular.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Зберегти") { _, _ ->
                store.ledger = Boxes.assignTech(store.ledger, key, regular.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()); show()
            }
            .setNegativeButton("Скасувати", null)
            .showStyled()
    }

    /**
     * One form per box and month: the reading (open month: odometer wheels from the previous reading, live difference, «не подав»)
     * and the payments (amount, date, note; this month's payments listed, tap to remove).
     */
    private fun boxDialog(b: Box) {
        val l = store.ledger
        val s = sheet(l)
        val k = key
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(4)); setBackgroundColor(ui.card) }
        fun section(t: String) = ui.label(t, 13f, ui.muted).apply { setPadding(0, ui.dp(14), 0, ui.dp(2)) }

        // Reading
        val prev = Boxes.lastReading(l, b.id, k).second
        var none = !s.closed && s.readings.containsKey(b.id) && s.readings[b.id] == null
        val noneAtStart = none
        var wheels: Pair<View, () -> Int>? = null
        v.addView(section("Показник, кВт·год · попередній $prev (${name(Boxes.lastReading(l, b.id, k).first)})"))
        if (s.closed) {
            v.addView(ui.label(s.readings[b.id]?.let { "$it · +${it - prev} кВт·год" } ?: "не подав", 16f, bold = true))
        } else {
            val w = readingWheels(s.readings[b.id] ?: prev, prev)
            wheels = w
            val noneBtn = android.widget.CheckBox(this).apply { text = "не подав"; setTextColor(ui.text); isChecked = none }
            w.first.alpha = if (none) 0.35f else 1f
            noneBtn.setOnCheckedChangeListener { _, c -> none = c; w.first.alpha = if (c) 0.35f else 1f }
            v.addView(w.first); v.addView(noneBtn)
            v.addView(ui.label("Ціла частина з лічильника +1", 12f, ui.muted))
        }

        // Payment
        val bal = Boxes.balance(l, b.id, k)
        v.addView(section("Оплата · баланс на кінець ${name(k)}: " + when { bal > 0 -> "борг ${Money.uah(bal)}"; bal < 0 -> "переплата ${Money.uah(-bal)}"; else -> "0" }))
        fun input(hint: String, type: Int, text: String = "") = EditText(this).apply {
            setText(text); this.hint = hint; inputType = type; setTextColor(ui.text); setHintTextColor(ui.muted)
            background = ui.round(ui.field, 10); setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
        }
        val today = java.time.LocalDate.now(OutageCalendar.KYIV)
        val amount = input("Сума, ₴ (порожньо — без оплати)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val date = input("Дата РРРР-ММ-ДД", InputType.TYPE_CLASS_DATETIME, (if (YearMonth.from(today) == month) today else month.atEndOfMonth()).toString())
        val note = input("Примітка (необов'язково)", InputType.TYPE_CLASS_TEXT)
        listOf(amount, date, note).forEach { v.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) }) }
        var dlg: AlertDialog? = null
        val mine = l.payments.filter { it.boxId == b.id && it.date.startsWith("$k-") }
        if (mine.isNotEmpty()) v.addView(section("Оплати цього місяця (тап — видалити)"))
        mine.forEach { p ->
            v.addView(ui.label("${p.date} · ${Money.uah(p.kop)}" + if (p.note.isNotBlank()) " · ${p.note}" else "", 14f).apply {
                setPadding(0, ui.dp(6), 0, ui.dp(6))
                setOnClickListener { store.ledger = Boxes.removePayment(store.ledger, p); dlg?.dismiss(); show() }
            })
        }

        dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("${b.name} · ${name(k)}")
            .setView(android.widget.ScrollView(this).apply { addView(v) })
            .setPositiveButton("Зберегти") { _, _ ->
                val raw = amount.text.toString().trim()
                val uah = raw.replace(',', '.').toBigDecimalOrNull()
                val d = runCatching { java.time.LocalDate.parse(date.text.toString().trim()) }.getOrNull()
                if (raw.isNotEmpty() && (uah == null || uah.signum() <= 0 || d == null)) {
                    android.widget.Toast.makeText(this, "Оплату не збережено: вкажи суму й дату РРРР-ММ-ДД", android.widget.Toast.LENGTH_LONG).show()
                } else if (uah != null && d != null) {
                    store.ledger = Boxes.addPayment(store.ledger, ua.wristhub.core.boxes.Payment(b.id, d.toString(), uah.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong(), note.text.toString().trim()))
                }
                // The reading is saved only when touched: a payment alone must not record «спожив 0».
                wheels?.let { w ->
                    val touched = none != noneAtStart || w.second() != (s.readings[b.id] ?: prev)
                    if (touched || s.readings.containsKey(b.id)) saveFor(k) { it.copy(readings = it.readings + (b.id to if (none) null else w.second())) }
                }
                show()
            }
            .setNegativeButton("Скасувати", null).showStyled()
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
            .setNegativeButton("Скасувати", null).showStyled()
    }

    /** Undo the latest close (a typo): core restores exactly what that close resolved in missed months. */
    private fun reopen() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Скасувати закриття ${name(key)}?")
            .setPositiveButton("Так") { _, _ -> store.ledger = Boxes.reopen(store.ledger, key); show() }
            .setNegativeButton("Ні", null).showStyled()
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
                    // Replace only an empty total or the cabinet's own earlier value — never one typed by hand.
                    store.ledger = OpenMonths.applyCabinet(store.ledger, previous, m)
                    BoxesWidget.updateAll(this)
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
        box.addView(ui.label("Втрати лічильників, кВт·год на добу — поки не всі подали, очікувані втрати місяця діляться порівну як «технічне»", 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) })
        val loss = field(if (l.lossKwhPerDay > 0) "%.3f".format(java.util.Locale.ROOT, l.lossKwhPerDay) else "", "0 — не враховувати", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        box.addView(loss)

        box.addView(ui.label("Бокси: назва; під нею — початковий показник і місяць, коли його знято (РРРР-ММ)", 13f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) })
        val rows = mutableListOf<Triple<String, Triple<EditText, EditText, EditText>, Boolean>>()
        // The box rows live in their own list, so «+ бокс» appends right under the last box (not under the import below).
        val boxesHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(boxesHolder)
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
            boxesHolder.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(r.first, LinearLayout.LayoutParams(-1, -2))
                addView(LinearLayout(this@BoxesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(r.second, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
                    addView(r.third, LinearLayout.LayoutParams(0, -2, 1f))
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(18) })
        }
        l.boxes.filter { !it.technical }.forEach { addRow(it) }
        box.addView(ui.pill("+ бокс", false, 13f) { addRow(null); rows.last().second.first.requestFocus() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) })

        box.addView(ui.label("Відновлена історія: файл JSON з розрахунку минулих місяців. Повторний імпорт замінює лише відновлені місяці.", 13f, ui.muted).apply { setPadding(0, ui.dp(16), 0, ui.dp(4)) })
        getSystemService(android.content.pm.ShortcutManager::class.java)?.takeIf { it.isRequestPinShortcutSupported }?.let { sm ->
            box.addView(ui.pill("Ярлик на робочий стіл", false, 13f) {
                sm.requestPinShortcut(android.content.pm.ShortcutInfo.Builder(this, "boxes-pin")
                    .setShortLabel("Бокси").setIcon(android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_boxes))
                    .setIntent(Intent(this, BoxesActivity::class.java).setAction(ACTION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    .build(), null)
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } })
        }
        backup.keptOn()?.let { d -> box.addView(ui.pill("Повернути дані до імпорту ($d)", false, 13f) { backup.undo() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) }) }
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ui.pill("Експорт…", false, 13f) { backup.export() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill("Імпорт…", false, 13f) { backup.import() }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        box.addView(ui.label("Експорт — уся історія «Боксів» одним файлом (без даних входу в кабінет): збережи на Google Диск і відкрий на іншому телефоні через «Імпорт».", 12f, ui.muted).apply { setPadding(0, ui.dp(4), 0, 0) })
        box.addView(ui.pill("Імпорт відновленої історії…", false, 13f) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, IMPORT)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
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
                val rate = loss.text.toString().trim().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
                store.ledger = store.ledger.copy(boxes = boxes + store.ledger.boxes.filter { it.technical }, mode = mode, lossKwhPerDay = rate)
                show(); if (store.mayTryCabinet()) fetchCabinet(silent = true)
            }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    @Deprecated("platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (backup.onResult(requestCode, resultCode, data)) return
        val uri = data?.data
        if (requestCode != IMPORT || resultCode != RESULT_OK || uri == null) return
        val msg = try {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val r = ua.wristhub.core.boxes.Restore.apply(store.ledger, ua.wristhub.core.boxes.Restore.parse(text))
            store.ledger = r.ledger
            HubLog.add("бокси: імпорт історії — ${r.added} міс., пропущено ${r.skipped}")
            "Імпортовано ${r.added} міс." + (if (r.payments > 0) " · ${r.payments} оплат" else "") + if (r.skipped > 0) " · ${r.skipped} пропущено (уже є живі дані)" else ""
        } catch (e: Exception) { "Не вдалося імпортувати: ${e.message ?: e.javaClass.simpleName}" }
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
        show()
    }

    /** Backup of the whole ledger and cabinet totals (never the cabinet login) through the file picker. */
    private val backup by lazy {
        BackupFlow(this, "boxes", "boxes", 1,
            current = { ua.wristhub.core.Backup.wrap("boxes", 1, ua.wristhub.core.Backup.boxesBody(store.ledger, store.cabinet)) },
            describe = { r -> ua.wristhub.core.Backup.boxesFrom(r.body)?.let { (l, _) ->
                "${l.boxes.count { !it.technical }} боксів, ${l.months.size} місяців, ${l.payments.size} оплат" +
                    (l.months.maxOfOrNull { it.month }?.let { " · останній ${name(it)}" } ?: "") } },
            replace = { r -> ua.wristhub.core.Backup.boxesFrom(r.body)?.let { (l, cab) -> store.ledger = l; store.cabinet = cab }; show(); BoxesWidget.updateAll(this) },
            restore = { text -> (ua.wristhub.core.Backup.unwrap(text, "boxes", 1) as? ua.wristhub.core.Backup.Result.Ok)?.let { ok ->
                ua.wristhub.core.Backup.boxesFrom(ok.body)?.let { (l, cab) -> store.ledger = l; store.cabinet = cab } }; show(); BoxesWidget.updateAll(this) },
        )
    }

    companion object { private const val IMPORT = 41; const val ACTION = "ua.wristhub.BOXES"; const val EXTRA_MONTH = "month" }

    override fun onPause() {
        super.onPause()
        BoxesWidget.updateAll(this) // the month may have been filled in or closed here
    }

    /** Odometer-style wheels, one per digit (sub-meters show up to 6 digits). */
    /** Odometer wheels at [initial]: rolling a wheel past 9 carries into the next; the difference from [previous] shows live. */
    private fun readingWheels(initial: Int, previous: Int?): Pair<View, () -> Int> {
        val digits = 6
        val diff = ui.label("", 16f, ui.text, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(6), 0, 0) }
        lateinit var wheels: List<android.widget.NumberPicker>
        fun value() = wheels.fold(0) { acc, w -> acc * 10 + w.value }
        fun showDiff() {
            if (previous == null) { diff.text = ""; return }
            val d = value() - previous
            diff.text = "${value()} · " + (if (d >= 0) "+$d" else "$d") + " кВт·год"
            diff.setTextColor(if (d < 0) ui.warn else ui.text)
        }
        fun carry(i: Int, step: Int) {
            if (i < 0) return
            val w = wheels[i]
            val nv = w.value + step
            w.value = (nv + 10) % 10
            if (nv > 9) carry(i - 1, 1) else if (nv < 0) carry(i - 1, -1)
        }
        wheels = (0 until digits).map { i ->
            android.widget.NumberPicker(this).apply {
                minValue = 0; maxValue = 9; wrapSelectorWheel = true
                value = (initial / Math.pow(10.0, (digits - 1 - i).toDouble()).toInt()) % 10
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setOnValueChangedListener { _, old, new ->
                    if (old == 9 && new == 0) carry(i - 1, 1) else if (old == 0 && new == 9) carry(i - 1, -1)
                    showDiff()
                }
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(diff)
            addView(LinearLayout(this@BoxesActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0)
                wheels.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
            })
        }
        showDiff()
        return box to { value() }
    }

    /** A reading on its own (settings: a box's start reading). */
    private fun pickReading(initial: Int, allowNone: Boolean, previous: Int? = null, onPick: (Int?) -> Unit) {
        val (view, value) = readingWheels(initial, previous)
        val d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Показник, кВт·год")
            .setMessage("Ціла частина з лічильника +1")
            .setView(LinearLayout(this).apply { setPadding(ui.dp(8), 0, ui.dp(8), 0); addView(view, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Готово") { _, _ -> onPick(value()) }
            .setNegativeButton("Скасувати", null)
        if (allowNone) d.setNeutralButton("Не подав") { _, _ -> onPick(null) }
        d.showStyled()
    }

    /** Month and year on two wheels. */
    private fun pickMonth(initial: YearMonth, title: String = "Місяць показника", onPick: (YearMonth) -> Unit) {
        val names = arrayOf("січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень")
        val now = YearMonth.now(OutageCalendar.KYIV)
        val m = android.widget.NumberPicker(this).apply { minValue = 1; maxValue = 12; displayedValues = names; value = initial.monthValue; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
        val y = android.widget.NumberPicker(this).apply { minValue = 2018; maxValue = now.year + 1; value = initial.year; wrapSelectorWheel = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4))
                addView(m, LinearLayout.LayoutParams(0, -2, 1.4f)); addView(y, LinearLayout.LayoutParams(0, -2, 1f))
            })
            .setPositiveButton("Готово") { _, _ -> onPick(YearMonth.of(y.value, m.value)) }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    /** PNG report: months chart + per-box table (kWh · % · нараховано · перерахунок · оплачено · баланс) and a short text → «Поділитися». */
}
