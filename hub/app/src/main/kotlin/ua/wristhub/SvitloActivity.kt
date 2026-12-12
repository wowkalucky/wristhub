package ua.wristhub

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import ua.wristhub.core.svitlo.DayPlan
import ua.wristhub.core.svitlo.OutageCalendar
import ua.wristhub.core.svitlo.PowerState
import ua.wristhub.core.svitlo.ScreenModel
import ua.wristhub.core.svitlo.Operators
import ua.wristhub.core.svitlo.SvitloSettings
import java.time.ZonedDateTime

/** Phone screen of the Svitlo micro-app: the watch ring for a quick glance, tomorrow, and the settings. */
class SvitloActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var settings: PrefsSettingsStore
    private lateinit var data: SvitloStore
    private lateinit var cal: CalendarPrefs
    private lateinit var ring: RingView
    private lateinit var line1: TextView
    private lateinit var line2: TextView
    private lateinit var elapsed: TextView
    private lateinit var legend: TextView
    private lateinit var source: TextView
    private lateinit var tomorrow: LinearLayout
    private lateinit var found: TextView
    private lateinit var refreshIcon: android.widget.ImageView
    private var mode = "account"
    private var operator = Operators.PE
    private var refreshing = false
    private var showTomorrow = false
    private lateinit var todayCard: LinearLayout
    private lateinit var tomorrowCard: LinearLayout
    private lateinit var todayRows: LinearLayout
    private var refreshStartedAt = 0L

    private val past = Color.parseColor("#7A4A2A")
    private val grey = Color.parseColor("#3A4048")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        settings = PrefsSettingsStore(this); data = SvitloStore(this); cal = CalendarPrefs(this)
        mode = settings.get()?.mode ?: "account"
        operator = settings.get()?.operator ?: Operators.PE
        build()
    }

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            if (intent?.action == null) addView(ui.label("←", 26f).apply {
                setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() }
            })
            addView(android.widget.ImageView(this@SvitloActivity).apply { setImageResource(R.mipmap.ic_svitlo) }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("Світло", 26f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            refreshIcon = android.widget.ImageView(this@SvitloActivity).apply {
                setImageResource(R.drawable.ic_refresh); contentDescription = "Оновити"
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
                setOnClickListener { refresh(force = true) }
            }
            addView(refreshIcon, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
        })

        val now = ui.cardBox()
        ring = RingView(this)
        now.addView(ring, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = ui.dp(24); rightMargin = ui.dp(24) })
        line1 = ui.label("", 20f, bold = true).apply { gravity = Gravity.CENTER }
        line2 = ui.label("", 15f, ui.muted).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) }
        elapsed = ui.label("", 16f).apply {
            gravity = Gravity.CENTER; setPadding(0, ui.dp(6), 0, 0)
            maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP) // always one line
        }
        now.addView(line1, LinearLayout.LayoutParams(-1, -2)); now.addView(elapsed, LinearLayout.LayoutParams(-1, -2)); now.addView(line2, LinearLayout.LayoutParams(-1, -2))
        legend = ui.label("▬ відключення    ┅ може не бути (перемикання)", 12f, ui.muted).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(8), 0, 0) }
        source = ui.label("", 12f, ui.muted).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) }
        now.addView(legend, LinearLayout.LayoutParams(-1, -2)); now.addView(source, LinearLayout.LayoutParams(-1, -2))
        root.addView(now)

        // «Сьогодні» / «Завтра»: tap a section and the ring above draws that day.
        todayCard = ui.cardBox().apply { setOnClickListener { if (showTomorrow) { showTomorrow = false; show() } } }
        todayCard.addView(ui.label("Сьогодні", 17f, bold = true))
        todayRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(6), 0, 0) }
        todayCard.addView(todayRows); root.addView(todayCard)

        tomorrowCard = ui.cardBox().apply { setOnClickListener { if (!showTomorrow) { showTomorrow = true; show() } } }
        tomorrowCard.addView(ui.label("Завтра", 17f, bold = true))
        tomorrow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(6), 0, 0) }
        tomorrowCard.addView(tomorrow); root.addView(tomorrowCard)


        root.addView(settingsCard())
        setContentView(ui.page(root))
        show()
    }

    private fun pin(sm: ShortcutManager) {
        val info = ShortcutInfo.Builder(this, "svitlo-pin")
            .setShortLabel("Світло").setIcon(Icon.createWithResource(this, R.mipmap.ic_svitlo))
            .setIntent(Intent(this, SvitloActivity::class.java).setAction(ACTION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
            .build()
        sm.requestPinShortcut(info, null)
    }

    /** Draws the stored schedule against the current time (ScreenModel mirrors the watch's view.js). */
    private fun show() {
        val now = ZonedDateTime.now(OutageCalendar.KYIV)
        val stored = data.load()
        val queue = stored?.first ?: data.resolved ?: settings.get()?.queue ?: ""
        val st = PowerState.compute(stored?.second, now.toLocalDate(), now.hour * 60 + now.minute, System.currentTimeMillis(), stored?.third)
        val sc = if (showTomorrow) ScreenModel.tomorrow(queue, stored?.second, stored?.third, now)
            else ScreenModel.build(settings.get() != null, queue, stored?.second, stored?.third, now, refreshing, data.error)
        fun outline(card: LinearLayout, on: Boolean) {
            card.background = ui.round(ui.card).apply { if (on) setStroke(ui.dp(2), ui.accent) }
        }
        outline(todayCard, !showTomorrow); outline(tomorrowCard, showTomorrow)
        ring.screen = sc
        if (refreshing && refreshIcon.animation == null) refreshIcon.startAnimation(android.view.animation.RotateAnimation(0f, 360f,
            android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f, android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f).apply {
            duration = 900; repeatCount = android.view.animation.Animation.INFINITE; interpolator = android.view.animation.LinearInterpolator()
        }) else if (!refreshing) refreshIcon.clearAnimation()
        line1.text = sc.line1
        line2.text = sc.line2; line2.setTextColor(if (sc.line2Warn) ui.warn else ui.muted)
        elapsed.text = sc.elapsed ?: ""; elapsed.setTextColor(Color.parseColor(sc.stateColor))
        elapsed.visibility = if (sc.elapsed == null) android.view.View.GONE else android.view.View.VISIBLE
        legend.visibility = if (sc.arcs.any { it.dashed }) android.view.View.VISIBLE else android.view.View.GONE
        val beta = settings.get()?.operator == Operators.POE
        source.text = if (beta) "Полтаваобленерго · beta" else ""
        source.visibility = if (beta) android.view.View.VISIBLE else android.view.View.GONE
        SvitloWidget.updateAll(this)

        val stale = stored != null && st.reason == "stale"
        renderDay(todayRows, now.toLocalDate(), stored?.second, now.hour * 60 + now.minute, stale)
        renderDay(tomorrow, now.toLocalDate().plusDays(1), stored?.second, null, stale)

        refreshFound()
    }

    /** One day as rows: outage time (+ switching tail), its hours, and power hours until the next one. Past rows dimmed. */
    private fun renderDay(box: LinearLayout, date: java.time.LocalDate, days: List<ua.wristhub.core.svitlo.Day>?, nowMin: Int?, stale: Boolean) {
        box.removeAllViews()
        val day = days?.firstOrNull { it.date == date.toString() }
        val head = "%02d.%02d".format(date.dayOfMonth, date.monthValue)
        when {
            day == null -> box.addView(ui.label("$head · розкладу ще немає", 15f, ui.muted))
            day.outages.isEmpty() -> box.addView(ui.label("$head · відключень не заплановано", 15f, ui.ok))
            else -> {
                val rows = DayPlan.rows(day.outages, day.maybe)
                box.addView(ui.label("$head · без світла ${DayPlan.hours(rows.sumOf { it.offMinutes })} год", 14f, ui.muted))
                rows.forEach { r ->
                    val past = nowMin != null && r.tailTo <= nowMin
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, 0)
                        alpha = if (past) 0.4f else 1f
                    }
                    row.addView(ui.label("", 18f, ui.accent, bold = true).apply {
                        // Switching tail («може не бути»): small «⋯13:00» after the certain end.
                        val main = "${PowerState.hhmm(r.outage.from)} – ${PowerState.hhmm(r.outage.to)}"
                        text = if (r.tailTo == r.outage.to) main else android.text.SpannableString("$main ⋯${PowerState.hhmm(r.tailTo)}").apply {
                            setSpan(android.text.style.RelativeSizeSpan(0.62f), main.length, length, 0)
                            setSpan(android.text.style.ForegroundColorSpan(ui.warn), main.length, length, 0)
                        }
                        maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(12, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP) // narrow phones: shrink, never wrap
                    }, LinearLayout.LayoutParams(0, ui.dp(26), 1f))
                    row.addView(hoursCell(R.drawable.ic_bulb_off, DayPlan.hours(r.offMinutes), Color.parseColor("#FF5A4F"), plusSlot = false, plus = false))
                    row.addView(if (r.lightMinutes > 0) hoursCell(R.drawable.ic_bulb_on, DayPlan.hours(r.lightMinutes), ui.ok, plusSlot = true, plus = r.openEnded)
                        else hoursCell(null, "", ui.ok, plusSlot = true, plus = false))
                    box.addView(row)
                }
            }
        }
        if (stale && day != null) box.addView(ui.label("дані застарілі — може змінитися", 13f, ui.warn).apply { setPadding(0, ui.dp(6), 0, 0) })
    }

    /**
     * Fixed-width cell: bulb + hours, right-aligned with tabular digits so columns line up for any value
     * ("2.0", "13.5"). The power column keeps a slot for "+" in every row, so the digits never shift.
     */
    private fun hoursCell(icon: Int?, text: String, color: Int, plusSlot: Boolean, plus: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ui.dp(if (plusSlot) 84 else 72), -2)
        if (icon != null) addView(android.widget.ImageView(this@SvitloActivity).apply { setImageResource(icon) },
            LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { rightMargin = ui.dp(4) })
        addView(ui.label(text, 16f, color, bold = true).apply { fontFeatureSettings = "tnum"; maxLines = 1 })
        if (plusSlot) addView(ui.label(if (plus) "+" else "", 16f, color, bold = true).apply { gravity = Gravity.START },
            LinearLayout.LayoutParams(ui.dp(12), -2))
    }

    private fun refresh(force: Boolean) {
        if (settings.get() == null) return
        val stored = data.load()
        if (!force && stored != null && System.currentTimeMillis() - stored.third < FRESH_MS) return
        refreshing = true; refreshStartedAt = System.currentTimeMillis(); show()
        startForegroundService(Intent(this, HubService::class.java).setAction(HubService.ACTION_SYNC).putExtra(HubService.EXTRA_REBUILD, false))
    }

    private fun sync(rebuild: Boolean = false) = startForegroundService(
        Intent(this, HubService::class.java).setAction(HubService.ACTION_SYNC).putExtra(HubService.EXTRA_REBUILD, rebuild),
    )

    private fun settingsCard(): LinearLayout {
        val card = ui.cardBox()
        val sv = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(4), 0, 0) }
        val head = ui.label("", 17f, bold = true).apply { setPadding(0, ui.dp(2), 0, ui.dp(2)) }
        fun showHead() { head.text = if (sv.visibility == android.view.View.VISIBLE) "Налаштування  ▾" else "Налаштування  ▸" }
        sv.visibility = if (settings.get() == null) android.view.View.VISIBLE else android.view.View.GONE // first run: open
        head.setOnClickListener { sv.visibility = if (sv.visibility == android.view.View.VISIBLE) android.view.View.GONE else android.view.View.VISIBLE; showHead() }
        showHead()
        card.addView(head); card.addView(sv)
        sv.addView(ui.label("Оператор", 13f, ui.muted).apply { setPadding(0, ui.dp(8), 0, ui.dp(4)) })
        val opSpinner = android.widget.Spinner(this, android.widget.Spinner.MODE_DROPDOWN).apply {
            adapter = object : android.widget.ArrayAdapter<String>(this@SvitloActivity, android.R.layout.simple_spinner_item, Operators.all.map { it.second }) {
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
            refreshing = true; refreshStartedAt = System.currentTimeMillis(); sync(); show()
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
        calRow.addView(Switch(this).apply {
            // Default dark theme makes on/off look alike: orange when on, grey when off.
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = android.content.res.ColorStateList(states, intArrayOf(ui.accent, ui.muted))
            trackTintList = android.content.res.ColorStateList(states, intArrayOf(past, grey))
            isChecked = cal.enabled
            setOnCheckedChangeListener { _, on ->
                cal.enabled = on
                if (on) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 1)
                sync()
            }
        })
        sv.addView(calRow)
        sv.addView(ui.label("Подія для кожного відключення в календарі «Світло» — видно у віджеті календаря на годиннику.", 12f, ui.muted))
        sv.addView(ui.label("Нагадати за", 14f, ui.muted).apply { setPadding(0, ui.dp(12), 0, ui.dp(6)) })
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
        sv.addView(remRow)

        sv.addView(save.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) } })
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm != null && sm.isRequestPinShortcutSupported) {
            sv.addView(ui.pill("Ярлик на робочий стіл", false, 14f) { pin(sm) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) } })
        }
        return card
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

    override fun onResume() {
        super.onResume()
        HubLog.listener = { runOnUiThread { if (data.ranAt >= refreshStartedAt) refreshing = false; show() } }
        show()
        refresh(force = false)
        ticker.postDelayed(tick, 60_000L - System.currentTimeMillis() % 60_000L)
    }

    // Minutes in «без світла 1 год 10 хв» and the «now» dot move while the screen stays open.
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { show(); ticker.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L) }
    }

    override fun onPause() {
        ticker.removeCallbacks(tick)
        HubLog.listener = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (CalendarSync(this).hasPermission()) sync()
    }

    companion object {
        const val ACTION = "ua.wristhub.SVITLO"
        private const val FRESH_MS = 15 * 60 * 1000L
    }
}
