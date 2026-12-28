package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.money.RateBook
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.oseli.Basis
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.OAnalysis
import ua.wristhub.core.oseli.ODual
import ua.wristhub.core.oseli.OForecast
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.Sign

/**
 * «Оселі» home: one home per tab (or «Усі»): what keeping it costs a month on average, a year, net of income, what is
 * expected next; months as bars coloured by type; the types with their averages. «Внести місяць» and «+ Нарахування».
 */
class OseliActivity : Activity() {
    private var tourPage: android.widget.ScrollView? = null
    /** The guide over this screen: once by itself, again from the help's «Показати гід». */
    private val tour by lazy { HubTour(this, ui, "oseli", ua.wristhub.core.oseli.OseliGuide.TOUR_VERSION, ua.wristhub.core.oseli.OseliGuide.tour) { tourPage } }
    private fun tourAfterShow() { val forced = intent?.getBooleanExtra(HubTour.EXTRA, false) == true; intent?.removeExtra(HubTour.EXTRA); tour.onShown(forced) }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (!tour.back()) @Suppress("DEPRECATION") super.onBackPressed() }
    private lateinit var ui: Ui
    private lateinit var store: OseliStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "oseli")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = OseliStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_oseli, "Оселі",
            help = { SvitloHelpActivity.open(this, null, SvitloHelpActivity.TOPIC_OSELI) },
            settings = { startActivity(Intent(this, OseliSettingsActivity::class.java)) }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        tourPage = ui.page(root); setContentView(tourPage)
        OseliJob.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        if (!::body.isInitialized) return
        if (store.load().factsOn == null) Thread { try { OseliMigration.run(this) } catch (e: Exception) {}; runOnUiThread { if (!isDestroyed) show() } }.start()
        show()
        tourAfterShow()
        // «Внести місяць · <оселя>» desktop shortcut: straight to the month (once per launch).
        intent?.getStringExtra(OseliSettingsActivity.EXTRA_MONTH_HOME)?.let { _ -> intent.removeExtra(OseliSettingsActivity.EXTRA_MONTH_HOME); OseliInboxActivity.open(this) }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i }

    private fun nowMonth() = OseliStore.today().toString().substring(0, 7)

    private fun show() {
        body.removeAllViews()
        if (store.broken) { body.addView(ui.label("Файл даних «Осель» пошкоджено — він збережений окремо. Віднови з експорту в ⚙.", 15f, ui.warn).apply { setPadding(0, ui.dp(16), 0, 0) }); return }
        val o = store.load()
        val shown = o.homes.filter { !it.hidden }
        if (shown.isEmpty()) {
            body.addView(ui.cardBox().apply {
                addView(ui.label("Додай оселю — квартиру, будинок, орендоване житло. Далі: оплати з «Кошелів» прив'язуються до типів, середнє утримання, сезонність і що чекати далі.", 15f))
                addView(ui.pill("+ оселя", true, 15f) { OForms.newHome(this@OseliActivity, ui, store) { id -> store.setHome(id); show() } },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(12) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
            return
        }
        val sel = store.homeOf(o)
        body.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@OseliActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(10), 0, 0)
                val tabs = shown.map { it.id to it.name } + if (shown.size > 1) listOf(OseliStore.ALL to "Усі") else emptyList()
                tabs.forEach { (id, n) -> addView(ui.pill(n, id == sel, 14f) { store.setHome(id); show() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) }) }
            })
        })
        val ids = if (sel == OseliStore.ALL) shown.map { it.id }.toSet() else setOf(sel)
        summary(o, ids, sel)
        bars(o, ids)
        types(o, ids, sel)
        actions(o, sel)
    }

    private fun dual(o: Oseli) = false // 0.25: no dollars in «Оселі»
    private fun usd(o: Oseli, kop: Long): String? {
        if (!dual(o)) return null
        val rates = KursyStore(this).read()
        val r = RateBook(rates).let { it.today(RateSource.NBU, OseliStore.today().toString()) } ?: return "$ —"
        return "≈ " + Fmt.usd(RateBook.cents(kop, r))
    }

    private fun tile(into: LinearLayout, title: String, big: String, small: String?, color: Int = ui.text) = into.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 20f, color, bold = true))
        small?.let { addView(ui.label(it, 12.5f, ui.muted)) }
    }, LinearLayout.LayoutParams(0, -2, 1f))

    private fun row(vararg views: (LinearLayout) -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, ui.dp(6)); views.forEach { it(this) } }

    private fun expectedNext(o: Oseli, ids: Set<String>): Pair<String, Long>? {
        val win = OAnalysis.window(o, ids).lastOrNull() ?: return null
        val from = maxOf(win, nowMonth().let { java.time.YearMonth.parse(it).minusMonths(1).toString() })
        val e = ids.flatMap { h -> OForecast.next(o, h, from, 1) }
        if (e.isEmpty()) return null
        return e.first().month to e.filter { it.kop > 0 }.sumOf { it.kop }
    }

    private fun summary(o: Oseli, ids: Set<String>, sel: String) {
        val months = OAnalysis.window(o, ids)
        body.addView(HubTour.mark(ui.cardBox(), "summary").apply {
            if (months.isEmpty()) { addView(ui.label("Ще немає оплат. «З Кошелів» — прив'язати операції банку до типів; «+ Оплата» — готівкою чи поза банком.", 14f, ui.muted)); return@apply }
            val s = OAnalysis.summary(o, ids, months)
            addView(ui.label("Утримання за ${months.size} міс (${OForms.monthShort(months.first())} — ${OForms.monthShort(months.last())})", 12.5f, ui.muted))
            // A year from the averages: months not entered yet are not zeros. What was entered — below, when not the whole year.
            val withData = months.count { m -> OAnalysis.monthTotals(o, ids, listOf(m))[m]?.values?.any { it > 0 } == true }
            addView(row({ tile(it, "Середнє на місяць", Fmt.uah(s.avgExpense), usd(o, s.avgExpense), ui.accent) },
                { tile(it, "За рік", "≈ " + Fmt.uah(s.avgExpense * 12), if (withData < 12) "внесено $withData міс: ${Fmt.uah(s.year)}" else usd(o, s.avgExpense * 12)) }))
            val exp = expectedNext(o, ids)
            addView(row(
                { if (s.avgIncome > 0) tile(it, "Чисте (мінус доходи)", OForms.signed(s.net), "доходи ≈ ${Fmt.uah(s.avgIncome)}/міс") else tile(it, "", "", null) },
                { exp?.let { (m, k) -> tile(it, "Очікувано: ${OForms.monthName(m)}", "≈ " + Fmt.uah(k), null) } ?: tile(it, "", "", null) }))
            if (sel != OseliStore.ALL) OAnalysis.capital(o, sel, buildKop(o, sel))?.let { c ->
                addView(ui.label("Вкладено ${Fmt.uah(c.investedKop)}" + (c.upkeepPctYear?.let { " · утримання ${Fmt.dec(it, 1)} % від вкладеного на рік" } ?: ""), 13f).apply { setPadding(0, ui.dp(6), 0, 0) })
                addView(ui.label("Володіння" + (c.since?.let { " з ${OForms.monthFrom(it)}" } ?: "") + ": ${Fmt.uah(c.ownershipKop)} (вкладене + усе утримання)", 13f, ui.muted))
            }
            if (sel != OseliStore.ALL) OAnalysis.incomplete(o, sel, months.last()).takeIf { it.isNotEmpty() }?.let { miss ->
                addView(ui.label("${OForms.monthName(months.last())} неповний: бракує " + miss.joinToString { id -> o.types.first { it.id == id }.name }, 12.5f, ui.warn).apply { setPadding(0, ui.dp(6), 0, 0) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    /** Every expense of the home's incoming «Будова», ₴. */
    private fun buildKop(o: Oseli, homeId: String): Long {
        val id = o.homes.firstOrNull { it.id == homeId }?.buildId ?: return 0
        return try {
            val book = RateBook(KursyStore(this).read())
            ua.wristhub.core.builds.Money.objectSpentKop(BuildsStore(this, readOnly = true).load(), id) { d, c -> book.on(d, RateSource.NBU)?.first?.let { RateBook.kop(c, it) } }
        } catch (e: Exception) { 0 }
    }

    private fun colorOf(o: Oseli, typeId: String, ids: Set<String>): Int {
        val order = o.types.filter { it.homeId in ids && it.sign == Sign.EXPENSE }.map { it.id }
        return PALETTE[order.indexOf(typeId).coerceAtLeast(0) % PALETTE.size]
    }

    private fun bars(o: Oseli, ids: Set<String>) {
        val months = OAnalysis.window(o, ids)
        if (months.size < 2) return
        val totals = OAnalysis.monthTotals(o, ids, months)
        val expTypes = o.types.filter { it.homeId in ids && it.sign == Sign.EXPENSE }
        body.addView(HubTour.mark(ui.cardBox(), "chart").apply {
            addView(ui.label("По місяцях", 15f, bold = true))
            addView(MonthBarsView(this@OseliActivity).apply {
                money = true
                bars = months.map { m -> MonthBarsView.Bar(m, expTypes.mapNotNull { t -> totals[m]?.get(t.id)?.takeIf { it > 0 }?.let { colorOf(o, t.id, ids) to it / 100f } }) }
            }, LinearLayout.LayoutParams(-1, ui.dp(170)))
            val used = expTypes.filter { t -> months.any { totals[it]?.containsKey(t.id) == true } }
            addView(ui.legend(this@OseliActivity, used.map { LegendItem(colorOf(o, it.id, ids), it.name) }, columns = 2, notes = listOf("₴ на місяць; доходи не показані")))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private fun types(o: Oseli, ids: Set<String>, sel: String) {
        val months = OAnalysis.window(o, ids)
        if (months.isEmpty()) return
        val ts = o.types.filter { it.homeId in ids && !it.hidden }
        val avgs = ts.associateWith { OAnalysis.typeAvg(o, it.id, months) }.filterValues { it != null }.mapValues { it.value!! }
        val total = avgs.filterKeys { it.sign == Sign.EXPENSE }.values.sum().coerceAtLeast(1)
        body.addView(HubTour.mark(ui.cardBox(), "types").apply {
            addView(ui.label("Типи · середнє на місяць", 15f, bold = true))
            avgs.entries.sortedWith(compareBy({ it.key.sign }, { -it.value })).forEach { (t, avg) ->
                addView(LinearLayout(this@OseliActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                    isClickable = true
                    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, null)
                    if (t.sign == Sign.EXPENSE) addView(android.view.View(this@OseliActivity).apply { background = ui.round(colorOf(o, t.id, ids), 4) }, LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply { rightMargin = ui.dp(10) })
                    val home = if (sel == OseliStore.ALL) " · " + (o.homes.firstOrNull { it.id == t.homeId }?.name ?: "") else ""
                    addView(ui.label(t.name + home, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                    val share = if (t.sign == Sign.EXPENSE) "  ${Math.round(avg * 100.0 / total)} %" else "  дохід"
                    addView(ui.label((if (t.sign == Sign.INCOME) "+" else "") + Fmt.uah(avg) + share, 14f, if (t.sign == Sign.INCOME) ui.ok else ui.text))
                    setOnClickListener { OseliTypeActivity.open(this@OseliActivity, t.id) }
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    private fun actions(o: Oseli, sel: String) {
        val homeId = if (sel == OseliStore.ALL) null else sel
        body.addView(LinearLayout(this).apply {
            HubTour.mark(this, "month")
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0)
            addView(ui.pill("З Кошелів", true, 14f) { OseliInboxActivity.open(this@OseliActivity) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill("+ Оплата", false, 14f) { addCharge(o, homeId) }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        body.addView(ui.pill("Оплати й історія", false, 14f) { OseliListActivity.open(this, homeId) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
    }

    private fun addCharge(o: Oseli, homeId: String?) {
        val ts = o.types.filter { !it.hidden && (homeId == null || it.homeId == homeId) && o.homes.any { h -> h.id == it.homeId && !h.hidden } }
        if (ts.isEmpty()) { android.widget.Toast.makeText(this, "Немає типів — додай у ⚙", android.widget.Toast.LENGTH_LONG).show(); return }
        OForms.pick(this, "Тип", ts.map { t -> t.id to t.name + if (homeId == null) " · " + o.homes.first { it.id == t.homeId }.name else "" }) { id ->
            val t = ts.first { it.id == id }
            OForms.charge(this, ui, store, t, defaultMonth(t), null) { show() }
        }
    }

    private fun defaultMonth(t: CType) = nowMonth()

    companion object {
        const val ACTION = "ua.wristhub.OSELI"
        val PALETTE = listOf("#FF7A1A", "#5B8DEF", "#4CC38A", "#FFC940", "#C77DFF", "#2EC4B6", "#F25F5C", "#9AA4AF", "#A3D9A5", "#E9A6A6").map { Color.parseColor(it) }
        fun open(ctx: Context) = ctx.startActivity(Intent(ctx, OseliActivity::class.java))
    }
}
