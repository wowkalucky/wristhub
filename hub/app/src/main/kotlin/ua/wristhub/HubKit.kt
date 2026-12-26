package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ua.wristhub.core.HubApps
import ua.wristhub.core.money.MoneyInput

/*
 * One way for every micro-app: the screen header, the settings page, the desktop shortcuts, the switched-off guard,
 * «Видалено · Повернути» and the number formats.
 */

/** A 44 dp round tap target with a ripple: «?», «⚙», ↻ and the like. */
fun Ui.iconButton(a: Activity, text: String, description: String, size: Float = 22f, onClick: () -> Unit): View =
    label(text, size, muted).apply {
        gravity = Gravity.CENTER; contentDescription = description
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(field), null, round(card, 22))
        setOnClickListener { onClick() }
    }

/** The app screen header: ← · icon · title · [extras] · ? · ⚙ — the same in every micro-app. */
fun Ui.header(a: Activity, icon: Int?, title: String, back: Boolean = true, extras: List<View> = emptyList(),
              help: (() -> Unit)? = null, settings: (() -> Unit)? = null): LinearLayout = LinearLayout(a).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    if (back) addView(label("←", 26f).apply { setPadding(0, 0, dp(14), 0); contentDescription = "Назад"; setOnClickListener { a.finish() } })
    icon?.let { addView(android.widget.ImageView(a).apply { setImageResource(it) }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) }) }
    addView(label(title, 26f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
    extras.forEach { addView(it, (it.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(2) }) }
    help?.let { addView(iconButton(a, "?", "Інструкція", 22f, it).apply { tag = "tour:help" }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(2) }) }
    settings?.let { addView(iconButton(a, "⚙", "Налаштування", 24f, it).apply { tag = "tour:settings" }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(2) }) }
}

