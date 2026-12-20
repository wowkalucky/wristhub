package ua.wristhub.core.remonty

/**
 * Export and import by object: [pick] keeps the chosen objects (and, when asked, the expenses and deals with no object);
 * [merge] brings the chosen objects of a file in — a new one is added, one with the same id is replaced whole (its stages,
 * expenses and deals as in the file), everything else stays as it is. Categories missing here are added, rates are joined.
 */
object RemontyTransfer {
    private fun objOf(r: Remonty, stageId: String?, objId: String?) = objId ?: r.stages.firstOrNull { it.id == stageId }?.objId

    private fun objOf(r: Remonty, e: Expense) = objOf(r, e.stageId, e.objId)
    private fun objOf(r: Remonty, d: Deal) = objOf(r, d.stageId, d.objId)

    fun pick(r: Remonty, objIds: Set<String>, shared: Boolean): Remonty {
        fun keep(o: String?) = if (o == null) shared else o in objIds
        val all = r.objects.all { it.id in objIds }
        return r.copy(
            objects = r.objects.filter { it.id in objIds },
            stages = r.stages.filter { it.objId in objIds },
            expenses = r.expenses.filter { keep(objOf(r, it)) },
            deals = r.deals.filter { keep(objOf(r, it)) },
            baseline = r.baseline?.let { b -> b.copy(objects = b.objects.filter { it.id in objIds }, stages = b.stages.filter { it.objId in objIds }) }
                ?.takeIf { it.objects.isNotEmpty() || it.stages.isNotEmpty() },
            // The plan history is free text that can name any object: only with everything.
            history = if (all) r.history else emptyList(),
        )
    }

    fun merge(local: Remonty, file: Remonty, objIds: Set<String>, shared: Boolean): Remonty {
        val ids = objIds.filter { id -> file.objects.any { it.id == id } }.toSet()
        fun <T> byId(here: List<T>, there: List<T>, id: (T) -> String, mine: (T) -> Boolean, theirs: (T) -> Boolean, sharedOf: (T) -> Boolean): List<T> {
            val kept = here.filterNot(mine)
            val incoming = there.filter(theirs)
            val sharedIncoming = if (shared) there.filter(sharedOf) else emptyList()
            val sharedIds = sharedIncoming.map(id).toSet()
            return kept.map { k -> if (id(k) in sharedIds) sharedIncoming.first { id(it) == id(k) } else k } +
                incoming + sharedIncoming.filter { s -> kept.none { id(it) == id(s) } }
        }
        val objects = local.objects.map { o -> if (o.id in ids) file.objects.first { it.id == o.id } else o } +
            file.objects.filter { it.id in ids && local.objects.none { l -> l.id == it.id } }
        val stages = local.stages.filterNot { it.objId in ids } + file.stages.filter { it.objId in ids }
        val expenses = byId(local.expenses, file.expenses, { it.id }, { objOf(local, it) in ids }, { objOf(file, it) in ids }, { objOf(file, it) == null })
        val deals = byId(local.deals, file.deals, { it.id }, { objOf(local, it) in ids }, { objOf(file, it) in ids }, { objOf(file, it) == null })
        val fb = file.baseline?.takeIf { b -> b.objects.any { it.id in ids } || b.stages.any { it.objId in ids } }
        val baseline = if (fb == null) local.baseline else (local.baseline ?: Baseline(fb.date, emptyList(), emptyList())).let { b ->
            b.copy(objects = b.objects.filterNot { it.id in ids } + fb.objects.filter { it.id in ids },
                stages = b.stages.filterNot { it.objId in ids } + fb.stages.filter { it.objId in ids })
        }
        return Acquisition.ensure(local.copy(
            objects = objects, stages = stages, expenses = expenses, deals = deals, baseline = baseline,
            categories = local.categories + file.categories.filter { c -> local.categories.none { it.id == c.id } },
            rates = file.rates.fold(local.rates) { acc, r -> upsert(acc, r) },
        ))
    }

    /** «2 етапи · 1 витрата · 1 домовленість» of an object; of the expenses and deals with no object when [objId] is null. */
    fun summary(r: Remonty, objId: String?): String = listOfNotNull(
        r.stages.count { objId != null && it.objId == objId && !it.capital }.takeIf { it > 0 }?.let { plural(it, "етап", "етапи", "етапів") },
        r.expenses.count { objOf(r, it) == objId }.takeIf { it > 0 }?.let { plural(it, "витрата", "витрати", "витрат") },
        r.deals.count { objOf(r, it) == objId }.takeIf { it > 0 }?.let { plural(it, "домовленість", "домовленості", "домовленостей") },
    ).joinToString(" · ")

    fun plural(n: Int, one: String, few: String, many: String): String {
        val w = if (n % 100 in 11..14) many else when (n % 10) { 1 -> one; 2, 3, 4 -> few; else -> many }
        return "$n $w"
    }
}
