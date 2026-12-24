package ua.wristhub

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import ua.wristhub.core.Backup
import ua.wristhub.core.HubApps
import ua.wristhub.core.backup.FullBackup
import ua.wristhub.core.backup.Part
import ua.wristhub.core.backup.PrefsPart
import ua.wristhub.core.backup.RestorePlan
import ua.wristhub.core.backup.Snapshot
import ua.wristhub.core.kolesa.KolesaCodec
import ua.wristhub.core.oseli.OseliCodec
import ua.wristhub.core.koshel.KoshelCodec
import ua.wristhub.core.kursy.KursyCodec
import ua.wristhub.core.builds.BuildsCodec
import ua.wristhub.core.tarify.MeterCodec
import java.io.File
import java.time.OffsetDateTime

/**
 * The whole hub as a [Snapshot] for the Drive backup, and back. Settings go by [PrefsPart]'s allow-lists only (never the
 * «Бокси» cabinet login); a store that cannot be read goes in as its raw text. A restore keeps the state before it in
 * `restore-before.json` and puts everything back if any part fails.
 */
object HubState {
    /** Held by the backup run and by restore/undo: a copy never catches a restore half-written. */
    val lock = Any()

    sealed class Outcome {
        object Done : Outcome()
        /** [part] failed; everything it may have touched is back as it was. */
        data class RolledBack(val part: String) : Outcome()
        /** [part] failed and putting things back failed too ([failed]); the kept state can be tried again by undo. */
        data class Partial(val part: String, val failed: List<String>) : Outcome()
    }

    private val FILES = mapOf("remonty" to "remonty.json", "kolesa" to "kolesa.json", "kursy" to "kursy.json", "oseli" to "oseli.json", "koshel" to "koshel.json")

    val MAX = mapOf("hub" to 1, "svitlo" to 1, "tarify" to 1, "boxes" to 1, "remonty" to BuildsCodec.VERSION, "kolesa" to KolesaCodec.VERSION, "kursy" to 1, "oseli" to OseliCodec.VERSION, "koshel" to KoshelCodec.VERSION)
    private const val BEFORE = "restore-before.json"
    private const val KEEP_MS = 14 * 86_400_000L

    private fun prefs(ctx: Context, name: String) = ctx.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun read(ctx: Context, name: String) = PrefsPart.encode(name, prefs(ctx, name).all)

