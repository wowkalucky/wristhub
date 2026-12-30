package ua.wristhub.core.koshel

import kotlin.math.abs
import kotlin.math.sign

/**
 * Dollar- and euro-card operations come without hryvnias (PrivatBank's USD statement, Monobank's USD / EUR account):
 * priced at НБУ of their day for their currency.
 */
object KFx {
    /** Currencies priced here: dollar and euro. */
    val PRICED = setOf(840, 978)

    /** [kop]: (currency code, day, minor units) → kopiyky at that day's НБУ; null — no rate. */
    fun uah(k: Koshel, kop: (Int, String, Long) -> Long?): Koshel {
        if (k.ops.none { need(it) }) return k
        return k.copy(ops = k.ops.map { op ->
            if (!need(op)) op else kop(op.origCurrency!!, op.date, abs(op.origAmount!!))?.let { op.copy(kop = it * op.origAmount.sign) } ?: op
        })
    }

    /** Days a НБУ rate of [currency] is needed for: operations in it without hryvnias, statements in dollars. */
    fun dates(k: Koshel, currency: Int = 840): List<String> = (k.ops.filter { need(it) && it.origCurrency == currency }.map { it.date } +
        (if (currency == 840) k.statements.filter { it.currency == "USD" }.map { it.date } else emptyList())).distinct().sorted()

    internal fun need(op: BankOp) = op.kop == 0L && op.origCurrency in PRICED && (op.origAmount ?: 0L) != 0L
}
