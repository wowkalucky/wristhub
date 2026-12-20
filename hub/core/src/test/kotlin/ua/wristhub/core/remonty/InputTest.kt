package ua.wristhub.core.remonty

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
