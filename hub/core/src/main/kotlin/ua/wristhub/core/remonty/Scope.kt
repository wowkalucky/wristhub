package ua.wristhub.core.remonty

/** «Ремонти» always works on one object: [current] picks it, [view] is the data as seen from it (read only — writes go to the whole). */
object RemontyScope {
    fun current(r: Remonty, saved: String?): String? {
        val tabs = Objects.tabs(r)
        return saved?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.firstOrNull()?.id ?: r.objects.firstOrNull()?.id
    }

    fun view(r: Remonty, objId: String?): Remonty = if (objId == null) r else RemontyTransfer.pick(r, setOf(objId), shared = false).copy(mainRate = main(r, objId))

    /** The main course as seen from an object: НБУ, or the object's own «Локальний» (any non-НБУ main means «Локальний»). */
    fun main(r: Remonty, objId: String?): RateSource =
        if (r.mainRate == RateSource.NBU) RateSource.NBU else r.objects.firstOrNull { it.id == objId }?.localRate ?: r.mainRate
}

/** Objects as the dashboard's tabs: their order is the list's, hidden ones are not tabs. */
object Objects {
    fun tabs(r: Remonty): List<Obj> = r.objects.filter { !it.hidden }

    /** Null when it would hide the last shown object. */
    fun setHidden(r: Remonty, id: String, hidden: Boolean): Remonty? {
        if (hidden && tabs(r).none { it.id != id }) return null
        return r.copy(objects = r.objects.map { if (it.id == id) it.copy(hidden = hidden) else it })
    }

    /** Dragged to [index] (clamped); [r] itself when it stays. */
    fun moveTo(r: Remonty, id: String, index: Int): Remonty {
        val i = r.objects.indexOfFirst { it.id == id }; val j = index.coerceIn(0, r.objects.size - 1)
        if (i < 0 || i == j) return r
        return r.copy(objects = r.objects.toMutableList().apply { add(j, removeAt(i)) })
    }

    /** One place up ([by] = -1) or down (+1); [r] itself when it cannot move. */
    fun move(r: Remonty, id: String, by: Int): Remonty {
        val i = r.objects.indexOfFirst { it.id == id }; val j = i + by
        if (i < 0 || j !in r.objects.indices) return r
        return r.copy(objects = r.objects.toMutableList().apply { add(j, removeAt(i)) })
    }
}
