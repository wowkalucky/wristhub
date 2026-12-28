package ua.wristhub.core.money

import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {
    @Test fun wholeHryvniasAreRoundedNotCut() {
        assertEquals("100", MoneyInput.uah(99_99)); assertEquals("99", MoneyInput.uah(99_49))
        assertEquals("-100", MoneyInput.uah(-99_99)); assertEquals("1 234 568", MoneyInput.uah(1_234_567_50))
    }
}
