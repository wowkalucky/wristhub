package ua.wristhub

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.kursy.Kursy
import ua.wristhub.core.money.RateSource

/** «Курси» settings: which cities show, the desktop shortcut, the sources. */
class KursySettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KursyStore
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "kursy")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KursyStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Курси"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
    }

    private fun show() {
        body.removeAllViews()
        body.addView(ui.settingsCard("Що показувати").apply {
            Kursy.ALL.filter { it !in KursyStore.OFFICIAL }.forEach { s ->
                addView(LinearLayout(this@KursySettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(2))
                    addView(ui.label(KursyActivity.name(s), 15f), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ui.switch(s in store.shown) { on -> store.shown = Kursy.ALL.filter { x -> if (x == s) on else x in store.shown } })
                })
            }
            addView(ui.label("НБУ показується завжди. Курси міст завантажуються щодня, навіть приховані — для «Будов» і «Коліс».", 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
        })
        if (store.broken) body.addView(ui.settingsCard("Файл курсів пошкоджено").apply {
            addView(ui.label("Застосунки поки рахують за своїми старими курсами. Скинь файл — курси з «Будов» і «Коліс» переїдуть знову, решту докачає щоденне оновлення.", 13f, ui.muted))
            addView(ui.pill("Скинути файл курсів", false, 14f) { store.reset(); show() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        })
        Shortcuts.card(this, ui, body, "kursy")
        body.addView(ui.settingsCard("Джерела").apply {
            addView(ui.label("НБУ — bank.gov.ua (офіційний курс на дату). Міста — minfin.com.ua, середній готівковий курс продажу (якщо його немає — середній у банках). Коломия — вручну.", 13f, ui.muted))
        })
    }
}
