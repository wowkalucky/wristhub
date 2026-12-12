package ua.wristhub.core.tarify

import ua.wristhub.core.svitlo.OutageCalendar
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TarifyModelTest {
    private val data = TariffData(HouseholdPrice(LocalDate.of(2026, 11, 1), LocalDate.of(2027, 4, 30), 360, 432),
        listOf(NonHouseholdPrice(YearMonth.of(2027, 1), 907.013, 1202.117), NonHouseholdPrice(YearMonth.of(2026, 12), 920.576, 1156.834)), 0)
    private fun at(m: Int, d: Int, h: Int, min: Int = 0, y: Int = 2026) = ZonedDateTime.of(y, m, d, h, min, 0, 0, OutageCalendar.KYIV)
    private val home = MeterPoint("a", "Дім", "🏠", Category.HOUSEHOLD, zoning = Zoning.TWO_ZONE)
    private val shop = MeterPoint("b", "Майстерня", "🔧", Category.NON_HOUSEHOLD, voltageClass = 2)

    @Test fun householdTwoZone() {
        val c = TariffModel.card(home, data, at(12, 12, 23, 30))
        assertEquals("🏠 Дім", c.title)
        assertEquals("4,32 ₴", c.main); assertEquals("ніч 2,16 ₴ · день 4,32 ₴", c.zones)
        assertEquals("зараз ніч до 07:00 · 2,16 ₴", c.zoneNow); assertEquals("діє до 30.04.2027", c.validity)
        assertEquals("побутовий · двозонний", c.subtitle)
    }

    @Test fun householdSingleZoneHasNoZones() {
        val c = TariffModel.card(home.copy(zoning = Zoning.SINGLE), data, at(12, 12, 10))
        assertEquals(null, c.zones); assertEquals(null, c.zoneNow); assertEquals("побутовий · однозонний", c.subtitle)
    }

    @Test fun zoneBoundaries() {
        assertEquals(false, TariffModel.zoneNow(at(12, 12, 22, 59)).first); assertEquals(true, TariffModel.zoneNow(at(12, 12, 23, 0)).first)
        assertEquals(true, TariffModel.zoneNow(at(12, 13, 6, 59)).first); assertEquals(false, TariffModel.zoneNow(at(12, 13, 7, 0)).first)
        assertEquals("день до 23:00", TariffModel.zoneNow(at(12, 13, 7, 0)).second)
    }

    @Test fun nonHouseholdCurrentAndNext() {
        val c = TariffModel.card(shop, data, at(12, 12, 10))
        assertEquals("13,88 ₴", c.main); assertEquals("грудень 2026 · без ПДВ 11,57 ₴", c.mainNote)
        assertEquals("з 1 січня 14,43 ₴ ▲ 3,9 %", c.next); assertEquals(null, c.zones)
        assertEquals("малий непобутовий · ІІ клас · без зонності", c.subtitle)
    }

    @Test fun rolloverAndUnpublishedNext() {
        val jan = TariffModel.card(shop, data, at(1, 3, 10, y = 2027))
        assertEquals("14,43 ₴", jan.main); assertEquals(null, jan.next); assertEquals(false, jan.stale)
    }

    @Test fun missingCurrentMonthIsStale() {
        assertTrue(TariffModel.card(shop, data, at(3, 3, 10, y = 2027)).stale)
    }

    @Test fun expiredHouseholdIsStale() { assertTrue(TariffModel.card(home, data, at(5, 2, 10, y = 2027)).stale) }

    @Test fun vatOff() { assertEquals("11,57 ₴", TariffModel.card(shop.copy(vat = false), data, at(12, 12, 10)).main) }

    @Test fun noDataNeverShowsZero() {
        val c = TariffModel.card(shop, null, at(12, 12, 10))
        assertEquals("—", c.main); assertTrue(c.stale)
    }

    @Test fun metersRoundTrip() {
        assertEquals(listOf(home, shop), MeterCodec.decode(MeterCodec.encode(listOf(home, shop))))
        assertEquals(emptyList(), MeterCodec.decode("x")); assertEquals(emptyList(), MeterCodec.decode(null))
    }

    @Test fun dataRoundTrip() { assertEquals(data, TariffCodec.decode(TariffCodec.encode(data))) }

    @Test fun partialFetchMergesWithTheLastGoodData() {
        val onlyMonths = TariffData(null, listOf(NonHouseholdPrice(YearMonth.of(2027, 1), 907.013, 1202.117)), 9)
        val m = TariffData.merge(data, onlyMonths)
        assertEquals(data.household, m.household) // household kept from before
        assertEquals(listOf(YearMonth.of(2027, 1), YearMonth.of(2026, 12)), m.months.map { it.month }) // December kept
        assertEquals(9L, m.fetchedAt)
        assertEquals(data, TariffData.merge(data, null).copy(fetchedAt = 0))
        assertEquals(onlyMonths, TariffData.merge(null, onlyMonths))
    }

    @Test fun mergeKeepsAtMostThreeMonthsNewestFirst() {
        val old = TariffData(null, (1..4).map { NonHouseholdPrice(YearMonth.of(2026, it), 1.0, 1.0) }, 1)
        assertEquals(listOf(4, 3, 2), TariffData.merge(old, null).months.map { it.month.monthValue })
    }

    @Test fun exactHalfUpRounding() { assertEquals("1,01 ₴", TariffModel.money(100.5, vat = false)) }

    @Test fun implausibleHouseholdRowIsRejected() {
        assertEquals(null, PretParse.household("становлять з 01 листопада 2026 року по 30 квітня 2027 року включно | 0,00 | 0,00 | 0,00 |"))
        assertEquals(null, PretParse.household("становлять з 31 квітня 2026 року по 30 квітня 2027 року включно | 3,6 | 0,72 | 4,32 |"))
    }

    @Test fun historyRowsNewestFirstWithChange() {
        val months = listOf(NonHouseholdPrice(YearMonth.of(2026, 10), 800.0, 1000.0), NonHouseholdPrice(YearMonth.of(2026, 12), 920.576, 1156.834),
            NonHouseholdPrice(YearMonth.of(2026, 11), 782.099, 1018.357))
        val rows = TariffModel.history(shop, months)
        assertEquals(listOf("грудень 2026", "листопад 2026", "жовтень 2026"), rows.map { it.month })
        assertEquals("13,88 ₴", rows[0].price); assertEquals("▲ 13,6 %", rows[0].change)
        assertEquals("▲ 1,8 %", rows[1].change); assertEquals(null, rows[2].change)
        assertEquals(1156.834, rows[0].kopExVat)
    }
}
