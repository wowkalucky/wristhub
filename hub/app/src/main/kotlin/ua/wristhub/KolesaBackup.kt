package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.widget.LinearLayout
import kotlinx.serialization.json.Json
import ua.wristhub.core.Backup
import ua.wristhub.core.kolesa.KTransfer
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.KolesaCodec

/** «Колеса» export / import by vehicle over [BackupFlow]: the file `kolesa-…json`, import replaces the chosen vehicles whole. */
object KolesaBackup {
    private fun wrap(k: Kolesa) = Backup.wrap("kolesa", KolesaCodec.VERSION, Json.parseToJsonElement(KolesaCodec.encode(k)))

    private fun flow(a: Activity, ui: Ui, store: KolesaStore, refresh: () -> Unit) = BackupFlow(a, "kolesa", "kolesa", KolesaCodec.VERSION,
        current = { wrap(store.load()) },
        describe = { ok -> KolesaCodec.decode(ok.body.toString())?.let { "${it.vehicles.size} транспорт(и), ${it.records.size} записів" } },
        replace = { ok -> KolesaCodec.decode(ok.body.toString())?.let { store.save(it) }; refresh() },
        restore = { text -> (Backup.unwrap(text, "kolesa", KolesaCodec.VERSION) as? Backup.Result.Ok)?.let { ok -> KolesaCodec.decode(ok.body.toString())?.let { store.save(it) } }; refresh() },
        exportPick = { done ->
            val k = store.load()
            choose(a, ui, "Що експортувати", "Експорт…", k, k, true) { ids ->
                val p = KTransfer.pick(k, ids)
                done(wrap(p), if (ids.size == k.vehicles.size) null else p.vehicles.joinToString("-") { it.name })
            }
        },
        importPick = { ok, commit ->
            val file = KolesaCodec.decode(ok.body.toString())
            if (file != null) choose(a, ui, "Що імпортувати", "Імпортувати", file, store.load(), false) { ids ->
                commit(file.vehicles.filter { it.id in ids }.joinToString(", ") { it.name }) { store.update { KTransfer.merge(it, file, ids) }; refresh() }
            }
            file != null
        },
    )

    private fun choose(a: Activity, ui: Ui, title: String, action: String, from: Kolesa, here: Kolesa, all: Boolean, go: (Set<String>) -> Unit) {
        val vs = from.vehicles
        if (all && vs.size == 1) return go(setOf(vs[0].id))
        val checked = BooleanArray(vs.size) { all || vs.size == 1 }
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(4), ui.dp(20), 0) }
        vs.forEachIndexed { i, v -> list.addView(android.widget.CheckBox(a).apply {
            text = v.name + (if (!all && here.vehicles.any { it.id == v.id }) " · замінить наявний" else "") + "\n" + KTransfer.summary(from, v.id).ifEmpty { "порожній" }
            textSize = 15f; isChecked = checked[i]; setPadding(ui.dp(8), ui.dp(8), 0, ui.dp(8)); setOnCheckedChangeListener { _, on -> checked[i] = on }
        }) }
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setView(android.widget.ScrollView(a).apply { addView(list) })
            .setPositiveButton(action) { _, _ -> vs.indices.filter { checked[it] }.map { vs[it].id }.toSet().takeIf { it.isNotEmpty() }?.let(go) }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    private var current: BackupFlow? = null

    fun section(a: Activity, ui: Ui, store: KolesaStore, into: LinearLayout, refresh: () -> Unit) {
        val f = flow(a, ui, store, refresh).also { current = it }
        into.addView(ui.label("Обраний транспорт одним файлом — збережи на Google Диск чи надішли; «Імпорт» замінить обраний транспорт цілком.", 12.5f, ui.muted))
        into.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, 0)
            addView(ui.pill("Експорт…", false, 13f) { f.export() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
            addView(ui.pill("Імпорт…", false, 13f) { f.import() }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        f.keptOn()?.let { d -> into.addView(ui.pill("Повернути дані до імпорту ($d)", false, 13f) { f.undo() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) }) }
    }

    /** true when the result was the backup's. */
    fun onResult(a: Activity, ui: Ui, store: KolesaStore, requestCode: Int, resultCode: Int, data: Intent?): Boolean =
        (current ?: flow(a, ui, store) {}).onResult(requestCode, resultCode, data)
}
