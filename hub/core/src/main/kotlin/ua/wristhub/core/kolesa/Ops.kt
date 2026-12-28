package ua.wristhub.core.kolesa

import ua.wristhub.core.money.MoneyInput

/** Changes the screens make. */
object KOps {
    /** Vehicle [id] dragged to [index] in the settings list (the tabs follow). */
    fun moveVehicle(k: Kolesa, id: String, index: Int): Kolesa =
        ua.wristhub.core.Reorder.moveTo(k.vehicles, k.vehicles.indexOfFirst { it.id == id }, index).let { if (it === k.vehicles) k else k.copy(vehicles = it) }

    /** [rec] completes operation [opId]: the record is added, the operation counts from it (a one-off is over). */
    fun done(k: Kolesa, opId: String, rec: Rec): Kolesa {
        val op = k.ops.firstOrNull { it.id == opId } ?: return k
        val km = rec.km ?: Mileage.at(k, op.vehicleId, rec.date, rec.date)
        val r = rec.copy(opId = opId, opPrevDate = op.lastDate, opPrevKm = op.lastKm)
        return k.copy(records = k.records + r, ops = k.ops.map {
            if (it.id != opId) it else if (it.repeats) it.copy(lastDate = rec.date, lastKm = km) else it.copy(on = false)
        })
    }

    /** The form «Виконано» opens with: the operation's category, its estimate or last amount; km left for the owner (an estimate is no reading). */
    fun prefill(k: Kolesa, opId: String, today: String): Rec {
        val op = k.ops.first { it.id == opId }
        val last = k.records.filter { it.opId == opId }.maxByOrNull { it.date }
        return Rec("", op.vehicleId, today, op.estimateKop ?: last?.kop ?: 0, last?.takeIf { op.estimateKop == null }?.usdCents,
            op.catId, null, opId = opId)
    }

    /** The operation a record completed, when it is that operation's latest completion. */
    private fun cycleOf(k: Kolesa, r: Rec): Op? = r.opId?.let { id -> k.ops.firstOrNull { it.id == id } }
        ?.takeIf { op -> if (op.repeats) op.lastDate == r.date else !op.on }

    /** Adds or replaces a record; editing a «Виконано» record moves its operation with it. */
    fun saveRecord(k: Kolesa, rec: Rec): Kolesa {
        val old = k.records.firstOrNull { it.id == rec.id }
        val op = old?.let { cycleOf(k, it) }?.takeIf { it.repeats }
        val records = k.records.filter { it.id != rec.id } + rec
        if (op == null) return k.copy(records = records)
        val km = rec.km ?: Mileage.at(k, op.vehicleId, rec.date, rec.date)
        return k.copy(records = records, ops = k.ops.map { if (it.id == op.id) it.copy(lastDate = rec.date, lastKm = km) else it })
    }

    /** Removes a record; the latest «Виконано» of an operation takes the operation back to where it was (a one-off is on again). */
    fun removeRecord(k: Kolesa, recId: String): Kolesa {
        val r = k.records.firstOrNull { it.id == recId } ?: return k
        val op = cycleOf(k, r)
        val records = k.records.filter { it.id != recId }
        if (op == null) return k.copy(records = records)
        return k.copy(records = records, ops = k.ops.map {
            if (it.id != op.id) it else if (it.repeats) it.copy(lastDate = r.opPrevDate, lastKm = r.opPrevKm) else it.copy(on = true)
        })
    }

    /** [r] on vehicle [to]: the money stays; the odometer, deal and operation were the old vehicle's and stay behind. */
    fun moveRecord(r: Rec, to: String): Rec = if (r.vehicleId == to) r
        else r.copy(vehicleId = to, km = null, dealId = null, opId = null, opPrevDate = null, opPrevKm = null)

    /** Moves record [recId] to vehicle [to]; an operation it had closed goes back to where it was. */
    fun moveRecordTo(k: Kolesa, recId: String, to: String): Kolesa {
        val r = k.records.firstOrNull { it.id == recId } ?: return k
        if (r.vehicleId == to) return k
        val left = removeRecord(k, recId)
        return left.copy(records = left.records + moveRecord(r, to))
    }

    /** An owner's own category in [group], for every vehicle type; a name already there (any case) adds nothing. */
    fun addCategory(k: Kolesa, name: String, group: Group, newId: () -> String): Kolesa {
        val n = name.trim()
        if (n.isEmpty() || k.categories.any { it.name.equals(n, ignoreCase = true) }) return k
        return k.copy(categories = k.categories + KCategory("c-${newId()}", n, group))
    }

    fun sell(k: Kolesa, vehicleId: String, date: String, kop: Long?, usdCents: Long?, km: Long?): Kolesa =
        k.copy(vehicles = k.vehicles.map { if (it.id == vehicleId) it.copy(soldOn = date, soldKop = kop, soldUsdCents = usdCents, soldKm = km) else it })

    fun removeVehicle(k: Kolesa, vehicleId: String): Kolesa = k.copy(
        vehicles = k.vehicles.filter { it.id != vehicleId }, records = k.records.filter { it.vehicleId != vehicleId },
        readings = k.readings.filter { it.vehicleId != vehicleId }, ops = k.ops.filter { it.vehicleId != vehicleId },
        deals = k.deals.filter { it.vehicleId != vehicleId })

    private fun dm(d: String) = "${d.substring(8, 10)}.${d.substring(5, 7)}"
    private fun km(v: Long) = "${MoneyInput.uah(v * 100)} км"

    /**
     * A km that is likely a typo — said, not blocked: lower than an earlier reading, higher than a later one, or far above
     * what the usual mileage gives (one extra zero would spoil every forecast after it).
     */
    fun warnKm(k: Kolesa, vehicleId: String, date: String, km: Long): String? {
        val pts = Mileage.points(k, vehicleId)
        pts.filter { it.first <= date && it.second > km }.maxByOrNull { it.second }?.let { return "менше, ніж ${dm(it.first)}: ${km(it.second)}" }
        pts.filter { it.first > date && it.second < km }.minByOrNull { it.second }?.let { return "більше, ніж ${dm(it.first)}: ${km(it.second)}" }
        val last = pts.lastOrNull { it.first <= date } ?: return null
        val days = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(last.first), java.time.LocalDate.parse(date))
        val s = Mileage.speed(k, vehicleId, date) ?: 0.0
        val expected = last.second + Math.round(s * days)
        return if (km - expected > maxOf(5_000L, Math.round(2 * s * days))) "більше, ніж очікувано (≈ ${km(expected)})" else null
    }
}
