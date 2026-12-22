package ua.wristhub.core.remonty

import ua.wristhub.core.money.MoneyInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InputTest {
    @Test fun money() {
        assertEquals(1_234_550L, Input.money("12 345,50")); assertEquals(1_234_550L, Input.money("12345.5"))
        assertNull(Input.money("")); assertNull(Input.money("0")); assertNull(Input.money("abc"))
        assertEquals("12345", Input.plain(1_234_500)); assertEquals("12345,50", Input.plain(1_234_550))
    }

    @Test fun date() {
        assertEquals("2027-03-01", Input.date("01.03.2027")); assertEquals("2027-03-01", Input.date("1.3.27"))
        assertNull(Input.date("-")); assertNull(Input.date("31.02.2027"))
    }
}

/** An expense typed in ₴, in $, or both: dollars alone are priced at the day's course. */
class AmountsTest {
    @Test fun hryvniasOnly() = assertEquals(MoneyInput.Amounts(1_500_00, null), Input.amounts("1500", "", 40.0))
    @Test fun bothAsTyped() = assertEquals(MoneyInput.Amounts(80_000_00, 2_000_00), Input.amounts("80000", "2000", 40.0))
    @Test fun dollarsOnlyAtTheDaysCourse() = assertEquals(MoneyInput.Amounts(90_449_40, 2_000_00), Input.amounts("", "2000", 45.2247))
    @Test fun dollarsWithoutACourse() = assertEquals(null, Input.amounts("", "2000", null))
    @Test fun nothing() = assertEquals(null, Input.amounts("", "", 40.0))
}
