package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.time.YearMonth
import ua.wristhub.core.svitlo.OutageCalendar
import ua.wristhub.core.boxes.Box
import ua.wristhub.core.boxes.Boxes
import ua.wristhub.core.boxes.Ledger
import ua.wristhub.core.boxes.MonthSheet
import ua.wristhub.core.boxes.Money
import ua.wristhub.core.boxes.StatementRow

/** Box colours shared by «Бокси» and the box screen. */
object BoxPalette {
    private val palette = listOf("#5B8DEF", "#4CC38A", "#FF9A52", "#C77DFF", "#FFC940", "#EF6B73", "#4FD1E0").map { Color.parseColor(it) }
    val tech = Color.parseColor("#8B95A1")
    fun of(l: Ledger, b: Box): Int = if (b.technical) tech else palette[l.boxes.filter { !it.technical }.indexOf(b).coerceAtLeast(0) % palette.size]
}

/**
 * One box, analysed: month › year › all history (swipe or pills), kWh or ₴; a payment calendar like GitHub contributions;
 * the statement (tap a row — that month); ⤴ shares the current view as a picture. Payments by hand on the month level
 * (tap a day or a payment — [BoxPayments]); readings stay on the «Бокси» screen.
 */
class BoxActivity : Activity() {
    companion object {
        fun open(ctx: Context, boxId: String, month: String) =
            ctx.startActivity(Intent(ctx, BoxActivity::class.java).putExtra("box", boxId).putExtra("month", month))
        /** The «Гараж» tab: the whole garage, for reconciling with the supplier. */
        const val GARAGE = "__garage"
        fun openGarage(ctx: Context, month: String) = open(ctx, GARAGE, month)
    }

