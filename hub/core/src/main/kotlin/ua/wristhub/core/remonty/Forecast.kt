package ua.wristhub.core.remonty

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

data class Span(val start: String?, val end: String?, val shifted: Boolean)

/** Where stages land in time: facts win; an unfinished stage past its end lasts at least until today; late predecessors push dependents. */
object Schedule {
    private fun d(s: String) = LocalDate.parse(s)

    /** Would «[from] starts after [to] finishes» close a loop (does [to] already depend on [from])? */
    fun cycle(stages: List<Stage>, from: String, to: String): Boolean {
        if (from == to) return true
        val byId = stages.associateBy { it.id }
        val seen = HashSet<String>()
        fun dependsOn(id: String): Boolean {
            if (!seen.add(id)) return false
            return byId[id]?.after.orEmpty().any { it == from || dependsOn(it) }
        }
        return dependsOn(to)
    }

    fun dates(stages: List<Stage>, today: String): Map<String, Span> {
        val byId = stages.associateBy { it.id }
        val out = HashMap<String, Span>()
        val visiting = HashSet<String>()
        fun span(id: String): Span {
            out[id]?.let { return it }
            val s = byId[id] ?: return Span(null, null, false)
            if (!visiting.add(id)) return Span(s.planStart, s.planEnd, false) // a loop slipped in: stop here
            var start = s.factStart ?: s.planStart
            var end = s.factEnd ?: s.planEnd
            var shifted = false
            if (s.factStart == null && start != null) {
                val latest = s.after.mapNotNull { p ->
                    val ps = byId[p] ?: return@mapNotNull null
                    if (ps.done && ps.factEnd == null) null else span(p).end
                }.maxOrNull()
                if (latest != null && d(latest) >= d(start)) {
                    val newStart = d(latest).plusDays(1)
                    if (end != null) end = newStart.plusDays(ChronoUnit.DAYS.between(d(start), d(end))).toString()
                    start = newStart.toString(); shifted = true
                }
            }
            val finished = s.done || s.factEnd != null
            if (!finished && end != null && end < today) end = today
            return Span(start, end, shifted).also { out[id] = it; visiting.remove(id) }
        }
        stages.forEach { span(it.id) }
        return out
    }
}

/** Deals: what is still owed. */
object Money {
    private fun paidOn(d: Deal, r: Remonty) = r.expenses.filter { it.dealId == d.id }

    /** What is still owed, ₴; null when a dollar deal cannot be converted (no rate today, or a payment with no rate) — never a made-up 0. */
    fun dealRemaining(d: Deal, r: Remonty, today: String): Long? {
        val book = RateBook(r.rates)
        val payments = paidOn(d, r)
        d.totalUsdCents?.let { total ->
            val paid = payments.map { book.usd(it, r.mainRate)?.cents ?: return null }.sum()
            val rate = book.today(r.mainRate, today) ?: return null
            return RateBook.kop((total - paid).coerceAtLeast(0), rate)
        }
        val total = d.totalKop ?: d.planned.sumOf { plannedKop(it, r, today) }
        return (total - payments.sumOf { it.kop }).coerceAtLeast(0)
    }

    /** For sums: an unknown remainder counts as 0 there, and [Totals.unknownRate] says so. */
    fun dealRemainingKop(d: Deal, r: Remonty, today: String): Long = dealRemaining(d, r, today) ?: 0L

    /** Planned payments not yet covered by what was paid, earliest first consumed; each with its open part, ₴. */
    /** Paid in full: the deal is over — its payments are plain expenses, nothing is owed. */
    fun isClosed(d: Deal, r: Remonty, today: String): Boolean = dealRemaining(d, r, today) == 0L && paidOn(d, r).isNotEmpty()

    /**
     * Counted in the deal's own currency (a dollar deal in cents, ₴ otherwise). Only the next payments need be planned:
     * the unplanned head of the deal (total − planned) is paid off first, then the planned ones, earliest first.
     */
    private class Ledger(val inUsd: Boolean, val paid: Long, val left: Long?, val value: (Planned) -> Long, val toKop: (Long) -> Long)

