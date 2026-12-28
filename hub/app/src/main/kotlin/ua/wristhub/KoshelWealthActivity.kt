package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import ua.wristhub.core.koshel.Asset
import ua.wristhub.core.koshel.AssetKind
import ua.wristhub.core.koshel.AssetValue
import ua.wristhub.core.koshel.KBurn
import ua.wristhub.core.koshel.KCats
import ua.wristhub.core.koshel.KLife
import ua.wristhub.core.koshel.KReserve
import ua.wristhub.core.koshel.KWealth
import ua.wristhub.core.koshel.Koshel
import ua.wristhub.core.koshel.Wealth
import ua.wristhub.core.koshel.WealthLine

/**
 * «Статки»: liquid money (Monobank cards and jars by themselves, the rest typed with a date) and the objects of «Колеса»,
 * «Будови», «Оселі» at their estimates; the monthly snapshots; how long the reserves last; the burn rate.
 */
class KoshelWealthActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout
    private var gen = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Статки"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun show() {
        val g = ++gen
        if (body.childCount == 0) body.addView(ui.label("Рахую…", 14f, ui.muted).apply { setPadding(0, ui.dp(16), 0, 0) })
        Thread {
            val k0 = store.load()
            val w = store.wealth(k0)
            store.snapshot(w)
            val (k, life) = store.life()
            runOnUiThread { if (!isDestroyed && g == gen) render(k, w, life.entries) }
        }.start()
    }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { addView(ui.label(title, 15f, bold = true)); fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun big(into: LinearLayout, value: String, caption: String) {
        into.addView(ui.label(value, 21f, ui.accent, bold = true).apply { setPadding(0, ui.dp(6), 0, 0) })
        into.addView(ui.label(caption, 12f, ui.muted))
    }

    private var dual = false
    private fun usdLine(kop: Long) = if (dual) " · " + KoshelUsd.of(this, kop) else ""

    private fun render(k: Koshel, w: Wealth, entries: List<ua.wristhub.core.koshel.Entry>) {
        body.removeAllViews()
        if (k.settings.hideIncome) { body.addView(ui.label("Статки приховано (👁 на головному екрані «Кошелів»).", 15f, ui.muted).apply { setPadding(0, ui.dp(16), 0, 0) }); return }
        val t = KoshelStore.today().toString()
        dual = KoshelUsd.on(k)
        card("Разом") {
            addView(LinearLayout(this@KoshelWealthActivity).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(LinearLayout(this@KoshelWealthActivity).apply { orientation = LinearLayout.VERTICAL; big(this, Fmt.uah(w.totalKop), "статки" + usdLine(w.totalKop)) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(LinearLayout(this@KoshelWealthActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    big(this, Fmt.uah(w.liquidKop), "ліквідні"); big(this, Fmt.uah(w.illiquidKop), "неліквідні")
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            // The month's change, with what is only the dollar rate moving said apart.
            addView(ui.label(KWealth.changeSplit(k, t)?.let { (c, fx) -> (if (c >= 0) "+" else "−") + Fmt.uah(Math.abs(c)) + " за місяць" +
                (if (fx != 0L) " (з них курс долара ${if (fx >= 0) "+" else "−"}${Fmt.uah(Math.abs(fx))})" else "") }
                ?: "зміна з'явиться наступного місяця", 13f).apply { setPadding(0, ui.dp(8), 0, 0) })
            // Dollars are valued at today's НБУ; an older day's rate says so.
            ua.wristhub.core.money.RateBook(KursyStore(this@KoshelWealthActivity).read()).todayWithNote(ua.wristhub.core.money.RateSource.NBU, t)?.second?.let { addView(ui.label("Долари — $it (НБУ)", 12.5f, ui.warn)) }
            w.doubles.takeIf { it.isNotEmpty() }?.let { addView(ui.label("Можливо, рахується двічі: ${it.joinToString()} — оцінку лиши в одному застосунку.", 12.5f, ui.warn)) }
        }
        card("Ліквідні") {
            addView(ui.label("Картки й банки Моно — самі; решту (готівка, депозит, рахунок ФОП, картки Привату) — «+ запас», з датою.", 12f, ui.muted))
            w.liquid.forEach { line(this, k, it) }
            addView(ui.pill("+ запас", true, 14f) { assetForm(k, null) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        }
        card("Неліквідні") {
            addView(ui.label("Транспорт, оселі й об'єкти будов за орієнтовною ринковою ціною — вписується у формі об'єкта в його застосунку.", 12f, ui.muted))
            if (w.illiquid.isEmpty()) addView(ui.label("Немає об'єктів у «Колесах», «Будовах» чи «Оселях».", 13f, ui.muted))
            w.illiquid.forEach { line(this, k, it) }
        }
        if (k.wealth.size > 1) card("Як змінюються") {
            addView(MonthBarsView(this@KoshelWealthActivity).apply {
                money = true; highlight = t.substring(0, 7)
                bars = k.wealth.map { MonthBarsView.Bar(it.month, listOf(ui.ok to it.liquidKop / 100f, Color.parseColor("#5B8DEF") to it.illiquidKop / 100f)) }
            }, LinearLayout.LayoutParams(-1, ui.dp(160)).apply { topMargin = ui.dp(6) })
            addView(ui.legend(this@KoshelWealthActivity, listOf(LegendItem(ui.ok, "ліквідні"), LegendItem(Color.parseColor("#5B8DEF"), "неліквідні")), notes = listOf("₴, на кінець місяця")))
        }
        reserve(k, w, entries, t)
        burn(entries, t)
    }

    private fun line(into: LinearLayout, k: Koshel, l: WealthLine) = into.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
        addView(LinearLayout(this@KoshelWealthActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.label(l.name, 15f, if (l.counted) ui.text else ui.muted))
            val sub = listOfNotNull(l.native.takeIf { it != "—" && l.kop != null && !l.native.endsWith("₴") }, l.on?.let { "від ${Fmt.dmy(it)}" },
                l.note.takeIf { it.isNotEmpty() }, "застаріло — онови".takeIf { l.stale }, "не в запасах".takeIf { l.liquid && !l.reserve && l.kop != null && l.counted }).joinToString(" · ")
            if (sub.isNotEmpty()) addView(ui.label(sub, 12f, if (l.stale || l.note == "борг") ui.warn else ui.muted))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ui.label(l.kop?.let { Fmt.uah(it) } ?: "—", 15f, if (l.counted) ui.text else ui.muted))
        setOnClickListener {
            when {
                l.ref.startsWith("asset:") -> k.assets.firstOrNull { "asset:${it.id}" == l.ref }?.let { assetForm(k, it) }
                l.ref.startsWith("kolesa-deal:") || l.ref.startsWith("builds-deal:") -> android.widget.Toast.makeText(this@KoshelWealthActivity,
                    if (l.app == "kolesa") "Борг за домовленістю — «Колеса» → домовленості; платежі зменшують його" else "Зобов'язання за домовленістю «Будов» — показано, не віднімається", android.widget.Toast.LENGTH_LONG).show()
                l.liquid -> toggleReserve(l)
                else -> android.widget.Toast.makeText(this@KoshelWealthActivity, "Оцінка — у формі об'єкта: ${when (l.app) { "kolesa" -> "«Колеса» → ⚙ → транспорт"; "oseli" -> "«Оселі» → ⚙ → оселя"; else -> "«Будови» → ⚙ → об'єкт" }}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    })

    /** A Monobank card or jar: counted in the reserves or set aside. */
    private fun toggleReserve(l: WealthLine) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(l.name)
            .setMessage(if (l.reserve) "Не рахувати в запасах (наприклад, банка на окрему ціль)? У статках лишиться." else "Рахувати в запасах?")
            .setPositiveButton(if (l.reserve) "Не рахувати" else "Рахувати") { _, _ ->
                val id = l.ref.substringAfter(':')
                store.update { k -> if (l.ref.startsWith("jar:")) k.copy(jars = k.jars.map { if (it.id == id) it.copy(reserve = !it.reserve) else it })
                    else k.copy(accounts = k.accounts.map { if (it.id == id) it.copy(reserve = !it.reserve) else it }) }
                show()
            }.setNegativeButton("Скасувати", null).show()
    }

    /** A hand asset: new, or a new value today (each value stays in its history), set aside, removed. */
    private fun assetForm(k: Koshel, a: Asset?) {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val name = EditText(this).apply { hint = "Назва (Готівка $, Депозит, Рахунок ФОП…)"; setText(a?.name ?: ""); setTextColor(ui.text) }.also { v.addView(it) }
        var kind = a?.kind ?: AssetKind.CASH; var usd = a?.currency == "USD"
        val kinds = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { v.addView(it) }
        val curs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { v.addView(it) }
        val names = mapOf(AssetKind.CASH to "готівка", AssetKind.DEPOSIT to "депозит", AssetKind.ACCOUNT to "рахунок", AssetKind.OTHER to "інше")
        fun paint() {
            kinds.removeAllViews(); curs.removeAllViews()
            AssetKind.values().forEach { x -> kinds.addView(ui.pill(names.getValue(x), x == kind, 12f) { kind = x; paint() }.fit(12f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4); topMargin = ui.dp(6) }) }
            listOf(false to "₴", true to "$").forEach { (u, n) -> curs.addView(ui.pill(n, u == usd, 13f) { usd = u; paint() }, LinearLayout.LayoutParams(ui.dp(56), -2).apply { rightMargin = ui.dp(6); topMargin = ui.dp(6) }) }
        }
        paint()
        val amount = EditText(this).apply { hint = "Сума сьогодні"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; setTextColor(ui.text)
            a?.latest?.let { setText(ua.wristhub.core.money.MoneyInput.plain(it.amount)) } }.also { v.addView(it) }
        a?.latest?.let { v.addView(ui.label("Останнє значення — від ${Fmt.dmy(it.date)}; нове ляже з сьогоднішньою датою.", 12f, ui.muted)) }
        val b = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(if (a == null) "Новий запас" else a.name)
            .setView(android.widget.ScrollView(this).apply { addView(v) })
            .setPositiveButton("Зберегти") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { a?.name ?: names.getValue(kind) }
                val minor = ua.wristhub.core.money.MoneyInput.money(amount.text.toString())
                val t = KoshelStore.today().toString()
                store.update { kk ->
                    val base = a ?: Asset(KForms.newId(), n, kind)
                    val vals = if (minor == null || base.latest?.let { it.amount == minor } == true) base.values else base.values.filter { it.date != t } + AssetValue(t, minor)
                    val na = base.copy(name = n, kind = kind, currency = if (usd) "USD" else "UAH", values = vals)
                    kk.copy(assets = if (a == null) kk.assets + na else kk.assets.map { if (it.id == na.id) na else it })
                }
                show()
            }.setNegativeButton("Скасувати", null)
        if (a != null) b.setNeutralButton(if (a.reserve) "Не рахувати…" else "Ще…") { _, _ ->
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(a.name)
                .setItems(arrayOf(if (a.reserve) "Не рахувати в запасах" else "Рахувати в запасах", "Видалити")) { _, i ->
                    store.update { kk -> if (i == 0) kk.copy(assets = kk.assets.map { if (it.id == a.id) it.copy(reserve = !it.reserve) else it }) else kk.copy(assets = kk.assets.filter { it.id != a.id }) }
                    show()
                }.show()
        }
        b.show()
    }

    /** How long the reserves last; the groups to cut first (switch to mark a group basic or cuttable). */
    private fun reserve(k: Koshel, w: Wealth, entries: List<ua.wristhub.core.koshel.Entry>, t: String) {
        val win = store.period.months(t)
        val avg = KLife.summary(entries, win, t).avg
        val cut = KReserve.cuttable(k.settings)
        val basic = KReserve.basicAvg(entries, win, cut)
        card("Стійкість") {
            addView(ui.label("Ліквідні запаси проти ціни життя (${KoshPeriod.label(store.period)}). В скруту можна урізати позначене.", 12f, ui.muted))
            addView(LinearLayout(this@KoshelWealthActivity).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(LinearLayout(this@KoshelWealthActivity).apply { orientation = LinearLayout.VERTICAL
                    big(this, KReserve.months(w.reserveKop, avg)?.let { lasts(it) } ?: "—", "за повної ціни · ${Fmt.uah(avg)}/міс")
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(LinearLayout(this@KoshelWealthActivity).apply { orientation = LinearLayout.VERTICAL
                    big(this, KReserve.months(w.reserveKop, basic)?.let { lasts(it) } ?: "—", "лише базове · ${Fmt.uah(basic)}/міс")
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            if (w.reserveKop <= 0) addView(ui.label("Запасів немає — додай «+ запас» або підключи Моно.", 13f, ui.warn))
            addView(ui.label("Групи: перемикач — «можна урізати»", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
            KLife.byGroup(entries, win).toList().sortedByDescending { it.second }.forEach { (g, v) ->
                addView(LinearLayout(this@KoshelWealthActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(4), 0, ui.dp(4))
                    addView(ui.label(KCats.groupName(g), 14f, if (g in cut) ui.accent else ui.text), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(Fmt.uah(v) + "/міс", 13f, ui.muted).apply { setPadding(0, 0, ui.dp(8), 0) })
                    addView(ui.switch(g in cut) { on -> store.update { kk -> kk.copy(settings = kk.settings.copy(cuttable = KReserve.cuttable(kk.settings).let { if (on) it + g else it - g })) }; show() })
                })
            }
        }
    }

    /** «Норма проїдання»: the share of income the cost of life eats, by month and over the period. */
    private fun burn(entries: List<ua.wristhub.core.koshel.Entry>, t: String) {
        val win = store.period.months(t).filter { it < t.substring(0, 7) } // full months only: a month in progress has its salary or bills not yet in
        val ms = KBurn.monthly(entries, win)
        val over = KBurn.over(entries, win)
        card("Проїдання") {
            if (over?.ratio == null) { addView(ui.label("Потрібні місяці і з доходом, і з витратами.", 13f, ui.muted)); return@card }
            addView(LinearLayout(this@KoshelWealthActivity).apply {
                orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
                addView(LinearLayout(this@KoshelWealthActivity).apply { orientation = LinearLayout.VERTICAL; big(this, "${Math.round(over.ratio!! * 100)} %", "доходу йде на життя") }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(LinearLayout(this@KoshelWealthActivity).apply { orientation = LinearLayout.VERTICAL
                    val months = ms.count { it.ratio != null }.coerceAtLeast(1)
                    big(this, Fmt.uah(over.savedKop / months) + "/міс", "лишається (без капітальних)") }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(MonthBarsView(this@KoshelWealthActivity).apply {
                highlight = t.substring(0, 7)
                bars = ms.map { b -> MonthBarsView.Bar(b.month, b.ratio?.let { r -> listOf((if (r > 1.0) Color.parseColor("#E5484D") else ui.accent) to (r * 100).toFloat()) } ?: emptyList()) }
                average = (over.ratio!! * 100).toFloat()
            }, LinearLayout.LayoutParams(-1, ui.dp(150)).apply { topMargin = ui.dp(8) })
            addView(ui.legend(this@KoshelWealthActivity, listOf(LegendItem(ui.accent, "частка доходу, %"), LegendItem(Color.parseColor("#E5484D"), "витрати більші за дохід")), columns = 1))
        }
    }

    companion object {
        fun open(c: Context) = c.startActivity(Intent(c, KoshelWealthActivity::class.java))
        /** «на 3,4 міс.», under a month — in days. */
        fun lasts(m: Double): String = if (m < 1.0) "на ${Math.round(m * 30.4)} дн." else "на ${Fmt.dec(m, 1)} міс."
    }
}
