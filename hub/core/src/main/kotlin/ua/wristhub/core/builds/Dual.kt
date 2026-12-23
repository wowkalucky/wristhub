package ua.wristhub.core.builds

/** «Подвійний облік у USD» in «Будови»: off by default (hryvnias only); on by itself where dollars were already entered. */
object Dual {
    fun on(r: Builds): Boolean = r.usd ?: has(r)

    /** Any dollar typed in: an expense, a deal's sum or a planned payment. */
    fun has(r: Builds): Boolean = r.expenses.any { it.usdCents != null } ||
        r.deals.any { d -> d.totalUsdCents != null || d.planned.any { it.usdCents != null } }
}
