package ua.wristhub.core.tarify

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceAtTest {
    private val hh = HouseholdPrice(LocalDate.of(2026, 6, 1), LocalDate.of(2027, 4, 30), 360, 432)
    private val data = TariffData(hh, listOf(NonHouseholdPrice(YearMonth.of(2026, 11), 700.0, 650.0)), 0)
    private fun point(cat: Category, zoning: Zoning = Zoning.SINGLE, vat: Boolean = true, supplier: String = GasModel.DEFAULT_SUPPLIER) =
        MeterPoint("p", "Тест", "", cat, 2, zoning, vat, supplier)
    private val gas = listOf(GasMonth("2026-11", listOf(GasOffer("НАК «Нафтогаз України»", 9.0, 7.96), GasOffer("Прикарпатенерготрейд", 11.5, null)), "Оператор", 1.5))

    @Test fun householdFromDate() {
        assertEquals(432L to null, PriceAt.of(point(Category.HOUSEHOLD), "2026-07", data, gas))
        assertNull(PriceAt.of(point(Category.HOUSEHOLD), "2026-05", data, gas))
    }

    @Test fun householdTwoZoneNight() = assertEquals(432L to 216L, PriceAt.of(point(Category.HOUSEHOLD, Zoning.TWO_ZONE), "2026-11", data, gas))

    @Test fun vatOff() = assertEquals(360L to null, PriceAt.of(point(Category.HOUSEHOLD, vat = false), "2026-11", data, gas))

    @Test fun gasBySupplierWithoutDelivery() {
        assertEquals(796L to null, PriceAt.of(point(Category.GAS), "2026-11", data, gas))
        assertEquals(1150L to null, PriceAt.of(point(Category.GAS, supplier = "Прикарпатенерготрейд"), "2026-11", data, gas))
    }

    @Test fun gasMissingMonthNull() = assertNull(PriceAt.of(point(Category.GAS), "2026-10", data, gas))

    @Test fun nonHouseholdMonth() {
        assertEquals(780L to null, PriceAt.of(point(Category.NON_HOUSEHOLD), "2026-11", data, gas))
        assertNull(PriceAt.of(point(Category.NON_HOUSEHOLD), "2026-10", data, gas))
    }
}
