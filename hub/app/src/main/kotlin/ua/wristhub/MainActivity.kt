package ua.wristhub

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** WristHub main screen: the watch link and the list of micro-apps (each opens its own phone screen). */
class MainActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var log: TextView
    private var watchMark: android.widget.ImageView? = null
    private var boxesWatchMark: android.widget.ImageView? = null
    private var boxesLine: TextView? = null
    private var remontyLine: TextView? = null
    private lateinit var svitloLine: TextView
    private lateinit var tarifyLine: TextView
    private lateinit var updateLine: TextView
    private lateinit var updateButton: android.widget.Button
    private var updateBusy = false
    private lateinit var updateNotes: TextView

    private fun changelog(): String = try { assets.open("CHANGELOG.md").bufferedReader().use { it.readText() } } catch (e: Exception) { "" }

    /** «Оновлено до X» card, once per update: changelog sections since the last version this phone ran. */
    private fun whatsNew(): LinearLayout? {
        val p = getSharedPreferences("update", MODE_PRIVATE)
        val seen = p.getString("seen", null)
        val current = BuildConfig.VERSION_NAME
        if (seen == current) return null
        val md = changelog()
        val parts = if (seen != null) ua.wristhub.core.Changelog.between(md, seen, current) else {
            // No record yet: a fresh install announces nothing; an update from a version without this card shows its own notes.
            val pi = packageManager.getPackageInfo(packageName, 0)
            if (pi.firstInstallTime == pi.lastUpdateTime) emptyList()
            else ua.wristhub.core.Changelog.section(md, current)?.let { listOf(current to it) } ?: emptyList()
        }
        if (parts.isEmpty()) { p.edit().putString("seen", current).apply(); return null }
        val card = ui.cardBox()
        card.addView(ui.label("Оновлено до $current", 17f, ui.accent, bold = true))
        parts.forEach { (v, body) ->
            if (parts.size > 1) card.addView(ui.label(v, 13f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
            card.addView(ui.label(body.replace("- ", "• "), 14f).apply { setPadding(0, ui.dp(4), 0, 0) })
        }
        card.addView(ui.pill("Зрозуміло", false, 14f) {
            p.edit().putString("seen", current).apply(); (card.parent as? android.view.ViewGroup)?.removeView(card)
        }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(10) } })
        return card
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 1)
        build()
        Updater.schedule(this)
        TarifyJob.schedule(this)
    }

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(24), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("WristHub", 26f, bold = true))
        })

        whatsNew()?.let { root.addView(it) }

        val apps = ui.cardBox()
        apps.addView(ui.label("Мікро-застосунки", 17f, bold = true))
        // Watch apps with their own row here; «Бокси» (also on the watch) keeps its Lab row below.
        WatchApps.all.filter { it.app == "svitlo" }.forEach { a ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
                isClickable = true; isFocusable = true
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            }
            if (a.app == "svitlo") {
                row.addView(android.widget.ImageView(this).apply { setImageResource(R.mipmap.ic_svitlo) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                col.addView(ui.label("Світло", 16f, bold = true))
                svitloLine = ui.label("", 13f, ui.muted); col.addView(svitloLine)
                row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                // The watch part: ⌚ muted when it is on the link, orange when something needs a look (details in «Світло» settings).
                watchMark = android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_watch); contentDescription = "Годинник" }
                row.addView(watchMark, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
                row.setOnClickListener { startActivity(Intent(this, SvitloActivity::class.java)) }
            } else row.addView(ui.label(a.app, 15f), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(ui.label("›", 26f, ui.muted))
            apps.addView(row)
        }
        // Phone-only micro-app (no watch part yet).
        apps.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_tarify) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Тарифи", 16f, bold = true))
            tarifyLine = ui.label("", 13f, ui.muted); col.addView(tarifyLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, TarifyActivity::class.java)) }
        })
        if (Lab.on(this, "boxes")) apps.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_boxes) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Бокси", 16f, bold = true))
            boxesLine = ui.label("", 13f, ui.muted); col.addView(boxesLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            // Lab flask, then the watch part — tinted like Svitlo's.
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Лабораторія"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(8) })
            boxesWatchMark = android.widget.ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_watch); contentDescription = "Годинник" }
            addView(boxesWatchMark, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, BoxesActivity::class.java)) }
        })
        if (Lab.on(this, "remonty")) apps.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_remonty) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Ремонти", 16f, bold = true))
            remontyLine = ui.label("", 13f, ui.muted); col.addView(remontyLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Лабораторія"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, RemontyActivity::class.java)) }
        })
        root.addView(apps)

        val up = ui.cardBox()
        val upRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        updateLine = ui.label("", 14f, ui.muted).apply {
            var taps = 0; var last = 0L
            setOnClickListener {
                val t = System.currentTimeMillis(); taps = if (t - last < 1500) taps + 1 else 1; last = t
                if (taps >= 7) {
                    taps = 0; Lab.setUnlocked(this@MainActivity, !Lab.unlocked(this@MainActivity))
                    android.widget.Toast.makeText(this@MainActivity, if (Lab.unlocked(this@MainActivity)) "Лабораторію відкрито" else "Лабораторію сховано", android.widget.Toast.LENGTH_SHORT).show()
                    build()
                }
            }
        }
        upRow.addView(updateLine, LinearLayout.LayoutParams(0, -2, 1f))
        updateButton = ui.pill("Перевірити", false, 14f) { onUpdateClick() }
        upRow.addView(updateButton)
        up.addView(upRow)
        updateNotes = ui.label("", 13f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) }
        up.addView(updateNotes)
        root.addView(up)

        if (Lab.unlocked(this)) root.addView(ui.cardBox().apply {
            addView(ui.label("Лабораторія", 17f, ui.accent, bold = true))
            addView(ui.label("Особисте й експериментальне. Сховати — 7 тапів по версії.", 12f, ui.muted))
            Lab.features.forEach { f ->
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(10), 0, 0)
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.label(f.title, 15f)); addView(ui.label(f.note, 12f, ui.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.switch(Lab.raw(this@MainActivity, f.key)) { on ->
                        Lab.set(this@MainActivity, f.key, on)
                        // «Бокси» on the watch has its own process: follow the switch.
                        if (f.key == "boxes") { if (Lab.on(this@MainActivity, "boxes")) BoxesLinkService.start(this@MainActivity) else stopService(Intent(this@MainActivity, BoxesLinkService::class.java)) }
                        build()
                    })
                })
            }
        })
        log = ui.label("", 11f, ui.muted).apply { setTextIsSelectable(true); setPadding(0, ui.dp(16), 0, 0); visibility = View.GONE }
        if (Lab.on(this, "log")) {
            root.addView(ui.label("Журнал ▾", 13f, ui.muted).apply {
                setPadding(0, ui.dp(16), 0, 0); setOnClickListener { log.visibility = if (log.visibility == View.GONE) View.VISIBLE else View.GONE }
            })
            root.addView(log)
        }
        setContentView(ui.page(root))
        refreshStatus()
    }

    private fun refreshStatus() {
        val ws = WatchStatus.get(this)
        watchMark?.imageTintList = android.content.res.ColorStateList.valueOf(if (ws.problem) ui.accent else ui.muted)
        boxesWatchMark?.imageTintList = android.content.res.ColorStateList.valueOf(if (WatchStatus.boxes(this).problemFor("boxes")) ui.accent else ui.muted)
        remontyLine?.text = RemontyStore(this).let { st -> st.load().let { r -> st.objOf(r) to r } }.let { (id, r) ->
            val o = r.objects.firstOrNull { it.id == id } // the object chosen in «Ремонти»
            val t = ua.wristhub.core.remonty.Forecast.totals(r, o?.id, RemontyStore.today().toString())
            when {
                r.stages.none { !it.capital } && r.expenses.isEmpty() -> "почни з плану"
                t.perM2NowKop != null -> "${o?.name}: ${RFmt.uah(t.perM2NowKop!!)}/м² → ${RFmt.uah(t.perM2ForecastKop!!)}/м²"
                else -> "${o?.name}: сплачено ${RFmt.uah(t.paidKop)} з ${RFmt.uah(t.forecastKop)}"
            }
        }
        boxesLine?.text = BoxesStore(this).let { st ->
            ua.wristhub.core.boxes.OpenMonths.list(st.ledger, st.cabinet, java.time.YearMonth.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV))
                .firstOrNull()?.let { "${ua.wristhub.core.boxes.Boxes.monthName(it.month)}: ${it.status}" } ?: "усе закрито"
        }
        val store = SvitloStore(this)
        svitloLine.text = when {
            PrefsSettingsStore(this).get() == null -> "не налаштовано"
            store.resolved != null -> "черга ${store.resolved}"
            else -> "активний"
        }
        log.text = HubLog.text()
        val t = TarifyStore(this)
        tarifyLine.text = t.meters.firstOrNull()?.let { m ->
            val c = ua.wristhub.core.tarify.TariffModel.card(m, t.data, java.time.ZonedDateTime.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV))
            "${m.name}: ${c.main}" + (if (c.stale) " · застаріло" else "") + if (t.meters.size > 1) " · ще ${t.meters.size - 1}" else ""
        } ?: "додай точку обліку"
        showUpdate()
    }

    private fun showUpdate(msg: String? = null) {
        val r = Updater.available(this)
        updateLine.text = msg ?: if (r != null) "Доступна версія ${r.version}" else "WristHub ${BuildConfig.VERSION_NAME}"
        updateLine.setTextColor(if (r != null && msg == null) ui.accent else ui.muted)
        updateButton.text = if (r != null) "Оновити" else "Перевірити"
        updateButton.isEnabled = !updateBusy
        updateNotes.text = r?.notes?.replace("- ", "• ") ?: ""
        updateNotes.visibility = if (r != null && r.notes.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun onUpdateClick() {
        if (updateBusy) return
        val r = Updater.available(this)
        if (r != null && Updater.needsInstallPermission(this)) { showUpdate("Дозволь встановлення й натисни ще раз"); return }
        updateBusy = true; showUpdate(if (r != null) "Завантажую ${r.version}…" else "Перевіряю…")
        Thread {
            val msg = try {
                if (r != null) Updater.downloadAndInstall(this, r)?.let { "Не вдалося: $it" }
                else if (Updater.check(this, notify = false) == null) "Встановлено останню версію ${BuildConfig.VERSION_NAME}" else null
            } catch (e: Exception) { "Не вдалося: ${e.javaClass.simpleName}" }
            runOnUiThread { updateBusy = false; showUpdate(msg) }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        // Start the hub, or relink it if an update left it without the watch (Health refuses a background start).
        startForegroundService(Intent(this, HubService::class.java).setAction(HubService.ACTION_WAKE))
        if (Lab.on(this, "boxes")) BoxesLinkService.start(this)
        HubLog.listener = { runOnUiThread { refreshStatus() } }
        refreshStatus()
    }

    override fun onPause() {
        HubLog.listener = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (CalendarSync(this).hasPermission()) startForegroundService(Intent(this, HubService::class.java).setAction(HubService.ACTION_SYNC))
        refreshStatus()
    }
}