/** A settings page header: ← «Налаштування · <app>». */
fun Ui.settingsHeader(a: Activity, app: String, onBack: () -> Unit = { a.finish() }): LinearLayout = LinearLayout(a).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    addView(label("←", 26f).apply { setPadding(0, 0, dp(14), 0); contentDescription = "Назад"; setOnClickListener { onBack() } })
    addView(label("Налаштування · $app", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
}

/** A settings card with its title — the same type in every app. */
fun Ui.settingsCard(title: String): LinearLayout = cardBox().apply { addView(label(title, 17f, bold = true).apply { setPadding(0, 0, 0, dp(6)) }) }

/** A switched-off app opens from nowhere — shortcut, widget or a screen left on the back stack. */
fun Lab.guard(a: Activity, key: String): Boolean {
    if (on(a, key)) return true
    a.startActivity(Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) // brings the hub forward, keeps its screens
    a.finish()
    return false
}

/**
 * Desktop shortcuts: one per app («<app>-pin»), plus quick actions; the WristHub icon's long-press lists the apps that are on
 * («launch-<app>»: the old static «svitlo» id may live on as a pinned, immutable shortcut). Each app's screen has its own task
 * (manifest taskAffinity), so CLEAR_TASK starts that app afresh without touching the hub's open screens.
 */
object Shortcuts {
    private data class App(val label: String, val icon: Int, val cls: Class<out Activity>, val action: String)

    private val apps = mapOf(
        "svitlo" to App("Світло", R.mipmap.ic_svitlo, SvitloActivity::class.java, SvitloActivity.ACTION),
        "tarify" to App("Тарифи", R.mipmap.ic_tarify, TarifyActivity::class.java, "ua.wristhub.TARIFY"),
        "boxes" to App("Бокси", R.mipmap.ic_boxes, BoxesActivity::class.java, BoxesActivity.ACTION),
        "remonty" to App("Будови", R.mipmap.ic_remonty, BuildsActivity::class.java, "ua.wristhub.REMONTY"),
        "kolesa" to App("Колеса", R.mipmap.ic_kolesa, KolesaActivity::class.java, "ua.wristhub.KOLESA"),
        "kursy" to App("Курси", R.mipmap.ic_kursy, KursyActivity::class.java, "ua.wristhub.KURSY"),
        "oseli" to App("Оселі", R.mipmap.ic_oseli, OseliActivity::class.java, OseliActivity.ACTION),
        "koshel" to App("Кошелі", R.mipmap.ic_koshel, KoshelActivity::class.java, KoshelActivity.ACTION),
    )

    private fun manager(ctx: Context) = ctx.getSystemService(ShortcutManager::class.java)

    fun canPin(ctx: Context) = manager(ctx)?.isRequestPinShortcutSupported == true

    /** The app itself; [id] keeps the ids pinned before («svitlo-pin», «boxes-pin»). */
    fun app(ctx: Context, key: String, id: String = "$key-pin"): ShortcutInfo {
        val a = apps.getValue(key)
        return ShortcutInfo.Builder(ctx, id).setShortLabel(a.label).setLongLabel(a.label).setIcon(Icon.createWithResource(ctx, a.icon))
            .setIntent(Intent(ctx, a.cls).setAction(a.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            .build()
    }

    /** A quick action shortcut of an app: [extras] go to its screen. */
    fun action(ctx: Context, key: String, id: String, short: String, long: String, extras: Map<String, String> = emptyMap()): ShortcutInfo {
        val a = apps.getValue(key)
        val i = Intent(ctx, a.cls).setAction(a.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        extras.forEach { (k, v) -> i.putExtra(k, v) }
        return ShortcutInfo.Builder(ctx, id).setShortLabel(short).setLongLabel(long).setIcon(Icon.createWithResource(ctx, a.icon)).setIntent(i).build()
    }

    /** Pinned shortcuts that open nothing any more (a vehicle deleted or sold) — greyed out with a word why; [enable] undoes. */
    fun disable(ctx: Context, ids: List<String>, why: String) = try { manager(ctx)?.disableShortcuts(ids, why) } catch (e: Exception) {}
    fun enable(ctx: Context, ids: List<String>) = try { manager(ctx)?.enableShortcuts(ids) } catch (e: Exception) {}

    fun pin(ctx: Context, info: ShortcutInfo) { manager(ctx)?.takeIf { it.isRequestPinShortcutSupported }?.requestPinShortcut(info, null) }

    /** The long-press list of the WristHub icon: the apps that are on, in the main screen's order. */
    fun refreshLauncher(ctx: Context) {
        val sm = manager(ctx) ?: return
        val keys = HubApps.launcher(Lab.order(ctx), { Lab.on(ctx, it) }, sm.maxShortcutCountPerActivity.coerceIn(1, 4))
        try { sm.setDynamicShortcuts(keys.map { app(ctx, it, "launch-$it") }) } catch (e: Exception) { HubLog.add("ярлики: ${e.message}") }
        // Pinned shortcuts of a switched-off app stay on the desktop but open nothing (the app's screen sends back to WristHub).
    }

    /** «Ярлик на робочий стіл» card for an app's settings: the app, then its quick actions (label to shortcut). */
    fun card(a: Activity, ui: Ui, into: LinearLayout, key: String, quick: List<Pair<String, ShortcutInfo>> = emptyList()) {
        if (!canPin(a)) return
        into.addView(ui.settingsCard("Ярлик на робочий стіл").apply {
            addView(ui.label("Іконка на робочому столі відкриває одразу потрібне.", 12.5f, ui.muted))
            (listOf(apps.getValue(key).label to app(a, key)) + quick).forEach { (label, info) ->
                addView(ui.pill(label, false, 14f) { pin(a, info) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
            }
        })
    }
}

/** «Видалено · Повернути»: deletes go at once, and for a few seconds can be taken back. */
object Undo {
    private const val TAG = "undo-bar"
    private const val SHOW_MS = 6_000L

    /**
     * The usual undo: [before] is the data from just before the delete; it comes back only if nothing changed since
     * (a record added meanwhile is never lost — the bar then says it cannot go back).
     */
    fun <T> offerSnapshot(a: Activity, ui: Ui, text: String, before: T, load: () -> T, save: (T) -> Unit, refresh: () -> Unit) {
        val after = load()
        offer(a, ui, text) {
            if (load() == after) { save(before); refresh() }
            else android.widget.Toast.makeText(a, "Не повернуто: дані вже змінились після видалення", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun offer(a: Activity, ui: Ui, text: String, restore: () -> Unit) {
        val content = a.findViewById<FrameLayout>(android.R.id.content) ?: return
        content.findViewWithTag<View>(TAG)?.let { content.removeView(it) }
        val bar = LinearLayout(a).apply {
            tag = TAG; orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ui.round(android.graphics.Color.parseColor("#2E333B"), 14); elevation = ui.dp(8).toFloat()
            setPadding(ui.dp(16), ui.dp(6), ui.dp(6), ui.dp(6))
            addView(ui.label(text, 14f), LinearLayout.LayoutParams(0, -2, 1f))
        }
        var done = false
        bar.addView(ui.pill("Повернути", false, 14f) { if (!done) { done = true; content.removeView(bar); restore() } }.apply { setTextColor(ui.accent) })
        val nav = a.window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
        content.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(ui.dp(12), 0, ui.dp(12), nav + ui.dp(16)) })
        bar.postDelayed({ if (!done) { done = true; content.removeView(bar) } }, SHOW_MS)
    }
}

/** Number formats shared by the apps: whole ₴ / $ with spaced thousands, km, the decimal comma, dates. */
object Fmt {
    fun uah(kop: Long) = MoneyInput.uah(kop) + " ₴"
    fun usd(cents: Long) = "$ " + MoneyInput.uah(cents)
    fun km(km: Long) = MoneyInput.uah(km * 100) + " км"
    /** «5,20» — a decimal comma, as Ukrainian writes it. */
    fun dec(x: Double, digits: Int) = "%.${digits}f".format(java.util.Locale.ROOT, x).replace('.', ',')
    /** "2027-03-01" → «01.03». */
    fun dm(d: String?) = d?.let { "${it.substring(8, 10)}.${it.substring(5, 7)}" } ?: "без дати"
    /** "2027-03-01" → «01.03.2027». */
    fun dmy(d: String?) = d?.let { "${it.substring(8, 10)}.${it.substring(5, 7)}.${it.substring(0, 4)}" } ?: "без дати"
}

/** A chart legend item: a bar-colour swatch, or a line sample when [line]. */
data class LegendItem(val color: Int, val text: String, val line: Boolean = false)

/** Chart legend in columns: a colour sample and its meaning, never colours spelled out in words; [notes] under it. */
fun Ui.legend(a: Activity, items: List<LegendItem>, columns: Int = 2, notes: List<String> = emptyList()): LinearLayout = LinearLayout(a).apply {
    orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, 0)
    items.chunked(columns).forEach { row ->
        addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false
            row.forEach { it ->
                addView(LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(2), dp(8), dp(2))
                    addView(View(a).apply { background = round(it.color, if (it.line) 1 else 3) },
                        if (it.line) LinearLayout.LayoutParams(dp(14), dp(3)) else LinearLayout.LayoutParams(dp(11), dp(11)))
                    addView(label(it.text, 12f, muted).apply { setPadding(dp(6), 0, 0, 0) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(columns - row.size) { addView(View(a), LinearLayout.LayoutParams(0, 0, 1f)) }
        })
    }
    notes.forEach { addView(label(it, 11.5f, muted).apply { setPadding(0, dp(4), 0, 0) }) }
}

/**
 * The «Подвійний облік у USD» switch of an app's ⚙: on, dollars stand beside hryvnias and the rates come from «Курси» —
 * switched off «Курси» are offered to turn on. [set] stores the choice.
 */
fun Ui.dualUsdCard(a: Activity, on: Boolean, set: (Boolean) -> Unit, refresh: () -> Unit): LinearLayout = settingsCard("Подвійний облік у USD").apply {
    addView(LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(label("Долари поруч з гривнями", 15f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(switch(on) { v ->
            set(v)
            if (v && !Lab.on(a, "kursy")) android.app.AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Увімкнути «Курси»?")
                .setMessage("Подвійний облік бере курси з «Курсів»: там видно НБУ й міста, їхню історію.")
                .setPositiveButton("Увімкнути") { _, _ -> Lab.set(a, "kursy", true); KursyJob.schedule(a); Shortcuts.refreshLauncher(a); refresh() }
                .setNegativeButton("Пізніше", null).showStyled()
            KursyJob.schedule(a)
            refresh()
        })
    })
    addView(label(if (on) "Під кожною сумою — долари, графіки в ₴ чи $, домовленості й купівля в $. Курс — з «Курсів»."
        else "Лише гривні. Увімкни — і з'являться долари поруч, перемикач ₴/$ і курс. Внесені раніше долари не зникають — лише не показуються.", 12.5f, muted).apply { setPadding(0, dp(6), 0, 0) })
}
