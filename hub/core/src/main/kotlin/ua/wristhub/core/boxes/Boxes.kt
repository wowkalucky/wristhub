package ua.wristhub.core.boxes

import java.math.BigDecimal
import java.math.RoundingMode

/** How the main-meter difference is shared when every box reported. */
enum class DiffMode { EQUAL, PROPORTIONAL }

/**
 * Splits [total] into whole parts proportional to [weights] (largest remainder; ties → lower index).
 * All-zero weights split equally; a negative total is split by magnitude and negated.
 */
fun splitInt(total: Long, weights: List<Long>): List<Long> {
    if (weights.isEmpty()) return emptyList()
    if (total < 0) return splitInt(-total, weights).map { -it }
    val w = if (weights.sum() <= 0L) weights.map { 1L } else weights.map { maxOf(0L, it) }
    val sum = w.sum()
    val base = w.map { total * it / sum }.toMutableList()
    val rem = w.map { total * it % sum }
    var left = total - base.sum()
    rem.withIndex().sortedWith(compareByDescending<IndexedValue<Long>> { it.value }.thenBy { it.index }).forEach {
        if (left > 0) { base[it.index]++; left-- }
    }
    return base
}

/** [tech]: the part of each box's kWh that is its share of the meters' losses (actual or expected). */
data class Alloc(val kwh: List<Int>, val tech: List<Int> = List(kwh.size) { 0 })

object Allocation {
    /**
     * Whole kWh per box summing to [total]. [deltas]: a box's sub-meter consumption, null = не подав.
     * Everyone reported → the difference (total − Σ) is shared by [mode]. Someone missing → the remainder
     * goes equally to the non-reporters; a negative remainder (sub-meters ran ahead) is spread over the reporters.
     */
    fun month(total: Int, deltas: List<Int?>, mode: DiffMode, expectedLoss: Int = 0): Alloc {
        val reported = deltas.indices.filter { deltas[it] != null }
        val missing = deltas.indices.filter { deltas[it] == null }
        val out = MutableList(deltas.size) { deltas[it] ?: 0 }
        val tech = MutableList(deltas.size) { 0 }
        val rem = (total - reported.sumOf { deltas[it]!! }).toLong()
        if (missing.isEmpty()) {
            // A negative difference (sub-meters ran ahead) is taken back by consumption, so nobody goes below zero.
            val weights = if (mode == DiffMode.EQUAL && rem >= 0) deltas.map { 1L } else deltas.map { it!!.toLong() }
            splitInt(rem, weights).forEachIndexed { i, s -> out[i] += s.toInt(); tech[i] = s.toInt() }
        } else if (rem >= 0) {
            // Someone missing: the expected losses go to everyone as their technical share, the rest to the non-reporters.
            val loss = minOf(expectedLoss.toLong().coerceAtLeast(0), rem)
            splitInt(loss, deltas.map { 1L }).forEachIndexed { i, s -> out[i] += s.toInt(); tech[i] = s.toInt() }
            splitInt(rem - loss, missing.map { 1L }).forEachIndexed { k, s -> out[missing[k]] += s.toInt() }
        } else {
            splitInt(rem, reported.map { deltas[it]!!.toLong() }).forEachIndexed { k, s -> out[reported[k]] += s.toInt() }
        }
        return Alloc(out, tech)
    }
}

object Money {
    /** The bill in kopecks: kWh × price with VAT, half-up. */
    fun bill(totalKwh: Int, priceKopVat: Double): Long =
        BigDecimal.valueOf(priceKopVat).multiply(BigDecimal(totalKwh)).setScale(0, RoundingMode.HALF_UP).toLong()

    /** Bill shared by kWh so that the kopecks add up exactly. */
    fun split(bill: Long, kwh: List<Int>): List<Long> = if (bill == 0L) kwh.map { 0L } else splitInt(bill, kwh.map { it.toLong() })

