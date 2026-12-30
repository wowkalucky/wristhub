package ua.wristhub.core.koshel

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToLong

/** One line of the cost of living: a bank operation (refined by its app record), an unpaired app record or a manual one. */
/** [KLife.analyse]: the entries and the pairing behind them. */
data class Life(val entries: List<Entry>, val pairing: Pairing,
                /** Cash records no withdrawal covered: spent from the cash pocket. */ val fromPocket: List<Entry> = emptyList())

data class Entry(val id: String, val month: String, val date: String, val kop: Long, val category: String, val group: String,
                 val source: String, val capital: Boolean, val transfer: Boolean, val title: String, val ignored: Boolean = false,
                 val kind: EntryKind = EntryKind.NORMAL, val sourceId: String? = null)

/** NORMAL — as its sign says; REDUCTION — a compensation that lowers its category's spending; PAYOUT — money of an income source
 * reaching a card (its income is the statement); NO_RATE — a statement line with no rate for its day, left out of every sum. */
enum class EntryKind { NORMAL, REDUCTION, PAYOUT, NO_RATE }

/** Currency [currency] amount [minor] on [date] → kopiyky; null without a rate. */
typealias Fx = (currency: String, date: String, minor: Long) -> Long?

/**
 * The cost of living: spending without own transfers, capital and ignored operations, over the 12 full months before
 * the current one; months «with data» — months with any entry. Incomes apart.
 */
object KLife {
    /** Groups an inflow can belong to without being a refund. */
    private val NOT_REFUND = setOf("income", "transfer", "people", "cash")
    /** The inflow came from a shop: its merchant code or the bank's category is a spending one (an insurance payout is not a refund). */
    private fun shopEvidence(op: BankOp): Boolean {
        fun spending(c: String?) = c != null && c.substringBefore('.') !in NOT_REFUND && c != "other.other"
        return spending(op.mcc?.let { KCats.fromMcc(it) }) ||
            (op.bankCategory?.trim()?.lowercase() != "страхування" && spending(KCats.fromBank(op.bankCategory)))
    }
    private val UAH_ONLY: Fx = { c, _, m -> if (c == "UAH") m else null }

    fun entries(k: Koshel, records: List<AppRecord>, today: String, fx: Fx = UAH_ONLY): List<Entry> = analyse(k, records, today, fx).entries

