package ua.wristhub.core.koshel

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToLong

/** One line of the cost of living: a bank operation (refined by its app record), an unpaired app record or a manual one. */
data class Entry(val id: String, val month: String, val date: String, val kop: Long, val category: String, val group: String,
                 val source: String, val capital: Boolean, val transfer: Boolean, val title: String, val ignored: Boolean = false)

/**
 * The cost of living: spending without own transfers, capital and ignored operations, over the 12 full months before
 * the current one; months «with data» — months with any entry. Incomes apart.
 */
object KLife {
    fun entries(k: Koshel, records: List<AppRecord>, today: String): List<Entry> {
        val pairing = KPairs.pair(k, records, today)
        val transfers = KTransfers.ids(k)
        val marks = k.marks.associateBy { it.opId }
        val bank = k.ops.map { op ->
            val linked = pairing.byOp[op.id]
            val cat = KClassify.category(k, op, linked)
            val transfer = op.id in transfers || cat.startsWith("transfer.own")
            val shown = if (transfer) "transfer.own" else cat
            Entry(op.id, op.date.take(7), op.date, op.kop, shown, shown.substringBefore('.'), op.source.name.lowercase(),
                marks[op.id]?.capital ?: (linked?.capital ?: false), transfer, linked?.title ?: (op.counter?.takeIf { it.isNotBlank() } ?: op.description),
                marks[op.id]?.ignored == true)
        }
        // A fund split: parts become entries of their own (capped at the operation), the operation keeps the rest.
        val splits = k.splits.associateBy { it.opId }
        val split = bank.flatMap { e ->
            val s = splits[e.id] ?: return@flatMap listOf(e)
            if (e.kop >= 0) return@flatMap listOf(e)
            var left = -e.kop
            val parts = s.parts.mapIndexedNotNull { i, p ->
                val kop = minOf(p.kop, left).takeIf { it > 0 } ?: return@mapIndexedNotNull null
                left -= kop
                e.copy(id = "${e.id}~$i", kop = -kop, category = p.category, group = p.category.substringBefore('.'),
                    title = e.title + (p.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: " · частина"))
            }
            listOfNotNull(e.copy(kop = -left).takeIf { left > 0 }) + parts
        }
        val apps = pairing.unpaired.map { r ->
            Entry(r.ref, r.date.take(7), r.date, -r.kop, r.category, r.category.substringBefore('.'), r.app, r.capital, false, r.title)
        }
        val manual = k.manual.map { m -> Entry("manual:${m.id}", m.date.take(7), m.date, m.kop, m.category, m.category.substringBefore('.'), "manual", m.capital, false, m.note.ifEmpty { KCats.byId(m.category)?.name ?: m.category }) }
        return split + apps + manual
    }

    fun window(today: String): List<String> { val cur = YearMonth.from(LocalDate.parse(today)); return (12L downTo 1L).map { cur.minusMonths(it).toString() } }

    private fun spending(e: Entry) = e.kop < 0 && !e.transfer && !e.capital && !e.ignored && e.group != "income"
    private fun income(e: Entry) = e.kop > 0 && !e.transfer && !e.capital && !e.ignored

    data class Summary(val avg: Long, val thisMonth: Long, val vsAvgPct: Int?, val capitalYear: Long, val incomeAvg: Long, val months: Int)

    fun summary(entries: List<Entry>, window: List<String>, today: String): Summary {
        val inWin = entries.filter { it.month in window && !it.ignored }
        val months = inWin.map { it.month }.distinct().size
        val spent = inWin.filter(::spending).sumOf { -it.kop }
        val avg = if (months == 0) 0 else (spent.toDouble() / months).roundToLong()
        val cur = today.take(7)
        val thisMonth = entries.filter { it.month == cur && spending(it) }.sumOf { -it.kop }
        val pct = if (avg > 0) Math.round((thisMonth - avg) * 100.0 / avg).toInt() else null
        val capital = inWin.filter { it.capital && it.kop < 0 && !it.transfer }.sumOf { -it.kop }
        val incomeAvg = if (months == 0) 0 else (inWin.filter(::income).sumOf { it.kop }.toDouble() / months).roundToLong()
        return Summary(avg, thisMonth, pct, capital, incomeAvg, months)
    }

    /** Average per month over the months with any data — the same denominator everywhere, so parts add up to the whole. */
    private fun per(entries: List<Entry>, months: List<String>, only: (Entry) -> Boolean = { true }, key: (Entry) -> String): Map<String, Long> {
        val inWin = entries.filter { it.month in months }
        val n = inWin.map { it.month }.distinct().size.coerceAtLeast(1)
        return inWin.filter { spending(it) && only(it) }.groupBy(key).mapValues { (_, l) -> (l.sumOf { -it.kop }.toDouble() / n).roundToLong() }
    }

    /** Average per month by group. */
    fun byGroup(entries: List<Entry>, months: List<String>): Map<String, Long> = per(entries, months) { it.group }
    /** [entries] — all of them (not only the group's): the average is over every month with data. */
    fun byCategory(entries: List<Entry>, group: String, months: List<String>): Map<String, Long> = per(entries, months, { it.group == group }) { it.category }
    fun bySource(entries: List<Entry>, months: List<String>): Map<String, Long> = per(entries, months) { it.source }

    /** A month's spending by group, for the bars. */
    fun monthGroups(entries: List<Entry>, month: String): Map<String, Long> =
        entries.filter { it.month == month && spending(it) }.groupBy { it.group }.mapValues { (_, l) -> l.sumOf { -it.kop } }

    fun biggest(entries: List<Entry>, month: String, n: Int = 10): List<Entry> = entries.filter { it.month == month && spending(it) }.sortedBy { it.kop }.take(n)

    /** Categories that cost more in [month] than their average over [months], biggest rise first. */
    fun grew(entries: List<Entry>, month: String, months: List<String>): List<Pair<String, Long>> {
        val avg = per(entries, months - month, key = { it.category })
        val now = entries.filter { it.month == month && spending(it) }.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { -it.kop } }
        return now.map { (c, v) -> c to v - (avg[c] ?: 0) }.filter { it.second > 0 }.sortedByDescending { it.second }
    }

    /** Months with data per bank — to tell how complete each source is. */
    fun coverage(k: Koshel): Map<Bank, Int> = k.ops.groupBy { it.source }.mapValues { (_, l) -> l.map { it.date.take(7) }.distinct().size }
}
