package ua.wristhub.core.oseli

/** Facts of «Оселі»: money that moved, attached to a home's type; old charges count only as history before them. */
object OFacts {
    /** Every fact, and old charges of a type in months before that type's first fact. */
    fun counted(o: Oseli): List<Charge> {
        val first = o.charges.filter { it.isFact }.groupBy { it.typeId }.mapValues { (_, l) -> l.minOf { it.month } }
        return o.charges.filter { c -> c.isFact || first[c.typeId]?.let { c.month < it } ?: true }
    }
}
