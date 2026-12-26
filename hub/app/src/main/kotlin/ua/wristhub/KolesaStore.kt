package ua.wristhub

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.InMemoryResponseCache
import ua.wristhub.core.kolesa.KRatesNeeded
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.KolesaCodec
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.money.RatesFetch
import ua.wristhub.core.money.upsert
import ua.wristhub.core.svitlo.OutageCalendar

/**
 * «Колеса» data: one JSON file, written atomically under a process-wide lock; a file that no longer decodes is kept
 * aside ([broken]). Every saved change re-syncs the «Колеса» calendar in the background.
 */
class KolesaStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = ua.wristhub.core.SafeJsonFile(File(app.filesDir, "kolesa.json")) { KolesaCodec.decode(it) != null }
    private val p = app.getSharedPreferences("kolesa", Context.MODE_PRIVATE)

    val broken: Boolean get() { file.decoded { KolesaCodec.decode(it) }; return file.broken }

    private val kursy = KursyStore(app)

    /** Rates from «Курси»; the file's own (from before 0.11.0) fill only days «Курси» lack and move there; a broken «Курси» — the file's own. */
    fun load(): Kolesa {
        var k = file.decoded { KolesaCodec.decode(it) } ?: Kolesa()
        // «Подвійний облік у USD» decided once: on where dollars were already entered, off for new data.
        if (k.usd == null) { val on = ua.wristhub.core.kolesa.KDual.has(k); k = k.copy(usd = on); if (file.read() != null) update { it.copy(usd = it.usd ?: on) } }
        val shared = kursy.readOrNull() ?: return k
        val missing = ua.wristhub.core.kursy.Kursy.missing(k.rates, shared)
        if (missing.isNotEmpty()) kursy.add(missing)
        return k.copy(rates = ua.wristhub.core.kursy.Kursy.model(shared, k.rates))
    }

    private fun encode(before: List<DayRate>, after: Kolesa, fileRates: List<DayRate>): String {
        val ch = ua.wristhub.core.kursy.Kursy.changed(before, after.rates)
        val ok = kursy.add(ch)
        return KolesaCodec.encode(after.copy(rates = if (ok) fileRates else ua.wristhub.core.kursy.Kursy.absorb(fileRates, ch)))
    }

    /** Replaces everything (import, undo); a broken file is set aside for good. */
    fun save(k: Kolesa): Boolean {
        val fileRates = file.decoded { KolesaCodec.decode(it) }?.rates ?: emptyList()
        if (broken) File(app.filesDir, "kolesa.json").delete()
        val shared = kursy.readOrNull()
        val ok = file.write(if (shared == null) KolesaCodec.encode(k) else encode(ua.wristhub.core.kursy.Kursy.model(shared, fileRates), k, fileRates))
        if (ok) Thread { KolesaCalendar(app).sync() }.start()
        return ok
    }

    fun update(change: (Kolesa) -> Kolesa): Boolean {
        val ok = file.update { text ->
            val raw = KolesaCodec.decode(text) ?: Kolesa()
            val shared = kursy.readOrNull()
            if (shared == null) KolesaCodec.encode(change(raw))
            else { val before = ua.wristhub.core.kursy.Kursy.model(shared, raw.rates); encode(before, change(raw.copy(rates = before)), raw.rates) }
        }
        if (ok) Thread { KolesaCalendar(app).sync() }.start()
        return ok
    }

    /** The tab: a vehicle's id or [ALL]; remembered; the first owned vehicle when none (or gone). */
    fun vehicleOf(k: Kolesa): String {
        val shown = k.vehicles.filter { !it.hidden }
        val saved = p.getString("vehicle", null)
        return when {
            saved == ALL && shown.size > 1 -> ALL
            shown.any { it.id == saved } -> saved!!
            else -> shown.firstOrNull { !it.sold }?.id ?: shown.firstOrNull()?.id ?: ALL
        }
    }
    fun setVehicle(id: String) = p.edit().putString("vehicle", id).apply()

    fun failedOn(s: RateSource): String? = p.getString("failed.${s.name}", null)
    fun setFailed(s: RateSource, day: String?) = p.edit().putString("failed.${s.name}", day).apply()

    companion object {
        const val ALL = "all"
        fun today(): LocalDate = LocalDate.now(OutageCalendar.KYIV)
    }
}

/** Daily: the «Колеса» calendar (forecasts by km move with time). Rates are «Курси»' job now. */
object KolesaJob {
    fun run(ctx: Context): Boolean { KolesaCalendar(ctx).sync(); return true }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<KolesaWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("kolesa-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork("kolesa-daily")
}

class KolesaWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (KolesaJob.run(applicationContext)) Result.success() else Result.retry()
}
