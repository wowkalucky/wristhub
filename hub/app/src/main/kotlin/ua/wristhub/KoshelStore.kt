package ua.wristhub

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import ua.wristhub.core.koshel.AppRecord
import ua.wristhub.core.koshel.Account
import ua.wristhub.core.koshel.Bank
import ua.wristhub.core.koshel.KDualK
import ua.wristhub.core.koshel.KMerge
import ua.wristhub.core.koshel.window
import ua.wristhub.core.koshel.KPlans
import ua.wristhub.core.koshel.KSources
import ua.wristhub.core.koshel.Koshel
import ua.wristhub.core.koshel.KoshelCodec
import ua.wristhub.core.koshel.Limiter
import ua.wristhub.core.koshel.MonoApi
import ua.wristhub.core.koshel.MonoError
import ua.wristhub.core.koshel.MonoPlan
import ua.wristhub.core.money.RateBook
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.svitlo.OutageCalendar

/**
 * «Кошелі» data: one JSON file under a process-wide lock; a broken file is kept aside ([broken]). The Monobank token is
 * never here — see [KoshelSecret]. Every saved change re-syncs the «Кошелі» calendar in the background.
 */
class KoshelStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = ua.wristhub.core.SafeJsonFile(File(app.filesDir, "koshel.json")) { KoshelCodec.decode(it) != null }
    private val p = app.getSharedPreferences("koshel", Context.MODE_PRIVATE)

    val broken: Boolean get() { file.decoded { KoshelCodec.decode(it) }; return file.broken }

    /** Dollar-card operations get their hryvnias at НБУ of their day (the banks send only dollars for them). */
    fun load(): Koshel {
        val k = ua.wristhub.core.koshel.KMigrate.upgrade(file.decoded { KoshelCodec.decode(it) } ?: return Koshel())
        val book by lazy { ua.wristhub.core.money.RateBook(KursyStore(app).read()) }
        // Only the day's own rate: an earlier day's would hide the need to fetch the right one (the operation stays «без курсу»).
        return ua.wristhub.core.koshel.KFx.uah(k) { cur, date, cents -> book.on(date, if (cur == 978) ua.wristhub.core.money.RateSource.NBU_EUR else ua.wristhub.core.money.RateSource.NBU)?.takeIf { it.second == null }?.first?.let { ua.wristhub.core.money.RateBook.kop(cents, it) } }
    }

    /** Whether «Кошелі» need НБУ rates — kept when the data is written, so checking costs no reading of the file. */
    fun needsRates(): Boolean = p.getBoolean("needsRates", File(app.filesDir, "koshel.json").exists())
    private fun remember(k: Koshel) = p.edit().putBoolean("needsRates", ua.wristhub.core.koshel.KDualK.on(k) || ua.wristhub.core.koshel.KFx.dates(k).isNotEmpty() ||
        ua.wristhub.core.koshel.KFx.dates(k, 978).isNotEmpty() || k.accounts.any { it.currency == 978 } || k.jars.any { it.currency == 978 }).apply()

    /** Statement currencies → hryvnias: UAH as is, USD at НБУ of the day; others without a rate. */
    fun fx(): ua.wristhub.core.koshel.Fx {
        val book = ua.wristhub.core.money.RateBook(KursyStore(app).read())
        return { c, d, m -> when (c) { "UAH" -> m; "USD" -> book.on(d, ua.wristhub.core.money.RateSource.NBU)?.first?.let { ua.wristhub.core.money.RateBook.kop(m, it) }; else -> null } }
    }

    /** The period «Кошелі» look at (remembered). */
    var period: ua.wristhub.core.koshel.KPeriod
        get() = ua.wristhub.core.koshel.KPeriod.parse(p.getString("period", "12"))
        set(v) { p.edit().putString("period", v.encode()).apply() }

    /** The cost of living's entries with statements priced in hryvnias. */
    fun entries(k: Koshel, records: List<AppRecord> = records(k), today: String = today().toString()) = ua.wristhub.core.koshel.KLife.entries(k, records, today, fx())

    fun save(k: Koshel): Boolean {
        if (broken) File(app.filesDir, "koshel.json").delete()
        val ok = file.write(KoshelCodec.encode(k))
        if (ok) { remember(k); Thread { KoshelCalendar(app).sync() }.start() }
        return ok
    }

    fun update(change: (Koshel) -> Koshel): Boolean {
        var written: Koshel? = null
        val ok = file.update { text -> KoshelCodec.encode(change(file.decoded { KoshelCodec.decode(it) } ?: KoshelCodec.decode(text) ?: Koshel()).also { written = it }) }
        if (ok) { written?.let(::remember); Thread { KoshelCalendar(app).sync() }.start() }
        return ok
    }

    var tab: String get() = p.getString("tab", "life") ?: "life"; set(v) = p.edit().putString("tab", v).apply()

    /** Spending of the apps switched on as sources — read only; dollars at the «Курси» НБУ rate of their day. */
    fun records(k: Koshel = load()): List<AppRecord> {
        val book = RateBook(KursyStore(app).read())
        val usdKop = { date: String, cents: Long -> book.on(date, RateSource.NBU)?.first?.let { RateBook.kop(cents, it) } }
        val on = k.settings.sources
        val out = mutableListOf<AppRecord>()
        try { if (on["kolesa"] == true && Lab.on(app, "kolesa")) out += KSources.kolesa(KolesaStore(app).load(), usdKop) } catch (e: Exception) {}
        try { if (on["builds"] == true && Lab.on(app, "remonty")) out += KSources.builds(BuildsStore(app, readOnly = true).load(), usdKop) } catch (e: Exception) {}
        try { if (on["oseli"] == true && Lab.on(app, "oseli")) out += KSources.oseli(OseliStore(app).load()) } catch (e: Exception) {}
        return out
    }

    /**
     * The data and its analysis (entries, pairing), kept while nothing they come from changed: «Кошелі», «Курси» and the
     * source apps' files, today, which apps are on. Every Кошелі screen and the hub's summary share one computation.
     */
    fun life(): Pair<Koshel, ua.wristhub.core.koshel.Life> {
        // 0.25: old «Оселі» charges paid from the bank become facts before «Кошелі» counts without them.
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) try { OseliMigration.run(app) } catch (e: Exception) {}
        val t = today().toString()
        val key = listOf("koshel", "kursy", "kolesa", "remonty", "oseli").joinToString("|") { n -> File(app.filesDir, "$n.json").let { "${it.lastModified()}:${it.length()}" } } +
            "|$t|" + listOf("kolesa", "remonty", "oseli").joinToString("") { if (Lab.on(app, it)) "1" else "0" }
        snapshot?.let { (k0, v) -> if (k0 == key) return v }
        val k = load()
        val v = k to ua.wristhub.core.koshel.KLife.analyse(k, records(k), t, fx())
        // Capital decisions go onto the operations, so switching an app off never turns them into running cost.
        val on = listOf("kolesa" to "kolesa", "builds" to "remonty", "oseli" to "oseli").filter { (s, lab) -> k.settings.sources[s] == true && Lab.on(app, lab) }.map { it.first }.toSet()
        if (ua.wristhub.core.koshel.KCapital.sync(k, v.second.pairing, on) !== k) { if (update { ua.wristhub.core.koshel.KCapital.sync(it, v.second.pairing, on) }) return life() }
        snapshot = key to v
        return v
    }

    /** «Статки»: liquid money and the objects of «Колеса», «Будови», «Оселі» (switched on) at their estimates; $ at today's НБУ. */
    fun wealth(k: Koshel = load()): ua.wristhub.core.koshel.Wealth {
        val t = today().toString()
        val rate = RateBook(KursyStore(app).read()).today(RateSource.NBU, t)
        // An app whose source is off in «Кошелі» is not part of «Статки» either.
        val on = k.settings.sources
        val kol = try { if (on["kolesa"] == true && Lab.on(app, "kolesa")) KolesaStore(app).load() else null } catch (e: Exception) { null }
        val bld = try { if (on["builds"] == true && Lab.on(app, "remonty")) BuildsStore(app, readOnly = true).load() else null } catch (e: Exception) { null }
        val os = try { if (on["oseli"] == true && Lab.on(app, "oseli")) OseliStore(app).load() else null } catch (e: Exception) { null }
        // Cash records no withdrawal covered come out of the ₴ pocket.
        val fromPocket = try { life().second.fromPocket } catch (e: Exception) { emptyList() }
        val eur = RateBook(KursyStore(app).read()).today(RateSource.NBU_EUR, t)
        return ua.wristhub.core.koshel.KWealth.compute(k, kol, bld, os, t, usdKop = { cents -> rate?.let { RateBook.kop(cents, it) } }, fromPocket = fromPocket,
            eurKop = { cents -> eur?.let { RateBook.kop(cents, it) } })
    }

    /**
     * What «Колеса», «Оселі», «Будови» (sources on) expect in [n] months from this one, minus what a plan already covers.
     * Off the main thread: it reads three stores and «Тарифи».
     */
    fun expected(k: Koshel = load(), n: Int = 3): List<ua.wristhub.core.koshel.ExpLine> {
        val t = today().toString()
        val ms = ua.wristhub.core.koshel.KExpected.months(t, n)
        val on = k.settings.sources
        val out = ArrayList<ua.wristhub.core.koshel.ExpLine>()
        try { if (on["kolesa"] == true && Lab.on(app, "kolesa")) out += ua.wristhub.core.koshel.KExpected.kolesa(KolesaStore(app).load(), t, ms) } catch (e: Exception) {}
        try { if (on["oseli"] == true && Lab.on(app, "oseli")) { val os = OseliStore(app); val o = os.load()
            val prev = java.time.YearMonth.parse(ms.first()).minusMonths(1).toString()
            val f = o.homes.filter { !it.hidden }.flatMap { h -> ua.wristhub.core.oseli.OForecast.next(o, h.id, prev, n) }
            out += ua.wristhub.core.koshel.KExpected.oseli(o, f, ms) } } catch (e: Exception) {}
        try { if (on["builds"] == true && Lab.on(app, "remonty")) out += ua.wristhub.core.koshel.KExpected.builds(BuildsStore(app, readOnly = true).load(), t, ms) } catch (e: Exception) {}
        val dues = ua.wristhub.core.koshel.KPlans.dues(k, "${ms.first()}-01", java.time.YearMonth.parse(ms.last()).atEndOfMonth().toString())
        return ua.wristhub.core.koshel.KExpected.withoutPlans(out, dues)
    }

    /** This month's snapshot, written only when it changed (a write would invalidate the shared analysis). */
    fun snapshot(w: ua.wristhub.core.koshel.Wealth) {
        val t = today().toString(); val m = t.substring(0, 7)
        val cur = load().wealth.firstOrNull { it.month == m }
        val rate = RateBook(KursyStore(app).read()).today(RateSource.NBU, t)
        if (cur != null && cur.liquidKop == w.liquidKop && cur.illiquidKop == w.illiquidKop && cur.usdCents == w.usdCents && cur.rate == rate && cur.basis == ua.wristhub.core.koshel.KWealth.BASIS) return
        update { ua.wristhub.core.koshel.KWealth.snapshot(it, w, t, rate) }
    }

    companion object {
        fun today(): LocalDate = LocalDate.now(OutageCalendar.KYIV)
        @Volatile private var snapshot: Pair<String, Pair<Koshel, ua.wristhub.core.koshel.Life>>? = null
    }
}

