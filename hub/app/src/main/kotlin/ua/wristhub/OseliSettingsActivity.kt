package ua.wristhub

import android.Manifest
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.oseli.OTemplates
import ua.wristhub.core.oseli.ODual
import ua.wristhub.core.oseli.Sign

/** «Оселі» settings: homes, the chosen home's types and events, the calendar, dollars, the desktop shortcut, export/import. */
class OseliSettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: OseliStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "oseli")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = OseliStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Оселі"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
    }

    private fun section(title: String) = ui.settingsCard(title).also { body.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) }) }

    private fun row(text: String, sub: String?, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(8)); isClickable = true
        addView(ui.label(text, 15f)); sub?.let { addView(ui.label(it, 12.5f, ui.muted)) }
        setOnClickListener { onClick() }
    }

    private fun line(into: LinearLayout, text: String, sub: String?, onClick: () -> Unit) = into.addView(row(text, sub, onClick))

    private fun show() {
        body.removeAllViews()
        val o = store.load()
        section("Оселі").apply {
            if (o.homes.size > 1) addView(ui.label("Порядок тут — порядок вкладок: довгий натиск і перетягни.", 12.5f, ui.muted))
            DragRows.add(this@OseliSettingsActivity, ui, this, o.homes.map { it.id }, { id, i -> store.update { ua.wristhub.core.oseli.OOps.moveHome(it, id, i) }; show() }) { i, grab ->
                val h = o.homes[i]
                row(h.name + if (h.hidden) " · прихована" else "", OForms.kindName.getValue(h.kind) + " · ${o.types.count { it.homeId == h.id }} типів") {
                    OForms.home(this@OseliSettingsActivity, ui, store, h) { show() }
                }.also(grab)
            }
            addView(ui.pill("+ оселя", false, 14f) { OForms.newHome(this@OseliSettingsActivity, ui, store) { id -> store.setHome(id); show() } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(6) })
        }
        val sel = store.homeOf(o).takeIf { it != OseliStore.ALL } ?: o.homes.firstOrNull()?.id
        val home = o.homes.firstOrNull { it.id == sel }
        if (home != null) {
            if (o.homes.size > 1) body.addView(android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(this@OseliSettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(12), 0, 0)
                    o.homes.forEach { h -> addView(ui.pill(h.name, h.id == sel, 14f) { store.setHome(h.id); show() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) }) }
                })
            })
            section("Типи · ${home.name}").apply {
                addView(ui.label("Тап — спосіб, одиниця, ціна з «Тарифів», ставка, дні показників і оплати.", 12.5f, ui.muted))
                o.types.filter { it.homeId == home.id }.forEach { t ->
                    val sub = listOfNotNull(OForms.basisName.getValue(t.basis), t.unit.takeIf { it.isNotEmpty() }, "дохід".takeIf { t.sign == Sign.INCOME },
                        "ціна з Тарифів".takeIf { t.tariffPoint != null }, t.readFrom?.let { "показники з $it" }, t.payDay?.let { "сплатити до $it" }, "приховано".takeIf { t.hidden }).joinToString(" · ")
                    line(this, t.name, sub) { OForms.type(this@OseliSettingsActivity, ui, store, t, false) { show() } }
                }
                addView(ui.pill("+ тип", false, 14f) {
                    val have = o.types.filter { it.homeId == home.id }.map { it.name }.toSet()
                    OForms.pick(this@OseliSettingsActivity, "Додати тип", OTemplates.catalog.filter { it.name !in have }.map { it.name to it.name } + (null to "Власний…")) { name ->
                        val base = OTemplates.catalog.firstOrNull { it.name == name } ?: ua.wristhub.core.oseli.CType("", "", "")
                        OForms.type(this@OseliSettingsActivity, ui, store, base.copy(id = OForms.id(), homeId = home.id), true) { show() }
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(6) })
            }
            section("Події · ${home.name}").apply {
                addView(ui.label("Повірка лічильника, сервіс котла, страховка — у календар «Оселі» з повтором.", 12.5f, ui.muted))
                o.events.filter { it.homeId == home.id }.forEach { e -> line(this, e.name, Fmt.dmy(e.date) + (e.everyMonths?.let { " · кожні $it міс" } ?: "")) { OForms.event(this@OseliSettingsActivity, ui, store, home.id, e) { show() } } }
                addView(ui.pill("+ подія", false, 14f) { OForms.event(this@OseliSettingsActivity, ui, store, home.id, null) { show() } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(6) })
            }
        }
        section("Календар «Оселі»").apply {
            val cal = OseliCalendar(this@OseliSettingsActivity)
            addView(ui.label("«Передати показники», «Сплатити» й події осель — о 09:00, з нагадуванням заздалегідь. Huawei Health переносить календар на годинник.", 12.5f, ui.muted))
            addView(LinearLayout(this@OseliSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                addView(ui.label("Вести календар", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.switch(o.calendar && cal.hasPermission()) { on ->
                    store.update { it.copy(calendar = on) }
                    if (on && !cal.hasPermission()) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), REQ_CAL)
                })
            })
            addView(ui.label("Нагадувати за", 15f).apply { setPadding(0, ui.dp(10), 0, 0) })
            addView(LinearLayout(this@OseliSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0); isBaselineAligned = false
                listOf(1, 3, 7, 14).forEach { d -> addView(ui.pill("$d дн.", o.remindDays == d, 13f) { store.update { it.copy(remindDays = d) }; show() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) }) }
            })
            // The day utilities are planned for («Кошелі» → «Плани»), when a type has no day of its own.
            addView(ui.label("Комунальні плануємо на число", 15f).apply { setPadding(0, ui.dp(10), 0, 0) })
            addView(LinearLayout(this@OseliSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0); isBaselineAligned = false
                listOf(5, 10, 15, 20, 25).forEach { d -> addView(ui.pill("$d", o.payDay == d, 13f) { store.update { it.copy(payDay = d) }; show() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) }) }
            })
            if (o.calendar && !cal.hasPermission()) addView(ui.label("немає дозволу на календар — увімкни ще раз", 12.5f, ui.warn))
        }
        body.addView(ui.dualUsdCard(this, ODual.on(o), { v -> store.update { it.copy(usd = v) } }) { show() })
        Shortcuts.card(this, ui, body, "oseli", o.homes.filter { !it.hidden }.map { h ->
            "Внести місяць · ${h.name}" to Shortcuts.action(this, "oseli", "oseli-month-${h.id}", h.name.take(10), "Внести місяць · ${h.name}", mapOf(EXTRA_MONTH_HOME to h.id))
        })
        OseliBackup.section(this, ui, store, section("Експорт та імпорт")) { show() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAL) Thread { OseliCalendar(this).sync(); runOnUiThread { if (!isDestroyed) show() } }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (OseliBackup.onResult(this, ui, store, requestCode, resultCode, data)) show()
    }

    companion object {
        private const val REQ_CAL = 72
        const val EXTRA_MONTH_HOME = "oseli-month-home"
    }
}