    private fun ledger(d: Deal, r: Remonty, today: String): Ledger {
        val book = RateBook(r.rates); val rate = book.today(r.mainRate, today)
        if (d.totalUsdCents != null && rate != null) {
            val paid = paidOn(d, r).sumOf { e -> book.usd(e, r.mainRate)?.cents ?: RateBook.cents(e.kop, rate) }
            return Ledger(true, paid, (d.totalUsdCents - paid).coerceAtLeast(0),
                { p -> p.usdCents ?: RateBook.cents(p.kop ?: 0, rate) }, { RateBook.kop(it, rate) })
        }
        val total = d.totalKop ?: d.planned.sumOf { plannedKop(it, r, today) }
        val paid = paidOn(d, r).sumOf { it.kop }
        return Ledger(false, paid, if (d.totalUsdCents != null) null else (total - paid).coerceAtLeast(0), { plannedKop(it, r, today) }, { it })
    }

    /** Open part of each planned payment in the deal's own currency. */
    private fun openNative(d: Deal, l: Ledger): List<Pair<Planned, Long>> {
        val total = if (l.inUsd) d.totalUsdCents else d.totalKop
        val head = total?.let { (it - d.planned.sumOf(l.value)).coerceAtLeast(0) } ?: 0L
        var paid = (l.paid - head).coerceAtLeast(0)
        return d.planned.sortedBy { it.date ?: "9999" }.mapNotNull { p ->
            val amount = l.value(p)
            val covered = minOf(paid, amount); paid -= covered
            (amount - covered).takeIf { it > 0 }?.let { p to it }
        }
    }

    fun openPlanned(d: Deal, r: Remonty, today: String): List<Pair<Planned, Long>> =
        ledger(d, r, today).let { l -> openNative(d, l).map { (p, v) -> p to l.toKop(v) } }

    /** Open planned payments whose date has passed (today is still on time). */
    fun overdue(d: Deal, r: Remonty, today: String): List<Pair<Planned, Long>> =
        openPlanned(d, r, today).filter { (p, _) -> p.date != null && p.date < today }

    /** [old] replaced by [new] (added when [old] is null, removed when [new] is null); kept in date order. */
    fun withPayment(d: Deal, old: Planned?, new: Planned?): Deal {
        val i = old?.let { d.planned.indexOf(it) } ?: -1
        val rest = if (i >= 0) d.planned.filterIndexed { j, _ -> j != i } else d.planned
        return d.copy(planned = (rest + listOfNotNull(new)).sortedBy { it.date ?: "9999" })
    }

    fun plannedKop(p: Planned, r: Remonty, today: String): Long =
        p.kop ?: p.usdCents?.let { c -> RateBook(r.rates).today(r.mainRate, today)?.let { RateBook.kop(c, it) } } ?: 0L

    /** When the dated payments do not add up to what is left (beyond 1 %). */
    fun dealWarning(d: Deal, r: Remonty, today: String): String? {
        if (d.planned.isEmpty()) return null
        dealRemaining(d, r, today) ?: return "курс долара невідомий — залишок не порахувати"
        val l = ledger(d, r, today); val left = l.left ?: return null
        val planned = openNative(d, l).sumOf { it.second }
        if (kotlin.math.abs(planned - left) <= left / 100) return null
        fun f(v: Long) = if (l.inUsd) "$ ${uah(v)}" else "${uah(v)} ₴"
        return "заплановані платежі ${f(planned)}, а залишок ${f(left)}"
    }

    fun uah(kop: Long): String = "%,d".format(kop / 100).replace(',', ' ')
}

data class Totals(
    val paidKop: Long, val committedKop: Long, val expectedKop: Long, val savedKop: Long, val overKop: Long,
    val reserveKop: Long, val reserveLeftKop: Long, val budgetKop: Long?, val allocatedKop: Long, val areaM2: Double?,
    /** Some dollar deal could not be converted: its remainder is left out of the sums. */
    val unknownRate: Boolean = false,
    /** «Придбання» in full (paid + owed + expected) and its paid part, when counted (0 otherwise). */
    val capitalKop: Long = 0,
    val capitalPaidKop: Long = 0,
) {
    /** The renovation alone — what budgets and the reserve are about. */
    val renovationForecastKop get() = paidKop + committedKop + expectedKop
    val forecastKop get() = renovationForecastKop + capitalKop
    val perM2NowKop: Long? get() = areaM2?.takeIf { it > 0 }?.let { ((paidKop + capitalPaidKop) / it).roundToLong() }
    val perM2ForecastKop: Long? get() = areaM2?.takeIf { it > 0 }?.let { (forecastKop / it).roundToLong() }
}

