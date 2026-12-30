package ua.wristhub

import ua.wristhub.core.builds.usd
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ua.wristhub.core.builds.DayRate
import ua.wristhub.core.builds.Forecast
import ua.wristhub.core.builds.Money
import ua.wristhub.core.builds.Objects
import ua.wristhub.core.builds.RateBook
import ua.wristhub.core.builds.RateSource
import ua.wristhub.core.builds.Builds
import ua.wristhub.core.builds.upsert

/** Money as the dashboard says it: «12 345 ₴» big, «$ 274» small under it. */
object RFmt {
    fun uah(kop: Long) = Fmt.uah(kop)
    fun usd(cents: Long, approx: Boolean = false) = (if (approx) "≈ " else "") + Fmt.usd(cents)
    fun usdOf(kop: Long, rate: Double?, approx: Boolean = false) = rate?.let { usd(RateBook.cents(kop, it), approx) } ?: "$ —"
    val sourceName = mapOf(RateSource.NBU to "НБУ", RateSource.IF to "Франківськ", RateSource.KOLOMYIA to "Коломия", RateSource.POLTAVA to "Полтава", RateSource.KHARKIV to "Харків", RateSource.NBU_EUR to "НБУ €")
}

/**
 * «Будови» dashboard: price per m² now → forecast, paid / committed / expected against the budget, the reserve,
 * months, today's rates and the next deal payments. Every ₴ figure has its dollars under it.
 */
