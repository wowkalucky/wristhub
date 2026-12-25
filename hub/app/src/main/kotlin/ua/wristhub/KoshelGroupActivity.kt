package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KCats
import ua.wristhub.core.koshel.KLife

/** One group in time: its months, categories with averages, the biggest of this month, what grew. */
class KoshelGroupActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout
    private lateinit var group: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        group = intent.getStringExtra(EXTRA_GROUP) ?: return finish()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, KCats.groupName(group)))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply { addView(ui.label(title, 15f, bold = true)); fill() },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        val t = KoshelStore.today().toString()
        val all = store.entries(k, store.records(k), t)
        val entries = all.filter { it.group == group }
        val period = store.period
        val win = period.months(t)
        body.addView(KoshPeriod.bar(this, ui, store, KLife.years(all), all.map { it.month }) { show() })
        body.addView(ui.label(KoshPeriod.label(period), 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        val months = win.filter { m -> entries.any { it.month == m } }
        if (months.size >= 2) card("По місяцях") {
            addView(MonthBarsView(this@KoshelGroupActivity).apply {
                money = true
                bars = months.map { m -> MonthBarsView.Bar(m, listOf(KoshelActivity.colorOf(group) to (KLife.monthGroups(entries, m)[group] ?: 0L) / 100_000f)) }
            }, LinearLayout.LayoutParams(-1, ui.dp(150)))
            addView(ui.label("тис. ₴", 12f, ui.muted))
        }
        val cats = KLife.byCategory(all, group, win)
        if (cats.isNotEmpty()) card("Категорії · на місяць") {
            cats.entries.sortedByDescending { it.value }.forEach { (c, v) -> addView(ui.label("${KCats.byId(c)?.name ?: c}  ${Fmt.uah(v)}", 14.5f).apply { setPadding(0, ui.dp(4), 0, ui.dp(4)) }) }
        }
        val years = KLife.byYear(all) { it.group == group }
        if (years.size >= 2 || (years.size == 1 && period.kind != ua.wristhub.core.koshel.KPeriod.Kind.YEAR)) card("За роками") {
            years.forEach { y ->
                addView(ui.label("${y.year}  ${Fmt.uah(y.total)}  ·  ≈ ${Fmt.uah(y.avg)}/міс · ${y.months} міс", 14.5f, bold = true).apply { setPadding(0, ui.dp(6), 0, 0) })
                val top = KLife.topTitles(all, (1..12).map { "%d-%02d".format(y.year, it) }, 3) { it.group == group }
                if (top.isNotEmpty()) addView(ui.label(top.joinToString(" · ") { (n, v) -> "${n.take(28)} ${Fmt.uah(v)}" }, 12.5f, ui.muted))
            }
        }
        val cur = t.take(7)
        val now = KoshPeriod.hasNow(period, t)
        val grew = if (!now) emptyList() else KLife.grew(all, cur, win).filter { (c, _) -> c.substringBefore('.') == group }.take(5)
        if (grew.isNotEmpty()) card("Цього місяця більше, ніж зазвичай") {
            grew.forEach { (c, d) -> addView(ui.label("${KCats.byId(c)?.name ?: c}  +${Fmt.uah(d)}", 14.5f, ui.warn)) }
        }
        val big = if (!now) emptyList() else KLife.biggest(entries, cur, 10)
        if (big.isNotEmpty()) card("Найбільші цього місяця") {
            big.forEach { e -> addView(ui.label("${Fmt.dm(e.date)} · ${e.title} — ${Fmt.uah(-e.kop)}", 14f).apply { setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
        }
        body.addView(ui.pill("Усі операції групи", false, 14f) { KoshelOpsActivity.open(this, group) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
    }

    companion object {
        private const val EXTRA_GROUP = "group"
        fun open(ctx: Context, group: String) = ctx.startActivity(Intent(ctx, KoshelGroupActivity::class.java).putExtra(EXTRA_GROUP, group))
    }
}