    fun uah(kop: Long): String {
        val sign = if (kop < 0) "−" else ""
        val a = Math.abs(kop)
        val grivni = (a / 100).toString().reversed().chunked(3).joinToString(" ").reversed()
        return "$sign$grivni,%02d ₴".format(a % 100)
    }
}

@kotlinx.serialization.Serializable
data class Box(
    val id: String, val name: String, val startReading: Int, val startMonth: String /*YYYY-MM: reading at the end of it*/,
    val technical: Boolean = false, // meters' own use, losses, fines: charged in restored months, takes no part in live ones
)

/** A correction for an earlier closed month, carried in the month where it became known. */
@kotlinx.serialization.Serializable
data class Adjustment(val boxId: String, val kop: Long, val forMonth: String, val note: String)

/** One month. [readings]: whole kWh, null/absent = не подав. Once [closed], [kwh]/[kop] never change. */
@kotlinx.serialization.Serializable
data class MonthSheet(
    val month: String,
    val totalKwh: Int,
    val priceKopVat: Double,
    val readings: Map<String, Int?>,
    val closed: Boolean = false,
    val kwh: Map<String, Int> = emptyMap(),
    val kop: Map<String, Long> = emptyMap(),
    val estimated: Set<String> = emptySet(),
    val adjustments: List<Adjustment> = emptyList(),
    val deltas: Map<String, Int?> = emptyMap(), // sub-meter kWh used when closing (null = не подав)
    val resolved: Map<String, List<String>> = emptyMap(), // missed month → boxes whose late reading this close resolved (for reopen)
    val restored: Boolean = false, // imported from the reconstruction of past months
    val approx: Set<String> = emptySet(), // restored: boxes whose charge rests on an estimate («≈»)
    val techKwh: Map<String, Int> = emptyMap(), // part of a box's kWh that is its share of the meters' difference (losses)
    val techAssign: Map<String, Long> = emptyMap(), // fines/services put explicitly on boxes (+), taken off the technical box (−)
    val techKop: Map<String, Long> = emptyMap(), // the same part of its charge
    val supplierBalanceKop: Long? = null, // the supplier's balance for the whole garage at the month's end, from the receipt (+ debt)
)

/** Money a box handed over. [date]: YYYY-MM-DD — the month it shows in. */
@kotlinx.serialization.Serializable
data class Payment(val boxId: String, val date: String, val kop: Long, val note: String = "", val restored: Boolean = false)

@kotlinx.serialization.Serializable
data class Ledger(
    val boxes: List<Box>, val mode: DiffMode = DiffMode.EQUAL, val months: List<MonthSheet> = emptyList(), val payments: List<Payment> = emptyList(),
    val lossKwhPerDay: Double = 0.0, // meters' own use and losses, expected while someone has not reported
)

object LedgerCodec {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    fun encode(l: Ledger): String = json.encodeToString(Ledger.serializer(), l)
    fun decode(s: String?): Ledger? = try { if (s == null) null else json.decodeFromString(Ledger.serializer(), s) } catch (e: Exception) { null }
}

data class YearRow(
    val box: Box, val perMonthKop: List<Long?>, val chargedKop: Long, val adjustKop: Long, val totalKop: Long,
    val approx: List<Boolean> = emptyList(),
    val kwh: Int = 0, val paidKop: Long = 0, val balanceKop: Long = 0, // kWh and payments in the year; balance at its end (+ = owes)
    val techKop: Long = 0, // part of the charge that is the box's share of the meters' difference
)
data class YearReport(val rows: List<YearRow>, val months: List<String>)

/** One month of a box's statement. charged = own + loss + fees + adjust; balance = running charged − paid at the month's end (+ owes). */
data class StatementRow(
    val month: String, val reading: Int?, val kwh: Int,
    val ownKop: Long, val lossKop: Long, val feesKop: Long, val adjustKop: Long, val chargedKop: Long,
    val paidKop: Long, val balanceKop: Long, val approx: Boolean, val forecast: Boolean,
)

/**
 * The whole garage in one month, for reconciling with the supplier. [chargedKop]: every box's charge (technical included)
 * with the month's corrections; [balanceKop]: running from the start of the history; [deltaKop]: ours − the receipt's.
 */
