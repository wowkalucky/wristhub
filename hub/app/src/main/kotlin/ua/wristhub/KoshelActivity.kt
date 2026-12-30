package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.koshel.Entry
import ua.wristhub.core.koshel.KCats
import ua.wristhub.core.koshel.KLife
import ua.wristhub.core.koshel.KPlans
import ua.wristhub.core.koshel.Koshel

/**
 * «Кошелі» home — the cost of living: the average month over the last 12 full months, this month against it, months
 * as bars by group, groups with their share, capital apart, income (or hidden), what is expected, possible pairs.
 */
class KoshelActivity : Activity() {
    private var tourPage: android.widget.ScrollView? = null
    /** The guide over this screen: once by itself, again from the help's «Показати гід». */
    private val tour by lazy { HubTour(this, ui, "koshel", ua.wristhub.core.koshel.KoshelGuide.TOUR_VERSION, ua.wristhub.core.koshel.KoshelGuide.tour) { tourPage } }
    private fun tourAfterShow() { val forced = intent?.getBooleanExtra(HubTour.EXTRA, false) == true; intent?.removeExtra(HubTour.EXTRA); tour.onShown(forced) }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (!tour.back()) @Suppress("DEPRECATION") super.onBackPressed() }
    override fun onNewIntent(i: android.content.Intent) { super.onNewIntent(i); intent = i }
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout
    private lateinit var eye: android.widget.TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        eye = ui.label("", 22f).apply { gravity = Gravity.CENTER; setOnClickListener { store.update { k -> k.copy(settings = k.settings.copy(hideIncome = !k.settings.hideIncome)) }; show() } }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Кошелі", extras = listOf(eye),
            help = { SvitloHelpActivity.open(this, null, SvitloHelpActivity.TOPIC_KOSHEL) },
            settings = { startActivity(Intent(this, KoshelSettingsActivity::class.java)) }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        tourPage = ui.page(root); setContentView(tourPage)
        KoshelSync.schedule(this)
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun today() = KoshelStore.today().toString()

    private fun card(title: String?, tourKey: String? = null, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply {
        tourKey?.let { HubTour.mark(this, it) }; title?.let { addView(ui.label(it, 15f, bold = true)) }; fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun tile(into: LinearLayout, title: String, big: String, small: String?, color: Int = ui.text, onTap: (() -> Unit)? = null) = into.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        onTap?.let { tap -> isClickable = true; setOnClickListener { tap() } }
        addView(ui.label(title, 12.5f, ui.muted)); addView(ui.label(big, 20f, color, bold = true)); small?.let { addView(ui.label(it, 12.5f, ui.muted)) }
    }, LinearLayout.LayoutParams(0, -2, 1f))

    private fun row(vararg views: (LinearLayout) -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, ui.dp(6)); views.forEach { it(this) } }

    /** What the apps expect (this month and the next two), from the last computation. */
    private var appsExpected: List<ua.wristhub.core.koshel.ExpLine> = emptyList()

    /** Which computation is the latest: an older one finishing late is dropped. */
    private var gen = 0

    /** The heavy part (the file, pairing, categories over thousands of operations) runs off the main thread; the old screen stays until the new one is ready. */
    private fun show() {
        val g = ++gen
        if (body.childCount == 0) body.addView(ui.label("Рахую…", 14f, ui.muted).apply { setPadding(0, ui.dp(16), 0, 0) })
        Thread {
            val broken = store.broken
            val t = today()
            val wealth = if (broken) null else store.wealth().also { store.snapshot(it) }
            val snap = if (broken) null else store.life()
            val k = snap?.first; val life = snap?.second
            val nextMonth = java.time.YearMonth.parse(t.take(7)).plusMonths(1).toString()
            val plans = k?.let { KPlans.expected(it, t.take(7)) to KPlans.expected(it, nextMonth) }
            val apps = if (broken || k == null) emptyList() else try { store.expected(k) } catch (e: Exception) { emptyList() }
            runOnUiThread { if (!isDestroyed && g == gen) { appsExpected = apps; render(broken, k, life, plans, t, wealth) } }
        }.start()
    }

    private fun render(broken: Boolean, k0: Koshel?, life: ua.wristhub.core.koshel.Life?, plans: Pair<Long, Long>?, t: String, wealth: ua.wristhub.core.koshel.Wealth?) {
        body.removeAllViews()
        if (broken || k0 == null || life == null) { body.addView(ui.label("Файл даних «Кошелів» пошкоджено — він збережений окремо. Віднови з експорту в ⚙.", 15f, ui.warn)); return }
        val k = k0
        eye.text = if (k.settings.hideIncome) "🙈" else "👁"
        eye.contentDescription = if (k.settings.hideIncome) "Показати доходи" else "Сховати доходи"
        val entries = life.entries
        if (entries.isEmpty()) {
            card(null) {
                addView(ui.label("Підключи Монобанк (токен) чи імпортуй виписку Привату в ⚙ — операції розкладуться по категоріях самі. Витрати «Коліс», «Будов», «Осель» знайдуть свою пару у виписці. Готівку — «+ вручну».", 15f))
                addView(LinearLayout(this@KoshelActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0)
                    addView(ui.pill("Банки…", true, 14f) { startActivity(Intent(this@KoshelActivity, KoshelSettingsActivity::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
                    addView(ui.pill("+ вручну", false, 14f) { KoshForms.manual(this@KoshelActivity, ui, store, null) { show() } }, LinearLayout.LayoutParams(0, -2, 1f))
                })
            }
            return
        }
        val period = store.period
        val win = period.months(t)
        val s = KLife.summary(entries, win, t)
        body.addView(HubTour.mark(KoshPeriod.bar(this, ui, store, KLife.years(entries), entries.map { it.month }) { show() }, "period"))
        val usd = KoshelUsd.on(k)
        card("Ціна життя", "life") {
            addView(ui.label("${KoshPeriod.label(period)} · середнє за ${s.months} повних міс", 12.5f, ui.muted))
            addView(row({ tile(it, "На місяць", Fmt.uah(s.avg), if (usd) KoshelUsd.of(this@KoshelActivity, s.avg) else null, ui.accent) },
                { if (KoshPeriod.hasNow(period, t)) tile(it, "Цей місяць досі", Fmt.uah(s.thisMonth), s.vsAvgPct?.let { p -> (if (p >= 0) "+" else "−") + Math.abs(p) + " % до середнього" })
                  else tile(it, "Усього за період", Fmt.uah(s.avg * s.months), "за ${s.months} повних міс") }))
            val nextMonth = java.time.YearMonth.parse(t.take(7)).plusMonths(1).toString()
            // Plans and the apps' expectations together; the split says where it comes from.
            fun appSum(m: String, app: String) = appsExpected.filter { it.month == m && it.app == app }.sumOf { it.kop ?: 0 }
            fun split(m: String, plan: Long) = listOfNotNull("плани ${Fmt.uah(plan)}".takeIf { plan > 0 },
                listOf("oseli" to "Оселі", "kolesa" to "Колеса", "builds" to "Будови").mapNotNull { (a, n) -> appSum(m, a).takeIf { it > 0 }?.let { "$n ${Fmt.uah(it)}" } }.joinToString(" · ").ifEmpty { null }).joinToString(" · ")
            val curAll = plans!!.first + appsExpected.filter { it.month == t.take(7) }.sumOf { it.kop ?: 0 }
            val expected = if (curAll > 0) "до кінця місяця ≈ ${Fmt.uah(curAll)} (${split(t.take(7), plans.first)})" else null
            val per = if (period.kind == ua.wristhub.core.koshel.KPeriod.Kind.CUSTOM) "за період" else "за рік"
            addView(row({ tile(it, "Капітальні $per", Fmt.uah(s.capitalYear - s.capitalIn), if (s.capitalIn > 0) "${Fmt.uah(s.capitalYear)} − повернено ${Fmt.uah(s.capitalIn)}" else "окремо від ціни життя") },
                { tile(it, "Брутто $per", Fmt.uah(s.grossYear), "ціна життя + капітальні") }))
            // Income: the average on the left, this month's fact on the right; what is expected lives on the income page.
            val hide = k.settings.hideIncome
            val openIncome: (() -> Unit)? = if (hide) null else ({ startActivity(Intent(this@KoshelActivity, KoshelIncomeActivity::class.java)) })
            val incomeNow = ua.wristhub.core.koshel.KIncome.byMonthBySource(entries, listOf(t.take(7)))[t.take(7)]?.values?.sum() ?: 0L
            addView(row(
                { tile(it, "Доходи на місяць", if (hide) "•••••" else Fmt.uah(s.incomeAvg), if (hide) "приховано" else "середнє · джерела ›", ui.ok, openIncome) },
                { if (KoshPeriod.hasNow(period, t)) tile(it, "Доходи цей місяць", if (hide) "•••••" else Fmt.uah(incomeNow), if (hide) "приховано" else "факт досі", ui.ok, openIncome)
                  else tile(it, "Доходи за період", if (hide) "•••••" else Fmt.uah(s.incomeAvg * s.months), "за ${s.months} повних міс", ui.ok, openIncome) }))
            KLife.coverage(k).filter { (b, n) -> n in 1 until s.months }.forEach { (b, n) ->
                addView(ui.label("${if (b == ua.wristhub.core.koshel.Bank.PRIVAT) "Приват" else "Моно"}: дані лише за $n міс — середнє приблизне", 12f, ui.warn))
            }
        }
        if (wealth != null) wealthCards(k, wealth, entries, win, t)
        doubtful(life.pairing)
        missing(life.pairing)
        bars(entries, win)
        groups(entries, win)
        body.addView(LinearLayout(this).apply {
            HubTour.mark(this, "actions")
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0)
            addView(ui.pill("Операції", true, 14f) { KoshelOpsActivity.open(this@KoshelActivity, null) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill("Плани", false, 14f) { startActivity(Intent(this@KoshelActivity, KoshelPlansActivity::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill("+ вручну", false, 14f) { KoshForms.manual(this@KoshelActivity, ui, store, null) { show() } }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        KoshelSync.status(this).takeIf { it.isNotEmpty() }?.let { body.addView(ui.label("Монобанк: $it", 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) }) }
        tourAfterShow()
    }

    /** «Статки» and «Стійкість» on the home: the pulse; the «Статки» screen goes deeper. */
    private fun wealthCards(k: Koshel, w: ua.wristhub.core.koshel.Wealth, entries: List<Entry>, win: List<String>, t: String) {
        val open = { KoshelWealthActivity.open(this) }
        if (k.settings.hideIncome) { card("Статки", "wealth") { addView(ui.label("приховано", 14f, ui.muted)); setOnClickListener { open() } }; return }
        val usd = KoshelUsd.on(k)
        card("Статки", "wealth") {
            addView(row({ tile(it, "Разом", Fmt.uah(w.totalKop), (if (usd) KoshelUsd.of(this@KoshelActivity, w.totalKop) + " · " else "") +
                    (ua.wristhub.core.koshel.KWealth.change(k, t)?.let { c -> (if (c >= 0) "+" else "−") + Fmt.uah(Math.abs(c)) + " за місяць" } ?: "перший місяць"), ui.accent, open) }))
            // Money apart from things: liquid in white, objects in grey.
            addView(row({ tile(it, "Ліквідні", Fmt.uah(w.liquidKop), "гроші, запаси, борги", ui.text, open) },
                { tile(it, "Неліквідні", Fmt.uah(w.illiquidKop), "об'єкти за оцінкою", ui.muted, open) }))
            val stale = (w.liquid + w.illiquid).count { it.stale }; val none = w.illiquid.count { it.note == "без оцінки" }
            listOfNotNull(stale.takeIf { it > 0 }?.let { "застарілих значень: $it" }, none.takeIf { it > 0 }?.let { "без оцінки: $it" },
                "можливо, двічі: ${w.doubles.joinToString()}".takeIf { w.doubles.isNotEmpty() }).takeIf { it.isNotEmpty() }?.let {
                addView(ui.label(it.joinToString(" · "), 12f, ui.warn)) }
            setOnClickListener { open() }
        }
        val avg = KLife.summary(entries, win, t).avg
        val cut = ua.wristhub.core.koshel.KReserve.cuttable(k.settings)
        val basic = ua.wristhub.core.koshel.KReserve.basicAvg(entries, win, cut)
        val burn = ua.wristhub.core.koshel.KBurn.over(entries, win.filter { it < t.substring(0, 7) })
        card("Стійкість", "reserve") {
            addView(row({ tile(it, "Запасів вистачить", ua.wristhub.core.koshel.KReserve.months(w.reserveKop, avg)?.let { m -> KoshelWealthActivity.lasts(m) } ?: "—",
                    ua.wristhub.core.koshel.KReserve.months(w.reserveKop, basic)?.let { m -> "лише базове — ${KoshelWealthActivity.lasts(m)}" } ?: if (w.reserveKop <= 0) "немає ліквідних запасів" else "мало даних про витрати", ui.accent, open) },
                { tile(it, "Проїдаємо", burn?.ratio?.let { r -> "${Math.round(r * 100)} %" } ?: "—", burn?.ratio?.let { "доходу; решта — заощадження" } ?: "потрібні доходи й витрати", ui.text, open) }))
            ua.wristhub.core.koshel.KReserve.cuts(entries, win, cut).take(3).takeIf { it.isNotEmpty() }?.let { cuts ->
                addView(ui.label("урізати в скруту: " + cuts.joinToString(" · ") { (g, v) -> "${KCats.groupName(g)} ${Fmt.uah(v)}" }, 12.5f, ui.muted)) }
            setOnClickListener { open() }
        }
    }

    private fun doubtful(pairing: ua.wristhub.core.koshel.Pairing) {
        val d = pairing.doubtful.filter { it.second.isNotEmpty() }
        if (d.isEmpty()) return
        card("Можливі збіги · ${d.size}") {
            addView(ui.label("Запис застосунку схожий на кілька операцій банку — вибери, яка це.", 12.5f, ui.muted))
            d.take(5).forEach { (rec, ops) ->
                addView(ui.pill("${rec.title} · ${Fmt.uah(rec.kop)}", false, 13f) { KoshForms.pickPair(this@KoshelActivity, ui, store, rec, ops) { show() } }.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            }
        }
    }

    /** Card records with no bank operation: not counted (the bank is the truth) — a sign something is off. */
    private fun missing(pairing: ua.wristhub.core.koshel.Pairing) {
        // Fresh ones within their week: waiting for the bank, said so rather than hidden.
        pairing.pending.sortedByDescending { it.date }.takeIf { it.isNotEmpty() }?.let { p ->
            card("Очікують пари · ${p.size}") {
                addView(ui.label("Свіжі записи застосунків: банк ще не показав їхньої операції. Без пари після свого вікна (тиждень; місячні — до кінця наступного місяця) — у витратах, а карткові — сигналом.", 12.5f, ui.muted))
                p.take(5).forEach { r -> addView(ui.label("${Fmt.dmy(r.date)} · ${r.title} · ${Fmt.uah(r.kop)}", 13f).apply { setPadding(0, ui.dp(4), 0, 0); setOnClickListener { PlanLinks.open(this@KoshelActivity, r.ref) } }) }
            }
        }
        val m = pairing.missing.sortedByDescending { it.date }
        if (m.isEmpty()) return
        card("Карткові записи без операції · ${m.size}") {
            addView(ui.label("Записано «карткою», але банк такої операції не показав — у витрати не йде. Перевір суму й дату, рахунок або «Чим оплачено».", 12.5f, ui.muted))
            m.take(8).forEach { r ->
                addView(ui.pill("${Fmt.dmy(r.date)} · ${r.title} · ${Fmt.uah(r.kop)}", false, 13f) { PlanLinks.open(this@KoshelActivity, r.ref) }
                    .apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            }
            if (m.size > 8) addView(ui.label("і ще ${m.size - 8}", 12.5f, ui.muted))
        }
    }

    private fun bars(entries: List<Entry>, win: List<String>) {
        val months = win.filter { m -> entries.any { it.month == m } }
        if (months.size < 2) return
        card("По місяцях", "bars") {
            val groups = KCats.GROUPS.map { it.first }.filter { it != "transfer" && it != "income" }
            addView(MonthBarsView(this@KoshelActivity).apply {
                money = true
                bars = months.map { m -> val g = KLife.monthGroups(entries, m); MonthBarsView.Bar(m, groups.mapNotNull { gr -> g[gr]?.let { colorOf(gr) to it / 100f } }) }
            }, LinearLayout.LayoutParams(-1, ui.dp(170)))
            val used = groups.filter { gr -> months.any { KLife.monthGroups(entries, it).containsKey(gr) } }
            addView(ui.legend(this@KoshelActivity, used.map { LegendItem(colorOf(it), KCats.groupName(it)) }, columns = 2, notes = listOf("₴; без переказів і капітальних")))
        }
    }

    private fun groups(entries: List<Entry>, win: List<String>) {
        val g = KLife.byGroup(entries, win)
        if (g.isEmpty()) return
        val total = g.values.sum().coerceAtLeast(1)
        card("Куди йдуть гроші · на місяць", "groups") {
            g.entries.sortedByDescending { it.value }.forEach { (gr, v) ->
                addView(LinearLayout(this@KoshelActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8)); isClickable = true
                    addView(android.view.View(this@KoshelActivity).apply { background = ui.round(colorOf(gr), 4) }, LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply { rightMargin = ui.dp(10) })
                    addView(ui.label(KCats.groupName(gr), 15f), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label("${Fmt.uah(v)}  ${Math.round(v * 100.0 / total)} %", 14f))
                    setOnClickListener { KoshelGroupActivity.open(this@KoshelActivity, gr) }
                })
            }
        }
    }

    companion object {
        const val ACTION = "ua.wristhub.KOSHEL"
        private val COLORS = mapOf("home" to "#5B8DEF", "transport" to "#FF7A1A", "food" to "#4CC38A", "health" to "#F25F5C", "kids" to "#FFC940",
            "clothes" to "#C77DFF", "comm" to "#2EC4B6", "fun" to "#E9A6A6", "travel" to "#A3D9A5", "gifts" to "#FFA226", "tax" to "#E0E0E0",
            "renovation" to "#B08968", "cash" to "#8D99AE", "people" to "#D4A5FF", "good" to "#FFE66D", "army" to "#4F772D", "safety" to "#9D0208", "parents" to "#F4A261", "hobby" to "#00B4D8", "tech" to "#E85D9E", "shopping" to "#B8E04A", "other" to "#5C6670")
        fun colorOf(group: String): Int = Color.parseColor(COLORS[group] ?: "#5C6670")
        fun open(ctx: Context) = ctx.startActivity(Intent(ctx, KoshelActivity::class.java))
    }
}