/** A dollar sum; [approx] — some part used a nearest earlier day's rate, or had no rate at all. */
data class UsdSum(val cents: Long, val approx: Boolean)

data class MonthRow(val month: String, val paidKop: Long, val committedKop: Long, val expectedKop: Long)

data class Slice(val key: String, val name: String, val paidKop: Long, val committedKop: Long, val expectedKop: Long,
                 /** Dollars of [paidKop] at each payment's own day rate. */
                 val paidUsd: UsdSum = UsdSum(0, false))

/** Totals, month rows and breakdowns for one object, or for all of them ([objId] = null, shared spending included). */
object Forecast {
    const val UNDATED = "—"

    private fun Remonty.capitalStage(id: String?) = id != null && stages.any { it.id == id && it.capital }
    /** Renovation spending: everything but the «Придбання» stages. */
    private val Remonty.reno get() = expenses.filter { !capitalStage(it.stageId) }
    private val Remonty.renoDeals get() = deals.filter { !capitalStage(it.stageId) }
    private val Remonty.capEx get() = expenses.filter { capitalStage(it.stageId) }
    private val Remonty.capDeals get() = deals.filter { capitalStage(it.stageId) }

    private fun stageObj(r: Remonty, id: String?) = r.stages.firstOrNull { it.id == id }?.objId
    private fun objOf(r: Remonty, e: Expense) = e.objId ?: stageObj(r, e.stageId)
    private fun objOf(r: Remonty, d: Deal) = d.objId ?: stageObj(r, d.stageId)
    private fun inScope(o: String?, objId: String?) = objId == null || o == objId

    fun area(o: Obj): Double? = o.areaM2 ?: o.rooms.mapNotNull { it.areaM2 }.sum().takeIf { it > 0 }

    /** Per open stage × budgeted category: what is still expected. Done stages give their leftover to «зекономлено». */
    private class StageMoney(val expected: Long, val saved: Long, val over: Long)

    /** Share of a stage's money already paid: paid / (paid + committed + expected); 0 when it has no money at all. */
    fun paidShare(r: Remonty, s: Stage, today: String): Double {
        val paid = r.expenses.filter { it.stageId == s.id }.sumOf { it.kop }
        val committed = r.deals.filter { it.stageId == s.id }.sumOf { Money.dealRemainingKop(it, r, today) }
        val total = paid + committed + expectedOf(r, s, today)
        return if (total <= 0) 0.0 else paid.toDouble() / total
    }

    /** What a stage still expects to spend (its budget less paid and committed; 0 once done). */
    fun expectedOf(r: Remonty, s: Stage, today: String): Long = if (s.done) 0L else stageMoney(r, s, today).expected

    private fun stageMoney(r: Remonty, s: Stage, today: String, includeCapital: Boolean = false): StageMoney {
        var exp = 0L; var saved = 0L; var over = 0L
        s.budget.forEach { (cat, budget) ->
            val paid = (if (includeCapital) r.expenses else r.reno).filter { it.stageId == s.id && it.catId == cat }.sumOf { it.kop }
            val committed = r.deals.filter { it.stageId == s.id && it.catId == cat }.sumOf { Money.dealRemainingKop(it, r, today) }
            val left = budget - paid - committed
            if (left < 0) over += -left
            else if (s.done) saved += left else exp += left
        }
        return StageMoney(exp, saved, over)
    }