    /** Entries and the pairing they came from, in one pass (screens need both; each is not cheap over thousands of operations). */
    fun analyse(all: Koshel, records: List<AppRecord>, today: String, fx: Fx = UAH_ONLY): Life {
        val k = KSince.cut(all)
        val transfers = KTransfers.ids(k)
        val pairing = KPairs.pair(k, records, today, transfers)
        val marks = k.marks.associateBy { it.opId }
        val opIds = k.ops.mapTo(HashSet()) { it.id }
        val bank = k.ops.map { op ->
            val linked = pairing.byOp[op.id]
            val cat = KClassify.category(k, op, linked)
            val mark = marks[op.id]
            // The owner's mark is last: a jar top-up taken as own can still be said not to be.
            val transfer = mark?.transfer ?: (op.id in transfers || cat.startsWith("transfer.own"))
            // Money of an income source reaching a card: its income is the statement, this is only the way it came.
            // Not when it is one's own money moving (from the FOP account to a card): that is no second payout.
            // A source's rules beat an income category on the operation; the owner's own source or transfer mark beats both.
            // Money that only passed through realizes no source and is no income of one.
            val src = if (op.kop > 0 && !transfer && mark?.transfer == null && mark?.transit != true && (mark?.category == null || mark.category.startsWith("income.") || mark.source != null))
                KIncome.sourceOf(k, op, mark) else null
            val payer = src?.takeIf { KIncome.mode(k, it) == SourceMode.ACCRUALS }
            val receipt = src?.takeIf { payer == null }
            val pocket = op.kop < 0 && mark?.pocket != null
            // Money that only passed through, and what paid it on: out of income and spending, still visible.
            val transit = (op.kop > 0 && mark?.transit == true) || (op.kop < 0 && mark?.transitFor?.let { marks[it]?.transit == true && it in opIds } == true)
            val shown = if (transit) "transfer.transit" else if (pocket) "cash.pocket" else if (payer != null) "transfer.payout" else if (transfer) "transfer.own" else cat
            // An inflow in a spending category is a refund: it lowers that category, it is not income.
            // Only on evidence — the shop's own code or bank category, or the owner's word; a sale (capital) never.
            val capital = mark?.capital ?: (linked?.capital ?: false)
            val refund = op.kop > 0 && !transit && !transfer && src == null && !capital && shown.substringBefore('.') !in NOT_REFUND && (mark?.category != null || shopEvidence(op))
            Entry(op.id, op.date.take(7), op.date, op.kop, shown, shown.substringBefore('.'), op.source.name.lowercase(),
                capital, transfer || payer != null || pocket || transit, linked?.title ?: (op.counter?.takeIf { it.isNotBlank() } ?: op.description),
                mark?.ignored == true, if (KFx.need(op)) EntryKind.NO_RATE else if (payer != null) EntryKind.PAYOUT else if (refund) EntryKind.REDUCTION else EntryKind.NORMAL, (payer ?: receipt)?.id)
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
        val manual = k.manual.map { m -> Entry("manual:${m.id}", m.date.take(7), m.date, m.kop, m.category, m.category.substringBefore('.'), "manual", m.capital, false,
            m.note.ifEmpty { KCats.byId(m.category)?.name ?: m.category }, sourceId = m.sourceId) }
        val cash = KCash.refine(split, pairing.cash)
        return Life(cash.entries + apps + manual + statements(k, fx), pairing, cash.fromPocket)
    }

    /** A statement: its gross is income, its deductions are spending in their categories, its compensations lower spending. */
    private fun statements(k: Koshel, fx: Fx): List<Entry> {
        val names = k.sources.associate { it.id to it.name }
        // A source counted by its receipts has no accrual income: its inflows are its income.
        val receipts = k.sources.filter { KIncome.mode(k, it) == SourceMode.RECEIPTS }.map { it.id }.toSet()
        val selfPaid = k.sources.associate { it.id to it.selfPaid }
        return k.statements.filter { it.sourceId !in receipts }.flatMap { st ->
            val mine = selfPaid[st.sourceId].orEmpty()
            val name = names[st.sourceId] ?: "Джерело"
            val conv = (listOf(st.gross) + st.lines.map { it.amount }).map { fx(st.currency, st.date, it) }
            val noRate = conv.any { it == null }
            fun entry(i: String, kop: Long?, cat: String, title: String, kind: EntryKind) = Entry("st:${st.sourceId}:${st.id}$i", st.date.take(7), st.date,
                if (noRate) 0 else kop!!, cat, cat.substringBefore('.'), "income", false, false, title, false, if (noRate) EntryKind.NO_RATE else kind, st.sourceId)
            // A line the owner pays himself (a FOP's taxes) is no spending here: its payment from the account is.
            listOf(entry("", conv[0], "income.source", name, EntryKind.NORMAL)) + st.lines.mapIndexedNotNull { i, l ->
                val kop = conv[i + 1]
                if (l.kind in mine) return@mapIndexedNotNull null
                when (l.kind) {
                    LineKind.COMPENSATION -> entry("~$i", kop, l.category ?: "health.sport", "$name · ${l.label}", EntryKind.REDUCTION)
                    else -> entry("~$i", kop?.let { -it }, when (l.kind) {
                        LineKind.TAX -> "tax.all"; LineKind.ARMY -> "army.help"; LineKind.GOOD -> "good.deeds"; else -> l.category ?: "other.other"
                    }, "$name · ${l.label}", EntryKind.NORMAL)
                }
            }
        }
    }

    fun window(today: String): List<String> { val cur = YearMonth.from(LocalDate.parse(today)); return (12L downTo 1L).map { cur.minusMonths(it).toString() } }

    internal fun spending(e: Entry) = e.kind == EntryKind.NORMAL && e.kop < 0 && !e.transfer && !e.capital && !e.ignored && e.group != "income"
    internal fun income(e: Entry) = e.kind == EntryKind.NORMAL && e.kop > 0 && !e.transfer && !e.capital && !e.ignored
    /** What an entry adds to spending: a cost, a compensation (negative), else nothing. */
    internal fun cost(e: Entry): Long = when { spending(e) -> -e.kop; e.kind == EntryKind.REDUCTION && !e.ignored && !e.capital -> -e.kop; else -> 0 }
    internal fun data(e: Entry) = e.kind != EntryKind.NO_RATE
    /** Months «with data» for spending: statements alone do not make a month (bank history may be shorter than statements). */
    internal fun spendData(e: Entry) = data(e) && e.source != "income"
    private fun net(l: List<Entry>, key: (Entry) -> String): Map<String, Long> =
        l.filter { cost(it) != 0L }.groupBy(key).mapValues { (_, g) -> g.sumOf(::cost) }.filterValues { it > 0 }

    /** [capitalYear] — capital spent, [capitalIn] — capital back (a sale); [grossYear] — the cost of living plus capital net, over the window. */
    data class Summary(val avg: Long, val thisMonth: Long, val vsAvgPct: Int?, val capitalYear: Long, val incomeAvg: Long, val months: Int,
                       val capitalIn: Long = 0, val grossYear: Long = 0)

    fun summary(entries: List<Entry>, window: List<String>, today: String): Summary {
        val inWin = entries.filter { it.month in window && !it.ignored && data(it) }
        val months = span(inWin, window)
        val incomeMonths = inWin.minOfOrNull { it.month }?.let { f -> window.count { it >= f } } ?: 0
        val spent = inWin.sumOf(::cost).coerceAtLeast(0)
        val avg = if (spent == 0L) 0 else (spent.toDouble() / months.coerceAtLeast(1)).roundToLong()
        val cur = today.take(7)
        val thisMonth = entries.filter { it.month == cur }.sumOf(::cost).coerceAtLeast(0)
        val pct = if (avg > 0) Math.round((thisMonth - avg) * 100.0 / avg).toInt() else null
        val capital = inWin.filter { it.capital && it.kop < 0 && !it.transfer }.sumOf { -it.kop }
        val incomeAvg = if (incomeMonths == 0) 0 else (inWin.filter(::income).sumOf { it.kop }.toDouble() / incomeMonths).roundToLong()
        val capitalIn = inWin.filter { it.capital && it.kop > 0 && !it.transfer }.sumOf { it.kop }
        return Summary(avg, thisMonth, pct, capital, incomeAvg, months, capitalIn, spent + capital - capitalIn)
    }

    /** Months an average divides by: from the first month with spending data among [months] to the last — an empty month inside is zero. */
    private fun span(inWin: List<Entry>, months: List<String>): Int {
        val first = inWin.filter(::spendData).minOfOrNull { it.month } ?: return 0
        return months.count { it >= first }
    }

    /** Average per month over the months with any data — the same denominator everywhere, so parts add up to the whole. */
    private fun per(entries: List<Entry>, months: List<String>, only: (Entry) -> Boolean = { true }, key: (Entry) -> String): Map<String, Long> {
        val inWin = entries.filter { it.month in months && data(it) }
        val n = span(inWin, months).coerceAtLeast(1)
        return net(inWin.filter(only), key).mapValues { (_, v) -> (v.toDouble() / n).roundToLong() }
    }

    /** Average per month by group. */
    fun byGroup(entries: List<Entry>, months: List<String>): Map<String, Long> = per(entries, months) { it.group }
    /** [entries] — all of them (not only the group's): the average is over every month with data. */
    fun byCategory(entries: List<Entry>, group: String, months: List<String>): Map<String, Long> = per(entries, months, { it.group == group }) { it.category }
    fun bySource(entries: List<Entry>, months: List<String>): Map<String, Long> = per(entries, months) { it.source }

    /** A month's spending by group, for the bars. */
    fun monthGroups(entries: List<Entry>, month: String): Map<String, Long> =
        net(entries.filter { it.month == month }) { it.group }

    fun biggest(entries: List<Entry>, month: String, n: Int = 10): List<Entry> = entries.filter { it.month == month && spending(it) }.sortedBy { it.kop }.take(n)

    /** Categories that cost more in [month] than their average over [months], biggest rise first. */
    fun grew(entries: List<Entry>, month: String, months: List<String>): List<Pair<String, Long>> {
        val avg = per(entries, months - month, key = { it.category })
        val now = net(entries.filter { it.month == month }) { it.category }
        return now.map { (c, v) -> c to v - (avg[c] ?: 0) }.filter { it.second > 0 }.sortedByDescending { it.second }
    }

    /** Months with data per bank — to tell how complete each source is. */
    fun coverage(k: Koshel): Map<Bank, Int> = k.ops.groupBy { it.source }.mapValues { (_, l) -> l.map { it.date.take(7) }.distinct().size }

    /** Years with any data, newest first. */
    fun years(entries: List<Entry>): List<Int> = entries.filter(::spendData).map { it.month.take(4).toInt() }.distinct().sortedDescending()

    /** Spending of what [only] keeps, year by year (newest first); the average is over the year's months with any data. */
    fun byYear(entries: List<Entry>, today: String? = null, only: (Entry) -> Boolean): List<YearRow> = years(entries).mapNotNull { y ->
        // Full months only (today's is in progress), counted like every average: from the first with data, empty ones zero.
        val ms = (1..12).map { "%d-%02d".format(y, it) }.filter { today == null || it < today.take(7) }
        val inYear = entries.filter { it.month in ms && data(it) && !it.ignored }
        val months = span(inYear, ms)
        val total = inYear.filter(only).sumOf(::cost).coerceAtLeast(0)
        if (total == 0L) null else YearRow(y, total, months, if (months == 0) 0 else Math.round(total.toDouble() / months))
    }

    /** Who took the most in [months] among what [only] keeps. */
    fun topTitles(entries: List<Entry>, months: List<String>, n: Int, only: (Entry) -> Boolean): List<Pair<String, Long>> =
        entries.filter { it.month in months && only(it) && cost(it) != 0L }.groupBy { plainTitle(it.title) }.mapValues { (_, l) -> l.sumOf(::cost) }
            .filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }

    /** «KOLO, ID платежу: 2556130711» → «KOLO»: payment numbers would split one payee into many. */
    private val PAY_ID = Regex(""",?\s*(ID платежу|ID|№)\s*:?\s*\d+.*$|\s+\d{5,}$""", RegexOption.IGNORE_CASE)
    private fun plainTitle(t: String) = t.replace(PAY_ID, "").trim().ifEmpty { t }

    internal fun isIncome(e: Entry) = income(e)
    internal fun hasData(e: Entry) = data(e)
}
