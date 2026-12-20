package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** «Приховати бюджет»: a stored display setting — budget control keeps running, only the screens and the picture leave it out. */
class HideBudgetTest {
    @Test fun offByDefaultAndForOldFiles() {
        assertFalse(Defaults.empty().hideBudget)
        val old = RemontyCodec.encode(Defaults.empty()).replace(",\"hideBudget\":false", "")
        assertFalse("hideBudget" in old)
        assertFalse(RemontyCodec.decode(old)!!.hideBudget)
    }

    @Test fun survivesSaveAndBackup() {
        val r = Defaults.empty().copy(hideBudget = true)
        assertTrue(RemontyCodec.decode(RemontyCodec.encode(r))!!.hideBudget)
    }

    @Test fun totalsStillCountTheBudget() {
        val base = Defaults.empty()
        val r = base.copy(objects = base.objects.map { it.copy(budgetKop = 1_000_00) })
        assertEquals(Forecast.totals(r, null, "2026-12-20").budgetKop, Forecast.totals(r.copy(hideBudget = true), null, "2026-12-20").budgetKop)
    }

    @Test fun guideExplainsIt() {
        assertTrue(RemontyGuide.help.flatMap { it.paragraphs }.any { "Приховати бюджет" in it })
    }
}
