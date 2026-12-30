package ua.wristhub.core.koshel

/**
 * How an accrual source's accruals came true: each accrual's gross minus what was withheld at once is expected; the
 * inflows the source's rules take (into the FOP account or straight to a card) realize them, the oldest first, in the
 * source's currency. What is left is still on the way; more than expected is said as surplus. Nothing is lost.
 */
object KAccruals {
    data class Row(val statementId: String, val date: String, val gross: Long, val withheld: Long, val expected: Long, val realized: Long) {
        val pending: Long get() = expected - realized
    }
    data class Result(val rows: List<Row>, val surplus: Long) { val pending: Long get() = rows.sumOf { it.pending } }

    /** [toSource]: hryvnias on a day → the source's currency (dollars at that day's rate); null — no rate. */
    fun realize(all: Koshel, sourceId: String, toSource: (String, Long) -> Long?): Result {
        val k = KSince.cut(all)
        val src = k.sources.firstOrNull { it.id == sourceId } ?: return Result(emptyList(), 0)
        val marks = k.marks.associateBy { it.opId }
        val own = KTransfers.ids(k)
        val paid = k.ops.filter { it.kop > 0 && it.id !in own && marks[it.id]?.transfer != true && marks[it.id]?.transit != true && KIncome.payer(k, it, marks[it.id])?.id == sourceId }
            .sortedBy { it.date }
            .mapNotNull { op -> if (src.currency == "UAH") op.kop else if (op.origCurrency == 840 && src.currency == "USD") Math.abs(op.origAmount!!) else toSource(op.date, op.kop) }
        var pool = paid.sum()
        val rows = k.statements.filter { it.sourceId == sourceId && it.currency == src.currency }.sortedBy { it.date }.map { s ->
            // Withheld by the source at once; lines the owner pays himself (a FOP's taxes) are not; compensations are paid on.
            val withheld = s.lines.filter { it.kind != LineKind.COMPENSATION && it.kind !in src.selfPaid }.sumOf { it.amount }
            val expected = (s.gross - withheld + s.lines.filter { it.kind == LineKind.COMPENSATION }.sumOf { it.amount }).coerceAtLeast(0)
            val r = minOf(expected, pool); pool -= r
            Row(s.id, s.date, s.gross, withheld, expected, r)
        }
        return Result(rows, pool)
    }
}
