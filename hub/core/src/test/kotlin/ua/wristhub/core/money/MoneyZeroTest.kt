package ua.wristhub.core.money

import kotlin.test.Test
import kotlin.test.assertEquals

/** A free service is a real charge: 0 ₴ is a sum, an empty field is not. */
class MoneyZeroTest {
    @Test fun zeroIsASum() {
        assertEquals(0L, MoneyInput.moneyOrZero("0"))
        assertEquals(0L, MoneyInput.moneyOrZero("0,00"))
        assertEquals(12_50L, MoneyInput.moneyOrZero("12,5"))
        assertEquals(null, MoneyInput.moneyOrZero(""))
        assertEquals(null, MoneyInput.moneyOrZero("-3"))
        assertEquals(null, MoneyInput.money("0"), "money() stays strict for the other forms")
    }
}
