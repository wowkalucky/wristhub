package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AllocationTest {
    @Test fun allReportedDiffEqual() = assertEquals(listOf(11, 6, 5, 3, 8), Allocation.month(33, listOf(10, 5, 4, 2, 7), DiffMode.EQUAL).kwh) // D=5 → +1 each

    @Test fun allReportedDiffProportional() {
        val a = Allocation.month(33, listOf(10, 5, 4, 2, 7), DiffMode.PROPORTIONAL).kwh
        assertEquals(33, a.sum()); assertEquals(true, a[0] > a[1])
    }

    @Test fun remainderGoesToNonReporters() = assertEquals(listOf(10, 9, 4, 8, 2), Allocation.month(33, listOf(10, null, 4, null, 2), DiffMode.EQUAL).kwh) // 33-16=17 → 9+8

    @Test fun negativeRemainder() {
        val a = Allocation.month(10, listOf(8, null, 6, null, 0), DiffMode.EQUAL).kwh
        assertEquals(10, a.sum()); assertEquals(0, a[1]); assertEquals(0, a[3]); assertTrue(a.all { it >= 0 })
    }

    @Test fun negativeDifferenceNeverMakesABoxNegative() {
        val a = Allocation.month(10, listOf(9, 1, 0, 2, 1), DiffMode.EQUAL).kwh // D = -3
        assertEquals(10, a.sum()); assertTrue(a.all { it >= 0 })
    }

    @Test fun zeroTotal() = assertEquals(listOf(0, 0, 0, 0, 0), Allocation.month(0, listOf(null, null, null, null, null), DiffMode.EQUAL).kwh)

    @Test fun moneySumsToBill() {
        val bill = Money.bill(33, 1388.2008); assertEquals(45811, bill)
        assertEquals(bill, Money.split(bill, listOf(11, 6, 5, 3, 8)).sum())
        assertEquals(listOf(0L, 0L), Money.split(0, listOf(0, 0)))
    }

    @Test fun uah() { assertEquals("458,11 ₴", Money.uah(45811)); assertEquals("1 234,56 ₴", Money.uah(123456)); assertEquals("−3,10 ₴", Money.uah(-310)) }

    @Test fun splitIntLargestRemainderStable() {
        assertEquals(listOf(9L, 8L), splitInt(17, listOf(1, 1)))
        assertEquals(listOf(-3L, -2L), splitInt(-5, listOf(1, 1)))
        assertEquals(listOf(2L, 1L, 1L), splitInt(4, listOf(0, 0, 0)))
    }

    @Test fun expectedLossIsSharedByAllWhenSomeoneIsMissing() {
        // remainder 33 − 16 = 17; expected losses 5 → 1 each; the rest 12 → 6 + 6 to the two non-reporters
        val a = Allocation.month(33, listOf(10, null, 4, null, 2), DiffMode.EQUAL, expectedLoss = 5)
        assertEquals(listOf(11, 7, 5, 7, 3), a.kwh); assertEquals(listOf(1, 1, 1, 1, 1), a.tech)
    }

    @Test fun expectedLossNeverExceedsTheRemainder() {
        val a = Allocation.month(18, listOf(10, null, 4, null, 2), DiffMode.EQUAL, expectedLoss = 5)
        assertEquals(18, a.kwh.sum()); assertEquals(2, a.tech.sum()); assertEquals(0, a.kwh[1] - a.tech[1])
    }

    @Test fun everyoneReportedUsesTheActualDifference() {
        val a = Allocation.month(33, listOf(10, 5, 4, 2, 7), DiffMode.EQUAL, expectedLoss = 20)
        assertEquals(listOf(11, 6, 5, 3, 8), a.kwh); assertEquals(listOf(1, 1, 1, 1, 1), a.tech)
    }
}
