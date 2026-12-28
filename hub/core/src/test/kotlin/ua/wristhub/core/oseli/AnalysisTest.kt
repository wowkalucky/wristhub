package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnalysisTest {
    private val home = Home("h", "Тестова", Kind.FLAT)
    private val gas = CType("g", "h", "Газ", basis = Basis.METERED, unit = "м³")
    private val el = CType("e", "h", "Світло", basis = Basis.METERED, unit = "кВт·год", zones = 2)
    private val water = CType("w", "h", "Вода", basis = Basis.METERED, unit = "м³")
    private val repair = CType("r", "h", "Ремонт техніки", irregular = true)
    private val rent = CType("i", "h", "Оренда (дохід)", sign = Sign.INCOME)
    private var n = 0
    private fun c(t: String, m: String, uah: Long, qty: Double? = null, price: Long? = null, qn: Double? = null, pn: Long? = null) =
        Charge("c${n++}", t, m, uah * 100, qty = qty, priceKop = price, qtyNight = qn, priceNightKop = pn)
    private fun o(vararg cs: Charge, h: Home = home) = Oseli(homes = listOf(h), types = listOf(gas, el, water, repair, rent), charges = cs.toList())
    private fun months(from: String, n: Int) = (0 until n).map { java.time.YearMonth.parse(from).plusMonths(it.toLong()).toString() }
    private val hs = setOf("h")

    @Test fun windowEndsAtNewestMonth() {
        val x = o(*months("2026-03", 9).map { c("g", it, 100) }.toTypedArray())
        assertEquals(months("2025-12", 12), OAnalysis.window(x, hs))
        assertEquals(months("2025-12", 12), OAnalysis.window(x.copy(charges = x.charges + c("g", "2025-01", 5)), hs))
        assertEquals(emptyList(), OAnalysis.window(Oseli(homes = listOf(home)), hs))
    }

    @Test fun windowRespectsSinceUntil() {
        val x = o(*months("2026-01", 11).map { c("g", it, 100) }.toTypedArray(), h = home.copy(since = "2026-06"))
        assertEquals(months("2026-06", 6), OAnalysis.window(x, hs))
        val y = o(*months("2026-01", 11).map { c("g", it, 100) }.toTypedArray(), h = home.copy(until = "2026-08"))
        assertEquals(months("2025-09", 12), OAnalysis.window(y, hs))
    }

    @Test fun avgSkipsMissingMonths() {
        val x = o(c("g", "2026-09", 1000), c("g", "2026-11", 3000))
        assertEquals(2000_00L, OAnalysis.typeAvg(x, "g", OAnalysis.window(x, hs)))
        assertNull(OAnalysis.typeAvg(x, "w", OAnalysis.window(x, hs)))
    }

    @Test fun monthTotalsSigned() {
        val x = o(c("g", "2026-11", 1000), c("g", "2026-11", 50), c("i", "2026-11", 8000))
        assertEquals(mapOf("g" to 1050_00L, "i" to -8000_00L), OAnalysis.monthTotals(x, hs, listOf("2026-11"))["2026-11"])
    }

    @Test fun summaryNetsIncome() {
        val x = o(c("e", "2026-10", 1000), c("e", "2026-11", 1000), c("i", "2026-11", 8000))
        val s = OAnalysis.summary(x, hs, OAnalysis.window(x, hs))
        assertEquals(1000_00L, s.avgExpense); assertEquals(8000_00L, s.avgIncome); assertEquals(-7000_00L, s.net); assertEquals(2000_00L, s.year)
    }

    @Test fun incompleteWhenRegularMissing() {
        val x = o(c("w", "2026-08", 100), c("w", "2026-09", 100), c("w", "2026-10", 100), c("r", "2026-08", 500), c("r", "2026-09", 500), c("g", "2026-11", 1))
        assertEquals(listOf("w"), OAnalysis.incomplete(x, "h", "2026-11"))
        assertEquals(emptyList(), OAnalysis.incomplete(x.copy(types = x.types.map { if (it.id == "w") it.copy(hidden = true) else it }), "h", "2026-11"))
    }

    @Test fun capitalAandB() {
        val h = home.copy(capital = listOf(Capital("k", "2020-01-10", CapWhat.BUY, 2_000_000_00)))
        val x = o(*months("2025-12", 12).map { c("g", it, 8000) }.toTypedArray(), h = h)
        val cap = OAnalysis.capital(x, "h")!!
        assertEquals(4.8, cap.upkeepPctYear!!, 0.001)
        assertEquals(2_000_000_00L + 12 * 8000_00L, cap.ownershipKop)
        assertEquals("2020-01", cap.since)
        assertNull(OAnalysis.capital(o(c("g", "2026-01", 1)), "h"))
    }

    @Test fun yoyDecomposition() {
        val x = o(c("g", "2025-11", 800, 100.0, 800), c("g", "2026-11", 1200, 120.0, 1000))
        val ch = OAnalysis.yoy(x, "g", "2026-11")!!
        assertEquals(400_00L, ch.dKop); assertEquals(160_00L, ch.byQty); assertEquals(240_00L, ch.byPrice)
        assertNull(OAnalysis.yoy(x, "g", "2026-10"))
    }

    @Test fun yoyTwoZones() {
        val x = o(c("e", "2025-11", 0, 100.0, 400, 50.0, 200), c("e", "2026-11", 0, 120.0, 432, 60.0, 216))
        val ch = OAnalysis.yoy(x, "e", "2026-11")!!
        assertEquals(ch.dKop, ch.byQty + ch.byPrice)
        assertTrue(ch.byQty > 0 && ch.byPrice > 0)
    }

    @Test fun seasonalNeedsThirteen() {
        val twelve = o(*months("2025-12", 12).map { c("g", it, 100) }.toTypedArray())
        assertNull(OAnalysis.seasonal(twelve, "g"))
        val thirteen = o(*months("2025-11", 13).map { c("g", it, 100) }.toTypedArray())
        assertEquals((1..12).toSet(), OAnalysis.seasonal(thirteen, "g")!!.keys)
    }

    @Test fun irregularTypeSpreadsOverTheWholeWindow() {
        val land = CType("l", "h", "Плата за землю", irregular = true)
        val x = Oseli(homes = listOf(home), types = listOf(gas, land), charges = listOf(
            Charge("a", "g", "2026-01", 1200_00), Charge("b", "g", "2026-12", 1200_00), Charge("c", "l", "2026-07", 2400_00)))
        val months = OAnalysis.window(x, setOf("h"))
        assertEquals(12, months.size)
        assertEquals(200_00L, OAnalysis.typeAvg(x, "l", months))   // a yearly fee: 2 400 a year is 200 a month, not 2 400
        assertEquals(1200_00L, OAnalysis.typeAvg(x, "g", months))  // regular types still average their months with data
    }

    @Test fun yearlyTypeIsSpreadOverTheWindow() {
        val tax = CType("tx", "h", "Податок", yearMonth = 6)
        val x = Oseli(homes = listOf(home), types = listOf(tax), charges = listOf(c("tx", "2026-06", 1200)))
        assertEquals(100_00L, OAnalysis.typeAvg(x, "tx", months("2026-01", 12)))
    }

    @Test fun capitalAddsTheIncomingBuild() {
        val x = o(c("g", "2026-10", 100), h = home.copy(buildId = "b1", since = "2026-01"))
        val cap = OAnalysis.capital(x, "h", buildKop = 50_000_00)!!
        assertEquals(50_000_00L, cap.investedKop)
        assertNull(OAnalysis.capital(x, "h"))
    }

    @Test fun buildSpentCountsDollarsAtTheirDay() {
        val r = ua.wristhub.core.builds.Builds(objects = listOf(ua.wristhub.core.builds.Obj("o", "Тест")), categories = listOf(ua.wristhub.core.builds.Category("work", "Робота")),
            expenses = listOf(ua.wristhub.core.builds.Expense("e1", "2026-02-01", 100_00, catId = "work", objId = "o"),
                ua.wristhub.core.builds.Expense("e2", "2026-02-02", 0, usdCents = 10_00, catId = "work", objId = "o")))
        assertEquals(100_00L + 400_00L, ua.wristhub.core.builds.Money.objectSpentKop(r, "o") { _, c -> c * 40 })
    }
}