data class GarageRow(
    val month: String, val totalKwh: Int, val cabinetKwh: Int?, val boxesKwh: Int, val techKwh: Int,
    val billKop: Long, val feesKop: Long, val chargedKop: Long, val paidKop: Long, val balanceKop: Long,
    val supplierBalanceKop: Long?, val deltaKop: Long?, val deltaStarts: Boolean, val kwhMismatch: Boolean, val forecast: Boolean,
)

/** One box over a period: kWh, charges and payments in it, balance at its end. */
data class GarageBoxRow(val box: Box, val kwh: Int, val chargedKop: Long, val paidKop: Long, val balanceKop: Long)

/** Running totals of one box at a month's end, in kopecks. */
data class MoneyPoint(val month: String, val chargedKop: Long, val paidKop: Long)

object Boxes {
    private fun ym(s: String) = java.time.YearMonth.parse(s)
    private val monthsUa = listOf("січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень")
    fun monthName(m: String) = ym(m).let { "${monthsUa[it.monthValue - 1]} ${it.year}" }

    /** The reading form opens with «не подав» ticked while the month has no reading of the box. */
    fun startsAsNone(stored: Int?): Boolean = stored == null

    /**
     * What saving the reading form writes: (write?, reading). Unticked «не подав» submits the wheels' value — the same as
     * before is a real reading of 0 kWh; ticked writes «не подав» over a reading, and nothing when there was none
     * (a payment alone must not record a reading). [has] — the month already holds an entry for the box.
     */
    fun readingEntry(has: Boolean, none: Boolean, value: Int): Pair<Boolean, Int?> = (has || !none) to (if (none) null else value)

    /** Last known reading of [boxId] strictly before [before]: from closed months, else the box's start. */
    fun lastReading(l: Ledger, boxId: String, before: String): Pair<String, Int> {
        l.months.filter { it.closed && ym(it.month) < ym(before) }.sortedByDescending { ym(it.month) }.forEach { s ->
            s.readings[boxId]?.let { return s.month to it }
        }
        val b = l.boxes.first { it.id == boxId }
        return b.startMonth to b.startReading
    }

    /** Boxes taking part in [month]: those whose start reading is from an earlier month. */
    fun active(l: Ledger, month: String): List<Box> = l.boxes.filter { !it.technical && ym(it.startMonth) < ym(month) }

    /** Reasons the month cannot be closed yet (empty = ok). */
    fun problems(l: Ledger, month: String): List<String> {
        val s = l.months.firstOrNull { it.month == month } ?: return listOf("немає такого місяця")
        val out = mutableListOf<String>()
        if (s.totalKwh < 0) out += "загальне споживання не задано"
        if (s.priceKopVat <= 0) out += "ціна не задана"
        // Months close in order: a delta is measured from the previous closed month.
        l.months.filter { !it.closed && ym(it.month) < ym(month) }.minByOrNull { ym(it.month) }?.let { out += "спершу закрий ${monthName(it.month)}" }
        l.months.filter { it.closed }.maxByOrNull { ym(it.month) }?.let { last ->
            val next = ym(last.month).plusMonths(1)
            if (ym(month) > next && out.none { it.startsWith("спершу") }) out += "спершу закрий ${monthName(next.toString())}"
        }
        active(l, month).forEach { b ->
            val r = s.readings[b.id] ?: return@forEach
            val last = lastReading(l, b.id, month).second
            if (r < last) out += "${b.name}: показник менший за попередній ($last)"
        }
        return out
    }

    private fun expectedLoss(l: Ledger, month: String) = Math.round(l.lossKwhPerDay * ym(month).lengthOfMonth()).toInt()

    private fun allocate(l: Ledger, s: MonthSheet, deltas: Map<String, Int?>, ids: List<String>): Pair<Map<String, Int>, Map<String, Long>> =
        allocateWithTech(l, s, deltas, ids).let { it.first to it.second }

