package ua.wristhub.core

/** Settings lists the owner drags into order (objects, homes, vehicles): their order is the order of the tabs. */
object Reorder {
    /** The item at [from] moved to [index] (clamped); [items] itself when nothing moves. */
    fun <T> moveTo(items: List<T>, from: Int, index: Int): List<T> {
        if (from !in items.indices) return items
        val j = index.coerceIn(0, items.size - 1)
        if (from == j) return items
        return items.toMutableList().apply { add(j, removeAt(from)) }
    }
}
