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

    val broken: Boolean get() { file.read(); return file.broken }

    private val kursy = KursyStore(app)

    /** Rates come from «Курси»; the file's own (from before 0.11.0) move there the first time they are read. */
    fun load(): Kolesa {
        val k = KolesaCodec.decode(file.read()) ?: Kolesa()
        var shared = kursy.read()
        val fresh = ua.wristhub.core.kursy.Kursy.fresh(k.rates, shared)
        if (fresh.isNotEmpty()) { kursy.add(fresh); shared = kursy.read() }
        return k.copy(rates = shared)
    }

    /** Rates written with the data go to «Курси»; the file keeps only the rates it already had. */
    private fun encode(k: Kolesa, fileRates: List<DayRate>): String {
        kursy.add(ua.wristhub.core.kursy.Kursy.fresh(k.rates, kursy.read()))
        return KolesaCodec.encode(k.copy(rates = fileRates))
    }

    /** Replaces everything (import, undo); a broken file is set aside for good. */
    fun save(k: Kolesa): Boolean {
        val fileRates = KolesaCodec.decode(file.read())?.rates ?: emptyList()
        if (broken) File(app.filesDir, "kolesa.json").delete()
        val ok = file.write(encode(k, fileRates))
        if (ok) Thread { KolesaCalendar(app).sync() }.start()
        return ok
    }

    fun update(change: (Kolesa) -> Kolesa): Boolean {
        val ok = file.update { text ->
            val raw = KolesaCodec.decode(text) ?: Kolesa()
            encode(change(raw.copy(rates = ua.wristhub.core.kursy.Kursy.absorb(kursy.read(), raw.rates))), raw.rates)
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