    /** Replaces the allow-listed keys of [name] with [values] (keys missing there are removed); synchronous. */
    private fun write(ctx: Context, name: String, values: Map<String, Any?>) {
        val e = prefs(ctx, name).edit()
        PrefsPart.ALLOW[name].orEmpty().forEach { e.remove(it) }
        values.filterKeys { it in PrefsPart.ALLOW[name].orEmpty() }.forEach { (k, v) ->
            when (v) { is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v) }
        }
        e.commit()
    }

    private fun raw(ctx: Context, file: String) = FullBackup.rawPart(File(ctx.filesDir, file).takeIf { it.exists() }?.readText() ?: "")
    private fun json(s: String): JsonElement = Json.parseToJsonElement(s)
    private fun obj(vararg kv: Pair<String, JsonElement>) = JsonObject(kv.toMap())

    fun collect(ctx: Context): Snapshot {
        val parts = linkedMapOf<String, Part>()
        parts["hub"] = Part(1, obj("lab" to read(ctx, "lab"), "calendar" to read(ctx, "calendar")))
        parts["svitlo"] = Part(1, read(ctx, "svitlo"))
        parts["tarify"] = Part(1, read(ctx, "tarify"))
        val boxes = BoxesStore(ctx)
        parts["boxes"] = Part(1, Backup.boxesBody(boxes.ledger, boxes.cabinet))
        val remonty = BuildsStore(ctx)
        parts["remonty"] = if (remonty.broken) raw(ctx, "remonty.json")
            else Part(BuildsCodec.VERSION, obj("data" to json(BuildsCodec.encode(remonty.load())), "prefs" to read(ctx, "remonty")))
        val kolesa = KolesaStore(ctx)
        parts["kolesa"] = if (kolesa.broken) raw(ctx, "kolesa.json")
            else Part(KolesaCodec.VERSION, obj("data" to json(KolesaCodec.encode(kolesa.load())), "prefs" to read(ctx, "kolesa")))
        val kursy = KursyStore(ctx).readOrNull()
        parts["kursy"] = if (kursy == null) raw(ctx, "kursy.json")
            else Part(1, obj("rates" to json(KursyCodec.encode(kursy)), "prefs" to read(ctx, "kursy")))
        val oseli = OseliStore(ctx)
        parts["oseli"] = if (oseli.broken) raw(ctx, "oseli.json")
            else Part(OseliCodec.VERSION, obj("data" to json(OseliCodec.encode(oseli.load())), "prefs" to read(ctx, "oseli")))
        val koshel = KoshelStore(ctx)
        parts["koshel"] = if (koshel.broken) raw(ctx, "koshel.json")
            else Part(KoshelCodec.VERSION, obj("data" to json(KoshelCodec.encode(koshel.load())), "prefs" to read(ctx, "koshel")))
        return Snapshot(OffsetDateTime.now().withNano(0).toString(), BuildConfig.VERSION_NAME, parts)
    }

    private fun data(p: Part, key: String): JsonElement = p.body.jsonObject[key] ?: error("no $key")

    /** «2 об'єкти, 143 витрати» — what the part holds; null when it is not usable. */
    fun describe(key: String, p: Part): String? = try {
        when (key) {
            "hub" -> "увімкнені застосунки, порядок, календар"
            "svitlo" -> PrefsPart.decode(p.body)!!.let { m ->
                when { m["mode"] == "account" -> "особовий рахунок"; m["queue"] != null -> "черга ${m["queue"]}"; else -> "не налаштовано" } }
            "tarify" -> "${MeterCodec.decode(PrefsPart.decode(p.body)!!["meters"] as? String).size} точок обліку"
            "boxes" -> Backup.boxesFrom(p.body)!!.first.let { l -> "${l.boxes.count { !it.technical }} боксів, ${l.months.size} місяців, ${l.payments.size} оплат" }
            "remonty" -> BuildsCodec.decode(data(p, "data").toString())!!.let { r -> "${r.objects.size} об'єкт(и), ${r.expenses.size} витрат, ${r.deals.size} домовленостей" }
            "kolesa" -> KolesaCodec.decode(data(p, "data").toString())!!.let { "${it.vehicles.size} транспорт(и), ${it.records.size} записів" }
            "oseli" -> OseliCodec.decode(data(p, "data").toString())!!.let { "${it.homes.size} осел(і), ${it.charges.size} нарахувань" }
            "koshel" -> KoshelCodec.decode(data(p, "data").toString())!!.let { "${it.ops.size} операцій банку, ${it.plans.size} планів" }
            "kursy" -> "${KursyCodec.decode(data(p, "rates").toString())!!.size} курсів"
            else -> null
        }
    } catch (e: Exception) { null }

    /** Writes one part back; throws when it cannot. A broken part (only from our own snapshot) goes back as its raw file. */
    private fun applyPart(ctx: Context, key: String, p: Part) {
        if (p.broken) {
            val name = FILES[key] ?: return
            val text = (p.body as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return
            val f = File(ctx.filesDir, name)
            if (text.isEmpty()) f.delete() else f.writeText(text)
            return
        }
        when (key) {
            "hub" -> {
                write(ctx, "lab", PrefsPart.decode(data(p, "lab"))!!)
                write(ctx, "calendar", PrefsPart.decode(data(p, "calendar"))!!)
            }
            "svitlo" -> {
                val before = PrefsSettingsStore(ctx).get()
                write(ctx, "svitlo", PrefsPart.decode(p.body)!!)
                if (PrefsSettingsStore(ctx).get() != before) { SvitloStore(ctx).clear(); CalendarPrefs(ctx).pendingReset = true; Thread { SvitloJob.run(ctx) }.start() }
            }
            "tarify" -> write(ctx, "tarify", PrefsPart.decode(p.body)!!)
            "boxes" -> { val (l, cab) = Backup.boxesFrom(p.body)!!; val s = BoxesStore(ctx); s.ledger = l; s.cabinet = cab; BoxesWidget.updateAll(ctx) }
            "remonty" -> {
                val r = BuildsCodec.decode(data(p, "data").toString())!!
                val store = BuildsStore(ctx)
                if (store.broken) File(ctx.filesDir, "remonty.json").delete()
                check(store.save(r)) { "remonty" }
                write(ctx, "remonty", PrefsPart.decode(data(p, "prefs"))!!)
            }
            "kolesa" -> {
                check(KolesaStore(ctx).save(KolesaCodec.decode(data(p, "data").toString())!!)) { "kolesa" }
                write(ctx, "kolesa", PrefsPart.decode(data(p, "prefs"))!!)
            }
            "oseli" -> {
                check(OseliStore(ctx).save(OseliCodec.decode(data(p, "data").toString())!!)) { "oseli" }
                write(ctx, "oseli", PrefsPart.decode(data(p, "prefs"))!!)
            }
            "koshel" -> {
                check(KoshelStore(ctx).save(KoshelCodec.decode(data(p, "data").toString())!!)) { "koshel" }
                write(ctx, "koshel", PrefsPart.decode(data(p, "prefs"))!!)
            }
            "kursy" -> {
                check(KursyStore(ctx).replace(KursyCodec.decode(data(p, "rates").toString())!!)) { "kursy" }
                write(ctx, "kursy", PrefsPart.decode(data(p, "prefs"))!!)
            }
        }
    }

    private fun hubOn(s: Snapshot): Map<String, Boolean>? = try {
        val lab = PrefsPart.decode(data(s.parts.getValue("hub"), "lab"))!!
        HubApps.ALL.associateWith { HubApps.on(it, lab[it] as? Boolean) }
    } catch (e: Exception) { null }

    /**
     * Parts in order, then the switches; background work follows every switch that changed. Returns the parts that
     * failed: a restore stops at the first ([keepGoing] false), a roll-back goes on past failures.
     */
    private fun applyAll(ctx: Context, s: Snapshot, selected: Set<String>, keepGoing: Boolean): List<String> {
        val before = HubApps.ALL.associateWith { Lab.on(ctx, it) }
        val failed = mutableListOf<String>()
        for (key in RestorePlan.order(selected)) {
            val p = s.parts[key] ?: continue
            try { applyPart(ctx, key, p) } catch (e: Exception) {
                HubLog.add("резервна копія: «$key» не застосовано (${e.message ?: e.javaClass.simpleName})")
                failed += key; if (!keepGoing) break
            }
        }
        if (failed.isEmpty()) RestorePlan.enable(selected, hubOn(s)).forEach { (k, on) -> Lab.set(ctx, k, on) }
        // Side effects must not turn a written restore into a failure.
        try {
            HubApps.ALL.filter { Lab.on(ctx, it) != before[it] }.forEach { HubApply.applied(ctx, it) }
            KursyJob.schedule(ctx); Shortcuts.refreshLauncher(ctx)
            CalendarPrefs(ctx).pendingRebuild = true
            SvitloWidget.updateAll(ctx)
        } catch (e: Exception) { HubLog.add("резервна копія: фонові задачі — ${e.message ?: e.javaClass.simpleName}") }
        return failed
    }

    /** Applies [selected] parts of [s]; on a failure puts back what it may have touched (the chosen parts and the hub). */
    fun restore(ctx: Context, s: Snapshot, selected: Set<String>): Outcome = synchronized(lock) {
        val before = collect(ctx)
        File(ctx.filesDir, BEFORE).writeText(FullBackup.encode(before))
        val failed = applyAll(ctx, s, selected, keepGoing = false).firstOrNull() ?: return Outcome.Done
        val back = applyAll(ctx, before, RestorePlan.rollback(selected), keepGoing = true)
        if (back.isEmpty()) Outcome.RolledBack(failed) else Outcome.Partial(failed, back)
    }

    /** «DD.MM» while the state from before the last restore is kept (14 days), else null. */
    fun undoKeptOn(ctx: Context): String? {
        val f = File(ctx.filesDir, BEFORE).takeIf { it.exists() } ?: return null
        if (System.currentTimeMillis() - f.lastModified() > KEEP_MS) { f.delete(); return null }
        return java.text.SimpleDateFormat("dd.MM", java.util.Locale.ROOT).format(java.util.Date(f.lastModified()))
    }

    /** Puts back the state from before the last restore; false (and the kept state stays) when any part failed. */
    fun undo(ctx: Context): Boolean = synchronized(lock) {
        val f = File(ctx.filesDir, BEFORE)
        val s = FullBackup.decode(f.takeIf { it.exists() }?.readText() ?: return false) ?: return false
        val failed = applyAll(ctx, s, s.parts.keys, keepGoing = true)
        if (failed.isEmpty()) f.delete()
        failed.isEmpty()
    }

    fun localEmpty(ctx: Context): Boolean {
        val r = BuildsCodec.decode(File(ctx.filesDir, "remonty.json").takeIf { it.exists() }?.readText())
        val k = KolesaCodec.decode(File(ctx.filesDir, "kolesa.json").takeIf { it.exists() }?.readText())
        val o = OseliCodec.decode(File(ctx.filesDir, "oseli.json").takeIf { it.exists() }?.readText())
        val ks = KoshelCodec.decode(File(ctx.filesDir, "koshel.json").takeIf { it.exists() }?.readText())
        return RestorePlan.localEmpty(r?.objects?.size ?: 0, k?.vehicles?.size ?: 0, BoxesStore(ctx).ledger.months.size, TarifyStore(ctx).meters.size, o?.homes?.size ?: 0, ks?.ops?.size ?: 0)
    }
}
