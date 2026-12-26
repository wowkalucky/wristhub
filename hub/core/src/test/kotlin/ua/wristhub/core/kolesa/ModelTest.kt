package ua.wristhub.core.kolesa

import ua.wristhub.core.money.Planned
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelTest {
    private val bus = Vehicle("v", "Тестовий бус", Kind.ICE, Fuel.DIESEL, boughtOn = "2026-03-01", buyUsdCents = 8_000_00, buyKm = 50_000)
    private val k = Kolesa(vehicles = listOf(bus),
        records = listOf(Rec("r", "v", "2026-04-01", 2_000_00, catId = "fuel", km = 51_000, qty = 40.0, place = "АЗС")),
        readings = listOf(Reading("m", "v", "2026-05-01", 52_000)),
        ops = listOf(Op("o", "v", "Олива", "service", everyKm = 10_000, everyMonths = 12, lastDate = "2026-03-01", lastKm = 50_000)),
        deals = listOf(KDeal("d", "v", "Лізинг", catId = "credit", totalUsdCents = 3_000_00, planned = listOf(Planned("2026-06-01", usdCents = 500_00)))))

    @Test fun oldFileDecodesWithDefaults() {
        val old = KolesaCodec.decode("""{"version":1,"vehicles":[{"id":"v","name":"Тест-авто","kind":"EV"}]}""")!!
        assertNull(old.vehicles.single().estKop); assertNull(old.vehicles.single().estOn)
        assertEquals("UAH", old.currency); assertFalse(old.withCapital); assertTrue(old.skipOps.isEmpty()); assertFalse(old.inUsd)
    }
    @Test fun newFieldsRoundTrip() {
        val n = k.copy(vehicles = listOf(bus.copy(estKop = 500_000_00, estUsdCents = 12_000_00, estOn = "2026-03-01")),
            currency = "USD", withCapital = true, skipOps = setOf("p:1"))
        assertEquals(n, KolesaCodec.decode(KolesaCodec.encode(n))); assertTrue(n.inUsd)
    }
    @Test fun codecRoundTrip() = assertEquals(k, KolesaCodec.decode(KolesaCodec.encode(k)))
    @Test fun decodeGarbageIsNull() { assertNull(KolesaCodec.decode("{oops")); assertNull(KolesaCodec.decode(null)) }
    @Test fun emptyHasCategories() = assertTrue(Kolesa().categories.any { it.id == "fuel" })

    @Test fun evSeesChargeNotFuel() {
        val ids = KDefaults.visible(Kolesa(), Vehicle("e", "Е", Kind.EV)).map { it.id }
        assertTrue("charge" in ids); assertFalse("fuel" in ids)
    }
    @Test fun hybridSeesBoth() {
        val ids = KDefaults.visible(Kolesa(), Vehicle("h", "Г", Kind.HYBRID)).map { it.id }
        assertTrue("charge" in ids && "fuel" in ids)
    }
    @Test fun hiddenCategoryNotVisible() {
        val kk = Kolesa().let { it.copy(categories = it.categories.map { c -> if (c.id == "wash") c.copy(hidden = true) else c }) }
        assertFalse("wash" in KDefaults.visible(kk, bus).map { it.id })
    }
    @Test fun repeatsWhenIntervalSet() { assertTrue(k.ops[0].repeats); assertFalse(Op("x", "v", "Гальма", "service", dueDate = "2027-01-01").repeats) }
}

class TemplatesTest {
    private var n = 0
    private fun id() = "t${n++}"
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL, boughtOn = "2026-03-01", buyKm = 50_000)

    @Test fun iceDieselTemplatesHaveFuelFilterNoPlugs() {
        val t = Templates.of(Kind.ICE, Fuel.DIESEL).map { it.title }
        assertTrue(t.any { "Паливний фільтр" in it }); assertFalse(t.any { "Свічки" in it })
    }
    @Test fun icePetrolHasPlugsNoFuelFilter() {
        val t = Templates.of(Kind.ICE, Fuel.PETROL).map { it.title }
        assertTrue(t.any { "Свічки" in it }); assertFalse(t.any { "Паливний фільтр" in it })
    }
    @Test fun oilIs10000kmOr12months() {
        val oil = Templates.of(Kind.ICE, Fuel.PETROL).first { it.title.startsWith("Олива") }
        assertEquals(10_000L, oil.everyKm); assertEquals(12, oil.everyMonths)
    }
    @Test fun motoChainLube1000() = assertEquals(1_000L, Templates.of(Kind.MOTO, null).first { "змащення" in it.title }.everyKm)
    @Test fun evHasNoOil() = assertFalse(Templates.of(Kind.EV, null).any { it.title.startsWith("Олива") })
    @Test fun hybridHasOilAndBattery() {
        val t = Templates.of(Kind.HYBRID, Fuel.PETROL).map { it.title }
        assertTrue(t.any { it.startsWith("Олива") } && t.any { "батаре" in it })
    }
    @Test fun templateStartsFromPurchase() {
        val op = Templates.apply(Templates.of(Kind.ICE, Fuel.PETROL).first { it.title.startsWith("Олива") }, car, "2027-01-10", ::id)
        assertEquals("v", op.vehicleId); assertEquals(50_000L, op.lastKm); assertEquals("2026-03-01", op.lastDate)
    }
    @Test fun seasonalAnchorsNextApril() {
        val summer = Templates.of(Kind.ICE, Fuel.PETROL).first { it.seasonMonth == 4 }
        assertEquals("2027-04-01", Templates.apply(summer, car, "2027-05-10", ::id).lastDate) // next due 2028-04-01
        assertEquals("2026-04-01", Templates.apply(summer, car, "2027-02-10", ::id).lastDate) // next due 2027-04-01
        assertEquals(12, Templates.apply(summer, car, "2027-02-10", ::id).everyMonths)
        assertNull(Templates.apply(summer, car, "2027-02-10", ::id).lastKm)
    }
}

class KRatesNeededTest {
    @Test fun nbuDatesForUahRecordsWithoutRate() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Т", Kind.EV, boughtOn = "2026-01-05", buyKop = 1_000_000_00)),
            records = listOf(Rec("a", "v", "2026-02-01", 100_00, catId = "charge"), Rec("b", "v", "2026-02-02", 100_00, 3_00, catId = "charge"),
                Rec("c", "v", "2026-02-03", 100_00, catId = "charge")),
            rates = listOf(ua.wristhub.core.money.DayRate("2026-02-03", ua.wristhub.core.money.RateSource.NBU, 40.0)))
        assertEquals(listOf("2026-01-05", "2026-02-01"), KRatesNeeded.nbuDates(k))
    }
}
