package ua.wristhub.core.svitlo

import java.time.ZonedDateTime

data class Arc(val from: Int, val to: Int, val color: String, val dashed: Boolean = false)

/** Everything the phone screen and the widget draw (port of the watch's view.js). */
data class Screen(
    val bulb: String, // on | off | unknown
    val stateText: String,
    val stateColor: String,
    val track: String,
    val arcs: List<Arc>,
    val nowMin: Int?,
    val line1: String,
    val line2: String,
    val line2Warn: Boolean,
    val short: String, // one-line summary for the widget
    val minutesToChange: Int?, // until the next on/off switch, when known
    val elapsed: String? = null, // «нема вже 1 год 10 хв · буде через 2 год 20 хв»
)

object ScreenModel {
    const val OUTAGE = "#FF7A1A"; const val PAST = "#7A4A2A"; const val GREY = "#3A4048"
    const val TRACK = "#1E2A22"; const val TRACK_DIM = "#22262B"
    const val FREE = "#4CC38A" // whole ring when the day has no outages at all (main green of the app)
    private fun track(day: Day?) = if (day != null && day.outages.isEmpty() && day.maybe.isEmpty()) FREE else TRACK
    const val ON = "#FFC940"; const val OFF = "#FF9A52"; const val NEUTRAL = "#C9D1DA"

    fun errorText(err: String?) = when (err) {
        "not-found" -> "Рахунок не знайдено — перевір номер"
        "network" -> "Немає мережі — спробую пізніше"
        "http", "parse" -> "Сервер недоступний — спробую пізніше"
        "nodata" -> "Розклад для черги не опубліковано"
        else -> null
    }

    private fun placeholder(state: String, line1: String, short: String) =
        Screen("unknown", state, NEUTRAL, TRACK_DIM, emptyList(), null, line1, "", false, short, null)

    fun build(hasSettings: Boolean, queue: String, days: List<Day>?, fetchedAt: Long?, now: ZonedDateTime, refreshing: Boolean, error: String?): Screen {
        if (!hasSettings) return placeholder("немає налаштувань", "Вкажи чергу або рахунок у ⚙", "налаштуй у WristHub")
        if (days == null) return placeholder(if (refreshing) "оновлюю…" else "немає даних",
            errorText(error) ?: if (queue.isEmpty()) "" else "Черга $queue", "немає даних")

        val nowMin = now.hour * 60 + now.minute
        val st = PowerState.compute(days, now.toLocalDate(), nowMin, now.toInstant().toEpochMilli(), fetchedAt)
        val updated = PowerState.updatedLine(fetchedAt, now) + if (refreshing) " · оновлюю…" else ""
        val line1 = PowerState.statusLine(queue, st)
        if (st.kind == "none") return Screen("none", "без відключень", ON, FREE, emptyList(), nowMin, line1, updated, false, "без відключень", null)
        if (st.kind == "unknown") {
            val stale = st.reason == "stale"
            return Screen("unknown", "стан невідомий", NEUTRAL, TRACK_DIM,
                (st.today?.outages?.map { Arc(it.from, it.to, GREY) } ?: emptyList()) +
                    (st.today?.maybe?.map { Arc(it.from, it.to, GREY, dashed = true) } ?: emptyList()), null,
                line1, updated + if (stale) " · дані застарілі" else "", stale,
                if (stale) "дані застарілі" else "немає даних", null)
        }
        fun split(o: Outage, dashed: Boolean) = when {
            o.to <= nowMin -> listOf(Arc(o.from, o.to, PAST, dashed))
            o.from < nowMin -> listOf(Arc(o.from, nowMin, PAST, dashed), Arc(nowMin, o.to, OUTAGE, dashed))
            else -> listOf(Arc(o.from, o.to, OUTAGE, dashed))
        }
        val arcs = st.today!!.outages.flatMap { split(it, false) } + st.today.maybe.flatMap { split(it, true) }
        val n = st.next
        if (st.kind == "maybe") {
            val left = n!!.atMin - nowMin
            return Screen("off", "вмикають…", OFF, TRACK, arcs, nowMin, line1, updated, false,
                "з'явиться до " + PowerState.hhmm(n.atMin % 1440), left, "буде через " + duration(left))
        }
        val short = when {
            n == null -> if (st.reason == "empty") "без відключень" else "світло є"
            else -> (if (n.toOn) "увімкнуть " else "наступне ") + (if (n.dayOffset == 1) "завтра " else "") + PowerState.hhmm(n.atMin % 1440)
        }
        val on = st.kind == "on"
        val remaining = n?.let { it.dayOffset * 1440 + it.atMin - nowMin }
        val since = since(days, now.toLocalDate().toString(), now.toLocalDate().minusDays(1).toString(), nowMin, on)
        val elapsed = listOfNotNull(
            since?.let { (if (on) "є вже " else "нема вже ") + duration(it) },
            remaining?.let { (if (on) "зникне через " else "буде через ") + duration(it) },
        ).joinToString(" · ").ifEmpty { null }
        return Screen(st.kind, if (on) "світло є" else "немає світла", if (on) ON else OFF, track(st.today), arcs, nowMin,
            line1, updated, false, short, remaining, elapsed)
    }