/** The Monobank token lives only on this phone, encrypted with an Android Keystore key — never in data, backups or logs. */
class KoshelSecret private constructor(private val p: android.content.SharedPreferences) {
    companion object {
        fun of(ctx: Context): KoshelSecret? = try {
            KoshelSecret(EncryptedSharedPreferences.create(
                ctx.applicationContext, "koshel-secret",
                MasterKey.Builder(ctx.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ))
        } catch (e: Exception) { null }
    }
    var monoToken: String get() = p.getString("mono", "") ?: ""; set(v) = p.edit().putString("mono", v.trim()).apply()
}

/**
 * Monobank sync in parts: a chain of one-time works, each doing up to [PER_RUN] calls a minute apart (the API's limit,
 * shared by «синхронізувати зараз» and the daily job through one timestamp), keeping a queue of windows so the next
 * part goes on where this one stopped. First time — 12 months; then the last 35 days (holds become final).
 */
object KoshelSync {
    private const val PER_RUN = 8
    private const val WORK = "koshel-sync"

    data class Item(val account: String, val currency: Int, val from: Long, val to: Long)

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("koshel-sync", Context.MODE_PRIVATE)

    fun status(ctx: Context): String = p(ctx).getString("status", "") ?: ""
    private fun status(ctx: Context, s: String) { p(ctx).edit().putString("status", s).apply() }

