package ua.wristhub.core.oseli

/** Changes of «Оселі» data; each returns the new state. */
object OOps {
    /** Home [id] dragged to [index] in the settings list (the tabs follow). */
    fun moveHome(o: Oseli, id: String, index: Int): Oseli =
        ua.wristhub.core.Reorder.moveTo(o.homes, o.homes.indexOfFirst { it.id == id }, index).let { if (it === o.homes) o else o.copy(homes = it) }

    fun addHome(o: Oseli, name: String, kind: Kind, newId: () -> String): Oseli {
        val h = Home(newId(), name.trim(), kind)
        return o.copy(homes = o.homes + h, types = o.types + OTemplates.types(h.id, kind, newId))
    }

    fun saveHome(o: Oseli, h: Home): Oseli = o.copy(homes = if (o.homes.any { it.id == h.id }) o.homes.map { if (it.id == h.id) h else it } else o.homes + h)

    /** The home with its types, charges and events. */
    fun removeHome(o: Oseli, id: String): Oseli {
        val types = o.types.filter { it.homeId == id }.map { it.id }.toSet()
        return o.copy(homes = o.homes.filter { it.id != id }, types = o.types.filter { it.homeId != id },
            charges = o.charges.filter { it.typeId !in types }, events = o.events.filter { it.homeId != id })
    }

    /**
     * Saves [c]. A reading put in between two readings (a month entered later) splits the next one's quantity: when
     * that quantity was the plain difference from the older reading, it becomes the difference from this one.
     */
    fun saveCharge(o: Oseli, c: Charge): Oseli {
        var charges = if (o.charges.any { it.id == c.id }) o.charges.map { if (it.id == c.id) c else it } else o.charges + c
        if (c.reading != null) {
            val next = charges.filter { it.typeId == c.typeId && it.id != c.id && it.reading != null && !it.newMeter && it.month > c.month }.minByOrNull { it.month }
            val before = OMeter.previous(o.copy(charges = o.charges.filter { it.id != c.id }), c.typeId, next?.month ?: "", null)
                ?.takeIf { it.month < c.month }
            if (next != null && before != null) {
                fun fix(q: Double?, nextR: Double?, oldR: Double?, newR: Double?): Double? {
                    if (q == null || nextR == null || oldR == null || newR == null) return q
                    return if (Math.abs(q - (nextR - oldR)) < 1e-6 && nextR >= newR) OMeter.qty(Charge("", "", "", 0, reading = newR), nextR) else q
                }
                val fixed = next.copy(qty = fix(next.qty, next.reading, before.reading, c.reading),
                    qtyNight = fix(next.qtyNight, next.readingNight, before.readingNight, c.readingNight))
                if (fixed != next) charges = charges.map { if (it.id == next.id) fixed else it }
            }
        }
        return o.copy(charges = charges)
    }

    /** Other charges stay as they are: a later quantity is recomputed only when that charge is edited. */
    fun removeCharge(o: Oseli, id: String): Oseli = o.copy(charges = o.charges.filter { it.id != id })

    fun addType(o: Oseli, t: CType): Oseli = o.copy(types = o.types + t)

    fun saveType(o: Oseli, t: CType): Oseli = o.copy(types = o.types.map { if (it.id == t.id) t else it })

    fun hideType(o: Oseli, id: String, hidden: Boolean): Oseli = o.copy(types = o.types.map { if (it.id == id) it.copy(hidden = hidden) else it })

    fun saveEvent(o: Oseli, e: Event): Oseli = o.copy(events = if (o.events.any { it.id == e.id }) o.events.map { if (it.id == e.id) e else it } else o.events + e)

    fun removeEvent(o: Oseli, id: String): Oseli = o.copy(events = o.events.filter { it.id != id })
}