    fun totals(r: Remonty, objId: String?, today: String, withCapital: Boolean = false): Totals {
        val objs = r.objects.filter { objId == null || it.id == objId }
        val stages = r.stages.filter { inScope(it.objId, objId) && !it.capital }
        val paid = r.reno.filter { inScope(objOf(r, it), objId) }.sumOf { it.kop }
        val deals = r.renoDeals.filter { inScope(objOf(r, it), objId) }
        val committed = deals.sumOf { Money.dealRemainingKop(it, r, today) }
        val unknown = deals.any { Money.dealRemaining(it, r, today) == null }
        val sm = stages.map { stageMoney(r, it, today) }
        val saved = sm.sumOf { it.saved }; val over = sm.sumOf { it.over }
        val reserve = objs.sumOf { it.reserveKop ?: 0L }
        val allocated = stages.sumOf { it.budget.values.sum() }
        val budgets = objs.map { o -> o.budgetKop ?: (r.stages.filter { it.objId == o.id && !it.capital }.sumOf { it.budget.values.sum() } + (o.reserveKop ?: 0L)) }
        val budget = budgets.sum().takeIf { it > 0 || objs.any { it.budgetKop != null } }
        val areas = objs.mapNotNull { area(it) }
        val capital = if (withCapital) capitalKop(r, objId, today) else 0L
        val capitalPaid = if (withCapital) r.capEx.filter { inScope(objOf(r, it), objId) }.sumOf { it.kop } else 0L
        return Totals(paid, committed, sm.sumOf { it.expected }, saved, over, reserve, reserve + saved - over, budget, allocated, areas.sum().takeIf { it > 0 }, unknown, capital, capitalPaid)
    }

    /** The budget of the fixed plan (top-down if set, else its stages + reserve), to set the forecast against. */
    fun baselineBudget(r: Remonty, objId: String?): Long? {
        val b = r.baseline ?: return null
        return b.objects.filter { objId == null || it.id == objId }.sumOf { o ->
            o.budgetKop ?: (b.stages.filter { it.objId == o.id }.sumOf { it.budget.values.sum() } + (o.reserveKop ?: 0L))
        }
    }

    /** «Придбання» in full: paid + still owed under its deals + what its budget still expects. */
    fun capitalKop(r: Remonty, objId: String?, today: String): Long {
        val stages = r.stages.filter { it.capital && inScope(it.objId, objId) }
        return r.capEx.filter { inScope(objOf(r, it), objId) }.sumOf { it.kop } +
            r.capDeals.filter { inScope(objOf(r, it), objId) }.sumOf { Money.dealRemainingKop(it, r, today) } +
            stages.sumOf { stageMoney(r, it, today, includeCapital = true).expected }
    }

    /** «Придбання» in dollars: paid at each payment's rate, the rest at today's. */
    /** Dollars of the paid expenses [es]: each at its own day rate. */
    private fun usdOf(r: Remonty, es: List<Expense>): UsdSum {
        val book = RateBook(r.rates)
        val us = es.map { book.usd(it, r.mainRate) }
        return UsdSum(us.sumOf { it?.cents ?: 0L }, us.any { it == null || it.approxFrom != null })
    }

    /**
     * Dollars of «Разом, прогноз»: what is paid at each payment's own day rate, only what is still to pay (committed + expected)
     * at today's — a finished renovation's forecast equals what was paid. Null when there is no rate at all.
     */
    fun forecastUsd(r: Remonty, objId: String?, today: String, withCapital: Boolean = false): UsdSum? {
        val t = totals(r, objId, today)
        val paid = paidUsd(r, objId)
        val rest = t.committedKop + t.expectedKop
        val now = RateBook(r.rates).todayWithNote(r.mainRate, today)
        if (now == null && (rest > 0 || r.rates.isEmpty())) return null
        val cap = if (withCapital) capitalUsd(r, objId, today) else UsdSum(0, false)
        return UsdSum(paid.cents + cap.cents + (now?.let { RateBook.cents(rest, it.first) } ?: 0L),
            paid.approx || cap.approx || (rest > 0 && now?.second != null))
    }

    /** Price per m² now in dollars: paid (and, [withCapital], the purchase paid) at each payment's own day rate. */
    fun perM2NowUsd(r: Remonty, objId: String?, withCapital: Boolean = false): UsdSum? {
        val area = r.objects.filter { objId == null || it.id == objId }.mapNotNull { area(it) }.sum().takeIf { it > 0 } ?: return null
        val paid = paidUsd(r, objId)
        val cap = if (withCapital) usdOf(r, r.capEx.filter { inScope(objOf(r, it), objId) }) else UsdSum(0, false)
        return UsdSum(((paid.cents + cap.cents) / area).roundToLong(), paid.approx || cap.approx)
    }

    /** Forecast price per m² in dollars, the same way as [forecastUsd]. */
    fun perM2ForecastUsd(r: Remonty, objId: String?, today: String, withCapital: Boolean = false): UsdSum? {
        val area = totals(r, objId, today).areaM2?.takeIf { it > 0 } ?: return null
        return forecastUsd(r, objId, today, withCapital)?.let { UsdSum((it.cents / area).roundToLong(), it.approx) }
    }