    private fun allocateWithTech(l: Ledger, s: MonthSheet, deltas: Map<String, Int?>, ids: List<String>): Triple<Map<String, Int>, Map<String, Long>, Map<String, Int>> {
        val a = Allocation.month(s.totalKwh, ids.map { deltas[it] }, l.mode, expectedLoss(l, s.month))
        val kop = Money.split(Money.bill(s.totalKwh, s.priceKopVat), a.kwh)
        return Triple(ids.zip(a.kwh).toMap(), ids.zip(kop).toMap(), ids.zip(a.tech).toMap())
    }

    /** Closes [month]; a late reading spreads over the missed months and their corrections land here as adjustments. */
    fun close(l: Ledger, month: String): Ledger {
        val sheet = l.months.first { it.month == month }
        require(!sheet.closed) { "місяць уже закрито" }
        require(problems(l, month).isEmpty()) { problems(l, month).joinToString("; ") }
        val deltas = mutableMapOf<String, Int?>()
        val lateShares = mutableMapOf<String, Map<String, Int>>() // boxId → (missed month → kWh)
        val participants = active(l, month)
        participants.forEach { b ->
            val r = sheet.readings[b.id]
            if (r == null) { deltas[b.id] = null; return@forEach }
            val (lastMonth, lastValue) = lastReading(l, b.id, month)
            val gap = l.months.filter { it.closed && b.id in it.estimated && ym(it.month) > ym(lastMonth) && ym(it.month) < ym(month) }
                .sortedBy { ym(it.month) }
            val a = (r - lastValue).toLong()
            if (gap.isEmpty()) { deltas[b.id] = a.toInt(); return@forEach }
            val parts = splitInt(a, gap.map { it.totalKwh.toLong() } + sheet.totalKwh.toLong())
            deltas[b.id] = parts.last().toInt()
            lateShares[b.id] = gap.map { it.month }.zip(parts.dropLast(1).map { it.toInt() }).toMap()
        }
        val (kwh, kop, techAlloc) = allocateWithTech(l, sheet, deltas, participants.map { it.id })
        val resolved = mutableMapOf<String, List<String>>()
        val adjustments = mutableListOf<Adjustment>()
        var months = l.months
        // Re-allocate each missed month with the newly known shares; keep its charges, record the differences here.
        lateShares.values.flatMap { it.keys }.distinct().sortedBy { ym(it) }.forEach { g ->
            val gs = months.first { it.month == g }
            val known = lateShares.filterValues { g in it }.mapValues { it.value.getValue(g) }
            // Others keep the deltas this month was closed with (a box that was itself late there keeps its share).
            // g's own participants (boxes added or removed since then don't change it).
            val order = l.boxes.map { it.id }
            val ids = gs.kop.keys.sortedBy { id -> order.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it } }
            val gDeltas = ids.associateWith { id -> known[id] ?: if (id in gs.estimated) null else gs.deltas[id] }
            val newKop = allocate(l, gs, gDeltas, ids).second
            resolved[g] = known.keys.toList()
            val who = known.keys.joinToString(", ") { id -> l.boxes.first { it.id == id }.name }
            ids.forEach { id ->
                // Compare with what this box effectively owes for g so far: charged + earlier corrections for g.
                val earlier = months.flatMap { it.adjustments }.filter { it.forMonth == g && it.boxId == id }.sumOf { it.kop }
                val diff = newKop.getValue(id) - (gs.kop[id] ?: 0L) - earlier
                if (diff != 0L) adjustments += Adjustment(id, diff, g, "$who подав пізно за ${monthName(g)}")
            }
            months = months.map { if (it.month == g) it.copy(estimated = it.estimated - known.keys, deltas = it.deltas + known) else it }
        }
        // Everyone reported → what each box got above its own sub-meter is its share of the meters' difference.
        val techKwh = techAlloc.filterValues { it != 0 }
        val techKop = techKwh.mapValues { (id, t) -> val k = kwh.getValue(id); if (k == 0) 0L else Math.round(kop.getValue(id).toDouble() * t / k) }
        val closed = sheet.copy(closed = true, kwh = kwh, kop = kop, estimated = deltas.filterValues { it == null }.keys,
            adjustments = adjustments, deltas = deltas, resolved = resolved, techKwh = techKwh, techKop = techKop)
        return l.copy(months = months.map { if (it.month == month) closed else it })
    }

    /** Undoes the latest close (a typo): the month becomes a draft again and missed months get back exactly what it resolved. */
    fun reopen(l: Ledger, month: String): Ledger {
        val s = l.months.first { it.month == month }
        require(s.closed && l.months.filter { it.closed }.maxByOrNull { ym(it.month) }?.month == month) { "можна скасувати лише останнє закриття" }
        return l.copy(months = l.months.map { m ->
            when {
                m.month == month -> MonthSheet(m.month, m.totalKwh, m.priceKopVat, m.readings, supplierBalanceKop = m.supplierBalanceKop)
                m.month in s.resolved -> s.resolved.getValue(m.month).let { ids ->
                    m.copy(estimated = m.estimated + ids, deltas = m.deltas + ids.associateWith { null })
                }
                else -> m
            }
        })
    }

    /** Payments of [boxId] dated in [month]. */
    fun paidIn(l: Ledger, boxId: String, month: String): Long = l.payments.filter { it.boxId == boxId && it.date.startsWith("$month-") }.sumOf { it.kop }

    /** What [boxId] owes at the end of [month] (+ owes, − overpaid): closed charges and the corrections they carry, minus payments. */
    fun balance(l: Ledger, boxId: String, month: String): Long {
        val upTo = l.months.filter { it.closed && ym(it.month) <= ym(month) }
        val charged = upTo.sumOf { charge(it, boxId) } + upTo.flatMap { it.adjustments }.filter { it.boxId == boxId }.sumOf { it.kop }
        val paid = l.payments.filter { it.boxId == boxId && ym(it.date.take(7)) <= ym(month) }.sumOf { it.kop }
        return charged - paid
    }

    /** Running totals of [boxId] at the end of each of [months], counted from the start of the history:
     *  closed charges with their corrections (plus [preview] for an open month) and payments dated up to that month. */
    fun running(l: Ledger, boxId: String, months: List<String>, preview: MonthSheet? = null): List<MoneyPoint> {
        val sheets = l.months.filter { it.closed }.let { c -> if (preview != null && c.none { it.month == preview.month }) c + preview else c }
        return months.map { m ->
            val upTo = sheets.filter { ym(it.month) <= ym(m) }
            val charged = upTo.sumOf { charge(it, boxId) } + upTo.flatMap { it.adjustments }.filter { it.boxId == boxId }.sumOf { it.kop }
            val paid = l.payments.filter { it.boxId == boxId && ym(it.date.take(7)) <= ym(m) }.sumOf { it.kop }
            MoneyPoint(m, charged, paid)
        }
    }

    /** What [boxId] is charged in [m]: its own charge plus the technical charges (fines, services) put on it;
     *  the technical box keeps only what nobody was made to carry. */
    fun charge(m: MonthSheet, boxId: String): Long = (m.kop[boxId] ?: 0L) + (m.techAssign[boxId] ?: 0L)

    /** The box's statement for [months] ([preview]: the open month's would-be close, shown as a forecast). */
    fun statement(l: Ledger, boxId: String, months: List<String>, preview: MonthSheet? = null): List<StatementRow> {
        val run = running(l, boxId, months, preview)
        return months.mapIndexed { i, m ->
            val closed = l.months.firstOrNull { it.month == m && it.closed }
            val s = closed ?: preview?.takeIf { it.month == m }
            val loss = s?.techKop?.get(boxId) ?: 0L
            val fees = (s?.techAssign?.get(boxId) ?: 0L).coerceAtLeast(0L)
            val adjust = s?.adjustments?.filter { it.boxId == boxId }?.sumOf { it.kop } ?: 0L
            val own = (s?.kop?.get(boxId) ?: 0L) - loss
            StatementRow(m, (s ?: l.months.firstOrNull { it.month == m })?.readings?.get(boxId), s?.kwh?.get(boxId) ?: 0,
                own, loss, fees, adjust, own + loss + fees + adjust, paidIn(l, boxId, m), run[i].chargedKop - run[i].paidKop,
                s != null && (boxId in s.approx || boxId in s.estimated), closed == null && s != null)
        }
    }

    /** Charges of every box in [m] (technical included) with the corrections booked in it — what the supplier bills. */
    private fun garageCharged(m: MonthSheet): Long = m.kop.keys.union(m.techAssign.keys).sumOf { charge(m, it) } + m.adjustments.sumOf { it.kop }

    /**
     * Reconciliation rows for the [months] that have a closed sheet, plus [preview]'s month as a forecast. Balance is running
     * from the start of the history (payments before or between sheets land in the next row). [cabinet]: kWh from the
     * distribution operator's cabinet; a missing month is not a mismatch.
     */
    fun garage(l: Ledger, months: List<String>, cabinet: Map<String, Int>, preview: MonthSheet? = null): List<GarageRow> {
        val closed = l.months.filter { it.closed }
        val sheets = if (preview != null && closed.none { it.month == preview.month }) closed + preview else closed
        val regular = l.boxes.filter { !it.technical }.map { it.id }.toSet()
        var lastDelta: Long? = null
        return months.mapNotNull { m ->
            val s = sheets.firstOrNull { it.month == m } ?: return@mapNotNull null
            val forecast = !s.closed
            val charged = sheets.filter { ym(it.month) <= ym(m) }.sumOf { garageCharged(it) }
            val paid = l.payments.filter { ym(it.date.take(7)) <= ym(m) }.sumOf { it.kop }
            val balance = charged - paid
            val boxesKwh = if (s.restored || s.deltas.isEmpty()) s.kwh.filterKeys { it in regular }.values.sum()
                else s.deltas.filterKeys { it in regular }.values.sumOf { it ?: 0 }
            // The kWh bill; whatever was charged on top of it (fines, reconnection, services) is the fees.
            // A restored month's charges can sit below kWh × price (estimates, rounding): then it is all bill, no fees.
            val onTop = garageCharged(s) - s.adjustments.sumOf { it.kop }
            val bill = if (s.priceKopVat > 0 && s.totalKwh >= 0) minOf(Money.bill(s.totalKwh, s.priceKopVat), onTop) else s.kop.values.sum()
            val supplier = s.supplierBalanceKop
            val delta = if (supplier != null && !forecast) balance - supplier else null
            val starts = delta != null && delta != 0L && (lastDelta ?: 0L) == 0L
            if (delta != null) lastDelta = delta
            GarageRow(m, s.totalKwh, cabinet[m], boxesKwh, s.totalKwh - boxesKwh,
                bill, onTop - bill, garageCharged(s),
                l.payments.filter { it.date.startsWith("$m-") }.sumOf { it.kop }, balance,
                supplier, delta, starts, (cabinet[m]?.let { it != s.totalKwh } ?: false) || boxesKwh > s.totalKwh, forecast)
        }
    }

    /** The garage's balance at the end of [month]: closed charges (plus [preview]) minus every payment up to then —
     *  also those in months that have no sheet yet, so it agrees with the sum of the boxes' balances. */
    fun garageBalance(l: Ledger, month: String, preview: MonthSheet? = null): Long {
        val closed = l.months.filter { it.closed }
        val sheets = if (preview != null && closed.none { it.month == preview.month }) closed + preview else closed
        return sheets.filter { ym(it.month) <= ym(month) }.sumOf { garageCharged(it) } - l.payments.filter { ym(it.date.take(7)) <= ym(month) }.sumOf { it.kop }
    }

    /** Every regular box over [months]: kWh, charges and payments in the window, balance at its end. */
    fun garageBoxes(l: Ledger, months: List<String>, preview: MonthSheet? = null): List<GarageBoxRow> =
        l.boxes.filter { !it.technical }.map { b ->
            val rows = statement(l, b.id, months, preview)
            GarageBoxRow(b, rows.sumOf { it.kwh }, rows.sumOf { it.chargedKop }, rows.sumOf { it.paidKop }, rows.lastOrNull()?.balanceKop ?: 0L)
        }

    /** All boxes' payments summed per day. */
    fun paymentDays(l: Ledger): Map<String, Long> =
        l.payments.groupBy { it.date }.mapValues { (_, ps) -> ps.sumOf { it.kop } }.toSortedMap()

    /** Puts (or with null clears) the supplier's receipt balance on [month]. */
    fun setSupplierBalance(l: Ledger, month: String, kop: Long?): Ledger =
        l.copy(months = l.months.map { if (it.month == month) it.copy(supplierBalanceKop = kop) else it })

    /** Payments of [boxId] summed per day (ISO date → kopecks). */
    fun paymentDays(l: Ledger, boxId: String): Map<String, Long> =
        l.payments.filter { it.boxId == boxId }.groupBy { it.date }.mapValues { (_, ps) -> ps.sumOf { it.kop } }.toSortedMap()

    /** Puts the technical charge of [month] on [boxIds], split equally (an empty set takes it back to the technical box). */
    fun assignTech(l: Ledger, month: String, boxIds: Set<String>): Ledger {
        val tech = l.boxes.firstOrNull { it.technical } ?: return l
        val on = l.boxes.filter { !it.technical && it.id in boxIds }
        return l.copy(months = l.months.map { m ->
            if (m.month != month) return@map m
            val total = m.kop[tech.id] ?: 0L
            if (on.isEmpty() || total == 0L) return@map m.copy(techAssign = emptyMap())
            val parts = splitInt(total, on.map { 1L })
            m.copy(techAssign = on.zip(parts).associate { (b, k) -> b.id to k } + (tech.id to -total))
        })
    }

    fun addPayment(l: Ledger, p: Payment): Ledger = l.copy(payments = (l.payments + p).sortedBy { it.date })
    fun removePayment(l: Ledger, p: Payment): Ledger = l.copy(payments = l.payments - p)
    /** The payment at [at] in [Ledger.payments] (null — a new one) becomes [p] (null — removed): twins stay apart by place. */
    fun setPayment(l: Ledger, at: Int?, p: Payment?): Ledger {
        if (at != null && at !in l.payments.indices) return l
        val rest = if (at == null) l.payments else l.payments.filterIndexed { i, _ -> i != at }
        return l.copy(payments = (if (p == null) rest else rest + p).sortedBy { it.date })
    }

    fun yearly(l: Ledger, year: Int): YearReport {
        val sheets = l.months.filter { it.closed && ym(it.month).year == year }.sortedBy { ym(it.month) }
        val rows = l.boxes.map { b ->
            val per = sheets.map { s -> s.kop[b.id]?.let { charge(s, b.id) } ?: s.techAssign[b.id] }
            val charged = per.sumOf { it ?: 0L }
            // A correction counts in the year of the month it corrects, wherever it was recorded.
            val adjust = l.months.flatMap { it.adjustments }.filter { it.boxId == b.id && ym(it.forMonth).year == year }.sumOf { it.kop }
            val paid = l.payments.filter { it.boxId == b.id && it.date.startsWith("$year-") }.sumOf { it.kop }
            YearRow(b, per, charged, adjust, charged + adjust, sheets.map { b.id in it.approx || b.id in it.estimated },
                kwh = sheets.sumOf { it.kwh[b.id] ?: 0 }, paidKop = paid, balanceKop = balance(l, b.id, "$year-12"), techKop = sheets.sumOf { it.techKop[b.id] ?: 0L })
        }.filter { !it.box.technical || it.chargedKop != 0L || it.adjustKop != 0L } // the technical box only where it was charged
        return YearReport(rows, sheets.map { it.month })
    }
}

