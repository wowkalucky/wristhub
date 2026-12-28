package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import ua.wristhub.core.oseli.Sign

/** Every payment (and old charge) of a home or all homes, newest month first; tap to edit, let go or delete. */
class OseliListActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: OseliStore
    private lateinit var body: LinearLayout
    private var homeId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "oseli")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = OseliStore(this)
        homeId = intent.getStringExtra(EXTRA_HOME)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_oseli, "Оплати й історія"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun show() {
        body.removeAllViews()
        val o = store.load()
        val types = o.types.filter { homeId == null || it.homeId == homeId }.associateBy { it.id }
        val cs = o.charges.filter { it.typeId in types }.sortedWith(compareByDescending<ua.wristhub.core.oseli.Charge> { it.month }.thenBy { types.getValue(it.typeId).name })
        if (cs.isEmpty()) { body.addView(ui.label("Ще немає оплат.", 15f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        cs.groupBy { it.month }.forEach { (m, list) ->
            body.addView(ui.cardBox().apply {
                addView(ui.label(OForms.monthName(m) + " · " + Fmt.uah(list.sumOf { c -> if (types.getValue(c.typeId).sign == Sign.INCOME) 0L else c.kop }), 15f, bold = true))
                list.forEach { c ->
                    val t = types.getValue(c.typeId)
                    val home = if (homeId == null) " · " + (o.homes.firstOrNull { it.id == t.homeId }?.name ?: "") else ""
                    addView(LinearLayout(this@OseliListActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, ui.dp(6)); isClickable = true
                        addView(LinearLayout(this@OseliListActivity).apply { orientation = LinearLayout.VERTICAL
                            addView(ui.label(t.name + home, 14.5f, if (c.isFact) ui.text else ui.muted))
                            addView(ui.label((c.date?.let { Fmt.dmy(it) + " · " } ?: "") + OForms.factLabel(c), 12f, ui.muted)) }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ui.label((if (t.sign == Sign.INCOME) "+" else "") + Fmt.uah(c.kop), 14.5f, if (t.sign == Sign.INCOME) ui.ok else ui.text))
                        setOnClickListener { OForms.charge(this@OseliListActivity, ui, store, t, c.month, c) { show() } }
                    })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
        }
    }

    companion object {
        private const val EXTRA_HOME = "home"
        fun open(ctx: Context, homeId: String?) = ctx.startActivity(Intent(ctx, OseliListActivity::class.java).apply { homeId?.let { putExtra(EXTRA_HOME, it) } })
    }
}
