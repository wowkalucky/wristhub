package ua.wristhub.core.remonty

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.boolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import ua.wristhub.core.Envelope
import ua.wristhub.core.HubContext

/** The watch's summary of one object: stages, money, what is due next. */
class WatchSummaryTest {
    private val today = "2026-12-20"
    private val obj = Obj("a", "Квартира", areaM2 = 10.0)
    private val r = Acquisition.ensure(Remonty(objects = listOf(obj, Obj("b", "Комора")), categories = Defaults.categories(),
        rates = listOf(DayRate("2026-11-01", RateSource.NBU, 40.0), DayRate(today, RateSource.NBU, 40.0)),
        stages = listOf(
            Stage("s1", "a", "Демонтаж", factStart = "2026-11-01", factEnd = "2026-11-20", done = true),
            Stage("s2", "a", "Стяжка", planStart = "2026-12-01", planEnd = "2027-01-31", budget = mapOf("mat" to 3_100_00)),
            Stage("s3", "a", "Плитка", planStart = "2027-03-01", planEnd = "2027-03-31", budget = mapOf("mat" to 2_000_00)),
            Stage("s4", "a", "Стеля", budget = mapOf("mat" to 500_00)),
            Stage("sb", "b", "Полиці")),
        expenses = listOf(Expense("e1", "2026-11-05", 1_000_00, catId = "work", objId = "a", stageId = "s1"),
            Expense("e2", "2026-12-01", 400_00, catId = "furn", objId = "a", dealId = "d")),
        deals = listOf(Deal("d", "Меблі", objId = "a", catId = "furn", totalKop = 1_200_00,
            planned = listOf(Planned("2026-12-01", 400_00), Planned("2027-01-15", 800_00)))),
        usd = true)) // these cases read the dollars too («Подвійний облік у USD» on)

    private fun sum(): JsonObject = RemontyWatch.summary(r, "a", today)

    @Test fun stagesByScheduleDoneUnderWayAhead() {
        val s = sum()
        assertEquals("Квартира", s["o"]!!.jsonPrimitive.content)
        assertEquals(listOf(2, 1, 0, 0), s["st"]!!.jsonArray.map { it.jsonPrimitive.int }, "Придбання and other objects left out")
    }

    @Test fun noDollarsWhenDualOff() {
        val j = RemontyWatch.summary(r.copy(usd = false), "a", today)
        kotlin.test.assertFalse("usd" in j || "fcu" in j || "m2u" in j, j.toString())
        kotlin.test.assertTrue("usd" in RemontyWatch.summary(r.copy(usd = true), "a", today))
    }

    @Test fun moneyInWholeHryvnias() {
        val s = sum()
        assertEquals(1_400L, s["paid"]!!.jsonPrimitive.long)
        assertEquals(800L, s["com"]!!.jsonPrimitive.long)
        assertEquals(s["paid"]!!.jsonPrimitive.long + s["com"]!!.jsonPrimitive.long + s["exp"]!!.jsonPrimitive.long, s["fc"]!!.jsonPrimitive.long)
        assertEquals(35L, s["usd"]!!.jsonPrimitive.long) // 1 400 ₴ at 40
        assertEquals(195L, s["fcu"]!!.jsonPrimitive.long) // the forecast total in $: paid at day rates, the rest at today's (7 800 ₴ at 40)
        assertEquals(listOf(140L, s["fc"]!!.jsonPrimitive.long / 10), s["m2"]!!.jsonArray.map { it.jsonPrimitive.long })
    }

    @Test fun nextIsDatedPaymentsThenStageMoneyByMonth() {
        val n = sum()["next"]!!.jsonArray.map { it.jsonObject }
        assertEquals(3, n.size)
        // Стяжка's money is due from this month, the furniture payment on 15.01, then Плитка in March; undated Стеля waits.
        assertEquals(listOf("гру", "15.01", "бер"), n.map { it["d"]!!.jsonPrimitive.content })
        assertEquals(listOf("Стяжка", "Меблі", "Плитка"), n.map { it["t"]!!.jsonPrimitive.content })
        assertEquals(listOf(true, false, true), n.map { it["a"]!!.jsonPrimitive.boolean })
        assertEquals(800L, n[1]["k"]!!.jsonPrimitive.long)
    }

    private val ctx = HubContext(ua.wristhub.core.HttpRelay(object : ua.wristhub.core.HttpTransport { override fun execute(req: ua.wristhub.core.HttpReq) = 200 to "" }, ua.wristhub.core.InMemoryResponseCache()) { 0L })

    @Test fun timing() {
        val t = sum()["tm"]!!.jsonObject
        assertEquals("2026-11-01", t["f"]!!.jsonPrimitive.content); assertEquals("2027-03-31", t["t"]!!.jsonPrimitive.content)
        assertEquals(151, t["n"]!!.jsonPrimitive.int); assertEquals(50, t["e"]!!.jsonPrimitive.int)
        assertEquals(listOf("Стяжка", "42"), t["cur"]!!.jsonArray.map { it.jsonPrimitive.content }) // days left to 31.01
        assertEquals(listOf("Плитка", "01.03"), t["nx"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun ringSharesPerStage() {
        val s = sum()
        // [progress %, paid %] per stage, in the ring's order: Демонтаж done and paid; Стяжка 20 days of 62, nothing paid; the rest ahead.
        assertEquals(listOf(listOf(100, 100), listOf(32, 0), listOf(0, 0), listOf(0, 0)), s["sg"]!!.jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.int } })
        assertEquals(4L, s["m2u"]!!.jsonPrimitive.long) // $35 paid over 10 m², rounded
    }

    @Test fun overBudgetFlag() {
        assertEquals(false, sum()["ob"]!!.jsonPrimitive.boolean, "no total budget — not over")
        val tight = r.copy(objects = r.objects.map { if (it.id == "a") it.copy(budgetKop = 1_000_00) else it })
        assertEquals(true, RemontyWatch.summary(tight, "a", today)["ob"]!!.jsonPrimitive.boolean)
        val roomy = r.copy(objects = r.objects.map { if (it.id == "a") it.copy(budgetKop = 1_000_000_00) else it })
        assertEquals(false, RemontyWatch.summary(roomy, "a", today)["ob"]!!.jsonPrimitive.boolean)
    }

    @Test fun moduleAnswersOrIsOff() {
        var got: JsonObject? = null
        val on = object : RemontySource { override fun enabled() = true; override fun data() = r; override fun objId() = "a"; override fun today() = today }
        RemontyModule(on).handle(Envelope(1, "remonty", "1", "remonty.state", JsonObject(emptyMap())), ctx) { got = it }
        assertEquals("Квартира", got!!["o"]!!.jsonPrimitive.content)
        val off = object : RemontySource by on { override fun enabled() = false }
        RemontyModule(off).handle(Envelope(1, "remonty", "1", "remonty.state", JsonObject(emptyMap())), ctx) { got = it }
        assertTrue(got!!["off"]!!.jsonPrimitive.boolean)
    }
}
