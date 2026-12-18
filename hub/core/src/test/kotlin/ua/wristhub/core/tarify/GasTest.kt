package ua.wristhub.core.tarify

import java.time.YearMonth
import java.time.ZonedDateTime
import ua.wristhub.core.svitlo.OutageCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GasTest {
    private fun res(n: String) = javaClass.getResource("/$n")!!.readText()
    private val dec = MinfinGas.parse(res("minfin-gas-2026-12.html"), YearMonth.of(2026, 12))!!
    private val jun21 = MinfinGas.parse(res("minfin-gas-2021-06.html"), YearMonth.of(2021, 6))!!
    private val gas = MeterPoint("g", "Газ", "🔥", Category.GAS)
    private val now = ZonedDateTime.of(2026, 12, 18, 12, 0, 0, 0, OutageCalendar.KYIV)

    @Test fun parsesDecember2026() {
        assertEquals("2026-12", dec.month)
        val n = dec.offers.first { it.supplier == "Нафтогаз України" }
        assertNull(n.monthly); assertEquals(7.96, n.annual) // since the fixed-price era only the «річний» column is filled
        assertEquals(7.98, dec.offers.first { it.supplier == "Прикарпатенерготрейд" }.annual)
        assertTrue(dec.operator.contains("Газмережі"))
        assertEquals(2.232, dec.delivery)
    }

    @Test fun parsesJune2021WithAnnualAndSkipsLastResort() {
        val n = jun21.offers.first { it.supplier == "Нафтогаз України" }
        assertEquals(11.94, n.monthly); assertEquals(7.96, n.annual)
        assertFalse(jun21.offers.any { it.supplier.contains("останньої надії") })
        assertTrue(jun21.operator.contains("Івано-Франківськгаз"))
        assertEquals(2.148, jun21.delivery)
    }

    @Test fun parsesApril2021SinglePriceLayout() {
        val apr = MinfinGas.parse(res("minfin-gas-2021-04.html"), YearMonth.of(2021, 4))!!
        val n = apr.offers.first { it.supplier == "Нафтогаз України" }
        assertEquals(6.86, n.monthly); assertNull(n.annual)
        assertEquals(2.148, apr.delivery)
    }

    @Test fun pageForAnotherMonthIsNull() {
        assertNull(MinfinGas.parse(res("minfin-gas-2015-01.html"), YearMonth.of(2015, 1)))
        assertNull(MinfinGas.parse(res("minfin-gas-2026-12.html"), YearMonth.of(2026, 11)))
    }

    @Test fun cardShowsTotalComponentsAndValidity() {
        val c = GasModel.card(gas, listOf(dec), now)
        assertEquals("10,19 ₴", c.main)
        assertEquals("газ 7,96 + доставка 2,23", c.mainNote)
        assertEquals("діє з 01.12.2026", c.validity)
        assertFalse(c.stale)
        assertEquals("річний тариф", c.zones)
        assertEquals("10,21 ₴", GasModel.card(gas.copy(supplier = "Прикарпатенерготрейд"), listOf(dec), now).main)
    }

    @Test fun cardWithoutDataSaysNoData() {
        val c = GasModel.card(gas, emptyList(), now)
        assertEquals("—", c.main); assertEquals("немає даних", c.mainNote); assertTrue(c.stale)
    }

    @Test fun historyGroupsUnchangedMonthsIntoPeriods() {
        val nov = dec.copy(month = "2026-11")
        val oct = dec.copy(month = "2026-10", delivery = 2.0)
        val sep = dec.copy(month = "2026-09", delivery = 2.0)
        val rows = GasModel.history(gas, listOf(jun21, oct, dec, nov, sep))
        assertEquals(listOf("листопад 2026 – грудень 2026", "вересень 2026 – жовтень 2026", "червень 2021"), rows.map { it.month })
        assertEquals("10,19 ₴", rows[0].price)
        assertEquals("▲ 2,3 %", rows[0].change)
        assertNull(rows[1].change, "no change across a gap")
        assertTrue(rows[2].detail!!.contains("місячний тариф 11,94"))
        assertEquals("10,11 ₴", rows[2].price, "the annual (fixed) price is the one paid")
        assertTrue(rows[0].detail!!.startsWith("газ 7,96 + доставка 2,23"))
    }

    @Test fun monthlyTotalsOldestFirstForTheChart() {
        assertEquals(listOf(7.96 + 2.148, 7.96 + 2.232), GasModel.totals(gas, listOf(dec, jun21)))
    }

    @Test fun oldMetersDecodeWithDefaultSupplier() {
        val old = """[{"id":"h","name":"Дім","icon":"🏠","category":"HOUSEHOLD"}]"""
        assertEquals("Нафтогаз України", MeterCodec.decode(old).single().supplier)
    }

    @Test fun codecRoundTrips() {
        assertEquals(listOf(dec, jun21), MinfinGas.decode(MinfinGas.encode(listOf(dec, jun21))))
        assertEquals(emptyList(), MinfinGas.decode("garbage"))
    }
}
