package ua.wristhub.core.kolesa

import ua.wristhub.core.money.upsert
import ua.wristhub.core.remonty.RemontyTransfer

/**
 * Export and import by vehicle: [pick] keeps the chosen vehicles with everything of theirs; [merge] brings the chosen
 * vehicles of a file in — a new one is added, one with the same id is replaced whole. Categories missing here are added,
 * rates are joined; the rest stays as it is.
 */
object KTransfer {
    fun pick(k: Kolesa, ids: Set<String>): Kolesa = k.copy(
        vehicles = k.vehicles.filter { it.id in ids }, records = k.records.filter { it.vehicleId in ids },
        readings = k.readings.filter { it.vehicleId in ids }, ops = k.ops.filter { it.vehicleId in ids }, deals = k.deals.filter { it.vehicleId in ids })

    fun merge(local: Kolesa, file: Kolesa, chosen: Set<String>): Kolesa {
        val ids = chosen.filter { id -> file.vehicles.any { it.id == id } }.toSet()
        return local.copy(
            vehicles = local.vehicles.map { v -> if (v.id in ids) file.vehicles.first { it.id == v.id } else v } +
                file.vehicles.filter { it.id in ids && local.vehicles.none { l -> l.id == it.id } },
            records = local.records.filterNot { it.vehicleId in ids } + file.records.filter { it.vehicleId in ids },
            readings = local.readings.filterNot { it.vehicleId in ids } + file.readings.filter { it.vehicleId in ids },
            ops = local.ops.filterNot { it.vehicleId in ids } + file.ops.filter { it.vehicleId in ids },
            deals = local.deals.filterNot { it.vehicleId in ids } + file.deals.filter { it.vehicleId in ids },
            categories = local.categories + file.categories.filter { c -> local.categories.none { it.id == c.id } },
            rates = file.rates.fold(local.rates) { acc, r -> upsert(acc, r) },
        )
    }

    /** «12 записів · 5 операцій · 1 домовленість» of a vehicle. */
    fun summary(k: Kolesa, vehicleId: String): String = listOfNotNull(
        k.records.count { it.vehicleId == vehicleId }.takeIf { it > 0 }?.let { RemontyTransfer.plural(it, "запис", "записи", "записів") },
        k.ops.count { it.vehicleId == vehicleId }.takeIf { it > 0 }?.let { RemontyTransfer.plural(it, "операція", "операції", "операцій") },
        k.deals.count { it.vehicleId == vehicleId }.takeIf { it > 0 }?.let { RemontyTransfer.plural(it, "домовленість", "домовленості", "домовленостей") },
    ).joinToString(" · ")
}
