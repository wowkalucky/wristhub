package ua.wristhub.core.koshel

import java.time.LocalDate

/**
 * Cash records refine cash withdrawn: each, in date order, takes from the nearest earlier withdrawal still not refined (up
 * to [DAYS] days before it), then the next nearest. The part taken becomes an entry of the record's category on the
 * withdrawal's date — the money was spent when withdrawn, so a month's total never moves. What no withdrawal covers came
 * from the cash pocket: spending on the record's own date ([Refined.fromPocket]).
 */
object KCash {
    const val DAYS = 60L

    data class Refined(val entries: List<Entry>, val fromPocket: List<Entry>)

    private fun withdrawal(e: Entry) = e.category == "cash.withdraw" && e.kind == EntryKind.NORMAL && e.kop < 0 && !e.transfer && !e.ignored && !e.capital

    fun refine(entries: List<Entry>, cash: List<AppRecord>): Refined {
        if (cash.isEmpty()) return Refined(entries, emptyList())
        val left = entries.filter(::withdrawal).associateTo(HashMap()) { it.id to -it.kop }
        val byDate = entries.filter(::withdrawal).sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
        val parts = ArrayList<Entry>(); val pocket = ArrayList<Entry>()
        for (r in cash.sortedWith(compareBy({ it.date }, { it.ref }))) {
            val from = LocalDate.parse(r.date).minusDays(DAYS).toString()
            var need = r.kop
            for (w in byDate) {
                if (need <= 0) break
                if (w.date > r.date || w.date < from) continue
                val have = left.getValue(w.id).takeIf { it > 0 } ?: continue
                val take = minOf(have, need)
                left[w.id] = have - take; need -= take
                parts += Entry("${r.ref}@${w.id}", w.month, w.date, -take, r.category, r.category.substringBefore('.'), r.app, r.capital, false, r.title)
            }
            if (need > 0) pocket += Entry(r.ref, r.date.take(7), r.date, -need, r.category, r.category.substringBefore('.'), r.app, r.capital, false, r.title)
        }
        val kept = entries.mapNotNull { e -> val l = left[e.id] ?: return@mapNotNull e; if (l > 0) e.copy(kop = -l) else null }
        return Refined(kept + parts + pocket, pocket)
    }
}
