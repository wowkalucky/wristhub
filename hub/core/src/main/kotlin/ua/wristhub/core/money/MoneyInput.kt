package ua.wristhub.core.money

import java.time.LocalDate

/** What the owner types: sums and dates. */
object MoneyInput {
    /** «12 345,50» / «12345.5» → kopecks (or cents); null for empty, zero or garbage. */
    fun money(s: String): Long? = s.replace(" ", "").replace(' ', ' ').replace(" ", "").replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { Math.round(it * 100) }

    /** Like [money], but 0 is a sum too (a free service); empty or negative — null. */
    fun moneyOrZero(s: String): Long? = s.replace(" ", "").replace(' ', ' ').replace(" ", "").replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }?.let { Math.round(it * 100) }

    data class Amounts(val kop: Long, val usdCents: Long?)

    /**
     * What a record form holds: ₴ as typed; $ alone is priced at [course] (the day's) and keeps its own rate;
     * null when there is nothing to save (or only dollars and no course to price them).
     */
    fun amounts(uah: String, usd: String, course: Double?): Amounts? {
        val k = money(uah); val c = money(usd)
        if (k != null) return Amounts(k, c)
        if (c == null || course == null) return null
        return Amounts(RateBook.kop(c, course), c)
    }

    /** A sum in exactly one currency: [kop] or [usdCents]; both empty is allowed (nothing typed). */
    data class OneSum(val kop: Long?, val usdCents: Long?)

    /** ₴ and $ side by side — the filled one says the currency; null when both are filled. */
    fun oneCurrency(uah: String, usd: String): OneSum? {
        val k = money(uah); val c = money(usd)
        return if (k != null && c != null) null else OneSum(k, c)
    }

    fun plain(k: Long): String = if (k % 100 == 0L) "${k / 100}" else "%d,%02d".format(k / 100, k % 100)

    /** «01.03.2027» / «1.3.27» → "2027-03-01"; anything else → null. */
    fun date(s: String): String? {
        val p = s.trim().split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 } ?: return null
        val y = if (p[2] < 100) 2000 + p[2] else p[2]
        return try { LocalDate.of(y, p[1], p[0]).toString() } catch (e: Exception) { null }
    }

    /** «12 345» — whole hryvnias (or dollars) with a space between thousands, rounded — never cut: 99,99 is 100. */
    fun uah(kop: Long): String = "%,d".format(Math.round(Math.abs(kop) / 100.0) * java.lang.Long.signum(kop)).replace(',', ' ')
}
