package ua.wristhub.core.koshel

import ua.wristhub.core.money.Pay
import ua.wristhub.core.oseli.Charge
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.Sign

/** «Оселі» facts and «Кошелі»: old charges once turned into facts, an operation attached to a type, «З Кошелів». */
object KOseliFacts {
    private val HOME = setOf("home.utilities", "home.rent", "home.other", "tax.all")

    private fun fact(id: String, typeId: String, op: BankOp) =
        Charge(id, typeId, op.date.take(7), Math.abs(op.kop), date = op.date, opId = op.id, pay = Pay.CARD)

    private fun linked(k: Koshel, pairs: List<Pair<String, String>>) =
        k.copy(links = k.links.filter { l -> pairs.none { it.first == l.opId } } + pairs.map { Link(it.first, it.second, true) })

    /**
     * Once: every old charge paid by an operation of its own (paired or linked; a «разом за місяць» group stays history)
     * becomes a fact on that operation's day and sum; a charge paid in parts becomes a fact per part. [others] — the
     * other apps' records, so pairing sees what it always saw.
     */
    fun migrate(o: Oseli, k: Koshel, others: List<AppRecord>, today: String): Pair<Oseli, Koshel> {
        // Without bank data there is nothing to find yet: wait, not mark it done.
        if (o.factsOn != null || k.ops.isEmpty()) return o to k
        val pairing = KPairs.pair(k, others + KSources.oseliLegacy(o), today)
        val ops = k.ops.associateBy { it.id }
        val byCharge = pairing.byOp.entries.filter { it.value.ref.startsWith("oseli:") }
            .groupBy({ it.value.ref.removePrefix("oseli:") }, { ops.getValue(it.key) })
        val charges = o.charges.associateBy { it.id }
        val made = mutableMapOf<String, List<Charge>>(); val links = mutableListOf<Pair<String, String>>()
        for ((id, paid) in byCharge) {
            val c = charges[id]?.takeIf { !it.isFact } ?: continue
            made[id] = paid.sortedBy { it.time }.mapIndexed { i, op ->
                val fid = if (i == 0) id else "$id-$i"
                links += op.id to "oseli:$fid"
                fact(fid, c.typeId, op).copy(note = c.note)
            }
        }
        val out = o.charges.flatMap { made[it.id] ?: listOf(it) }
        return o.copy(charges = out, factsOn = today) to linked(k, links)
    }

    /** The operation is now a fact of type [typeId], linked so «Кошелі» counts it once. */
    fun attach(o: Oseli, k: Koshel, op: BankOp, typeId: String, id: String): Pair<Oseli, Koshel> =
        o.copy(charges = o.charges.filter { it.opId != op.id } + fact(id, typeId, op)) to linked(k, listOf(op.id to "oseli:$id"))

    private fun payee(op: BankOp) = KClassify.norm(op.counter?.takeIf { it.isNotBlank() } ?: op.description)

    /** The type this payee's latest fact went to; null — never attached. */
    fun suggest(o: Oseli, k: Koshel, op: BankOp): String? {
        val ops = k.ops.associateBy { it.id }
        val who = payee(op)
        val income = op.kop > 0
        return o.charges.filter { it.isFact && it.opId != null && ops[it.opId]?.let(::payee) == who &&
            o.types.any { t -> t.id == it.typeId && !t.hidden && (t.sign == Sign.INCOME) == income } }
            .maxByOrNull { it.date!! }?.typeId
    }

    /**
     * Home operations no app has: outflows of home and tax categories (inflows of rent when a home has an income type),
     * not paired, not linked, not ignored or own transfers, not skipped here; newest first.
     */
    fun candidates(o: Oseli, k: Koshel, others: List<AppRecord>, today: String): List<BankOp> {
        val own = KTransfers.ids(k)
        val pairing = KPairs.pair(k, others + KSources.oseli(o), today, own)
        val linked = k.links.filter { it.confirmed }.map { it.opId }.toSet()
        val ignored = k.marks.filter { it.ignored }.map { it.opId }.toSet()
        val facts = o.charges.mapNotNull { it.opId }.toSet()
        val doubtful = pairing.doubtful.flatMap { it.second }.map { it.id }.toSet()
        // Before the cut-over the old charges are the history: their payments are not offered again.
        val from = o.factsOn ?: ""
        val income = o.types.any { it.sign == Sign.INCOME && !it.hidden }
        return k.ops.filter { op ->
            op.date >= from && op.id !in linked && op.id !in own && op.id !in ignored && op.id !in o.skipOps && op.id !in facts && op.id !in doubtful && pairing.byOp[op.id] == null && run {
                val cat = KClassify.category(k, op, null)
                (op.kop < 0 && cat in HOME) || (op.kop > 0 && income && cat == "income.rent")
            }
        }.sortedByDescending { it.time }
    }
}