    /** One window per line: «account|currency|from|to». */
    private fun queue(ctx: Context): List<Item> = (p(ctx).getString("queue", null) ?: "").lines().mapNotNull { l ->
        l.split('|').takeIf { it.size == 4 }?.let { f -> f[2].toLongOrNull()?.let { from -> f[3].toLongOrNull()?.let { to -> Item(f[0], f[1].toIntOrNull() ?: 980, from, to) } } }
    }
    private fun queue(ctx: Context, q: List<Item>) { p(ctx).edit().putString("queue", q.joinToString("\n") { "${it.account}|${it.currency}|${it.from}|${it.to}" }).apply() }

    private fun constraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun runNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<KoshelSyncWorker>().setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, req)
    }

    private fun next(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<KoshelSyncWorker>().setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<KoshelDailyWorker>(1, TimeUnit.DAYS).setConstraints(constraints()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("koshel-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork("koshel-daily"); WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    /** New or removed token: start afresh — but keep the time of the last call, the bank's limit still counts. */
    fun forget(ctx: Context) { p(ctx).edit().remove("queue").remove("status").apply() }

    /** Waits out the API limit, then marks the call. */
    private fun limit(ctx: Context) {
        val w = Limiter.waitMs(p(ctx).getLong("lastCall", 0), System.currentTimeMillis())
        if (w > 0) Thread.sleep(w)
        p(ctx).edit().putLong("lastCall", System.currentTimeMillis()).apply()
    }

    private val lock = Any()
    private const val PART_MS = 7 * 60_000L // stop well inside WorkManager's 10 minutes

    /** One part of the sync; [stopped] — WorkManager asked to stop (keep the queue, go on later). */
    fun runPart(ctx: Context, stopped: () -> Boolean = { false }): Result = synchronized(lock) { part(ctx, stopped) }

    private fun part(ctx: Context, stopped: () -> Boolean): Result {
        val started = System.currentTimeMillis()
        val token = KoshelSecret.of(ctx)?.monoToken.orEmpty()
        if (token.isBlank()) { status(ctx, ""); return Result.DONE }
        val api = MonoApi(UrlConnectionTransport()) { token }
        val store = KoshelStore(ctx)
        var q = queue(ctx)
        var calls = 0
        try {
            if (q.isEmpty()) {
                limit(ctx); calls++
                val client = api.clientInfo()
                store.update { k ->
                    val known = k.accounts.associateBy { it.id }
                    // A card gone from the bank (closed) stays — its history and own transfers keep their meaning — just not synced.
                    ua.wristhub.core.koshel.KMerge.balances(k.copy(accounts = k.accounts.map { a -> if (a.bank == Bank.MONO && client.accounts.none { it.id == a.id }) a.copy(sync = false) else a } +
                        client.accounts.filter { it.id !in known }, settings = k.settings.copy(myNames = (k.settings.myNames + client.name).filter { it.isNotBlank() }.distinct())),
                        client, System.currentTimeMillis() / 1000)
                }
                val now = System.currentTimeMillis() / 1000
                q = store.load().accounts.filter { it.bank == Bank.MONO && it.sync }.flatMap { a ->
                    // First time: from the 1st of the month a year back, so that month is whole, not a partial one skewing the average.
                    val yearAgo = java.time.YearMonth.now(OutageCalendar.KYIV).minusMonths(12).atDay(1).atStartOfDay(OutageCalendar.KYIV).toEpochSecond()
                    val from = a.syncedTo?.let { it - 35 * 86_400L } ?: yearAgo
                    MonoPlan.windows(from, now).reversed().map { (f, t) -> Item(a.id, a.currency, f, t) }
                }
                queue(ctx, q)
            }
            while (q.isNotEmpty() && calls < PER_RUN && System.currentTimeMillis() - started < PART_MS) {
                if (stopped()) return Result.MORE
                val it0 = q.first()
                limit(ctx); calls++
                val got = api.statement(it0.account, it0.from, it0.to, it0.currency)
                val more = MonoPlan.next(got, it0.from to it0.to)
                // The part of the window this answer covers: holds there that are gone were cancelled.
                val covered = if (more != null) got.minOf { it.time } else it0.from
                if (!store.update { k -> KMerge.window(k, it0.account, covered, it0.to, got) }) { status(ctx, "не вдалося записати дані"); return Result.RETRY }
                q = if (more != null) listOf(it0.copy(from = more.first, to = more.second)) + q.drop(1) else q.drop(1)
                if (q.none { it.account == it0.account }) store.update { k -> k.copy(accounts = k.accounts.map { a -> if (a.id == it0.account) a.copy(syncedTo = System.currentTimeMillis() / 1000) else a }) }
                queue(ctx, q)
                status(ctx, if (q.isEmpty()) "оновлено ${java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.ROOT).format(java.util.Date())}" else "завантажую… лишилось ${q.size} періодів")
            }
        } catch (e: MonoError) {
            if (e.auth) { queue(ctx, emptyList()); status(ctx, "токен недійсний — введи новий у ⚙"); return Result.DONE }
            if (e.rateLimited) { status(ctx, "Монобанк просить зачекати — продовжу згодом"); return Result.RETRY }
            status(ctx, "не вдалося: ${e.message}"); return Result.RETRY
        } catch (e: Exception) {
            status(ctx, "немає зв'язку з Монобанком"); return Result.RETRY
        }
        return if (q.isEmpty()) Result.DONE else Result.MORE
    }

    enum class Result { DONE, MORE, RETRY }

    internal fun more(ctx: Context) = next(ctx)
}

class KoshelSyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = when (KoshelSync.runPart(applicationContext) { isStopped }) {
        KoshelSync.Result.DONE -> Result.success()
        KoshelSync.Result.MORE -> { KoshelSync.more(applicationContext); Result.success() }
        KoshelSync.Result.RETRY -> if (runAttemptCount < 5) Result.retry() else Result.failure()
    }
}

/** Daily: start a sync part (if one is not running) and move the calendar on. */
class KoshelDailyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result { KoshelSync.runNow(applicationContext); KoshelCalendar(applicationContext).sync(); return Result.success() }
}

/** The local calendar «Кошелі»: unpaid planned payments of the next 3 months. */
class KoshelCalendar(private val ctx: Context) {
    private val cal = LocalCalendar(ctx, ACCOUNT, "koshel", "Кошелі", 0xFFC77DFF.toInt(), "koshel:", "Кошелі")
    fun hasPermission() = cal.hasPermission()
    fun sync(): String = cal.sync { KPlans.events(KoshelStore(ctx).load(), KoshelStore.today().toString()) }
    companion object { const val ACCOUNT = "WristHub Кошелі" }
}

/** Dollars beside hryvnias when «Подвійний облік у USD» is on. */
object KoshelUsd {
    fun on(k: Koshel) = KDualK.on(k)
    fun of(ctx: Context, kop: Long): String {
        val (r, note) = RateBook(KursyStore(ctx).read()).todayWithNote(RateSource.NBU, KoshelStore.today().toString()) ?: return "$ —"
        return "≈ " + Fmt.usd(RateBook.cents(kop, r)) + (note?.let { " (${it.removePrefix("≈ ")})" } ?: "")
    }
}