    /** Tomorrow's ring (port of the watch's dayOffset = 1 view): no bulb, no «now», all outages bright. */
    fun tomorrow(queue: String, days: List<Day>?, fetchedAt: Long?, now: ZonedDateTime): Screen {
        val date = now.toLocalDate().plusDays(1)
        val day = days?.firstOrNull { it.date == date.toString() }
        val line1 = "Черга $queue · завтра %02d.%02d".format(date.dayOfMonth, date.monthValue)
        val stale = fetchedAt == null || now.toInstant().toEpochMilli() - fetchedAt > PowerState.STALE_MS
        fun arcs(color: String) = (day?.outages?.map { Arc(it.from, it.to, color) } ?: emptyList()) +
            (day?.maybe?.map { Arc(it.from, it.to, color, dashed = true) } ?: emptyList())
        if (stale) return Screen("none", "завтра", NEUTRAL, TRACK_DIM, arcs(GREY), null, line1,
            PowerState.updatedLine(fetchedAt, now) + " · дані застарілі", true, "дані застарілі", null)
        val line2 = when {
            days != null && days.isEmpty() -> "графіків не публікують"
            day == null -> "розкладу ще немає"
            day.outages.isEmpty() -> "відключень не заплановано"
            else -> "перше: " + PowerState.hhmm(day.outages[0].from) + "–" + PowerState.hhmm(day.outages[0].to)
        }
        return Screen("none", "завтра", NEUTRAL, track(day), arcs(OUTAGE), null, line1, line2, false, line2, null)
    }

    /** Minutes the current state has lasted, looking into yesterday when it started there; null when unknown. */
    private fun since(days: List<Day>, today: String, yesterday: String, nowMin: Int, on: Boolean): Int? {
        val t = days.firstOrNull { it.date == today }?.outages ?: return null
        val y = days.firstOrNull { it.date == yesterday }?.outages
        if (!on) {
            val o = t.firstOrNull { nowMin >= it.from && nowMin < it.to } ?: return null
            val last = y?.lastOrNull()
            val start = if (o.from == 0 && last != null && last.to == 1440) last.from - 1440 else o.from
            return nowMin - start
        }
        val tails = days.firstOrNull { it.date == today }?.maybe ?: emptyList()
        t.lastOrNull { it.to <= nowMin }?.let { o -> return nowMin - (tails.firstOrNull { it.from == o.to }?.to ?: o.to) }
        val last = y?.lastOrNull() ?: return null // no data for yesterday (or no outages there): start unknown
        return nowMin + (1440 - last.to)
    }

    fun duration(min: Int): String {
        val h = min / 60; val m = min % 60
        return when { h == 0 -> "$m хв"; m == 0 -> "$h год"; else -> "$h год $m хв" }
    }
}