    fun capitalUsd(r: Remonty, objId: String?, today: String): UsdSum {
        val book = RateBook(r.rates)
        val paid = r.capEx.filter { inScope(objOf(r, it), objId) }
        val us = paid.map { book.usd(it, r.mainRate) }
        val rest = capitalKop(r, objId, today) - paid.sumOf { it.kop }
        val now = book.todayWithNote(r.mainRate, today)
        val restCents = if (rest > 0) now?.let { RateBook.cents(rest, it.first) } else 0L
        return UsdSum(us.sumOf { it?.cents ?: 0L } + (restCents ?: 0L),
            us.any { it == null || it.approxFrom != null } || (rest > 0 && (now == null || now.second != null)))
    }

    /** Paid, in dollars: each expense at its own rate, else its day's main-source rate. */
    fun paidUsd(r: Remonty, objId: String?): UsdSum {
        val book = RateBook(r.rates)
        val us = r.reno.filter { inScope(objOf(r, it), objId) }.map { book.usd(it, r.mainRate) }
        return UsdSum(us.sumOf { it?.cents ?: 0L }, us.any { it == null || it.approxFrom != null })
    }

    /**
     * [months] in US cents (the fields keep their names): paid at each payment's own day rate, committed and expected at
     * today's. Without today's rate the still-to-pay parts are 0.
     */
    fun monthsUsd(r: Remonty, objId: String?, today: String, withCapital: Boolean = false): List<MonthRow> {
        val book = RateBook(r.rates)
        val now = book.today(r.mainRate, today)
        val paid = (if (withCapital) r.expenses else r.reno).filter { inScope(objOf(r, it), objId) }.groupBy { it.date.substring(0, 7) }
            .mapValues { (_, es) -> es.sumOf { book.usd(it, r.mainRate)?.cents ?: 0L } }
        fun usd(kop: Long) = now?.let { RateBook.cents(kop, it) } ?: 0L
        return months(r, objId, today, withCapital).map { m -> MonthRow(m.month, paid[m.month] ?: 0L, usd(m.committedKop), usd(m.expectedKop)) }
    }

    /** Running total — the right-hand scale of the months chart. */
    fun cumulative(vs: List<Float>): List<Float> { var acc = 0f; return vs.map { acc += it; acc } }

    /** Spending by month; [withCapital] — with «Придбання» (its payments, deals and budget) too. */
    fun months(r: Remonty, objId: String?, today: String, withCapital: Boolean = false): List<MonthRow> {
        val exps = if (withCapital) r.expenses else r.reno
        val dls = if (withCapital) r.deals else r.renoDeals
        val paid = HashMap<String, Long>(); val committed = HashMap<String, Long>(); val expected = HashMap<String, Long>()
        fun add(m: HashMap<String, Long>, k: String, v: Long) { if (v != 0L) m[k] = (m[k] ?: 0L) + v }
        val thisMonth = today.substring(0, 7)
        val spans = Schedule.dates(r.stages, today)
        exps.filter { inScope(objOf(r, it), objId) }.forEach { add(paid, it.date.substring(0, 7), it.kop) }
        dls.filter { inScope(objOf(r, it), objId) }.forEach { d ->
            var left = Money.dealRemainingKop(d, r, today)
            Money.openPlanned(d, r, today).forEach { (p, open) ->
                val v = minOf(left, open); left -= v
                add(committed, p.date?.let { maxOf(it, today).substring(0, 7) } ?: UNDATED, v)
            }
            val end = d.stageId?.let { spans[it]?.end }
            add(committed, end?.let { maxOf(it, today).substring(0, 7) } ?: UNDATED, left)
        }
        r.stages.filter { inScope(it.objId, objId) && !it.done && (withCapital || !it.capital) }.forEach { s ->
            val total = stageMoney(r, s, today, includeCapital = withCapital).expected
            val sp = spans[s.id]
            if (sp?.start == null || sp.end == null) { add(expected, UNDATED, total); return@forEach }
            val from = maxOf(LocalDate.parse(sp.start), LocalDate.parse(today))
            val to = LocalDate.parse(sp.end)
            if (to < from) { add(expected, thisMonth, total); return@forEach }
            val days = ChronoUnit.DAYS.between(from, to) + 1
            val perMonth = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.groupingBy { it.toString().substring(0, 7) }.eachCount()
            var given = 0L
            perMonth.entries.forEachIndexed { i, (m, n) ->
                val v = if (i == perMonth.size - 1) total - given else total * n / days
                given += v; add(expected, m, v)
            }
        }
        val keys = (paid.keys + committed.keys + expected.keys).sortedWith(compareBy({ it == UNDATED }, { it }))
        return keys.map { MonthRow(it, paid[it] ?: 0, committed[it] ?: 0, expected[it] ?: 0) }
    }

