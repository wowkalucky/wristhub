package ua.wristhub.core.boxes

import java.time.YearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.HubContext
import ua.wristhub.core.Router
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoxesModuleTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"), Box("t", "Технічне", 0, "2026-09", technical = true))
    private fun sheet(m: String, total: Int, vararg r: Pair<String, Int?>) = MonthSheet(m, total, 1000.0, mapOf(*r))
    private val closedOct = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to 215))), "2026-10")

    private class Src(var on: Boolean, var l: Ledger, var cab: Map<String, Int> = emptyMap(), var now: YearMonth) : BoxesSource {
        override fun enabled() = on
        override fun ledger() = l
        override fun cabinet() = cab
        override fun now() = now
    }

    private fun ask(src: BoxesSource, type: String = "boxes.state"): JsonObject {
        var out: String? = null
        Router(listOf(BoxesModule(src)), HubContext(HttpRelay(ua.wristhub.core.FakeTransport(null), ua.wristhub.core.InMemoryResponseCache()) { 0L }))
            .dispatch("""{"v":1,"app":"boxes","id":"1","type":"$type","payload":{}}""", "boxes") { out = it }
        return Json.parseToJsonElement(out!!).jsonObject
    }

    @Test fun openMonthsWithBoxesAndTheUndistributed() {
        val l = closedOct.copy(months = closedOct.months + sheet("2026-11", 42, "b1" to 120, "b2" to null))
        val r = ask(Src(true, l, now = YearMonth.of(2027, 1)))
        assertEquals("boxes.state.res", r["type"].toString().trim('"'))
        assertEquals(
            """{"now":"2027-01","n":2,"months":[{"m":"2026-11","k":42,"b":["1","2"],"x":["2"]},{"m":"2026-12","b":["1","2"],"x":["1","2"]}]}""",
            r["payload"].toString(),
        )
    }

    @Test fun allClosedSendsTheCurrentMonthAndBoxCount() {
        assertEquals("""{"now":"2026-11","n":2,"months":[]}""", ask(Src(true, closedOct, now = YearMonth.of(2026, 11)))["payload"].toString())
    }

    @Test fun switchedOffInLab() {
        assertEquals("""{"off":true}""", ask(Src(false, closedOct, now = YearMonth.of(2026, 11)))["payload"].toString())
    }

    @Test fun unknownTypeIsAnError() {
        assertTrue(ask(Src(true, closedOct, now = YearMonth.of(2026, 11)), "boxes.nope")["payload"].toString().contains("unknown-type"))
    }

    @Test fun replyStaysFarBelowTheWatchLimit() {
        val many = (1..12).map { Box("b$it", "Бокс $it", 0, "2025-01") }
        val r = ask(Src(true, Ledger(many), now = YearMonth.of(2026, 12)))
        assertTrue(r.toString().length < 4096, "${r.toString().length} chars")
    }
}
