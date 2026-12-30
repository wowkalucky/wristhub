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
    private val SENDER = Regex("фоп|\\bfop\\b|^від:|^зарплата")
    private val CASH = setOf(6010, 6011)
    private val FOP_WORD = Regex("фоп|\\bfop\\b")
    private val TAXISH = Regex("^\\*;1\\d\\d;|податок|єсв|єдиний внесок")
    private val FOP_OWN = Regex("продаж(а)? (usd|uah|eur|валют)|купівл[яі] валют|покупка (usd|uah|валют)|від продажу|от продажи|обмін валют|поповнення карт|пополнение карт|переказ власних|на власний рахунок|власних коштів|власного прибутку")
    /** Lower case with PrivatBank's Latin «i» read as the Ukrainian «і» («вiд продажу», «клiєнтiв»). */
    internal fun uk(s: String) = s.lowercase().replace('i', 'і')

    fun ids(k: Koshel): Set<String> {
        val out = mutableSetOf<String>()
        val own = k.accounts.filter { it.own }.map { it.id }.toSet()
        val ops = k.ops.sortedBy { it.time }
        val used = mutableSetOf<String>()
        // Incoming by amount: each outgoing looks only among incomings of the same sum (fast with thousands of operations).
        // Money that names its sender — the ФОП account above the cards, a salary, «Від: …» — is income, never one's own transfer.
        // …unless it left one's own FOP account: money moved from the business account to a card is one's own.
        val fop = k.accounts.filter { it.fop }.map { it.id }.toSet()
        val incoming = ops.filter { it.kop > 0 }.groupBy { it.kop }
        for (a in ops) {
            if (a.id in used || a.kop >= 0) continue
            // The FOP account pairs only its moves to a card that names the FOP (never a client's payment into it, never a tax out).
            val fromFop = a.accountId in fop
            if (fromFop && TAXISH.containsMatchIn(a.description.lowercase())) continue
            val b = incoming[-a.kop]?.filter { b -> b.id !in used && b.accountId != a.accountId && Math.abs(b.time - a.time) <= DAY &&
                (b.accountId !in fop || a.accountId in fop) &&
                (if (fromFop) SENDER.containsMatchIn(b.description.lowercase()) || (b.counterIban != null && b.counterIban in k.settings.myIbans) else !SENDER.containsMatchIn(b.description.lowercase())) &&
                (own.isEmpty() || (a.accountId in own && b.accountId in own)) }?.minByOrNull { Math.abs(it.time - a.time) }
            if (b != null) { used += a.id; used += b.id; out += a.id; out += b.id }
        }
        val names = k.settings.myNames.map { KClassify.norm(it) }.filter { it.isNotEmpty() }
        // PrivatBank says so itself: between own cards, and into one's savings.
        val ownCats = setOf("переказ на свою картку", "зарахування зі своєї картки", "заощадження")
        // Cash taken out of a dollar (or any foreign) card is the owner's cash savings, not spending.
        val foreign = k.accounts.filter { it.currency != 980 }.map { it.id }.toSet()
        // With one's own FOP account: a card inflow from «<own name> ФОП» is one's own money even when no outflow pairs it.
        val surnames = k.settings.myNames.mapNotNull { it.trim().split(' ').firstOrNull()?.lowercase()?.takeIf { s -> s.length >= 3 } }
        if (fop.isNotEmpty() && surnames.isNotEmpty()) for (o in ops) {
            val d = (o.description + " " + (o.counter ?: "")).lowercase()
            if (o.kop > 0 && o.accountId !in fop && FOP_WORD.containsMatchIn(d) && surnames.any { it in d }) out += o.id
        }
        for (o in ops) {
            // Inside the FOP account: currency sold or bought, money sent to one's own cards.
            if (o.accountId in fop && FOP_OWN.containsMatchIn(uk(o.description + " " + (o.counter ?: "")))) out += o.id
            if (o.accountId in foreign && (o.kop < 0 || (o.origAmount ?: 0L) < 0) && (o.bankCategory?.trim()?.lowercase() == "зняття готівки" || o.mcc in CASH)) out += o.id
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
