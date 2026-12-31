package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import ua.wristhub.core.kursy.Kursy
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource

/** «Курси»: the dollar today — НБУ and every city — at a glance; a tap opens a source's history. */
class KursyActivity : Activity() {
    private var tourPage: android.widget.ScrollView? = null
    /** The guide over this screen: once by itself, again from the help's «Показати гід». */
    private val tour by lazy { HubTour(this, ui, "kursy", ua.wristhub.core.kursy.KursyGuide.TOUR_VERSION, ua.wristhub.core.kursy.KursyGuide.tour) { tourPage } }
    private fun tourAfterShow() { val forced = intent?.getBooleanExtra(HubTour.EXTRA, false) == true; intent?.removeExtra(HubTour.EXTRA); tour.onShown(forced) }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (!tour.back()) @Suppress("DEPRECATION") super.onBackPressed() }
    override fun onNewIntent(i: android.content.Intent) { super.onNewIntent(i); intent = i }
    private lateinit var ui: Ui
    private lateinit var store: KursyStore
    private lateinit var body: LinearLayout
    private lateinit var refreshIcon: android.widget.ImageView
    private var refreshing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "kursy")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KursyStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        refreshIcon = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh); contentDescription = "Оновити"
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
            setOnClickListener { refresh() }
        }
        root.addView(ui.header(this, R.mipmap.ic_kursy, "Курси", extras = listOf(refreshIcon),
            help = { SvitloHelpActivity.open(this, null, SvitloHelpActivity.TOPIC_KURSY) },
            settings = { startActivity(Intent(this, KursySettingsActivity::class.java)) }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        tourPage = ui.page(root); setContentView(tourPage)
        KursyJob.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        show()
        tourAfterShow()
        if (KursyJob.needed(this)) refresh()
    }

    private fun refresh() {
        if (refreshing) return
        refreshing = true
        refreshIcon.startAnimation(android.view.animation.RotateAnimation(0f, 360f,
            android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f, android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f).apply {
            duration = 900; repeatCount = android.view.animation.Animation.INFINITE; interpolator = android.view.animation.LinearInterpolator()
        })
        Thread { KursyJob.run(this); runOnUiThread { refreshing = false; refreshIcon.clearAnimation(); if (!isDestroyed) show() } }.start()
    }

    private fun show() {
        body.removeAllViews()
        val today = KursyStore.today().toString()
        val cards = Kursy.cards(store.read(), today, store.shown)
        cards.forEach { c ->
            body.addView(HubTour.mark(ui.cardBox(), "rates").apply {
                isClickable = true; setOnClickListener { KursyHistoryActivity.open(this@KursyActivity, c.source) }
                addView(LinearLayout(this@KursyActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(this@KursyActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(name(c.source), 17f, bold = true))
                        addView(ui.label(when {
                            c.source == RateSource.NBU -> "офіційний, долар"
                            c.source == RateSource.NBU_EUR -> "офіційний, євро"
                            c.source == RateSource.KOLOMYIA -> "вписується вручну"
                            c.banks -> "середній у банках, Мінфін"
                            else -> "середній готівковий, Мінфін"
                        } + (store.failedOn(c.source)?.takeIf { it == today }?.let { " · не вдалося оновити" } ?: ""), 12.5f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(this@KursyActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(ui.label(c.rate?.let { Fmt.dec(it, 2) + " ₴" } ?: "—", 24f, if (c.approxFrom != null) ui.muted else ui.text, bold = true))
                        val sub = listOfNotNull(c.change?.takeIf { kotlin.math.abs(it) >= 0.005 }?.let { ch -> (if (ch > 0) "▲ " else if (ch < 0) "▼ " else "") + Fmt.dec(kotlin.math.abs(ch), 2) },
                            c.approxFrom?.let { "≈ за ${Fmt.dm(it)}" }).joinToString(" · ")
                        if (c.buy != null && c.sell != null) addView(ui.label("${Fmt.dec(c.buy!!, 2)} / ${Fmt.dec(c.sell!!, 2)}", 12f, ui.muted).apply { gravity = android.view.Gravity.END; contentDescription = "купівля і продаж" })
                        if (sub.isNotEmpty()) addView(ui.label(sub, 12.5f, c.change?.let { if (it > 0) ui.warn else if (it < 0) ui.ok else ui.muted } ?: ui.muted).apply { gravity = Gravity.END })
                    })
                })
                if (c.source == RateSource.KOLOMYIA) addView(ui.label("ввести ›", 14f, ui.accent).apply {
                    setPadding(0, ui.dp(8), 0, 0); setOnClickListener { typeRate(c.source) }
                })
            })
        }
        body.addView(ui.label("Міста — середнє між купівлею й продажем (під ним: купівля / продаж); за ним рахують «Будови» й «Колеса». Дотик — історія. ▲ — долар подорожчав за день, ▼ — подешевшав.", 12f, ui.muted).apply { setPadding(ui.dp(4), ui.dp(10), 0, 0) })
    }

    private fun typeRate(s: RateSource) {
        val f = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; hint = "напр. 45,20" }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Курс $ · ${name(s)} · сьогодні")
            .setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Зберегти") { _, _ ->
                f.text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 1 }?.let { v ->
                    store.add(listOf(DayRate(KursyStore.today().toString(), s, v, manual = true))); show()
                }
            }.setNegativeButton("Скасувати", null).showStyled().keyboard(f)
    }

    companion object {
        fun name(s: RateSource) = RFmt.sourceName.getValue(s)
        fun open(c: Context) = c.startActivity(Intent(c, KursyActivity::class.java))
    }
}
