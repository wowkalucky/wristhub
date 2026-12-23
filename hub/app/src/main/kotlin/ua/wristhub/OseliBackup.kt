package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.widget.LinearLayout
import kotlinx.serialization.json.Json
import ua.wristhub.core.Backup
import ua.wristhub.core.oseli.OTransfer
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.OseliCodec

/** «Оселі» export / import by home over [BackupFlow]: the file `oseli-…json`, import replaces the chosen homes whole. */
object OseliBackup {
    private fun wrap(o: Oseli) = Backup.wrap("oseli", OseliCodec.VERSION, Json.parseToJsonElement(OseliCodec.encode(o)))

    private fun flow(a: Activity, ui: Ui, store: OseliStore, refresh: () -> Unit) = BackupFlow(a, "oseli", "oseli", OseliCodec.VERSION,
        current = { wrap(store.load()) },
        describe = { ok -> OseliCodec.decode(ok.body.toString())?.let { "${it.homes.size} осел(і), ${it.charges.size} нарахувань" } },
        replace = { ok -> OseliCodec.decode(ok.body.toString())?.let { store.save(it) }; refresh() },
        restore = { text -> (Backup.unwrap(text, "oseli", OseliCodec.VERSION) as? Backup.Result.Ok)?.let { ok -> OseliCodec.decode(ok.body.toString())?.let { store.save(it) } }; refresh() },
        exportPick = { done ->
            val o = store.load()
            choose(a, ui, "Що експортувати", "Експорт…", o, o, true) { ids ->
                val p = OTransfer.pick(o, ids)
                done(wrap(p), if (ids.size == o.homes.size) null else p.homes.joinToString("-") { it.name })
            }
        },
        importPick = { ok, commit ->
            val file = OseliCodec.decode(ok.body.toString())
            if (file != null) choose(a, ui, "Що імпортувати", "Імпортувати", file, store.load(), false) { ids ->
                commit(file.homes.filter { it.id in ids }.joinToString(", ") { it.name }) { store.update { OTransfer.merge(it, file, ids) }; refresh() }
            }
            file != null
        },
    )

    private fun choose(a: Activity, ui: Ui, title: String, action: String, from: Oseli, here: Oseli, all: Boolean, go: (Set<String>) -> Unit) {
        val hs = from.homes
        if (hs.isEmpty()) return
        if (all && hs.size == 1) return go(setOf(hs[0].id))
        val checked = BooleanArray(hs.size) { all || hs.size == 1 }
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(4), ui.dp(20), 0) }
        hs.forEachIndexed { i, h -> list.addView(android.widget.CheckBox(a).apply {
            text = h.name + (if (!all && here.homes.any { it.id == h.id }) " · замінить наявну" else "") + "\n" + OTransfer.summary(from, h.id)
            textSize = 15f; isChecked = checked[i]; setPadding(ui.dp(8), ui.dp(8), 0, ui.dp(8)); setOnCheckedChangeListener { _, on -> checked[i] = on }
        }) }
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setView(android.widget.ScrollView(a).apply { addView(list) })
            .setPositiveButton(action) { _, _ -> hs.indices.filter { checked[it] }.map { hs[it].id }.toSet().takeIf { it.isNotEmpty() }?.let(go) }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    private var current: BackupFlow? = null

    fun section(a: Activity, ui: Ui, store: OseliStore, into: LinearLayout, refresh: () -> Unit) {
        val f = flow(a, ui, store, refresh).also { current = it }
        into.addView(ui.label("Обрані оселі одним файлом — збережи на Google Диск чи надішли; «Імпорт» замінить обрані оселі цілком. Щоденна копія всього хаба — ⚙ хаба → «Резервні копії».", 12.5f, ui.muted))
        into.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.pill("Експорт…", false, 13f) { f.export() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill("Імпорт…", false, 13f) { f.import() }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        f.keptOn()?.let { d -> into.addView(ui.pill("Повернути дані до імпорту ($d)", false, 13f) { f.undo() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) }) }
    }

    fun onResult(a: Activity, ui: Ui, store: OseliStore, requestCode: Int, resultCode: Int, data: Intent?): Boolean =
        (current ?: flow(a, ui, store) {}).onResult(requestCode, resultCode, data)
}
