package ua.wristhub.core.koshel

import kotlin.math.abs
import kotlin.math.sign

/** Dollar-card operations come without hryvnias (PrivatBank's USD statement, Monobank's USD account): priced at НБУ of their day. */
object KFx {
    fun uah(k: Koshel, usdKop: (String, Long) -> Long?): Koshel {
        if (k.ops.none { need(it) }) return k
        return k.copy(ops = k.ops.map { op ->
            if (!need(op)) op else usdKop(op.date, abs(op.origAmount!!))?.let { op.copy(kop = it * op.origAmount.sign) } ?: op
        })
    }

    /** Days a НБУ rate is needed for: dollar operations without hryvnias, statements in dollars. */
    fun dates(k: Koshel): List<String> = (k.ops.filter { need(it) }.map { it.date } + k.statements.filter { it.currency == "USD" }.map { it.date }).distinct().sorted()

    internal fun need(op: BankOp) = op.kop == 0L && op.origCurrency == 840 && (op.origAmount ?: 0L) != 0L
}
