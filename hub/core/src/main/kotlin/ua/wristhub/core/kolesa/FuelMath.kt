package ua.wristhub.core.kolesa

/**
 * A refuel or charge: sum, price per unit and quantity — the owner types any two, the third follows. The one computed is
 * the field not among the two touched last, so correcting a typed value never overwrites what was just entered.
 */
object FuelMath {
    enum class Field { SUM, PRICE, QTY }

    fun sum(priceKop: Long, qty: Double): Long = Math.round(priceKop * qty)
    fun price(sumKop: Long, qty: Double): Long? = if (qty > 0) Math.round(sumKop / qty) else null
    fun qty(sumKop: Long, priceKop: Long): Double? = if (priceKop > 0) Math.round(sumKop.toDouble() / priceKop * 100) / 100.0 else null

    /** [order] with [f] moved to the end (most recent). */
    fun touch(order: List<Field>, f: Field): List<Field> = order.filter { it != f } + f

    /** The field to compute once two were touched: the one outside the last two; null before that. */
    fun toCompute(order: List<Field>): Field? = if (order.size < 2) null else Field.values().first { it !in order.takeLast(2) }
}