/** One reconstructed month as the file carries it: keys are box numbers ("1".."N") and "tech". */
@kotlinx.serialization.Serializable
data class RestoredMonth(
    val month: String,
    val totalKwh: Int,
    val priceKopVat: Double,
    val readings: Map<String, Int> = emptyMap(),
    val kwh: Map<String, Int> = emptyMap(),
    val kop: Map<String, Long> = emptyMap(),
    val approx: Set<String> = emptySet(),
    val techKwh: Map<String, Int> = emptyMap(),
    val techKop: Map<String, Long> = emptyMap(),
)

@kotlinx.serialization.Serializable
data class RestoredFile(val version: Int = 1, val months: List<RestoredMonth>, val lossKwhPerDay: Double = 0.0, val payments: List<RestoredPayment> = emptyList())

/** A known past payment: [box] is the box number ("1".."N"). */
@kotlinx.serialization.Serializable
data class RestoredPayment(val box: String, val date: String, val kop: Long, val note: String = "")

/** Imports reconstructed past months as closed «відновлено» months. Live months always win; restored ones are replaced. */
object Restore {
    const val TECH = "tech"
    data class Result(val ledger: Ledger, val added: Int, val skipped: Int, val payments: Int = 0)

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    fun parse(s: String): RestoredFile = json.decodeFromString(RestoredFile.serializer(), s)

