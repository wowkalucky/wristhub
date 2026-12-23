package ua.wristhub.core.remonty

import ua.wristhub.core.money.Planned
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DualTest {
    private val base = Defaults.empty()
    @Test fun newDataIsHryvniaOnly() = assertFalse(Dual.on(base))
    @Test fun dollarExpenseTurnsItOn() = assertTrue(Dual.on(base.copy(expenses = listOf(Expense("e", "2027-01-01", 4_000_00, 100_00, catId = "mat")))))
    @Test fun dollarDealTurnsItOn() = assertTrue(Dual.on(base.copy(deals = listOf(Deal("d", "Т", catId = "mat", totalUsdCents = 1_000_00)))))
    @Test fun dollarPaymentTurnsItOn() = assertTrue(Dual.on(base.copy(deals = listOf(Deal("d", "Т", catId = "mat", totalKop = 1, planned = listOf(Planned("2027-01-01", usdCents = 1)))))))
    @Test fun switchWins() { assertFalse(Dual.on(base.copy(usd = false, expenses = listOf(Expense("e", "2027-01-01", 1, 1, catId = "mat"))))); assertTrue(Dual.on(base.copy(usd = true))) }
}
