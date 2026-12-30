package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CapitalTest {
    private val today = "2026-12-28"
    private fun op(id: String, date: String, kop: Long) = BankOp(id, "m", 0, date, kop, description = "Тест", source = Bank.MONO)
    private fun rec(ref: String, kop: Long, capital: Boolean) = AppRecord(ref, "builds", "2026-11-05", false, kop, "renovation.all", "Будови", capital)

    @Test fun aPairedCapitalRecordMarksItsOperation() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)))
        val k2 = KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, true)), today))
        assertEquals(listOf(OpMark("o", capital = true, capitalRef = "builds:e")), k2.marks)
        // Source switched off: the record is gone, the operation stays capital.
        val life = KLife.analyse(k2, emptyList(), today)
        assertTrue(life.entries.single().capital)
    }

    @Test fun anAutomaticMarkGoesWhenTheRecordIsNoLongerCapital() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)), marks = listOf(OpMark("o", capital = true, capitalRef = "builds:e")))
        val k2 = KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, false)), today))
        assertTrue(k2.marks.isEmpty())
    }

    @Test fun theOwnersMarkIsNeverTouched() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)), marks = listOf(OpMark("o", capital = false)))
        assertSame(k, KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, true)), today)))
    }

    @Test fun nothingToChangeKeepsTheSameData() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)))
        assertSame(k, KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, false)), today)))
    }

    @Test fun aRejectedPairClearsItsAutomaticMark() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)), marks = listOf(OpMark("o", capital = true, capitalRef = "builds:e")),
            links = listOf(Link("o", "builds:e", false)))
        assertTrue(KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, true)), today)).marks.isEmpty())
    }

    @Test fun aRecordGoneFromAnAppThatIsOnClearsTheMark() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)), marks = listOf(OpMark("o", capital = true, capitalRef = "builds:e")))
        assertTrue(KCapital.sync(k, KPairs.pair(k, emptyList(), today), on = setOf("builds")).marks.isEmpty())
        assertSame(k, KCapital.sync(k, KPairs.pair(k, emptyList(), today), on = setOf("kolesa")))
    }

    @Test fun clearingAnAutomaticMarkKeepsTransit() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)), marks = listOf(OpMark("o", capital = true, capitalRef = "builds:e", transitFor = "in")))
        assertEquals(listOf(OpMark("o", transitFor = "in")), KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, false)), today)).marks)
    }

    @Test fun clearingAnAutomaticMarkKeepsTheSource() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -500_00)), marks = listOf(OpMark("o", capital = true, capitalRef = "builds:e", source = "rg")))
        assertEquals(listOf(OpMark("o", source = "rg")), KCapital.sync(k, KPairs.pair(k, listOf(rec("builds:e", 500_00, false)), today)).marks)
    }
}
