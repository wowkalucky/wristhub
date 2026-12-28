package ua.wristhub.core.oseli

/** Facts of «Оселі»: money that moved, attached to a home's type; old charges count only as history before them. */
object OFacts {
    /**
     * Every fact, and old charges that are history: before the cut-over (the month old charges were turned into facts;
     * before that — the type's first fact) and in a month the type has no fact of its own.
     */
    fun counted(o: Oseli): List<Charge> {
        val facts = o.charges.filter { it.isFact }
        val factMonths = facts.map { it.typeId to it.month }.toSet()
        val first = facts.groupBy { it.typeId }.mapValues { (_, l) -> l.minOf { it.month } }
        val cut = o.factsOn?.take(7)
        return o.charges.filter { c ->
            c.isFact || ((cut ?: first[c.typeId])?.let { c.month < it } ?: true) && (c.typeId to c.month) !in factMonths
        }
    }
}
