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

    fun catFor(category: String, kind: Kind): String = when (category) {
        "transport.fuel" -> if (kind == Kind.EV) "charge" else "fuel"
        "transport.use" -> "park"
        "transport.mandatory" -> "insurance"
        "transport.credit" -> "credit"
        else -> "repair"
    }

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
                InboxOp(op.id, op.date, -op.kop, op.counter?.takeIf { it.isNotBlank() } ?: op.description, catFor(cat, v.kind))
            }
            .sortedByDescending { it.date }.toList()
    }

    /** The operation is now this record's: a confirmed link, replacing any earlier link of the operation. */
    fun link(koshel: Koshel, opId: String, recId: String): Koshel =
        koshel.copy(links = koshel.links.filter { it.opId != opId } + Link(opId, "kolesa:$recId", true))
}
