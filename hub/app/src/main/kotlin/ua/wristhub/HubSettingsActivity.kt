package ua.wristhub

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import ua.wristhub.core.HubApps

/** WristHub «Налаштування»: which micro-apps are on and their order on the main screen; the hub journal. */
class HubSettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var body: LinearLayout
    private var log: android.widget.TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(ui.label("Налаштування", 24f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
    }

    override fun onResume() { super.onResume(); HubLog.listener = { runOnUiThread { log?.text = HubLog.text() } } }
    override fun onPause() { HubLog.listener = null; super.onPause() }

    private fun card(title: String, fill: LinearLayout.() -> Unit) = body.addView(ui.cardBox().apply {
        addView(ui.label(title, 17f, bold = true)); fill()
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

    private fun hint(t: String) = ui.label(t, 12.5f, ui.muted).apply { setPadding(0, ui.dp(2), 0, ui.dp(6)) }

    private fun show() {
        body.removeAllViews()
        val order = Lab.order(this)
        card("Застосунки") {
            addView(hint("Порядок тут — порядок на головному екрані: довгий натиск і перетягни. Перемикач — увімкнути чи вимкнути: вимкнений не показується й не працює у фоні. Колба — експериментальний."))
            order.forEachIndexed { i, key ->
                val a = Lab.apps.getValue(key)
                fun line() = View(this@HubSettingsActivity).apply { setBackgroundColor(ui.accent); visibility = View.INVISIBLE }
                val above = line(); val below = line()
                val slot = LinearLayout(this@HubSettingsActivity).apply { orientation = LinearLayout.VERTICAL }
                slot.addView(above, LinearLayout.LayoutParams(-1, ui.dp(3)))
                // An orange line shows where the dragged app lands: above this row when it comes from below, under it when from above.
                slot.setOnDragListener { _, e ->
                    val from = order.indexOf(e.localState as? String)
                    fun mark(on: Boolean) { above.visibility = if (on && from > i) View.VISIBLE else View.INVISIBLE
                        below.visibility = if (on && from in 0 until i) View.VISIBLE else View.INVISIBLE }
                    when (e.action) {
                        DragEvent.ACTION_DRAG_ENTERED -> mark(true)
                        DragEvent.ACTION_DRAG_EXITED -> mark(false)
                        DragEvent.ACTION_DRAG_ENDED -> { mark(false); slot.alpha = 1f }
                        DragEvent.ACTION_DROP -> { mark(false); (e.localState as? String)?.let { k -> Lab.setOrder(this@HubSettingsActivity, HubApps.moveTo(Lab.order(this@HubSettingsActivity), k, i)); Shortcuts.refreshLauncher(this@HubSettingsActivity); show() } }
                    }
                    true
                }
                slot.addView(LinearLayout(this@HubSettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8))
                    setOnLongClickListener { slot.startDragAndDrop(null, View.DragShadowBuilder(slot), key, 0); slot.alpha = 0.4f; true }
                    addView(android.widget.ImageView(this@HubSettingsActivity).apply { setImageResource(icon(key)) }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(12) })
                    addView(LinearLayout(this@HubSettingsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(a.title, 15f, bold = true)); addView(ui.label(a.note, 12f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    if (a.experimental) addView(android.widget.ImageView(this@HubSettingsActivity).apply {
                        setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                        imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
                    }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(8) })
                    addView(ui.switch(Lab.on(this@HubSettingsActivity, key)) { on -> Lab.set(this@HubSettingsActivity, key, on); applied(key) })
                })
                slot.addView(below, LinearLayout.LayoutParams(-1, ui.dp(3)))
                addView(slot)
            }
        }
        card("Журнал") {
            addView(LinearLayout(this@HubSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(this@HubSettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.label("Журнал хаба", 15f)); addView(ui.label("технічні події: зв'язок з годинником, оновлення, помилки", 12f, ui.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.switch(Lab.on(this@HubSettingsActivity, "log")) { on -> Lab.set(this@HubSettingsActivity, "log", on); show() })
            })
            log = if (Lab.on(this@HubSettingsActivity, "log")) ui.label(HubLog.text(), 11f, ui.muted).apply { setTextIsSelectable(true); setPadding(0, ui.dp(10), 0, 0) }.also { addView(it) } else null
        }
    }

    /** What switching an app on or off sets going right away. */
    private fun applied(key: String) {
        when (key) {
            "boxes" -> if (Lab.on(this, "boxes")) BoxesLinkService.start(this) else stopService(Intent(this, BoxesLinkService::class.java))
            // Every app: off — its background work stops (what is already stored or in a calendar stays); on — scheduled again.
            "remonty" -> { BuildLinkService.follow(this); if (Lab.on(this, "remonty")) RatesJob.schedule(this) else RatesJob.cancel(this) }
            "kolesa" -> { if (Lab.on(this, "kolesa")) KolesaJob.schedule(this) else KolesaJob.cancel(this); if (TarifyJob.wanted(this)) TarifyJob.schedule(this) else TarifyJob.cancel(this) }
            // «Тарифи» prices also feed «Колеса» (home charging): their daily job runs while either is on.
            "tarify" -> if (TarifyJob.wanted(this)) TarifyJob.schedule(this) else TarifyJob.cancel(this)
            // WAKE relinks the watch (dropping the link when «Світло» is off); the hourly job follows the switch.
            "svitlo" -> {
                startService(Intent(this, HubService::class.java).setAction(HubService.ACTION_WAKE))
                if (Lab.on(this, "svitlo")) SvitloJob.schedule(this) else SvitloJob.cancel(this)
            }
        }
        KursyJob.schedule(this) // rates are needed while «Курси», «Будови» or «Колеса» are on
        Shortcuts.refreshLauncher(this)
    }

    private fun icon(key: String) = when (key) {
        "svitlo" -> R.mipmap.ic_svitlo; "tarify" -> R.mipmap.ic_tarify; "boxes" -> R.mipmap.ic_boxes; "kolesa" -> R.mipmap.ic_kolesa; "kursy" -> R.mipmap.ic_kursy; else -> R.mipmap.ic_remonty
    }
}
