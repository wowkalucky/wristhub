package ua.wristhub.core.koshel

/**
 * Money moved between one's own accounts — neither spending nor income: the same amount with the opposite sign on
 * another own account within a day; a description that says so; a counterparty that is one of «my accounts» (name or
 * IBAN). A person's mark wins both ways.
 */
object KTransfers {
    private const val DAY = 86_400L
    private val HINTS = listOf(Regex("переказ на сво"), Regex("з .{0,20}картки"), Regex("між своїми"), Regex("поповнення .{0,30} з "), Regex("на свою картку"))

    fun ids(k: Koshel): Set<String> {
        val out = mutableSetOf<String>()
        val own = k.accounts.filter { it.own }.map { it.id }.toSet()
        val ops = k.ops.sortedBy { it.time }
        val used = mutableSetOf<String>()
        for (a in ops) {
            if (a.id in used || a.kop >= 0) continue
            val b = ops.firstOrNull { b -> b.id !in used && b.id != a.id && b.accountId != a.accountId && b.kop == -a.kop &&
                Math.abs(b.time - a.time) <= DAY && (own.isEmpty() || (a.accountId in own && b.accountId in own)) }
            if (b != null) { used += a.id; used += b.id; out += a.id; out += b.id }
        }
        val names = k.settings.myNames.map { KClassify.norm(it) }.filter { it.isNotEmpty() }
        for (o in ops) {
            val d = o.description.lowercase()
            if (HINTS.any { it.containsMatchIn(d) }) out += o.id
            if (o.counterIban != null && o.counterIban in k.settings.myIbans) out += o.id
            val c = o.counter?.let { KClassify.norm(it) }
            if (c != null && names.any { it == c }) out += o.id
        }
        k.marks.forEach { m -> when (m.transfer) { true -> out += m.opId; false -> out -= m.opId; null -> {} } }
        return out
    }
}
