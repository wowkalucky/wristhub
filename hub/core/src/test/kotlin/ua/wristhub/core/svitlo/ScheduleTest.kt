package ua.wristhub.core.svitlo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import ua.wristhub.core.FakeTransport
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.InMemoryResponseCache
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScheduleTest {
    private fun res(name: String) = javaClass.getResource("/$name")!!.readText()
    private fun json(s: String): JsonElement = Json.parseToJsonElement(s)

    @Test fun `parses queue fixture`() {
        assertEquals(
            listOf(Day("2026-12-02", listOf(Outage(480, 630), Outage(990, 1200)))),
            Schedule.parse(json(res("by-queue-6.2.json")), "6.2"),
        )
    }

    @Test fun `account response wraps schedule in an object`() {
        val days = Schedule.parse(json(res("by-account.json")), "6.2")!!
        assertEquals("2026-12-02", days[0].date)
    }

    @Test fun `midnight crossing splits into next day, merges overlaps, sorts days`() {
        val j = json("""[{"eventDate":"03.12.2026","queues":{"1.1":[{"from":"22:00","to":"02:00"},{"from":"10:00","to":"12:00"},{"from":"11:00","to":"13:00"}]}},
            {"eventDate":"02.12.2026","queues":{"1.1":[{"from":"23:00","to":"00:00"}]}}]""")
        assertEquals(
            listOf(
                Day("2026-12-02", listOf(Outage(1380, 1440))),
                Day("2026-12-03", listOf(Outage(600, 780), Outage(1320, 1440))),
                Day("2026-12-04", listOf(Outage(0, 120))),
            ),
            Schedule.parse(j, "1.1"),
        )
    }

    @Test fun `queue missing on a day gives empty day, malformed gives null`() {
        assertEquals(listOf(Day("2026-12-02", emptyList())), Schedule.parse(json("""[{"eventDate":"02.12.2026","queues":{"6.2":[]}}]"""), "6.2"))
        assertEquals(emptyList(), Schedule.parse(json("[]"), "6.2")) // answered, nothing published
        assertNull(Schedule.parse(json("""[{"eventDate":"2.12.2026","queues":{"6.2":[]}}]"""), "6.2"))
        assertNull(Schedule.parse(json("""[{"eventDate":"02.12.2026","queues":{"6.2":[{"from":"8h","to":"10:00"}]}}]"""), "6.2"))
        assertNull(Schedule.parse(json("""{"x":1}"""), "6.2"))
    }

    @Test fun `parseTime matches the watch`() {
        assertEquals(510, Schedule.parseTime("08:30"))
        assertEquals(485, Schedule.parseTime("8:05"))
        assertEquals(1440, Schedule.parseTime("24:00"))
        for (bad in listOf("8h", "25:00", "12:60", "08:3", " 08:30", "24:01", null)) assertNull(Schedule.parseTime(bad), bad)
    }

    @Test fun `resolveQueue uses settings queue or account response`() {
        assertEquals("6.2", Schedule.resolveQueue(SvitloSettings("queue", "6.2", null), json("[]")))
        assertEquals("6.2", Schedule.resolveQueue(SvitloSettings("account", null, "12345678"), json(res("by-account.json"))))
        assertNull(Schedule.resolveQueue(SvitloSettings("account", null, "12345678"), json("""{"current":{"hasQueue":"no"}}""")))
    }

    @Test fun `fetch runs the relay and parses`() {
        val relay = HttpRelay(FakeTransport(200 to res("by-queue-6.2.json")), InMemoryResponseCache()) { 1L }
        val r = SvitloFetch(relay, MemSettings(SvitloSettings("queue", "6.2", null))).fetch()
        assertEquals("6.2", r.queue); assertEquals(2, r.days!![0].outages.size); assertNull(r.error)
        assertEquals("no-settings", SvitloFetch(relay, MemSettings(null)).fetch().error)
        val bad = HttpRelay(FakeTransport(500 to ""), InMemoryResponseCache()) { 1L }
        assertEquals("http", SvitloFetch(bad, MemSettings(SvitloSettings("queue", "6.2", null))).fetch().error)
        val off = HttpRelay(FakeTransport(null), InMemoryResponseCache()) { 1L }
        assertEquals("network", SvitloFetch(off, MemSettings(SvitloSettings("queue", "6.2", null))).fetch().error)
    }

    @Test fun `fetch reports when the body was actually fetched`() {
        val relay = HttpRelay(FakeTransport(200 to res("by-queue-6.2.json")), InMemoryResponseCache()) { 42L }
        assertEquals(42L, SvitloFetch(relay, MemSettings(SvitloSettings("queue", "6.2", null))).fetch().fetchedAt)
    }

    @Test fun `odd JSON types never throw`() {
        for (j in listOf("null", "1", "\"x\"", "[null]", "[1]", """[{"eventDate":20261202,"queues":{}}]""",
            """[{"eventDate":"02.12.2026","queues":null}]""", """[{"eventDate":"02.12.2026","queues":{"6.2":null}}]""",
            """[{"eventDate":"02.12.2026","queues":{"6.2":[null]}}]""", """[{"eventDate":"02.12.2026","queues":{"6.2":[{"from":800,"to":null}]}}]""",
            """{"schedule":null}""")) Schedule.parse(json(j), "6.2")
        assertNull(Schedule.resolveQueue(SvitloSettings("account", null, "12345678"), json("""{"current":null}""")))
        assertNull(Schedule.resolveQueue(SvitloSettings("account", null, "12345678"), json("[]")))
    }
}
