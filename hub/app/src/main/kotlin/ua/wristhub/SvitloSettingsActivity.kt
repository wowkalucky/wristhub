package ua.wristhub

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ua.wristhub.core.svitlo.Operators
import ua.wristhub.core.svitlo.ScreenModel
import ua.wristhub.core.svitlo.SvitloSettings

/** «Світло» settings behind ⚙: operator and account or queue, the calendar with reminders, the watch, the desktop shortcut. */
class SvitloSettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var settings: PrefsSettingsStore
    private lateinit var data: SvitloStore
    private lateinit var cal: CalendarPrefs
    private lateinit var found: TextView
    private var watchBlock: LinearLayout? = null
    private var calStatus: TextView? = null
    private var mode = "account"
    private var operator = Operators.PE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "svitlo")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        settings = PrefsSettingsStore(this); data = SvitloStore(this); cal = CalendarPrefs(this)
        mode = settings.get()?.mode ?: "account"
        operator = settings.get()?.operator ?: Operators.PE
        build()
    }

    private fun sync(rebuild: Boolean = false) = startForegroundService(
        Intent(this, HubService::class.java).setAction(HubService.ACTION_SYNC).putExtra(HubService.EXTRA_REBUILD, rebuild),
    )

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Світло"))
        val sv = ui.settingsCard("Твоя черга")
        root.addView(sv)
        sv.addView(ui.label("Оператор", 13f, ui.muted).apply { setPadding(0, ui.dp(4), 0, ui.dp(4)) })
        val opSpinner = android.widget.Spinner(this, android.widget.Spinner.MODE_DROPDOWN).apply {
            adapter = object : android.widget.ArrayAdapter<String>(this@SvitloSettingsActivity, android.R.layout.simple_spinner_item, Operators.all.map { it.second }) {
                override fun getView(i: Int, v: android.view.View?, parent: android.view.ViewGroup) =
                    (super.getView(i, v, parent) as TextView).apply { setTextColor(ui.text); textSize = 16f }
                override fun getDropDownView(i: Int, v: android.view.View?, parent: android.view.ViewGroup) =
                    (super.getDropDownView(i, v, parent) as TextView).apply { setTextColor(ui.text); setBackgroundColor(ui.card); textSize = 16f; setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14)) }
            }
            setPopupBackgroundDrawable(ui.round(ui.card, 12))
            background = ui.round(ui.field, 12); setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4))
            setSelection(Operators.all.indexOfFirst { it.first == operator }.coerceAtLeast(0))
        }
        sv.addView(opSpinner, LinearLayout.LayoutParams(-1, ui.dp(48)))
        val accountNote = ui.label("Пошук за рахунком для Полтави — згодом.", 12f, ui.muted).apply { setPadding(0, ui.dp(2), 0, 0) }
        val seg = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(10), 0, ui.dp(10)) }
        val input = EditText(this).apply {
            setTextColor(ui.text); setHintTextColor(ui.muted); background = ui.round(ui.field, 12)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        val formHint = ui.label("", 13f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0); visibility = android.view.View.GONE }
        val save = ui.pill("Зберегти", true) {
            val s = SvitloSettings.fromInput(mode, input.text.toString(), operator) ?: return@pill
            if (s != settings.get()) { data.clear(); cal.pendingReset = true }
            settings.set(s); found.setTextColor(ui.muted); found.text = "Перевіряю…"
            sync()
        }
        // Save stays disabled until the input is valid for the chosen mode.
        fun validate() {
            val text = input.text.toString().trim()
            val ok = SvitloSettings.fromInput(mode, text, operator) != null
            save.isEnabled = ok; save.alpha = if (ok) 1f else 0.4f
            formHint.text = if (mode == "account") "Потрібно рівно 8 цифр" else "Формат черги: 6.2"
            formHint.visibility = if (!ok && text.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) = validate()
        })
        fun applyMode() {
            val accountAllowed = operator == Operators.PE
            if (!accountAllowed && mode == "account") mode = "queue"
            seg.removeAllViews()
            seg.addView(ui.pill("Рахунок", mode == "account") { if (accountAllowed) { mode = "account"; applyMode() } }.apply {
                isEnabled = accountAllowed; alpha = if (accountAllowed) 1f else 0.35f
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
            accountNote.visibility = if (accountAllowed) android.view.View.GONE else android.view.View.VISIBLE
            seg.addView(ui.pill("Черга", mode == "queue") { mode = "queue"; applyMode() }, LinearLayout.LayoutParams(0, -2, 1f))
            val s = settings.get()?.takeIf { it.operator == operator } // another operator's queue is not this one's
            if (mode == "account") {
                input.hint = "Номер рахунку (8 цифр)"; input.inputType = InputType.TYPE_CLASS_NUMBER
                input.setText(if (s?.mode == "account") s.account else "")
            } else {
                input.hint = "Черга, напр. 6.2"; input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                input.setText(if (s?.mode == "queue") s.queue else "")
            }
            validate()
        }
        applyMode()
        opSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, i: Int, id: Long) {
                val chosen = Operators.all[i].first
                if (chosen != operator) { operator = chosen; applyMode() }
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        sv.addView(seg); sv.addView(accountNote); sv.addView(input); sv.addView(formHint)
        found = ui.label("", 14f, ui.ok).apply { setPadding(0, ui.dp(8), 0, 0) }
        sv.addView(found)

        val calRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, 0) }
        calRow.addView(ui.label("Відключення в календарі", 15f), LinearLayout.LayoutParams(0, -2, 1f))
        calRow.addView(ui.switch(cal.enabled) { on ->
            cal.enabled = on
            if (on) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 1)
            sync()
        })
        val calBlock = ui.settingsCard("Календар")
        calBlock.addView(calRow)
        calBlock.addView(ui.label("Подія для кожного відключення в календарі «Світло» — видно у віджеті календаря на годиннику.", 12f, ui.muted))
        calBlock.addView(ui.label("Нагадати за", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, ui.dp(6)) })
        val remRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun renderReminders() {
            remRow.removeAllViews()
            listOf(0, 15, 30, 60).forEachIndexed { i, m ->
                remRow.addView(ui.pill(if (m == 0) "без" else "$m хв", cal.reminderMin == m, 14f) {
                    if (cal.reminderMin != m) { cal.reminderMin = m; sync(rebuild = true); renderReminders() }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < 3) rightMargin = ui.dp(6) })
            }
        }
        renderReminders()
        calBlock.addView(remRow)
        calStatus = ui.label("", 12f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) }
        calBlock.addView(calStatus)
        sv.addView(save.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) } })
        root.addView(calBlock)
        // The watch part of «Світло»: the Wear Engine link, shared by the hub, shown where it matters.
        val watch = ui.settingsCard("Годинник")
        watchBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        watch.addView(watchBlock); root.addView(watch)
        renderWatch()
        Shortcuts.card(this, ui, root, "svitlo")
        root.addView(ui.label("Віджет «Світло» — з меню віджетів робочого столу.", 12f, ui.muted).apply { setPadding(ui.dp(4), ui.dp(8), 0, 0) })
        setContentView(ui.page(root))
    }


    private fun refreshFound() {
        if (settings.get() == null || found.currentTextColor == ui.warn) return
        val resolved = data.resolved
        val err = ScreenModel.errorText(data.error)
        when {
            resolved != null -> { found.setTextColor(ui.ok); found.text = "Знайдено: черга $resolved" }
            err != null -> { found.setTextColor(ui.muted); found.text = err }
        }
    }

    private fun renderWatch() {
        val box = watchBlock ?: return
        box.removeAllViews()
        val w = WatchStatus.get(this)
        box.addView(ui.label(w.line(), 14f, if (w.problem) ui.warn else ui.text).apply { setPadding(0, ui.dp(4), 0, 0) })
        box.addView(ui.label(w.exchangeLine(System.currentTimeMillis(), ua.wristhub.core.svitlo.OutageCalendar.KYIV) + " · через Wear Engine", 12f, ui.muted))
        if (w.auth != true) box.addView(ui.pill("Дозволити Wear Engine", false, 14f) {
            WearLink(this, emptyList()) { _, _, _ -> }.requestAuth { ok ->
                // The service's link was started before approval: rebuild it now.
                if (ok) startForegroundService(Intent(this, HubService::class.java).setAction(HubService.ACTION_RELINK))
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) } })
        if (Lab.on(this, "log") && w.connected) box.addView(ui.pill("Заміряти канал (журнал)", false, 13f) {
            startForegroundService(Intent(this, HubService::class.java).setAction(HubService.ACTION_PROBE))
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) } })
        calStatus?.text = if (!CalendarSync(this).hasPermission()) "немає дозволу на календар" else cal.lastStatus.ifEmpty { "ще не оновлювався" }
    }

    override fun onResume() {
        super.onResume()
        HubLog.listener = { runOnUiThread { refreshFound(); renderWatch() } }
        renderWatch(); refreshFound()
    }

    override fun onPause() { HubLog.listener = null; super.onPause() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (CalendarSync(this).hasPermission()) sync()
        renderWatch()
    }

    companion object { fun open(a: Activity) = a.startActivity(Intent(a, SvitloSettingsActivity::class.java)) }
}
