package ua.wristhub.core.svitlo

import ua.wristhub.core.HttpRelay
import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpTransport
import ua.wristhub.core.InMemoryResponseCache
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PoltavaTest {
    private val html = javaClass.getResource("/poe-gpv-2026-12-12.html")!!.readText()

    @Test fun parsesOutagesAndSwitchingIntervalsForAQueue() {
        val d = PoltavaSchedule.parse(html, "4.2", "2026-12-12")!!
        assertEquals(listOf(Outage(210, 240), Outage(570, 750), Outage(930, 1110), Outage(1290, 1440)), d.outages)
        assertEquals(listOf(Outage(240, 270), Outage(750, 780), Outage(1110, 1140)), d.maybe)
        assertEquals("2026-12-12", d.date)
    }

    @Test fun switchingAtMidnightIsKept() {
        assertEquals(Outage(0, 30), PoltavaSchedule.parse(html, "1.2", "2026-12-12")!!.maybe.first())
    }

    @Test fun emptyOrUnknownQueueGivesNull() {
        assertNull(PoltavaSchedule.parse("", "4.2", "2026-12-13"))
        assertNull(PoltavaSchedule.parse(html, "7.1", "2026-12-12"))
    }

    @Test fun requestPostsTheDate() {
        val r = PoltavaSchedule.request(LocalDate.of(2026, 12, 13))
        assertEquals("POST", r.method); assertEquals("https://www.poe.pl.ua/customs/newgpv-info.php", r.url)
        assertEquals("seldate=%7B%22date_in%22%3A%2213-12-2026%22%7D", r.body)
    }

    @Test fun fetchTodayAndTomorrowForPoltava() {
        val t = object : HttpTransport {
            override fun execute(req: HttpReq) = 200 to (if (req.body!!.contains("12-12-2026")) html else "")
        }
        val relay = HttpRelay(t, InMemoryResponseCache()) { 5L }
        val r = SvitloFetch(relay, MemSettings(SvitloSettings("queue", "4.2", null, "poe"))) { LocalDate.of(2026, 12, 12) }.fetch()
        assertEquals("4.2", r.queue); assertEquals(null, r.error); assertEquals(5L, r.fetchedAt)
        assertEquals(listOf("2026-12-12"), r.days!!.map { it.date }) // tomorrow not published yet
    }

    @Test fun poltavaHasNoAccountSearchYet() {
        assertNull(SvitloSettings.fromInput("account", "12345678", "poe"))
        assertEquals(SvitloSettings("queue", "4.2", null, "poe"), SvitloSettings.fromInput("queue", "4.2", "poe"))
        assertTrue(SvitloSettings.fromInput("queue", "6.2")!!.operator == "pe")
    }

    @Test fun watchGetsUnsupportedOperatorForPoltava() {
        val m = SvitloModule(MemSettings(SvitloSettings("queue", "4.2", null, "poe")))
        var reply: kotlinx.serialization.json.JsonObject? = null
        m.handle(ua.wristhub.core.Envelope(1, "svitlo", "1", "svitlo.refresh", kotlinx.serialization.json.JsonObject(emptyMap())),
            ua.wristhub.core.HubContext(HttpRelay(object : HttpTransport { override fun execute(req: HttpReq) = 200 to "" }, InMemoryResponseCache()) { 0L })) { reply = it }
        assertEquals("unsupported-operator", (reply!!["error"] as kotlinx.serialization.json.JsonPrimitive).content)
    }
}
