package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import ua.wristhub.core.koshel.KCats
import ua.wristhub.core.koshel.KLife

/** All entries of the cost of living with filters (month, group, source, search); tap — correct it. */
class KoshelOpsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout
    private var month: String? = null
    private var group: String? = null
    private var source: String? = null
    private var query = ""
    /** Computed once per show of the screen; the search filters this. */
    private var cache: Pair<List<ua.wristhub.core.koshel.Entry>, Map<String, ua.wristhub.core.koshel.AppRecord>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        group = intent.getStringExtra(EXTRA_GROUP)
        month = KoshelStore.today().toString().take(7)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.header(this, R.mipmap.ic_koshel, "Операції"))
        root.addView(EditText(this).apply {
            hint = "Пошук"; inputType = InputType.TYPE_CLASS_TEXT; setTextColor(ui.text); setHintTextColor(ui.muted)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(x: CharSequence?, s: Int, c: Int, n: Int) {}
                override fun onTextChanged(x: CharSequence?, s: Int, b: Int, c: Int) {}
                override fun afterTextChanged(x: android.text.Editable?) { query = x.toString().trim().lowercase(); body.removeCallbacks(redraw); body.postDelayed(redraw, 250) }
            })
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    /** Search redraws once typing pauses, from the cached entries. */
    private val redraw = Runnable { render() }
    private var kc: ua.wristhub.core.koshel.Koshel? = null
    private var gen = 0

    /** Recompute off the main thread (file, pairing, categories over thousands of operations); filters and search only redraw. */
    private fun show() {
        val g = ++gen
        if (cache == null) { body.removeAllViews(); body.addView(ui.label("Рахую…", 14f, ui.muted).apply { setPadding(0, ui.dp(16), 0, 0) }) }
        Thread {
            val (k, life) = store.life()
            runOnUiThread { if (!isDestroyed && g == gen) { kc = k; cache = life.entries to life.pairing.byOp; render() } }
        }.start()
    }

    private fun chip(text: String, on: Boolean, into: LinearLayout, click: () -> Unit) =
        into.addView(ui.pill(text, on, 13f) { click() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })

    private fun render() {
        val k = kc ?: return
        val (all, pairs) = cache ?: return
        body.removeAllViews()
        val months = all.map { it.month }.distinct().sortedDescending()
        body.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@KoshelOpsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0)
                chip(month?.let { OForms.monthName(it) } ?: "увесь час", month != null, this) {
                    OForms.pick(this@KoshelOpsActivity, "Місяць", listOf(null to "увесь час") + months.map { it to OForms.monthName(it) }) { month = it; render() }
                }
                chip(group?.let { KCats.groupName(it) } ?: "усі групи", group != null, this) {
                    OForms.pick(this@KoshelOpsActivity, "Група", listOf(null to "усі групи") + KCats.GROUPS.map { it.first to it.second }) { group = it; render() }
                }
                chip(source?.let { SOURCES[it] } ?: "усі джерела", source != null, this) {
                    OForms.pick(this@KoshelOpsActivity, "Джерело", listOf(null to "усі джерела") + SOURCES.map { it.key to it.value }) { source = it; render() }
                }
            })
        })
        val list = all.filter { (month == null || it.month == month) && (group == null || it.group == group) && (source == null || it.source == source) &&
            (query.isEmpty() || it.title.lowercase().contains(query)) }.sortedByDescending { it.date }
        val spent = list.filter { it.kop < 0 && !it.transfer && !it.capital && !it.ignored && it.group != "income" }.sumOf { -it.kop }
        body.addView(ui.label("${list.size} записів · витрачено ${Fmt.uah(spent)}", 13f, ui.muted).apply { setPadding(0, ui.dp(8), 0, ui.dp(4)) })
        body.addView(ui.cardBox().apply {
            list.take(300).forEach { e ->
                addView(LinearLayout(this@KoshelOpsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(7), 0, ui.dp(7)); isClickable = true
                    addView(LinearLayout(this@KoshelOpsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label("${Fmt.dm(e.date)} · ${e.title}", 14.5f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                        val tags = listOfNotNull(KoshForms.catName(e.category), "не враховано".takeIf { e.ignored }, "переказ".takeIf { e.transfer }, "капітальне".takeIf { e.capital }, "без курсу — не в сумах".takeIf { e.kind == ua.wristhub.core.koshel.EntryKind.NO_RATE }, "повернення".takeIf { e.kind == ua.wristhub.core.koshel.EntryKind.REDUCTION },
                            SOURCES[e.source]?.takeIf { e.source != "mono" && e.source != "privat" }, "пара".takeIf { pairs.containsKey(e.id) }).joinToString(" · ")
                        addView(ui.label(tags, 12f, ui.muted).apply { maxLines = 1 })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    val hidden = e.kop > 0 && k.settings.hideIncome
                    addView(ui.label(if (hidden) "•••" else (if (e.kop > 0) "+" else "") + Fmt.uah(Math.abs(e.kop)), 14.5f,
                        when { e.transfer || e.capital || e.ignored -> ui.muted; e.kop > 0 -> ui.ok; else -> ui.text }))
                    setOnClickListener {
                        // A part refined by a cash record («ref@opId») opens its withdrawal.
                        val op = k.ops.firstOrNull { it.id == e.id.substringAfter('@').substringBefore('~') }
                        val m = k.manual.firstOrNull { "manual:${it.id}" == e.id }
                        when {
                            op != null -> KoshForms.op(this@KoshelOpsActivity, ui, store, op, pairs[op.id]) { cache = null; show() }
                            m != null -> KoshForms.manual(this@KoshelOpsActivity, ui, store, m) { show() }
                            else -> android.widget.Toast.makeText(this@KoshelOpsActivity, "Запис застосунку — змінюй у ньому самому", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                })
            }
            if (list.size > 300) addView(ui.label("показано 300 — звузь фільтри", 12f, ui.muted))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) })
    }

    companion object {
        private const val EXTRA_GROUP = "group"
        val SOURCES = linkedMapOf("mono" to "Монобанк", "privat" to "Приват", "kolesa" to "Колеса", "builds" to "Будови", "oseli" to "Оселі", "manual" to "вручну")
        fun open(ctx: Context, group: String?) = ctx.startActivity(Intent(ctx, KoshelOpsActivity::class.java).apply { group?.let { putExtra(EXTRA_GROUP, it) } })
    }
}
