package ua.wristhub.core.oseli

import ua.wristhub.core.money.Pay
import kotlin.test.Test
import kotlin.test.assertEquals

class FactsTest {
    private val o0 = Oseli(homes = listOf(Home("h", "Тестова", Kind.FLAT)), types = listOf(CType("g", "h", "Газ"), CType("w", "h", "Вода")))
    private fun legacy(id: String, t: String, m: String, kop: Long) = Charge(id, t, m, kop)
    private fun fact(id: String, t: String, date: String, kop: Long) = Charge(id, t, date.take(7), kop, date = date, opId = "op-$id", pay = Pay.CARD)

    @Test fun legacyCountsOnlyBeforeTheTypesFirstFact() {
        val o = o0.copy(charges = listOf(legacy("a", "g", "2026-08", 100), legacy("b", "g", "2026-09", 100), legacy("c", "g", "2026-10", 100),
            fact("f", "g", "2026-09-20", 120), legacy("d", "w", "2026-10", 50)))
        assertEquals(listOf("a", "f", "d"), OFacts.counted(o).map { it.id })
    }

    @Test fun analysisUsesCounted() {
        val o = o0.copy(charges = listOf(legacy("a", "g", "2026-09", 100), fact("f", "g", "2026-09-20", 120)))
        assertEquals(mapOf("2026-09" to mapOf("g" to 120L)), OAnalysis.monthTotals(o, setOf("h"), listOf("2026-09")))
    }

    @Test fun isFact() {
        assertEquals(true, fact("f", "g", "2026-09-20", 1).isFact); assertEquals(false, legacy("a", "g", "2026-09", 1).isFact)
    }

    @Test fun afterMigrationOldMonthsCountUpToTheCutoverWhereNoFactIs() {
        val o = o0.copy(factsOn = "2026-12-28", charges = listOf(fact("m", "g", "2026-03-20", 100), legacy("a", "g", "2026-04", 100), legacy("b", "g", "2026-03", 100),
            legacy("c", "g", "2026-12", 100), fact("n", "g", "2027-01-20", 100)))
        assertEquals(listOf("m", "a", "n"), OFacts.counted(o).map { it.id })
    }
}
