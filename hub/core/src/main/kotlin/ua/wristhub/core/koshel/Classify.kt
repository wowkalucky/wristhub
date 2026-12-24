package ua.wristhub.core.koshel

/** A spending record of «Колеса», «Будови» or «Оселі» as «Кошелі» see it; [kop] > 0; [monthOnly] — only its month is known. */
data class AppRecord(val ref: String, val app: String, val date: String, val monthOnly: Boolean, val kop: Long,
                     val category: String, val title: String, val capital: Boolean,
                     /** «Оселі»: the ref of the month-together record this charge belongs to. */ val group: String? = null)

/**
 * The category of a bank operation: a person's correction → a learned rule for its counterparty/description → the
 * paired app record → the merchant code → words of the description → «Інше» (an income — «Інші доходи»).
 */
object KClassify {
    /** Lower case, no digits or punctuation, single spaces: «Сільпо #123  Київ» → «сільпо київ». */
    fun norm(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\s'’-]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun key(op: BankOp) = norm(op.counter?.takeIf { it.isNotBlank() } ?: op.description)

    fun category(k: Koshel, op: BankOp, linked: AppRecord?): String {
        k.marks.firstOrNull { it.opId == op.id }?.category?.let { return it }
        val key = key(op)
        k.rules.firstOrNull { it.match == key }?.let { return it.category }
        linked?.let { return it.category }
        op.mcc?.let { KCats.fromMcc(it) }?.let { return it }
        KCats.fromBank(op.bankCategory)?.let { return it }
        KCats.fromText(op.description + " " + (op.counter ?: ""))?.let { return it }
        return if (op.kop > 0) "income.other" else "other.other"
    }

    /** A person put [op] into [category]; [forAll] — every operation of the same counterparty/description too. */
    fun learn(k: Koshel, op: BankOp, category: String, forAll: Boolean): Koshel {
        val mark = (k.marks.firstOrNull { it.opId == op.id } ?: OpMark(op.id)).copy(category = category)
        val marks = k.marks.filter { it.opId != op.id } + mark
        val rules = if (forAll) k.rules.filter { it.match != key(op) } + Rule(key(op), category) else k.rules
        return k.copy(marks = marks, rules = rules)
    }
}
