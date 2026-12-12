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

    private val meter get() = store.meters.firstOrNull { it.id == intent.getStringExtra("meter") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                addView(ui.label("${m.icon} ${m.name} · ${if (m.voltageClass == 1) "І" else "ІІ"} клас · ${if (m.vat) "з ПДВ" else "без ПДВ"}", 13f, ui.muted))
            })
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ui.cardBox().apply { addView(list) })
        more = ui.pill("Ще 12 місяців", false) { load(12) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) } }
        root.addView(more)
        setContentView(ui.page(root))
        show()
        if (store.allMonths.size < 12) load(12)
    }

    private fun show() {
        val m = meter ?: return
        list.removeAllViews()
        val rows = TariffModel.history(m, store.allMonths)
        val max = rows.maxOfOrNull { it.kopExVat } ?: 1.0
        rows.forEach { r ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(7), 0, ui.dp(7))
                addView(ui.label(r.month, 14f), LinearLayout.LayoutParams(ui.dp(118), -2))
                // A bar proportional to the price: the trend at a glance.
                addView(android.view.View(this@TarifyHistoryActivity).apply { background = ui.round(ui.accent, 4); alpha = 0.75f },
                    LinearLayout.LayoutParams(0, ui.dp(10), (r.kopExVat / max).toFloat().coerceAtLeast(0.05f)))
                addView(android.view.View(this@TarifyHistoryActivity), LinearLayout.LayoutParams(0, 1, (1 - r.kopExVat / max).toFloat()))
                addView(ui.label(r.price, 15f, bold = true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(ui.dp(84), -2))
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
}
