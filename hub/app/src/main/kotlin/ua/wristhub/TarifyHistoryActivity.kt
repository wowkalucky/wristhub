package ua.wristhub

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.InMemoryResponseCache
import ua.wristhub.core.tarify.TariffHistoryFetch
import ua.wristhub.core.tarify.TariffModel

/** Monthly non-household prices for one metering point, newest first, loaded 12 months at a time and kept for good. */
class TarifyHistoryActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: TarifyStore
    private lateinit var list: LinearLayout
    private lateinit var more: android.widget.Button
    private var loading = false
    private var exhausted = false

    private val gas get() = meter?.category == ua.wristhub.core.tarify.Category.GAS
    private val meter get() = store.meters.firstOrNull { it.id == intent.getStringExtra("meter") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "tarify")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = TarifyStore(this)
        val m = meter ?: return finish()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(LinearLayout(this@TarifyHistoryActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.label("Історія цін", 24f, bold = true))
                addView(ui.label(if (gas) "${m.icon} ${m.name} · ${m.supplier} · з ПДВ, за м³" else "${m.icon} ${m.name} · ${if (m.voltageClass == 1) "І" else "ІІ"} клас · ${if (m.vat) "з ПДВ" else "без ПДВ"}", 13f, ui.muted))
            })
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ui.cardBox().apply { addView(list) })
        more = ui.pill("Ще 12 місяців", false) { load(12) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } }
        root.addView(more)
        setContentView(ui.page(root))
        show()
        // Gas: fetch whatever is missing back to the archive start (nothing to do once all is cached).
        if (gas || store.allMonths.size < 12) load(12)
    }

    private fun show() {
        val m = meter ?: return
        list.removeAllViews()
        val rows = if (gas) ua.wristhub.core.tarify.GasModel.history(m, store.gas) else TariffModel.history(m, store.allMonths)
        val chart = if (gas) ua.wristhub.core.tarify.GasModel.totals(m, store.gas) else rows.reversed().map { it.kopExVat }
        if (chart.size >= 2) list.addView(TrendView(this, chart, ui.accent, ui.muted),
            LinearLayout.LayoutParams(-1, ui.dp(120)).apply { bottomMargin = ui.dp(8) })
        rows.forEach { r ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(7), 0, ui.dp(7))
                addView(LinearLayout(this@TarifyHistoryActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.label(r.month, 15f))
                    r.detail?.let { addView(ui.label(it, 11.5f, ui.muted)) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.label(r.price, 16f, bold = true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(ui.dp(96), -2))
                addView(ui.label(r.change ?: "", 12f, if (r.change?.startsWith("▼") == true) ui.ok else ui.warn).apply { gravity = Gravity.END },
                    LinearLayout.LayoutParams(ui.dp(72), -2))
            })
        }
        more.text = when { loading -> "Завантажую…"; exhausted -> "Це вся історія"; else -> "Ще 12 місяців" }
        more.isEnabled = !loading && !exhausted
    }

    /** Fetches the next [n] months older than what we have; each page is kept for good. */
    private fun load(n: Int) {
        if (loading) return
        loading = true; show()
        if (gas) return loadGas(n)
        Thread {
            val f = TariffHistoryFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() })
            val known = store.allMonths.map { it.month }.toSet()
            val todo = f.links().filter { it.month !in known }.take(n)
            val got = todo.mapNotNull { f.month(it) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                store.history = store.history + got
                loading = false; exhausted = todo.isEmpty()
                if (todo.isNotEmpty() && got.isEmpty()) android.widget.Toast.makeText(this, "Не вдалося завантажити", android.widget.Toast.LENGTH_SHORT).show()
                show()
            }
        }.start()
    }
    /** Gas: the [n] months before the oldest one we have, back to Minfin's first month for the city; each kept for good. */
    private fun loadGas(n: Int) {
        loading = true
        Thread {
            val f = ua.wristhub.core.tarify.GasFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() })
            val now = java.time.YearMonth.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV)
            val known = store.gas.map { it.month }.toSet()
            val todo = generateSequence(now) { it.minusMonths(1) }.takeWhile { !it.isBefore(ua.wristhub.core.tarify.MinfinGas.FIRST) }
                .filter { it.toString() !in known }.take(n).toList()
            val got = todo.mapNotNull { f.month(it) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                store.gas = store.gas + got
                loading = false; exhausted = todo.isEmpty()
                if (!exhausted && got.isNotEmpty()) { show(); return@runOnUiThread loadGas(n) } // the whole archive, a batch at a time
                if (todo.isNotEmpty() && got.isEmpty()) android.widget.Toast.makeText(this, "Не вдалося завантажити", android.widget.Toast.LENGTH_SHORT).show()
                show()
            }
        }.start()
    }
}

/** Price line, oldest → newest, scaled between the cheapest and the dearest month; the last point is marked. */
class TrendView(ctx: android.content.Context, private val values: List<Double>, private val line: Int, private val grid: Int) : android.view.View(ctx) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: android.graphics.Canvas) {
        val pad = 12f * resources.displayMetrics.density
        val w = width - 2 * pad; val h = height - 2 * pad
        val min = values.min(); val max = values.max(); val span = if (max > min) max - min else 1.0
        fun x(i: Int) = pad + w * i / (values.size - 1)
        fun y(v: Double) = (pad + h - h * (v - min) / span).toFloat()
        p.color = grid; p.alpha = 60; p.strokeWidth = 2f
        c.drawLine(pad, y(min), pad + w, y(min), p); c.drawLine(pad, y(max), pad + w, y(max), p)
        p.alpha = 255; p.color = line; p.strokeWidth = 5f; p.style = android.graphics.Paint.Style.STROKE; p.strokeJoin = android.graphics.Paint.Join.ROUND
        val path = android.graphics.Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
        c.drawPath(path, p)
        p.style = android.graphics.Paint.Style.FILL
        c.drawCircle(x(values.size - 1), y(values.last()), 9f, p)
    }
}
