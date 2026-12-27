package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import java.time.YearMonth
import ua.wristhub.core.oseli.Basis
import ua.wristhub.core.oseli.Sign

/**
 * «Внести місяць»: every visible type of a home for one month — entered ones ticked; tap opens the charge, and after a
 * save the next one not entered yet opens by itself. The fastest way when the bills are at hand.
 */
class OseliMonthActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: OseliStore
    private lateinit var body: LinearLayout
    private var homeId: String? = null
    private lateinit var month: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "oseli")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = OseliStore(this)
        val o = store.load()
        homeId = intent.getStringExtra(EXTRA_HOME)?.takeIf { id -> o.homes.any { it.id == id } }
            ?: store.homeOf(o).takeIf { it != OseliStore.ALL } ?: o.homes.firstOrNull { !it.hidden }?.id
        // Bills arrive for the month just gone.
        month = savedInstanceState?.getString("month") ?: YearMonth.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV).minusMonths(1).toString()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_oseli, "Внести місяць"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("month", month) }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun show(): List<String> {
        body.removeAllViews()
        val o = store.load()
        val h = o.homes.firstOrNull { it.id == homeId } ?: run { body.addView(ui.label("Спершу додай оселю.", 15f)); return emptyList() }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, 0)
            addView(ui.pill("‹", false, 18f) { month = YearMonth.parse(month).minusMonths(1).toString(); show() }, LinearLayout.LayoutParams(ui.dp(56), -2))
            addView(ui.label(OForms.monthName(month), 20f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.pill("›", false, 18f) { month = YearMonth.parse(month).plusMonths(1).toString(); show() }, LinearLayout.LayoutParams(ui.dp(56), -2))
        })
        body.addView(ui.label(h.name, 13f, ui.muted).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(2), 0, ui.dp(6)) }, LinearLayout.LayoutParams(-1, -2))
        val ts = o.types.filter { it.homeId == h.id && !it.hidden }.sortedBy { it.sign }
        val missing = mutableListOf<String>()
        body.addView(ui.cardBox().apply {
            ts.forEach { t ->
                val cs = o.charges.filter { it.typeId == t.id && it.month == month }
                if (cs.isEmpty() && !t.irregular && (t.yearMonth == null || java.time.YearMonth.parse(month).monthValue == t.yearMonth)) missing += t.id
                addView(LinearLayout(this@OseliMonthActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, ui.dp(10)); isClickable = true
                    addView(ui.label(if (cs.isEmpty()) "○" else "✓", 18f, if (cs.isEmpty()) ui.muted else ui.ok).apply { setPadding(0, 0, ui.dp(12), 0) })
                    addView(LinearLayout(this@OseliMonthActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(t.name, 15.5f))
                        val hint = when (t.basis) { Basis.METERED -> "показник · ${t.unit}"; Basis.PER_PERSON -> "на людину"; Basis.FIXED -> if (t.irregular) "нерегулярна" else "сума" }
                        addView(ui.label(hint + if (t.sign == Sign.INCOME) " · дохід" else "", 12f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(if (cs.isEmpty()) "—" else Fmt.uah(cs.sumOf { it.kop }), 15f))
                    setOnClickListener { open(t.id, cs.firstOrNull()?.id) }
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        body.addView(ui.label(if (missing.isEmpty()) "Місяць заповнено." else "Не внесено: ${missing.size}. Нерегулярні — лише коли були.", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
        return missing
    }

    private fun open(typeId: String, chargeId: String?, chain: Boolean = chargeId == null) {
        val o = store.load()
        val t = o.types.first { it.id == typeId }
        OForms.charge(this, ui, store, t, month, o.charges.firstOrNull { it.id == chargeId }) { saved ->
            val missing = show()
            if (saved && chain) missing.firstOrNull { it != typeId }?.let { open(it, null) }
        }
    }

    companion object {
        private const val EXTRA_HOME = "home"
        fun open(ctx: Context, homeId: String) = ctx.startActivity(Intent(ctx, OseliMonthActivity::class.java).putExtra(EXTRA_HOME, homeId))
    }
}
