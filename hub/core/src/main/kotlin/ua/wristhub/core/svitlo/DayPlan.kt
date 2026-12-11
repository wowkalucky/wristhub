package ua.wristhub.core.svitlo

data class Segment(val from: Int, val to: Int, val power: Boolean) {
    val minutes get() = to - from
}

/** A day split into alternating power/no-power windows (00:00–24:00), for planning battery use and charging. */
data class DayPlan(val segments: List<Segment>, val offMinutes: Int) {
    companion object {
        private const val DAY_MIN = 1440

        /** [outages] are sorted and non-overlapping (as Schedule.parse returns them). */
        fun of(outages: List<Outage>): DayPlan {
            val out = mutableListOf<Segment>()
            var t = 0
            for (o in outages) {
                if (o.from > t) out += Segment(t, o.from, true)
                out += Segment(o.from, o.to, false)
                t = o.to
            }
            if (t < DAY_MIN) out += Segment(t, DAY_MIN, true)
            return DayPlan(out, outages.sumOf { it.to - it.from })
        }

        fun duration(min: Int): String {
            val h = min / 60; val m = min % 60
            return when {
                h == 0 -> "$m хв"
                m == 0 -> "$h год"
                else -> "$h год $m хв"
            }
        }
    }
}
