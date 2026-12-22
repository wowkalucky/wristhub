package ua.wristhub.core.remonty

import ua.wristhub.core.money.MoneyInput

/** What the owner types: sums and dates. */
object Input {
    // Sums and dates are shared with «Колеса» (core/money); rooms are «Будови»' own.
    fun money(s: String): Long? = MoneyInput.money(s)
    fun amounts(uah: String, usd: String, course: Double?): MoneyInput.Amounts? = MoneyInput.amounts(uah, usd, course)
    fun oneCurrency(uah: String, usd: String): MoneyInput.OneSum? = MoneyInput.oneCurrency(uah, usd)
    fun plain(k: Long): String = MoneyInput.plain(k)
    fun date(s: String): String? = MoneyInput.date(s)

    /** Rooms typed one per line, «назва площа»; ids kept by position, so a renamed room keeps every link. */
    fun rooms(text: String, old: List<Room>, newId: () -> String): List<Room> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { i, line ->
            val a = line.substringAfterLast(' ', "").replace(',', '.').toDoubleOrNull()
            val name = if (a != null) line.substringBeforeLast(' ').trim() else line
            Room(old.getOrNull(i)?.id ?: newId(), name, a)
        }
}
