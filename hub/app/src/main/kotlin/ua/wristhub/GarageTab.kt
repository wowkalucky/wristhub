package ua.wristhub

import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import java.time.YearMonth
import ua.wristhub.core.boxes.Boxes
import ua.wristhub.core.boxes.GarageRow
import ua.wristhub.core.boxes.Ledger
import ua.wristhub.core.boxes.Money
import ua.wristhub.core.svitlo.OutageCalendar

/**
 * «Гараж» tab of the box screen: the whole garage over a month / year / all history — charts, all payments, month-by-month
 * reconciliation (kWh against the cabinet, charges, payments, running balance against the supplier's receipt) and every
 * box over the period. The same view, without controls and private notes, is the picture to share.
 */

/** Every month from the first sheet (or the earliest box start) to the last sheet / previous month. */
internal fun BoxActivity.garageHistory(l: Ledger): List<String> {
    val first = (l.months.map { it.month } + l.boxes.filter { !it.technical }.map { it.startMonth }).minOrNull() ?: return emptyList()
    val last = (l.months.map { it.month } + YearMonth.now(OutageCalendar.KYIV).minusMonths(1).toString()).maxOrNull()!!
    val out = mutableListOf<String>(); var m = YearMonth.parse(first)
    while (m <= YearMonth.parse(last)) { out += m.toString(); m = m.plusMonths(1) }
    return out
}