    fun byCategory(r: Remonty, objId: String?, today: String): List<Slice> = r.categories.map { c ->
        val stages = r.stages.filter { inScope(it.objId, objId) && !it.capital }
        val paid = r.reno.filter { it.catId == c.id && inScope(objOf(r, it), objId) }
        Slice(c.id, c.name, paid.sumOf { it.kop },
            r.renoDeals.filter { it.catId == c.id && inScope(objOf(r, it), objId) }.sumOf { Money.dealRemainingKop(it, r, today) },
            stages.filter { !it.done }.sumOf { s -> stageMoney(r, s.copy(budget = s.budget.filterKeys { it == c.id }), today).expected },
            usdOf(r, paid))
    }.filter { it.paidKop + it.committedKop + it.expectedKop > 0 }

    fun byWorkType(r: Remonty, objId: String?, today: String): List<Slice> =
        r.stages.filter { inScope(it.objId, objId) && !it.capital }.groupBy { it.workType }.map { (wt, ss) ->
            val ids = ss.map { it.id }.toSet()
            val paid = r.reno.filter { it.stageId in ids }
            Slice(wt, wt, paid.sumOf { it.kop },
                r.deals.filter { it.stageId in ids }.sumOf { Money.dealRemainingKop(it, r, today) },
                ss.filter { !it.done }.sumOf { stageMoney(r, it, today).expected }, usdOf(r, paid))
        }

    /** Spending split over rooms: by area when all the rooms have it, else evenly. */
    fun byRoom(r: Remonty, objId: String?, today: String): List<Slice> {
        val rooms = r.objects.filter { objId == null || it.id == objId }.flatMap { it.rooms }
        val byId = rooms.associateBy { it.id }
        val paid = HashMap<String, Long>(); val committed = HashMap<String, Long>(); val expected = HashMap<String, Long>()
        val paidUsd = HashMap<String, Long>(); val book = RateBook(r.rates); val approx = HashSet<String>()
        fun spread(m: HashMap<String, Long>, ids: List<String>, v: Long) {
            val rs = ids.mapNotNull { byId[it] }
            if (rs.isEmpty() || v == 0L) return
            val areas = rs.map { it.areaM2 }
            val weights = if (areas.all { it != null && it > 0 }) areas.map { it!! } else rs.map { 1.0 }
            val sum = weights.sum(); var given = 0L
            rs.forEachIndexed { i, room ->
                val part = if (i == rs.size - 1) v - given else (v * weights[i] / sum).roundToLong()
                given += part; m[room.id] = (m[room.id] ?: 0L) + part
            }
        }
        val stages = r.stages.associateBy { it.id }
        r.reno.forEach { e ->
            val ids = e.roomIds.ifEmpty { stages[e.stageId]?.roomIds.orEmpty() }
            spread(paid, ids, e.kop)
            val u = book.usd(e, r.mainRate)
            spread(paidUsd, ids, u?.cents ?: 0L)
            if (u == null || u.approxFrom != null) approx += ids
        }
        r.renoDeals.forEach { d -> spread(committed, stages[d.stageId]?.roomIds.orEmpty(), Money.dealRemainingKop(d, r, today)) }
        r.stages.filter { !it.done && !it.capital }.forEach { s -> spread(expected, s.roomIds, stageMoney(r, s, today).expected) }
        return rooms.map { Slice(it.id, it.name, paid[it.id] ?: 0, committed[it.id] ?: 0, expected[it.id] ?: 0, UsdSum(paidUsd[it.id] ?: 0, it.id in approx)) }
    }
}
