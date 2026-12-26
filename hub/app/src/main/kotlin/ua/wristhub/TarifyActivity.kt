package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ua.wristhub.core.svitlo.OutageCalendar
import ua.wristhub.core.tarify.Category
import ua.wristhub.core.tarify.MeterPoint
import ua.wristhub.core.tarify.TariffModel
import ua.wristhub.core.tarify.Zoning
import java.time.ZonedDateTime
import java.util.UUID

/** «Тарифи»: one card per metering point the user added; names are the user's context. */
class TarifyActivity : Activity() {
    private var tourPage: android.widget.ScrollView? = null
    /** The guide over this screen: once by itself, again from the help's «Показати гід». */
    private val tour by lazy { HubTour(this, ui, "tarify", ua.wristhub.core.tarify.TarifyGuide.TOUR_VERSION, ua.wristhub.core.tarify.TarifyGuide.tour) { tourPage } }
    private fun tourAfterShow() { val forced = intent?.getBooleanExtra(HubTour.EXTRA, false) == true; intent?.removeExtra(HubTour.EXTRA); tour.onShown(forced) }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (!tour.back()) @Suppress("DEPRECATION") super.onBackPressed() }
    override fun onNewIntent(i: android.content.Intent) { super.onNewIntent(i); intent = i }
    private lateinit var ui: Ui
    private lateinit var store: TarifyStore
    private lateinit var cards: LinearLayout
    private lateinit var status: TextView
    private lateinit var refreshIcon: android.widget.ImageView
    private var refreshing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "tarify")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = TarifyStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        refreshIcon = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh); contentDescription = "Оновити"
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
            setOnClickListener { refresh(force = true) }
        }
        root.addView(ui.header(this, R.mipmap.ic_tarify, "Тарифи", extras = listOf(refreshIcon),
            help = { SvitloHelpActivity.open(this, null, SvitloHelpActivity.TOPIC_TARIFY) },
            settings = { startActivity(android.content.Intent(this, TarifySettingsActivity::class.java)) }))
        cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(cards)
        root.addView(ui.pill("+ Додати точку обліку", false) { edit(null) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) } })
        status = ui.label("", 12f, ui.muted).apply { setPadding(0, ui.dp(12), 0, 0); gravity = Gravity.CENTER }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(ui.label("Джерело: електрика — pret.com.ua (ТОВ «Прикарпатенерготрейд»), газ — index.minfin.com.ua. Довідково — не замінює рахунок постачальника.", 11f, ui.muted).apply {
            setPadding(0, ui.dp(6), 0, 0); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))
        tourPage = ui.page(root); setContentView(tourPage)
    }

    override fun onResume() { super.onResume(); show(); tourAfterShow(); refresh(force = store.meters.any { it.category == Category.GAS } && store.gas.isEmpty()) }

    private fun show() {
        cards.removeAllViews()
        val now = ZonedDateTime.now(OutageCalendar.KYIV)
        val data = store.data
        val meters = store.meters
        if (meters.isEmpty()) cards.addView(ui.cardBox().apply {
            addView(ui.label("Додай свої точки обліку — дім, дачу, гараж чи майстерню — і тут будуть їхні ціни.", 15f, ui.muted))
        })
        meters.forEach { m ->
            val c = if (m.category == Category.GAS) ua.wristhub.core.tarify.GasModel.card(m, store.gas, now) else TariffModel.card(m, data, now)
            cards.addView(HubTour.mark(ui.cardBox(), "prices").apply {
                isClickable = true; setOnClickListener { edit(m) }
                addView(ui.label(c.title, 18f, bold = true))
                addView(ui.label(c.subtitle, 13f, ui.muted).apply { setPadding(0, ui.dp(2), 0, ui.dp(8)) })
                addView(LinearLayout(this@TarifyActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
                    addView(ui.label(c.main, 30f, if (c.stale) ui.muted else ui.text, bold = true))
                    addView(ui.label(if (m.category == Category.GAS) "за м³" else "за кВт·год", 13f, ui.muted).apply { setPadding(ui.dp(8), 0, 0, ui.dp(6)) })
                })
                addView(ui.label(c.mainNote, 13f, ui.muted))
                c.zones?.let { addView(ui.label(it, 15f).apply { setPadding(0, ui.dp(8), 0, 0) }) }
                c.zoneNow?.let { addView(ui.label(it, 15f, ui.accent, bold = true).apply { setPadding(0, ui.dp(4), 0, 0) }) }
                c.next?.let { addView(ui.label(it, 15f, if (it.contains('▼')) ui.ok else ui.warn, bold = true).apply { setPadding(0, ui.dp(8), 0, 0) }) }
                if (m.category != Category.HOUSEHOLD) addView(ui.label("Історія цін ›", 14f, ui.accent).apply {
                    setPadding(0, ui.dp(10), 0, 0); setOnClickListener { startActivity(android.content.Intent(this@TarifyActivity, TarifyHistoryActivity::class.java).putExtra("meter", m.id)) }
                })
                addView(ui.label(listOf(c.validity, if (c.stale) "дані застарілі" else "").filter { it.isNotEmpty() }.joinToString(" · "), 12f, if (c.stale) ui.warn else ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
            })
        }
        val at = data?.fetchedAt?.takeIf { it > 0 }?.let {
            val t = java.time.Instant.ofEpochMilli(it).atZone(OutageCalendar.KYIV)
            "оновлено %02d.%02d %02d:%02d".format(t.dayOfMonth, t.monthValue, t.hour, t.minute)
        } ?: "ще не оновлювалось"
        status.text = at + (if (refreshing) " · оновлюю…" else "") + (if (store.lastError && !refreshing) " · не вдалося оновити" else "")
    }

    private fun refresh(force: Boolean) {
        val age = System.currentTimeMillis() - (store.data?.fetchedAt ?: 0L)
        if (refreshing || (!force && age < 6 * 3600_000L)) return
        refreshing = true; show()
        refreshIcon.startAnimation(android.view.animation.RotateAnimation(0f, 360f,
            android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f, android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f).apply {
            duration = 900; repeatCount = android.view.animation.Animation.INFINITE; interpolator = android.view.animation.LinearInterpolator()
        })
        Thread {
            TarifyJob.run(this)
            runOnUiThread { refreshing = false; refreshIcon.clearAnimation(); show() }
        }.start()
    }

    /** Add (m == null) or edit a metering point. */
    private fun edit(m: MeterPoint?) {
        var category = m?.category ?: Category.HOUSEHOLD
        var zoning = m?.zoning ?: Zoning.SINGLE
        var voltage = m?.voltageClass ?: 2
        var vat = m?.vat ?: true
        var icon = m?.icon ?: "🏠"
        var supplier = m?.supplier ?: ua.wristhub.core.tarify.GasModel.DEFAULT_SUPPLIER
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(4)); setBackgroundColor(ui.card) }
        val name = EditText(this).apply {
            setText(m?.name ?: ""); hint = "Назва"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(ui.text); setHintTextColor(ui.muted); background = ui.round(ui.field, 12); setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        val chips = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(this@TarifyActivity).apply {
                listOf("Дім", "Квартира", "Дача", "Гараж", "Майстерня", "Офіс").forEach { s ->
                    addView(ui.pill(s, false, 13f) { name.setText(s) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                }
            })
        }
        val icons = LinearLayout(this)
        val opts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun row(label: String, items: List<Pair<String, Boolean>>, pick: (Int) -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.label(label, 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, ui.dp(4)) })
            addView(LinearLayout(this@TarifyActivity).apply {
                items.forEachIndexed { i, (t, on) -> addView(ui.pill(t, on, 13f) { pick(i) }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < items.size - 1) rightMargin = ui.dp(6) }) }
            })
        }
        fun render() {
            icons.removeAllViews()
            listOf("🏠", "🏡", "🚗", "🔧", "🏢", "🔥").forEach { e ->
                icons.addView(ui.pill(e, e == icon, 18f) { icon = e; render() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) })
            }
            opts.removeAllViews()
            opts.addView(row("Що рахуємо", listOf("електрика" to (category != Category.GAS), "газ" to (category == Category.GAS))) {
                category = if (it == 1) Category.GAS else if (category == Category.GAS) Category.HOUSEHOLD else category
                if (category == Category.GAS && icon == "🏠") icon = "🔥"
                render()
            })
            if (category != Category.GAS) opts.addView(row("Категорія", listOf("побутовий" to (category == Category.HOUSEHOLD), "непобутовий" to (category == Category.NON_HOUSEHOLD))) {
                category = if (it == 0) Category.HOUSEHOLD else Category.NON_HOUSEHOLD; render()
            })
            if (category == Category.GAS) {
                // Minfin gives gas prices with VAT only; zoning and voltage are electricity's.
                val list = ua.wristhub.core.tarify.GasModel.SUPPLIERS
                opts.addView(ui.label("Постачальник", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, ui.dp(4)) })
                list.forEach { s -> opts.addView(ui.pill(s, s == supplier, 13f) { supplier = s; render() }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(6) }) }
                return
            }
            if (category == Category.HOUSEHOLD) opts.addView(row("Облік", listOf("однозонний" to (zoning == Zoning.SINGLE), "двозонний" to (zoning == Zoning.TWO_ZONE))) {
                zoning = if (it == 0) Zoning.SINGLE else Zoning.TWO_ZONE; render()
            }) else opts.addView(row("Клас напруги", listOf("І клас" to (voltage == 1), "ІІ клас" to (voltage == 2))) { voltage = it + 1; render() })
            opts.addView(row("Ціни", listOf("з ПДВ" to vat, "без ПДВ" to !vat)) { vat = it == 0; render() })
        }
        render()
        box.addView(name); box.addView(chips.apply { setPadding(0, ui.dp(8), 0, 0) })
        box.addView(ui.label("Іконка", 13f, ui.muted).apply { setPadding(0, ui.dp(10), 0, ui.dp(4)) }); box.addView(icons); box.addView(opts)
        val dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (m == null) "Нова точка обліку" else "Точка обліку")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                val p = MeterPoint(m?.id ?: UUID.randomUUID().toString(),
                    name.text.toString().trim().ifEmpty { when (category) { Category.HOUSEHOLD -> "Дім"; Category.GAS -> "Газ"; else -> "Точка обліку" } },
                    icon, category, voltage, if (category == Category.HOUSEHOLD) zoning else Zoning.SINGLE, if (category == Category.GAS) true else vat, supplier)
                val list = store.meters
                store.meters = if (list.any { it.id == p.id }) list.map { if (it.id == p.id) p else it } else list + p
                show(); refresh(force = store.data == null || (category == Category.GAS && store.gas.isEmpty()))
            }
            .setNegativeButton("Скасувати", null)
        if (m != null) dlg.setNeutralButton("Видалити") { _, _ ->
            val before = store.meters
            store.meters = before.filter { it.id != m.id }; show()
            Undo.offerSnapshot(this, ui, "Точку «${m.name}» видалено", before, { store.meters }, { store.meters = it }) { show() }
        }
        dlg.showStyled()
    }
}
