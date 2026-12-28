package ua.wristhub.core.koshel

import ua.wristhub.core.money.Pay
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.Charge
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Oseli
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OseliFactsTest {
    private val today = "2026-12-28"
    private fun op(id: String, date: String, kop: Long, who: String = "Тест-газ", mcc: Int? = 4900) =
        BankOp(id, "m", java.time.LocalDate.parse(date).toEpochDay() * 86400, date, kop, description = who, counter = who, mcc = mcc, source = Bank.MONO)
    private val o0 = Oseli(homes = listOf(Home("h", "Тестова", ua.wristhub.core.oseli.Kind.FLAT)), types = listOf(CType("g", "h", "Газ"), CType("w", "h", "Вода")))

    @Test fun migrationTurnsPairedChargesIntoFactsOnce() {
        val o = o0.copy(charges = listOf(Charge("a", "g", "2026-10", 800_00), Charge("b", "w", "2026-10", 1_00), Charge("c", "g", "2026-11", 900_00)))
        val k = Koshel(ops = listOf(op("o1", "2026-10-20", -800_00), op("o2", "2026-11-21", -905_00)))
        val (o2, k2) = KOseliFacts.migrate(o, k, emptyList(), today)
        val a = o2.charges.single { it.id == "a" }
        assertEquals("2026-10-20", a.date); assertEquals("o1", a.opId); assertEquals(Pay.CARD, a.pay); assertEquals(800_00L, a.kop)
        val c = o2.charges.single { it.id == "c" }
        assertEquals(905_00L, c.kop); assertEquals("2026-11", c.month)
        assertTrue(o2.charges.single { it.id == "b" }.date == null)
        assertTrue(Link("o1", "oseli:a", true) in k2.links && Link("o2", "oseli:c", true) in k2.links)
        assertEquals(today, o2.factsOn)
        assertEquals(o2 to k2, KOseliFacts.migrate(o2, k2, emptyList(), today))
    }

    @Test fun groupPaidChargesStayHistory() {
        val o = o0.copy(charges = listOf(Charge("a", "g", "2026-10", 800_00), Charge("b", "w", "2026-10", 200_00)))
        val k = Koshel(ops = listOf(op("o1", "2026-10-20", -1_000_00)))
        val (o2, k2) = KOseliFacts.migrate(o, k, emptyList(), today)
        assertTrue(o2.charges.none { it.isFact }); assertTrue(k2.links.isEmpty())
    }

    @Test fun chargePaidInPartsBecomesSeveralFacts() {
        val o = o0.copy(types = listOf(CType("r", "h", "Оренда")), charges = listOf(Charge("r1", "r", "2026-10", 10_000_00)))
        val k = Koshel(ops = listOf(op("p1", "2026-10-05", -6_000_00, "Тест Орендодавець", null), op("p2", "2026-10-06", -4_000_00, "Тест Орендодавець", null)))
        val (o2, k2) = KOseliFacts.migrate(o, k, emptyList(), today)
        assertEquals(listOf(6_000_00L, 4_000_00L), o2.charges.sortedBy { it.date }.map { it.kop })
        assertEquals(setOf("p1", "p2"), o2.charges.mapNotNull { it.opId }.toSet()); assertEquals(2, k2.links.size)
    }

    @Test fun attachMakesAFactAndALink() {
        val k = Koshel(ops = listOf(op("o", "2026-12-20", -850_00)), links = listOf(Link("o", "kolesa:x", false)))
        val (o2, k2) = KOseliFacts.attach(o0, k, k.ops.single(), "g", "f")
        assertEquals(Charge("f", "g", "2026-12", 850_00, date = "2026-12-20", opId = "o", pay = Pay.CARD), o2.charges.single())
        assertEquals(listOf(Link("o", "oseli:f", true)), k2.links)
    }

    @Test fun suggestsTheTypeOfThisPayeesLastFact() {
        val k = Koshel(ops = listOf(op("o1", "2026-10-20", -800_00), op("o2", "2026-11-20", -10_00, "Тест-вода"), op("new", "2026-12-20", -850_00)))
        val o = o0.copy(charges = listOf(Charge("f1", "g", "2026-10", 800_00, date = "2026-10-20", opId = "o1"), Charge("f2", "w", "2026-11", 10_00, date = "2026-11-20", opId = "o2")))
        assertEquals("g", KOseliFacts.suggest(o, k, k.ops.last()))
    }

    @Test fun candidatesAreUnattachedHomeOutflows() {
        val k = Koshel(ops = listOf(op("o1", "2026-12-20", -850_00), op("o2", "2026-12-21", -100_00, "Тест-кава", 5814), op("o3", "2026-12-22", -200_00),
            op("o4", "2026-12-23", -300_00)), links = listOf(Link("o3", "kolesa:x", true)))
        val o = o0.copy(skipOps = setOf("o4"))
        assertEquals(listOf("o1"), KOseliFacts.candidates(o, k, emptyList(), today).map { it.id })
    }

    @Test fun migrationWaitsForBankData() {
        val o = o0.copy(charges = listOf(Charge("a", "g", "2026-10", 800_00)))
        assertEquals(null, KOseliFacts.migrate(o, Koshel(), emptyList(), today).first.factsOn)
    }

    @Test fun candidatesStartAtTheCutover() {
        val k = Koshel(ops = listOf(op("old", "2026-11-20", -850_00), op("new", "2026-12-29", -850_00)))
        assertEquals(listOf("new"), KOseliFacts.candidates(o0.copy(factsOn = "2026-12-28"), k, emptyList(), today).map { it.id })
    }

    @Test fun suggestionKeepsTheSign() {
        val k = Koshel(ops = listOf(op("o1", "2026-10-20", -800_00, "Тест Особа"), op("in", "2026-12-20", 800_00, "Тест Особа")))
        val o = o0.copy(charges = listOf(Charge("f1", "g", "2026-10", 800_00, date = "2026-10-20", opId = "o1")))
        assertEquals(null, KOseliFacts.suggest(o, k, k.ops.last()))
    }
}
