package ua.wristhub.core.kolesa

import ua.wristhub.core.koshel.AppRecord
import ua.wristhub.core.koshel.KClassify
import ua.wristhub.core.koshel.KPairs
import ua.wristhub.core.koshel.Koshel
import ua.wristhub.core.koshel.Link

/** A «Кошелі» operation that looks like a vehicle's spending with no «Колеса» record: [kop] > 0, [catId] — the record's category. */
data class InboxOp(val opId: String, val date: String, val kop: Long, val title: String, val catId: String)

/** «З Кошелів»: transport spending the bank saw and «Колеса» did not — one tap makes it a record, linked so nothing doubles. */
object KolesaInbox {
    val CATEGORIES = setOf("transport.fuel", "transport.use", "transport.service", "transport.mandatory", "transport.credit")

    private val WASH = listOf("wash", "мийк", "мойк", "автомий")
    private val PARTS = listOf("avtomars", "автомарс", "exist.ua", "autodoc", "запчаст", "автомагаз", "склоомив")
    private val INSURANCE = listOf("pzu", "пзу", "осаго", "osago", "автоцив", "assurance", "страх")

    /** The record's category: by the name first (a car wash, a parts shop, an insurer), else by the «Кошелі» category. */
    fun catFor(category: String, kind: Kind, title: String = ""): String {
        val t = title.lowercase()
        return when {
            WASH.any { it in t } -> "wash"
            PARTS.any { it in t } -> "parts"
            INSURANCE.any { it in t } -> "insurance"
            category == "transport.fuel" -> if (kind == Kind.EV) "charge" else "fuel"
            category == "transport.use" -> "park"
            category == "transport.mandatory" -> "insurance"
            category == "transport.credit" -> "credit"
            else -> "repair"
        }
    }

    /** One merchant's operations: [title] — the name without payment ids, numbers and the city. */
    data class Group(val title: String, val ops: List<InboxOp>, val kop: Long, val catId: String)

    /** The name a merchant is known by: «GO TO-U, ID платежу: 77» and «GO TO-U, ID платежу: 81» are one, «OKKO 123» and «OKKO #4» too. */
    fun merchant(title: String): String = title.substringBefore(". Коментар").substringBefore(" (р/р").replace(Regex("(?i),?\\s*id платежу:.*$"), "").split(',').first()
        .replace(Regex("[#*№]?\\d+"), "").replace(Regex("\\s+"), " ").trim().ifEmpty { title.trim() }

    /** Operations by merchant: most operations first, then the bigger sum. */
    fun groups(ops: List<InboxOp>): List<Group> = ops.groupBy { merchant(it.title).lowercase() }.values
        .map { l -> Group(merchant(l.first().title), l.sortedByDescending { it.date }, l.sumOf { it.kop }, l.groupingBy { it.catId }.eachCount().maxBy { it.value }.key) }
        .sortedWith(compareBy({ -it.ops.size }, { -it.kop }))

    /**
     * Outflows whose final category is transport, not paired with any app record (nor waiting as a doubtful pair), with no
     * confirmed link, not ignored, not skipped here, within the vehicle's ownership; newest first.
     */
    fun candidates(kolesa: Kolesa, koshel: Koshel, records: List<AppRecord>, vehicleId: String, today: String): List<InboxOp> {
        val v = kolesa.vehicles.firstOrNull { it.id == vehicleId } ?: return emptyList()
        val from = v.boughtOn ?: kolesa.records.filter { it.vehicleId == vehicleId }.minOfOrNull { it.date } ?: return emptyList()
        val to = v.soldOn ?: today
        val pairing = KPairs.pair(koshel, records, today)
        val doubtful = pairing.doubtful.flatMap { it.second }.map { it.id }.toSet()
        val linked = koshel.links.filter { it.confirmed }.map { it.opId }.toSet()
        val ignored = koshel.marks.filter { it.ignored }.map { it.opId }.toSet()
        return koshel.ops.asSequence()
            .filter { it.kop < 0 && it.date in from..to && it.id !in kolesa.skipOps && it.id !in linked && it.id !in ignored && it.id !in doubtful && pairing.byOp[it.id] == null }
            .mapNotNull { op ->
                val cat = KClassify.category(koshel, op, null).takeIf { it in CATEGORIES } ?: return@mapNotNull null
                (op.counter?.takeIf { it.isNotBlank() } ?: op.description).let { title -> InboxOp(op.id, op.date, -op.kop, title, catFor(cat, v.kind, title)) }
            }
            .sortedByDescending { it.date }.toList()
    }

    /** The operation is now this record's: a confirmed link, replacing any earlier link of the operation. */
    fun link(koshel: Koshel, opId: String, recId: String): Koshel =
        koshel.copy(links = koshel.links.filter { it.opId != opId } + Link(opId, "kolesa:$recId", true))
}