internal fun BoxActivity.renderGarage(body: LinearLayout, report: Boolean) {
    val l = store.ledger
    val pv = preview(l)
    val all = garageHistory(l)
    if (all.isEmpty()) { body.addView(ui.label("Ще немає місяців.", 15f, ui.muted)); return }
    if (month.toString() !in all) month = YearMonth.parse(all.last())
    val win = window(all)
    val inUah = money
    val cabinet = store.cabinet
    val everything = Boxes.garage(l, all, cabinet, pv)
    val rows = everything.filter { it.month in win }
    val now = Boxes.garageBalance(l, all.last(), pv) // includes payments in months with no sheet yet
    val receipt = everything.lastOrNull { it.deltaKop != null }
    val period = when (level) { 0 -> name(month.toString()); 1 -> "${month.year} рік"; else -> "уся історія" }
    val title = when (level) { 0 -> short(month.toString()); 1 -> "${month.year}"; else -> "уся історія" }
    fun receiptLine(r: GarageRow) = "за квитанцією ${short(r.month)}: ${balanceText(r.supplierBalanceKop!!)}" +
        if (r.deltaKop != 0L) " · Δ ${Money.uah(r.deltaKop!!)}" else " · збігається"

    // Header.
    if (report) {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(this@renderGarage).apply { setImageResource(R.mipmap.ic_boxes) }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(8) })
            addView(ui.label("Гараж", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            // A single month: the widget's ring — which boxes' kWh is distributed (green) and which is not (accent).
            if (level == 0) addView(android.widget.ImageView(this@renderGarage).apply {
                setImageBitmap(BoxesWidget.ring(ui.dp(104), ua.wristhub.core.boxes.OpenMonths.distribution(l, cabinet, month.toString())))
            }, LinearLayout.LayoutParams(ui.dp(104), ui.dp(104)))
        })
        val end = rows.lastOrNull()
        body.addView(ui.label("Звірка · $period", 14f, ui.muted).apply { setPadding(0, ui.dp(4), 0, 0) })
        end?.let { body.addView(ui.label("на кінець періоду: ${balanceText(it.balanceKop)}", 15f, balanceColor(it.balanceKop), bold = true).apply { setPadding(0, ui.dp(4), 0, 0) }) }
        rows.lastOrNull { it.supplierBalanceKop != null && !it.forecast }?.let { body.addView(ui.label(receiptLine(it), 14f, if (it.deltaKop == 0L) ui.ok else ui.warn)) }
    } else {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(12), 0); setOnClickListener { finish() } })
            addView(android.widget.ImageView(this@renderGarage).apply { setImageResource(R.mipmap.ic_boxes) }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(8) })
            addView(ui.label("Гараж", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(shareIcon { share("гараж", "garage", "Гараж · $period · ${balanceText(rows.lastOrNull()?.balanceKop ?: now)}") })
        })
        body.addView(ui.label(balanceText(now) + " · зараз", 15f, balanceColor(now), bold = true).apply { setPadding(ui.dp(40), ui.dp(2), 0, 0) })
        receipt?.takeIf { it.deltaKop != 0L }?.let { body.addView(ui.label(receiptLine(it), 13f, ui.warn).apply { setPadding(ui.dp(40), ui.dp(2), 0, 0) }) }
        body.addView(android.view.View(this), LinearLayout.LayoutParams(1, ui.dp(8)))
        body.addView(tabs(l))
    }

    // Charts.
    val sheets = (l.months.filter { it.closed } + listOfNotNull(pv)).filter { it.month in win }.sortedBy { it.month }
    val regular = l.boxes.filter { !it.technical }
    body.addView(ui.cardBox().apply {
        if (report) addView(ui.label(if (inUah) "₴ з ПДВ" else "кВт·год", 13f, ui.muted))
        else addView(LinearLayout(this@renderGarage).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            if (level < 2) addView(ui.label("‹", 22f, ui.muted).apply { setPadding(0, 0, ui.dp(8), 0); setOnClickListener { step(-1, all) } })
            addView(ui.label(title, 15f, ui.muted).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
            if (level < 2) addView(ui.label("›", 22f, ui.muted).apply { setPadding(ui.dp(8), 0, ui.dp(8), 0); setOnClickListener { step(1, all) } })
            listOf("місяць", "рік", "усе").forEachIndexed { i, t -> addView(ui.pill(t, level == i, 12f) { level = i; show() }) }
            addView(ui.pill(if (inUah) "₴" else "кВт", false, 12f) { money = !money; show() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(6) })
        })
        val swipe: (Int) -> Unit = { dir -> val n = (level + dir).coerceIn(0, 2); if (n != level) { level = n; show() } }
        if (level == 0) {
            val r = rows.singleOrNull()
            val sh = sheets.singleOrNull()
            val parts = when {
                r == null || sh == null -> emptyList()
                inUah -> listOf(Triple("рахунок", Color.parseColor("#FFA226"), r.billKop / 100f), Triple("штрафи", ui.warn, r.feesKop / 100f),
                    Triple("нараховано", Color.parseColor("#4FD1E0"), r.chargedKop / 100f), Triple("оплачено", Color.WHITE, r.paidKop / 100f))
                else -> regular.map { b -> Triple(b.name, BoxPalette.of(l, b), ((sh.kwh[b.id] ?: 0) - (sh.techKwh[b.id] ?: 0)).toFloat()) } +
                    Triple("технічне", BoxPalette.tech, r.techKwh.toFloat())
            }.filter { it.third != 0f || it.first == "оплачено" }
            if (parts.isEmpty()) addView(ui.label("Цей місяць ще не розраховано.", 14f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
            else addView(MonthBarsView(this@renderGarage).apply { this.money = inUah; if (inUah) splitPaid = emptyList(); split = parts; onSwipe = swipe },
                LinearLayout.LayoutParams(-1, ui.dp(30 * parts.size + 4)).apply { topMargin = ui.dp(8) })
        } else {
            addView(MonthBarsView(this@renderGarage).apply {
                bars = sheets.map { m -> MonthBarsView.Bar(m.month, l.boxes.map { b -> BoxPalette.of(l, b) to
                    if (inUah) (Boxes.charge(m, b.id) + m.adjustments.filter { it.boxId == b.id }.sumOf { it.kop }) / 100f else (m.kwh[b.id] ?: 0).toFloat() }) }
                yearLabels = level == 1; highlight = month.toString()
                onTap = { m -> month = YearMonth.parse(m); level = 0; show() }; onSwipe = swipe
            }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(8) })
            if (inUah && rows.isNotEmpty()) {
                // Running «нараховано ↔ оплачено» of the whole garage: paid so far + balance = charged so far.
                val paid = rows.map { r -> l.payments.filter { YearMonth.parse(it.date.take(7)) <= YearMonth.parse(r.month) }.sumOf { it.kop } }
                addView(MonthBarsView(this@renderGarage).apply {
                    cumulative = MonthBarsView.Cumulative(rows.map { it.month }, rows.mapIndexed { i, r -> (r.balanceKop + paid[i]) / 100f }, paid.map { it / 100f },
                        Color.parseColor("#4FD1E0"), rows.last().forecast, fromZero = level == 2, title = "гараж")
                    yearLabels = level == 1; highlight = month.toString()
                    onTap = { m -> month = YearMonth.parse(m); level = 0; show() }; onSwipe = swipe
                }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(10) })
            }
        }
    })

    // All payments.
    val days = Boxes.paymentDays(l)
    val payments = l.payments.filter { p -> win.any { p.date.startsWith(it) } }.sortedBy { it.date }
    // «Бокс N» only: the picture goes to neighbours and the supplier, so no personal names from box titles.
    fun boxName(id: String) = l.boxes.firstOrNull { it.id == id }?.name?.let { n -> Regex("\\d+").find(n)?.let { "Бокс ${it.value}" } ?: n } ?: "?"
    body.addView(ui.cardBox().apply {
        addView(ui.label("Оплати · ${Money.uah(payments.sumOf { it.kop })} · ${payments.size} платежів", 15f, ui.muted))
        addView(PaymentCalendarView(this@renderGarage).apply {
            mode = if (level == 0) PaymentCalendarPainter.Mode.Month(month) else PaymentCalendarPainter.Mode.Years(win.map { YearMonth.parse(it).year }.distinct())
            this.days = days
            onDay = { d -> if (level == 0 && !report) payments().showDay(d, null) else { month = YearMonth.parse(d.take(7)); level = 0; show() } }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        // Listed one by one on the month level (and on the picture for a year); the whole history is grouped per month.
        if (level == 0 || (report && level == 1)) payments.forEach { p ->
            val at = l.payments.indexOfFirst { it === p }
            addView(ui.label("${p.date.substring(8)}.${p.date.substring(5, 7)}${if (level == 1) "." + p.date.take(4) else ""} · ${boxName(p.boxId)} · ${Money.uah(p.kop)}" +
                if (p.note.isNotBlank() && !report) " · ${p.note}" else "", 13f, ui.text).apply {
                setPadding(0, ui.dp(3), 0, ui.dp(3)); if (!report && level == 0 && at >= 0) setOnClickListener { payments().edit(at) }
            })
        }
        if (level == 0 && !report) addView(ui.label("тап по дню — оплати цього дня, додати; по оплаті — змінити", 12f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) }) else if (report) payments.groupBy { it.date.take(7) }.forEach { (m, ps) ->
            addView(ui.label("${short(m)} · ${ps.size} опл. · ${Money.uah(ps.sumOf { it.kop })}", 13f, ui.text).apply { setPadding(0, ui.dp(3), 0, 0) })
        }
    })

    // Reconciliation.
    body.addView(ui.cardBox().apply {
        addView(ui.label("Звірка з постачальником", 15f, ui.muted).apply { setPadding(0, 0, 0, ui.dp(4)) })
        if (level == 0) garageMonth(this, rows.singleOrNull(), everything, report) else garageTable(this, rows, report)
    })

    // Boxes over the period.
    val boxes = Boxes.garageBoxes(l, win, pv)
    body.addView(ui.cardBox().apply {
        addView(ui.label("Бокси · $period", 15f, ui.muted).apply { setPadding(0, 0, 0, ui.dp(4)) })
        val w = listOf(1.4f, 0.8f, 1.4f, 1.4f, 1.5f)
        fun row(cells: List<String>, colors: List<Int>, bold: Boolean = false, click: (() -> Unit)? = null) = addView(LinearLayout(this@renderGarage).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(5), 0, ui.dp(5))
            cells.forEachIndexed { i, s -> addView(ui.label(s, 12f, colors[i], bold = bold).apply { gravity = if (i == 0) Gravity.START else Gravity.END; maxLines = 1; fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(0, -2, w[i])) }
            click?.let { setOnClickListener { it() } }
        })
        fun plain(k: Long) = if (k == 0L) "—" else Money.uah(k).removeSuffix(" ₴")
        row(listOf("бокс", "кВт", "нарах.", "опл.", "сальдо"), List(5) { ui.muted })
        boxes.forEach { g ->
            row(listOf(Regex("\\d+").find(g.box.name)?.let { "Бокс ${it.value}" } ?: g.box.name, "${g.kwh}", plain(g.chargedKop), plain(g.paidKop), plain(g.balanceKop)),
                listOf(BoxPalette.of(l, g.box), ui.text, ui.text, if (g.paidKop > 0) ui.ok else ui.muted, balanceColor(g.balanceKop)),
                click = if (report) null else ({ boxId = g.box.id; show() }))
        }
        row(listOf("разом", "${boxes.sumOf { it.kwh }}", plain(boxes.sumOf { it.chargedKop }), plain(boxes.sumOf { it.paidKop }), plain(boxes.sumOf { it.balanceKop })),
            listOf(ui.text, ui.text, ui.text, ui.ok, balanceColor(boxes.sumOf { it.balanceKop })), bold = true)
        if (!report) addView(ui.label("сальдо — на кінець періоду, наскрізне · без технічного боксу · тап — вкладка боксу", 11.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
    })

    if (report) body.addView(ui.label("WristHub · «Бокси» · станом на ${java.time.LocalDate.now(OutageCalendar.KYIV).let { "%02d.%02d.%d".format(it.dayOfMonth, it.monthValue, it.year) }}", 11.5f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
}

/** One month: kWh against the cabinet, the money, the balance and the receipt (tap to enter). */
private fun BoxActivity.garageMonth(card: LinearLayout, r: GarageRow?, all: List<GarageRow>, report: Boolean) {
    if (r == null) { card.addView(ui.label("Цей місяць ще не розраховано.", 14f, ui.muted)); return }
    fun line(k: String, v: String, color: Int = ui.text, click: (() -> Unit)? = null) = card.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(3), 0, ui.dp(3))
        addView(ui.label(k, 14f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label(v, 14f, color).apply { fontFeatureSettings = "tnum" })
        click?.let { setOnClickListener { it() } }
    })
    val before = all.getOrNull(all.indexOf(r) - 1)?.balanceKop ?: 0L
    line("загальне, кВт·год", "${r.totalKwh}" + (r.cabinetKwh?.let { " · кабінет $it" } ?: ""), if (r.kwhMismatch) ui.warn else ui.text)
    line("бокси + технічне", "${r.boxesKwh} + ${r.techKwh}", if (r.boxesKwh > r.totalKwh) ui.warn else ui.text)
    line("сальдо на початок", balanceText(before), balanceColor(before))
    line("рахунок за кВт·год", Money.uah(r.billKop))
    if (r.feesKop != 0L) line("штрафи й послуги", Money.uah(r.feesKop), ui.warn)
    line("нараховано", Money.uah(r.chargedKop) + if (r.forecast) " (прогноз)" else "")
    line("оплачено", Money.uah(r.paidKop), if (r.paidKop > 0) ui.ok else ui.text)
    line("сальдо на кінець", balanceText(r.balanceKop), balanceColor(r.balanceKop))
    if (r.forecast) return
    val sup = r.supplierBalanceKop
    if (sup == null && report) return
    line("за квитанцією", sup?.let { balanceText(it) } ?: "— (тап, щоб ввести)", if (sup == null) ui.muted else ui.text,
        click = if (report) null else ({ receiptDialog(r) }))
    r.deltaKop?.let { d -> line("розбіжність Δ", if (d == 0L) "немає" else Money.uah(d) + if (r.deltaStarts) " · з'явилась тут" else "", if (d == 0L) ui.ok else ui.warn) }
}

/** Year / all: a row per month (tap — that month). The receipt columns show only when a receipt is entered in the window. */
private fun BoxActivity.garageTable(card: LinearLayout, rows: List<GarageRow>, report: Boolean) {
    val withReceipt = rows.any { it.supplierBalanceKop != null && !it.forecast }
    val w = if (withReceipt) listOf(0.9f, 0.7f, 1.25f, 1.25f, 1.3f, 1.3f, 1.1f) else listOf(1f, 0.8f, 1.4f, 1.4f, 1.5f)
    fun row(cells: List<String>, colors: List<Int>, bold: Boolean = false, click: (() -> Unit)? = null) = card.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(5), 0, ui.dp(5))
        cells.forEachIndexed { i, s -> addView(ui.label(s, if (withReceipt) 11f else 12f, colors[i], bold = bold).apply { gravity = if (i == 0) Gravity.START else Gravity.END; maxLines = 1; fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(0, -2, w[i])) }
        click?.let { setOnClickListener { it() } }
    })
    // With the receipt columns the table is 7 wide: whole hryvnias and the month alone (the year is in the title) to fit.
    fun plain(k: Long) = if (k == 0L) "0" else if (withReceipt) "%,d".format(java.util.Locale.ROOT, Math.round(k / 100.0)).replace(',', '\u202F') else Money.uah(k).removeSuffix(" ₴")
    fun mon(m: String) = if (withReceipt && level == 1) short(m).substringBefore(' ') else short(m)
    row(listOf("місяць", "кВт", "нарах.", "опл.", "сальдо") + if (withReceipt) listOf("квит.", "Δ") else emptyList(), List(if (withReceipt) 7 else 5) { ui.muted })
    rows.forEach { r ->
        val cells = mutableListOf(mon(r.month) + if (r.deltaStarts) " !" else "", "${r.totalKwh}", (if (r.forecast) "≈" else "") + plain(r.chargedKop), plain(r.paidKop), plain(r.balanceKop))
        val colors = mutableListOf(if (r.deltaStarts) ui.warn else ui.text, if (r.kwhMismatch) ui.warn else ui.text, if (r.feesKop > 0) ui.warn else ui.text,
            if (r.paidKop > 0) ui.ok else ui.muted, balanceColor(r.balanceKop))
        if (withReceipt) {
            cells += r.supplierBalanceKop?.let { plain(it) } ?: "—"; colors += ui.text
            cells += r.deltaKop?.let { if (it == 0L) "✓" else plain(it) } ?: ""; colors += if (r.deltaKop == 0L) ui.ok else ui.warn
        }
        row(cells, colors, click = if (report) null else ({ month = YearMonth.parse(r.month); level = 0; show() }))
    }
    val last = rows.lastOrNull() ?: return
    row(listOf("разом", "${rows.sumOf { it.totalKwh }}", plain(rows.sumOf { it.chargedKop }), plain(rows.sumOf { it.paidKop }), plain(last.balanceKop)) +
        if (withReceipt) listOf("", "") else emptyList(), listOf(ui.text, ui.text, ui.text, ui.ok, balanceColor(last.balanceKop), ui.text, ui.text).take(if (withReceipt) 7 else 5), bold = true)
    card.addView(ui.label("кВт помаранчевим — кабінет ≠ загальне або бокси > загального · нарах. помаранчевим — є штрафи · сальдо наскрізне від початку історії" +
        (if (withReceipt) " · квит. — сальдо за квитанцією, Δ = наше − квитанція, «!» — тут з'явилась розбіжність" else "") +
        if (report) "" else " · тап по рядку — місяць, де можна ввести квитанцію", 11.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
}

/** Receipt balance for the month: amount and «борг / переплата»; «Очистити» removes it. */
private fun BoxActivity.receiptDialog(r: GarageRow) {
    var debt = (r.supplierBalanceKop ?: 1L) >= 0
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(4)); setBackgroundColor(ui.card) }
    box.addView(ui.label("Сальдо гаража на кінець ${name(r.month)} з квитанції чи акта звірки постачальника.", 13f, ui.muted))
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; hint = "сума, ₴"
        setText(r.supplierBalanceKop?.let { "%.2f".format(java.util.Locale.ROOT, Math.abs(it) / 100.0) } ?: "")
        setTextColor(ui.text); setHintTextColor(ui.muted); background = ui.round(ui.field, 10); setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
    }
    val seg = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(10), 0, ui.dp(10)) }
    fun renderSeg() {
        seg.removeAllViews()
        seg.addView(ui.pill("борг", debt, 14f) { debt = true; renderSeg() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
        seg.addView(ui.pill("переплата", !debt, 14f) { debt = false; renderSeg() }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    renderSeg(); box.addView(seg); box.addView(input)
    fun put(kop: Long?) { store.ledger = Boxes.setSupplierBalance(store.ledger, r.month, kop); show() }
    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle("За квитанцією · ${short(r.month)}").setView(box)
        .setPositiveButton("Зберегти") { _, _ ->
            val v = input.text.toString().trim().replace(',', '.').toDoubleOrNull() ?: return@setPositiveButton
            val kop = Math.round(v * 100)
            put(if (debt) kop else -kop)
        }
        .setNeutralButton("Очистити") { _, _ -> put(null) }
        .setNegativeButton("Скасувати", null).showStyled()
}
