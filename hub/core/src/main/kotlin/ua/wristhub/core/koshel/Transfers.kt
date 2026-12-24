package ua.wristhub.core.koshel

/**
 * Money moved between one's own accounts — neither spending nor income: the same amount with the opposite sign on
 * another own account within a day; a description that says so; a counterparty that is one of «my accounts» (name or
 * IBAN). A person's mark wins both ways.
 */
object KTransfers {
    private const val DAY = 86_400L
    // Own-card phrasing of Monobank and PrivatBank only — loose words like «з картки» also mean fees and other people's money.
    private val HINTS = listOf(Regex("переказ на свою"), Regex("на свою картку"), Regex("між своїми"),
        Regex("^(з|на) (чорн|біл|залізн|платинов|жовт|фоп)\\p{L}* картк"))

    fun ids(k: Koshel): Set<String> {
        val out = mutableSetOf<String>()
        val own = k.accounts.filter { it.own }.map { it.id }.toSet()
        val ops = k.ops.sortedBy { it.time }
        val used = mutableSetOf<String>()
        // Incoming by amount: each outgoing looks only among incomings of the same sum (fast with thousands of operations).
        val incoming = ops.filter { it.kop > 0 }.groupBy { it.kop }
        for (a in ops) {
            if (a.id in used || a.kop >= 0) continue
            val b = incoming[-a.kop]?.filter { b -> b.id !in used && b.accountId != a.accountId && Math.abs(b.time - a.time) <= DAY &&
                (own.isEmpty() || (a.accountId in own && b.accountId in own)) }?.minByOrNull { Math.abs(it.time - a.time) }
            if (b != null) { used += a.id; used += b.id; out += a.id; out += b.id }
        }
        val names = k.settings.myNames.map { KClassify.norm(it) }.filter { it.isNotEmpty() }
        // PrivatBank says so itself: between own cards, and into one's savings.
        val ownCats = setOf("переказ на свою картку", "зарахування зі своєї картки", "заощадження")
        for (o in ops) {
            if (o.bankCategory?.trim()?.lowercase() in ownCats) out += o.id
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
