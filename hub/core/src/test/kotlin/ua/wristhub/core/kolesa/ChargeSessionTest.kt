package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChargeSessionTest {
    private fun s(from: Int, to: Int, start: String, end: String, two: Boolean = true) = ChargeSession(from, to, start, end, two)

    @Test fun kwhFromTheWallIncludesLosses() = assertEquals(50.0, KCharge.kwh(s(20, 80, "2027-01-01T22:00", "2027-01-02T06:00"), 75.0, 0.9))
    @Test fun efficiencyDefaultsToNinety() = assertEquals(0.9, KCharge.eff(Vehicle("v", "Тест", Kind.EV)))
    @Test fun efficiencyFromTheVehicle() = assertEquals(0.85, KCharge.eff(Vehicle("v", "Тест", Kind.EV, chargeEffPct = 85)))
    @Test fun noCapacityNoKwh() = assertNull(KCharge.kwh(s(20, 80, "2027-01-01T22:00", "2027-01-02T06:00"), null, 0.9))
    @Test fun notChargingUpNoKwh() = assertNull(KCharge.kwh(s(80, 80, "2027-01-01T22:00", "2027-01-02T06:00"), 75.0, 0.9))

    @Test fun nightShareOverMidnight() = assertEquals(7.0 / 8, KCharge.nightShare(s(20, 80, "2027-01-01T22:00", "2027-01-02T06:00"))!!, 1e-9)
    @Test fun nightShareAcrossTheMorning() = assertEquals(0.5, KCharge.nightShare(s(20, 80, "2027-01-02T05:00", "2027-01-02T09:00"))!!, 1e-9)
    @Test fun dayOnly() = assertEquals(0.0, KCharge.nightShare(s(20, 80, "2027-01-02T10:00", "2027-01-02T14:30"))!!, 1e-9)
    @Test fun endBeforeStartIsNoSession() = assertNull(KCharge.nightShare(s(20, 80, "2027-01-02T10:00", "2027-01-02T09:00")))

    @Test fun twoZonePriceIsWeighted() = assertEquals(243L, KCharge.price(s(20, 80, "2027-01-01T22:00", "2027-01-02T06:00"), 432))
    @Test fun singleZoneIsTheDayPrice() = assertEquals(432L, KCharge.price(s(20, 80, "2027-01-01T22:00", "2027-01-02T06:00", two = false), 432))

    @Test fun sessionRoundTripsInTheFile() {
        val k = Kolesa(records = listOf(Rec("r", "v", "2027-01-02", 100_00, catId = "charge", qty = 50.0, session = s(20, 80, "2027-01-01T22:00", "2027-01-02T06:00"))))
        assertEquals(k.records, KolesaCodec.decode(KolesaCodec.encode(k))!!.records)
    }
}
