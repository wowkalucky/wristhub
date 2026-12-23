package ua.wristhub

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.InMemoryResponseCache
import ua.wristhub.core.tarify.MeterCodec
import ua.wristhub.core.tarify.MeterPoint
import ua.wristhub.core.tarify.TariffCodec
import ua.wristhub.core.tarify.TariffData
import ua.wristhub.core.tarify.TariffFetch
import java.util.concurrent.TimeUnit

/** «Тарифи»: the user's metering points and the last good prices. A failed fetch never overwrites them. */
class TarifyStore(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("tarify", Context.MODE_PRIVATE)
    var meters: List<MeterPoint>
        get() = MeterCodec.decode(p.getString("meters", null))
        set(v) = p.edit().putString("meters", MeterCodec.encode(v)).apply()
    val data: TariffData? get() = TariffCodec.decode(p.getString("data", null))
    fun save(d: TariffData) = p.edit().putString("data", TariffCodec.encode(d)).apply()
    /** Older non-household months loaded for the history; past months never change, so they are kept for good. */
    var history: List<ua.wristhub.core.tarify.NonHouseholdPrice>
        get() = TariffCodec.decode(p.getString("history", null))?.months ?: emptyList()
        set(v) = p.edit().putString("history", TariffCodec.encode(TariffData(null, v.distinctBy { it.month }.sortedByDescending { it.month }, 0))).apply()
    /** Every known month: recent (daily refresh) + history. */
    val allMonths get() = ((data?.months ?: emptyList()) + history).distinctBy { it.month }.sortedByDescending { it.month }
    /** Gas months from Minfin (current, next and the history), newest first; past months never change. */
    var gas: List<ua.wristhub.core.tarify.GasMonth>
        get() = ua.wristhub.core.tarify.MinfinGas.decode(p.getString("gas", null))
        set(v) = p.edit().putString("gas", ua.wristhub.core.tarify.MinfinGas.encode(v.distinctBy { it.month }.sortedByDescending { it.month })).apply()
    var lastError: Boolean
        get() = p.getBoolean("lastError", false)
        set(v) = p.edit().putBoolean("lastError", v).apply()
}

object TarifyJob {
    private val lock = Any()

    /** Blocking; off the main thread. Pages are ~80 KB, so they are not kept in the prefs-backed relay cache. */
    fun run(ctx: Context): Boolean = synchronized(lock) {
        if (!wanted(ctx)) return false // both «Тарифи» and «Колеса» (home charging price) switched off
        val store = TarifyStore(ctx)
        val d = try {
            TariffFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() }).fetch()
        } catch (e: Exception) { null }
        if (d != null) store.save(TariffData.merge(store.data, d)) // partial fetch: keep the rest from the last good data
        store.lastError = d == null || d.household == null || d.months.isEmpty()
        HubLog.add("тарифи: " + if (d != null) "оновлено" else "не вдалося оновити")
        // Gas: the current month and, once Minfin has it, the next one. A miss keeps what we had.
        val gas = try {
            val f = ua.wristhub.core.tarify.GasFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() })
            val now = java.time.YearMonth.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV)
            listOfNotNull(f.month(now), f.month(now.plusMonths(1)))
        } catch (e: Exception) { emptyList() }
        if (gas.isNotEmpty()) store.gas = gas + store.gas
        HubLog.add("газ: " + if (gas.isNotEmpty()) "оновлено (${gas.joinToString { it.month }})" else "не вдалося оновити")
        d != null
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<TarifyWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("tarify-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork("tarify-daily") }

    /** Prices are needed by «Тарифи» and by «Колеса» (the household price for charging at home). */
    fun wanted(ctx: Context) = Lab.on(ctx, "tarify") || Lab.on(ctx, "kolesa") || Lab.on(ctx, "oseli")
}

class TarifyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (TarifyJob.run(applicationContext)) Result.success() else Result.retry()
}
