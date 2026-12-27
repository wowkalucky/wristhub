package ua.wristhub.core.koshel

import java.time.YearMonth

/** One line of «Плани»: a plan's due date or an app's expectation. [date] null — a month's average (it sits at the month's end). */
data class PlanItem(val date: String?, val month: String, val title: String, val kop: Long?, val paid: Boolean,
                    val average: Boolean = false, val capital: Boolean = false, val planId: String? = null, val app: String? = null,
                    /** An app's line: its [ExpLine.ref], to open the record where it lives. */ val ref: String? = null,
                    /** A plan's due the owner linked (or unlinked) by hand. */ val manual: Boolean = false)

data class PlanMonth(val month: String, val paidKop: Long, val dueKop: Long)

/** This month: planned, paid, left; the window: the total and a month's average. */
data class PlanPanel(val monthKop: Long, val paidKop: Long, val leftKop: Long, val totalKop: Long, val avgKop: Long)

/** «Плани» as one picture: plans and the apps' expectations together — the panel, six month bars, a month's days, the list. */
object KPlanView {
    fun months(today: String, n: Int = 6): List<String> =
        YearMonth.parse(today.substring(0, 7)).let { m -> (0 until n).map { m.plusMonths(it.toLong()).toString() } }

    fun items(dues: List<KPlans.Due>, lines: List<ExpLine>): List<PlanItem> =
        (dues.map { d -> PlanItem(d.date, d.date.substring(0, 7), d.plan.title, Math.abs(d.kop), d.paidBy != null, planId = d.plan.id, manual = d.manual) } +
            lines.map { l -> PlanItem(l.date, l.month, l.title, l.kop?.let { Math.abs(it) }, false, l.average, l.capital, app = l.app, ref = l.ref) })
            .sortedBy { it.date ?: "${it.month}-99" }

    fun bars(items: List<PlanItem>, months: List<String>): List<PlanMonth> = months.map { m ->
        val inM = items.filter { it.month == m }
        PlanMonth(m, inM.filter { it.paid }.sumOf { it.kop ?: 0 }, inM.filter { !it.paid }.sumOf { it.kop ?: 0 })
    }

    fun days(items: List<PlanItem>, month: String): Map<String, Long> =
        items.filter { it.month == month && it.date != null && it.kop != null }.groupBy { it.date!! }.mapValues { (_, xs) -> xs.sumOf { it.kop!! } }

    fun panel(items: List<PlanItem>, months: List<String>): PlanPanel {
        val b = bars(items, months)
        val now = b.firstOrNull() ?: PlanMonth("", 0, 0)
        val total = b.sumOf { it.paidKop + it.dueKop }
        return PlanPanel(now.paidKop + now.dueKop, now.paidKop, now.dueKop, total, if (b.isEmpty()) 0 else total / b.size)
    }

    /** A month's lines with no day (an average for the month): the calendar can't hold them, so they're listed under it. */
    fun undated(items: List<PlanItem>, month: String): List<PlanItem> = items.filter { it.month == month && it.date == null }

    /** Plans with nothing due in the window that haven't ended — a yearly payment months away stays in sight. */
    fun later(plans: List<Plan>, dues: List<KPlans.Due>, today: String): List<Plan> {
        val due = dues.map { it.plan.id }.toSet()
        return plans.filter { it.id !in due && (it.until == null || it.until >= today) && (it.kind != PlanKind.ONCE || (it.date != null && it.date > today)) }
    }

    /** [month] null — the whole window; [day] — that day only. */
    fun shown(items: List<PlanItem>, months: List<String>, month: String?, day: String?): List<PlanItem> = when {
        day != null -> items.filter { it.date == day }
        month != null -> items.filter { it.month == month }
        else -> items.filter { it.month in months }
    }
}
