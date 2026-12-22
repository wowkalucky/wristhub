package ua.wristhub

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import ua.wristhub.core.money.RateSource

/** «Колеса» settings: vehicles (type, purchase, sale, hidden), categories, the main rate, the calendar, backup. */
class KolesaSettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KolesaStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KolesaStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(ui.label("Колеса · налаштування", 22f, bold = true))
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); show() }

    private fun section(title: String) = ui.cardBox().also { it.addView(ui.label(title, 15f, ui.muted)); body.addView(it) }

    private fun show() {
        body.removeAllViews()
        val k = store.load()

        section("Транспорт").apply {
            k.vehicles.forEach { v ->
                addView(LinearLayout(this@KolesaSettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
                    addView(LinearLayout(this@KolesaSettingsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(v.name, 15f, if (v.hidden || v.sold) ui.muted else ui.text))
                        addView(ui.label(listOfNotNull(KFmt.kindName[v.kind], v.fuel?.let { KFmt.fuelName[it] }, v.boughtOn?.let { "з ${KFmt.dmy(it)}" },
                            v.soldOn?.let { "продано ${KFmt.dmy(it)}" }, "прихований".takeIf { v.hidden }).joinToString(" · "), 12.5f, ui.muted))
                        setOnClickListener { KForms.vehicle(this@KolesaSettingsActivity, ui, store, v, { show() }) }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.pill(if (v.sold) "Продано" else "Продаж…", false, 13f) { KForms.sell(this@KolesaSettingsActivity, ui, store, v) { show() } })
                })
            }
            addView(ui.pill("+ транспорт", true, 14f) {
                KForms.vehicle(this@KolesaSettingsActivity, ui, store, null, { show() }) { id -> store.setVehicle(id); KForms.templates(this@KolesaSettingsActivity, store, id) { show() } }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        }

        section("Категорії").apply {
            addView(ui.label("Дотик — перейменувати чи приховати.", 12.5f, ui.muted))
            k.categories.forEach { c ->
                addView(ui.label((if (c.hidden) "○ " else "● ") + c.name, 15f, if (c.hidden) ui.muted else ui.text).apply {
                    setPadding(0, ui.dp(6), 0, ui.dp(2))
                    setOnClickListener {
                        val e = EditText(this@KolesaSettingsActivity).apply { setText(c.name); inputType = InputType.TYPE_CLASS_TEXT }
                        AlertDialog.Builder(this@KolesaSettingsActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Категорія").setView(e)
                            .setPositiveButton("Зберегти") { _, _ -> e.text.toString().trim().takeIf { it.isNotEmpty() }?.let { n -> store.update { cur -> cur.copy(categories = cur.categories.map { if (it.id == c.id) it.copy(name = n) else it }) }; show() } }
                            .setNeutralButton(if (c.hidden) "Показати" else "Приховати") { _, _ -> store.update { cur -> cur.copy(categories = cur.categories.map { if (it.id == c.id) it.copy(hidden = !it.hidden) else it }) }; show() }
                            .setNegativeButton("Скасувати", null).showStyled()
                    }
                })
            }
        }

        section("Курс долара").apply {
            addView(ui.label("Яким курсом рахувати долари: записи — за курсом свого дня, прогноз — за сьогоднішнім.", 12.5f, ui.muted))
            addView(LinearLayout(this@KolesaSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, 0); isBaselineAligned = false
                listOf(RateSource.NBU, RateSource.IF, RateSource.POLTAVA).forEach { s ->
                    addView(ui.pill(RFmt.sourceName.getValue(s), k.mainRate == s, 13f) { store.update { it.copy(mainRate = s) }; show()
                        Thread { KolesaJob.run(this@KolesaSettingsActivity); runOnUiThread { if (!isDestroyed) show() } }.start() }.fit(13f),
                        LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) })
                }
            })
            KFmt.rate(k, KolesaStore.today().toString())?.let { addView(ui.label("сьогодні: ${KFmt.dec(it, 2)} ₴ за $", 13f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) }) }
        }

        section("Календар «Колеса»").apply {
            val cal = KolesaCalendar(this@KolesaSettingsActivity)
            addView(ui.label("Планові операції й платежі — о 09:00 у день строку, з нагадуванням заздалегідь. Huawei Health переносить календар на годинник.", 12.5f, ui.muted))
            addView(LinearLayout(this@KolesaSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                addView(ui.label("Вести календар", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.switch(k.calendar && cal.hasPermission()) { on ->
                    store.update { it.copy(calendar = on) }
                    if (on && !cal.hasPermission()) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), REQ_CAL)
                })
            })
            addView(ui.label("Нагадувати за", 15f).apply { setPadding(0, ui.dp(10), 0, 0) })
            addView(LinearLayout(this@KolesaSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0); isBaselineAligned = false
                listOf(1, 3, 7, 14).forEach { d -> addView(ui.pill("$d дн.", k.remindDays == d, 13f) { store.update { it.copy(remindDays = d) }; show() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) }) }
            })
            if (k.calendar && !cal.hasPermission()) addView(ui.label("немає дозволу на календар — увімкни ще раз", 12.5f, ui.warn))
        }

        KolesaBackup.section(this, ui, store, section("Резервна копія")) { show() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAL) Thread { KolesaCalendar(this).sync(); runOnUiThread { if (!isDestroyed) show() } }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (KolesaBackup.onResult(this, ui, store, requestCode, resultCode, data)) show()
    }

    companion object { private const val REQ_CAL = 71 }
}
