package ua.wristhub.core.remonty

import kotlin.math.roundToLong

/** Reshaping the plan: merge and split stages, fix the baseline, add a dependency. Every operation is logged in [Remonty.history]. */
object PlanOps {
    /** One stage per standard work type the object does not have yet, over all its rooms (undated — the plan fills in). */
    fun standardStages(r: Remonty, objId: String, newId: (String) -> String): Remonty {
        val have = r.stages.filter { it.objId == objId }.map { it.workType }.toSet()
        val add = Defaults.workTypes().filter { it !in have }.map { Stage(newId(it), objId, it) }
        return if (add.isEmpty()) r else r.copy(stages = r.stages + add)
    }

    /** In [split]'s dependentsOn: stands for the new stage's id, unknown to the caller beforehand. */
    const val NEW = "NEW"

    private fun log(r: Remonty, today: String, text: String) = r.copy(history = r.history + PlanChange(today, text))
    private fun label(s: Stage) = "«${s.workType}»"
    private fun minOf(a: String?, b: String?) = listOfNotNull(a, b).minOrNull()
    private fun maxOf(a: String?, b: String?) = listOfNotNull(a, b).maxOrNull()

    fun merge(r: Remonty, keepId: String, goneId: String, today: String): Remonty {
        val k = r.stages.single { it.id == keepId }; val g = r.stages.single { it.id == goneId }
        val bothDone = k.done && g.done
        val merged = k.copy(
            roomIds = (k.roomIds + g.roomIds).distinct(),
            budget = (k.budget.keys + g.budget.keys).associateWith { (k.budget[it] ?: 0L) + (g.budget[it] ?: 0L) },
            planStart = minOf(k.planStart, g.planStart), planEnd = maxOf(k.planEnd, g.planEnd),
            factStart = minOf(k.factStart, g.factStart),
            factEnd = if (k.factEnd != null && g.factEnd != null) maxOf(k.factEnd, g.factEnd) else null,
            done = bothDone,
            after = (k.after + g.after).filter { it != keepId && it != goneId }.distinct(),
            notes = (k.notes + g.notes).sortedBy { it.date },
        )
        val stages = r.stages.filter { it.id != goneId }.map { s ->
            if (s.id == keepId) merged else s.copy(after = s.after.map { if (it == goneId) keepId else it }.distinct())
        }
        return log(r.copy(
            stages = stages,
            expenses = r.expenses.map { if (it.stageId == goneId) it.copy(stageId = keepId) else it },
            deals = r.deals.map { if (it.stageId == goneId) it.copy(stageId = keepId) else it },
        ), today, "Злито ${label(g)} у ${label(k)}")
    }

    /**
     * [share]: the new stage's part of each category budget. [dependentsOn]: dependent stage id → which of {id, [NEW]} it waits for
     * (absent — keeps waiting for [id]). Plan dates are copied; facts stay with the original.
     */
    fun split(r: Remonty, id: String, newRoomIds: List<String>, movedExpenseIds: Set<String>, movedDealIds: Set<String>,
              share: Double, dependentsOn: Map<String, Set<String>>, today: String): Pair<Remonty, String> {
        val s = r.stages.single { it.id == id }
        var n = 2; while (r.stages.any { it.id == "$id-$n" }) n++
        val newId = "$id-$n"
        val part = s.budget.mapValues { (it.value * share).roundToLong() }
        val fresh = s.copy(id = newId, roomIds = newRoomIds, budget = part, factStart = null, factEnd = null, done = false,
            progressPct = null, notes = emptyList())
        val rest = s.copy(roomIds = s.roomIds - newRoomIds.toSet(), budget = s.budget.mapValues { it.value - (part[it.key] ?: 0L) })
        val stages = r.stages.flatMap { st ->
            when {
                st.id == id -> listOf(rest, fresh)
                id in st.after -> {
                    val on = dependentsOn[st.id]?.map { if (it == NEW) newId else it } ?: listOf(id)
                    listOf(st.copy(after = st.after.flatMap { if (it == id) on else listOf(it) }.distinct()))
                }
                else -> listOf(st)
            }
        }
        val out = r.copy(
            stages = stages,
            expenses = r.expenses.map { if (it.id in movedExpenseIds) it.copy(stageId = newId) else it },
            deals = r.deals.map { if (it.id in movedDealIds) it.copy(stageId = newId) else it },
        )
        return log(out, today, "Розділено ${label(s)}") to newId
    }

    /** [merge], or null when the two are linked through another stage (merging would close a loop). */
    fun mergeOrNull(r: Remonty, keepId: String, goneId: String, today: String): Remonty? {
        val byId = r.stages.associateBy { it.id }
        if (byId[keepId]?.capital == true || byId[goneId]?.capital == true) return null // «Придбання» stays as it is
        fun reaches(from: String, to: String, seen: MutableSet<String> = HashSet()): Boolean =
            seen.add(from) && byId[from]?.after.orEmpty().any { it == to || reaches(it, to, seen) }
        fun viaOther(a: String, b: String) = byId[a]?.after.orEmpty().any { it != b && reaches(it, b) }
        if (viaOther(keepId, goneId) || viaOther(goneId, keepId)) return null
        return merge(r, keepId, goneId, today)
    }

    /** The stage's budget from the form's fields; categories hidden from the form keep theirs. */
    fun editBudget(s: Stage, typed: Map<String, Long>, hiddenIds: Set<String>): Stage =
        s.copy(budget = s.budget.filterKeys { it in hiddenIds } + typed)

    fun fixBaseline(r: Remonty, today: String): Remonty =
        log(r.copy(baseline = Baseline(today, r.objects, r.stages)), today, "Зафіксовано план")

    /** null when it would close a loop. */
    fun addDependency(r: Remonty, stageId: String, afterId: String, today: String = java.time.LocalDate.now().toString()): Remonty? {
        if (Schedule.cycle(r.stages, stageId, afterId)) return null
        val s = r.stages.single { it.id == stageId }; val p = r.stages.single { it.id == afterId }
        return log(r.copy(stages = r.stages.map { if (it.id == stageId) it.copy(after = (it.after + afterId).distinct()) else it }),
            today, "${label(s)} після ${label(p)}")
    }
}
