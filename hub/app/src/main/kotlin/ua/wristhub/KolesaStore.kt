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

    fun load(): Kolesa = KolesaCodec.decode(file.read()) ?: Kolesa()

    /** Replaces everything (import, undo); a broken file is set aside for good. */
    fun save(k: Kolesa): Boolean {
        if (broken) File(app.filesDir, "kolesa.json").delete()
        val ok = file.write(KolesaCodec.encode(k))
        if (ok) Thread { KolesaCalendar(app).sync() }.start()
        return ok
    }

    fun update(change: (Kolesa) -> Kolesa): Boolean {
        val ok = file.update { text -> KolesaCodec.encode(change(KolesaCodec.decode(text) ?: Kolesa())) }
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

/** Daily: НБУ for today, missed days and ₴-only record dates; the chosen city's rate; then the calendar (forecasts move with time). */
object KolesaJob {
    private val lock = Any()

    fun run(ctx: Context): Boolean = synchronized(lock) {
        val store = KolesaStore(ctx)
        val today = KolesaStore.today()
        val k = store.load()
        if (k.vehicles.isEmpty()) { KolesaCalendar(ctx).sync(); return true }
        val fetch = RatesFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() }, "kolesa")
        val lastNbu = k.rates.filter { it.source == RateSource.NBU }.maxOfOrNull { it.date }?.let(LocalDate::parse)
        val from = listOfNotNull(lastNbu?.plusDays(1), today.minusDays(31)).maxOrNull() ?: today
        val days = (generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.toList() +
            KRatesNeeded.nbuDates(k).take(60).map(LocalDate::parse)).distinct()
        val got = mutableListOf<DayRate>()
        var nbuOk = true
        days.forEach { d -> try { fetch.nbu(d)?.let { got += it } ?: run { if (d == today) nbuOk = false } } catch (e: Exception) { if (d == today) nbuOk = false } }
        val city = k.mainRate.takeIf { it != RateSource.NBU }
        val cityRate = city?.let { try { fetch.city(it, today) } catch (e: Exception) { null } }
        cityRate?.let { got += it }
        // update() also re-syncs the calendar: forecasts by km move with time.
        store.update { cur -> got.fold(cur) { acc, x -> acc.copy(rates = upsert(acc.rates, x)) } }
        store.setFailed(RateSource.NBU, if (nbuOk) null else today.toString())
        city?.let { store.setFailed(it, if (cityRate != null) null else today.toString()) }
        HubLog.add("Колеса: курси НБУ ${if (nbuOk) "ok" else "не вдалося"}" + (city?.let { ", ${RFmt.sourceName.getValue(it)} ${cityRate?.rate ?: "не вдалося"}" } ?: ""))
        nbuOk
    }

    fun needed(ctx: Context): Boolean {
        val t = KolesaStore.today().toString()
        val st = KolesaStore(ctx); val k = st.load()
        if (k.vehicles.isEmpty()) return false
        return (setOf(RateSource.NBU) + setOf(k.mainRate)).any { s -> k.rates.none { it.date == t && it.source == s } && st.failedOn(s) != t }
    }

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
