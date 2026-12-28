package ua.wristhub.core.koshel

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** [byOp]: operation id → its app record; [unpaired]: records counted on their own; [doubtful]: a record with several candidates. */
data class Pairing(val byOp: Map<String, AppRecord>, val unpaired: List<AppRecord>, val doubtful: List<Pair<AppRecord, List<BankOp>>>,
                   /** Card records past their window with no operation: a signal, not spending. */ val missing: List<AppRecord> = emptyList(),
                   /** Cash records: never a bank operation's pair; they refine cash withdrawn ([KCash]). */ val cash: List<AppRecord> = emptyList(),
                   /** Fresh records still within their window with no operation yet: shown as «очікує пари», not counted. */ val pending: List<AppRecord> = emptyList())

/**
 * Which bank operation is which app record — computed every time from the data; only a person's decisions are stored
 * ([Link]). The same sum (± 1 %, at most 20 ₴); dates ± 3 days, or for «Оселі» from the 1st of the charge's month to
 * the end of the next one. A pair is made when the record and the operation have only each other.
 */
object KPairs {
    private fun close(op: BankOp, r: AppRecord): Boolean {
        if ((op.kop > 0) != r.inflow || op.kop == 0L) return false
        val tol = minOf(Math.round(r.kop * 0.01), 2000L)
        if (Math.abs(Math.abs(op.kop) - r.kop) > tol) return false
        val d = LocalDate.parse(op.date)
        return if (r.monthOnly) {
            val m = YearMonth.parse(r.date.take(7))
            !d.isBefore(m.atDay(1)) && !d.isAfter(m.plusMonths(1).atEndOfMonth())
        } else Math.abs(ChronoUnit.DAYS.between(LocalDate.parse(r.date), d)) <= 3
    }

    private fun isGroup(r: AppRecord) = r.ref.startsWith("oseli-month:")

    /** [own]: the own-transfer ids when the caller has them already ([KTransfers.ids] is not cheap). */
    fun pair(k: Koshel, all: List<AppRecord>, today: String, own: Set<String> = KTransfers.ids(k)): Pairing {
        // A cash record linked by hand to an operation stays that operation's pair (never counted twice).
        val linkedRefs = k.links.filter { it.confirmed }.mapTo(HashSet()) { it.ref }
        val cash = all.filter { it.pay == ua.wristhub.core.money.Pay.CASH && it.ref !in linkedRefs }
        val records = if (cash.isEmpty()) all else all.filter { it !in cash }
        val rejected = k.links.filter { !it.confirmed }.map { it.opId to it.ref }.toSet()
        val byRef = records.associateBy { it.ref }
        val byOp = mutableMapOf<String, AppRecord>()
        val ids = k.ops.mapTo(HashSet()) { it.id }
        k.links.filter { it.confirmed }.forEach { l -> byRef[l.ref]?.let { r -> if (l.opId in ids) byOp[l.opId] = r } }
        val usedRefs = byOp.values.map { it.ref }.toMutableSet()
        // Money between one's own accounts is never an app record (a person can still link one by hand).
        val freeOps = k.ops.filter { it.id !in byOp && it.id !in own }
        val freeRecs = records.filter { it.ref !in usedRefs }
        val cand = freeRecs.associateWith { r -> freeOps.filter { op -> (op.id to r.ref) !in rejected && close(op, r) } }
        val opCand = freeOps.associateWith { op -> freeRecs.filter { r -> (op.id to r.ref) !in rejected && close(op, r) } }
        val doubtful = mutableListOf<Pair<AppRecord, List<BankOp>>>()
        val later = mutableListOf<AppRecord>()
        for ((r, ops) in cand) {
            if (ops.size == 1 && opCand.getValue(ops[0]).size == 1) { byOp[ops[0].id] = r; usedRefs += r.ref }
            else if (ops.isNotEmpty()) later += r
        }
        // The same monthly sum fits its month's payment and the next one's: in date order, each takes the earliest free.
        for (r in later.filter { it.monthOnly && !isGroup(it) }.sortedBy { it.date }) {
            val op = cand.getValue(r).filter { it.id !in byOp }.minByOrNull { it.time } ?: continue
            if (byOp.values.none { it.ref == r.ref }) { byOp[op.id] = r; usedRefs += r.ref }
        }
        // A monthly record paid in parts (rent as two card transfers): 2–4 payments to the same payee within its window.
        for (r in freeRecs.filter { it.monthOnly && !isGroup(it) && it.ref !in usedRefs && cand.getValue(it).isEmpty() }.sortedBy { it.date }) {
            val m = YearMonth.parse(r.date.take(7)); val from = m.atDay(1); val to = m.plusMonths(1).atEndOfMonth()
            val tol = minOf(Math.round(r.kop * 0.01), 20000L)
            val pool = freeOps.filter { op -> op.id !in byOp && op.kop < 0 && -op.kop < r.kop && (op.id to r.ref) !in rejected &&
                LocalDate.parse(op.date).let { !it.isBefore(from) && !it.isAfter(to) } }
            val best = pool.groupBy { KClassify.norm(it.counter?.takeIf { c -> c.isNotBlank() } ?: it.description) }.values
                .mapNotNull { parts(it.sortedBy { op -> op.time }.take(12), r.kop, tol) }.minByOrNull { span(it) } ?: continue
            best.forEach { byOp[it.id] = r }; usedRefs += r.ref
        }
        for (r in later) if (r.ref !in usedRefs) cand.getValue(r).filter { it.id !in byOp }.takeIf { it.isNotEmpty() }?.let { doubtful += r to it }
        val pairedGroups = byOp.values.filter { isGroup(it) }.map { it.ref }.toSet()
        val inDoubt = doubtful.map { it.first.ref }.toSet()
        val t = LocalDate.parse(today)
        fun past(r: AppRecord) = if (r.monthOnly) t.isAfter(YearMonth.parse(r.date.take(7)).plusMonths(1).atEndOfMonth()) else ChronoUnit.DAYS.between(LocalDate.parse(r.date), t) > 7
        val open = records.filter { r -> r.ref !in usedRefs && r.ref !in inDoubt && !isGroup(r) && r.group !in pairedGroups && r.group !in inDoubt }
        val unpaired = open.filter(::past)
        val pending = open.filter { !past(it) && !it.inflow }
        val (missing, counted) = unpaired.filter { !it.inflow }.partition { it.pay == ua.wristhub.core.money.Pay.CARD }
        return Pairing(byOp, counted, doubtful.filter { !isGroup(it.first) || it.second.isNotEmpty() }, missing, cash, pending)
    }

    private fun span(ops: List<BankOp>) = ops.maxOf { it.time } - ops.minOf { it.time }

    /** The tightest-in-time set of 2–4 payments whose sum is the record's. */
    private fun parts(ops: List<BankOp>, kop: Long, tol: Long): List<BankOp>? {
        var best: List<BankOp>? = null
        fun go(start: Int, picked: List<BankOp>, sum: Long) {
            if (picked.size >= 2 && Math.abs(sum - kop) <= tol && (best == null || span(picked) < span(best!!))) best = picked
            if (picked.size == 4 || sum > kop + tol) return
            for (i in start until ops.size) go(i + 1, picked + ops[i], sum - ops[i].kop)
        }
        go(0, emptyList(), 0)
        return best
    }
}
