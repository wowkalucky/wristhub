package ua.wristhub.core.boxes

import java.time.YearMonth

/** A month still waiting to be closed, as the home-screen widget shows it. [kwh]: the sheet's total, else the cabinet's; null = not known yet. */
data class OpenMonth(
    val month: String, val kwh: Int?, val reported: Int, val boxes: Int, val missing: List<String>,
    val ready: Boolean, val status: String,
)

object OpenMonths {
    private const val CABINET_EVERY_MS = 6 * 3600_000L

    /** «Б2» for «Бокс 2». */
    fun short(b: Box) = Regex("\\d+").find(b.name)?.value?.let { "Б$it" } ?: b.name

    /**
     * Months not closed yet, oldest first: every month after the last closed one up to the one before [now]
     * (the running month is not billed yet), plus any unclosed sheet.
     */
    fun list(l: Ledger, cabinet: Map<String, Int>, now: YearMonth): List<OpenMonth> {
        val live = l.boxes.filter { !it.technical }
        if (live.isEmpty()) return emptyList()
        val unclosed = l.months.filter { !it.closed }.map { YearMonth.parse(it.month) }.filter { it < now }
        val start = l.months.filter { it.closed }.maxOfOrNull { YearMonth.parse(it.month) }?.plusMonths(1)
            ?: unclosed.minOrNull()
            ?: live.minOf { YearMonth.parse(it.startMonth) }.plusMonths(1)
        val range = generateSequence(start) { it.plusMonths(1) }.takeWhile { it < now }.toList()
        val months = (range + unclosed).distinct().sorted().map { it.toString() }
        return months.mapIndexed { i, m ->
            val s = l.months.firstOrNull { it.month == m }
            val kwh = s?.totalKwh?.takeIf { it >= 0 } ?: cabinet[m]
            val active = Boxes.active(l, m)
            val missing = active.filter { s?.readings?.get(it.id) == null }.map { short(it) }
            val ready = kwh != null && missing.isEmpty() && i == 0
            val status = when {
                kwh == null -> "чекаємо кВт·год з кабінету"
                missing.isNotEmpty() -> "не подали: ${missing.joinToString(", ")}"
                i > 0 -> "усі подали · спершу закрий ${Boxes.monthName(months[0])}"
                else -> "усі подали — можна закривати"
            }
            OpenMonth(m, kwh, active.size - missing.size, active.size, missing, ready, status)
        }
    }

    /** kWh of the [n] months before [month] that have a figure (the sheet's, else the cabinet's), oldest first — the widget's mini chart. */
    fun history(l: Ledger, cabinet: Map<String, Int>, month: String, n: Int): List<Pair<String, Int>> {
        val m = YearMonth.parse(month)
        return (n downTo 1).map { m.minusMonths(it.toLong()).toString() }.mapNotNull { k ->
            (l.months.firstOrNull { it.month == k }?.totalKwh?.takeIf { it >= 0 } ?: cabinet[k])?.let { k to it }
        }
    }

    /** Ask the cabinet in the background only while an open month still has no kWh, and at most once in 6 hours. */
    fun cabinetDue(l: Ledger, cabinet: Map<String, Int>, lastTryMs: Long, nowMs: Long, now: YearMonth): Boolean =
        nowMs - lastTryMs >= CABINET_EVERY_MS && list(l, cabinet, now).any { it.kwh == null }

    /** Fresh cabinet totals into open sheets — only where the total is empty or is the cabinet's own earlier value, never one typed by hand. */
    fun applyCabinet(l: Ledger, previous: Map<String, Int>, fresh: Map<String, Int>): Ledger = l.copy(months = l.months.map { s ->
        val v = fresh[s.month]
        if (s.closed || v == null || !(s.totalKwh < 0 || s.totalKwh == previous[s.month])) s else s.copy(totalKwh = v)
    })
}
