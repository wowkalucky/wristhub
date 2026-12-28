package ua.wristhub.core.koshel

/**
 * A capital decision lives on the operation: an operation paired with a capital record (a purchase, a start-up stage)
 * gets an automatic capital mark, so switching that app off never turns capital into running cost. The mark goes when
 * its record is no longer capital; the owner's own marks are never touched.
 */
object KCapital {
    private fun empty(m: OpMark) = m.category == null && m.transfer == null && m.capital == null && !m.ignored && m.pocket == null

    fun sync(k: Koshel, pairing: Pairing): Koshel {
        val marks = k.marks.associateBy { it.opId }
        val changed = LinkedHashMap<String, OpMark?>()
        for ((opId, r) in pairing.byOp) {
            val m = marks[opId]
            if (m?.capital != null && m.capitalRef == null) continue
            if (r.capital && (m?.capital != true || m.capitalRef != r.ref)) changed[opId] = (m ?: OpMark(opId)).copy(capital = true, capitalRef = r.ref)
            else if (!r.capital && m?.capitalRef != null) changed[opId] = m.copy(capital = null, capitalRef = null).takeIf { !empty(it) }
        }
        if (changed.isEmpty()) return k
        return k.copy(marks = k.marks.filter { it.opId !in changed } + changed.values.filterNotNull())
    }
}
