package ua.wristhub.core.svitlo

/** One outage with its length and the power window after it; [openEnded] = the window runs to 24:00 (the next day is unknown here). */
data class OutageRow(val outage: Outage, val offMinutes: Int, val lightMinutes: Int, val openEnded: Boolean)

/** Tomorrow's outages as rows for planning battery use and charging. */
object DayPlan {
    private const val DAY_MIN = 1440

    /** [outages] are sorted and non-overlapping (as Schedule.parse returns them). */
    fun rows(outages: List<Outage>): List<OutageRow> = outages.mapIndexed { i, o ->
        val next = outages.getOrNull(i + 1)
        OutageRow(o, o.to - o.from, (next?.from ?: DAY_MIN) - o.to, next == null)
    }

    /** Hours with one decimal: 150 → "2.5". */
    fun hours(min: Int): String = "%.1f".format(java.util.Locale.ROOT, min / 60.0)
}
