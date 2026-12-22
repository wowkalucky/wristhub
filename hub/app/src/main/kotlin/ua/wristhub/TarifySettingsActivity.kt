package ua.wristhub

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout

/** «Тарифи» settings behind ⚙: points of metering are edited on the main screen (tap a card); here — the desktop shortcut and the sources. */
class TarifySettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "tarify")) return
        val ui = Ui(this); window.statusBarColor = ui.bg
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Тарифи"))
        root.addView(ui.settingsCard("Точки обліку").apply {
            addView(ui.label("Додай точку кнопкою «+ Додати точку обліку» на головному екрані «Тарифів»; дотик до картки — змінити чи видалити її.", 13f, ui.muted))
        })
        Shortcuts.card(this, ui, root, "tarify")
        root.addView(ui.settingsCard("Джерела").apply {
            addView(ui.label("Електрика — pret.com.ua (ТОВ «Прикарпатенерготрейд»), газ — index.minfin.com.ua. Оновлюються раз на добу.", 13f, ui.muted))
        })
        setContentView(ui.page(root))
    }
}
