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
        if (!Lab.guard(this, "kolesa")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KolesaStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Колеса"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); show() }

    private fun section(title: String) = ui.settingsCard(title).also { body.addView(it) }

    private fun show() {
        body.removeAllViews()
        val k = store.load()

        section("Транспорт").apply {
            if (k.vehicles.size > 1) addView(ui.label("Порядок тут — порядок вкладок: довгий натиск і перетягни.", 12.5f, ui.muted))
            DragRows.add(this@KolesaSettingsActivity, ui, this, k.vehicles.map { it.id }, { id, i -> store.update { ua.wristhub.core.kolesa.KOps.moveVehicle(it, id, i) }; show() }) { i, grab ->
                val v = k.vehicles[i]
                LinearLayout(this@KolesaSettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
                    addView(LinearLayout(this@KolesaSettingsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(v.name, 15f, if (v.hidden || v.sold) ui.muted else ui.text))
                        addView(ui.label(listOfNotNull(KFmt.kindName[v.kind], v.fuel?.let { KFmt.fuelName[it] }, v.boughtOn?.let { "з ${KFmt.dmy(it)}" },
                            v.soldOn?.let { "продано ${KFmt.dmy(it)}" }, "прихований".takeIf { v.hidden }).joinToString(" · "), 12.5f, ui.muted))
                        setOnClickListener { KForms.vehicle(this@KolesaSettingsActivity, ui, store, v, { show() }) }
                        grab(this)
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.pill(if (v.sold) "Продано" else "Продаж…", false, 13f) { KForms.sell(this@KolesaSettingsActivity, ui, store, v) { show() } })
                }
            }
            addView(ui.pill("+ транспорт", true, 14f) {
                KForms.vehicle(this@KolesaSettingsActivity, ui, store, null, { show() }) { id -> store.setVehicle(id); KForms.templates(this@KolesaSettingsActivity, store, id) { show() } }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        }

        section("Гаманці").apply {
            addView(ui.label("Передплачені (мережі зарядок): поповнення — витрата в «Кошелях», сесії з гаманця — лише тут.", 12.5f, ui.muted))
            k.wallets.forEach { w ->
                addView(LinearLayout(this@KolesaSettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
                    addView(ui.label(w.name + if (w.hidden) " · прихований" else "", 15f, if (w.hidden) ui.muted else ui.text), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.label(KFmt.uah(ua.wristhub.core.kolesa.KWallets.balance(k, w.id)), 15f))
                    setOnClickListener { startActivity(android.content.Intent(this@KolesaSettingsActivity, KolesaWalletActivity::class.java).putExtra("wallet", w.id)) }
                })
            }
            addView(ui.pill("+ гаманець", false, 13f) {
                val e = EditText(this@KolesaSettingsActivity).apply { hint = "Назва (мережа зарядок…)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
                AlertDialog.Builder(this@KolesaSettingsActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Новий гаманець").setView(e)
                    .setPositiveButton("Додати") { _, _ -> store.update { ua.wristhub.core.kolesa.KWallets.add(it, e.text.toString(), KForms.newId()) }; show() }
                    .setNegativeButton("Скасувати", null).showStyled()
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        }

        section("Категорії").apply {
            addView(ui.label("Дотик — перейменувати чи приховати.", 12.5f, ui.muted))
            addView(ui.pill("+ категорія", false, 13f) { newCategory() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8); bottomMargin = ui.dp(4) })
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

        val dual = ua.wristhub.core.kolesa.KDual.on(k)
        body.addView(ui.dualUsdCard(this, dual, { v -> store.update { it.copy(usd = v) } }) { show() })
        if (dual) section("Курс долара").apply {
            addView(ui.label("Яким курсом рахувати долари: записи — за курсом свого дня, прогноз — за сьогоднішнім.", 12.5f, ui.muted))
            if (Lab.on(this@KolesaSettingsActivity, "kursy")) addView(ui.label("Усі курси ›", 14f, ui.accent, bold = true).apply { setPadding(0, ui.dp(8), 0, 0); setOnClickListener { KursyActivity.open(this@KolesaSettingsActivity) } })
            addView(LinearLayout(this@KolesaSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, 0); isBaselineAligned = false
                listOf(RateSource.NBU, RateSource.IF, RateSource.POLTAVA, RateSource.KHARKIV).forEach { s ->
                    addView(ui.pill(RFmt.sourceName.getValue(s), k.mainRate == s, 13f) { store.update { it.copy(mainRate = s) }; show()
                        Thread { KursyJob.run(this@KolesaSettingsActivity); runOnUiThread { if (!isDestroyed) show() } }.start() }.fit(13f),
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

        // The app, and «+ заправка / + зарядка» for each vehicle still owned.
        Shortcuts.card(this, ui, body, "kolesa", k.vehicles.filter { !it.sold && !it.hidden }.map { v ->
            val what = if (v.kind == ua.wristhub.core.kolesa.Kind.EV) "зарядка" else "заправка"
            "+ $what · ${v.name}" to Shortcuts.action(this, "kolesa", "kolesa-add-${v.id}", v.name.take(10), "+ $what · ${v.name}", mapOf(KolesaActivity.EXTRA_ADD to v.id))
        })
        KolesaBackup.section(this, ui, store, section("Резервна копія")) { show() }
    }

    /** An own category: name and group; every vehicle type sees it. */
    private fun newCategory() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val name = EditText(this).apply { hint = "Назва"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }.also { box.addView(it) }
        var group = ua.wristhub.core.kolesa.Group.SERVICE
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; setPadding(0, ui.dp(8), 0, 0) }.also { box.addView(it) }
        val groups = listOf(ua.wristhub.core.kolesa.Group.USE, ua.wristhub.core.kolesa.Group.SERVICE, ua.wristhub.core.kolesa.Group.MANDATORY)
        fun paint() {
            row.removeAllViews()
            groups.forEach { g -> row.addView(ui.pill(ua.wristhub.core.kolesa.KDefaults.groupName.getValue(g), g == group, 13f) { group = g; paint() }.fit(13f),
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) }) }
        }
        paint()
        val d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Нова категорія").setView(box)
            .setPositiveButton("Додати", null).setNegativeButton("Скасувати", null).showStyled()
        name.requestFocus()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            val k = store.load()
            when {
                n.isEmpty() -> name.apply { error = "назва"; requestFocus() }
                k.categories.any { it.name.equals(n, ignoreCase = true) } -> name.apply { error = "така вже є"; requestFocus() }
                else -> { store.update { ua.wristhub.core.kolesa.KOps.addCategory(it, n, group, KForms::newId) }; d.dismiss(); show() }
            }
        }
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
