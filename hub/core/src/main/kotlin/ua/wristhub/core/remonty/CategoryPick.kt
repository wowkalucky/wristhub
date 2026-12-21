package ua.wristhub.core.remonty

/** Stage first, then category: the stage's budget categories lead (largest first), the rest keep their order. */
object CategoryPick {
    fun order(r: Remonty, stageId: String?): List<Category> {
        val shown = r.categories.filter { !it.hidden }
        val budget = r.stages.firstOrNull { it.id == stageId }?.budget.orEmpty().filterValues { it > 0 }
        val lead = budget.entries.sortedByDescending { it.value }.mapNotNull { (id, _) -> shown.firstOrNull { it.id == id } }
        return lead + shown.filter { it !in lead }
    }

    /** «Придбання» → «Документи»; otherwise the stage's largest budget category; null when the stage has none. */
    fun suggest(r: Remonty, stageId: String?): String? {
        val s = r.stages.firstOrNull { it.id == stageId } ?: return null
        if (s.capital) return r.categories.firstOrNull { it.id == "docs" }?.id
        return s.budget.filterValues { it > 0 }.maxByOrNull { it.value }?.key?.takeIf { id -> r.categories.any { it.id == id && !it.hidden } }
    }
}
