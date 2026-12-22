package ua.wristhub.core.money

/** A deal's sum: total in ₴ or in $ (or none — then the planned payments are the total) and its expected payments. */
data class Terms(val totalKop: Long?, val totalUsdCents: Long?, val planned: List<Planned>)

/** A payment made under a deal: ₴ always, $ when typed. */
data class Paid(val date: String, val kop: Long, val usdCents: Long?)

/**
 * A deal's payment schedule, whatever app it belongs to. Counted in the deal's own currency (a dollar deal in cents at
 * each payment's own rate, ₴ otherwise). Only the next payments need be planned: the unplanned head of the deal
 * (total − planned) is paid off first, then the planned ones, earliest first. Future dollars go at today's rate.
 */
class DealBook(rates: List<DayRate>, private val main: RateSource, private val today: String) {
    private val book = RateBook(rates)
    private val rate = book.today(main, today)

    /** What is still owed, ₴; null when a dollar deal cannot be converted (no rate today, or a payment with no rate) — never a made-up 0. */
    fun remaining(t: Terms, paid: List<Paid>): Long? {
        t.totalUsdCents?.let { total ->
            val p = paid.map { book.usd(it.date, it.kop, it.usdCents, main)?.cents ?: return null }.sum()
            val r = rate ?: return null
            return RateBook.kop((total - p).coerceAtLeast(0), r)
        }
        val total = t.totalKop ?: t.planned.sumOf { plannedKop(it) }
        return (total - paid.sumOf { it.kop }).coerceAtLeast(0)
    }

    /** Paid in full: nothing is owed and something was paid. */
    fun isClosed(t: Terms, paid: List<Paid>): Boolean = remaining(t, paid) == 0L && paid.isNotEmpty()

    private class Ledger(val inUsd: Boolean, val paid: Long, val left: Long?, val value: (Planned) -> Long, val toKop: (Long) -> Long)

    private fun ledger(t: Terms, paid: List<Paid>): Ledger {
        val r = rate
        if (t.totalUsdCents != null && r != null) {
            val p = paid.sumOf { e -> book.usd(e.date, e.kop, e.usdCents, main)?.cents ?: RateBook.cents(e.kop, r) }
            return Ledger(true, p, (t.totalUsdCents - p).coerceAtLeast(0), { x -> x.usdCents ?: RateBook.cents(x.kop ?: 0, r) }, { RateBook.kop(it, r) })
        }
        val total = t.totalKop ?: t.planned.sumOf { plannedKop(it) }
        val p = paid.sumOf { it.kop }
        return Ledger(false, p, if (t.totalUsdCents != null) null else (total - p).coerceAtLeast(0), { plannedKop(it) }, { it })
    }

    private fun openNative(t: Terms, l: Ledger): List<Pair<Planned, Long>> {
        val total = if (l.inUsd) t.totalUsdCents else t.totalKop
        val head = total?.let { (it - t.planned.sumOf(l.value)).coerceAtLeast(0) } ?: 0L
        var p = (l.paid - head).coerceAtLeast(0)
        return t.planned.sortedBy { it.date ?: "9999" }.mapNotNull { x ->
            val amount = l.value(x)
            val covered = minOf(p, amount); p -= covered
            (amount - covered).takeIf { it > 0 }?.let { x to it }
        }
    }

    /** Planned payments not yet covered by what was paid; each with its open part, ₴. */
    fun openPlanned(t: Terms, paid: List<Paid>): List<Pair<Planned, Long>> =
        ledger(t, paid).let { l -> openNative(t, l).map { (x, v) -> x to l.toKop(v) } }

    /** Open planned payments whose date has passed (today is still on time). */
    fun overdue(t: Terms, paid: List<Paid>): List<Pair<Planned, Long>> =
        openPlanned(t, paid).filter { (x, _) -> x.date != null && x.date < today }

    fun plannedKop(p: Planned): Long = p.kop ?: p.usdCents?.let { c -> rate?.let { RateBook.kop(c, it) } } ?: 0L

    /** When the dated payments do not add up to what is left (beyond 1 %). */
    fun warning(t: Terms, paid: List<Paid>): String? {
        if (t.planned.isEmpty()) return null
        remaining(t, paid) ?: return "курс долара невідомий — залишок не порахувати"
        val l = ledger(t, paid); val left = l.left ?: return null
        val planned = openNative(t, l).sumOf { it.second }
        if (kotlin.math.abs(planned - left) <= left / 100) return null
        fun f(v: Long) = if (l.inUsd) "$ ${MoneyInput.uah(v)}" else "${MoneyInput.uah(v)} ₴"
        return "заплановані платежі ${f(planned)}, а залишок ${f(left)}"
    }

    companion object {
        /** [old] replaced by [new] (added when [old] is null, removed when [new] is null); kept in date order. */
        fun withPayment(planned: List<Planned>, old: Planned?, new: Planned?): List<Planned> {
            val i = old?.let { planned.indexOf(it) } ?: -1
            val rest = if (i >= 0) planned.filterIndexed { j, _ -> j != i } else planned
            return (rest + listOfNotNull(new)).sortedBy { it.date ?: "9999" }
        }
    }
}