    /** Box number → ledger box: the number in its name («Бокс 2 (мій)» → 2), else its position among regular boxes. */
    private fun boxFor(l: Ledger, n: String): Box? {
        val regular = l.boxes.filter { !it.technical }
        val byName = regular.filter { b -> Regex("\\d+").find(b.name)?.value == n }
        return byName.singleOrNull() ?: n.toIntOrNull()?.let { regular.getOrNull(it - 1) }
    }

    fun apply(l0: Ledger, f: RestoredFile): Result {
        val tech = l0.boxes.firstOrNull { it.technical }
            ?: Box(TECH, "Технічний", 0, f.months.minOfOrNull { it.month } ?: "2000-01", technical = true)
        val l = if (l0.boxes.any { it.technical }) l0 else l0.copy(boxes = l0.boxes + tech)
        fun id(n: String) = if (n == TECH) tech.id else requireNotNull(boxFor(l, n)) { "у «Боксах» немає боксу $n" }.id
        var months = l.months
        var added = 0; var skipped = 0
        f.months.forEach { m ->
            require(m.kop.values.all { it >= 0 }) { "${m.month}: від'ємне нарахування" }
            val existing = months.firstOrNull { it.month == m.month }
            if (existing != null && !existing.restored) { skipped++; return@forEach }
            val sheet = MonthSheet(m.month, m.totalKwh, m.priceKopVat,
                readings = m.readings.filterKeys { it != TECH }.mapKeys { id(it.key) },
                closed = true, kwh = m.kwh.mapKeys { id(it.key) }, kop = m.kop.mapKeys { id(it.key) },
                restored = true, approx = m.approx.map { id(it) }.toSet(),
                techKwh = m.techKwh.mapKeys { id(it.key) }, techKop = m.techKop.mapKeys { id(it.key) },
                techAssign = existing?.techAssign ?: emptyMap(), // who carries a fine is decided here, not in the file
                supplierBalanceKop = existing?.supplierBalanceKop) // so is the receipt's balance
            months = months.filter { it.month != m.month } + sheet
            added++
        }
        // Payments: a file that carries them replaces the ones imported before; payments entered by hand stay.
        val payments = if (f.payments.isEmpty()) l.payments else {
            f.payments.forEach { require(it.kop > 0) { "${it.date}: оплата має бути додатною" } }
            (f.payments.map { Payment(id(it.box), it.date, it.kop, it.note, restored = true) } + l.payments.filter { !it.restored }).sortedBy { it.date }
        }
        return Result(l.copy(months = months.sortedBy { it.month }, payments = payments,
            lossKwhPerDay = if (f.lossKwhPerDay > 0) f.lossKwhPerDay else l.lossKwhPerDay), added, skipped, f.payments.size)
    }
}
