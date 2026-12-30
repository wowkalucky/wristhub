package ua.wristhub.core.koshel

/** A spending record of «Колеса», «Будови» or «Оселі» as «Кошелі» see it; [kop] > 0; [monthOnly] — only its month is known. */
data class AppRecord(val ref: String, val app: String, val date: String, val monthOnly: Boolean, val kop: Long,
                     val category: String, val title: String, val capital: Boolean,
                     /** «Оселі»: the ref of the month-together record this charge belongs to. */ val group: String? = null,
                     /** «Чим оплачено»; null — not said. */ val pay: ua.wristhub.core.money.Pay? = null,
                     /** Money coming in (a sale): pairs only with an inflow and is never spending. */ val inflow: Boolean = false)

/**
 * The category of a bank operation: a person's correction → a learned rule for its counterparty/description → the
 * paired app record → the merchant code → words of the description → «Інше» (an income — «Інші доходи»).
 */
object KClassify {
    /** Lower case, no digits or punctuation, single spaces: «Сільпо #123  Київ» → «сільпо київ». */
    fun norm(s: String): String = s.lowercase().replace(NOT_LETTERS, " ").replace(SPACES, " ").trim()
    // Compiled once: they were compiled twice for every operation.
    private val NOT_LETTERS = Regex("[^\\p{L}\\s'’-]")
    private val SPACES = Regex("\\s+")

    private fun key(op: BankOp) = norm(op.counter?.takeIf { it.isNotBlank() } ?: op.description)

    fun category(k: Koshel, op: BankOp, linked: AppRecord?): String {
        k.marks.firstOrNull { it.opId == op.id }?.category?.let { return it }
        val key = key(op)
        k.rules.firstOrNull { it.match == key }?.let { return it.category }
        linked?.let { return it.category }
        KCats.market(op.description)?.let { return it }
        if (op.kop < 0 && KCats.foundation(op.description + " " + (op.counter ?: ""))) return "army.help"
        // Money taken out of one's own jar is one's own money coming back.
        if (PAYOUT.containsMatchIn(op.description.trim())) return "transfer.own"
        // Topping up one's own jar is saving (between own money); anyone else's jar is a donation.
        jar(op.description)?.let { return if (it in ownJars(k)) "transfer.own" else if (KCats.military(it)) "army.help" else "good.deeds" }
        // A tax payment by its budget code or name (a FOP pays single tax and the social contribution so).
        if (op.kop < 0 && (TAX.containsMatchIn(KTransfers.uk(op.description)) || TREASURY.containsMatchIn(KTransfers.uk(op.counter ?: "")))) return "tax.all"
        op.mcc?.let { KCats.fromMcc(it) }?.let { return it }
        KCats.fromBank(op.bankCategory)?.let { c ->
            val text = op.description + " " + (op.counter ?: "")
            return when {
                c == "good.deeds" && KCats.military(text) -> "army.help"
                op.bankCategory?.trim()?.lowercase() == "страхування" -> KCats.insurance(text)
                else -> c
            }
        }
        KCats.fromText(op.description + " " + (op.counter ?: ""))?.let { return it }
        return if (op.kop > 0) "income.other" else "other.other"
    }

    private val TAX = Regex("^\\*;1\\d\\d;|податок|єдиного податку|(^|[^\\p{L}])єсв([^\\p{L}]|$)|єдиний внесок|військовий збір|^(єп|вз) за \\d квартал")
    /** The state treasury (ДКСУ and its regional offices) takes only taxes and duties. */
    private val TREASURY = Regex("(^|[^\\p{L}])(г?у?дксу|казначейств)")
    private val TOP_UP = Regex("^поповнення «(.+)»", RegexOption.IGNORE_CASE)
    private val PAYOUT = Regex("^виплата банки «(.+)»", RegexOption.IGNORE_CASE)
    private fun jar(d: String) = TOP_UP.find(d.trim())?.groupValues?.get(1)?.trim()?.lowercase()

    // Own Monobank jars: the ones the bank returns as the owner's and the ones paid out to the owner. Cached per data set.
    @Volatile private var jarsOf: Triple<List<BankOp>, List<Jar>, Set<String>>? = null
    private fun ownJars(k: Koshel): Set<String> {
        jarsOf?.let { if (it.first === k.ops && it.second === k.jars) return it.third }
        val s = k.ops.mapNotNull { PAYOUT.find(it.description.trim())?.groupValues?.get(1)?.lowercase() }.toSet() + k.jars.map { it.title.trim().lowercase() }
        jarsOf = Triple(k.ops, k.jars, s)
        return s
    }

    /** A person put [op] into [category]; [forAll] — every operation of the same counterparty/description too. */
    fun learn(k: Koshel, op: BankOp, category: String, forAll: Boolean): Koshel {
        val mark = (k.marks.firstOrNull { it.opId == op.id } ?: OpMark(op.id)).copy(category = category)
        val marks = k.marks.filter { it.opId != op.id } + mark
        val rules = if (forAll) k.rules.filter { it.match != key(op) } + Rule(key(op), category) else k.rules
        return k.copy(marks = marks, rules = rules)
    }
}
