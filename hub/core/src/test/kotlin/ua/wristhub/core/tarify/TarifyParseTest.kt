package ua.wristhub.core.tarify

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TarifyParseTest {
    private fun res(n: String) = javaClass.getResource("/$n")!!.readText()

    @Test fun household() {
        assertEquals(HouseholdPrice(LocalDate.of(2026, 11, 1), LocalDate.of(2027, 4, 30), 360, 432), PretParse.household(res("pret-home.html")))
    }

    @Test fun monthLinksNewestFirst() {
        val l = PretParse.monthLinks(res("pret-nonhh-2026-12.html"))
        assertEquals(MonthLink(YearMonth.of(2027, 1), "6b1bfea844e38ca50015b6bd"), l[0])
        assertEquals(YearMonth.of(2026, 12), l[1].month)
    }

    @Test fun nonHouseholdMonth() {
        assertEquals(NonHouseholdPrice(YearMonth.of(2026, 12), 920.576, 1156.834), PretParse.nonHousehold(res("pret-nonhh-2026-12.html")))
        assertEquals(1202.117, PretParse.nonHousehold(res("pret-nonhh-2027-01.html"))!!.class2KopExVat)
    }

    @Test fun garbageGivesNull() {
        assertNull(PretParse.household("<html/>")); assertNull(PretParse.nonHousehold("")); assertEquals(emptyList(), PretParse.monthLinks(""))
    }
}
