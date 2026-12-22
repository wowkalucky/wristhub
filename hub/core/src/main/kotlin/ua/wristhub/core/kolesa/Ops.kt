package ua.wristhub.core.kolesa

import ua.wristhub.core.money.MoneyInput

/** Changes the screens make. */
object KOps {
    /** [rec] completes operation [opId]: the record is added, the operation counts from it (a one-off is over). */
    fun done(k: Kolesa, opId: String, rec: Rec): Kolesa {
        val op = k.ops.firstOrNull { it.id == opId } ?: return k
        val km = rec.km ?: Mileage.at(k, op.vehicleId, rec.date, rec.date)
        val r = rec.copy(opId = opId)
        return k.copy(records = k.records + r, ops = k.ops.map {
            if (it.id != opId) it else if (it.repeats) it.copy(lastDate = rec.date, lastKm = km) else it.copy(on = false)
        })
    }

    /** The form «Виконано» opens with: the operation's category, its estimate or last amount, today's odometer. */
    fun prefill(k: Kolesa, opId: String, today: String): Rec {
        val op = k.ops.first { it.id == opId }
        val last = k.records.filter { it.opId == opId }.maxByOrNull { it.date }
        return Rec("", op.vehicleId, today, op.estimateKop ?: last?.kop ?: 0, last?.takeIf { op.estimateKop == null }?.usdCents,
            op.catId, Mileage.at(k, op.vehicleId, today, today), opId = opId)
    }

    fun sell(k: Kolesa, vehicleId: String, date: String, kop: Long?, usdCents: Long?, km: Long?): Kolesa =
        k.copy(vehicles = k.vehicles.map { if (it.id == vehicleId) it.copy(soldOn = date, soldKop = kop, soldUsdCents = usdCents, soldKm = km) else it })

    fun removeVehicle(k: Kolesa, vehicleId: String): Kolesa = k.copy(
        vehicles = k.vehicles.filter { it.id != vehicleId }, records = k.records.filter { it.vehicleId != vehicleId },
        readings = k.readings.filter { it.vehicleId != vehicleId }, ops = k.ops.filter { it.vehicleId != vehicleId },
        deals = k.deals.filter { it.vehicleId != vehicleId })

    /** A km lower than an earlier reading — likely a typo; said, not blocked. */
    fun warnKm(k: Kolesa, vehicleId: String, date: String, km: Long): String? {
        val p = Mileage.points(k, vehicleId).filter { it.first <= date && it.second > km }.maxByOrNull { it.second } ?: return null
        return "менше, ніж ${p.first.substring(8, 10)}.${p.first.substring(5, 7)}: ${MoneyInput.uah(p.second * 100)} км"
    }
}
