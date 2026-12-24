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

    private fun need(op: BankOp) = op.kop == 0L && op.origCurrency == 840 && (op.origAmount ?: 0L) != 0L
}
