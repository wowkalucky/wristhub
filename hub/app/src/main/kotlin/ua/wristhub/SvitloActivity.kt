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
    private lateinit var refreshIcon: android.widget.ImageView
    private var refreshing = false
    private var showTomorrow = false
    /** True while the guide runs: the screen draws [Guide.demoDays] instead of the stored schedule. */
    private var demo = false
    private lateinit var scroll: android.widget.ScrollView
    private lateinit var nowCard: LinearLayout
    private lateinit var setupCard: LinearLayout
    private lateinit var helpIcon: android.view.View
    private lateinit var gearIcon: android.view.View
    private val overlay by lazy { CoachOverlay(this, ui) }
    private var guideSteps: List<ua.wristhub.core.svitlo.GuideStep> = emptyList()
    private var guideAt = -1 // index into [guideSteps]; -1 = no guide
    private var guideWasTomorrow = false
    private lateinit var todayCard: LinearLayout
    private lateinit var tomorrowCard: LinearLayout
    private lateinit var todayRows: LinearLayout
    private var refreshStartedAt = 0L

    private val past = Color.parseColor("#7A4A2A")
    private val grey = Color.parseColor("#3A4048")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "svitlo")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        settings = PrefsSettingsStore(this); data = SvitloStore(this); cal = CalendarPrefs(this); rows = DayRows(this, ui)
        build()
        if (intent?.getBooleanExtra(EXTRA_GUIDE, false) == true) scroll.postDelayed({ startGuide() }, 300)
    }

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        refreshIcon = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh); contentDescription = "Оновити"
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card, 22))
            setOnClickListener { refresh(force = true) }
        }
        val head = ui.header(this, R.mipmap.ic_svitlo, "Світло", back = intent?.action == null, extras = listOf(refreshIcon),
            help = { SvitloHelpActivity.open(this, null) }, settings = { SvitloSettingsActivity.open(this) })
        helpIcon = head.getChildAt(head.childCount - 2); gearIcon = head.getChildAt(head.childCount - 1)
        root.addView(head)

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


        // Not set up yet: one card that leads to ⚙.
        setupCard = ui.cardBox().apply {
            addView(ui.label("Вкажи свій особовий рахунок або чергу — і тут буде твій графік.", 15f))
            addView(ui.pill("Налаштувати", true, 15f) { SvitloSettingsActivity.open(this@SvitloActivity) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(12) })
        }
        root.addView(setupCard, 1)
        scroll = ui.page(root)
        setContentView(scroll)
        show()
        if (Guide.shouldAutoShow(getSharedPreferences(GUIDE_PREFS, MODE_PRIVATE).getInt("seen", 0))) root.postDelayed({ startGuide() }, 300)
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

        setupCard.visibility = if (!demo && settings.get() == null) android.view.View.VISIBLE else android.view.View.GONE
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

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(EXTRA_GUIDE, false) == true) scroll.postDelayed({ startGuide() }, 300)
    }

    private fun targetView(t: ua.wristhub.core.svitlo.GuideTarget): android.view.View? = when (t) {
        ua.wristhub.core.svitlo.GuideTarget.RING -> nowCard
        ua.wristhub.core.svitlo.GuideTarget.LEGEND -> legend
        ua.wristhub.core.svitlo.GuideTarget.TODAY -> todayCard
        ua.wristhub.core.svitlo.GuideTarget.TOMORROW -> tomorrowCard
        ua.wristhub.core.svitlo.GuideTarget.REFRESH -> refreshIcon
        ua.wristhub.core.svitlo.GuideTarget.SETTINGS -> gearIcon
        // Calendar and shortcut live behind ⚙ now: the «Налаштування — ⚙» step covers them.
        ua.wristhub.core.svitlo.GuideTarget.CALENDAR, ua.wristhub.core.svitlo.GuideTarget.SHORTCUT -> null
        ua.wristhub.core.svitlo.GuideTarget.HELP -> helpIcon
    }

    /** Coach marks over the real screen, drawn on the demo schedule; the stores are never touched. */
    private fun startGuide() {
        if (guideAt >= 0) return
        guideSteps = Guide.steps.filter { targetView(it.target) != null }
        guideWasTomorrow = showTomorrow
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
        show()
        val v = targetView(t) ?: return
        scroll.post {
            if (guideAt < 0 || guideSteps.getOrNull(guideAt) !== step) return@post // the guide ended or moved on meanwhile
            hideKeyboard()
            // Bring the target to about a quarter from the top (or as far as the page scrolls).
            val loc = IntArray(2); v.getLocationInWindow(loc); val sl = IntArray(2); scroll.getLocationInWindow(sl)
            val y = scroll.scrollY + (loc[1] - sl[1]) - (topInset() + if (v.height > scroll.height / 3) ui.dp(16) else scroll.height / 4) // tall targets to the top, so the bubble fits below
            if (t == ua.wristhub.core.svitlo.GuideTarget.HELP || t == ua.wristhub.core.svitlo.GuideTarget.REFRESH || t == ua.wristhub.core.svitlo.GuideTarget.SETTINGS) scroll.scrollTo(0, 0) else scroll.scrollTo(0, maxOf(0, y))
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
        show()
        scroll.scrollTo(0, 0)
        // First run: end where the person enters their account or queue.
        if (settings.get() == null) SvitloSettingsActivity.open(this)
    }

    @Deprecated("Back finishes the guide first")
    override fun onBackPressed() {
        if (guideAt >= 0) finishGuide() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        HubLog.listener = { runOnUiThread { if (data.ranAt >= refreshStartedAt) refreshing = false; show() } }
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

    companion object {
        const val ACTION = "ua.wristhub.SVITLO"
        /** Start the guide on opening (from the instruction's «Показати гід»). */
        const val EXTRA_GUIDE = "guide"
        private const val GUIDE_PREFS = "guide"
        private const val FRESH_MS = 15 * 60 * 1000L
    }
}
