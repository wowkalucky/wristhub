package ua.wristhub.core.remonty

import java.time.LocalDate

/** What the owner types: sums and dates. */
object Input {
    /** «12 345,50» / «12345.5» → kopecks (or cents); null for empty, zero or garbage. */
    fun money(s: String): Long? = s.replace(" ", "").replace(' ', ' ').replace(" ", "").replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { Math.round(it * 100) }

    fun plain(k: Long): String = if (k % 100 == 0L) "${k / 100}" else "%d,%02d".format(k / 100, k % 100)

    /** Rooms typed one per line, «назва площа»; ids kept by position, so a renamed room keeps every link. */
    fun rooms(text: String, old: List<Room>, newId: () -> String): List<Room> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { i, line ->
            val a = line.substringAfterLast(' ', "").replace(',', '.').toDoubleOrNull()
            val name = if (a != null) line.substringBeforeLast(' ').trim() else line
            Room(old.getOrNull(i)?.id ?: newId(), name, a)
        }

    /** «01.03.2027» / «1.3.27» → "2027-03-01"; anything else → null. */
    fun date(s: String): String? {
        val p = s.trim().split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 } ?: return null
        val y = if (p[2] < 100) 2000 + p[2] else p[2]
        return try { LocalDate.of(y, p[1], p[0]).toString() } catch (e: Exception) { null }
    }
}