class BuildsActivity : Activity() {
    private var tourPage: android.widget.ScrollView? = null
    /** The guide over this screen: once by itself, again from the help's «Показати гід». */
    private val tour by lazy { HubTour(this, ui, "remonty", ua.wristhub.core.builds.BuildsGuide.TOUR_VERSION, ua.wristhub.core.builds.BuildsGuide.tour) { tourPage } }
    private fun tourAfterShow() { val forced = intent?.getBooleanExtra(HubTour.EXTRA, false) == true; intent?.removeExtra(HubTour.EXTRA); tour.onShown(forced) }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (!tour.back()) @Suppress("DEPRECATION") super.onBackPressed() }
    override fun onNewIntent(i: android.content.Intent) { super.onNewIntent(i); intent = i }
    private lateinit var ui: Ui
    private lateinit var store: BuildsStore
    private lateinit var body: LinearLayout
    private var objId: String? = null
    /** «Подвійний облік у USD» of the data shown. */
    private var dual = false // the one object it works on (no «Усі»)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.on(this, "remonty")) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        ui = Ui(this); window.statusBarColor = ui.bg
        store = BuildsStore(this)
        objId = store.objOf(store.load())
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        val shareIcon = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_share); contentDescription = "Поділитися"
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10)); setOnClickListener { share() }
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
        }
        root.addView(ui.header(this, R.mipmap.ic_remonty, "Будови", extras = listOf(shareIcon),
            help = { SvitloHelpActivity.open(this, null, SvitloHelpActivity.TOPIC_REMONTY) }, settings = { BuildsSettingsActivity.open(this) }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        tourPage = ui.page(root); setContentView(tourPage)
        RatesJob.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        show()
        tourAfterShow()
        if (RatesJob.needed(this)) Thread { RatesJob.run(this); runOnUiThread { if (!isDestroyed) show() } }.start()
    }

    private fun today() = BuildsStore.today().toString()

    private fun show() = build(body, report = false)

    /** The dashboard into [into]; [report] — the picture to share: no buttons, no inputs. */
    private fun build(into: LinearLayout, report: Boolean) {
        into.removeAllViews()
        if (!report && store.broken) into.addView(ui.label("Файл даних не читається — його збережено окремо й не перезаписано. Віднови з резервної копії в ⚙.", 14f, ui.warn).apply { setPadding(0, ui.dp(12), 0, 0) })
        // The main course as this object sees it: НБУ or its own «Локальний».
        val r = store.load().let { all -> all.copy(mainRate = ua.wristhub.core.builds.BuildsScope.main(all, objId)) }
        val today = today()
        val todayRate = RateBook(r.rates).todayWithNote(r.mainRate, today)
        val rate = todayRate?.first
        val approx = todayRate?.second != null
        // «Подвійний облік у USD» off: hryvnias only — no dollars under the sums, no ₴/$ switch, no rate card.
        dual = ua.wristhub.core.builds.Dual.on(r)
        if (!dual) chartUsd = false

        // Objects: always one of them (remembered for the other screens).
        if (!report && Objects.tabs(r).size > 1) into.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            post { findViewWithTag<android.view.View>("chosen")?.let { scrollTo((it.left - ui.dp(16)).coerceAtLeast(0), 0) } }
            addView(LinearLayout(this@BuildsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                Objects.tabs(r).forEach { o -> addView(ui.pill(o.name, objId == o.id, 13f) { objId = o.id; store.setObj(o.id); show() }.also { p -> if (o.id == objId) p.tag = "chosen" }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(4) }) }
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        val withCapital = r.includeCapital
        val t = Forecast.totals(r, objId, today, withCapital)
        val paidUsd = Forecast.paidUsd(r, objId)
        val capStages = r.stages.filter { it.capital && (objId == null || it.objId == objId) }.map { it.id }.toSet()
        val hasCapital = r.stages.any { it.id in capStages && it.budget.isNotEmpty() } || r.expenses.any { it.stageId in capStages } || r.deals.any { it.stageId in capStages }

        // Where to go next.
        if (!report) into.addView(HubTour.mark(ui.pill("+ витрата", true, 15f) { BuildsExpensesActivity.open(this@BuildsActivity, obj = objId, add = true) }, "actions"),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        if (!report) into.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            fun go(label: String, weight: Float, onClick: () -> Unit) = addView(ui.pill(label, false, 12f, onClick).apply {
                maxLines = 1; setPadding(ui.dp(4), paddingTop, ui.dp(4), paddingBottom) }, LinearLayout.LayoutParams(0, -2, weight).apply { rightMargin = ui.dp(4) })
            go("Витрати", 1f) { BuildsExpensesActivity.open(this@BuildsActivity, obj = objId) }
            go("Етапи", 0.8f) { BuildsStagesActivity.open(this@BuildsActivity) }
            go("Домовленості", 1.4f) { BuildsExpensesActivity.open(this@BuildsActivity, deals = true, obj = objId) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })

        // Price per m²: now → forecast.
        into.addView(ui.cardBox().apply {
            addView(ui.label("Ціна за м²" + (if (withCapital && t.capitalKop > 0) " · з придбанням" else "") + if (objId == null && r.objects.size > 1) " · в середньому" else "", 15f, ui.muted))
            if (t.perM2NowKop == null) addView(ui.label("вкажи площу в налаштуваннях", 15f, ui.warn).apply { setPadding(0, ui.dp(6), 0, 0) })
            else addView(LinearLayout(this@BuildsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
                addView(figure("зараз", t.perM2NowKop!!, Forecast.perM2NowUsd(r, objId, withCapital)?.let { RFmt.usd(it.cents, it.approx) } ?: "$ —", ui.text), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.label("→", 22f, ui.muted).apply { setPadding(ui.dp(6), 0, ui.dp(6), ui.dp(18)) })
                addView(figure("прогноз", t.perM2ForecastKop!!, Forecast.perM2ForecastUsd(r, objId, today, withCapital)?.let { RFmt.usd(it.cents, it.approx) } ?: "$ —", ui.accent), LinearLayout.LayoutParams(0, -2, 1f))
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // Capital costs in or out.
        if (!report && hasCapital) into.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(ui.dp(4), ui.dp(10), ui.dp(4), 0)
            addView(ui.label("Враховувати придбання (капітальні)", 15f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.switch(withCapital) { on -> store.update { it.copy(includeCapital = on) }; show() })
        })

        // Paid / committed / expected against the budget; the reserve.
        into.addView(HubTour.mark(ui.cardBox(), "summary").apply {
            fun row(name: String, kop: Long, usd: String, color: Int = ui.text, bold: Boolean = false, note: String? = null) = addView(LinearLayout(this@BuildsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(4), 0, ui.dp(4))
                // A long name's qualifier goes under it, grey, so the sum keeps its room.
                addView(LinearLayout(this@BuildsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.label(name, 15f, bold = bold))
                    note?.let { addView(ui.label(it, 12f, ui.muted)) }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
                addView(LinearLayout(this@BuildsActivity).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                    addView(ui.label(RFmt.uah(kop), if (bold) 18f else 16f, color, bold = true).apply { gravity = Gravity.END })
                    if (dual) addView(ui.label(usd, 12f, ui.muted).apply { gravity = Gravity.END })
                })
            })
            if (withCapital && t.capitalKop > 0) Forecast.capitalUsd(r, objId, today).let { c ->
                row("Придбання", t.capitalKop, RFmt.usd(c.cents, c.approx))
                if (t.capitalKop > t.capitalPaidKop) addView(ui.label("сплачено ${RFmt.uah(t.capitalPaidKop)}, решта — за домовленостями й планом", 12f, ui.muted))
            }
            // Switched off, the purchase still shows — greyed, outside the totals — so it never looks lost.
            if (!withCapital && hasCapital) Forecast.capitalKop(r, objId, today).takeIf { it > 0 }?.let { cap ->
                Forecast.capitalUsd(r, objId, today).let { c -> row("Придбання · не в підсумку", cap, RFmt.usd(c.cents, c.approx), ui.muted) }
            }
            row(if (withCapital && t.capitalKop > 0) "Сплачено за ремонт" else "Сплачено", t.paidKop, RFmt.usd(paidUsd.cents, paidUsd.approx), ui.ok)
            row("Зобов'язання", t.committedKop, RFmt.usdOf(t.committedKop, rate, approx), ui.warn)
            if (t.unknownRate) addView(ui.label("частина доларових домовленостей не врахована — курс невідомий", 12f, ui.warn))
            row("Очікувані", t.expectedKop, RFmt.usdOf(t.expectedKop, rate, approx))
            row("Разом, прогноз", t.forecastKop,
                Forecast.forecastUsd(r, objId, today, withCapital && t.capitalKop > 0)?.let { RFmt.usd(it.cents, it.approx) } ?: "$ —", ui.accent, bold = true,
                note = if (withCapital && t.capitalKop > 0) "з придбанням" else null)
            // «Приховати бюджет»: budget, reserve and the fixed plan stay counted, only not shown (screen and picture alike).
            if (!r.hideBudget) Forecast.baselineBudget(r, objId)?.let { b0 ->
                val d = t.renovationForecastKop - b0
                addView(ui.label("зафіксований план ${r.baseline!!.date.substring(8, 10)}.${r.baseline!!.date.substring(5, 7)}: ${RFmt.uah(b0)} · прогноз " +
                    (if (d >= 0) "більший на ${RFmt.uah(d)}" else "менший на ${RFmt.uah(-d)}"), 13f, if (d > 0) ui.warn else ui.ok).apply { setPadding(0, ui.dp(2), 0, 0) })
            }
            if (!r.hideBudget) t.budgetKop?.let { b ->
                row("Бюджет", b, RFmt.usdOf(b, rate, approx))
                val diff = b - t.renovationForecastKop
                addView(ui.label(if (diff >= 0) "у межах, запас ${RFmt.uah(diff)}" else "понад бюджет на ${RFmt.uah(-diff)}", 13f, if (diff >= 0) ui.ok else ui.warn).apply { setPadding(0, ui.dp(2), 0, 0) })
                val topDown = r.objects.filter { objId == null || it.id == objId }.any { it.budgetKop != null }
                if (topDown) addView(ui.label("розподілено ${RFmt.uah(t.allocatedKop)} з ${RFmt.uah(b)}", 13f, ui.muted))
            }
            if (!r.hideBudget && (t.reserveKop > 0 || t.savedKop > 0 || t.overKop > 0)) addView(ui.label(
                "резерв: лишилось ${RFmt.uah(t.reserveLeftKop)} з ${RFmt.uah(t.reserveKop)}" +
                    (if (t.savedKop > 0) " · зекономлено ${RFmt.uah(t.savedKop)}" else "") + (if (t.overKop > 0) " · перевитрати ${RFmt.uah(t.overKop)}" else ""),
                13f, if (t.reserveLeftKop < 0) ui.warn else ui.muted).apply { setPadding(0, ui.dp(4), 0, 0) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // Months: paid solid, committed and expected lighter.
        // The charts in ₴ or $ (one switch for both): $ — paid at each payment's day rate, the rest at today's.
        val withCap = withCapital && t.capitalKop > 0 // «Враховувати придбання» reaches the charts too
        val months = if (chartUsd) Forecast.monthsUsd(r, objId, today, withCap) else Forecast.months(r, objId, today, withCap)
        if (months.isNotEmpty()) into.addView(ui.cardBox().apply {
            addView(LinearLayout(this@BuildsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.label("По місяцях, " + if (chartUsd) "$" else "₴", 15f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                if (!report && dual) listOf(false to "₴", true to "$").forEach { (usd, t) ->
                    addView(ui.pill(t, chartUsd == usd, 13f) { chartUsd = usd; show() }.apply { setPadding(ui.dp(14), paddingTop, ui.dp(14), paddingBottom) },
                        LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(4) })
                }
            })
            addView(MonthBarsView(this@BuildsActivity).apply {
                money = true
                bars = months.map { m -> MonthBarsView.Bar(if (m.month == Forecast.UNDATED) "—" else m.month,
                    listOf(ui.ok to m.paidKop / 100f, ui.warn to m.committedKop / 100f, Color.parseColor("#5C6670") to m.expectedKop / 100f)) }
                runningTotal = Forecast.cumulative(months.map { (it.paidKop + it.committedKop + it.expectedKop) / 100f })
            }, LinearLayout.LayoutParams(-1, ui.dp(170)).apply { topMargin = ui.dp(6) })
            addView(ui.legend(this@BuildsActivity, listOf(LegendItem(ui.ok, "сплачено"), LegendItem(ui.warn, "зобов'язання"),
                LegendItem(Color.parseColor("#5C6670"), "очікувані"), LegendItem(ui.accent, "наростаючим (шкала праворуч)", line = true)),
                notes = listOf("«—» — без дати")))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // Where the money goes, by category: a donut with a legend (paid + committed + expected).
        val cats = Forecast.byCategory(r, objId, today).map { s ->
            s.name to if (chartUsd) (s.paidUsd.cents + (rate?.let { RateBook.cents(s.committedKop + s.expectedKop, it) } ?: 0L)) / 100f
                else (s.paidKop + s.committedKop + s.expectedKop) / 100f } +
            (if (withCap) listOf("Придбання" to (if (chartUsd) Forecast.capitalUsd(r, objId, today).cents else t.capitalKop) / 100f) else emptyList())
        val pie = PieView.of(cats)
        if (pie.isNotEmpty()) into.addView(ui.cardBox().apply {
            addView(ui.label("За категоріями, " + if (chartUsd) "$" else "₴", 15f, ui.muted))
            val total = pie.sumOf { it.value.toDouble() }.toFloat()
            addView(LinearLayout(this@BuildsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                addView(PieView(this@BuildsActivity).apply { slices = pie; center = if (chartUsd) MoneyFmt.bigUsd(total) else MoneyFmt.big(total) }, LinearLayout.LayoutParams(ui.dp(130), ui.dp(130)).apply { rightMargin = ui.dp(14) })
                addView(LinearLayout(this@BuildsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    pie.forEach { sl -> addView(LinearLayout(this@BuildsActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(2), 0, ui.dp(2))
                        addView(android.view.View(this@BuildsActivity).apply { background = ui.round(sl.color) }, LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply { rightMargin = ui.dp(6) })
                        addView(ui.label(sl.name, 12.5f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ui.label("${Math.round(sl.value * 100 / total)}%", 12.5f, ui.muted))
                    }) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // Today's rates; the main one marked, tap to make another main, «ввести» for a manual one.
        if (dual) into.addView(HubTour.mark(ui.cardBox(), "rate").apply {
            addView(ui.label("Курс $ сьогодні", 15f, ui.muted))
            val book = RateBook(r.rates)
            val local = r.objects.firstOrNull { it.id == objId }?.localRate ?: RateSource.IF
            listOf(RateSource.NBU, local).forEach { s ->
                val on = book.on(today, s)
                val failed = KursyStore(this@BuildsActivity).failedOn(s)
                val text = when {
                    on != null && on.second == null -> "%.2f".format(on.first).replace('.', ',')
                    on != null -> "%.2f".format(on.first).replace('.', ',') + " · " + on.second + if (failed == today) " · не вдалося оновити" else ""
                    failed == today -> "не вдалося, ${failed.substring(8, 10)}.${failed.substring(5, 7)}"
                    else -> if (s == RateSource.KOLOMYIA) "вручну" else "ще немає"
                }
                addView(LinearLayout(this@BuildsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(2))
                    addView(ui.label((if (r.mainRate == s) "● " else "○ ") + (if (s == RateSource.NBU) "НБУ" else "Локальний · ${RFmt.sourceName.getValue(s)}"), 15f, if (r.mainRate == s) ui.accent else ui.text).apply {
                        setOnClickListener { store.update { it.copy(mainRate = s) }; show() }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(text, 15f, if (failed == today) ui.warn else ui.text))
                    if (!report) addView(ui.label("ввести", 13f, ui.muted).apply { setPadding(ui.dp(12), ui.dp(4), 0, ui.dp(4)); setOnClickListener { typeRate(s) } })
                })
            }
            if (!report) addView(ui.label("● — основний курс для доларів; тап по назві — зробити основним. Орієнтир локального — в ⚙ об'єкта.", 11.5f, ui.muted).apply { setPadding(0, ui.dp(4), 0, 0) })
            if (!report) if (Lab.on(this@BuildsActivity, "kursy")) addView(ui.label("Усі курси ›", 14f, ui.accent, bold = true).apply { setPadding(0, ui.dp(8), 0, 0); setOnClickListener { KursyActivity.open(this@BuildsActivity) } })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // Time: the renovation's span (fact, plan, deviation) and each stage's dates, duration and deviation.
        objId?.let { id -> ua.wristhub.core.builds.Timing.of(r, id, today, withCapital) }?.takeIf { it.start != null }?.let { tm ->
            fun d(x: String) = "${x.substring(8, 10)}.${x.substring(5, 7)}.${x.substring(2, 4)}"
            fun days(n: Int) = "$n " + if (n % 10 == 1 && n % 100 != 11) "день" else if (n % 10 in 2..4 && n % 100 !in 12..14) "дні" else "днів"
            into.addView(ui.cardBox().apply {
                // Folded by default: the span in the header, the rest on tap.
                addView(ui.label("Терміни " + (if (timingOpen) "▾" else "▸"), 15f, ui.muted))
                addView(ui.label("${d(tm.start!!)} → ${d(tm.end!!)} · ${days(tm.days)}", 17f, bold = true).apply { setPadding(0, ui.dp(4), 0, 0) })
                if (!report) setOnClickListener { timingOpen = !timingOpen; show() }
                if (!timingOpen) return@apply
                if (tm.elapsedDays in 1 until tm.days) addView(ui.label("іде ${days(tm.elapsedDays)} з ${tm.days}" +
                    (tm.current?.let { " · зараз ${it.name}" } ?: "") + (tm.next?.let { " · далі ${it.name} з ${d(it.start)}" } ?: ""), 13f, ui.accent))
                tm.planDays?.let { pd ->
                    val late = tm.days - pd
                    addView(ui.label("план ${d(tm.planStart!!)} → ${d(tm.planEnd!!)} · ${days(pd)}" + if (late != 0) " · ${if (late > 0) "+" else "−"}${days(Math.abs(late))}" else "",
                        13f, if (late > 0) ui.warn else if (late < 0) ui.ok else ui.muted))
                }
                tm.stages.forEach { st ->
                    addView(LinearLayout(this@BuildsActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, 0)
                        addView(android.view.View(this@BuildsActivity).apply { background = ui.round(when (st.state) { 2 -> ui.ok; 1 -> ui.accent; else -> Color.parseColor("#5C6670") }) },
                            LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply { rightMargin = ui.dp(8) })
                        addView(LinearLayout(this@BuildsActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            // «Придбання» is always listed; in the span above only with «Враховувати придбання».
                            addView(ui.label(st.name + if (st.capital && !withCapital) " · не в підсумку" else "", 14f, if (st.capital && !withCapital) ui.muted else ui.text))
                            addView(ui.label("${d(st.start)} → ${d(st.end)}", 11.5f, ui.muted))
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(LinearLayout(this@BuildsActivity).apply {
                            orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                            addView(ui.label(days(st.days), 14f, bold = true).apply { gravity = Gravity.END })
                            val plan = st.planDays?.let { "план $it" + (st.delta?.takeIf { x -> x != 0 }?.let { x -> " · ${if (x > 0) "+" else "−"}${Math.abs(x)}" } ?: "") }
                            if (plan != null) addView(ui.label(plan, 11.5f, if ((st.delta ?: 0) > 0) ui.warn else if ((st.delta ?: 0) < 0) ui.ok else ui.muted).apply { gravity = Gravity.END })
                        })
                    })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        }

        // Next payments under deals.
        val next = r.deals.filter { d -> objId == null || d.objId == objId || r.stages.any { it.id == d.stageId && it.objId == objId } }
            .flatMap { d -> Money.openPlanned(d, r, today).filter { it.first.date != null }.map { d to it } }.sortedBy { it.second.first.date }.take(5)
        if (next.isNotEmpty()) into.addView(HubTour.mark(ui.cardBox(), "payments").apply {
            addView(ui.label("Найближчі платежі", 15f, ui.muted))
            next.forEach { (d, open) ->
                val (p, kop) = open
                // ₴ and $ alike (a dollar payment in its own dollars); a tap opens its deal.
                addView(LinearLayout(this@BuildsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(2))
                    if (!report) setOnClickListener { BuildsExpensesActivity.open(this@BuildsActivity, deals = true, obj = objId, deal = d.id) }
                    addView(ui.label("${p.date!!.substring(8, 10)}.${p.date!!.substring(5, 7)}  ${d.title}" + (if (report) "" else "  ›"), 15f, if (p.date!! < today) ui.warn else ui.text), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(this@BuildsActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(ui.label(RFmt.uah(kop), 15f, bold = true).apply { gravity = Gravity.END })
                        val usd = if (p.usdCents != null && p.kop == null && rate != null) RFmt.usd(ua.wristhub.core.builds.RateBook.cents(kop, rate)) else RFmt.usdOf(kop, rate, approx)
                        if (dual) addView(ui.label(usd, 12f, ui.muted).apply { gravity = Gravity.END })
                    })
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        todayApprox = approx
        breakdown(into, r, today, rate)
        if (report) into.addView(ui.label("WristHub · «Будови» · станом на ${today.substring(8, 10)}.${today.substring(5, 7)}.${today.substring(0, 4)}", 11.5f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
        if (!report && r.stages.isEmpty() && r.expenses.isEmpty()) {
            into.addView(ui.label("Почни з плану: об'єкти, приміщення й етапи — або просто записуй витрати.", 14f, ui.muted).apply { setPadding(ui.dp(4), ui.dp(16), ui.dp(4), ui.dp(6)) })
            into.addView(ui.pill("Майстер плану", true, 15f) { BuildsSettingsActivity.open(this@BuildsActivity, wizard = true) })
        }
    }

    private var cut = 0 // breakdown: 0 categories, 1 rooms, 2 work types
    private var chartUsd = false // the months chart and the category donut in $
    private var timingOpen = false // «Терміни» folded until tapped
    private var todayApprox = false

    /** Where the money goes: by category, room or work type — paid, committed, expected. */
    private fun breakdown(into: LinearLayout, r: Builds, today: String, rate: Double?) {
        val rows = when (cut) { 0 -> Forecast.byCategory(r, objId, today); 1 -> Forecast.byRoom(r, objId, today); else -> Forecast.byWorkType(r, objId, today) }
            .filter { it.paidKop + it.committedKop + it.expectedKop > 0 }.sortedByDescending { it.paidKop + it.committedKop + it.expectedKop }
        if (rows.isEmpty()) return
        into.addView(ui.cardBox().apply {
            addView(LinearLayout(this@BuildsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                listOf("категорії", "приміщення", "роботи").forEachIndexed { i, n ->
                    addView(ui.pill(n, cut == i, 12f) { cut = i; show() }.apply { maxLines = 1; setPadding(ui.dp(4), paddingTop, ui.dp(4), paddingBottom) },
                        LinearLayout.LayoutParams(0, -2, if (i == 1) 1.3f else 1f).apply { rightMargin = ui.dp(4) })
                }
            })
            rows.forEach { s ->
                val total = s.paidKop + s.committedKop + s.expectedKop
                addView(LinearLayout(this@BuildsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0)
                    addView(LinearLayout(this@BuildsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(s.name, 14f))
                        addView(ui.label("сплачено ${RFmt.uah(s.paidKop)}" + (if (s.committedKop > 0) " · зобов. ${RFmt.uah(s.committedKop)}" else "") +
                            (if (s.expectedKop > 0) " · очік. ${RFmt.uah(s.expectedKop)}" else ""), 11.5f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(this@BuildsActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(ui.label(RFmt.uah(total), 14f, bold = true).apply { gravity = Gravity.END })
                        // Paid at each payment's own day rate, only the rest at today's.
                        val rest = s.committedKop + s.expectedKop
                        if (dual) addView(ui.label(if (rest > 0 && rate == null) "$ —" else RFmt.usd(s.paidUsd.cents + (rate?.let { RateBook.cents(rest, it) } ?: 0L),
                            s.paidUsd.approx || (rest > 0 && todayApprox)), 11.5f, ui.muted).apply { gravity = Gravity.END })
                    })
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    /** The dashboard as a picture, through the system «Поділитися». */
    private fun share() {
        val w = body.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16)); setBackgroundColor(ui.bg) }
        sheet.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(this@BuildsActivity).apply { setImageResource(R.mipmap.ic_remonty) }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(8) })
            addView(ui.label("Будови" + (objId?.let { id -> store.load().objects.firstOrNull { it.id == id }?.let { " · ${it.name}" } } ?: ""), 22f, bold = true))
        })
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        build(inner, report = true); sheet.addView(inner)
        sheet.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
        sheet.layout(0, 0, sheet.measuredWidth, sheet.measuredHeight)
        val bmp = android.graphics.Bitmap.createBitmap(sheet.measuredWidth, sheet.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp); c.drawColor(ui.bg); sheet.draw(c)
        val f = java.io.File(java.io.File(cacheDir, "share").apply { mkdirs() }, "remonty.png")
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "ua.wristhub.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Поділитися"))
    }

    /** One big ₴ figure with its caption and dollars. */
    private fun figure(caption: String, kop: Long, usd: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(6), 0, 0)
        addView(ui.label(caption, 12f, ui.muted))
        addView(ui.label(RFmt.uah(kop), 24f, color, bold = true))
        if (dual) addView(ui.label(usd, 12f, ui.muted))
    }

    private fun typeRate(s: RateSource) {
        val f = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; hint = "напр. 45,20" }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Курс $ · ${RFmt.sourceName.getValue(s)} · сьогодні")
            .setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Зберегти") { _, _ ->
                f.text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 1 }?.let { v ->
                    store.update { it.copy(rates = upsert(it.rates, DayRate(today(), s, v, manual = true))) }
                    show()
                }
            }
            .setNegativeButton("Скасувати", null).showStyled().keyboard(f)
    }
}
