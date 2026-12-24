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
    private var watchMark: android.widget.ImageView? = null
    private var boxesWatchMark: android.widget.ImageView? = null
    private var remontyWatchMark: android.widget.ImageView? = null
    private var boxesLine: TextView? = null
    private var remontyLine: TextView? = null
    private var kolesaLine: TextView? = null
    private var oseliLine: TextView? = null
    private var koshelLine: TextView? = null
    private var koshelStamp = -1L
    private var kursyLine: TextView? = null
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
        build()
        // After build(): a request still pending (e.g. the activity re-created by a font change) answers at once, into refreshStatus().
        arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            .filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            .takeIf { it.isNotEmpty() }?.let { requestPermissions(it.toTypedArray(), 1) }
        Updater.schedule(this)
        if (TarifyJob.wanted(this)) TarifyJob.schedule(this)
        Shortcuts.refreshLauncher(this)
    }

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(24), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("WristHub", 26f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.label("⚙", 26f, ui.muted).apply {
                contentDescription = "Налаштування"; setPadding(ui.dp(12), 0, ui.dp(4), 0)
                setOnClickListener { startActivity(Intent(this@MainActivity, HubSettingsActivity::class.java)) }
            })
        })

        whatsNew()?.let { root.addView(it) }

        val apps = ui.cardBox()
        apps.addView(ui.label("Мікро-застосунки", 17f, bold = true))
        val rows = HashMap<String, View>() // added below in the owner's order, only those switched on (⚙)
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
            rows[a.app] = row
        }
        // Phone-only micro-app (no watch part yet).
        rows["tarify"] = LinearLayout(this).apply {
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
        }
        rows["boxes"] = LinearLayout(this).apply {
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
                setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(8) })
            boxesWatchMark = android.widget.ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_watch); contentDescription = "Годинник" }
            addView(boxesWatchMark, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, BoxesActivity::class.java)) }
        }
        rows["remonty"] = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_remonty) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Будови", 16f, bold = true))
            remontyLine = ui.label("", 13f, ui.muted); col.addView(remontyLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(8) })
            remontyWatchMark = android.widget.ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_watch); contentDescription = "Годинник" }
            addView(remontyWatchMark, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, BuildsActivity::class.java)) }
        }
        rows["kolesa"] = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_kolesa) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Колеса", 16f, bold = true))
            kolesaLine = ui.label("", 13f, ui.muted); col.addView(kolesaLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, KolesaActivity::class.java)) }
        }
        rows["oseli"] = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_oseli) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Оселі", 16f, bold = true))
            oseliLine = ui.label("", 13f, ui.muted); col.addView(oseliLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, OseliActivity::class.java)) }
        }
        rows["koshel"] = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_koshel) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Кошелі", 16f, bold = true))
            koshelLine = ui.label("", 13f, ui.muted); col.addView(koshelLine); koshelStamp = -1L
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, KoshelActivity::class.java)) }
        }
        rows["kursy"] = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(12), 0, ui.dp(4))
            isClickable = true; isFocusable = true
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.field), null, ui.round(ui.card))
            addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_kursy) }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(ui.label("Курси", 16f, bold = true))
            kursyLine = ui.label("", 13f, ui.muted); col.addView(kursyLine)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_flask); contentDescription = "Експериментальний"
                imageTintList = android.content.res.ColorStateList.valueOf(ui.muted)
            }, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(10) })
            addView(ui.label("›", 26f, ui.muted))
            setOnClickListener { startActivity(Intent(this@MainActivity, KursyActivity::class.java)) }
        }
        val shown = appsWanted().also { appsShown = it }
        shown.forEach { k -> rows[k]?.let { apps.addView(it) } }
        if (shown.isEmpty()) apps.addView(ui.label("Усі вимкнено — увімкни потрібні в ⚙ Налаштування.", 13f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
        root.addView(apps)

        val up = ui.cardBox()
        val upRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        updateLine = ui.label("", 14f, ui.muted)
        upRow.addView(updateLine, LinearLayout.LayoutParams(0, -2, 1f))
        updateButton = ui.pill("Перевірити", false, 14f) { onUpdateClick() }
        upRow.addView(updateButton)
        up.addView(upRow)
        updateNotes = ui.label("", 13f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) }
        up.addView(updateNotes)
        root.addView(up)

        setContentView(ui.page(root))
        refreshStatus()
    }

    private fun refreshStatus() {
        val ws = WatchStatus.get(this)
        watchMark?.imageTintList = android.content.res.ColorStateList.valueOf(if (ws.problem) ui.accent else ui.muted)
        boxesWatchMark?.imageTintList = android.content.res.ColorStateList.valueOf(if (WatchStatus.boxes(this).problemFor("boxes")) ui.accent else ui.muted)
        remontyWatchMark?.imageTintList = android.content.res.ColorStateList.valueOf(if (WatchStatus.build(this).problemFor("remonty")) ui.accent else ui.muted)
        remontyLine?.text = BuildsStore(this).let { st -> st.load().let { r -> st.objOf(r) to r } }.let { (id, r) ->
            val o = r.objects.firstOrNull { it.id == id } // the object chosen in «Будови»
            val t = ua.wristhub.core.builds.Forecast.totals(r, o?.id, BuildsStore.today().toString())
            when {
                r.stages.none { !it.capital } && r.expenses.isEmpty() -> "почни з плану"
                t.perM2NowKop != null -> "${o?.name}: ${RFmt.uah(t.perM2NowKop!!)}/м² → ${RFmt.uah(t.perM2ForecastKop!!)}/м²"
                else -> "${o?.name}: сплачено ${RFmt.uah(t.paidKop)} з ${RFmt.uah(t.forecastKop)}"
            }
        }
        kursyLine?.text = KursyStore(this).let { st ->
            val t = KursyStore.today().toString()
            ua.wristhub.core.kursy.Kursy.cards(st.read(), t, listOf(ua.wristhub.core.money.RateSource.NBU) + st.shown.filter { it != ua.wristhub.core.money.RateSource.NBU }.take(1)).joinToString(" · ") { c ->
                "${KursyActivity.name(c.source)} " + (c.rate?.let { Fmt.dec(it, 2) } ?: "—") + if (c.approxFrom != null) " ≈" else "" }
        }
        // Heavy (reads the apps, pairs, transfers): off the main thread, and only when «Кошелі» data changed.
        koshelLine?.let { line ->
            val f = java.io.File(filesDir, "koshel.json"); val stamp = f.lastModified()
            if (stamp != koshelStamp) { koshelStamp = stamp; Thread {
                val text = KoshelStore(this).let { st -> st.load().let { k ->
                    if (k.ops.isEmpty() && k.manual.isEmpty()) "підключи банк або внеси витрату"
                    else {
                        val t = KoshelStore.today().toString()
                        val s = ua.wristhub.core.koshel.KLife.summary(ua.wristhub.core.koshel.KLife.entries(k, st.records(k), t), ua.wristhub.core.koshel.KLife.window(t), t)
                        "цей місяць ${Fmt.uah(s.thisMonth)} · середнє ${Fmt.uah(s.avg)}"
                    }
                } }
                runOnUiThread { line.text = text }
            }.start() }
        }
        oseliLine?.text = OseliStore(this).let { st -> st.load().let { o ->
            val id = st.homeOf(o)
            val ids = if (id == OseliStore.ALL) o.homes.filter { !it.hidden }.map { it.id }.toSet() else setOf(id)
            val name = if (id == OseliStore.ALL) "Усі" else o.homes.firstOrNull { it.id == id }?.name
            val w = ua.wristhub.core.oseli.OAnalysis.window(o, ids)
            when {
                o.homes.none { !it.hidden } -> "додай оселю"
                w.isEmpty() -> "$name · внеси перший місяць"
                else -> "$name · ≈ " + Fmt.uah(ua.wristhub.core.oseli.OAnalysis.summary(o, ids, w).avgExpense) + "/міс"
            }
        } }
        kolesaLine?.text = KolesaStore(this).let { st -> st.load().let { k ->
            val id = st.vehicleOf(k); val t = KolesaStore.today().toString()
            val name = if (id == KolesaStore.ALL) "Усі" else k.vehicles.firstOrNull { it.id == id }?.name
            when {
                k.vehicles.isEmpty() -> "додай транспорт"
                k.vehicles.firstOrNull { it.id == id }?.sold == true -> "$name: продано"
                else -> "$name · 30 днів ≈ " + KFmt.uah(ua.wristhub.core.kolesa.KForecast.window(k, id.takeIf { it != KolesaStore.ALL }, t, 30))
            }
        } }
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
        if (Lab.on(this, "remonty")) BuildLinkService.start(this)
        if (Lab.on(this, "kolesa")) KolesaJob.schedule(this)
        if (Lab.on(this, "oseli")) OseliJob.schedule(this)
        if (Lab.on(this, "koshel")) KoshelSync.schedule(this)
        KursyJob.schedule(this)
        HubLog.listener = { runOnUiThread { refreshStatus() } }
        // Back from «Налаштування»: the apps' order or set may have changed.
        if (appsShown != appsWanted()) build() else refreshStatus()
    }

    private var appsShown: List<String>? = null
    private fun appsWanted() = Lab.order(this).filter { Lab.on(this, it) }

    override fun onPause() {
        HubLog.listener = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (CalendarSync(this).hasPermission()) startForegroundService(Intent(this, HubService::class.java).setAction(HubService.ACTION_SYNC))
        refreshStatus()
    }
}
