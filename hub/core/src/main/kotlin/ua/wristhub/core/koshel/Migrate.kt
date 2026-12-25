package ua.wristhub.core.koshel

/** Data of older versions brought up to date on load: «Благодійність» became «Добрі справи»; «Батькам» became the group «Допомога батькам». */
object KMigrate {
    private val RENAMED = mapOf("gifts.charity" to "good.deeds", "people.parents" to "parents.help")
    private fun c(id: String) = RENAMED[id] ?: id
    private fun cn(id: String?) = id?.let { RENAMED[it] ?: it }

    fun upgrade(k: Koshel): Koshel {
        val any = k.manual.any { it.category in RENAMED } || k.plans.any { it.category in RENAMED } || k.rules.any { it.category in RENAMED } ||
            k.marks.any { it.category in RENAMED } || k.splits.any { s -> s.parts.any { it.category in RENAMED } }
        if (!any) return k
        return k.copy(
            manual = k.manual.map { it.copy(category = c(it.category)) },
            plans = k.plans.map { it.copy(category = c(it.category)) },
            rules = k.rules.map { it.copy(category = c(it.category)) },
            marks = k.marks.map { it.copy(category = cn(it.category)) },
            splits = k.splits.map { s -> s.copy(parts = s.parts.map { it.copy(category = c(it.category)) }) },
        )
    }
}
