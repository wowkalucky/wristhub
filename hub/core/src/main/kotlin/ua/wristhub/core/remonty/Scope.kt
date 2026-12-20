package ua.wristhub.core.remonty

/** «Ремонти» always works on one object: [current] picks it, [view] is the data as seen from it (read only — writes go to the whole). */
object RemontyScope {
    fun current(r: Remonty, saved: String?): String? = saved?.takeIf { id -> r.objects.any { it.id == id } } ?: r.objects.firstOrNull()?.id

    fun view(r: Remonty, objId: String?): Remonty = if (objId == null) r else RemontyTransfer.pick(r, setOf(objId), shared = false)
}
