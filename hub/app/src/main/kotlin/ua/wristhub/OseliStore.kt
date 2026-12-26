package ua.wristhub

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.ODual
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.OseliCodec
import ua.wristhub.core.svitlo.OutageCalendar
import ua.wristhub.core.tarify.PriceAt

/**
 * «Оселі» data: one JSON file, written atomically under a process-wide lock; a file that no longer decodes is kept
 * aside ([broken]). Every saved change re-syncs the «Оселі» calendar in the background.
 */
class OseliStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = ua.wristhub.core.SafeJsonFile(File(app.filesDir, "oseli.json")) { OseliCodec.decode(it) != null }
    private val p = app.getSharedPreferences("oseli", Context.MODE_PRIVATE)

    val broken: Boolean get() { file.decoded { OseliCodec.decode(it) }; return file.broken }

    fun load(): Oseli {
        val o = file.decoded { OseliCodec.decode(it) } ?: Oseli()
        // «Подвійний облік у USD» decided once: on where dollars were already entered, off for new data.
        if (o.usd == null && file.read() != null) { val on = ODual.has(o); update { it.copy(usd = it.usd ?: on) }; return o.copy(usd = on) }
        return o
    }

    /** Replaces everything (import, undo, restore); a broken file is set aside for good. */
    fun save(o: Oseli): Boolean {
        if (broken) File(app.filesDir, "oseli.json").delete()
        val ok = file.write(OseliCodec.encode(o))
        if (ok) Thread { OseliCalendar(app).sync() }.start()
        return ok
    }

    fun update(change: (Oseli) -> Oseli): Boolean {
        val ok = file.update { text -> OseliCodec.encode(change(OseliCodec.decode(text) ?: Oseli())) }
        if (ok) Thread { OseliCalendar(app).sync() }.start()
        return ok
    }

    /** The tab: a home's id or [ALL]; remembered; the first visible home when none (or gone). */
    fun homeOf(o: Oseli): String {
        val shown = o.homes.filter { !it.hidden }
        val saved = p.getString("home", null)
        return when {
            saved == ALL && shown.size > 1 -> ALL
            shown.any { it.id == saved } -> saved!!
            else -> shown.firstOrNull()?.id ?: ALL
        }
    }
    fun setHome(id: String) = p.edit().putString("home", id).apply()

    /** Unit price (day, night) from the type's «Тарифи» point for [month]; null when unlinked or unknown there. */
    fun tariffPrice(t: CType, month: String): Pair<Long, Long?>? {
        val id = t.tariffPoint ?: return null
        val tarify = TarifyStore(app)
        val point = tarify.meters.firstOrNull { it.id == id } ?: return null
        return PriceAt.of(point, month, tarify.data, tarify.gas)
    }

    companion object {
        const val ALL = "all"
        fun today(): LocalDate = LocalDate.now(OutageCalendar.KYIV)
    }
}

/** Daily: the «Оселі» calendar (the 3-month window moves on). */
object OseliJob {
    fun run(ctx: Context): Boolean { OseliCalendar(ctx).sync(); return true }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<OseliWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("oseli-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork("oseli-daily")
}

class OseliWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (OseliJob.run(applicationContext)) Result.success() else Result.retry()
}