    internal lateinit var ui: Ui
    internal lateinit var store: BoxesStore
    internal lateinit var body: LinearLayout
    internal lateinit var boxId: String
    internal var month: YearMonth = YearMonth.now(OutageCalendar.KYIV)
    internal var level = 1 // 0 month, 1 year, 2 all history
    internal var money = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "boxes")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = BoxesStore(this)
        boxId = intent.getStringExtra("box") ?: run { finish(); return }
        intent.getStringExtra("month")?.let { month = YearMonth.parse(it) }
        if (boxId == GARAGE) level = 0 // opened from a month's bill: that month
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)); setBackgroundColor(ui.bg) }
        setContentView(ui.page(body))
        show()
    }

    internal fun name(m: String) = Boxes.monthName(m)
    internal fun short(m: String) = MonthBarsPainter.label(m)

    /** The open month's would-be close (a forecast), when it can be computed. */
    internal fun preview(l: Ledger): MonthSheet? {
        val s = l.months.filter { !it.closed }.maxByOrNull { it.month } ?: return null
        if (s.totalKwh < 0 || Boxes.problems(l, s.month).isNotEmpty()) return null
        return Boxes.close(l, s.month).months.first { it.month == s.month }.copy(closed = false)
    }

    /** Every month of the history, first to last (closed, open). */
    private fun history(l: Ledger, b: Box): List<String> {
        val first = (l.months.map { it.month } + b.startMonth).minOrNull() ?: return emptyList()
        val last = (l.months.map { it.month } + YearMonth.now(OutageCalendar.KYIV).minusMonths(1).toString()).maxOrNull()!!
        val out = mutableListOf<String>(); var m = YearMonth.parse(first)
        while (m <= YearMonth.parse(last)) { out += m.toString(); m = m.plusMonths(1) }
        return out
    }

    internal fun window(all: List<String>): List<String> = when (level) {
        0 -> listOf(month.toString())
        1 -> all.filter { YearMonth.parse(it).year == month.year }
        else -> all
    }

    internal fun show() { body.removeAllViews(); render(body, report = false) }

    /** Fills [body]: the interactive screen, or ([report]) a clean statement for sharing — no buttons, no private notes. */
    internal fun render(body: LinearLayout, report: Boolean) {
        val l = store.ledger
        if (boxId == GARAGE) { renderGarage(body, report); return }
        val b = l.boxes.firstOrNull { it.id == boxId && !it.technical } ?: run { finish(); return }
        val color = BoxPalette.of(l, b)
        val pv = preview(l)
        val all = history(l, b)
        if (month.toString() !in all && all.isNotEmpty()) month = YearMonth.parse(all.last())
        val win = window(all)
        val inUah = money // read outside view builders: MonthBarsView has its own «money»
        val rows = Boxes.statement(l, b.id, win, pv)
        val days = Boxes.paymentDays(l, b.id)
        val balanceNow = Boxes.statement(l, b.id, listOf(all.last()), pv).single().balanceKop

        val title = when (level) { 0 -> short(month.toString()); 1 -> "${month.year}"; else -> "уся історія" }
        if (report) {
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(View(this@BoxActivity).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(color) } },
                    LinearLayout.LayoutParams(ui.dp(12), ui.dp(12)).apply { rightMargin = ui.dp(8) })
                addView(ui.label(b.name, 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            })
            val period = when (level) { 0 -> name(month.toString()); 1 -> "${month.year} рік"; else -> "уся історія" }
            val end = rows.lastOrNull()?.balanceKop ?: 0L
            body.addView(ui.label("Виписка · $period", 14f, ui.muted).apply { setPadding(0, ui.dp(4), 0, 0) })
            body.addView(ui.label("на кінець періоду: ${balanceText(end)}" + if (end != balanceNow) " · зараз: ${balanceText(balanceNow)}" else "",
                15f, balanceColor(balanceNow), bold = true).apply { setPadding(0, ui.dp(4), 0, ui.dp(4)) })
        } else {
        // Header: back, name, where the box stands now, share.
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(12), 0); setOnClickListener { finish() } })
            addView(View(this@BoxActivity).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(color) } },
                LinearLayout.LayoutParams(ui.dp(12), ui.dp(12)).apply { rightMargin = ui.dp(8) })
            addView(ui.label(b.name, 22f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(shareIcon { share(b.name, "box-" + (Regex("\\d+").find(b.name)?.value ?: "x"), "${b.name} · ${balanceText(balanceNow)}") })
        })
        body.addView(ui.label(balanceText(balanceNow) + " · зараз", 15f, balanceColor(balanceNow), bold = true).apply { setPadding(ui.dp(38), ui.dp(2), 0, ui.dp(8)) })

        body.addView(tabs(l))
        }

        // Charts.
        body.addView(ui.cardBox().apply {
            if (report) addView(ui.label(if (money) "₴ з ПДВ" else "кВт·год", 13f, ui.muted))
            else addView(LinearLayout(this@BoxActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                if (level < 2) addView(ui.label("‹", 22f, ui.muted).apply { setPadding(0, 0, ui.dp(8), 0); setOnClickListener { step(-1, all) } })
                addView(ui.label(title, 15f, ui.muted).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
                if (level < 2) addView(ui.label("›", 22f, ui.muted).apply { setPadding(ui.dp(8), 0, ui.dp(8), 0); setOnClickListener { step(1, all) } })
                listOf("місяць", "рік", "усе").forEachIndexed { i, t -> addView(ui.pill(t, level == i, 12f) { level = i; show() }) }
                addView(ui.pill(if (money) "₴" else "кВт", false, 12f) { money = !money; show() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(6) })
            })
            val swipe: (Int) -> Unit = { dir -> val n = (level + dir).coerceIn(0, 2); if (n != level) { level = n; show() } }
            if (level == 0) {
                val r = rows.single()
                val sh = l.months.firstOrNull { it.month == r.month && it.closed } ?: pv?.takeIf { it.month == r.month }
                val lossKwh = sh?.techKwh?.get(b.id) ?: 0
                val parts = if (money) listOf(
                    Triple("власне", color, r.ownKop / 100f), Triple("втрати", BoxPalette.tech, r.lossKop / 100f),
                    Triple("штрафи", ui.warn, r.feesKop / 100f), Triple("перерах.", Color.parseColor("#C77DFF"), r.adjustKop / 100f),
                    Triple("оплачено", Color.WHITE, r.paidKop / 100f))
                else listOf(Triple("власне", color, (r.kwh - lossKwh).toFloat()), Triple("втрати", BoxPalette.tech, lossKwh.toFloat()))
                val shown = parts.filter { it.third != 0f || it.first == "власне" }
                addView(MonthBarsView(this@BoxActivity).apply { this.money = inUah; if (inUah) splitPaid = emptyList(); split = shown; onSwipe = swipe },
                    LinearLayout.LayoutParams(-1, ui.dp(30 * shown.size + 4)).apply { topMargin = ui.dp(8) })
            } else {
                addView(MonthBarsView(this@BoxActivity).apply {
                    bars = rows.map { MonthBarsView.Bar(it.month, listOf(color to (if (inUah) it.chargedKop / 100f else it.kwh.toFloat()))) }
                    yearLabels = level == 1; highlight = month.toString()
                    onTap = { m -> month = YearMonth.parse(m); level = 0; show() }; onSwipe = swipe
                }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(8) })
                if (money) {
                    val run = Boxes.running(l, b.id, win, pv)
                    addView(MonthBarsView(this@BoxActivity).apply {
                        cumulative = MonthBarsView.Cumulative(win, run.map { it.chargedKop / 100f }, run.map { it.paidKop / 100f }, color,
                            rows.lastOrNull()?.forecast == true, fromZero = level == 2)
                        yearLabels = level == 1; highlight = month.toString()
                        onTap = { m -> month = YearMonth.parse(m); level = 0; show() }; onSwipe = swipe
                    }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(10) })
                }
            }
        })

        // Payment calendar.
        body.addView(ui.cardBox().apply {
            val paid = rows.sumOf { it.paidKop }
            addView(ui.label("Оплати · ${Money.uah(paid)}" + (if (level == 0) "" else " · ${days.count { d -> win.any { d.key.startsWith(it) } }} платежів"), 15f, ui.muted))
            addView(PaymentCalendarView(this@BoxActivity).apply {
                mode = if (level == 0) PaymentCalendarPainter.Mode.Month(month)
                    else PaymentCalendarPainter.Mode.Years(win.map { YearMonth.parse(it).year }.distinct())
                this.days = days
                // Month: the day's payments — add, change; year and history: that month first.
                onDay = { d -> if (level == 0 && !report) payments().showDay(d, b.id) else { month = YearMonth.parse(d.take(7)); level = 0; show() } }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
            if (level == 0) l.payments.withIndex().filter { it.value.boxId == b.id && it.value.date.startsWith(month.toString()) }.forEach { (i, p) ->
                addView(ui.label("${p.date.substring(8)}.${p.date.substring(5, 7)} · ${Money.uah(p.kop)}" + if (p.note.isNotBlank() && !report) " · ${p.note}" else "", 13f, ui.text).apply {
                    setPadding(0, ui.dp(4), 0, ui.dp(4)); if (!report) setOnClickListener { payments().edit(i) }
                })
            }
            if (level == 0 && !report) addView(ui.label("тап по дню — оплати цього дня, додати; по оплаті — змінити", 12f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        })

        // Statement.
        body.addView(ui.cardBox().apply {
            if (level == 0) monthDetail(this, l, b, rows.single(), all) else statement(this, rows, report)
        })
        if (report) body.addView(ui.label("WristHub · «Бокси» · станом на ${java.time.LocalDate.now(OutageCalendar.KYIV).let { "%02d.%02d.%d".format(it.dayOfMonth, it.monthValue, it.year) }}", 11.5f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
    }

    internal fun payments() = BoxPayments(this, ui, store) { show() }

    internal fun step(dir: Int, all: List<String>) {
        val next = if (level == 0) month.plusMonths(dir.toLong()) else month.plusYears(dir.toLong())
        val first = YearMonth.parse(all.first()); val last = YearMonth.parse(all.last())
        month = when { next < first -> first; next > last -> last; else -> next }
        show()
    }

    internal fun balanceText(k: Long) = when { k > 0 -> "борг ${Money.uah(k)}"; k < 0 -> "переплата ${Money.uah(-k)}"; else -> "розраховано" }
    internal fun balanceColor(k: Long) = when { k > 0 -> ui.warn; k < 0 -> ui.ok; else -> ui.text }

    /** Month: reading and difference, the charge broken down, payments and the balance at the start and the end. */
    private fun monthDetail(card: LinearLayout, l: Ledger, b: Box, r: StatementRow, all: List<String>) {
        val prev = month.minusMonths(1).toString()
        val before = if (prev in all) Boxes.statement(l, b.id, listOf(prev)).single().balanceKop else 0L
        fun line(k: String, v: String, color: Int = ui.text) = card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(3), 0, ui.dp(3))
            addView(ui.label(k, 14f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label(v, 14f, color))
        })
        card.addView(ui.label(if (r.forecast) "Попередній розрахунок" else "Виписка місяця", 15f, ui.muted).apply { setPadding(0, 0, 0, ui.dp(4)) })
        line("сальдо на початок", balanceText(before), balanceColor(before))
        line("показник", (r.reading?.toString() ?: "не подав") + " · ${r.kwh} кВт·год" + if (r.approx) " · ≈" else "")
        line("власне споживання", Money.uah(r.ownKop))
        if (r.lossKop != 0L) line("частка втрат лічильників", Money.uah(r.lossKop))
        if (r.feesKop != 0L) line("штрафи й послуги", Money.uah(r.feesKop), ui.warn)
        if (r.adjustKop != 0L) line("перерахунок", Money.uah(r.adjustKop), if (r.adjustKop > 0) ui.warn else ui.ok)
        line("нараховано", Money.uah(r.chargedKop) + if (r.forecast) " (прогноз)" else "")
        line("оплачено", Money.uah(r.paidKop), if (r.paidKop > 0) ui.ok else ui.text)
        line("сальдо на кінець", balanceText(r.balanceKop), balanceColor(r.balanceKop))
    }

    /** Year / all: a row per month (tap — that month) and the totals. */
    private fun statement(card: LinearLayout, rows: List<StatementRow>, report: Boolean = false) {
        val w = listOf(1.0f, 0.7f, 0.55f, 1.45f, 1.4f, 1.45f)
        fun row(cells: List<String>, colors: List<Int>, bold: Boolean = false, click: (() -> Unit)? = null) = card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(5), 0, ui.dp(5))
            cells.forEachIndexed { i, s -> addView(ui.label(s, 12f, colors[i], bold = bold).apply { gravity = if (i == 0) Gravity.START else Gravity.END; maxLines = 1 }, LinearLayout.LayoutParams(0, -2, w[i])) }
            click?.let { setOnClickListener { it() } }
        })
        fun plain(k: Long) = if (k == 0L) "—" else Money.uah(k).removeSuffix(" ₴")
        row(listOf("місяць", "пок.", "кВт", "₴", "опл.", "сальдо"), List(6) { ui.muted })
        rows.forEach { r ->
            row(listOf(short(r.month), r.reading?.toString() ?: "—", "${r.kwh}", (if (r.approx || r.forecast) "≈" else "") + plain(r.chargedKop), plain(r.paidKop),
                plain(r.balanceKop)), listOf(ui.text, ui.muted, ui.text, if (r.feesKop > 0) ui.warn else ui.text, if (r.paidKop > 0) ui.ok else ui.muted, balanceColor(r.balanceKop))) {
                month = YearMonth.parse(r.month); level = 0; show()
            }
        }
        val last = rows.lastOrNull() ?: return
        row(listOf("разом", "", "${rows.sumOf { it.kwh }}", plain(rows.sumOf { it.chargedKop }), plain(rows.sumOf { it.paidKop }), plain(last.balanceKop)),
            listOf(ui.text, ui.text, ui.text, ui.text, ui.ok, balanceColor(last.balanceKop)), bold = true)
        card.addView(ui.label("≈ — оцінка або прогноз · помаранчеве — є штрафи й послуги · сальдо наскрізне від початку історії" + if (report) "" else " · тап по рядку — місяць", 11.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
    }

    /** «Гараж» and every box as tabs; the current one is filled. */
    internal fun tabs(l: Ledger): View = android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(this@BoxActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.pill("Гараж", boxId == GARAGE, 12f) { boxId = GARAGE; show() }.apply {
                setCompoundDrawablesRelative(getDrawable(R.mipmap.ic_boxes)!!.apply { setBounds(0, 0, ui.dp(20), ui.dp(20)) }, null, null, null)
                compoundDrawablePadding = ui.dp(2)
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(4) })
            l.boxes.filter { !it.technical }.forEach { o ->
                val t = android.text.SpannableString("● " + (Regex("\\d+").find(o.name)?.value ?: o.name.take(3)))
                t.setSpan(android.text.style.ForegroundColorSpan(BoxPalette.of(l, o)), 0, 1, 0)
                addView(ui.pill("", o.id == boxId, 12f) { boxId = o.id; show() }.apply { text = t }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(4) })
            }
        })
    }

    /** The standard «share» icon, 44dp to tap. */
    internal fun shareIcon(onClick: () -> Unit) = android.widget.ImageView(this).apply {
        setImageResource(R.drawable.ic_share); contentDescription = "Поділитися"
        setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10)); setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
    }

    /** The current view as a picture, through the system «Поділитися». */
    internal fun share(title: String, file: String, text: String) {
        val w = body.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16)); setBackgroundColor(ui.bg) }
        render(sheet, report = true)
        sheet.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        sheet.layout(0, 0, sheet.measuredWidth, sheet.measuredHeight)
        val bmp = Bitmap.createBitmap(sheet.measuredWidth, sheet.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(ui.bg); sheet.draw(c)
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "$file.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(this, "ua.wristhub.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Поділитися: $title"))
    }
}
