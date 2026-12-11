package ua.wristhub.core.svitlo

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class OutageCalendarTest {
    private val kyiv = ZoneId.of("Europe/Kiev")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).atZone(kyiv).toInstant().toEpochMilli()
    private val days = listOf(Day("2026-12-02", listOf(Outage(480, 630), Outage(1260, 1440))))

    @Test fun `events have stable keys, Kyiv times, 24-00 ends next midnight`() {
        assertEquals(
            listOf(
                CalEvent("svitlo:6.2:2026-12-02:480-630", "⚡ Відключення · черга 6.2", ms(2026, 12, 2, 8, 0), ms(2026, 12, 2, 10, 30)),
                CalEvent("svitlo:6.2:2026-12-02:1260-1440", "⚡ Відключення · черга 6.2", ms(2026, 12, 2, 21, 0), ms(2026, 12, 3, 0, 0)),
            ),
            OutageCalendar.events("6.2", days),
        )
    }

    @Test fun `diff inserts new, deletes vanished future, keeps past and unchanged`() {
        val desired = OutageCalendar.events("6.2", days)
        val today = ms(2026, 12, 2, 0, 0)
        val existing = listOf(
            Existing(1, "svitlo:6.2:2026-12-02:480-630", ms(2026, 12, 2, 8, 0)),
            Existing(2, "svitlo:6.2:2026-12-02:600-700", ms(2026, 12, 2, 10, 0)),
            Existing(3, "svitlo:6.2:2026-12-01:480-630", ms(2026, 12, 1, 8, 0)),
        )
        assertEquals(CalOps(listOf(desired[1]), listOf(2L)), OutageCalendar.diff(desired, existing, today, setOf("2026-12-01", "2026-12-02")))
        assertEquals(CalOps(emptyList(), emptyList()), OutageCalendar.diff(desired, desired.mapIndexed { i, e -> Existing(i.toLong(), e.key, e.startMs) }, today, setOf("2026-12-02")))
    }

    @Test fun `queue change replaces titles via key including queue`() {
        val a = OutageCalendar.events("6.2", days)
        val b = OutageCalendar.events("1.1", days)
        val ops = OutageCalendar.diff(b, a.mapIndexed { i, e -> Existing(i.toLong(), e.key, e.startMs) }, ms(2026, 12, 2, 0, 0), setOf("2026-12-02"))
        assertEquals(2, ops.insert.size); assertEquals(listOf(0L, 1L), ops.delete)
    }
}

class OutageCalendarCoverageTest {
    private val kyiv = java.time.ZoneId.of("Europe/Kiev")
    private fun ms(d: Int, h: Int) = java.time.LocalDateTime.of(2026, 12, d, h, 0).atZone(kyiv).toInstant().toEpochMilli()

    @Test fun `days missing from the response are left alone`() {
        // Response covers only tomorrow: today's remaining outage must survive.
        val desired = OutageCalendar.events("6.2", listOf(Day("2026-12-03", listOf(Outage(60, 120)))))
        val existing = listOf(Existing(7, "svitlo:6.2:2026-12-02:1260-1440", ms(2, 21)))
        assertEquals(CalOps(desired, emptyList()), OutageCalendar.diff(desired, existing, ms(2, 0), setOf("2026-12-03")))
    }

    @Test fun `covered day with no outages clears that day`() {
        val existing = listOf(Existing(7, "svitlo:6.2:2026-12-02:1260-1440", ms(2, 21)))
        assertEquals(CalOps(emptyList(), listOf(7L)), OutageCalendar.diff(emptyList(), existing, ms(2, 0), setOf("2026-12-02")))
    }

    @Test fun `foreign or malformed keys are never deleted`() {
        val existing = listOf(Existing(1, "something-else", ms(2, 21)), Existing(2, "", ms(2, 22)))
        assertEquals(CalOps(emptyList(), emptyList()), OutageCalendar.diff(emptyList(), existing, ms(2, 0), setOf("2026-12-02")))
    }

    @Test fun `disabled calendar removes only future svitlo events`() {
        val existing = listOf(Existing(1, "svitlo:6.2:2026-12-01:0-60", ms(1, 0)), Existing(2, "svitlo:6.2:2026-12-02:1260-1440", ms(2, 21)), Existing(3, "x", ms(2, 22)))
        assertEquals(listOf(2L), OutageCalendar.removeFuture(existing, ms(2, 0)))
    }
}

class OutageCalendarDstTest {
    private val kyiv = java.time.ZoneId.of("Europe/Kiev")
    private fun wall(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(kyiv).toLocalDateTime().toString()

    @Test fun `spring forward keeps wall-clock times`() {
        val e = OutageCalendar.events("6.2", listOf(Day("2027-03-28", listOf(Outage(240, 360), Outage(1260, 1440)))))
        assertEquals(listOf("2027-03-28T04:00", "2027-03-28T21:00"), e.map { wall(it.startMs) })
        assertEquals(listOf("2027-03-28T06:00", "2027-03-29T00:00"), e.map { wall(it.endMs) })
    }

    @Test fun `fall back keeps wall-clock times`() {
        val e = OutageCalendar.events("6.2", listOf(Day("2026-10-25", listOf(Outage(600, 720)))))
        assertEquals("2026-10-25T10:00", wall(e[0].startMs)); assertEquals("2026-10-25T12:00", wall(e[0].endMs))
    }
}
