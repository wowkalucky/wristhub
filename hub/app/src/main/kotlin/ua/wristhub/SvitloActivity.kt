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
import ua.wristhub.core.svitlo.Guide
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
    private lateinit var rows: DayRows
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
    /** True while the guide runs: the screen draws [Guide.demoDays] instead of the stored schedule. */
    private var demo = false
    private lateinit var scroll: android.widget.ScrollView
    private lateinit var nowCard: LinearLayout
    private lateinit var settingsBox: LinearLayout
    private var watchBlock: LinearLayout? = null
    private var calStatus: TextView? = null
    private lateinit var settingsBody: LinearLayout
    private lateinit var settingsHead: TextView
    private lateinit var calBlock: LinearLayout
    private var shortcutBtn: android.view.View? = null
    private lateinit var helpIcon: TextView
    private val overlay by lazy { CoachOverlay(this, ui) }
    private var guideSteps: List<ua.wristhub.core.svitlo.GuideStep> = emptyList()
    private var guideAt = -1 // index into [guideSteps]; -1 = no guide
    private var guideWasTomorrow = false
    private var guideWasExpanded = false
    private lateinit var todayCard: LinearLayout
    private lateinit var tomorrowCard: LinearLayout
    private lateinit var todayRows: LinearLayout
    private var refreshStartedAt = 0L

    private val past = Color.parseColor("#7A4A2A")
    private val grey = Color.parseColor("#3A4048")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        settings = PrefsSettingsStore(this); data = SvitloStore(this); cal = CalendarPrefs(this); rows = DayRows(this, ui)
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
            helpIcon = ui.label("?", 20f, ui.muted, bold = true).apply {
                gravity = Gravity.CENTER; contentDescription = "Допомога"
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
                setOnClickListener { v -> helpMenu(v) }
            }
            addView(helpIcon, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply { rightMargin = ui.dp(4) })
            refreshIcon = android.widget.ImageView(this@SvitloActivity).apply {
                setImageResource(R.drawable.ic_refresh); contentDescription = "Оновити"
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
                setOnClickListener { refresh(force = true) }
            }
            addView(refreshIcon, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
        })

        val now = ui.cardBox(); nowCard = now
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


        settingsBox = settingsCard(); root.addView(settingsBox)
        scroll = ui.page(root)
        setContentView(scroll)
        show()
        if (Guide.shouldAutoShow(getSharedPreferences(GUIDE_PREFS, MODE_PRIVATE).getInt("seen", 0))) root.postDelayed({ startGuide() }, 300)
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
        // Demo (during the guide): its own schedule at a fixed 14:20, never read from or written to any store.
        val realNow = ZonedDateTime.now(OutageCalendar.KYIV)
        val now = if (demo) realNow.toLocalDate().atTime(Guide.DEMO_NOW_MIN / 60, Guide.DEMO_NOW_MIN % 60).atZone(OutageCalendar.KYIV) else realNow
        val stored = if (demo) Triple("6.2", Guide.demoDays(now.toLocalDate()), now.toInstant().toEpochMilli()) else data.load()
        val queue = stored?.first ?: data.resolved ?: settings.get()?.queue ?: ""
        val st = PowerState.compute(stored?.second, now.toLocalDate(), now.hour * 60 + now.minute, if (demo) stored!!.third else System.currentTimeMillis(), stored?.third)
        val sc = if (showTomorrow) ScreenModel.tomorrow(queue, stored?.second, stored?.third, now)
            else ScreenModel.build(demo || settings.get() != null, queue, stored?.second, stored?.third, now, refreshing && !demo, if (demo) null else data.error)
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
        source.text = if (demo) "Демо-розклад" else if (beta) "Полтаваобленерго · beta" else ""
        source.setTextColor(if (demo) ui.accent else ui.muted)
        source.visibility = if (demo || beta) android.view.View.VISIBLE else android.view.View.GONE
        if (!demo) SvitloWidget.updateAll(this)

        val stale = stored != null && st.reason == "stale"
        rows.render(todayRows, now.toLocalDate(), stored?.second, now.hour * 60 + now.minute, stale)
        rows.render(tomorrow, now.toLocalDate().plusDays(1), stored?.second, null, stale)

        refreshFound()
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
        settingsBody = sv; settingsHead = head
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
        calBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
        sv.addView(calBlock)

        sv.addView(save.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) } })
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm != null && sm.isRequestPinShortcutSupported) {
            shortcutBtn = ui.pill("Ярлик на робочий стіл", false, 14f) { pin(sm) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) } }
            sv.addView(shortcutBtn)
        }
        // The watch part of «Світло»: the Wear Engine link, shared by the hub, shown where it matters.
        sv.addView(ui.label("Годинник", 15f, bold = true).apply { setPadding(0, ui.dp(18), 0, 0) })
        watchBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sv.addView(watchBlock)
        renderWatch()
        return card
    }

    private fun helpMenu(anchor: android.view.View) = android.widget.PopupMenu(this, anchor).apply {
        menu.add(0, 1, 0, "Показати гід"); menu.add(0, 2, 1, "Інструкція")
        setOnMenuItemClickListener { if (it.itemId == 1) startGuide() else SvitloHelpActivity.open(this@SvitloActivity, null); true }
    }.show()

    private fun setExpanded(on: Boolean) {
        settingsBody.visibility = if (on) android.view.View.VISIBLE else android.view.View.GONE
        settingsHead.text = if (on) "Налаштування  ▾" else "Налаштування  ▸"
    }

    private fun targetView(t: ua.wristhub.core.svitlo.GuideTarget): android.view.View? = when (t) {
        ua.wristhub.core.svitlo.GuideTarget.RING -> nowCard
        ua.wristhub.core.svitlo.GuideTarget.LEGEND -> legend
        ua.wristhub.core.svitlo.GuideTarget.TODAY -> todayCard
        ua.wristhub.core.svitlo.GuideTarget.TOMORROW -> tomorrowCard
        ua.wristhub.core.svitlo.GuideTarget.REFRESH -> refreshIcon
        ua.wristhub.core.svitlo.GuideTarget.SETTINGS -> settingsBox
        ua.wristhub.core.svitlo.GuideTarget.CALENDAR -> calBlock
        ua.wristhub.core.svitlo.GuideTarget.SHORTCUT -> shortcutBtn
        ua.wristhub.core.svitlo.GuideTarget.HELP -> helpIcon
    }

    /** Coach marks over the real screen, drawn on the demo schedule; the stores are never touched. */
    private fun startGuide() {
        if (guideAt >= 0) return
        guideSteps = Guide.steps.filter { targetView(it.target) != null }
        guideWasTomorrow = showTomorrow; guideWasExpanded = settingsBody.visibility == android.view.View.VISIBLE
        demo = true; guideAt = 0
        // Freeze the page under the overlay: no keyboard, no typing into settings, TalkBack only sees the bubble.
        scroll.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS // or closing the «?» menu refocuses the field
        hideKeyboard()
        scroll.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        overlay.onNext = { if (guideAt >= guideSteps.size - 1) finishGuide() else { guideAt++; showStep() } }
        overlay.onSkip = { finishGuide() }
        overlay.onMore = { SvitloHelpActivity.open(this, guideSteps[guideAt].helpId) }
        showStep()
    }

    private fun showStep() {
        val step = guideSteps[guideAt]
        val t = step.target
        showTomorrow = t == ua.wristhub.core.svitlo.GuideTarget.TOMORROW
        setExpanded(t in listOf(ua.wristhub.core.svitlo.GuideTarget.SETTINGS, ua.wristhub.core.svitlo.GuideTarget.CALENDAR, ua.wristhub.core.svitlo.GuideTarget.SHORTCUT) || guideWasExpanded)
        show()
        val v = targetView(t) ?: return
        scroll.post {
            if (guideAt < 0 || guideSteps.getOrNull(guideAt) !== step) return@post // the guide ended or moved on meanwhile
            hideKeyboard()
            // Bring the target to about a quarter from the top (or as far as the page scrolls).
            val loc = IntArray(2); v.getLocationInWindow(loc); val sl = IntArray(2); scroll.getLocationInWindow(sl)
            val y = scroll.scrollY + (loc[1] - sl[1]) - (topInset() + if (v.height > scroll.height / 3) ui.dp(16) else scroll.height / 4) // tall targets to the top, so the bubble fits below
            if (t == ua.wristhub.core.svitlo.GuideTarget.HELP || t == ua.wristhub.core.svitlo.GuideTarget.REFRESH) scroll.scrollTo(0, 0) else scroll.scrollTo(0, maxOf(0, y))
            overlay.show(v, step.title, step.body, "${guideAt + 1} / ${guideSteps.size}", guideAt == guideSteps.size - 1)
        }
    }

    // The «?» menu holds window focus while startGuide runs; the keyboard can only be hidden once it returns.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && guideAt >= 0) hideKeyboard()
    }

    /** Drop focus from a settings field and close the keyboard (the page blocks focus while the guide runs). */
    private fun hideKeyboard() {
        currentFocus?.clearFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(android.view.WindowInsets.Type.ime())
    }

    /** Status-bar height even before the page has applied its insets (first frame after a cold start). */
    private fun topInset(): Int = maxOf(scroll.paddingTop,
        if (android.os.Build.VERSION.SDK_INT >= 30) window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.top ?: 0 else 0)

    private fun finishGuide() {
        if (guideAt < 0) return
        getSharedPreferences(GUIDE_PREFS, MODE_PRIVATE).edit().putInt("seen", Guide.VERSION).apply()
        guideAt = -1; demo = false; overlay.dismiss()
        scroll.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        scroll.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        showTomorrow = guideWasTomorrow
        setExpanded(settings.get() == null || guideWasExpanded)
        show()
        // First run: end where the person enters their account or queue (spec); otherwise back to the top.
        if (settings.get() == null) scroll.post { scroll.smoothScrollTo(0, settingsBox.top) } else scroll.scrollTo(0, 0)
    }

    @Deprecated("Back finishes the guide first")
    override fun onBackPressed() {
        if (guideAt >= 0) finishGuide() else @Suppress("DEPRECATION") super.onBackPressed()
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
        HubLog.listener = { runOnUiThread { if (data.ranAt >= refreshStartedAt) refreshing = false; show(); renderWatch() } }
        renderWatch()
        show()
        if (guideAt >= 0) showStep()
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
        private const val GUIDE_PREFS = "guide"
        private const val FRESH_MS = 15 * 60 * 1000L
    }
}
