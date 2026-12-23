package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.kursy.Kursy
import ua.wristhub.core.money.RateSource

/** One source's history: a line over 30 days / 90 days / a year, then the days, newest first. */
class KursyHistoryActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var body: LinearLayout
    private lateinit var source: RateSource
    private var days = 30

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "kursy")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        source = RateSource.values().firstOrNull { it.name == intent.getStringExtra(EXTRA) } ?: run { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, null, "Курс · ${KursyActivity.name(source)}"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
    }

    private fun show() {
        body.removeAllViews()
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; setPadding(0, ui.dp(12), 0, 0)
            listOf(30 to "30 днів", 90 to "90 днів", 365 to "рік").forEach { (d, t) ->
                addView(ui.pill(t, d == days, 13f) { days = d; show() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) })
            }
        })
        val h = Kursy.history(KursyStore(this).read(), source, KursyStore.today().toString(), days)
        if (h.size >= 2) body.addView(ui.cardBox().apply {
            val vals = h.reversed().map { it.rate }
            addView(LinearLayout(this@KursyHistoryActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(ui.label("мін ${Fmt.dec(vals.min(), 2)} · макс ${Fmt.dec(vals.max(), 2)}", 12.5f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.label("${Fmt.dm(h.last().date)} — ${Fmt.dm(h.first().date)}", 12.5f, ui.muted))
            })
            addView(TrendView(this@KursyHistoryActivity, vals, ui.accent, ui.muted), LinearLayout.LayoutParams(-1, ui.dp(160)).apply { topMargin = ui.dp(6) })
        })
        if (h.isEmpty()) {
            body.addView(ui.label(if (source == RateSource.NBU) "Ще немає збережених курсів." else "Ще немає збережених курсів — місто збирається з дня, коли «Курси» його вперше завантажили.", 14f, ui.muted).apply { setPadding(0, ui.dp(14), 0, 0) })
            return
        }
        body.addView(ui.cardBox().apply {
            h.forEach { d ->
                addView(LinearLayout(this@KursyHistoryActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(5), 0, ui.dp(5))
                    addView(ui.label(Fmt.dmy(d.date) + (if (d.manual) " · вручну" else "") +
                        (if (d.buy != null && d.sell != null) "  ${Fmt.dec(d.buy!!, 2)} / ${Fmt.dec(d.sell!!, 2)}" else ""), 14f, ui.muted), LinearLayout.LayoutParams(0, -2, 1f))
                    d.change?.takeIf { kotlin.math.abs(it) >= 0.005 }?.let { ch -> addView(ui.label((if (ch > 0) "▲ " else "▼ ") + Fmt.dec(kotlin.math.abs(ch), 2), 12.5f, if (ch > 0) ui.warn else ui.ok).apply { setPadding(0, 0, ui.dp(12), 0) }) }
                    addView(ui.label(Fmt.dec(d.rate, 2), 16f, bold = true))
                })
            }
        })
    }

    companion object {
        private const val EXTRA = "source"
        fun open(c: Context, s: RateSource) = c.startActivity(Intent(c, KursyHistoryActivity::class.java).putExtra(EXTRA, s.name))
    }
}
