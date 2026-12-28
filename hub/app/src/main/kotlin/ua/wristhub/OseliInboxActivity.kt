package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.koshel.BankOp
import ua.wristhub.core.koshel.KOseliFacts
import ua.wristhub.core.oseli.CType

/**
 * «З Кошелів» in «Оселі»: home and tax operations the bank saw and no app has. One tap attaches an operation to a home's
 * type (the type this payee went to before is offered first); «не житло» hides it here.
 */
class OseliInboxActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: OseliStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "oseli")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = OseliStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_oseli, "З Кошелів"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun show() {
        body.removeAllViews()
        body.addView(ui.label("Рахую…", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) })
        Thread {
            val ks = KoshelStore(this)
            val k = ks.load(); val o = store.load()
            val list = KOseliFacts.candidates(o, k, ks.records(k).filter { it.app != "oseli" }, OseliStore.today().toString())
            val tips = list.associate { it.id to KOseliFacts.suggest(o, k, it) }
            runOnUiThread { if (!isDestroyed) draw(o, list, tips) }
        }.start()
    }

    private fun types(o: ua.wristhub.core.oseli.Oseli, income: Boolean): List<CType> {
        val homes = o.homes.filter { !it.hidden }.associateBy { it.id }
        return o.types.filter { !it.hidden && it.homeId in homes && (it.sign == ua.wristhub.core.oseli.Sign.INCOME) == income }
    }

    private fun draw(o: ua.wristhub.core.oseli.Oseli, list: List<BankOp>, tips: Map<String, String?>) {
        body.removeAllViews()
        val homes = o.homes.associate { it.id to it.name }
        if (list.isEmpty()) { body.addView(ui.label("Усе прив'язано: немає операцій житла й податків, яких «Оселі» не знають.", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0) }); return }
        body.addView(ui.label("Операції банку категорій житла й податків. Прив'яжи до типу оселі — так «Оселі» бачать, скільки коштує утримання.", 12.5f, ui.muted).apply { setPadding(0, ui.dp(8), 0, ui.dp(4)) })
        list.take(150).forEach { op ->
            val tip = tips[op.id]?.let { id -> o.types.firstOrNull { it.id == id } }
            body.addView(ui.cardBox().apply {
                addView(ui.label(op.counter?.takeIf { it.isNotBlank() } ?: op.description, 15f).apply { maxLines = 2 })
                addView(ui.label("${Fmt.dmy(op.date)} · ${if (op.kop > 0) "+" else ""}${Fmt.uah(Math.abs(op.kop))}", 13f, ui.muted))
                addView(LinearLayout(this@OseliInboxActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                    if (tip != null) addView(ui.pill("→ ${tip.name} · ${homes[tip.homeId] ?: ""}", true, 13f) { attach(op, tip.id) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
                    addView(ui.pill(if (tip == null) "тип…" else "інший", tip == null, 13f) {
                        val ts = types(o, op.kop > 0)
                        if (ts.isEmpty()) { android.widget.Toast.makeText(this@OseliInboxActivity, "Немає типів — додай у ⚙", android.widget.Toast.LENGTH_LONG).show(); return@pill }
                        OForms.pick(this@OseliInboxActivity, "Тип", ts.map { it.id to "${it.name} · ${homes[it.homeId] ?: ""}" }) { id -> attach(op, id!!) }
                    }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                    addView(ui.pill("не житло", false, 13f) { store.update { it.copy(skipOps = it.skipOps + op.id) }; show() })
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
        }
    }

    private fun attach(op: BankOp, typeId: String) {
        Thread {
            val ks = KoshelStore(this)
            val id = OForms.id()
            var linked: ua.wristhub.core.koshel.Koshel? = null
            // «Оселі» first, then the link: a failed link leaves a fact that pairs again by its day and sum.
            val ok = store.update { o -> val (o2, k2) = KOseliFacts.attach(o, ks.load(), op, typeId, id); linked = k2; o2 }
            if (ok) linked?.let { k2 -> ks.update { cur -> cur.copy(links = cur.links.filter { it.opId != op.id } + k2.links.filter { it.opId == op.id }) } }
            runOnUiThread { if (!isDestroyed) show() }
        }.start()
    }

    companion object {
        fun open(ctx: Context) = ctx.startActivity(Intent(ctx, OseliInboxActivity::class.java))
    }
}
