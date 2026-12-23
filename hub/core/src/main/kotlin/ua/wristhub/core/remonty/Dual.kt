package ua.wristhub.core.remonty

/** «Подвійний облік у USD» in «Будови»: off by default (hryvnias only); on by itself where dollars were already entered. */
object Dual {
    fun on(r: Remonty): Boolean = r.usd ?: has(r)

    /** Any dollar typed in: an expense, a deal's sum or a planned payment. */
    fun has(r: Remonty): Boolean = r.expenses.any { it.usdCents != null } ||
        r.deals.any { d -> d.totalUsdCents != null || d.planned.any { it.usdCents != null } }
}
