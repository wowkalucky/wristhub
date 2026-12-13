package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OeCabinetTest {
    private fun res(n: String) = javaClass.getResource("/$n")!!.readText()

    @Test fun loginToken() = assertEquals("TOKEN", OeCabinet.token(res("oe-login.html")))

    @Test fun monthlyKwh() {
        val m = OeCabinet.monthlyKwh(res("oe-calculations.html"))
        assertEquals(33, m["2026-11"]); assertEquals(7, m["2026-10"]); assertEquals(18, m["2026-09"])
    }

    @Test fun loginPageIsNotData() {
        assertEquals(emptyMap(), OeCabinet.monthlyKwh(res("oe-login.html")))
        assertFalse(OeCabinet.loggedIn(res("oe-login.html"))); assertTrue(OeCabinet.loggedIn(res("oe-calculations.html")))
    }

    @Test fun urls() {
        assertEquals("https://my.oe.if.ua/consumers/1/calculations", OeCabinet.calculationsUrl("1"))
        assertEquals("https://my.oe.if.ua/Account/Login?ReturnUrl=%2Fconsumers%2F1%2Fcalculations", OeCabinet.loginUrl("1"))
    }

    @Test fun blockedPageIsRecognised() {
        val html = "<h1><i class=\"fa fa-lock\"></i> Заблоковано</h1><h3>Ваш обліковий запис тимчасово заблоковано, будь ласка,спробуйте пізніше.</h3>"
        assertTrue(OeCabinet.blocked(html)); assertFalse(OeCabinet.blocked(res("oe-login.html")))
    }

    @Test fun periodFilterForm() {
        assertEquals("FILTERTOKEN", OeCabinet.filterToken(res("oe-calculations.html")))
        assertEquals("ConsumerId=1&__RequestVerificationToken=FILTERTOKEN&PeriodFrom=2023-12&PeriodTo=2026-12",
            OeCabinet.periodBody("1", "FILTERTOKEN", "2023-12", "2026-12"))
    }
}
